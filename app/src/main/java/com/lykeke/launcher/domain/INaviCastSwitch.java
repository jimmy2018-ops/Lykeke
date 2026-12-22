package com.lykeke.launcher.domain;

/**
 *
 * <p><b>为什么需要这个接口</b>：方控动作 {@code ACTION_NAVI_CAST} 要的是一个<b>能下发</b>的
 * 投屏开关，而不是「能收到导航数据」。收数据走的是高德广播（只读订阅），发开关走的是
 * 仪表投屏接口（{@code DimInteraction}）。两者能力完全不同，不能混为一谈——
 *
 * <p>本接口由持有 {@code IDashboardCast} 的编排方实现（{@code desktop/DashboardCastHost}），
 * {@code keys/} 层只调这里，不碰反射、不碰 View。
 *
 * <p><b>不可用时必须诚实</b>：{@link #isAvailable()} 为 false 时，设置页不把这个动作列进可选清单。
 */
public interface INaviCastSwitch {

    /** 本机有没有一条真能下发的投屏出口。 */
    boolean isAvailable();

    /** 此刻投屏是否开着。 */
    boolean isCasting();

    /**
     * 开关一次。
     *
     * @return 执行后的开态；{@link #isAvailable()} 为 false 时返回 false 且不改变任何状态
     */
    boolean toggle();
}
