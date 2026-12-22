package com.lykeke.launcher.test.multiversion;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

/**
 *
 * <p><b>为什么不另造一套版本开关</b>：派单明令「能力门已有注入接缝（
 * {@code CapabilityGate} 的 probe / sdkInt），复用它，不要另造一套」。本类因此
 * <b>只做一件事</b>：拿着 {@link ApiTier} 去调既有的
 * {@link CapabilityGate#forTest(int)} / {@link CapabilityGate#forTest(int, IPlatformProbe)}，
 * 把结果交给用例。它自己<b>不含任何阈值</b>——阈值只有一个真相来源，就是
 * {@code domain/CapabilityGate} 里那几张登记表。若在本类里再抄一份阈值，
 * 被测逻辑与被测对象就是同一个东西，测试永远绿。
 *
 * <p><b>它能回答的两类问题</b>：
 * <ol>
 *   <li><b>该档能力门怎么说</b>——{@link #gate()}，逐项 {@code can(FEATURE_X)}；</li>
 *   <li><b>该档该走哪条实现路径</b>——{@link #usesLegacyAudioFocus()} 这类
 *       「路径选择」问题。它们不是把门再判一遍，而是把<b>生产代码里那条 if 的判据</b>
 *       原样复述出来（例如 {@code AudioFocusAgent} 收的是 {@code FEATURE_AUDIO_FOCUS_MODERN}），
 *       好用同一份门去驱动分支断言。</li>
 * </ol>
 *
 * <p><b>不许为测试改生产代码的语义</b>：本类与生产代码的唯一耦合点是那些<b>已经公开</b>的
 * 能力常量与注入工厂，一个 private 字段都没碰、一处反射都没有。
 */
final class MultiApiHarness {

    /** 平台探测结果可注入的假实现：默认全 false，模拟「这台车没有厂商接口」。 */
    private static final class StubProbe implements IPlatformProbe {

        private final boolean vehicle;
        private final boolean xui;
        private final boolean androidCar;
        private final boolean navi;
        private final boolean open;
        private final boolean radio;

        StubProbe(boolean vehicle, boolean xui, boolean androidCar,
                  boolean navi, boolean open, boolean radio) {
            this.vehicle = vehicle;
            this.xui = xui;
            this.androidCar = androidCar;
            this.navi = navi;
            this.open = open;
            this.radio = radio;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return vehicle;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return vehicle ? 0 : IPlatformProbe.VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return vehicle ? "stub.vehicle.VehicleAPI" : null;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return xui;
        }

        @Override
        public boolean hasAndroidCar() {
            return androidCar;
        }

        @Override
        public boolean hasNaviBinder() {
            return navi;
        }

        @Override
        public boolean hasOpenService() {
            return open;
        }

        @Override
        public boolean hasRadioService() {
            return radio;
        }

        @Override
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return false;
        }

        @Override
        public int naviCastOutlet() {
            return IPlatformProbe.NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "stub";
        }

        @Override
        public PlatformType platformType() {
            return PlatformType.UNKNOWN;
        }
    }

    private final ApiTier tier;
    private final ICapabilityGate gate;

    private MultiApiHarness(ApiTier tier, ICapabilityGate gate) {
        this.tier = tier;
        this.gate = gate;
    }

    /**
     * 该档的能力门：<b>不注入探针</b>（等价于「这台车一台厂商接口都没探到」）。
     *
     * <p>这是最保守的一档，也是纯版本能力（1~19 段）的判定环境——那些能力只看
     * {@code SDK_INT}，有没有探针结果都一样。要验 100 段的平台能力请用
     * {@link #withProbe(boolean, boolean, boolean, boolean, boolean, boolean)}。
     */
    static MultiApiHarness at(ApiTier tier) {
        return new MultiApiHarness(tier, CapabilityGate.forTest(tier.sdkInt()));
    }

    /** 同一个 API 档，换成直接给出系统版本号（验门槛两侧的相邻档时用）。 */
    static MultiApiHarness atSdk(int sdkInt) {
        return new MultiApiHarness(null, CapabilityGate.forTest(sdkInt));
    }

    /**
     * 该档 + 一份全 true 的假探针：用来验「版本够不够」而不是「接口在不在」。
     *
     * <p>为什么需要它：平台能力（100 段）的判定是「版本够 <b>且</b> 探针探到」。
     * 只注入全 false 的探针永远得到 false，就分不清是版本低还是接口缺——
     * 拿全 true 的探针对照一次，结论才有意义。
     */
    MultiApiHarness withAllProbeFeatures() {
        return new MultiApiHarness(tier, CapabilityGate.forTest(
                tier.sdkInt(), new StubProbe(true, true, true, true, true, true)));
    }

    /** 该档 + 可逐项指定的假探针。 */
    MultiApiHarness withProbe(boolean vehicle, boolean xui, boolean androidCar,
                              boolean navi, boolean open, boolean radio) {
        return new MultiApiHarness(tier, CapabilityGate.forTest(
                tier.sdkInt(), new StubProbe(vehicle, xui, androidCar, navi, open, radio)));
    }

    /** 该档的能力门。 */
    ICapabilityGate gate() {
        return gate;
    }

    /** 该档的系统版本号（以能力门缓存的值为准，不另存一份）。 */
    int sdkInt() {
        return gate.sdkInt();
    }

    /**
     * 本档是否已达到某个门槛。
     *
     * <p>{@link #atSdk(int)} 造出来的句柄没有 {@link ApiTier}，所以这个判断放在句柄上
     * 而不是只在枚举上——两处都要能用，且只写一处。
     *
     * @param threshold 门槛版本号
     * @return true 表示本档的系统版本号大于等于门槛
     */
    boolean atLeast(int threshold) {
        return sdkInt() >= threshold;
    }

    /** 该档是否具备某项能力——<b>只是转发</b>，判定全在被测的能力门里。 */
    boolean can(int feature) {
        return gate.can(feature);
    }

    // ---------------- 关键路径：生产代码里那条 if 的判据 ----------------

    /**
     * 音频焦点走不走 {@code AudioFocusRequest}（生产判据：
     * {@code cloud/ExoPlayback#focusUsesModernApi} → {@code FEATURE_AUDIO_FOCUS_MODERN}）。
     */
    boolean usesModernAudioFocus() {
        return can(ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN);
    }

    /** 通知要不要按渠道模型构造（生产判据：{@code KeepAliveNotification#hasChannelModel}）。 */
    boolean usesNotificationChannel() {
        return can(ICapabilityGate.FEATURE_NOTIF_CHANNEL);
    }

    /**
     * 悬浮窗窗口类型（生产判据：{@code pip/FloatWindowController} 与
     * {@code floatball/FloatBallService} 都问 {@code FEATURE_PICTURE_IN_PICTURE}）。
     *
     * @return true 表示用 {@code TYPE_APPLICATION_OVERLAY}
     */
    boolean usesApplicationOverlay() {
        return can(ICapabilityGate.FEATURE_PICTURE_IN_PICTURE);
    }

    /** 要不要现场申请运行时权限（生产判据：业务功能点 1009 → {@code FEATURE_RUNTIME_PERM}）。 */
    boolean needsRuntimePermission() {
        return can(ICapabilityGate.FEATURE_RUNTIME_PERM);
    }

    /**
     * 按 package 识别前台应用走哪一档（生产判据：{@code data/AndroidForegroundProbe}
     * 构造期那两个布尔）。
     *
     * @return {@link #RECENT_NONE} / {@link #RECENT_LEGACY} / {@link #RECENT_MODERN}
     */
    int recentTaskPath() {
        if (can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY)) {
            return RECENT_LEGACY;
        }
        return can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN) ? RECENT_MODERN : RECENT_NONE;
    }

    /** 两条手段都够不着（API 21 就是这一档）：如实返回「不可知」。 */
    static final int RECENT_NONE = 0;

    /** {@code ActivityManager.getRunningTasks} 那一档（API 19~20）。 */
    static final int RECENT_LEGACY = 1;

    /** {@code UsageStatsManager.queryEvents} 那一档（API 22+）。 */
    static final int RECENT_MODERN = 2;

    @Override
    public String toString() {
        return tier == null ? "API " + sdkInt() : tier.toString();
    }
}
