package com.lykeke.launcher.theme;

/**
 * 一套主题色（domain 层不可变值对象）。
 *
 * <p>六个 ARGB 整数字段就是「一套主题色」的全部内容：主色、页面背景、卡片底色、
 * 强调色、主文字、次要文字。不含资源 id、不含中文字面量——domain 层不认识
 * {@code R.color}，ui 层（{@link com.lykeke.launcher.desktop.LauncherTheme}）拿整数直接上色。
 *
 * <p><b>只有日夜两档</b>：车机要的是白天看得清、夜里不刺眼，不需要多种色调，
 * 所以色值收敛成 {@link #dayColors()} / {@link #nightColors()} 两个常量工厂，
 * 没有预设维度，也没有用户调色入口。不可变：改色一律换成新的一套，
 * {@link #equals(Object)} 按六色比较，可直接用于「颜色没变就不重绘」的去重判定。
 */
public final class ThemeColors {

    /**
     * 日间：浅底深字，强光下车内可读。
     *
     * （{@code 0xFFF2F3F5}）上分别只有 3.11:1 与 4.30:1，正文档读不出来。两者分别对齐到
     * {@code colors.xml} 的 {@code text_muted_light(#4B5563)} 与 {@code accent_blue_day(#1E40AF)}，
     * 页根 6.81:1 / 7.86:1。本类与 {@code colors.xml} 是否还一致，由
     * {@code theme/ThemeColorsPaletteTest} 逐值核对——同一个颜色只允许有一个数值。
     */
    private static final ThemeColors DAY = new ThemeColors(
            0xFF2A6FDB, 0xFFF2F3F5, 0xFFFFFFFF, 0xFF2A6FDB, 0xFF1A1A1A, 0xFF4B5563);

    /**
     * 夜间：深底浅字，暗环境零眩光。
     *
     * 对齐到 {@code colors.xml} 的 {@code fg_secondary_night(#BCC8D4)}，最坏 4.93:1。
     */
    private static final ThemeColors NIGHT = new ThemeColors(
            0xFF3B82F6, 0xFF0A0D14, 0xFF141923, 0xFF22C55E, 0xFFE2E8F0, 0xFFBCC8D4);

    private final int primary;
    private final int background;
    private final int surface;
    private final int accent;
    private final int textPrimary;
    private final int textSecondary;

    /**
     * @param primary       主色，用于标题栏、进度、品牌点缀
     * @param background    页面背景，铺满桌面根容器
     * @param surface       卡片 / 面板底色
     * @param accent        强调色，焦点框与高亮
     * @param textPrimary   主文字
     * @param textSecondary 次要文字
     */
    public ThemeColors(int primary, int background, int surface, int accent,
                       int textPrimary, int textSecondary) {
        this.primary = primary;
        this.background = background;
        this.surface = surface;
        this.accent = accent;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
    }

    /** 日间档配色：浅底深字。 */
    public static ThemeColors dayColors() {
        return DAY;
    }

    /** 夜间档配色：深底浅字。 */
    public static ThemeColors nightColors() {
        return NIGHT;
    }

    public int background() { return background; }

    public int surface() { return surface; }

    /**
     * 主色（标题栏 / 进度 / 品牌点缀）。
     *
     * 其余五个字段必须原样带过去。没有这个口子时，构造新实例只能把 {@code primary}
     * 也填成强调色——那会让「出厂档」读回来的值与 {@link #nightColors()} 不相等，
     * 而 {@code ui/PageNightMode} 正是靠这个相等判断当前是日间还是夜间。
     */
    public int primary() { return primary; }

    public int accent() { return accent; }

    public int textPrimary() { return textPrimary; }

    public int textSecondary() { return textSecondary; }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ThemeColors)) {
            return false;
        }
        ThemeColors other = (ThemeColors) o;
        return primary == other.primary && background == other.background
                && surface == other.surface && accent == other.accent
                && textPrimary == other.textPrimary && textSecondary == other.textSecondary;
    }

    @Override
    public int hashCode() {
        int h = primary;
        h = 31 * h + background;
        h = 31 * h + surface;
        h = 31 * h + accent;
        h = 31 * h + textPrimary;
        h = 31 * h + textSecondary;
        return h;
    }
}
