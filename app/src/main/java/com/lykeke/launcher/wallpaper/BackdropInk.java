package com.lykeke.launcher.wallpaper;

import android.graphics.Bitmap;

import com.lykeke.launcher.daynight.InkOnBackdrop;

/**
 * 壁纸区底亮度采样：把一块位图区域压成一个「这块底有多亮」的数字。
 *
 * <p><b>哪些是纯 Java</b>：亮度换算（{@link #trimmedMeanLuminance}）与坐标系换算
 * （{@link #bitmapSpan}）只吃整数 / 数组，零 Android 依赖，JVM 单测直接跑。
 * 唯一的位图入口 {@link #luminanceOf} 只是把三步串起来，本身不做算术——
 * 这样「采样算法」只有一份，不会因为多一个位图入口就出现第二份实现。
 *
 * <p><b>为什么不能整图平均</b>：壁纸是风景、树、水、猫毛这类有大面积明暗差的照片。
 * 整图平均会把「左上角一片深树林」和「右下角一片高光水面」掺成一个中间值，
 * 于是压在深树林上的浅字被判成「底挺亮、该用深色字」——这等于没修。
 * 采样区域必须与文字实际所在的那块矩形对齐，见 {@code desktop/BackdropInkHost}。
 *
 * <p><b>为什么去掉极亮极暗</b>：一块区域里常有一两个像素级的镜面高光或纯黑阴影，
 * 直接取算术平均会被它们拉偏。这里先按亮度排序，掐掉两端各 {@value #TRIM_FRACTION} 再取均值：
 * 既不整块抹平，也不让几个极端像素决定结论。
 *
 * <p>亮度计算只有一份实现（{@link InkOnBackdrop#relativeLuminance(int)}），
 * 本类不复制一遍 WCAG 公式。
 */
public final class BackdropInk {

    /** 两端各掐掉的比例：10% 足够吃掉高光与阴影，又留得住区域的主调。 */
    private static final double TRIM_FRACTION = 0.10;

    private BackdropInk() {
    }

    /**
     * 一组像素的「掐头去尾均值亮度」。
     *
     * @param argb  0xAARRGGBB 像素数组（alpha 不参与：壁纸一律不透明铺满）
     * @param count 有效像素个数（必须 ≤ {@code argb.length}）
     * @return 0（全黑）~ 1（全白）的相对亮度；参数非法或没有像素时返回 {@link Double#NaN}
     */
    public static double trimmedMeanLuminance(int[] argb, int count) {
        double[] luminance = sortedLuminances(argb, count);
        if (luminance == null) {
            return Double.NaN;
        }
        int[] range = trimmedRange(luminance.length);
        double sum = 0;
        for (int i = range[0]; i < range[1]; i++) {
            sum += luminance[i];
        }
        return sum / (range[1] - range[0]);
    }

    /**
     *
     * <p><b>为什么不能再用平均亮度选字色</b>：默认车壁纸是「暗夜街景 + 亮街灯」，
     * 文字那一块的<b>平均值极低</b>（实测 {@code 0.006}），于是判成「底很暗、用白字」；
     * 可那几个字恰好压在<b>亮街灯</b>上，白字就看不见了——
     * 实测日期行对比度只有 <b>1.33:1</b>。
     *
     * <p>判据应该是「这块里<b>最亮的那一档</b>能不能压住」：文字是<b>整行</b>压在区域上，
     * 只要有一处底太亮，那一处的字就废了。所以取排序后 {@code 60%~90%} 分位的均值
     * （去掉最亮 10% 的极端点，避免一盏灯把整行判成必须用黑字）。
     *
     * @param argb  像素数组
     * @param count 有效像素数
     * @return 较亮那一段的平均相对亮度；采不到时 {@link Double#NaN}
     */
    public static double brightLuminance(int[] argb, int count) {
        double[] luminance = sortedLuminances(argb, count);
        if (luminance == null) {
            return Double.NaN;
        }
        int n = luminance.length;
        int from = Math.max(0, Math.min(n - 1, (int) Math.floor(n * BRIGHT_FROM_FRACTION)));
        int to = Math.max(from + 1, Math.min(n, (int) Math.ceil(n * BRIGHT_TO_FRACTION)));
        double sum = 0;
        for (int i = from; i < to; i++) {
            sum += luminance[i];
        }
        return sum / (to - from);
    }

    private static final double BRIGHT_FROM_FRACTION = 0.60;

    /** 取「较亮那一段」的终点分位（去掉最亮 10%，避免一盏灯把整行判成黑字）。 */
    private static final double BRIGHT_TO_FRACTION = 0.90;

    /**
     *
     * <p><b>为什么要有方差</b>：卡片底该多不透明，取决于「这块壁纸是不是花壁纸」——
     * 判据不是平均亮度（一张「深色夜景 + 一点车灯」的壁纸平均亮度很低，
     * 可它局部方差极大；而一张纯灰渐变的壁纸平均亮度可能中等，方差却很小），
     * 而是<b>这块区域的明暗分布有多散</b>。
     *
     * <p><b>掐头去尾之后才算方差</b>：理由与 {@link #trimmedMeanLuminance} 相同——
     * 一两个像素级的镜面高光或纯黑阴影不该决定「这是不是花壁纸」。
     * 因此先按亮度排序、掐掉两端各 {@value #TRIM_FRACTION}，再在剩下的样本上算方差。
     *
     * @param argb  0xAARRGGBB 像素数组（alpha 不参与：壁纸一律不透明铺满）
     * @param count 有效像素个数（必须 ≤ {@code argb.length}）
     * @return 方差（≥0）；参数非法或没有像素时返回 {@link Double#NaN}
     */
    public static double trimmedLuminanceVariance(int[] argb, int count) {
        double[] luminance = sortedLuminances(argb, count);
        if (luminance == null) {
            return Double.NaN;
        }
        return varianceOf(luminance, trimmedRange(luminance.length));
    }

    /**
     *
     * <p><b>为什么要有这一个指标</b>：相对亮度是<b>强非线性</b>的（sRGB → 线性），
     * 一张「深色夜空 + 橙色车」的壁纸大半像素都在 0 附近，
     * 它的<b>相对亮度方差只有 0.003</b>——比方差门槛低一个数量级，
     * 单看方差会把最花的那张壁纸判成「纯色壁纸」，卡片于是仍是 10% 的底，
     * 实拍里胎压卡的字就压在橙色车身上读不出来。
     * <p>眼睛看到的「平不平」是<b>灰度标准差</b>：那张壁纸实测 29.4，
     * 与纯色 / 极简壁纸的 0~8 差着一个数量级。
     *
     * <p><b>为什么掐头去尾</b>：与上面两个指标同一口径——
     * 一两个像素级的镜面高光不该决定「这是不是花壁纸」。
     *
     * @param argb  0xAARRGGBB 像素数组（alpha 不参与：壁纸一律不透明铺满）
     * @param count 有效像素个数（必须 ≤ {@code argb.length}）
     * @return 灰度标准差（0~255）；参数非法或没有像素时返回 {@link Double#NaN}
     */
    public static double trimmedGraySigma(int[] argb, int count) {
        double[] gray = sortedGrays(argb, count);
        if (gray == null) {
            return Double.NaN;
        }
        int[] range = trimmedRange(gray.length);
        double sum = 0;
        for (int i = range[0]; i < range[1]; i++) {
            sum += gray[i];
        }
        double mean = sum / (range[1] - range[0]);
        double squares = 0;
        for (int i = range[0]; i < range[1]; i++) {
            double delta = gray[i] - mean;
            squares += delta * delta;
        }
        return Math.sqrt(squares / (range[1] - range[0]));
    }

    /** 把一组像素换成排好序的相对亮度数组；参数非法时返回 null。 */
    private static double[] sortedLuminances(int[] argb, int count) {
        if (argb == null || count <= 0 || count > argb.length) {
            return null;
        }
        double[] luminance = new double[count];
        for (int i = 0; i < count; i++) {
            luminance[i] = InkOnBackdrop.relativeLuminance(argb[i]);
        }
        java.util.Arrays.sort(luminance);
        return luminance;
    }

    /** 把一组像素换成排好序的 sRGB 灰度数组（0~255）；参数非法时返回 null。 */
    private static double[] sortedGrays(int[] argb, int count) {
        if (argb == null || count <= 0 || count > argb.length) {
            return null;
        }
        double[] gray = new double[count];
        for (int i = 0; i < count; i++) {
            gray[i] = grayOf(argb[i]);
        }
        java.util.Arrays.sort(gray);
        return gray;
    }

    /**
     * 一个像素的 sRGB 灰度（0~255）：三个通道取算术平均。
     *
     * <p><b>为什么不按 WCAG 的加权</b>：这一项判的是「眼睛看到的平不平」，
     * 不是 WCAG 亮度。灰度就是灰度——绿光在灰度上更亮一点、
     * 蓝光更暗一点，这个差异在「是不是花壁纸」这条判据上不重要。
     */
    private static double grayOf(int argb) {
        return ((argb >> 16 & 0xFF) + (argb >> 8 & 0xFF) + (argb & 0xFF)) / 3.0;
    }

    /**
     * 掐头去尾之后剩下的样本区间 {@code {起点, 终点}}（终点不含）。
     *
     * <p>样本太少时退回整组：掐完就空了不算「没有结论」。
     */
    private static int[] trimmedRange(int count) {
        int trim = (int) Math.floor(count * TRIM_FRACTION);
        int from = trim;
        int to = count - trim;
        if (to - from < 1) {
            return new int[]{0, count};
        }
        return new int[]{from, to};
    }

    /** 在排好序的亮度数组上算方差（掐头去尾区间由调用方给出）。 */
    private static double varianceOf(double[] luminance, int[] range) {
        int from = range[0];
        int to = range[1];
        if (to - from < 2) {
            return 0.0;
        }
        double sum = 0;
        for (int i = from; i < to; i++) {
            sum += luminance[i];
        }
        double mean = sum / (to - from);
        double squares = 0;
        for (int i = from; i < to; i++) {
            double delta = luminance[i] - mean;
            squares += delta * delta;
        }
        return squares / (to - from);
    }

    /**
     * 把一段「视图坐标系」的区间换算成位图像素坐标 {@code [起点, 长度]}。
     *
     * <p>壁纸按 centerCrop 绘制：位图被等比放大到盖住整屏、超出部分居中裁掉，
     * 所以视图上的一点与位图上的一点不是 1:1，得先用 {@link WallpaperFit#centerCrop}
     * 拿到绘制矩形再按比例换算。换算出来的区间一律钳进位图范围，
     * 裁切边缘那一两个像素不会被当成越界。
     *
     * @param viewStart 区间起点（视图坐标）
     * @param viewEnd   区间终点（视图坐标）
     * @param dstStart  位图绘制矩形的起点（同一坐标轴）
     * @param dstSpan   位图绘制矩形的长度（同一坐标轴）
     * @param bitmapSize 位图在该轴上的像素数
     * @return {@code {起点, 长度}}；参数非法或换算后为空时返回 {@code null}
     */
    public static int[] bitmapSpan(double viewStart, double viewEnd,
                                   double dstStart, double dstSpan, int bitmapSize) {
        if (bitmapSize <= 0 || dstSpan <= 0 || !(viewEnd > viewStart)) {
            return null;
        }
        double scale = bitmapSize / dstSpan;
        int from = clamp((int) Math.floor((viewStart - dstStart) * scale), 0, bitmapSize - 1);
        int to = clamp((int) Math.ceil((viewEnd - dstStart) * scale), from + 1, bitmapSize);
        return new int[]{from, to - from};
    }

    /**
     * 位图上某块矩形区域的「掐头去尾均值亮度」——视图一路的完整入口。
     *
     * <p>壁纸按 centerCrop 绘制：位图被等比放大到盖住整屏、超出部分居中裁掉，
     * 所以视图上的一点与位图上的一点不是 1:1。本方法把视图矩形经
     * {@link WallpaperFit#centerCrop} 换算到位图矩形再取样，
     * 换算（{@link #bitmapSpan}）、取像素（{@link BackdropPixelReader}）、
     * 求均值（{@link #trimmedMeanLuminance}）三步各只写一处，本方法只串起来。
     *
     * @param bitmap      当前壁纸位图；为 null / 已回收 / 尺寸为 0 时返回 NaN
     * @param imageKind   当前壁纸是否是可采样的图片态（视频 / 动态壁纸没有静态位图）
     * @param viewWidth   壁纸视图宽
     * @param viewHeight  壁纸视图高
     * @param left        区域左边界（视图坐标）
     * @param top         区域上边界
     * @param right       区域右边界
     * @param bottom      区域下边界
     * @return 0~1 的相对亮度；采不到时返回 {@link Double#NaN}，调用方据此走兜底
     */
    public static double luminanceOf(Bitmap bitmap, boolean imageKind,
                                     int viewWidth, int viewHeight,
                                     int left, int top, int right, int bottom) {
        int[] sampled = sampleRegion(bitmap, imageKind, viewWidth, viewHeight,
                left, top, right, bottom);
        // 默认车壁纸是暗夜街景 + 亮街灯，平均值极低（实测 0.006）会判成白字，
        // 而字恰好压在街灯上——日期行实测只有 1.33:1。
        return sampled == null ? Double.NaN : brightLuminance(sampled, sampled.length);
    }

    /**
     *
     * <p><b>为什么要一次采样给三个数</b>：卡片底的自适应需要<b>同时</b>知道
     * 「这块底有多亮」（文字兜底选色用）、「这块壁纸明暗有多散」（判是不是花壁纸，
     * 线性亮度口径）与「眼睛看到的平不平」（判是不是花壁纸，灰度口径）。
     * 分三次采就是三次读像素、三次排序——老车机上那是一次白付的合成开销。
     * 本方法读一次像素，三个数都从同一批像素上出。
     *
     * @param bitmap      当前壁纸位图；为 null / 已回收 / 尺寸为 0 时返回 null
     * @param imageKind   当前壁纸是否是可采样的图片态
     * @param viewWidth   壁纸视图宽
     * @param viewHeight  壁纸视图高
     * @param left        区域左边界（视图坐标）
     * @param top         区域上边界
     * @param right       区域右边界
     * @param bottom      区域下边界
     * @return {@code {平均亮度, 方差, 灰度标准差}}；采不到时返回 {@code null}
     */
    public static double[] meanVarianceAndSigmaOf(Bitmap bitmap, boolean imageKind,
                                                   int viewWidth, int viewHeight,
                                                   int left, int top, int right, int bottom) {
        int[] pixels = sampleRegion(bitmap, imageKind, viewWidth, viewHeight,
                left, top, right, bottom);
        if (pixels == null) {
            return null;
        }
        double[] luminance = sortedLuminances(pixels, pixels.length);
        if (luminance == null) {
            return null;
        }
        int[] range = trimmedRange(luminance.length);
        double sum = 0;
        for (int i = range[0]; i < range[1]; i++) {
            sum += luminance[i];
        }
        double mean = sum / (range[1] - range[0]);
        return new double[]{
                mean,
                varianceOf(luminance, range),
                trimmedGraySigma(pixels, pixels.length)};
    }

    /**
     * 求一组像素相对亮度的中位数，避免少量局部高光或亮边把主体暗底均值拉过 0.1791 阈值。
     *
     * @return {@code 0..1} 相对亮度中位数；入参非法时返回 {@link Double#NaN}
     */
    public static double medianLuminance(int[] argb, int count) {
        double[] luminance = sortedLuminances(argb, count);
        if (luminance == null) {
            return Double.NaN;
        }
        int mid = luminance.length / 2;
        if ((luminance.length & 1) == 1) {
            return luminance[mid];
        }
        return (luminance[mid - 1] + luminance[mid]) * 0.5;
    }

    /**
     * 求视图指定矩形背后壁纸像素的相对亮度中位数。
     *
     * @return {@code 0..1} 相对亮度中位数；采不到时返回 {@link Double#NaN}
     */
    public static double medianLuminanceOf(Bitmap bitmap, boolean imageKind,
                                           int viewWidth, int viewHeight,
                                           int left, int top, int right, int bottom) {
        int[] pixels = sampleRegion(bitmap, imageKind, viewWidth, viewHeight,
                left, top, right, bottom);
        return pixels == null ? Double.NaN : medianLuminance(pixels, pixels.length);
    }

    /**
     * 把视图矩形换算到位图矩形并读像素——视图一路的公共前半段。
     *
     * <p>换算（{@link #bitmapSpan}）与取像素（{@link BackdropPixelReader}）各只写一处，
     * 本方法只串起来；上层三个入口（均值 / 方差 / 均值+方差）都走它。
     *
     * @return 采样到的 ARGB 数组；采不到时返回 {@code null}
     */
    private static int[] sampleRegion(Bitmap bitmap, boolean imageKind,
                                      int viewWidth, int viewHeight,
                                      int left, int top, int right, int bottom) {
        if (bitmap == null || bitmap.isRecycled() || !imageKind) {
            return null;
        }
        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0 || bw <= 0 || bh <= 0) {
            return null;
        }
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(bw, bh, viewWidth, viewHeight);
        int[] cols = bitmapSpan(left, right, dst.left, dst.width(), bw);
        int[] rows = bitmapSpan(top, bottom, dst.top, dst.height(), bh);
        if (cols == null || rows == null) {
            return null;
        }
        return BackdropPixelReader.read(bitmap, cols[0], rows[0], cols[1], rows[1]);
    }

    private static int clamp(int value, int low, int high) {
        if (value < low) {
            return low;
        }
        return value > high ? high : value;
    }
}
