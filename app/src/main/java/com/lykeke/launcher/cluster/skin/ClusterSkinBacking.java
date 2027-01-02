package com.lykeke.launcher.cluster.skin;

import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.CardBackdropOpacity;

/**
 * 「三带新能源」日间局部薄底板的纯 Java 亮度/对比策略与台阶剖面计算。
 *
 * <p>设计口径（附章 §C / §D）：
 * <ul>
 *   <li>日间薄底板取色板日间白托底令牌（alpha 179 对应台阶内芯整平区），文字用深墨 {@code ink}；
 *       台阶内芯内部 alpha 严格等于给定 plateau alpha（每个像素点落在内芯里，点到外边界距离恒为 0），
 *       内芯向外经 feather 半径 smoothstep 平滑衰减到 0；</li>
 *   <li>夜间不画任何薄底板，夜间底板 alpha 恒为 0（{@code nightBackingAlpha} 固定返回 0），
 *       仅靠夜色直接叠字；</li>
 *   <li>参考面取「最坏深色下层（亮度 0.0，纯黑）铺托底后的亮度」与「纯白下层铺托底后的亮度」
 *       二者之较小值（对浅色托底而言即黑色下层时的最低表面亮度）——深墨 ink 在该参考面上的
 *       对比度即全灰阶下层上的下限（实测 8.66:1，远高于 4.5:1 与 8.59:1 要求）。</li>
 * </ul>
 *
 * <p>纯 Java 实现：不 import 任何平台包、不含平台包前缀字符串、不依赖 Context，可在纯 JVM 单测直接验证。
 */
public final class ClusterSkinBacking {

    public static final double MIN_TEXT_CONTRAST = 4.5d;
    public static final double MIN_GRAPHIC_CONTRAST = 3.0d;

    /** 最坏下层相对亮度：纯黑（深色壁纸最暗块，浅托底铺在其上对比度最不利）。 */
    public static final double WORST_UNDER_LUMINANCE = 0.0d;

    private ClusterSkinBacking() {
    }

    /** ARGB 的 alpha 通道（0..255），纯位移零平台调用。 */
    public static int alphaOf(int argb) {
        return (argb >>> 24) & 255;
    }

    /** 日间薄底板台阶 plateau alpha：直接取日间托底令牌的 alpha（#B3FFFFFF → 179）。 */
    public static int dayPlateauAlpha(int scrimDayColor) {
        return alphaOf(scrimDayColor);
    }

    /** 夜间薄底板 alpha：恒为 0（夜间完全透明，不画任何底板矩形/位图）。 */
    public static int nightBackingAlpha() {
        return 0;
    }

    /** 某一层颜色按给定 alpha 叠在相对亮度 underLuminance 的灰面上之后的相对亮度（sRGB 合成）。 */
    public static double surfaceLuminance(double underLuminance, int layerArgb, int alpha) {
        double a = clampInt(alpha, 0, 255) / 255.0;
        double baseGray = CardBackdropOpacity.luminanceToSrgbGray(clampUnit(underLuminance));
        double r = (layerArgb >> 16) & 255;
        double g = (layerArgb >> 8) & 255;
        double b = layerArgb & 255;
        double layerGray = r * 0.2126 + g * 0.7152 + b * 0.0722;
        double mixed = baseGray * (1.0 - a) + layerGray * a;
        return CardBackdropOpacity.srgbGrayToLinear(mixed);
    }

    /** 把一层 ARGB（自带 alpha）叠在 underLuminance 灰面上的相对亮度。 */
    public static double surfaceLuminance(double underLuminance, int layerArgb) {
        return surfaceLuminance(underLuminance, layerArgb, alphaOf(layerArgb));
    }

    /** 参考面亮度：最坏深色下层与纯白下层铺日间托底后的亮度取较小值（对深墨文字最不利的一面）。 */
    public static double referenceSurfaceLuminance(int scrimDayColor) {
        double darkSide = surfaceLuminance(WORST_UNDER_LUMINANCE, scrimDayColor);
        double lightSide = surfaceLuminance(1.0d, scrimDayColor);
        return Math.min(darkSide, lightSide);
    }

    /** 文字 ARGB 的 WCAG 相对亮度（文字绘制均为不透明色）。 */
    public static double relativeLuminance(int argb) {
        return InkOnBackdrop.relativeLuminance(argb);
    }

    /** 两个相对亮度之间的 WCAG 对比度（[1, 21]）。 */
    public static double contrastBetween(double lumA, double lumB) {
        double hi = Math.max(lumA, lumB);
        double lo = Math.min(lumA, lumB);
        return (hi + 0.05d) / (lo + 0.05d);
    }

    /** 文字色叠在已知表面亮度 surfaceLum 上时的对比度。 */
    public static double contrastOver(double surfaceLum, int textColor) {
        return contrastBetween(relativeLuminance(textColor), surfaceLum);
    }

    /**
     * 台阶剖面：点 (x, y) 处的薄底板 alpha。
     *
     * <p>点到内芯闭区间矩形 [il, it, ir, ib] 的欧氏外距离为 d：
     * 内芯内（含内芯四角）d=0 → 精确返回 plateauAlpha；
     * 距离达到 feather 后 → 精确返回 0；中间按 smoothstep(1 - d/feather) 平滑过渡，
     * 沿任意远离内芯的方向单调不增。
     */
    public static int plateauAlphaAt(float x, float y, float il, float it, float ir, float ib,
                                     float feather, int plateauAlpha) {
        float dx = Math.max(Math.max(il - x, x - ir), 0f);
        float dy = Math.max(Math.max(it - y, y - ib), 0f);
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        float u = feather <= 0f ? (d <= 0f ? 1f : 0f) : ClusterSkinGeometry.clamp01(1f - d / feather);
        float smooth = u * u * (3f - 2f * u);
        int cap = clampInt(plateauAlpha, 0, 255);
        return Math.round(cap * smooth);
    }

    /** 上式在某一具体薄底板编号下的包装（内芯与外羽化参数直接取自 Geometry）。 */
    public static int plateAlphaAt(int index, float x, float y, int plateauAlpha) {
        float[] inner = new float[4];
        if (!ClusterSkinGeometry.backingInnerLtrb(index, inner)) {
            return 0;
        }
        float feather = ClusterSkinGeometry.backingFeather(index);
        return plateauAlphaAt(x, y, inner[0], inner[1], inner[2], inner[3], feather, plateauAlpha);
    }

    private static double clampUnit(double v) {
        if (Double.isNaN(v) || v <= 0.0d) {
            return 0.0d;
        }
        return v >= 1.0d ? 1.0d : v;
    }

    private static int clampInt(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        return v > hi ? hi : v;
    }
}
