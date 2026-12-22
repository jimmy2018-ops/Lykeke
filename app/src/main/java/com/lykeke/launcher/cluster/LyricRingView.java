package com.lykeke.launcher.cluster;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 环形歌词视图（UI 表现层，差距表 #54：歌词渐变环）。
 *
 * <p><b>画什么</b>：一圈渐变进度环，环心是当前这一句歌词。环从 12 点钟方向顺时针走，
 * 走到「本句在整首里的位置」。全部 {@link Canvas} 自绘，<b>零图片素材</b>。
 *
 * <p><b>与既有两个进度组件的关系</b>：
 * <ul>
 *   <li>{@code music/LyricGradientProgressDrawable}：<b>横向</b>进度条，仍在仪表歌词条上；</li>
 *   <li>{@code music/LyricRingPainter}：绕全屏页<b>封面</b>的环，锚点是封面视图；</li>
 *   <li>本类：绕<b>歌词文字</b>的环，锚点是本视图自己，文字在环心。三者几何都不同，
 *       硬合成一个类会让每一处都长出一堆 if；几何算术另收在 {@link LyricRingGeometry}。</li>
 * </ul>
 *
 * <p><b>颜色只走既有令牌</b>：轨道 {@code R.color.divider}、进度 {@code R.color.accent} →
 * {@code R.color.accent_cyan}、文字 {@code R.color.fg}。一个色值都不新增，
 * 对比度由 {@code 仓库校验闸门} 已有的 accent / fg 配对覆盖。
 *
 * <p><b>性能（与 {@code desktop/CabinFlowView} 同一口径）</b>：
 * <ul>
 *   <li><b>静止零重绘</b>：{@link #setLine} 收到同一句同一进度时直接返回，一次
 *       {@code invalidate} 都不发；</li>
 *   <li>绘制期零分配：{@link Paint} / {@link RectF} 全在构造时备好；</li>
 *   <li>着色器只在环径变化时重建一次（{@link SweepGradient} 的圆心在像素空间）。</li>
 * </ul>
 *
 * <p><b>不吃焦点也不吃触摸</b>：仪表盘上的方向键必须继续归仪表盘自己——本视图既不可聚焦，
 * 也不处理任何按键或触摸。
 */
public class LyricRingView extends View {

    /** 轨道透明度：压暗一档，不与进度弧抢视觉。 */
    private static final int TRACK_ALPHA = 0x40;

    /** 文字字号 = 环径 × 本比例；再大就顶到环上了。 */
    private static final float TEXT_SIZE_RATIO = 1f / 6f;

    /** 文字可用的横向占比（环径的份额）：再宽就压到环上。 */
    private static final float TEXT_WIDTH_RATIO = 0.72f;

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** 量文字宽度用的画笔：{@code ellipsize} 要一个 {@link TextPaint}，字号与 {@link #textPaint} 同档。 */
    private final TextPaint measurePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF arcBox = new RectF();

    private final int accentColor;
    private final int accentCyanColor;

    /** 环到视图边缘的留白（像素）：环宽 + 间距，保证描边不被裁。 */
    private final int ringInsetPx;

    /** 着色器缓存：按环径重建。 */
    private SweepGradient shader;
    private int shaderEdge;

    /** 环心歌词的字色（当档的那一支）；{@link #setTextColor} 改它。 */
    private int textInk;

    /** 当前歌词行（空串表示没有歌词）。 */
    private String text = "";

    /** 当前进度 0~1。 */
    private float fraction;

    public LyricRingView(Context context) {
        super(context);
        this.accentColor = context.getResources().getColor(R.color.accent);
        this.accentCyanColor = context.getResources().getColor(R.color.accent_cyan);
        this.ringInsetPx = Math.round((LyricRingGeometry.RING_WIDTH_DP
                + LyricRingGeometry.RING_GAP_DP) * context.getResources()
                .getDisplayMetrics().density);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(context.getResources().getColor(R.color.divider));
        trackPaint.setAlpha(TRACK_ALPHA);
        textInk = context.getResources().getColor(R.color.fg);
        textPaint.setColor(textInk);
        textPaint.setTextAlign(Paint.Align.CENTER);
        setFocusable(false);
        setClickable(false);
    }

    /**
     * 环心歌词的字色。
     *
     * {@code PageTextPalette} 那一套（遍历 {@link android.widget.TextView}）够不着它。
     * 面板底换成日间纯白规范底之后，环心若还写死 {@code R.color.fg}（#F8FAFC 近白），
     * 就是**白字压白底**——所以自绘控件的墨色也要能按档翻。
     *
     * @param color 字色（含 alpha）
     */
    public void setTextColor(int color) {
        if (textInk == color) {
            return;
        }
        textInk = color;
        textPaint.setColor(color);
        invalidate();
    }

    /**
     * 画一句歌词与它的进度。
     *
     * <p><b>同一行同一进度直接返回</b>：这是「静止零重绘」的落点——歌词停在某句不动时，
     * 上层每 500ms 推一次同样的值，本视图一次重绘都不发。
     *
     * @param line     当前行文本；null / 空串表示没有歌词（只画轨道）
     * @param progress 进度 0~1，越界与 NaN 由 {@link LyricRingGeometry#clamp01} 钳制
     */
    public void setLine(String line, float progress) {
        String safe = line == null ? "" : line;
        float value = LyricRingGeometry.clamp01(progress);
        if (safe.equals(text) && value == fraction) {
            return;
        }
        text = safe;
        fraction = value;
        invalidate();
    }

    /** 当前歌词行（供单测与无障碍朗读取用）。 */
    public String line() {
        return text;
    }

    /** 当前进度（已钳制）。 */
    public float fraction() {
        return fraction;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        int stroke = LyricRingGeometry.strokeWidth(getResources().getDisplayMetrics().density,
                LyricRingGeometry.diameter(width, height, ringInsetPx));
        int[] box = LyricRingGeometry.ringBox(width, height, ringInsetPx, stroke);
        if (box[2] <= 0) {
            return;
        }
        arcBox.set(box[0], box[1], box[0] + box[2], box[1] + box[2]);
        arcPaint.setStrokeWidth(stroke);
        trackPaint.setStrokeWidth(stroke);
        drawTrack(canvas);
        drawProgress(canvas);
        drawText(canvas, box);
    }

    /** 轨道：整圈铺一次（暗档），于是「走没走到」一眼可辨。 */
    private void drawTrack(Canvas canvas) {
        canvas.drawArc(arcBox, LyricRingGeometry.START_ANGLE, LyricRingGeometry.FULL_SWEEP,
                false, trackPaint);
    }

    /** 进度弧：从 12 点钟走到当前比例，渐变着色。 */
    private void drawProgress(Canvas canvas) {
        float sweep = LyricRingGeometry.sweepAngle(fraction);
        if (sweep <= 0f) {
            return;
        }
        arcPaint.setShader(ensureShader((int) arcBox.width()));
        canvas.drawArc(arcBox, LyricRingGeometry.START_ANGLE, sweep, false, arcPaint);
    }

    /** 环心歌词：字号按环径算，放不下就截断（仪表盘上不滚动）。 */
    private void drawText(Canvas canvas, int[] box) {
        if (text.length() == 0) {
            return;
        }
        float size = Math.max(1f, box[2] * TEXT_SIZE_RATIO);
        textPaint.setTextSize(size);
        measurePaint.set(textPaint);
        CharSequence shown = TextUtils.ellipsize(text, measurePaint,
                Math.max(1f, box[2] * TEXT_WIDTH_RATIO), TextUtils.TruncateAt.END);
        canvas.drawText(shown, 0, shown.length(), getWidth() / 2f,
                LyricRingGeometry.textBaseline(getHeight() / 2, size), textPaint);
    }

    /** 着色器按环径重建：{@link SweepGradient} 的圆心在像素空间，尺寸变了一定要重建。 */
    private SweepGradient ensureShader(int edge) {
        if (shader == null || edge != shaderEdge) {
            shader = new SweepGradient(getWidth() / 2f, getHeight() / 2f,
                    new int[]{accentColor, accentCyanColor, accentColor},
                    new float[]{0f, 0.55f, 1f});
            shaderEdge = edge;
        }
        return shader;
    }
}
