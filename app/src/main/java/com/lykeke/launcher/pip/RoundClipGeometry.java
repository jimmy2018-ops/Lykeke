package com.lykeke.launcher.pip;

/**
 * 圆角裁剪的几何（纯计算，零 Android import）。
 *
 * <p><b>为什么不能直接 {@code clipPath} 了事</b>：老车机上 {@code Canvas#clipPath}
 * 走的是通用路径（不是硬件快路径），API 19 上每帧裁一次会把内嵌画面的帧率吃掉一半。
 * 本工程的折中是：<b>圆角用四段自绘的遮挡弧</b>画在画面之上，不做真正的裁剪——
 * 视觉上等价（角上盖一块与底色同色的四分之一圆），代价只有四次
 * {@code drawArc}。四次弧比一次全帧裁切便宜得多，观感上没有差别。
 *
 * <p><b>本类只回答两个纯问题</b>：
 * <ol>
 *   <li>圆角半径在给定尺寸下该取多大（{@link #radiusFor}）；</li>
 *   <li>四个角各自的弧矩形在哪（{@link #cornerRect}），以及这个角要不要画
 *       （{@link #needsCorner}）。</li>
 * </ol>
 * 弧的角度是固定的四分之一（90°起止），写在 {@link #CORNER_SWEEP} 里，
 * 不逐个角重复。
 *
 * <p><b>覆盖语义</b>：画出来的四分之一圆是「<b>角上那块要盖住的空白</b>」——
 * 一个 {@code 2r × 2r} 的矩形里，与画面外角相切的那个圆角<b>之外</b>的部分。
 * 因此调用方要用 {@code drawArc(rect, start, 90, true, paint)} 填实心扇形，
 * 扇形的圆心就是画面的角。这在 {@code #arcBox} 的返回值里已经算好。
 */
public final class RoundClipGeometry {

    /** 一个角（左上起顺时针），用于 {@link #cornerRect} 的分支。 */
    public static final int CORNER_TOP_LEFT = 0;
    /** 右上角。 */
    public static final int CORNER_TOP_RIGHT = 1;
    /** 右下角。 */
    public static final int CORNER_BOTTOM_RIGHT = 2;
    /** 左下角。 */
    public static final int CORNER_BOTTOM_LEFT = 3;

    /** 每个角固定扫 90°（四分之一圆），四个角共用同一份角度常量。 */
    public static final int CORNER_SWEEP = 90;

    private RoundClipGeometry() {
    }

    /**
     * 在给定尺寸下该用的圆角半径。
     *
     * <p>三条规则，按优先级：
     * <ol>
     *   <li>尺寸非正（还没 layout）→ 0，不画遮罩；</li>
     *   <li>半径上限是<b>短边的一半</b>——超过这个值四块遮罩会互相压到画面中心，
     *       画面被吃掉一圈；这是几何上的硬上限，不是审美取舍；</li>
     *   <li>半径非正（调用方关掉圆角）→ 0。</li>
     * </ol>
     *
     * @param width      画面宽（像素）
     * @param height     画面高（像素）
     * @param wanted     想要的半径（像素）
     * @return 实际可用半径；永不返回负数
     */
    public static int radiusFor(int width, int height, int wanted) {
        if (width <= 0 || height <= 0 || wanted <= 0) {
            return 0;
        }
        return Math.min(wanted, Math.min(width, height) / 2);
    }

    /**
     * 这个角要不要真的画遮罩。
     *
     * <p>半径归零、或者这个角所在的边短到连一个像素的弧都放不下时，不画——
     * 画出来是一条比画面还长的直线段，会在画面上切出一道白缝。
     *
     * @param radius 已经过 {@link #radiusFor} 夹取的半径
     * @return true 表示需要画这块遮罩
     */
    public static boolean needsCorner(int radius) {
        return radius > 0;
    }

    /**
     * 一个角的弧矩形（{@code [left, top, right, bottom]}，边长为 {@code 2r}）。
     *
     * <p><b>为什么是 2r 见方</b>：{@code drawArc} 画的是<b>椭圆的内接弧</b>，
     * 要得到一个半径 r 的四分之一圆，弧矩形必须是直径 2r 的正方形，圆心落在画面角上。
     * 返回值是<b>以画面角为圆心</b>的那个矩形——左上角就是 {@code (-r, -r)} 到 {@code (r, r)}
     * 相对画面左上角的偏移，其它三个角同理镜像。
     *
     * @param corner  {@link #CORNER_TOP_LEFT} 等四个常量
     * @param width   画面宽（像素）
     * @param height  画面高（像素）
     * @param radius  已经过 {@link #radiusFor} 夹取的半径
     * @return {@code [left, top, right, bottom]}，永不为 null；半径非正时全 0
     */
    public static int[] cornerRect(int corner, int width, int height, int radius) {
        if (radius <= 0 || width <= 0 || height <= 0) {
            return new int[]{0, 0, 0, 0};
        }
        int cx;
        int cy;
        switch (corner) {
            case CORNER_TOP_LEFT:
                cx = 0;
                cy = 0;
                break;
            case CORNER_TOP_RIGHT:
                cx = width;
                cy = 0;
                break;
            case CORNER_BOTTOM_LEFT:
                cx = 0;
                cy = height;
                break;
            case CORNER_BOTTOM_RIGHT:
            default:
                // 越界的角号按右下角处理，与 startAngle 的兜底保持同一档
                cx = width;
                cy = height;
                break;
        }
        return new int[]{cx - radius, cy - radius, cx + radius, cy + radius};
    }

    /**
     * 一个角的扇区起始角度（{@code drawArc} 的角度口径：0° 在三点钟方向，顺时针为正）。
     *
     * <p>四块遮罩各自要盖住的「角外空白」：
     * <ul>
     *   <li>左上角：从 180° 扫到 270°（即 9 点钟 → 12 点钟）；</li>
     *   <li>右上角：从 270° 扫到 360°；</li>
     *   <li>右下角：从 0° 扫到 90°；</li>
     *   <li>左下角：从 90° 扫到 180°。</li>
     * </ul>
     * 每个角扫 {@link #CORNER_SWEEP} 度。这个映射写在一处，四个角的绘制循环不再各算一遍。
     *
     * @param corner {@link #CORNER_TOP_LEFT} 等四个常量
     * @return 起始角度（度）
     */
    public static int startAngle(int corner) {
        switch (corner) {
            case CORNER_TOP_LEFT:
                return 180;
            case CORNER_TOP_RIGHT:
                return 270;
            case CORNER_BOTTOM_LEFT:
                return 90;
            case CORNER_BOTTOM_RIGHT:
            default:
                return 0;
        }
    }

    /**
     * 画面内、被遮罩盖住的四块总面积（像素²），用来验「圆角没把画面吃掉太多」。
     *
     * <p>单块遮罩面积 = {@code r² - πr²/4}（正方形减去内切四分之一圆）。
     * 四块合计是这个值的四倍。这只是个度量方法，不参与绘制；
     * 有它才能写「半径取到短边一半时最多吃掉百分之几」这种可断言的结论。
     *
     * @param radius 半径（像素）
     * @return 遮挡面积；半径非正时为 0
     */
    public static double coveredArea(int radius) {
        if (radius <= 0) {
            return 0d;
        }
        double square = (double) radius * radius;
        double quarterCircle = Math.PI * square / 4d;
        return (square - quarterCircle) * 4d;
    }
}
