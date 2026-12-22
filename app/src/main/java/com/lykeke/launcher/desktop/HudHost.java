package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.Log;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.hud.HudController;
import com.lykeke.launcher.hud.HudMessage;
import com.lykeke.launcher.hud.HudPalette;
import com.lykeke.launcher.hud.HudPrefsCodec;
import com.lykeke.launcher.hud.HudPrefsStore;
import com.lykeke.launcher.hud.HudProtocol;
import com.lykeke.launcher.hud.HudSettings;
import com.lykeke.launcher.hud.HudSettingsStore;
import com.lykeke.launcher.hud.HudTmcRelay;
import com.lykeke.launcher.hud.IHudController;
import com.lykeke.launcher.hud.IHudSettings;

/**
 * 桌面上的 HUD 接线点。
 *
 * <p>把 {@link HudController} 的生命周期挂到 {@link LauncherActivity}：
 * 进桌面时起连接，退桌面时停，中间把回传消息转给关注它的页面。
 * 控制器本身在 hud 包（domain 层），本类只做「谁在什么时机调它」的编排，
 * 不碰蓝牙、不解析字节、不直接读配置。
 *
 * <p>没配 HUD 设备、或用户在设置页关掉了自动连时，{@link #start()} 什么也不做 ——
 * 大多数车机上没有 HUD，不能因为一个选配功能让桌面启动路径多出一次蓝牙连接尝试。
 * 配置读取走 {@link IHudSettings}（domain 契约），本类不 import storage 包。
 *
 * <p>路况色带（{@link HudTmcRelay}）跟着同一个开关走：只有真去连 HUD 时才订阅 TMC 广播，
 * 没配设备的车机上桌面不为一个选配功能多注册一个广播监听。
 */
final class HudHost {

    private static final String TAG = "HudHost";

    /** 回传消息的接收方。目前只有日志用得到。 */
    interface InboundSink {
        void onHudMessage(HudMessage msg);
    }

    private final IHudController controller;
    private final IHudSettings settings;
    /** 路况色带下行中继；没装配时为 null（单测只关心连接生命周期时传 null）。 */
    private final HudTmcRelay relay;
    /** 可调项（亮度 / 限速校正 / 扩展项）；没装配时为 null，此时不下发那一条。 */
    private final HudPrefsStore prefs;
    private InboundSink sink;
    /** 可调项的帧序号：每次下发 +1，HUD 端据此去重。 */
    private int settingsSeq;

    /** 回传消息到达：只记类型与长度，不落任何可识别信息。 */
    private final IHudController.Listener listener = new IHudController.Listener() {
        @Override
        public void onStateChanged(int state) {
            Log.i(TAG, "HUD 状态 " + state);
        }

        @Override
        public void onInbound(HudMessage msg) {
            if (msg == null) {
                return;
            }
            // 学不到就一直不下发色带，绝不拿一个假尺寸去画。
            if (msg.type() == HudProtocol.TYPE_HELLO && relay != null) {
                relay.learnResolution(msg.text());
            }
            if (sink != null) {
                sink.onHudMessage(msg);
            }
        }

        @Override
        public void onError(String reason) {
            Log.w(TAG, "HUD: " + reason);
        }
    };

    private HudHost(IHudController controller, IHudSettings settings, HudTmcRelay relay) {
        this(controller, settings, relay, null);
    }

    private HudHost(IHudController controller, IHudSettings settings, HudTmcRelay relay,
                    HudPrefsStore prefs) {
        this.controller = controller;
        this.settings = settings;
        this.relay = relay;
        this.prefs = prefs;
    }

    /**
     * 生产装配：地址由 hud 包从落盘配置读，没配就不建连接。
     *
     * <p>顺带把路况色带中继挂上同一个控制器：它是桌面 HUD 的第一个下行数据源，
     * 但订阅时机由 {@link #start(Context)} 决定，不是构造时就注册。
     *
     * <p>可调项（{@link HudPrefsStore}）跟着同一条连接走：连上就把当前亮度 / 限速校正 /
     * 扩展项发一遍 —— 那三样是「HUD 端怎么显示」，用户改完就生效不该等到下次点保存。
     */
    static HudHost create(Context context) {
        ICapabilityGate gate = CapabilityGate.getInstance();
        String spp = HudSettings.sppAddress(context);
        String ble = HudSettings.bleAddress(context);
        IHudController controller = new HudController(context, gate, spp, ble);
        return new HudHost(controller, null, new HudTmcRelay(controller,
                AmapBridge.getInstance(context), HudPalette.from(context)),
                HudPrefsStore.create(context));
    }

    /** 供单测替换控制器与配置；不装配路况色带中继。 */
    static HudHost create(IHudController controller, IHudSettings settings) {
        return new HudHost(controller, settings, null);
    }

    /** 供单测替换控制器、配置与路况色带中继。 */
    static HudHost create(IHudController controller, IHudSettings settings, HudTmcRelay relay) {
        return new HudHost(controller, settings, relay);
    }

    /** 供单测替换控制器、配置、路况色带中继与可调项存储口。 */
    static HudHost create(IHudController controller, IHudSettings settings, HudTmcRelay relay,
                          HudPrefsStore prefs) {
        return new HudHost(controller, settings, relay, prefs);
    }

    void setSink(InboundSink sink) {
        this.sink = sink;
    }

    /**
     * 桌面可见时调用。没配设备或用户关掉了自动连就跳过，不进连接状态。
     *
     * <p>两个条件缺一不连：有地址（否则 {@link HudController} 只会报错）、
     * 自动连开关为真（用户显式关掉时不连，但地址保留，随时能再打开）。
     *
     * @param context 宿主上下文；只在没注入配置时用来就地装配一份
     */
    void start(Context context) {
        IHudSettings config = configOf(context);
        if (config == null) {
            return;
        }
        IHudSettings.HudConfig snapshot = config.load();
        if (!snapshot.autoConnect) {
            return;
        }
        if (snapshot.sppAddress.isEmpty() && snapshot.bleAddress.isEmpty()) {
            return;
        }
        controller.start(listener);
        if (relay != null) {
            relay.start();
        }
        pushPrefs();
    }

    /**
     *
     * <p>三个值各改一次就各下发一次会让链路抖，所以只在「连接建立后」与「页面改完」两个时机
     * 各发一整份 —— {@link HudPrefsCodec} 把三样编成同一帧的四个字节。
     *
     * <p>没连上时什么都不发：{@link IHudController#send} 会报「未连接」，
     * 那条错误对用户是噪音（他并没有做任何操作）。
     *
     * @return true 表示确实排进了下发队列
     */
    boolean pushPrefs() {
        if (prefs == null || !controller.isConnected()) {
            return false;
        }
        controller.send(HudPrefsCodec.encodeFrame(prefs.load(), settingsSeq++));
        return true;
    }

    /**
     * 取配置契约。
     *
     * <p>生产路径先用 {@link HudSettings#hasAnyAddress} 做一次最便宜的判断：
     * 大多数车机上没有 HUD，没配设备就到此为止，连配置对象都不建 —— 桌面启动路径
     * 不能因为一个选配功能多出无谓的构造。单测注入的配置直接返回。
     */
    private IHudSettings configOf(Context context) {
        if (settings != null) {
            return settings;
        }
        if (context == null || !HudSettings.hasAnyAddress(context)) {
            return null;
        }
        return HudSettingsStore.create(context);
    }

    /** 桌面销毁时调用，可重复。 */
    void stop() {
        if (relay != null) {
            relay.close();
        }
        controller.stop();
    }

    boolean isConnected() {
        return controller.isConnected();
    }

    int state() {
        return controller.connectionState();
    }

    IHudController controller() {
        return controller;
    }
}
