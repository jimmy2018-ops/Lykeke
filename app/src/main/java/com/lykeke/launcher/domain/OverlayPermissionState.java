package com.lykeke.launcher.domain;

import com.lykeke.launcher.R;

/**
 *
 * <hr>
 * <b>一次性</b>提示条，看完（或点「知道了」）就再也不出现。用户事后进设置想确认
 * 「到底授权了没有」，界面上没有一处写这件事——工具箱那一格写的
 * {@code floatball/FloatBallAccess} 答的是「球此刻该不该在屏上」，
 * 它把「用户关掉了球」与「系统没给授权」混在同一句里，读的人分不出是哪一个。
 *
 * <p><b>与 {@link FloatBallAccess} 的分工</b>（两者都不删）：
 * <ul>
 *   <li>{@code FloatBallAccess} 答「<b>球现在该不该在屏上</b>」——输入是「授权 × 用户开关」，
 *       用户关掉就是 OFF，那一格给的是启停按钮；</li>
 *   <li>本类答「<b>系统这一侧放不放行</b>」——输入只有探测结果，与用户开关无关。
 *       它是设置页那一行常驻状态的唯一判据，也是「去授权」按钮该不该出现的判据。</li>
 * </ul>
 * 两份判据各自只回答一个问题，不互相代替：用户关着球但已授权时，
 * 状态行写「已授权」是<b>事实</b>，旁边那个按钮仍是「打开」——这两句并不矛盾。
 *
 * <p><b>为什么必须有 UNKNOWN 这一档</b>：{@code Settings.canDrawOverlays} 是 API 23 才有的
 * 静态方法。19~22 上系统<b>没有</b>「按应用授予悬浮窗权限」这个模型，
 * {@link OverlayPermission#canDrawOverlays} 在那里返回 {@code true} 是
 * <b>我们这边的默认假设</b>（{@code TYPE_SYSTEM_ALERT} 装机预授权），不是系统的答复。
 * 界面上把它写成「已授权」等于声称「我们问过系统，系统说可以」——那是假的。
 * 同理，定制固件把那个方法实现成抛 {@code SecurityException} 时我们也<b>拿不到</b>答案。
 * 这两种情况一起进 {@link #UNKNOWN}，文案照实写「无法判定」，不给会把人领偏的指路。
 *
 * <p><b>零 Android import</b>：本类不碰 {@code Build} / {@code Context} / {@code View}，
 * 分档只吃「系统版本 + 一个布尔」两个入参（版本按 {@code 项目约定.md} 的裁决作入参注入，
 * 不直读 {@code SDK_INT}），于是三档映射与降级跳转目标都能在纯 JVM 单测里逐格钉死。
 * 探测本身（问系统）留在平台层 {@link OverlayPermission}。
 */
public final class OverlayPermissionState {

    /** 系统从这一档起才有「按应用查询悬浮窗授权」的接口（API 23 / M）。 */
    public static final int QUERY_API_LEVEL = 23;

    /** 系统明确放行：可以画悬浮窗。 */
    public static final int GRANTED = 0;

    /** 系统明确拒绝：画不出来，界面要给一条「去授权」的路。 */
    public static final int DENIED = 1;

    /** 拿不到状态（这一档系统没有查询接口 / 探测抛异常）：照实说，不猜。 */
    public static final int UNKNOWN = 2;

    /** 「去授权」按下去落到系统悬浮窗授权页。 */
    public static final int TARGET_OVERLAY_PAGE = 0;

    /** 本机没有悬浮窗授权页，降级到「本应用详情」页（那一页至少能找到权限入口）。 */
    public static final int TARGET_APP_DETAILS = 1;

    /** 连应用详情页都起不来：不给按钮，只给手动路径的文字。 */
    public static final int TARGET_NONE = 2;

    private OverlayPermissionState() {
    }

    /**
     * 三档判据（唯一入口）。
     *
     * <p><b>为什么版本号是入参而不是自己读</b>：{@code 项目约定.md} 的第 152 条裁决——
     * 业务层纯函数要分档时把 {@code sdkInt} 注入，由调用方从能力门或平台层传值。
     * 于是本类在纯 JVM 里能逐档跑，也不必为它起模拟器。
     *
     * @param sdkInt           本机 API 等级（调 {@code Build.VERSION.SDK_INT} 取得，只在平台层读）
     * @param canDrawOverlays  系统给的答复；只有 {@code sdkInt >= 23} 时这个值才有意义
     * @return {@link #GRANTED} / {@link #DENIED} / {@link #UNKNOWN}
     */
    public static int of(int sdkInt, boolean canDrawOverlays) {
        return of(sdkInt >= QUERY_API_LEVEL, canDrawOverlays);
    }

    /**
     * 同上，把「这一档到底有没有查询接口」直接给出来（探测抛异常时用）。
     *
     * @param queryAvailable   这次到底有没有拿回一个可信答案（版本够 + 没抛异常）
     * @param canDrawOverlays  {@code queryAvailable} 为真时，系统给的答复
     * @return {@link #GRANTED} / {@link #DENIED} / {@link #UNKNOWN}
     */
    public static int of(boolean queryAvailable, boolean canDrawOverlays) {
        if (!queryAvailable) {
            return UNKNOWN;
        }
        return canDrawOverlays ? GRANTED : DENIED;
    }

    /**
     * 「去授权」该去哪一页（三档降级）。
     *
     * <p>顺序是先专页、再应用详情、最后不给按钮：
     * <ol>
     *   <li>本机真有 {@code ACTION_MANAGE_OVERLAY_PERMISSION} 那一页 → 打开它（最省事）；</li>
     *   <li>固件把那一页裁了 → 退到<b>本应用详情</b>页。用户在那里翻得到「权限」，
     *       比在设置首页里大海捞针强；这也是 19~22 上车机上唯一还能走的一步；</li>
     *   <li>连应用详情也解析不到 → {@link #TARGET_NONE}，界面不画按钮、只写手动路径。
     * </ol>
     *
     * <p><b>只有明确「未授权」才给路</b>：已授权时不看后两个布尔（那时候不该有「去授权」）；
     * 无法判定时也不给——我们连该不该授权都不知道，把人送去那一页只会让他乱改开关。
     *
     * @param state               {@link #of} 的返回值
     * @param overlayPageExists   本机有没有悬浮窗授权页（实测，不猜版本号）
     * @param appDetailsExists    本机有没有应用详情页（实测）
     * @return {@link #TARGET_OVERLAY_PAGE} / {@link #TARGET_APP_DETAILS} / {@link #TARGET_NONE}
     */
    public static int grantTargetOf(int state, boolean overlayPageExists, boolean appDetailsExists) {
        if (state != DENIED) {
            return TARGET_NONE;
        }
        if (overlayPageExists) {
            return TARGET_OVERLAY_PAGE;
        }
        return appDetailsExists ? TARGET_APP_DETAILS : TARGET_NONE;
    }

    /**
     * 设置页那一行常驻状态该写什么。
     *
     * <p><b>不承诺「一定能开」</b>：三条文案只说「现在是什么」「下一步在哪」，
     * 不写「打开后即可正常使用」这类保证——开关在系统那一侧，
     * 我们能做的是把用户送到那一页，做不到替他按下开关。
     * {@link #UNKNOWN} 那一句照实写「无法判定」。
     *
     * @param state       {@link #of} 的返回值
     * @param grantTarget {@link #grantTargetOf} 的返回值（决定「点按钮」还是「手动走」）
     * @return 可直接 {@code setText} 的资源 id；越界档位按 {@link #UNKNOWN} 处理
     */
    public static int stateLabelRes(int state, int grantTarget) {
        if (state == GRANTED) {
            return R.string.overlay_state_granted;
        }
        if (state == DENIED) {
            return grantTarget == TARGET_OVERLAY_PAGE
                    ? R.string.overlay_state_denied
                    : R.string.overlay_state_denied_manual;
        }
        return R.string.overlay_state_unknown;
    }

    /**
     * 这一档要不要给「去授权」按钮（宿主据此显示 / 隐藏那一枚）。
     *
     * <p><b>按钮只有一枚</b>：设置页那一格里未授权时正下方那枚动作按钮本来就是「去授权」，
     * 「这一档该不该有那个动作」，按钮本身归 {@code floatball/FloatBallTileBinder}。
     *
     * @param state       {@link #of} 的返回值
     * @param grantTarget {@link #grantTargetOf} 的返回值
     * @return true 表示有路可走、动作该出现
     */
    public static boolean showsGrantAction(int state, int grantTarget) {
        return state == DENIED && grantTarget != TARGET_NONE;
    }
}
