package com.lykeke.launcher.desktop;

/**
 * 圆形地图裁剪的几何（纯计算，零 Android import，差距表 #12）。
 *
 * <p><b>为什么不直接 {@code clipPath} 一个圆</b>：老车机上 {@code Canvas#clipPath}
 * 走的是通用路径（不是硬件快路径），每帧裁一次会明显掉帧；所以本工程的圆形裁剪
 * 仍然走「{@code clipPath} 一次画圆」这一条，只在尺寸 / 形态真的变化时才重算路径——
 * 本类负责把「该不该重算」和「圆画在哪、多大」算清楚，绘制侧只做一次
 * {@code clipPath}，不做逐像素遮罩。
 *
 * <p><b>圆形是可选形态，不是唯一形态</b>：车机地图区域是横长矩形，做成正圆会切掉
 * 大半画面。所以本类同时给出两种形态：{@link #SHAPE_ROUND_RECT}（圆角矩形，出厂档）
 * 与 {@link #SHAPE_CIRCLE}（正圆，菜单键切换）。两种形态共用同一个半径上限规则。
 *
 * <p><b>透明区上报</b>：裁掉的部分必须经 {@code gatherTransparentRegion} 报成透明，
 * 否则合成器认为整块矩形都不透明，圆外那四个角会按 {@code windowBackground}
 * 刷成死黑（看着像「圆外面贴了一圈黑框」）。本类给出「矩形减圆」的包围盒，
 * 供 {@link Region} 运算用。
 */
public final class RoundMapGeometry {

    /** 形态：圆角矩形（出厂档，与桌面卡片同一个圆角）。 */
    public static final int SHAPE_ROUND_RECT = 0;

    /** 形态：正圆（半径 = 短边一半，居中）。 */
    public static final int SHAPE_CIRCLE = 1;

    private RoundMapGeometry() {
    }

    /**
     * 形态编号是否合法。
     *
     * @param shape 待判定的形态号
     * @return 只认本类两个常量
     */
    public static boolean isValidShape(int shape) {
        return shape == SHAPE_ROUND_RECT || shape == SHAPE_CIRCLE;
    }

    /**
     * 把任意形态号收敛到合法值（脏值兜底到出厂档，不抛异常）。
     *
     * @param shape 形态号；非法值
     * @return 合法形态号
     */
    public static int normalizeShape(int shape) {
        return isValidShape(shape) ? shape : SHAPE_ROUND_RECT;
    }

    /**
     * 切换形态：圆角矩形 ↔ 正圆。
     *
     * <p>菜单键按一下就在两档之间来回，非法值先收敛再切——按钮不该因为一个脏值失灵。
     *
     * @param shape 当前形态号
     * @return 另一个合法形态号
     */
    public static int toggleShape(int shape) {
        return normalizeShape(shape) == SHAPE_CIRCLE ? SHAPE_ROUND_RECT : SHAPE_CIRCLE;
    }

    /**
     * 正圆的外接正方形（像素，左上右下），居中于给定矩形。
     *
     * <p>直径取<b>短边</b>：车机地图区域是横长矩形，取长边会让圆超出视图上下边界、
     * 两半被裁掉。短边保证整圆都在视图内。
     *
     * @param width  视图宽（像素）
     * @param height 视图高（像素）
     * @return {@code [left, top, right, bottom]}；尺寸非正时返回全 0（不画）
     */
    public static int[] circleBounds(int width, int height) {
        if (width <= 0 || height <= 0) {
            return new int[]{0, 0, 0, 0};
        }
        int diameter = Math.min(width, height);
        int left = (width - diameter) / 2;
        int top = (height - diameter) / 2;
        return new int[]{left, top, left + diameter, top + diameter};
    }

    /**
     * 正圆半径（像素）= 短边一半。
     *
     * @param width  视图宽
     * @param height 视图高
     * @return 半径；尺寸非正时返回 0
     */
    public static int circleRadius(int width, int height) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        return Math.min(width, height) / 2;
    }

    /**
     * 圆角矩形的实际半径：先按短边一半钳一次。
     *
     * <p>与 {@code pip/RoundClipGeometry.radiusFor} 同一条几何硬上限，
     * 但这里不是复用那个类——那是画中画圆角遮罩的算术，参数语义（wanted 半径）不同，
     * 强行共用会让两处都要带一堆 if。
     *
     * @param width  视图宽
     * @param height 视图高
     * @param wanted 想要的半径（像素，来自 {@code card_radius}）
     * @return 实际可用半径，永不为负
     */
    public static int roundRectRadius(int width, int height, int wanted) {
        if (width <= 0 || height <= 0 || wanted <= 0) {
            return 0;
        }
        return Math.min(wanted, Math.min(width, height) / 2);
    }

    /**
     * 当前形态下「被裁掉」的面积占整块矩形面积的百分比（0~100，一位小数意义不大，取整）。
     *
     * <p>给单测与状态提示用：正圆形态在横长矩形上会切掉很多，这个数字要能被断言，
     * 否则「切掉大半画面」只是一句感觉。
     *
     * @param shape  形态号（非法值按圆角矩形处理）
     * @param width  视图宽
     * @param height 视图高
     * @param radius 圆角矩形半径（像素）；正圆形态忽略本参数
     * @return 量化后的裁剪比例，0~100 的整数；尺寸非正时返回 0
     */
    public static int croppedPercent(int shape, int width, int height, int radius) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        double whole = (double) width * height;
        if (normalizeShape(shape) == SHAPE_CIRCLE) {
            double r = Math.min(width, height) / 2d;
            return percentOfCrop(whole, Math.PI * r * r);
        }
        double r = roundRectRadius(width, height, radius);
        double kept = whole - 4d * (r * r - Math.PI * r * r / 4d);
        return percentOfCrop(whole, kept);
    }

    /** 裁剪比例：{@code (whole - kept) / whole * 100}，钳到 0~100 取整。 */
    private static int percentOfCrop(double whole, double kept) {
        if (whole <= 0d) {
            return 0;
        }
        double ratio = (whole - kept) / whole * 100d;
        if (ratio < 0d) {
            return 0;
        }
        return ratio > 100d ? 100 : (int) Math.round(ratio);
    }
}
