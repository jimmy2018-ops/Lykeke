package com.lykeke.launcher.theme;

/**
 *
 * <p><b>为什么代码里还要算一遍</b>：{@code 仓库校验闸门} 只查
 * {@code colors.xml} 里那几对固定令牌；本轮新增的色板是<b>运行时可换</b>的，
 * 脚本查不到「用户选了第 7 号之后强调色压夜间卡片是多少」。把 WCAG 公式收在这里，
 * 单测就能逐条断言每一支色都达标——闸门管静态色板，本类管可选色板。
 *
 * <p><b>公式口径</b>：WCAG 2.x 相对亮度 + {@code (L1+0.05)/(L2+0.05)}。
 * 与 {@code check_contrast.py} 逐行一致（同一套 sRGB 线性化分段），
 * 这样脚本算出的数与本类算出的数不会互相打架。
 *
 * <p><b>不调 {@code android.graphics.Color} 的静态方法</b>：单测跑在 JVM 上，
 * {@code android.jar} 的方法是空壳（返回 0）。移位取值既零依赖又更直白，
 * 本类因此连 {@code android.*} 都不用 import。
 */
public final class ColorContrast {

    /** 正文档阈值（WCAG AA）。 */
    public static final double TEXT_MIN = 4.5;

    /** 次要文字 / 状态可见性阈值（项目约定 §4「状态对比度 ≥3:1」）。 */
    public static final double STATE_MIN = 3.0;

    private ColorContrast() {
    }

    /**
     * 两色的对比度。
     *
     * <p>带 alpha 的颜色先按它自己的 alpha 与背景合成——{@code colors.xml} 里
     * 有不少 {@code #33xxxxxx} 这类半透明令牌，不合成会算出「半透明黑 vs 白」这种
     * 没有意义的比值。
     *
     * @param foreground 前景色（可带 alpha）
     * @param background 背景色（视为不透明）
     * @return 对比度，恒 ≥ 1；两色都是 null-ish 时返回 1
     */
    public static double ratio(int foreground, int background) {
        int bg = opaque(background);
        int fg = composite(foreground, bg);
        double lf = luminance(fg);
        double lb = luminance(bg);
        double lighter = Math.max(lf, lb);
        double darker = Math.min(lf, lb);
        return (lighter + 0.05) / (darker + 0.05);
    }

    /**
     * 相对亮度（WCAG 2.x）。
     *
     * @param color ARGB（alpha 被忽略）
     * @return 0~1 的相对亮度
     */
    public static double luminance(int color) {
        return 0.2126 * channel(color >> 16)
                + 0.7152 * channel(color >> 8)
                + 0.0722 * channel(color);
    }

    /** 单个通道的线性化：≤0.03928 走线性段，其余走 2.4 次幂段。 */
    private static double channel(int raw) {
        double value = (raw & 0xFF) / 255.0;
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /** 把前景按自身 alpha 合成到背景上，得到不透明的结果。 */
    private static int composite(int foreground, int background) {
        int alpha = (foreground >>> 24) & 0xFF;
        if (alpha == 0xFF) {
            return foreground;
        }
        if (alpha == 0) {
            return background;
        }
        double a = alpha / 255.0;
        int r = (int) Math.round(((foreground >> 16) & 0xFF) * a + ((background >> 16) & 0xFF) * (1 - a));
        int g = (int) Math.round(((foreground >> 8) & 0xFF) * a + ((background >> 8) & 0xFF) * (1 - a));
        int b = (int) Math.round((foreground & 0xFF) * a + (background & 0xFF) * (1 - a));
        return 0xFF000000 | (clampChannel(r) << 16) | (clampChannel(g) << 8) | clampChannel(b);
    }

    /** 去掉 alpha，按不透明处理。 */
    private static int opaque(int color) {
        return 0xFF000000 | (color & 0xFFFFFF);
    }

    /** 通道钳进 0~255（浮点合成的舍入可能溢出）。 */
    private static int clampChannel(int value) {
        if (value < 0) {
            return 0;
        }
        return value > 255 ? 255 : value;
    }

    /**
     * 是否达到正文档阈值。
     *
     * @param foreground 前景色
     * @param background 背景色
     * @return true 表示 ≥ {@value #TEXT_MIN}
     */
    public static boolean passesText(int foreground, int background) {
        return ratio(foreground, background) >= TEXT_MIN;
    }

    /**
     * 是否达到状态可见性阈值。
     *
     * @param foreground 前景色
     * @param background 背景色
     * @return true 表示 ≥ {@value #STATE_MIN}
     */
    public static boolean passesState(int foreground, int background) {
        return ratio(foreground, background) >= STATE_MIN;
    }
}
