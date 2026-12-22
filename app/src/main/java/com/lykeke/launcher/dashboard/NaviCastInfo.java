package com.lykeke.launcher.dashboard;

/**
 * 一次导航投屏摘要（不可变值对象，domain 层）。
 *
 * <p>字段口径见 {@code docs/820A仪表投屏架构.md} §2.2：距离单位米、{@code eta} 是剩余
 * <b>秒数</b>（不是绝对时刻），与 {@code INaviInteraction.updateETA(int seconds)} 一致，
 * 避免二次换算引入时区问题。
 *
 * <p><b>「未知」用负数表达</b>：距离与剩余时间 {@code < 0} 表示无数据，不填 0 冒充
 * 「已到达」。{@code turnSvg} 为 null 表示不推图形。
 */
public final class NaviCastInfo {

    /** 未导航。 */
    public static final int STATUS_IDLE = 0;

    /** 导航中。 */
    public static final int STATUS_NAVIGATING = 1;

    /** 未知数值：距离、剩余时间统一用 -1，避免与合法的 0 混淆。 */
    public static final long UNKNOWN = -1L;

    /** 导航状态：{@link #STATUS_IDLE} / {@link #STATUS_NAVIGATING}。 */
    public final int status;

    /** 转向箭头编号；0 = 无（仪表显示缺省箭头）。 */
    public final int turnId;

    /** 转向箭头 SVG；null = 不推。 */
    public final String turnSvg;

    /** 下一引导点路名；空串 = 无，不为 null。 */
    public final String nextRoadName;

    /** 到下一引导点距离（米）；{@link #UNKNOWN} = 未知。 */
    public final long distToNext;

    /** 到终点剩余距离（米）；{@link #UNKNOWN} = 未知。 */
    public final long distToDest;

    /** 剩余时间（秒）；{@link #UNKNOWN} = 未知。 */
    public final long eta;

    public NaviCastInfo(int status, int turnId, String turnSvg, String nextRoadName,
                        long distToNext, long distToDest, long eta) {
        this.status = status;
        this.turnId = turnId;
        this.turnSvg = turnSvg;
        this.nextRoadName = nextRoadName != null ? nextRoadName : "";
        this.distToNext = distToNext;
        this.distToDest = distToDest;
        this.eta = eta;
    }

    /** 未导航空包：状态 0、箭头 0、无路名、三项数值未知。 */
    public static NaviCastInfo idle() {
        return new NaviCastInfo(STATUS_IDLE, 0, null, "", UNKNOWN, UNKNOWN, UNKNOWN);
    }
}
