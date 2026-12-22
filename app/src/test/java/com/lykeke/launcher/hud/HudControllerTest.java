package com.lykeke.launcher.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 连接调度单测。
 *
 * <p>用假的 {@link HudChannel} 与同步派发器，把蓝牙整个挡在外面，
 * 因此可以在模拟器 / 桌面 JVM 上直接跑，不需要真 HUD 硬件。
 *
 * <p>覆盖：能力门选路（API 19 降级 SPP、API 21+ 优先 BLE）、连接状态机、
 * 错误回调、stop 后过期回调被丢弃、下发路径、入站解析串到监听者。
 */
public class HudControllerTest {

    private static final String SPP = "AA:BB:CC:DD:EE:01";
    private static final String BLE = "AA:BB:CC:DD:EE:02";

    private FakeChannel spp;
    private FakeChannel ble;
    private RecordingListener listener;

    @Before
    public void setUp() {
        spp = new FakeChannel();
        ble = new FakeChannel();
        listener = new RecordingListener();
    }

    // ---------- 选路 ----------

    @Test
    public void api19FallsBackToSpp() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);

        assertEquals("API 19 没有 BLE 能力，必须降级到 SPP", "SPP", c.channelName());
        assertEquals(1, spp.connectCount);
        assertEquals(0, ble.connectCount);
        assertEquals(SPP, spp.lastTarget);
    }

    @Test
    public void api21PrefersBle() {
        HudController c = controller(21, SPP, BLE);
        c.start(listener);

        assertEquals("API 21+ 有 BLE 能力且配了地址，优先走 BLE", "BLE", c.channelName());
        assertEquals(1, ble.connectCount);
        assertEquals(0, spp.connectCount);
        assertEquals(BLE, ble.lastTarget);
    }

    @Test
    public void api21WithoutBleAddressStillUsesSpp() {
        HudController c = controller(21, SPP, "");
        c.start(listener);

        assertEquals("SPP", c.channelName());
        assertEquals(1, spp.connectCount);
        assertEquals(0, ble.connectCount);
    }

    @Test
    public void noAddressConfiguredReportsErrorWithoutConnecting() {
        HudController c = controller(34, "", "");
        c.start(listener);

        assertEquals(IHudController.STATE_ERROR, c.connectionState());
        assertEquals(0, spp.connectCount);
        assertEquals(0, ble.connectCount);
        assertFalse(listener.errors.isEmpty());
        assertNotNull(listener.errors.get(0));
        assertTrue(listener.errors.get(0).contains("设备"));
    }

    // ---------- 状态机 ----------

    @Test
    public void startReportsConnectingThenConnected() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);

        assertEquals(IHudController.STATE_CONNECTING, c.connectionState());
        assertFalse(c.isConnected());

        spp.emit(HudChannel.State.READY, "ok");

        assertEquals(IHudController.STATE_CONNECTED, c.connectionState());
        assertTrue(c.isConnected());
        assertEquals(2, listener.states.size());
        assertEquals(Integer.valueOf(IHudController.STATE_CONNECTING), listener.states.get(0));
        assertEquals(Integer.valueOf(IHudController.STATE_CONNECTED), listener.states.get(1));
    }

    @Test
    public void channelFailureMovesToErrorAndClosesChannel() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.FAILED, "连接超时");

        assertEquals(IHudController.STATE_ERROR, c.connectionState());
        assertFalse(c.isConnected());
        assertEquals("失败后必须把通道关掉，不能留半开连接", 1, spp.closeCount);
        assertEquals("连接超时", listener.errors.get(0));
    }

    @Test
    public void unavailableChannelIsAnError() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.UNAVAILABLE, "蓝牙未开启");

        assertEquals(IHudController.STATE_ERROR, c.connectionState());
        assertEquals("蓝牙未开启", listener.errors.get(0));
    }

    @Test
    public void idleChannelMovesToDisconnected() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");
        spp.emit(HudChannel.State.IDLE, "断开");

        assertEquals(IHudController.STATE_DISCONNECTED, c.connectionState());
        assertFalse(c.isConnected());
    }

    @Test
    public void stopDisconnectsAndIsIdempotent() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        c.stop();
        assertEquals(IHudController.STATE_DISCONNECTED, c.connectionState());
        assertFalse(c.isConnected());
        assertTrue(spp.closeCount >= 1);

        c.stop(); // 再停一次不能炸
        assertEquals(IHudController.STATE_DISCONNECTED, c.connectionState());
    }

    @Test
    public void staleChannelCallbackAfterStopIsIgnored() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        HudChannel.Listener stale = spp.lastListener;
        c.stop();
        int before = listener.states.size();

        // 旧通道在 stop 之后才回调：不能把状态改回 CONNECTED
        stale.onState(HudChannel.State.READY, "迟到的回调");

        assertEquals(IHudController.STATE_DISCONNECTED, c.connectionState());
        assertEquals("过期回调不应再触发状态通知", before, listener.states.size());
    }

    @Test
    public void startWhileConnectedReusesChannelInsteadOfReconnecting() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        RecordingListener second = new RecordingListener();
        c.start(second);

        assertEquals("已连接时只换监听者，不重连", 1, spp.connectCount);
        assertEquals("新监听者要立刻拿到当前状态",
                Integer.valueOf(IHudController.STATE_CONNECTED), second.states.get(0));
    }

    // ---------- 下发 ----------

    @Test
    public void sendForwardsToChannelWhenConnected() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        byte[] frame = {1, 2, 3};
        c.send(frame);

        assertEquals(1, spp.sent.size());
        assertEquals(3, spp.sent.get(0).length);
        assertTrue(listener.errors.isEmpty());
    }

    @Test
    public void sendWhenDisconnectedReportsErrorWithoutTouchingChannel() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);

        c.send(new byte[]{1});

        assertTrue(spp.sent.isEmpty());
        assertEquals(1, listener.errors.size());
        assertTrue(listener.errors.get(0).contains("未连接"));
    }

    @Test
    public void sendEmptyFrameIsRejected() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        c.send(null);
        c.send(new byte[0]);

        assertTrue(spp.sent.isEmpty());
        assertEquals(2, listener.errors.size());
    }

    @Test
    public void sendFailureIsReportedNotSwallowed() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");
        spp.failSendWith = new java.io.IOException("管道断了");

        c.send(new byte[]{1});

        assertEquals(1, listener.errors.size());
        assertTrue(listener.errors.get(0).contains("下发失败"));
    }

    // ---------- 入站 ----------

    @Test
    public void inboundBytesAreParsedAndDeliveredToListener() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        c.feedInbound(HudProtocol.encode(HudProtocol.TYPE_LANE, 3, new byte[]{7, 8}));

        assertEquals(1, listener.inbound.size());
        HudMessage m = listener.inbound.get(0);
        assertEquals(HudProtocol.TYPE_LANE, m.type());
        assertEquals(3, m.seq());
        assertEquals(2, m.length());
    }

    @Test
    public void inboundHalfFrameIsHeldUntilCompleted() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_NAV, 1, new byte[]{1, 2, 3});
        c.feedInbound(frame, 0, 4);
        assertTrue("半帧不该产出消息", listener.inbound.isEmpty());

        c.feedInbound(frame, 4, frame.length - 4);
        assertEquals(1, listener.inbound.size());
    }

    @Test
    public void stopResetsParserSoReconnectDoesNotCarryGarbage() {
        HudController c = controller(19, SPP, BLE);
        c.start(listener);
        spp.emit(HudChannel.State.READY, "ok");

        byte[] frame = HudProtocol.encode(HudProtocol.TYPE_LANE, 1, new byte[10]);
        c.feedInbound(frame, 0, 5);
        c.stop();

        assertEquals(0, c.parser().pendingBytes());
        assertTrue(listener.inbound.isEmpty());
    }

    // ---------- 工具 ----------

    private HudController controller(int sdk, String sppAddr, String bleAddr) {
        ICapabilityGate gate = CapabilityGate.forTest(sdk);
        HudController.ChannelFactory factory = new HudController.ChannelFactory() {
            @Override
            public HudChannel createSpp() {
                return spp;
            }

            @Override
            public HudChannel createBle() {
                return ble;
            }
        };
        // 同步派发 + 同步执行：单测里不引入 Handler 与线程，断言可以直接写
        HudController.MainDispatcher direct = new HudController.MainDispatcher() {
            @Override
            public void post(Runnable r) {
                r.run();
            }
        };
        HudController.Worker inline = new HudController.Worker() {
            @Override
            public void execute(Runnable r) {
                r.run();
            }
        };
        return new HudController(gate, factory, direct, inline, sppAddr, bleAddr);
    }

    /** 假通道：记录调用，并把状态回调暴露给测试手动触发。 */
    private static final class FakeChannel implements HudChannel {
        private State state = State.IDLE;
        private Listener lastListener;
        int connectCount;
        int closeCount;
        String lastTarget;
        Exception failSendWith;
        final List<byte[]> sent = new ArrayList<byte[]>();

        @Override
        public State state() {
            return state;
        }

        @Override
        public int mtu() {
            return Chunker.DEFAULT_MTU;
        }

        @Override
        public void connect(String target, Listener l) {
            connectCount++;
            lastTarget = target;
            lastListener = l;
            state = State.CONNECTING;
        }

        @Override
        public int send(byte[] data) throws Exception {
            if (failSendWith != null) {
                throw failSendWith;
            }
            sent.add(data.clone());
            return 1;
        }

        @Override
        public void disconnect() {
            state = State.IDLE;
        }

        @Override
        public void close() {
            closeCount++;
            state = State.IDLE;
        }

        void emit(State s, String detail) {
            state = s;
            if (lastListener != null) {
                lastListener.onState(s, detail);
            }
        }
    }

    /** 记录所有回调。 */
    private static final class RecordingListener implements IHudController.Listener {
        final List<Integer> states = new ArrayList<Integer>();
        final List<HudMessage> inbound = new ArrayList<HudMessage>();
        final List<String> errors = new ArrayList<String>();

        @Override
        public void onStateChanged(int state) {
            states.add(state);
        }

        @Override
        public void onInbound(HudMessage msg) {
            inbound.add(msg);
        }

        @Override
        public void onError(String reason) {
            errors.add(reason);
        }
    }
}
