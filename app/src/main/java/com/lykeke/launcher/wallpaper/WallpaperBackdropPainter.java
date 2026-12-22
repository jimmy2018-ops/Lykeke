package com.lykeke.launcher.wallpaper;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 壁纸自绘兜底画师（纯绘制，无状态、无生命周期）。
 *
 * <p>从 {@link WallpaperView} 抽出来的一块：静态 / 动态两态在「没有可用图片」时
 * 用渐变底色 + 几何线条兜底，这部分只吃 {@code Canvas}、宽高与相位，
 * 与播放器、位图缓存、附件生命周期毫无关系，混在 View 里只会让那个类逼近行数红线。
 *
 * <p>调用方保证 {@code w > 0 && h > 0}；本类不判空、不做资源管理，
 * 所有 {@link Paint} 与 {@link Path} 由实例自己持有并复用（每帧新建 Paint 是老车机上的浪费）。
 */
final class WallpaperBackdropPainter {

    /** 静态/LIVE 态背景渐变色带三档（构造函数里从既有令牌解出，只搬值不改值）。 */
    private final int colorBgTop;
    private final int colorBgMid;
    private final int colorBgBottom;

    /**
     * 几何线条三档（半透明）：色值住在 {@code colors.xml} 的 {@code wallpaper_line_a/b/c}。
     *
     * <p><b>为什么在构造时取一次存成字段</b>：这三色在 {@link #drawLive} 与
     * {@link #drawStaticGeometry} 里每次绘制都要用，而这两个方法每帧都会被调用；
     * 每帧调一次 {@code getResources().getColor(...)} 在 IMX6 上是白扔的开销
     * （与 {@code desktop/MapBackdropView} 缓存地图配色同一个理由）。
     */
    private final int lineColorA;
    private final int lineColorB;
    private final int lineColorC;

    private static final int LIVE_ALPHA = 210;

    /** 动态态漂移线条数。 */
    private static final int DRIFT_LINE_COUNT = 5;

    private final View host;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path geometryPath = new Path();

    WallpaperBackdropPainter(View host) {
        this.host = host;
        this.colorBgTop = host.getResources().getColor(R.color.wallpaper_swatch_deep_a);
        this.colorBgMid = host.getResources().getColor(R.color.card);
        this.colorBgBottom = host.getResources().getColor(R.color.bg_night);
        this.lineColorA = host.getResources().getColor(R.color.wallpaper_line_a);
        this.lineColorB = host.getResources().getColor(R.color.wallpaper_line_b);
        this.lineColorC = host.getResources().getColor(R.color.wallpaper_line_c);
        fillPaint.setStyle(Paint.Style.FILL);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2f));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** 视频态兜底色：SurfaceView 承载画面，底下只铺一层深色，避免透出窗口背景。 */
    void drawVideoBackdrop(Canvas canvas, int w, int h) {
        canvas.drawColor(colorBgBottom);
    }

    /** 静态态兜底：渐变底 + 多层几何线条（图片未就绪 / 解码失败时使用）。 */
    void drawStatic(Canvas canvas, int w, int h, int wallpaperIndex) {
        drawBackdrop(canvas, w, h);
        drawStaticGeometry(canvas, w, h, wallpaperIndex);
    }

    /** 动态态：渐变底 + 缓慢漂移的线条 + 两路错位波形。 */
    void drawLive(Canvas canvas, int w, int h, float livePhase, int wallpaperIndex) {
        drawBackdrop(canvas, w, h);
        float drift = (livePhase - 0.5f) * dp(28f);
        int alpha = (int) (LIVE_ALPHA * (0.35f + 0.65f * (float) Math.sin(livePhase * Math.PI)));
        linePaint.setColor(withAlpha(lineColorB, alpha));
        drawDriftLines(canvas, w, h, drift);
        linePaint.setColor(withAlpha(lineColorA, alpha));
        drawWave(canvas, w, h, wallpaperIndex);
        canvas.save();
        canvas.translate(drift * 0.5f, -drift * 0.3f);
        linePaint.setColor(withAlpha(lineColorC, alpha));
        drawWave(canvas, w, h, wallpaperIndex + 2);
        canvas.restore();
    }

    // ---------------- 内部绘制 ----------------

    private void drawBackdrop(Canvas canvas, int w, int h) {
        LinearGradient gradient = new LinearGradient(0f, 0f, 0f, h,
                new int[]{colorBgTop, colorBgMid, colorBgBottom}, null,
                Shader.TileMode.CLAMP);
        fillPaint.setShader(gradient);
        canvas.drawRect(0f, 0f, w, h, fillPaint);
        fillPaint.setShader(null);
    }

    /** 静态态：多层几何线条，纯矢量自绘。 */
    private void drawStaticGeometry(Canvas canvas, int w, int h, int wallpaperIndex) {
        linePaint.setColor(lineColorA);
        drawDiagonalLines(canvas, w, h, 0);
        linePaint.setColor(lineColorB);
        drawDiagonalLines(canvas, w, h, 1);
        linePaint.setColor(lineColorC);
        drawWave(canvas, w, h, wallpaperIndex);
    }

    private void drawDiagonalLines(Canvas canvas, int w, int h, int layer) {
        float step = dp(48f + layer * 26f);
        if (step <= 0f) {
            return;
        }
        float offset = layer * step * 0.5f;
        for (float x = -h + offset; x < w; x += step) {
            canvas.drawLine(x, h, x + h, 0f, linePaint);
        }
    }

    private void drawWave(Canvas canvas, int w, int h, int index) {
        float stepX = dp(12f);
        if (stepX <= 0f || w <= 0f) {
            return;
        }
        geometryPath.reset();
        float amplitude = dp(10f + index * 2f);
        float baseY = h * 0.72f;
        geometryPath.moveTo(0f, baseY);
        for (float x = 0f; x <= w; x += stepX) {
            float y = baseY - (float) Math.sin((x / w) * Math.PI * 2f + index) * amplitude;
            geometryPath.lineTo(x, y);
        }
        canvas.drawPath(geometryPath, linePaint);
    }

    private void drawDriftLines(Canvas canvas, int w, int h, float drift) {
        float gap = h / (float) (DRIFT_LINE_COUNT + 1);
        for (int i = 1; i <= DRIFT_LINE_COUNT; i++) {
            float y = gap * i + drift;
            canvas.drawLine(0f, y, w, y, linePaint);
        }
    }

    private static int withAlpha(int color, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        // 0xFFFFFF 是「取 RGB 三通道」的位掩码，不是颜色值（与 r34 的 CoverGlowPainter 同一口径）
        return (a << 24) | (color & 0xFFFFFF);
    }

    private float dp(float value) {
        return value * host.getResources().getDisplayMetrics().density;
    }
}
