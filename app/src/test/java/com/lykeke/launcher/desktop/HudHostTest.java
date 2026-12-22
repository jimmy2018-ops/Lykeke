package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.amap.IAmapBridge;
import com.lykeke.launcher.hud.HudMessage;
import com.lykeke.launcher.hud.HudPalette;
import com.lykeke.launcher.hud.HudProtocol;
import com.lykeke.launcher.hud.HudSettingsStore;
import com.lykeke.launcher.hud.HudTmcRelay;
import com.lykeke.launcher.hud.IHudController;
import com.lykeke.launcher.hud.IHudSettings;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面 HUD 接线单测（P2-1）。
 *
 * <p>补的是这一段缺口：{@code HudHost.start()} 原来只判「有没有地址」，
 * 用户关掉自动连也照样连。现在多一条开关判定，本类把它钉住。
 *
 * <p>控制器换成假实现，不碰蓝牙；配置用内存桩，不碰闪存。
 * {@code start(Context)} 的 context 传 null —— 配置已注入，走的就是注入路径。
 */
public class HudHostTest {

    private static final String SPP = "AA:BB:CC:DD:EE:01";

    /**
     * 中继用的配色桩：本类只验「订阅 / 解绑时机」，色带根本不会被渲染。
     * 这里给一组哨兵值，不引用任何 R.color —— 纯 JVM 单测不该依赖资源表。
     */
    private static final HudPalette TEST_PALETTE = new HudPalette(
            0xFF000001, 0xFF000002, 0xFF000003, 0xFF000004, 0xFF000005, 0xFF000006, 0xFF000007);

    private FakeController controller;
    private FakeSettings settings;

    @Before
    public void setUp() {
        controller = new FakeController();
        settings = new FakeSettings();
    }

    @Test
    public void startsWhenAddressConfiguredAndAutoConnectOn() {
        settings.config = new IHudSettings.HudConfig(SPP, "", true);

        host().start(null);

        assertEquals("配了地址且自动连开着，必须发起连接", 1, controller.startCount);
    }

    @Test
    public void skipsWhenAutoConnectTurnedOff() {
        settings.config = new IHudSettings.HudConfig(SPP, "", false);

        host().start(null);

        assertEquals("用户关掉自动连就不连", 0, controller.startCount);
    }

    @Test
    public void skipsWhenNoAddressConfigured() {
        settings.config = new IHudSettings.HudConfig("", "", true);

        host().start(null);

        assertEquals("没配设备不发起连接", 0, controller.startCount);
    }

    @Test
    public void bleOnlyAddressStillCountsAsConfigured() {
        settings.config = new IHudSettings.HudConfig("", "AA:BB:CC:DD:EE:02", true);

        host().start(null);

        assertEquals("只配了 BLE 地址也要连", 1, controller.startCount);
    }

    @Test
    public void stopReachesTheController() {
        settings.config = new IHudSettings.HudConfig(SPP, "", true);
        HudHost host = host();
        host.start(null);
        host.stop();

        assertEquals(1, controller.stopCount);
    }

    @Test
    public void noSettingsAndNoContextIsANoOp() {
        HudHost host = HudHost.create(controller, null);
        host.start(null);
        assertEquals("配置与上下文都没有时什么都不做", 0, controller.startCount);
    }

    @Test
    public void stateAndConnectionQueryTheController() {
        controller.connected = true;
        controller.state = IHudController.STATE_CONNECTED;
        HudHost host = host();

        assertTrue(host.isConnected());
        assertEquals(IHudController.STATE_CONNECTED, host.state());
    }

    @Test
    public void inboundMessagesReachTheSink() {
        final HudMessage[] received = new HudMessage[1];
        HudHost host = host();
        host.setSink(new HudHost.InboundSink() {
            @Override
            public void onHudMessage(HudMessage msg) {
                received[0] = msg;
            }
        });
        settings.config = new IHudSettings.HudConfig(SPP, "", true);
        host.start(null);
        controller.listener.onInbound(new HudMessage(HudProtocol.TYPE_HELLO, 1, new byte[]{1}));

        assertFalse("回传消息要转给 sink", received[0] == null);
    }

    private HudHost host() {
        return HudHost.create(controller, settings);
    }

    @Test
    public void relayStartsOnlyAfterTheConnectionChecks() {
        settings.config = new IHudSettings.HudConfig(SPP, "", true);
        FakeTmcBridge amap = new FakeTmcBridge();

        HudHost.create(controller, settings, relayOver(amap)).start(null);

        assertEquals("过了地址与自动连两道检查，relay 才订阅 TMC", 1, amap.registerCount);
        assertEquals(1, controller.startCount);
    }

    @Test
    public void relayIsNotStartedWithoutAddress() {
        settings.config = new IHudSettings.HudConfig("", "", true);
        FakeTmcBridge amap = new FakeTmcBridge();

        HudHost.create(controller, settings, relayOver(amap)).start(null);

        assertEquals("没配 HUD 就不为 TMC 多注册一个广播监听", 0, amap.registerCount);
        assertEquals(0, controller.startCount);
    }

    @Test
    public void relayIsNotStartedWhenAutoConnectIsOff() {
        settings.config = new IHudSettings.HudConfig(SPP, "", false);
        FakeTmcBridge amap = new FakeTmcBridge();

        HudHost.create(controller, settings, relayOver(amap)).start(null);

        assertEquals(0, amap.registerCount);
    }

    @Test
    public void stopClosesTheRelaySubscription() {
        settings.config = new IHudSettings.HudConfig(SPP, "", true);
        FakeTmcBridge amap = new FakeTmcBridge();
        HudHost host = HudHost.create(controller, settings, relayOver(amap));
        host.start(null);

        host.stop();

        assertEquals("退桌面要解绑 TMC 订阅（close 里 stop + 关线程池）", 0, amap.listenerCount());
        assertTrue(amap.unregisterCount >= 1);
        assertEquals(1, controller.stopCount);
    }

    @Test
    public void relayIsOptional() {
        settings.config = new IHudSettings.HudConfig(SPP, "", true);
        HudHost host = host();

        host.start(null);
        host.stop();

        assertEquals("没装 relay 的老装配路径照旧能起停", 1, controller.startCount);
        assertEquals(1, controller.stopCount);
    }

    /**
     * 生产构造（控制器 + 桥）装配一个真 relay：{@code HudTmcRelay} 是 final 类，
     * 不能造假子类，所以用假桥观察「有没有被订阅 / 解绑」，
     * 这正是 HudHost 对 relay 的全部职责（订阅时机归 start，关闭归 stop）。
     */
    private HudTmcRelay relayOver(FakeTmcBridge amap) {
        amap.reset();
        return new HudTmcRelay(controller, amap, TEST_PALETTE);
    }

    /** 假高德总线：只数 TMC 订阅次数。 */
    private static final class FakeTmcBridge implements IAmapBridge {
        private final List<TmcListener> tmcListeners = new ArrayList<TmcListener>();
        int registerCount;
        int unregisterCount;

        void reset() {
            tmcListeners.clear();
            registerCount = 0;
            unregisterCount = 0;
        }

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
            if (listener != null && !tmcListeners.contains(listener)) {
                tmcListeners.add(listener);
                registerCount++;
            }
        }

        @Override
        public void unregisterTmcListener(TmcListener listener) {
            if (tmcListeners.remove(listener)) {
                unregisterCount++;
            }
        }

        int listenerCount() {
            return tmcListeners.size();
        }
    }

    /** 假控制器：只记调用次数，不碰蓝牙。 */
    private static final class FakeController implements IHudController {
        int startCount;
        int stopCount;
        boolean connected;
        int state = STATE_DISCONNECTED;
        Listener listener;

        @Override
        public void start(Listener l) {
            listener = l;
            startCount++;
        }

        @Override
        public void stop() {
            stopCount++;
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public int connectionState() {
            return state;
        }

        @Override
        public void send(byte[] frame) {
        }
    }

    /** 假配置：字段直接给，落盘动作不关心。 */
    private static final class FakeSettings implements IHudSettings {
        HudConfig config = new HudConfig("", "", true);

        @Override
        public HudConfig load() {
            return config;
        }

        @Override
        public boolean save(HudConfig c) {
            config = c;
            return true;
        }

        @Override
        public void clear() {
            config = new HudConfig("", "", true);
        }

        @Override
        public int effectiveChannel() {
            return HudSettingsStore.channelOf(config, null);
        }
    }
}
