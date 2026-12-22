package com.lykeke.launcher.daynight;

/**
 *
 * 「日间拿深字、夜间拿浅字」，等于假设「日间壁纸一定是浅的、夜间一定是深的」。
 * 真机实测把这个假设打穿了：日间档 + 深色壁纸，深字压深底只有 <b>2.54:1</b>；
 * 反过来夜间档 + 浅色壁纸同样会瞎。日夜档该管的是别的 UI，不该管压在壁纸上的字。
 *
 * <p><b>判据本身</b>：把两个候选字色的<b>真实亮度</b>分别与底亮度代进 WCAG 公式，
 * 谁对比度高选谁。阈值因此不是拍脑袋写死的 0.5，而是两个候选色亮度在等对比度处的
 * 交点：{@code L_bg = sqrt((L_dark+0.05)(L_light+0.05)) - 0.05}。
 * 候选色换了，交点自己跟着动，不需要改这里一个数字。
 *
 * <p><b>分层</b>：本类不 import 任何 {@code android.*}，也不持有色值——两个候选字色由
 * 调用方从 {@code colors.xml} 令牌取好后传进来（本类再写一份就等于第二份配色真相）。
 * 纯数学因此能在 JVM 单测里直接跑。
 */
public final class InkOnBackdrop {

    /** 深色字（压在浅底上）。 */
    public static final int DARK = 0;

    /** 浅色字（压在深底上）。 */
    public static final int LIGHT = 1;

    /**
     * 底亮度未知时用的中性值。
     *
     * <p>视频 / 动态壁纸没有静态位图，位图首帧未解码完时也没有可用底。
     * 那种情况下本类不做判断（由调用方按日夜档兜底），但若调用方仍把 NaN 递进来，
     * 这里给出一个确定的中性灰而不是抛异常或返回随机结果。
     */
    static final double UNKNOWN_BACKDROP = 0.5;

    /** WCAG 2.x 的 sRGB 线性化拐点。 */
    private static final double SRGB_KNEE = 0.03928;

    private InkOnBackdrop() {
    }

    /**
     * 按底亮度在两个候选字色里挑对比度更高的那个。
     *
     * @param backdropLuminance 壁纸那一块区域的相对亮度（0 全黑 ~ 1 全白）；非有限值按中性灰处理
     * @param darkInkArgb       深色候选字色的 ARGB（由调用方从色板令牌取，本类不存值）
     * @param lightInkArgb      浅色候选字色的 ARGB
     * @return {@link #DARK} 或 {@link #LIGHT}
     */
    public static int inkFor(double backdropLuminance, int darkInkArgb, int lightInkArgb) {
        double backdrop = normalise(backdropLuminance);
        double dark = contrastRatio(relativeLuminance(darkInkArgb), backdrop);
        double light = contrastRatio(relativeLuminance(lightInkArgb), backdrop);
        // 恰好相等只可能出现在两个候选色同亮度（配置事故）时：取深色，笔画边缘更稳
        return dark >= light ? DARK : LIGHT;
    }

    /**
     * {@link #inkFor} 的布尔形态：该用深色字吗。
     *
     * @param backdropLuminance 同 {@link #inkFor}
     * @param darkInkArgb       同 {@link #inkFor}
     * @param lightInkArgb      同 {@link #inkFor}
     * @return true 表示深色候选的对比度不低于浅色候选
     */
    public static boolean preferDarkInk(double backdropLuminance, int darkInkArgb, int lightInkArgb) {
        return inkFor(backdropLuminance, darkInkArgb, lightInkArgb) == DARK;
    }

    /**
     * ARGB 色的 WCAG 相对亮度。
     *
     * @param argb 0xAARRGGBB（alpha 不参与计算：壁纸文字一律不透明，见 {@code DayNightText}）
     * @return 0（全黑）~ 1（全白）
     */
    public static double relativeLuminance(int argb) {
        double r = linearChannel((argb >> 16) & 0xFF);
        double g = linearChannel((argb >> 8) & 0xFF);
        double b = linearChannel(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /**
     * WCAG 2.x 对比度比值。
     *
     * @param first  相对亮度之一
     * @param second 相对亮度之二
     * @return 1.0（同亮度）~ 21.0（纯黑对纯白）
     */
    public static double contrastRatio(double first, double second) {
        double high = Math.max(first, second);
        double low = Math.min(first, second);
        return (high + 0.05) / (low + 0.05);
    }

    /**
     * 两个候选字色在等对比度处的底亮度交点。
     *
     * <p>这不是判据本身（判据是上面那两条真实比值比大小），而是给测试与文档一个
     * 可断言的数字：底比它亮就该选深字，比它暗就该选浅字。<b>任何一侧阈值都是这里算出来的</b>，
     * 不允许在别处再写一个常量。
     *
     * @param darkInkArgb  深色候选
     * @param lightInkArgb 浅色候选
     * @return 0 ~ 1 之间的底亮度；两候选同亮度时退化为 0
     */
    public static double crossoverLuminance(int darkInkArgb, int lightInkArgb) {
        double dark = relativeLuminance(darkInkArgb) + 0.05;
        double light = relativeLuminance(lightInkArgb) + 0.05;
        double cross = Math.sqrt(dark * light) - 0.05;
        if (!(cross > 0)) {
            return 0;
        }
        return cross > 1 ? 1 : cross;
    }

    /** sRGB 单通道线性化（WCAG 2.x 定义，0~255 入参归一化后代入）。 */
    private static double linearChannel(int value) {
        double c = value / 255.0;
        return c <= SRGB_KNEE ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** 非有限值（NaN / ±Infinity）收敛到中性灰，其余钳到 0~1。 */
    private static double normalise(double luminance) {
        if (Double.isNaN(luminance) || Double.isInfinite(luminance)) {
            return UNKNOWN_BACKDROP;
        }
        if (luminance < 0) {
            return 0;
        }
        return luminance > 1 ? 1 : luminance;
    }
}
