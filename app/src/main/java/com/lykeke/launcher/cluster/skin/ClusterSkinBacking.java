package com.lykeke.launcher.cluster.skin;

import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.DayNightSurface;

/**
 * 三带式仪表皮肤「薄托底 + 墨色」策略（纯 JVM 零 Android 依赖，供单测直接跑 WCAG 断言）。
 *
 * <p><b>适用档位与边界</b>：规则只对日间档（{@code dayMode=true}）生效；夜间档完全不经过本类，
 * 保持原有玻璃透明度、墨色与分隔线不变，副屏可读性不退化。
 *
 * <p><b>为什么不采样副屏下层像素</b>：API 19 的副屏叠加窗拿不到下层原车仪表画面像素，
 * 也不把主屏壁纸套到副屏上伪造亮度。本类只做 {@code dayMode} 的确定性纯函数：用托底 alpha 与
 * 令牌 RGB 在「最坏底层亮度」（纯白画面 {@code L=1.0}）下算出托底面的最大可能亮度 {@code ref}；
 * 由于 sRGB alpha 合成面亮度随底层亮度单调递增，浅墨只要对 {@code ref} 达标，对纯黑到纯白之间
 * 任意底层都达标。纯黑副屏底上，托底区合成灰度为 0（纯黑），肉眼看到的是原画面压暗而非灰板。
 */
final class ClusterSkinBacking {

    /** 正文、刻度与卡片文字的最低 WCAG 2.x 对比度（AA）。 */
    static final double MIN_TEXT_CONTRAST = 4.5d;

    /** 环底弧、分带分隔线等非文字图形的最低 WCAG 2.x 对比度。 */
    static final double MIN_GRAPHIC_CONTRAST = 3.0d;

    /** 最坏底层相对亮度：纯白画面为 1.0，此时半透明黑玻璃托底面最亮、对浅墨最不利。 */
    static final double WORST_UNDER_LUMINANCE = 1.0d;

    private ClusterSkinBacking() {
    }

    /** 从现有遮罩令牌（调用方传 {@code sg_scrim_night} 色值）提取托底 alpha（0~255，小于 255）。 */
    static int alphaOf(int scrimNightArgb) {
        return (scrimNightArgb >>> 24) & 0xFF;
    }

    /** 托底填充在指定底层相对亮度上合成后的面相对亮度（复用 {@link DayNightSurface} 合成公式）。 */
    static double surfaceLuminance(double underLuminance, int backingFillArgb) {
        int alpha = alphaOf(backingFillArgb);
        return DayNightSurface.surfaceLuminanceOver(underLuminance, backingFillArgb, alpha);
    }

    /** 日间选墨参考面亮度：纯白底层下中环/左卡托底面与右卡托底面合成亮度的较大者。 */
    static double referenceSurfaceLuminance(int mainFillArgb, int navFillArgb) {
        double mainSurface = surfaceLuminance(WORST_UNDER_LUMINANCE, mainFillArgb);
        double navSurface = surfaceLuminance(WORST_UNDER_LUMINANCE, navFillArgb);
        return Math.max(mainSurface, navSurface);
    }

    /** 主文字 / 强调墨色：在日、夜角色令牌之间按对参考面的真实 WCAG 对比度二选一。 */
    static int ink(double surfaceLum, int dayToken, int nightToken) {
        return InkOnBackdrop.preferDarkInk(surfaceLum, dayToken, nightToken) ? dayToken : nightToken;
    }

    /**
     * 次 / 弱文字墨色：先按真实对比度在日、夜角色令牌间择优；若选中色对参考面不足
     * {@link #MIN_TEXT_CONTRAST}，则回退主文字墨色，保住可读性底线。
     */
    static int mutedInk(double surfaceLum, int dayToken, int nightToken, int primaryDay, int primaryNight) {
        int chosen = ink(surfaceLum, dayToken, nightToken);
        return contrastOver(surfaceLum, chosen) >= MIN_TEXT_CONTRAST
                ? chosen : ink(surfaceLum, primaryDay, primaryNight);
    }

    /** 不透明实心色对指定亮度表面的 WCAG 对比度。 */
    static double contrastOver(double surfaceLum, int solidArgb) {
        return InkOnBackdrop.contrastRatio(InkOnBackdrop.relativeLuminance(solidArgb), surfaceLum);
    }

    /** 半透明线条（底弧 / 分隔线 / 进度底轨）先按自身 alpha 合成到表面上，再求 WCAG 对比度。 */
    static double strokeContrastOver(double surfaceLum, int strokeArgb) {
        int alpha = alphaOf(strokeArgb);
        double strokeLum = DayNightSurface.surfaceLuminanceOver(surfaceLum, strokeArgb, alpha);
        return InkOnBackdrop.contrastRatio(strokeLum, surfaceLum);
    }

    /** 两个已合成面的相对亮度之间的 WCAG 对比度（如进度弧对环底弧的区分度）。 */
    static double contrastBetween(double lumA, double lumB) {
        return InkOnBackdrop.contrastRatio(lumA, lumB);
    }
}
