package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>它回答的是「这台车上本应用到底拿到了哪一档窗口权限」</b>，
 * 而不是「系统支持哪些窗口类型」。差别在于：系统永远支持 {@code TYPE_STATUS_BAR}，
 * 但本应用永远加不了那个窗口——探测要报的是<b>后者</b>，
 * 否则界面会写一句让用户白高兴的话。
 *
 * <p><b>三档而不是两档</b>：中间那一档是「能加自己的覆盖层，但拿不到别的系统窗口」，
 * 那正是绝大多数车机上本应用的真实处境。把它与「什么都不能加」合成一档，
 * 会让一个明明能挂悬浮球的车上写着「本机不支持浮窗」。
 *
 * <p><b>为什么探测结果带一个 {@code detail} 字符串</b>：三档之外还有一件用户最该知道的事——
 * 「我拿到的权限叫什么、怎么申请」。档位给机器判，detail 给人看，两者不互相顶替。
 *
 * <p>零 Android import 的纯值对象；真正的系统探测在
 * {@code floatball/AndroidWindowController}。
 */
public final class SystemWindowProbe {

    /** 一档都不行：连本应用的覆盖层都加不了（没授悬浮窗权限 / 固件裁掉了）。 */
    public static final int TIER_NONE = 0;

    /**
     * 只能加应用覆盖层：{@code TYPE_APPLICATION_OVERLAY}（26+）/ {@code TYPE_SYSTEM_ALERT}
     * （更低）。<b>这是本工程在目标车机上的正常档</b>。
     */
    public static final int TIER_OVERLAY_ONLY = 1;

    /**
     * 能拿到覆盖层之外的窗口类型（系统窗口档）。
     *
     * <p>本工程<b>在目标车机上从未观测到这一档</b>：它要平台签名 + 系统在 ROM 里放行。
     * 探测会如实报告观测结果；若某台车真的给了，界面会从置灰变成说明——
     * 这条路径<b>不需要改代码</b>，只需要换一个 {@link IWindowController} 实现。
     */
    public static final int TIER_SYSTEM_WINDOWS = 2;

    private final int tier;
    private final String detail;

    /**
     * @param tier   {@link #TIER_NONE} / {@link #TIER_OVERLAY_ONLY} / {@link #TIER_SYSTEM_WINDOWS}
     * @param detail 给人看的一句话；null 按空串处理，绝不返回 null 给界面
     */
    public SystemWindowProbe(int tier, String detail) {
        this.tier = normalize(tier);
        this.detail = detail == null ? "" : detail;
    }

    /**
     * 「什么都不能加」那一档（本工程在无悬浮窗授权时的如实结果）。
     *
     * @param detail 原因
     */
    public static SystemWindowProbe none(String detail) {
        return new SystemWindowProbe(TIER_NONE, detail);
    }

    /**
     * 「只能加应用覆盖层」那一档（绝大多数车机上的真实结果）。
     *
     * @param detail 补充说明
     */
    public static SystemWindowProbe overlayOnly(String detail) {
        return new SystemWindowProbe(TIER_OVERLAY_ONLY, detail);
    }

    /** 档位。 */
    public int tier() {
        return tier;
    }

    /** 给人看的那一句话。 */
    public String detail() {
        return detail;
    }

    /** 能不能加至少一种浮窗。 */
    public boolean canOverlay() {
        return tier >= TIER_OVERLAY_ONLY;
    }

    /** 能不能拿到覆盖层以外的系统窗口类型。 */
    public boolean canTouchSystemWindows() {
        return tier >= TIER_SYSTEM_WINDOWS;
    }

    /** 越界档位落到 {@link #TIER_NONE}：宁可判「什么都不能加」，也不误报能改系统窗口。 */
    private static int normalize(int tier) {
        if (tier == TIER_NONE || tier == TIER_OVERLAY_ONLY || tier == TIER_SYSTEM_WINDOWS) {
            return tier;
        }
        return TIER_NONE;
    }

    @Override
    public String toString() {
        return "SystemWindowProbe{tier=" + tier + ", detail=" + detail + "}";
    }
}
