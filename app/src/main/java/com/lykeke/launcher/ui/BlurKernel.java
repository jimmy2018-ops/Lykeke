package com.lykeke.launcher.ui;

/**
 * 降采样高斯模糊的算术（纯计算，零 Android import，差距表 #27 / #28）。
 *
 * <p><b>为什么还要一条纯 Java 的模糊</b>：{@link PanelBlurPainter} 的模糊走
 * {@code RenderScript}，而部分车机固件把它裁掉了（装得上、跑不起来）。那时如果只剩
 * 「半透明遮罩」一档，用户在那些车上永远看不到背景模糊——而背景模糊默认开（玻璃各层不依赖它）。
 *
 * <p><b>为什么用三次盒式模糊近似高斯</b>：一维卷积 O(n·r) 在 512px 的图上是几百万次乘加，
 * 老车机的 ARM 核扛不住；「横向滑窗 + 纵向滑窗重复三次」是 O(n) 的，
 * 且按中心极限定理，三次盒式滤波的结果与高斯在视觉上不可分辨（这也是 {@code StackBlur}
 * 一类实现的数学基础）。本类不复用任何第三方代码，是照这条数学事实自己写的。
 *
 * <p><b>本类只算 int[]，不碰 Bitmap</b>：于是「滑窗边界怎么写、重复几次、半径怎么折算」
 * 三条边界全部能在 JVM 单测里逐像素断言。取图 / 回写由 {@link BlurGaussian} 做。
 */
public final class BlurKernel {

    /** 盒式模糊重复次数：三次之后与高斯不可分辨，再多次只是白花算力。 */
    public static final int PASSES = 3;

    /** 最大半径（像素）：再大就只是把图糊成纯色，没有「玻璃纹理」可言。 */
    public static final int MAX_RADIUS = 40;

    private BlurKernel() {
    }

    /**
     * 对一张 ARGB 位图的像素做降采样三次盒式模糊（原地改写）。
     *
     * <p>像素按 {@code 0xAARRGGBB} 排列、行优先（与 {@code Bitmap.getPixels} 一致）。
     *
     * @param pixels 像素数组，长度必须 ≥ {@code width * height}
     * @param width  图宽
     * @param height 图高
     * @param radius 半径（像素）；≤0 或尺寸非法时<b>原样不改</b>
     */
    public static void blur(int[] pixels, int width, int height, int radius) {
        if (pixels == null || width <= 0 || height <= 0 || radius <= 0) {
            return;
        }
        if (pixels.length < width * height) {
            return;
        }
        int safe = Math.min(radius, MAX_RADIUS);
        int[] scratch = new int[pixels.length];
        for (int pass = 0; pass < PASSES; pass++) {
            blurHorizontal(pixels, scratch, width, height, safe);
            blurVertical(scratch, pixels, width, height, safe);
        }
    }

    /** 横向滑窗：对每一行做一次盒式平均。 */
    private static void blurHorizontal(int[] src, int[] dst, int width, int height, int radius) {
        for (int y = 0; y < height; y++) {
            int row = y * width;
            blurLine(src, row, 1, dst, row, 1, width, radius);
        }
    }

    /** 纵向滑窗：对每一列做一次盒式平均。 */
    private static void blurVertical(int[] src, int[] dst, int width, int height, int radius) {
        for (int x = 0; x < width; x++) {
            blurLine(src, x, width, dst, x, width, height, radius);
        }
    }

    /**
     * 一条线（一行或一列）的滑窗平均。
     *
     * <p><b>边界怎么处理</b>：越界位置按「钳到最近的合法下标」采样（clamp-to-edge）。
     * 换成「补 0」会让图的边缘变黑一圈——底图压在卡片上时，四边会出现一条暗边，
     * 这正是「边缘发黑」这类缺陷的来源。钳制则让边缘像素复制自身，视觉上无痕。
     *
     * @param src    源
     * @param srcOff 起点下标
     * @param srcStep 步长（行内为 1，跨行为 width）
     * @param dst    目标
     * @param dstOff 目标起点
     * @param dstStep 目标步长
     * @param length 长度
     * @param radius 半径
     */
    private static void blurLine(int[] src, int srcOff, int srcStep, int[] dst, int dstOff,
                                 int dstStep, int length, int radius) {
        int window = radius * 2 + 1;
        long sumA = 0L;
        long sumR = 0L;
        long sumG = 0L;
        long sumB = 0L;
        // 先把 [0-radius, 0+radius] 这段算进累加器（越界按钳制取值）
        for (int i = -radius; i <= radius; i++) {
            int color = src[srcOff + clamp(i, length) * srcStep];
            sumA += (color >>> 24) & 0xFF;
            sumR += (color >> 16) & 0xFF;
            sumG += (color >> 8) & 0xFF;
            sumB += color & 0xFF;
        }
        for (int i = 0; i < length; i++) {
            dst[dstOff + i * dstStep] = pack((int) (sumA / window), (int) (sumR / window),
                    (int) (sumG / window), (int) (sumB / window));
            int outgoing = src[srcOff + clamp(i - radius, length) * srcStep];
            int incoming = src[srcOff + clamp(i + radius + 1, length) * srcStep];
            sumA += ((incoming >>> 24) & 0xFF) - ((outgoing >>> 24) & 0xFF);
            sumR += ((incoming >> 16) & 0xFF) - ((outgoing >> 16) & 0xFF);
            sumG += ((incoming >> 8) & 0xFF) - ((outgoing >> 8) & 0xFF);
            sumB += (incoming & 0xFF) - (outgoing & 0xFF);
        }
    }

    /** 把下标钳到 {@code [0, length-1]}，越界不抛异常。 */
    static int clamp(int index, int length) {
        if (index < 0) {
            return 0;
        }
        return index >= length ? Math.max(0, length - 1) : index;
    }

    /** 四个通道合成 ARGB。 */
    static int pack(int alpha, int red, int green, int blue) {
        return (clampChannel(alpha) << 24) | (clampChannel(red) << 16)
                | (clampChannel(green) << 8) | clampChannel(blue);
    }

    /** 通道值钳到 0~255（滑窗的浮点截断不会越界，但算错了也不该画出花屏）。 */
    static int clampChannel(int value) {
        if (value < 0) {
            return 0;
        }
        return value > 255 ? 255 : value;
    }
}
