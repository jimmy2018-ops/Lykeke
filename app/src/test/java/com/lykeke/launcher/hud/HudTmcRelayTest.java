package com.lykeke.launcher.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.lykeke.launcher.amap.IAmapBridge;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 路况色带中继单测（纯 JVM）。
 *
 * <p>四件依赖全部注入：假渲染器（返回固定字节，不碰 Bitmap）、假控制器（记账，不碰蓝牙）、
 * 假时钟（手动推进）、直接执行器（在调用线程上跑，免去线程等待）。
 * 因此这里验的是 §2.4 的五步判定顺序与状态语义，<b>不是</b>渲染效果 ——
 * 渲染只在设备 V1~V3 上验。
 */
public class HudTmcRelayTest {

    private static final byte[] JPEG = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};

    private FakeBridge bridge;
    private FakeController controller;
    private FakeClock clock;
    private HudTmcRelay relay;

    @Before
    public void setUp() {
        bridge = new FakeBridge();
        controller = new FakeController();
        clock = new FakeClock();
        relay = newRelay();
    }

    private HudTmcRelay newRelay() {
        return new HudTmcRelay(controller, bridge, new FakeRenderer(), new DirectExecutor(),
                clock, HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
    }

    // ---------------------------------------------------------------- ① 首次下发

    @Test
    public void firstValidUpdateSendsOnceWithRendererBytes() {
        relay.start();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("首次有效段必须下发一次", 1, controller.sendCount);
        assertEquals("下发的就是渲染器产出的字节", JPEG.length, controller.lastBytes);
        assertArrayEquals(JPEG, controller.lastFrame);
    }

    // ---------------------------------------------------------------- ② 内容未变

    @Test
    public void sameContentIsNotSentAgain() {
        relay.start();
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        clock.now = 60_000L;
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("内容没变就不发，哪怕已经过了节流窗口", 1, controller.sendCount);
    }

    @Test
    public void dirtyValuesCompareOnNormalizedForm() {
        relay.start();
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        clock.now = 60_000L;
        // 7 归一化成 -1，与上一轮的 1 不同，因此必须发
        relay.onTmcUpdate(4, new int[]{0, 7, 2, 3});
        assertEquals("归一化后内容不同就该发", 2, controller.sendCount);

        clock.now = 120_000L;
        relay.onTmcUpdate(4, new int[]{0, 7, 2, 3});
        assertEquals("同一串脏值再来一次仍算未变", 2, controller.sendCount);

        clock.now = 180_000L;
        relay.onTmcUpdate(4, new int[]{0, 99, 2, 3});
        assertEquals("7 与 99 归一化后同一格，也算未变", 2, controller.sendCount);
    }

    // ---------------------------------------------------------------- ③ 节流

    @Test
    public void changedContentInsideIntervalIsThrottled() {
        relay.start();
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        clock.now = 5_000L;
        relay.onTmcUpdate(4, new int[]{3, 3, 0, 0});

        assertEquals("距上次下发不足 10s，内容变了也不发", 1, controller.sendCount);
    }

    @Test
    public void exactlyAtIntervalIsAllowed() {
        relay.start();
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        clock.now = HudTmcRelay.DEFAULT_MIN_INTERVAL_MS;
        relay.onTmcUpdate(4, new int[]{3, 3, 0, 0});

        assertEquals("等于节流下限就放行（判据是 <）", 2, controller.sendCount);
    }

    // ---------------------------------------------------------------- ④ 间隔够就发

    @Test
    public void changedContentAfterIntervalIsSent() {
        relay.start();
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        clock.now = 20_000L;
        relay.onTmcUpdate(4, new int[]{3, 3, 0, 0});

        assertEquals(2, controller.sendCount);
    }

    // ---------------------------------------------------------------- ⑤ 未连接

    @Test
    public void disconnectedSkipsWithoutRecordingSendTime() {
        relay.start();
        controller.connected = false;
        clock.now = 1_000L;

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("未连接不发", 0, controller.sendCount);

        // 恢复连接后同一份内容仍能下发：上一轮没有把 lastSentMs 记脏
        controller.connected = true;
        clock.now = 2_000L;
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("未连接那轮不记时间戳，恢复连接后同内容立刻能发", 1, controller.sendCount);
    }

    @Test
    public void disconnectedDoesNotBlockOnTheInterval() {
        relay.start();
        controller.connected = false;
        clock.now = 1_000L;
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        controller.connected = true;
        clock.now = 1_100L;
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("未连接不消耗节流窗口", 1, controller.sendCount);
    }

    // ---------------------------------------------------------------- ⑥ 空段

    @Test
    public void emptyLevelsAreIgnored() {
        relay.start();

        relay.onTmcUpdate(0, null);
        relay.onTmcUpdate(0, new int[0]);
        relay.onTmcUpdate(3, null);

        assertEquals("空段一次都不发", 0, controller.sendCount);
        assertEquals("空段不影响订阅", 1, bridge.listenerCount());
    }

    // ---------------------------------------------------------------- ⑦ start 幂等

    @Test
    public void startTwiceRegistersOnce() {
        relay.start();
        relay.start();

        assertEquals("重复 start 只注册一次", 1, bridge.registerCount);
        assertEquals(1, bridge.listenerCount());
    }

    @Test
    public void stopTwiceUnregistersOnce() {
        relay.start();
        relay.stop();
        relay.stop();

        assertEquals(1, bridge.unregisterCount);
        assertEquals(0, bridge.listenerCount());
    }

    // ---------------------------------------------------------------- ⑧ stop 后不发送

    @Test
    public void updateAfterStopIsNotSent() {
        relay.start();
        relay.stop();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("stop 之后即使被直接回调也不该下发", 0, controller.sendCount);
    }

    @Test
    public void closeStopsSubscriptionAndIsIdempotent() {
        relay = new HudTmcRelay(controller, bridge, new FakeRenderer(), null, clock,
                HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        relay.start();
        relay.close();
        relay.close();

        assertEquals(0, bridge.listenerCount());
        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});
        assertEquals(0, controller.sendCount);
    }

    // ---------------------------------------------------------------- 渲染失败

    @Test
    public void nullRenderedBytesAreNotSent() {
        relay = new HudTmcRelay(controller, bridge, new NullRenderer(), new DirectExecutor(),
                clock, HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        relay.start();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("渲染失败不空发一帧", 0, controller.sendCount);
    }

    // ---------------------------------------------------------------- 线程归属

    @Test
    public void renderAndSendHappenOnTheInjectedExecutor() {
        final int[] renderThreadHits = new int[1];
        Tmc.Renderer spy = new Tmc.Renderer() {
            @Override
            public byte[] render(int[] levels) {
                renderThreadHits[0]++;
                return JPEG;
            }
        };
        relay = new HudTmcRelay(controller, bridge, spy, new DirectExecutor(), clock,
                HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        relay.start();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("渲染在注入的执行器上跑一次", 1, renderThreadHits[0]);
        assertEquals(1, controller.sendCount);
    }

    @Test
    public void rendererReceivesTheRawLevelsNotTheNormalizedOnes() {
        final int[][] seen = new int[1][];
        Tmc.Renderer spy = new Tmc.Renderer() {
            @Override
            public byte[] render(int[] levels) {
                seen[0] = levels;
                return JPEG;
            }
        };
        relay = new HudTmcRelay(controller, bridge, spy, new DirectExecutor(), clock,
                HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        relay.start();

        relay.onTmcUpdate(5, new int[]{7, -1, 2, 99, 0});

        assertArrayEquals("渲染拿到原始序列，归一化只用于比较与状态", new int[]{7, -1, 2, 99, 0}, seen[0]);
    }

    @Test
    public void unregisteredRelayIsNotInTheBridge() {
        assertEquals("构造完成不等于已订阅，订阅由 start() 决定", 0, bridge.listenerCount());
    }

    @Test
    public void nullBridgeIsToleratedOnBothEnds() {
        HudTmcRelay orphan = new HudTmcRelay(controller, null, new FakeRenderer(),
                new DirectExecutor(), clock, HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        orphan.start();
        orphan.stop();
        orphan.close();

        assertEquals("没有桥时 start/stop/close 都是空操作，不抛也不下发", 0, controller.sendCount);
    }

    // ---------------------------------------------------------------- 假依赖

    /** 假渲染器：固定产出 {@link #JPEG}。 */
    private static final class FakeRenderer implements Tmc.Renderer {
        @Override
        public byte[] render(int[] levels) {
            return JPEG;
        }
    }

    /** 渲染失败（返回 null）的假渲染器。 */
    private static final class NullRenderer implements Tmc.Renderer {
        @Override
        public byte[] render(int[] levels) {
            return null;
        }
    }

    /** 直接执行器：在调用线程上同步跑，测试无需等待。 */
    private static final class DirectExecutor implements Executor {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    }

    /** 假控制器：只记账。 */
    private static final class FakeController implements IHudController {
        int sendCount;
        int lastBytes;
        byte[] lastFrame;
        boolean connected = true;

        @Override
        public void start(Listener l) {
        }

        @Override
        public void stop() {
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public int connectionState() {
            return connected ? STATE_CONNECTED : STATE_DISCONNECTED;
        }

        @Override
        public void send(byte[] frame) {
            sendCount++;
            lastBytes = frame == null ? 0 : frame.length;
            lastFrame = frame;
        }
    }

    /** 假时钟。 */
    private static final class FakeClock implements HudTmcRelay.Clock {
        long now;

        @Override
        public long nowMs() {
            return now;
        }
    }

    /** 假高德总线：记录注册次数并允许测试直接触发回调。 */
    private static final class FakeBridge implements IAmapBridge {
        private final List<TmcListener> listeners = new ArrayList<TmcListener>();
        int registerCount;
        int unregisterCount;

        @Override
        public void startListening() {
        }

        @Override
        public void stopListening() {
        }

        @Override
        public void registerGuideListener(GuideListener listener) {
        }

        @Override
        public void unregisterGuideListener(GuideListener listener) {
        }

        @Override
        public void registerTmcListener(TmcListener listener) {
            if (listener != null && !listeners.contains(listener)) {
                listeners.add(listener);
                registerCount++;
            }
        }

        @Override
        public void unregisterTmcListener(TmcListener listener) {
            if (listeners.remove(listener)) {
                unregisterCount++;
            }
        }

        int listenerCount() {
            return listeners.size();
        }
    }
}
