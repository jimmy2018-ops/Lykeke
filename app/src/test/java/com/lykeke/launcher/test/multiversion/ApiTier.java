package com.lykeke.launcher.test.multiversion;

/**
 *
 * <p><b>为什么需要这个枚举，而不是到处写 {@code forTest(19)}</b>：派单要求
 * 「把任一用例放到指定 API 档下跑」，且每档至少 5 条关键路径断言。若每个用例
 * 各自写死数字，档位一变就要改几十处，而且「到底验了哪几档」这件事在代码里看不出来。
 * 收成一个枚举后，档位清单只有一处，遍历它就能保证<b>每档都真的被跑到</b>。
 *
 * <p><b>为什么只有这五档</b>：它们不是随便挑的，每一档都是本工程能力门里某一条
 * 门槛的<b>边界值或边界两侧</b>：
 * <ul>
 *   <li>{@link #API_19}——CS11 安卓车机，项目硬件下限，全部「旧版分支」的起点；</li>
 *   <li>{@link #API_21}——BLE 现代扫描 / 媒体会话 / RippleDrawable / 最近任务旧手段的<b>上限外侧</b>；</li>
 *   <li>{@link #API_23}——运行时权限 / Settings.canDrawOverlays 门槛；</li>
 *   <li>{@link #API_26}——通知渠道 / AudioFocusRequest / TYPE_APPLICATION_OVERLAY 门槛；</li>
 *   <li>{@link #API_28}——本项目 targetSdk，也是签名读取 GET_SIGNING_CERTIFICATES 的边界。</li>
 * </ul>
 *
 * <p><b>它不参与生产判定</b>：本枚举只在 {@code src/test} 下，不进 APK。
 * 生产侧的能力判定仍然只由 {@code domain/CapabilityGate} 回答。
 */
enum ApiTier {

    /** Android 4.4 / API 19：CS11 安卓车机，不可上抬的硬件下限。 */
    API_19(19, "4.4"),

    /** Android 5.0 / API 21：BLE 现代扫描、媒体会话、RippleDrawable 的门槛。 */
    API_21(21, "5.0"),

    /** Android 6.0 / API 23：运行时权限与悬浮窗授权模型的起点。 */
    API_23(23, "6.0"),

    /** Android 8.0 / API 26：通知渠道、AudioFocusRequest、应用覆盖层窗口的起点。 */
    API_26(26, "8.0"),

    /** Android 9 / API 28：本项目 targetSdk。 */
    API_28(28, "9");

    private final int sdkInt;
    private final String androidVersion;

    ApiTier(int sdkInt, String androidVersion) {
        this.sdkInt = sdkInt;
        this.androidVersion = androidVersion;
    }

    /** 系统版本号，直接交给 {@code CapabilityGate.forTest}。 */
    int sdkInt() {
        return sdkInt;
    }

    /** 对应的安卓版本号（只有两段数字，给断言失败时的人话用）。 */
    String androidVersion() {
        return androidVersion;
    }

    /**
     * 该档是否已达到某个门槛。
     *
     * <p>只用来在断言里<b>表达期望</b>（「这一档够不够 26」），
     * 绝不代替生产代码里的能力门判定——那样就成了用测试重写一遍被测逻辑。
     *
     * @param threshold 门槛版本号
     * @return true 表示本档的版本号大于等于门槛
     */
    boolean atLeast(int threshold) {
        return sdkInt >= threshold;
    }

    @Override
    public String toString() {
        return "API " + sdkInt + "（安卓 " + androidVersion + "）";
    }
}
