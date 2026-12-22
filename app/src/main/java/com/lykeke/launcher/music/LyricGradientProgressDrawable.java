package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.widget.ProgressBar;

/**
 * 歌词进度条渐变着色（UI 表现层，自绘 Drawable）。
 *
 * <p>给 {@link ProgressBar} 换一套「轨道纯色 + 已唱进度渐变」的进度指示：
 * 轨道画背景色矩形，已唱部分用 {@link LinearGradient}（start→end）按当前进度
 * 裁剪宽度。进度一批一批地平移渐变矩阵，只重绘进度段，老车机上开销可控。
 *
 * <p>API 19 可用：{@link Drawable} / {@link Canvas} / {@link Paint} /
 * {@link LinearGradient} 均自 API 1 存在，未使用高版本 API。
 *
 * <p>本类为歌词进度条的<b>独立实现</b>：配色、尺寸、绘制路径全部由本类自绘，
 * 对外只暴露行为参数。
 */
public class LyricGradientProgressDrawable extends Drawable {

    /** 默认进度条高度（dp）。 */
    public static final int DEFAULT_HEIGHT_DP = 3;
    /** 渐变起点（已唱）颜色。 */
    private final int startColor;
    /** 渐变终点（已唱）颜色。 */
    private final int endColor;
    /** 轨道（背景）颜色。 */
    private final int trackColor;
    /** 进度条高度（px）。 */
    private final int heightPx;

    /** 当前进度 0~1。 */
    private float progress;
    /** 整体透明度 0~255。 */
    private int alpha = 255;

    private Paint trackPaint;
    private Paint progressPaint;
    private Shader shader;
    /** shader 对应的缓存宽度，宽度变化时重建。 */
    private int cachedShaderWidth;

    private LyricGradientProgressDrawable(Context context, int startColor,
            int endColor, int heightPx, int trackColor) {
        this.startColor = startColor;
        this.endColor = endColor;
        this.trackColor = trackColor;
        this.heightPx = heightPx > 0 ? heightPx : defaultHeightPx(context);
    }

    /**
     * 把渐变进度条装到 {@link ProgressBar} 上并返回它（供链式设置进度）。
     *
     * @param bar       目标进度条；可为 null（仅用于取得可独立绘制的实例）
     * @param ctx       用于换算默认高度；可为 null
     * @param startColor 已唱渐变起点色
     * @param endColor   已唱渐变终点色
     * @param trackColor 轨道色
     */
    public static LyricGradientProgressDrawable apply(ProgressBar bar, Context ctx,
            int startColor, int endColor, int trackColor) {
        LyricGradientProgressDrawable drawable = new LyricGradientProgressDrawable(
                ctx, startColor, endColor, defaultHeightPx(ctx), trackColor);
        if (bar != null) {
            bar.setProgressDrawable(drawable);
        }
        return drawable;
    }

    /** {@link #apply(ProgressBar, Context, int, int, int)} 的带初始进度重载。 */
    public static LyricGradientProgressDrawable apply(ProgressBar bar, Context ctx,
            int startColor, int endColor, int trackColor, int progress) {
        LyricGradientProgressDrawable drawable = apply(bar, ctx, startColor, endColor, trackColor);
        int max = bar != null ? bar.getMax() : 0;
        drawable.setProgress(progressFraction(max, progress));
        return drawable;
    }

    /** 设置进度并重绘。 */
    public void setProgress(float p) {
        progress = clampProgress(p);
        invalidateSelf();
    }

    /** 当前进度（已钳制）。 */
    public float getProgress() {
        return progress;
    }

    /**
     * 进度转 0~1：非正归零、越过上限归满、未知上限（0）时视为满。
     */
    public static float progressFraction(int max, int value) {
        if (value <= 0) {
            return 0f;
        }
        if (max <= 0 || value >= max) {
            return 1f;
        }
        return value / (float) max;
    }

    /** 钳制进度到 [0,1]。 */
    public static float clampProgress(float p) {
        if (p < 0f) {
            return 0f;
        }
        if (p > 1f) {
            return 1f;
        }
        return p;
    }

    @Override
    public void draw(Canvas canvas) {
        if (canvas == null) {
            return;
        }
        Rect bounds = getBounds();
        if (bounds == null || bounds.isEmpty()) {
            return;
        }
        ensurePaints();
        float left = bounds.left;
        float top = bounds.top;
        float trackHeight = heightPx > 0 ? heightPx : bounds.height();

        trackPaint.setColor(trackColor);
        trackPaint.setAlpha(alpha);
        canvas.drawRect(left, top, bounds.right, top + trackHeight, trackPaint);

        float fraction = clampProgress(progress);
        if (fraction <= 0f) {
            return;
        }
        float progressWidth = bounds.width() * fraction;
        if (progressWidth <= 0f) {
            return;
        }
        if (shader == null || cachedShaderWidth != bounds.width()) {
            shader = new LinearGradient(0f, 0f, bounds.width(), 0f,
                    startColor, endColor, Shader.TileMode.CLAMP);
            cachedShaderWidth = bounds.width();
        }
        progressPaint.setShader(shader);
        progressPaint.setAlpha(alpha);
        canvas.drawRect(left, top, left + progressWidth, top + trackHeight, progressPaint);
    }

    private void ensurePaints() {
        if (trackPaint == null) {
            trackPaint = new Paint();
        }
        if (progressPaint == null) {
            progressPaint = new Paint();
        }
    }

    @Override
    public void setAlpha(int alpha) {
        if (this.alpha != alpha) {
            this.alpha = alpha;
            invalidateSelf();
        }
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // 渐变进度条不缓存外部 tint，这里只保持空实现契约必备，无需重绘着色逻辑
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        // 渐变半透明进度
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public String toString() {
        return "LyricGradientProgressDrawable{progress=" + progress
                + ", heightPx=" + heightPx + '}';
    }

    /** 换算默认高度（dp→px），context 缺失时按 density=1。 */
    private static int defaultHeightPx(Context context) {
        return Math.round(DEFAULT_HEIGHT_DP * densityOf(context));
    }

    private static float densityOf(Context context) {
        if (context == null) {
            return 1f;
        }
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        if (metrics == null) {
            return 1f;
        }
        return metrics.density;
    }
}