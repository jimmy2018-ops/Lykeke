package com.lykeke.launcher.hud;

import android.content.Context;

import com.lykeke.launcher.R;

/**
 * HUD 自绘图的配色（不可变值对象，只读）。
 *
 * <p><b>为什么需要它</b>：{@link Lane#placeholder} 与 {@link Tmc#drawBar} 都是<b>静态合成工具</b>，
 * 没有 {@code Context}，而资源色只有在有 {@code Context} 的地方才解得出来。
 * 所以把「解令牌」这一步交给调用方（都持 {@code Context}），解出来的一套颜色装进本对象再传下去；
 * {@link Lane} / {@link Tmc} 自己不认识 {@code R}，也因此保持纯函数、可在 JVM 上直接单测。
 *
 * <p>本类只装 ARGB 整数，不持 {@code Context}、不持 {@code Resources}，用完即弃。
 * 字段全 {@code final}：配色属于对象的值，不随调用变化，也就没有「谁先初始化」的时序问题。
 *
 * <p><b>零新增颜色</b>：九个值全部映射到 {@code res/values/colors.xml} 的既有令牌。
 */
public final class HudPalette {

    private final int backdrop;
    private final int divider;
    private final int arrow;
    private final int tmcClear;
    private final int tmcSlow;
    private final int tmcJam;
    private final int tmcBlocked;
    private final int tmcUnknown;
    private final int tmcGap;

    /**
     * 从资源解出一套配色。九个令牌全部来自既有色板。
     *
     * @param context 任何可用的 {@code Context}（本对象不持有它）
     */
    public static HudPalette from(Context context) {
        return new HudPalette(context.getResources().getColor(R.color.bg),
                context.getResources().getColor(R.color.muted),
                context.getResources().getColor(R.color.accent),
                context.getResources().getColor(R.color.warn),
                context.getResources().getColor(R.color.hud_tmc_jam),
                context.getResources().getColor(R.color.hud_tmc_blocked),
                context.getResources().getColor(R.color.muted_fg));
    }

    /**
     * @param backdrop   占位车道图底色（{@code bg}）
     * @param divider    车道分隔线（{@code muted}）
     * @param arrow      方向箭头 / TMC 畅通（{@code accent}）
     * @param tmcSlow    TMC 缓行（{@code warn}）
     * @param tmcJam     TMC 拥堵（{@code hud_tmc_jam}）
     * @param tmcBlocked TMC 严重拥堵（{@code hud_tmc_blocked}）
     * @param tmcUnknown TMC 未知（{@code muted_fg}）
     */
    public HudPalette(int backdrop, int divider, int arrow, int tmcSlow, int tmcJam,
                      int tmcBlocked, int tmcUnknown) {
        this.backdrop = backdrop;
        this.divider = divider;
        this.arrow = arrow;
        this.tmcClear = arrow;          // 畅通与箭头同一个强调绿，只留一个入参
        this.tmcSlow = tmcSlow;
        this.tmcJam = tmcJam;
        this.tmcBlocked = tmcBlocked;
        this.tmcUnknown = tmcUnknown;
        this.tmcGap = backdrop;         // 段间分隔线与车道图底色同色，只留一个入参
    }

    /** 占位车道图底色（也是 TMC 段间分隔线色）。 */
    int backdrop() {
        return backdrop;
    }

    /** 车道分隔线色。 */
    int divider() {
        return divider;
    }

    /** 方向箭头色。 */
    int arrow() {
        return arrow;
    }

    /** TMC 畅通。 */
    int tmcClear() {
        return tmcClear;
    }

    /** TMC 缓行。 */
    int tmcSlow() {
        return tmcSlow;
    }

    /** TMC 拥堵。 */
    int tmcJam() {
        return tmcJam;
    }

    /** TMC 严重拥堵。 */
    int tmcBlocked() {
        return tmcBlocked;
    }

    /** TMC 未知。 */
    int tmcUnknown() {
        return tmcUnknown;
    }

    /** TMC 段间 1px 分隔线。 */
    int tmcGap() {
        return tmcGap;
    }
}
