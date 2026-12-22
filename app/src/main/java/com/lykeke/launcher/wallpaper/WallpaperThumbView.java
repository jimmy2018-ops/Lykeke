package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 壁纸缩略位自绘视图（3x3 网格里的静态壁纸示意）。
 *
 * <p>优先铺内置壁纸图片（后台线程解码 + 按缩略宽度降采样，内存开销很小）；
 * 图片未就绪或解码失败时回落 Canvas 矢量自绘：多层渐变 + 几何线条，每个索引一套色带与几何变体，
 * 与 {@link WallpaperView} 的回退画法同一套（等比缩小）。本类只负责绘制，不持有业务状态。
 */
public class WallpaperThumbView extends View {

    /**
     * 9 张内置壁纸的兜底色带（上色 / 下色 / 几何线条色），每行一套。
     *
     * <p>这里存的是<b>资源 id 而不是色值</b>：色值本体住在 {@code res/values/colors.xml}。
     * 色带里每一格都映射到既有令牌，没有一处另造颜色——同一个字面量全工程只见一个定义。
     */
    private static final int[][] PALETTE_RES = {
            {R.color.wallpaper_swatch_deep_a, R.color.bg_night, R.color.accent},
            {R.color.card, R.color.bg, R.color.accent_blue},
            {R.color.bg_night, R.color.wallpaper_swatch_deep_a, R.color.accent_cyan},
            {R.color.wallpaper_swatch_deep_b, R.color.wallpaper_swatch_deep_e, R.color.focus_border},
            {R.color.wallpaper_swatch_deep_c, R.color.bg_night, R.color.accent},
            {R.color.wallpaper_swatch_deep_d, R.color.wallpaper_swatch_deep_f, R.color.accent_blue},
            {R.color.wallpaper_swatch_deep_e, R.color.card, R.color.warn},
            {R.color.divider, R.color.bg_night, R.color.accent_cyan},
            {R.color.card, R.color.wallpaper_swatch_deep_a, R.color.focus_border},
    };

    /** 解好的 ARGB 色带；{@link #init()} 里填一次，onDraw 只读，不在绘制路径上查资源。 */
    private final int[][] palettes = new int[PALETTE_RES.length][3];

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path geometryPath = new Path();
    private final RectF bitmapDstRect = new RectF();

    /** 缩略位图缓存：后台解码、onDraw 只读、detach 释放。 */
    private Bitmap thumbBitmap;
    private boolean thumbBitmapLoading;
    private boolean thumbBitmapFailed;

    private int thumbIndex;

    public WallpaperThumbView(Context context) {
        super(context);
        init();
    }

    public WallpaperThumbView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        for (int i = 0; i < PALETTE_RES.length; i++) {
            for (int j = 0; j < 3; j++) {
                palettes[i][j] = getResources().getColor(PALETTE_RES[i][j]);
            }
        }
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeWidth(dp(1.5f));
    }

    /** 设置缩略位对应的壁纸索引（0 ~ STATIC_MAX_INDEX，越界钳制）。 */
    public void setThumbIndex(int index) {
        int next = WallpaperController.clamp(index);
        if (next != thumbIndex) {
            thumbIndex = next;
            releaseThumbBitmap();   // GridView 复用：换图时丢弃旧缓存
        }
        invalidate();
    }

    // ---------------- 图片缓存（后台解码，失败回落自绘） ----------------

    private void requestThumbBitmap(int reqWidth, int reqHeight) {
        if (thumbBitmap != null || thumbBitmapLoading || thumbBitmapFailed
                || reqWidth <= 0 || reqHeight <= 0) {
            return;
        }
        thumbBitmapLoading = true;
        final int index = thumbIndex;
        final int width = reqWidth;
        final int height = reqHeight;
        final Context appContext = getContext().getApplicationContext();
        Thread loader = new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = WallpaperBitmaps.decode(appContext, index, width, height);
                post(new Runnable() {
                    @Override
                    public void run() {
                        onThumbBitmapLoaded(index, bitmap);
                    }
                });
            }
        }, "wallpaper-thumb");
        loader.setDaemon(true);
        loader.start();
    }

    private void onThumbBitmapLoaded(int index, Bitmap bitmap) {
        thumbBitmapLoading = false;
        if (bitmap == null) {
            thumbBitmapFailed = true;    // 解码失败：保持自绘兜底，不反复重试
            return;
        }
        boolean stale = !isAttachedToWindow() || index != thumbIndex || bitmap.isRecycled();
        if (stale) {
            bitmap.recycle();
            return;
        }
        releaseThumbBitmap();
        thumbBitmap = bitmap;
        invalidate();
    }

    private void releaseThumbBitmap() {
        Bitmap bitmap = thumbBitmap;
        thumbBitmap = null;
        thumbBitmapLoading = false;
        thumbBitmapFailed = false;
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    /** 居中裁切铺满（与桌面壁纸同一套 centerCrop 口径，缩略图不变形）。返回 false 表示无可用位图。 */
    private boolean drawThumbBitmap(Canvas canvas) {
        Bitmap bitmap = thumbBitmap;
        if (bitmap == null || bitmap.isRecycled()) {
            return false;
        }
        int w = getWidth();
        int h = getHeight();
        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        if (w <= 0 || h <= 0 || bw <= 0 || bh <= 0) {
            return false;
        }
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(bw, bh, w, h);
        bitmapDstRect.set(dst.left, dst.top, dst.right, dst.bottom);
        try {
            canvas.drawBitmap(bitmap, null, bitmapDstRect, null);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        // 缩略网格回收/页面退出：立即释放位图，防泄漏
        releaseThumbBitmap();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (drawThumbBitmap(canvas)) {
            return;
        }
        requestThumbBitmap(w, h);
        int[] palette = palettes[thumbIndex];
        drawBackdrop(canvas, w, h, palette[0], palette[1]);
        linePaint.setColor(palette[2]);
        drawGeometry(canvas, w, h, thumbIndex);
    }

    private void drawBackdrop(Canvas canvas, int w, int h, int top, int bottom) {
        LinearGradient gradient = new LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP);
        fillPaint.setShader(gradient);
        canvas.drawRect(0f, 0f, w, h, fillPaint);
        fillPaint.setShader(null);
    }

    private void drawGeometry(Canvas canvas, int w, int h, int index) {
        int variant = index % 3;
        if (variant == 0) {
            drawDiagonals(canvas, w, h);
        } else if (variant == 1) {
            drawWave(canvas, w, h, index);
        } else {
            drawConcentric(canvas, w, h);
        }
    }

    private void drawDiagonals(Canvas canvas, int w, int h) {
        float step = dp(18f);
        for (float x = -h; x < w; x += step) {
            canvas.drawLine(x, h, x + h, 0f, linePaint);
        }
    }

    private void drawWave(Canvas canvas, int w, int h, int index) {
        geometryPath.reset();
        float baseY = h * 0.66f;
        float amplitude = dp(6f);
        float stepX = dp(8f);
        geometryPath.moveTo(0f, baseY);
        for (float x = 0f; x <= w; x += stepX) {
            float y = baseY - (float) Math.sin((x / w) * Math.PI * 2f + index) * amplitude;
            geometryPath.lineTo(x, y);
        }
        canvas.drawPath(geometryPath, linePaint);
    }

    private void drawConcentric(Canvas canvas, int w, int h) {
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float radius = Math.min(w, h) * 0.18f;
        for (int i = 0; i < 4; i++) {
            canvas.drawCircle(cx, cy, radius + i * dp(7f), linePaint);
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
