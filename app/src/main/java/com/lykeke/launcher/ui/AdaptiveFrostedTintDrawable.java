package com.lykeke.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 *
 * <p>配合 {@link FrostedGlassAlphaMap}，把玻璃底的 alpha 从全局常数升级为随壁纸局部亮度
 * 平滑变化的二维分布：壁纸本身对比充足的区保持近透明（{@code baseAlpha}），最不利的暗坑/亮斑处
 * 自动加密同色玻璃（日间白、夜间黑），确保叠在其上的正文在任意壁纸上稳定 ≥4.5:1，同时保留
 * 模糊壁纸透出、边缘折射与 1dp 发丝边。
 */
public final class AdaptiveFrostedTintDrawable extends Drawable {

    private final WallpaperRegionDrawable region;
    private final int tintColor;
    private final int baseAlpha;
    private final boolean night;
    private final float radius;
    private final int edgeWidth;
    private final Paint blitPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF rectF = new RectF();
    private final Rect srcBitmapRect = new Rect();

    private FrostedGlassAlphaMap.Grid grid;
    private Bitmap tintBitmap;
    private Rect cachedRegionSrc;

    public AdaptiveFrostedTintDrawable(WallpaperRegionDrawable region, int tintColor,
                                       int baseAlpha, boolean night, float radius,
                                       int edgeWidth, int edgeColor) {
        this.region = region;
        this.tintColor = tintColor;
        this.baseAlpha = baseAlpha;
        this.night = night;
        this.radius = Math.max(0f, radius);
        this.edgeWidth = Math.max(0, edgeWidth);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(this.edgeWidth);
        edgePaint.setColor(edgeColor);
        ensureBuilt();
    }

    /** 供文字排版后查询指定面板局部区域的最不利合成面相对亮度。 */
    public double worstSurfaceLuminanceInPanel(int left, int top, int right, int bottom,
                                               int panelWidth, int panelHeight) {
        ensureBuilt();
        if (region == null || grid == null || panelWidth <= 0 || panelHeight <= 0) {
            return Double.NaN;
        }
        Bitmap bmp = region.bitmap();
        Rect src = region.source();
        if (bmp == null || bmp.isRecycled() || src.width() <= 0 || src.height() <= 0) {
            return Double.NaN;
        }
        int sx0 = clamp(src.left + left * src.width() / panelWidth, src.left, src.right - 1);
        int sy0 = clamp(src.top + top * src.height() / panelHeight, src.top, src.bottom - 1);
        int sx1 = clamp(src.left + right * src.width() / panelWidth, sx0 + 1, src.right);
        int sy1 = clamp(src.top + bottom * src.height() / panelHeight, sy0 + 1, src.bottom);
        int rw = sx1 - sx0;
        int rh = sy1 - sy0;
        int[] slice = new int[rw * rh];
        bmp.getPixels(slice, 0, rw, sx0, sy0, rw, rh);
        return worstSliceLuminance(slice, rw, rh, sx0 - src.left, sy0 - src.top);
    }

    private double worstSliceLuminance(int[] slice, int rw, int rh, int offX, int offY) {
        double worst = night ? 0.0 : 1.0;
        for (int y = 0; y < rh; y++) {
            int row = y * rw;
            for (int x = 0; x < rw; x++) {
                int alpha = grid.alphaAtPixel(offX + x, offY + y);
                int blended = FrostedGlassAlphaMap.blendSrgb(slice[row + x], tintColor, alpha);
                double lum = com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(blended);
                worst = night ? Math.max(worst, lum) : Math.min(worst, lum);
            }
        }
        return worst;
    }

    private void ensureBuilt() {
        if (region == null) {
            return;
        }
        Bitmap bmp = region.bitmap();
        Rect src = region.source();
        if (bmp == null || bmp.isRecycled() || src.width() <= 0 || src.height() <= 0) {
            return;
        }
        if (tintBitmap != null && !tintBitmap.isRecycled() && src.equals(cachedRegionSrc)) {
            return;
        }
        int rw = src.width();
        int rh = src.height();
        int[] pixels = new int[rw * rh];
        bmp.getPixels(pixels, 0, rw, src.left, src.top, rw, rh);
        grid = FrostedGlassAlphaMap.buildAlphaGrid(pixels, rw, rh,
                FrostedGlassAlphaMap.DEFAULT_STEP_PX, tintColor, night, baseAlpha);
        tintBitmap = buildTintBitmap(grid, tintColor);
        cachedRegionSrc = new Rect(src);
        srcBitmapRect.set(0, 0, tintBitmap.getWidth(), tintBitmap.getHeight());
    }

    private static Bitmap buildTintBitmap(FrostedGlassAlphaMap.Grid grid, int tintColor) {
        int r = Color.red(tintColor);
        int g = Color.green(tintColor);
        int b = Color.blue(tintColor);
        int[] argb = new int[grid.width * grid.height];
        for (int y = 0; y < grid.height; y++) {
            int row = y * grid.width;
            for (int x = 0; x < grid.width; x++) {
                argb[row + x] = Color.argb(grid.alphaAt(x, y), r, g, b);
            }
        }
        return Bitmap.createBitmap(argb, grid.width, grid.height, Bitmap.Config.ARGB_8888);
    }

    @Override
    public void draw(Canvas canvas) {
        ensureBuilt();
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        drawTintLayer(canvas, bounds);
        if (edgeWidth > 0) {
            float half = edgeWidth * 0.5f;
            rectF.set(bounds.left + half, bounds.top + half,
                    bounds.right - half, bounds.bottom - half);
            canvas.drawRoundRect(rectF, radius, radius, edgePaint);
        }
    }

    private void drawTintLayer(Canvas canvas, Rect bounds) {
        if (tintBitmap == null || tintBitmap.isRecycled()) {
            return;
        }
        rectF.set(bounds);
        if (radius > 0f) {
            clipPath.reset();
            clipPath.addRoundRect(rectF, radius, radius, Path.Direction.CW);
            int saved = canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawBitmap(tintBitmap, srcBitmapRect, bounds, blitPaint);
            canvas.restoreToCount(saved);
        } else {
            canvas.drawBitmap(tintBitmap, srcBitmapRect, bounds, blitPaint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        blitPaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        blitPaint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }
}
