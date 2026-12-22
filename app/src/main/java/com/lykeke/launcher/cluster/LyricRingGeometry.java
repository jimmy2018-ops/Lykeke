package com.lykeke.launcher.cluster;

/**
 * 环形歌词进度的几何（纯计算，零 Android import，差距表 #54）。
 *
 * <p><b>它算什么</b>：把「唱到第几句 / 本句唱到哪」折算成一个环形扇区的起止角度，
 * 外加这个环该画多大、轨道多粗。全部是加减法与三角函数，可以在 JVM 单测里逐角断言。
 *
 * <p><b>角度口径</b>：沿用 {@code Canvas#drawArc} 的约定——0° 在三点钟方向、顺时针为正。
 * 起点固定在 {@link #START_ANGLE}（12 点钟），一句话只写一次，四个调用点不再各自
 * {@code -90}，改起点时只改这一个常量。
 *
 * <p><b>为什么不用 {@code RotateAnimation} 或属性动画转环</b>：进度环是「当前进度」的
 * 快照，不是动效。用属性动画转一道，暂停时环会继续飘，且熄火断电后无从恢复。
 * 每帧按 {@code fraction} 现算角度，静止时一帧都不重绘（见 {@code ClusterLyricRing}）。
 */
public final class LyricRingGeometry {

    /** 进度弧起点：12 点钟方向（{@code drawArc} 口径）。 */
    public static final float START_ANGLE = -90f;

    /** 一整圈的角度。 */
    public static final float FULL_SWEEP = 360f;

    /** 环宽（dp）：3dp 与仪表投屏那条横进度条同档，切过来不显得突变。 */
    public static final int RING_WIDTH_DP = 3;

    /** 环与歌词文字的间距（dp）。 */
    public static final int RING_GAP_DP = 8;

    private LyricRingGeometry() {
    }

    /**
     * 进度 → 扫过的角度。
     *
     * @param fraction 进度 {@code [0,1]}；NaN / 负数按 0，超过 1 按满圈
     * @return 角度 {@code [0,360]}
     */
    public static float sweepAngle(float fraction) {
        return FULL_SWEEP * clamp01(fraction);
    }

    /**
     * 环的外接矩形边长（像素）：取短边，扣掉两侧留白。
     *
     * <p>环是正圆，所以取短边而不是宽高各算一次——宽高各算会在横长视图上画出一个椭圆，
     * 与「环形进度」的语义不符。
     *
     * @param width  视图宽（像素）
     * @param height 视图高（像素）
     * @param inset  四周留白（像素，非负）
     * @return 直径；尺寸非正或留白吃掉全部空间时返回 0（不画）
     */
    public static int diameter(int width, int height, int inset) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        int safeInset = Math.max(0, inset);
        int usable = Math.min(width, height) - safeInset * 2;
        return Math.max(0, usable);
    }

    /**
     * 环的描边宽度（像素）：不超过直径的六分之一。
     *
     * <p>上限是为了小尺寸下环不要糊成一块实心饼——仪表盘歌词条的高度可能只有一百多像素，
     * 3dp 在 320dpi 上是 9px，直径 90px 时环占掉 1/5，仍能看出环内空白。
     *
     * @param density 屏幕密度（1.0 = mdpi）
     * @param diameterPx 环直径（像素）
     * @return 描边宽度，至少 1px
     */
    public static int strokeWidth(float density, int diameterPx) {
        float densitySafe = density > 0f ? density : 1f;
        int base = Math.max(1, Math.round(RING_WIDTH_DP * densitySafe));
        if (diameterPx <= 0) {
            return base;
        }
        int cap = Math.max(1, diameterPx / 6);
        return Math.min(base, cap);
    }

    /**
     * 圆环中线矩形的左上角与边长（{@code drawArc} 要的是中线矩形，描边向两侧各溢出半宽）。
     *
     * @param width      视图宽
     * @param height     视图高
     * @param inset      四周留白
     * @param strokePx   描边宽度
     * @return {@code [left, top, edge]}；无法绘制时 {@code {0,0,0}}
     */
    public static int[] ringBox(int width, int height, int inset, int strokePx) {
        int diameter = diameter(width, height, inset);
        if (diameter <= 0) {
            return new int[]{0, 0, 0};
        }
        int half = Math.max(0, strokePx) / 2;
        int edge = Math.max(1, diameter - half * 2);
        int left = (width - edge) / 2;
        int top = (height - edge) / 2;
        return new int[]{left, top, edge};
    }

    /**
     * 环里那行歌词的排版中线：环心往上抬半个字高，让文字垂直居中。
     *
     * @param centerY 环心纵坐标（像素）
     * @param textSizePx 字号（像素）
     * @return 文字基线纵坐标
     */
    public static float textBaseline(int centerY, float textSizePx) {
        float size = textSizePx > 0f ? textSizePx : 0f;
        return centerY + size / 2f - size * 0.15f;   // 0.15 是常见字体的视觉下移补偿
    }

    /**
     * 钳到 {@code [0,1]}；{@code NaN} 归零（{@code NaN} 的比较恒 false，必须单独判）。
     *
     * @param value 原始值
     * @return 钳制后的值
     */
    public static float clamp01(float value) {
        if (Float.isNaN(value) || value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }
}
