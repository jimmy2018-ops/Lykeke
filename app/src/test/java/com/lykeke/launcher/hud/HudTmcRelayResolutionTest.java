package com.lykeke.launcher.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.amap.IAmapBridge;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 *
 * <p>钉的是新加的那一道闸：<b>分辨率未知就不下发</b>，学到之后才发。
 * 原来中继不管 HUD 多大都按 480×24 画一张，靠「假尺寸也能凑合」蒙过去；
 * 现在改成不猜 —— 所以「学不到就不发」必须被断言钉住，否则下次改动很容易把它退回蒙。
 *
 * <p>渲染器、控制器、时钟、执行器全部注入，不碰 Bitmap 与蓝牙。
 */
public class HudTmcRelayResolutionTest {

    private static final byte[] JPEG = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, (byte) 0xFF, (byte) 0xD9};

    private FakeBridge bridge;
    private FakeController controller;
    private FakeClock clock;

    @Before
    public void setUp() {
        bridge = new FakeBridge();
        controller = new FakeController();
        clock = new FakeClock();
    }

    /** 带分辨率门的生产式装配：只给配色，不给渲染器，走「查分辨率再画」那条路。 */
    private HudTmcRelay productionLike() {
        HudPalette palette = new HudPalette(0xFF000001, 0xFF000002, 0xFF000003,
                0xFF000004, 0xFF000005, 0xFF000006, 0xFF000007);
        return new HudTmcRelay(controller, bridge, palette, null, new DirectExecutor(),
                clock, HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
    }

    // ================================================================ 分辨率未知

    @Test
    public void unknownResolutionMeansNoDownlink() {
        HudTmcRelay relay = productionLike();
        relay.start();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("探测不到分辨率就不画、也不发", 0, controller.sendCount);
        assertNull("此时分辨率仍是未知", relay.resolution());
    }

    @Test
    public void failedResolutionParseKeepsItUnknown() {
        HudTmcRelay relay = productionLike();

        assertFalse(relay.learnResolution(null));
        assertFalse(relay.learnResolution(""));
        assertFalse(relay.learnResolution("HUD-3 no size here"));
        assertNull(relay.resolution());
    }

    // ================================================================ 学到分辨率

    @Test
    public void learningAResolutionIsReportedOnce() {
        HudTmcRelay relay = productionLike();

        assertTrue(relay.learnResolution("HUD-3 800x480"));
        assertEquals(HudResolution.of(800, 480), relay.resolution());
        assertFalse("同一个尺寸不算新变化", relay.learnResolution("HUD-3 800x480"));
    }

    @Test
    public void noisyHelloDoesNotEraseAKnownResolution() {
        HudTmcRelay relay = productionLike();
        relay.learnResolution("800x480");

        assertFalse("解不出尺寸的噪声回传不该把已认对的清掉",
                relay.learnResolution("hello"));
        assertEquals(HudResolution.of(800, 480), relay.resolution());
    }

    @Test
    public void aDifferentResolutionReplacesTheOldOne() {
        HudTmcRelay relay = productionLike();
        relay.learnResolution("480x240");

        assertTrue(relay.learnResolution("1920x720"));
        assertEquals(HudResolution.of(1920, 720), relay.resolution());
    }

    @Test
    public void resolutionChangeIsFeltInTheReadyGate() {
        HudTmcRelay relay = productionLike();
        relay.start();

        assertFalse("还没学到分辨率，就画不出来", relay.readyToRender());

        relay.learnResolution("800x480");

        assertTrue("学到分辨率后立刻具备绘制条件", relay.readyToRender());
        assertEquals(HudResolution.of(800, 480), relay.resolution());
    }

    @Test
    public void unknownResolutionMeansTheFrameIsSkippedEntirely() {
        HudTmcRelay relay = productionLike();
        relay.start();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("分辨率未知时连渲染线程都不该被占用", 0, controller.sendCount);
        assertFalse(relay.readyToRender());
    }

    @Test
    public void injectedRendererBypassesTheResolutionGate() {
        final int[] renders = new int[1];
        Tmc.Renderer renderer = new Tmc.Renderer() {
            @Override
            public byte[] render(int[] levels) {
                renders[0]++;
                return JPEG;
            }
        };
        HudTmcRelay relay = new HudTmcRelay(controller, bridge, renderer, new DirectExecutor(),
                clock, HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        relay.start();

        relay.onTmcUpdate(4, new int[]{0, 1, 2, 3});

        assertEquals("单测与探针注入渲染器时不受分辨率门约束", 1, renders[0]);
        assertEquals(1, controller.sendCount);
    }

    @Test
    public void learnedResolutionSurvivesStopAndStart() {
        HudTmcRelay relay = productionLike();
        relay.learnResolution("1024x600");
        relay.start();
        relay.stop();
        relay.start();

        assertEquals("重连不必重新学一遍", HudResolution.of(1024, 600), relay.resolution());
        assertTrue(relay.readyToRender());
    }

    // ================================================================ 假依赖

    private static final class DirectExecutor implements Executor {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    }

    private static final class FakeClock implements HudTmcRelay.Clock {
        long now;

        @Override
        public long nowMs() {
            return now;
        }
    }

    private static final class FakeController implements IHudController {
        int sendCount;

        @Override
        public void start(Listener l) {
        }

        @Override
        public void stop() {
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public int connectionState() {
            return STATE_CONNECTED;
        }

        @Override
        public void send(byte[] frame) {
            sendCount++;
        }
    }

    private static final class FakeBridge implements IAmapBridge {
        private final List<TmcListener> listeners = new ArrayList<TmcListener>();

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
            }
        }

        @Override
        public void unregisterTmcListener(TmcListener listener) {
            listeners.remove(listener);
        }
    }
}
