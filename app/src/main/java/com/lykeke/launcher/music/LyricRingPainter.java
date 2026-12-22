package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.TypedValue;
import android.view.View;

import java.util.List;

/**
 * 全屏歌词页封面外圈的<b>环形</b>渐变进度（UI 表现层，自绘）。
 *
 * <p><b>和 {@link LyricGradientProgressDrawable} 什么关系</b>：没关系，也不该有关系。
 * 那是<b>线性</b>进度条（3dp 高的一条横线，画在 {@code cluster/ClusterLyricPanel} 里），
 * 本类是<b>环形</b>（绕封面一圈）。两者形状、着色器、用法都不同，
 * 合成一个类只会让两边都长出一堆 if；本类另起名字、另存一份实现。
 *
 * <p><b>画什么</b>：封面外框外扩一圈 3dp 的轨道 + 从 0 走到 {@code fraction} 的
 * {@link SweepGradient} 弧。底色整圈先铺（暗档），进度弧后盖上去，
 * 于是「走没走到」一眼可辨。
 *
 * <p><b>API 19 可用</b>：{@link SweepGradient} / {@link Canvas#drawArc} /
 * {@link TypedValue} 都是 API 1 起就有的接口，未使用高版本 API。
 *
 * <p><b>零资源改动</b>：起止色由调用方按 {@code R.color.accent} / {@code R.color.accent_dim}
 * 读出来传进来，环宽按 density 换算，不加 dimens / color 条目。
 */
public final class LyricRingPainter {

    /** 环宽（dp）。 */
    private static final int RING_WIDTH_DP = 3;

    /** 轨道底色透明度：压暗一点，不与进度弧抢视觉。 */
    private static final int TRACK_ALPHA = 0x40;

    /** 封面与环之间的间隙（dp），让环不贴着封面边。 */
    private static final int RING_GAP_DP = 4;

    /** 进度弧起始角：从 12 点方向顺时针走。 */
    private static final float START_ANGLE = -90f;

    /** 一整圈的角度。 */
    private static final float FULL_SWEEP = 360f;

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ringRect = new RectF();
    private final int ringWidthPx;
    private final int gapPx;
    private int startColor;
    private int endColor;

    /** 着色器按当前环矩形建一次即复用；矩形尺寸变了才重建。 */
    private SweepGradient shader;
    private float shaderRadius;

    /**
     * @param resources  取 density；为 null 时按 density=1 换算
     * @param startColor 渐变的起点色（{@code R.color.accent}）
     * @param endColor   渐变的终点色（{@code R.color.accent_dim}）
     */
    public LyricRingPainter(Resources resources, int startColor, int endColor) {
        float density = resources == null ? 1f : resources.getDisplayMetrics().density;
        this.ringWidthPx = Math.max(1, Math.round(RING_WIDTH_DP * density));
        this.gapPx = Math.round(RING_GAP_DP * density);
        this.startColor = startColor;
        this.endColor = endColor;
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(ringWidthPx);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(ringWidthPx);
    }

    /**
     * 以 anchor 的外框为基准画环（三参旧口径：anchor 的坐标按它相对父容器的
     * {@code getLeft()/getTop()} 直接当画布坐标）。
     *
     * <p>保留这一口径是为了调用点零变化；音乐全屏页改用五参（封面嵌在多层容器里，
     * 父链累加不为零）。
     *
     * @param canvas   画布（调用方坐标系）
     * @param anchor   封面视图
     * @param fraction 进度，{@code [0,1]}；越界已钳制
     */
    public void drawAround(Canvas canvas, View anchor, float fraction) {
        if (anchor == null) {
            drawAround(canvas, anchor, fraction, 0, 0);   // 交给五参的 null guard 统一收口
            return;
        }
        drawAround(canvas, anchor, fraction, anchor.getLeft(), anchor.getTop());
    }

    /**
     * 以 anchor 的外框为基准画环，anchor 左上角在画布坐标系里的位置由
     * {@code (originX, originY)} 给出。
     *
     * <p><b>为什么画笔要显式收原点</b>：与 {@link CoverGlowPainter#draw(Canvas, View, int, int, int)}
     * 同一口径——{@link View#getLeft()} / {@link View#getTop()} 是相对父容器的坐标，
     * 画布是画布持有者的坐标系。调用方用 {@link com.lykeke.launcher.ui.ViewOffset#in}
     * 换算后传入；该返回值<b>已包含 anchor 自己的 left/top</b>，所以这里直接平移，
     * 不再重复加 {@code anchor.getLeft()}（否则就是两倍偏移）。
     *
     * @param canvas    画布（调用方坐标系）
     * @param anchor    封面视图
     * @param fraction  进度，{@code [0,1]}；越界已钳制
     * @param originX  anchor 左上角在画布坐标系里的 x
     * @param originY  anchor 左上角在画布坐标系里的 y
     */
    public void drawAround(Canvas canvas, View anchor, float fraction, int originX, int originY) {
        if (canvas == null || anchor == null || anchor.getWidth() <= 0 || anchor.getHeight() <= 0) {
            return;
        }
        ringRect.set(0f, 0f, anchor.getWidth(), anchor.getHeight());
        ringRect.inset(-ringWidthPx / 2f - gapPx, -ringWidthPx / 2f - gapPx);
        canvas.save();
        canvas.translate(originX, originY);
        drawRing(canvas, ringRect, fraction);
        canvas.restore();
    }

    /**
     * 在给定矩形上画环（已平移好坐标系）。
     *
     * @param canvas   画布
     * @param bounds   环的中线矩形
     * @param fraction 进度，{@code [0,1]}
     */
    public void drawRing(Canvas canvas, RectF bounds, float fraction) {
        if (canvas == null || bounds == null || bounds.isEmpty()) {
            return;
        }
        float clamped = clamp01(fraction);
        trackPaint.setColor(startColor);
        trackPaint.setAlpha(TRACK_ALPHA);
        canvas.drawArc(bounds, START_ANGLE, FULL_SWEEP, false, trackPaint);
        if (clamped <= 0f) {
            return;
        }
        arcPaint.setShader(ensureShader(bounds, clamped));
        canvas.drawArc(bounds, START_ANGLE, FULL_SWEEP * clamped, false, arcPaint);
    }

    /**
     * 第 index 行歌词在整首里的位置比例。
     *
     * <p>纯函数，零 Android 依赖，供 JVM 单测直接调用。口径：
     * <ul>
     *   <li>无歌词（null / 空表）或 index 越界 → {@code 0f}（画空环，不崩）</li>
     *   <li>{@code duration <= 0}（还没有时长信息）→ {@code 0f}</li>
     *   <li>否则按「该行开始时间 / 总时长」，越界钳到 {@code [0,1]}</li>
     * </ul>
     *
     * <p>用行首时间而不是行内插值：环是「唱到第几句了」的宏观刻度，
     * 行内插值已由 {@link LyricWipeTextView} 的擦除高亮表达，两处重复没有意义。
     *
     * @param lines      歌词行，可为 null
     * @param index      当前行下标
     * @param durationMs 总时长（毫秒）
     * @return {@code [0,1]} 的比例，正常路径不会返回 {@code NaN}
     */
    public static float fractionOf(List<LyricLine> lines, int index, int durationMs) {
        if (lines == null || lines.isEmpty() || index < 0 || index >= lines.size()) {
            return 0f;
        }
        LyricLine line = lines.get(index);
        if (line == null || durationMs <= 0) {
            return 0f;
        }
        return clamp01((float) line.timeMs / (float) durationMs);
    }

    /** 钳到 {@code [0,1]}；{@code NaN} 一律归零（{@code NaN} 的比较恒 false，必须单独判）。 */
    private static float clamp01(float value) {
        if (Float.isNaN(value) || value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }

    /**
     * 把主色压暗成渐变的终点色（纯函数，零 Android 依赖）。
     *
     * <p>为什么不读 {@code R.color.accent_dim}：本轮红线要求 {@code res/**} 零 diff，
     * 而本仓库只有 {@code accent} / {@code accent_blue} / {@code accent_cyan} 三个亮色，
     * 没有暗档条目。自己算比新增资源更守红线，也能保证终点色与起点色<b>同色系</b>——
     * 换了主色，环的暗端自动跟着走。
     *
     * @param color  起点色（ARGB）
     * @param factor 压暗系数，{@code [0,1]}；越界钳制
     * @return 压暗后的不透明色，alpha 沿用入参
     */
    public static int dimOf(int color, float factor) {
        float scale = clamp01(factor);
        int alpha = (color >>> 24) & 0xFF;
        int red = Math.round(((color >> 16) & 0xFF) * scale);
        int green = Math.round(((color >> 8) & 0xFF) * scale);
        int blue = Math.round((color & 0xFF) * scale);
        return (alpha << 24) | (red << 16) | (green << 8) | blue;
    }

    /**
     *
     * <p>切档时要连着色器一起作废——{@link #shader} 是把颜色烘进去的
     * {@code SweepGradient}，只改字段不重建，环还是上一档的颜色。
     *
     * @param start 起始色（当档墨色）
     * @param end   终点色（当档墨色压暗一档）
     */
    public void setColors(int start, int end) {
        if (startColor == start && endColor == end) {
            return;
        }
        this.startColor = start;
        this.endColor = end;
        this.shader = null;      // 颜色变了，旧着色器作废
        this.shaderRadius = 0f;
    }

    /** 着色器按半径建一次：SweepGradient 的位置参数在像素空间，半径变了一定要重建。 */
    private SweepGradient ensureShader(RectF bounds, float fraction) {
        float radius = Math.min(bounds.width(), bounds.height()) / 2f;
        if (shader == null || Math.abs(radius - shaderRadius) > 0.5f) {
            shader = new SweepGradient(bounds.centerX(), bounds.centerY(),
                    new int[]{startColor, endColor, startColor}, new float[]{0f, 0.6f, 1f});
            shaderRadius = radius;
        }
        return shader;
    }
}
