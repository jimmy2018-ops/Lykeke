package com.lykeke.launcher.ui;

import com.lykeke.launcher.daynight.InkOnBackdrop;

/**
 *
 * <p><b>为什么原有 10.2%~25.1% 均匀玻璃在任意壁纸上会失效</b>：当单行文字同时跨过
 * 暗夜阴影（L≈0.00）与亮街灯/白墙（L≈0.80~1.00）时，任何单一墨色（纯黑或纯白）
 * 在数学上都无法同时满足两端 ≥4.5:1。
 *
 * <p><b>本类的数学解法</b>：固定与当档匹配的单一高对比墨色极性（日间纯黑 `#000000` + 白玻璃，
 * 夜间纯白 `#FFFFFF` + 黑玻璃），对壁纸采样网格的每个局部块取<b>最不利像素</b>
 * （日间取最暗像素、夜间取最亮像素），用 sRGB 空间混合与 WCAG 相对亮度公式二分求解
 * 所需的最小玻璃染色不透明度 {@code alpha ∈ [baseAlpha, 255]}，使合成面满足：
 * <ul>
 *   <li>日间：合成面相对亮度 {@code L ≥ 0.25}（纯黑字对比度 ≥ 6.00:1；即使叠外沿 12.2% 折射压暗仍 ≥ 4.76:1）；</li>
 *   <li>夜间：合成面相对亮度 {@code L ≤ 0.115}（纯白字对比度 ≥ 6.36:1；即使叠 6% 顶高光仍 ≥ 5.58:1）。</li>
 * </ul>
 * 接着对需求矩阵做局部极值膨胀（覆盖边缘折射位移与抗锯齿环带）与两遍盒式平滑，
 * 并取 {@code max(近邻膨胀, 平滑)}，使任意花壁纸上既无死硬黑块、又处处守住 ≥4.5:1 红线。
 *
 * <p><b>零新增色值</b>：底色 RGB 由调用方从既有玻璃令牌传入，本类不持有任何颜色字面量。
 */
public final class FrostedGlassAlphaMap {

    /** 日间目标最低相对亮度（L=0.25 → 纯黑字内部 6.00:1、外沿压暗后 ≥ 4.76:1）。 */
    public static final double DAY_MIN_SURFACE_LUMINANCE = 0.25;

    /** 夜间目标最高相对亮度（L=0.115 → 纯白字内部 6.36:1、顶高光下 ≥ 5.58:1）。 */
    public static final double NIGHT_MAX_SURFACE_LUMINANCE = 0.115;

    /** 默认采样步长（位图像素）。 */
    public static final int DEFAULT_STEP_PX = 8;

    private FrostedGlassAlphaMap() {
    }

    /**
     * 单个背景像素要使合成面达到目标亮度所需的最小染色 alpha。
     *
     * @param bgArgb    背景像素 ARGB
     * @param tintRgb   玻璃染色 RGB（alpha 忽略）
     * @param night     true 表示夜间黑玻璃（需压暗至 ≤ target），false 表示日间白玻璃（需提亮至 ≥ target）
     * @param baseAlpha 玻璃基础下限 alpha（0~255）
     * @param targetLum 目标合成相对亮度（0~1）
     * @return 所需 alpha（clamp 到 [baseAlpha, 255]）
     */
    public static int requiredAlpha(int bgArgb, int tintRgb, boolean night,
                                    int baseAlpha, double targetLum) {
        int low = clampByte(baseAlpha);
        int high = 255;
        if (meetsTarget(bgArgb, tintRgb, low, night, targetLum)) {
            return low;
        }
        if (!meetsTarget(bgArgb, tintRgb, high, night, targetLum)) {
            return high;
        }
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (meetsTarget(bgArgb, tintRgb, mid, night, targetLum)) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        return high;
    }

    /** 按 Android Canvas sRGB 空间线性混合两个不透明颜色。 */
    public static int blendSrgb(int bgArgb, int tintRgb, int alpha) {
        int a = clampByte(alpha);
        int inv = 255 - a;
        int r = (((bgArgb >> 16) & 255) * inv + ((tintRgb >> 16) & 255) * a + 127) / 255;
        int g = (((bgArgb >> 8) & 255) * inv + ((tintRgb >> 8) & 255) * a + 127) / 255;
        int b = ((bgArgb & 255) * inv + (tintRgb & 255) * a + 127) / 255;
        return (255 << 24) | (r << 16) | (g << 8) | b;
    }

    /** 按默认目标亮度生成平滑后的局部自适应 alpha 网格。 */
    public static Grid buildAlphaGrid(int[] pixels, int width, int height, int step,
                                      int tintRgb, boolean night, int baseAlpha) {
        double target = night ? NIGHT_MAX_SURFACE_LUMINANCE : DAY_MIN_SURFACE_LUMINANCE;
        return buildAlphaGrid(pixels, width, height, step, tintRgb, night, baseAlpha, target);
    }

    /** 生成平滑后的局部自适应 alpha 网格（可指定目标亮度）。 */
    public static Grid buildAlphaGrid(int[] pixels, int width, int height, int step,
                                      int tintRgb, boolean night, int baseAlpha,
                                      double targetLum) {
        if (pixels == null || width <= 0 || height <= 0 || pixels.length < width * height) {
            return new Grid(1, 1, Math.max(1, step), new int[]{clampByte(baseAlpha)});
        }
        int safeStep = Math.max(1, step);
        int gw = (width + safeStep - 1) / safeStep;
        int gh = (height + safeStep - 1) / safeStep;
        int[] req = sampleWorstRequired(pixels, width, height, safeStep, gw, gh,
                tintRgb, night, baseAlpha, targetLum);
        int[] near = dilateMax(req, gw, gh, 1);
        int[] wide = dilateMax(req, gw, gh, 2);
        int[] smooth = boxSmooth(boxSmooth(wide, gw, gh, 2), gw, gh, 2);
        int[] merged = new int[gw * gh];
        for (int i = 0; i < merged.length; i++) {
            merged[i] = Math.max(near[i], smooth[i]);
        }
        return new Grid(gw, gh, safeStep, merged);
    }

    /** 计算给定矩形区域在叠完网格染色后的最不利合成面相对亮度。 */
    public static double worstSurfaceLuminance(int[] pixels, int width, int height,
                                               Grid grid, int tintRgb, boolean night,
                                               int left, int top, int right, int bottom) {
        if (pixels == null || grid == null || width <= 0 || height <= 0
                || pixels.length < width * height) {
            return Double.NaN;
        }
        int x0 = clampRange(left, 0, width - 1);
        int y0 = clampRange(top, 0, height - 1);
        int x1 = clampRange(right, x0 + 1, width);
        int y1 = clampRange(bottom, y0 + 1, height);
        double worst = night ? 0.0 : 1.0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int alpha = grid.alphaAtPixel(x, y);
                int surface = blendSrgb(pixels[y * width + x], tintRgb, alpha);
                double lum = InkOnBackdrop.relativeLuminance(surface);
                worst = night ? Math.max(worst, lum) : Math.min(worst, lum);
            }
        }
        return worst;
    }

    private static int[] sampleWorstRequired(int[] pixels, int width, int height, int step,
                                             int gw, int gh, int tintRgb, boolean night,
                                             int baseAlpha, double targetLum) {
        int[] req = new int[gw * gh];
        for (int cy = 0; cy < gh; cy++) {
            int y0 = cy * step;
            int y1 = Math.min(height, y0 + step);
            for (int cx = 0; cx < gw; cx++) {
                int x0 = cx * step;
                int x1 = Math.min(width, x0 + step);
                int worst = worstCellPixel(pixels, width, x0, y0, x1, y1, night);
                req[cy * gw + cx] = requiredAlpha(worst, tintRgb, night, baseAlpha, targetLum);
            }
        }
        return req;
    }

    private static int worstCellPixel(int[] pixels, int width, int x0, int y0,
                                      int x1, int y1, boolean night) {
        int bestArgb = pixels[y0 * width + x0];
        double bestLum = InkOnBackdrop.relativeLuminance(bestArgb);
        for (int y = y0; y < y1; y++) {
            int row = y * width;
            for (int x = x0; x < x1; x++) {
                int px = pixels[row + x];
                double lum = InkOnBackdrop.relativeLuminance(px);
                boolean replace = night ? (lum > bestLum) : (lum < bestLum);
                if (replace) {
                    bestLum = lum;
                    bestArgb = px;
                }
            }
        }
        return bestArgb;
    }

    private static int[] dilateMax(int[] src, int gw, int gh, int radius) {
        int[] out = new int[gw * gh];
        for (int y = 0; y < gh; y++) {
            int y0 = Math.max(0, y - radius);
            int y1 = Math.min(gh - 1, y + radius);
            for (int x = 0; x < gw; x++) {
                int x0 = Math.max(0, x - radius);
                int x1 = Math.min(gw - 1, x + radius);
                out[y * gw + x] = windowMax(src, gw, x0, y0, x1, y1);
            }
        }
        return out;
    }

    private static int windowMax(int[] src, int gw, int x0, int y0, int x1, int y1) {
        int max = 0;
        for (int y = y0; y <= y1; y++) {
            int row = y * gw;
            for (int x = x0; x <= x1; x++) {
                if (src[row + x] > max) {
                    max = src[row + x];
                }
            }
        }
        return max;
    }

    private static int[] boxSmooth(int[] src, int gw, int gh, int radius) {
        int[] out = new int[gw * gh];
        for (int y = 0; y < gh; y++) {
            int y0 = Math.max(0, y - radius);
            int y1 = Math.min(gh - 1, y + radius);
            for (int x = 0; x < gw; x++) {
                int x0 = Math.max(0, x - radius);
                int x1 = Math.min(gw - 1, x + radius);
                out[y * gw + x] = windowMean(src, gw, x0, y0, x1, y1);
            }
        }
        return out;
    }

    private static int windowMean(int[] src, int gw, int x0, int y0, int x1, int y1) {
        int sum = 0;
        int count = 0;
        for (int y = y0; y <= y1; y++) {
            int row = y * gw;
            for (int x = x0; x <= x1; x++) {
                sum += src[row + x];
                count++;
            }
        }
        return count == 0 ? 0 : (sum + count / 2) / count;
    }

    private static boolean meetsTarget(int bgArgb, int tintRgb, int alpha,
                                       boolean night, double targetLum) {
        double lum = InkOnBackdrop.relativeLuminance(blendSrgb(bgArgb, tintRgb, alpha));
        return night ? (lum <= targetLum) : (lum >= targetLum);
    }

    private static int clampByte(int value) {
        return value < 0 ? 0 : (value > 255 ? 255 : value);
    }

    private static int clampRange(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }

    /** 局部自适应 alpha 网格结果。 */
    public static final class Grid {
        public final int width;
        public final int height;
        public final int step;
        private final int[] alphas;

        Grid(int width, int height, int step, int[] alphas) {
            this.width = width;
            this.height = height;
            this.step = step;
            this.alphas = alphas;
        }

        public int alphaAt(int cx, int cy) {
            int x = clampRange(cx, 0, width - 1);
            int y = clampRange(cy, 0, height - 1);
            return alphas[y * width + x];
        }

        public int alphaAtPixel(int px, int py) {
            return alphaAt(px / step, py / step);
        }

        public int minAlpha() {
            int min = 255;
            for (int a : alphas) {
                if (a < min) {
                    min = a;
                }
            }
            return min;
        }

        public int maxAlpha() {
            int max = 0;
            for (int a : alphas) {
                if (a > max) {
                    max = a;
                }
            }
            return max;
        }
    }
}
