package com.lykeke.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 *
 * <p><b>为什么单独成类</b>：卡片要贴的底是「模糊壁纸上自己压着的那一小块」。
 * 如果每张卡都 {@code Bitmap.createBitmap} 拷一份，几张卡加起来就是几 MB 的额外开销，
 * 与「全工程只有一张模糊位图」的硬约束相冲突。本类只持有<b>同一张位图的引用 + 一个源矩形</b>，
 * 绘制时按 {@code drawBitmap(src, dst)} 直接取，<b>不复制像素</b>。
 *
 * <p><b>为什么用 {@code FILTER_BITMAP_FLAG}</b>：模糊位图本身已经是降采样-升采样的结果，
 * 卡片那块区域可能与位图像素不是整数对齐（圆角、发丝边），开启过滤避免取块时出现锯齿。
 *
 * <p><b>等值口径</b>：同一张位图 + 同一个源矩形视为同一份底。卡片侧据此判断
 * 「底有没有变」，避免每次采样都新建对象、触发一次重建。
 */
public final class WallpaperRegionDrawable extends Drawable {

    private final Bitmap bitmap;
    private final Rect src;
    private final Paint paint;

    /**
     * @param bitmap 共享的模糊位图（全工程唯一一张，由 {@link WallpaperBlur} 持有）
     * @param left   源矩形左（模糊位图坐标）
     * @param top    源矩形上
     * @param right  源矩形右
     * @param bottom 源矩形下
     */
    public WallpaperRegionDrawable(Bitmap bitmap, int left, int top, int right, int bottom) {
        this.bitmap = bitmap;
        this.src = new Rect(left, top, right, bottom);
        this.paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    }

    @Override
    public void draw(Canvas canvas) {
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        if (src.width() <= 0 || src.height() <= 0) {
            return;
        }
        canvas.drawBitmap(bitmap, src, bounds, paint);
    }

    /**
     *
     * <p>返回的是<b>引用</b>，不复制像素——与「全工程只有一张模糊位图」的约束一致。
     * 调用方不得回收它，那是 {@link WallpaperBlur} 的所有物。
     *
     * @return 共享的模糊位图
     */
    public Bitmap bitmap() {
        return bitmap;
    }

    /**
     *
     * <p>返回的是<b>副本</b>：源矩形后续可能被新的采样替换，
     * 直接把内部 {@link Rect} 交出去会让调用方持有的引用跟着变。
     *
     * @return 源矩形（壁纸位图坐标）的副本
     */
    public Rect source() {
        return new Rect(src);
    }

    @Override
    public int getOpacity() {
        // 模糊底是壁纸的不透明像素，不参与半透明合成
        return PixelFormat.OPAQUE;
    }

    @Override
    public void setAlpha(int alpha) {
        // 底不参与卡片自己的着色：那一层由 glass 的 solid 承担（CardBackdropOpacity）。
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // 同上：不在这里染色，避免与卡片那层玻璃重复。
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WallpaperRegionDrawable)) {
            return false;
        }
        WallpaperRegionDrawable that = (WallpaperRegionDrawable) other;
        return bitmap == that.bitmap && src.equals(that.src);
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(bitmap) * 31 + src.hashCode();
    }

    /**
     * 常量状态：<b>API 19 上必须有</b>。
     *
     * <p><b>为什么</b>：这个 drawable 会被放进 {@code LayerDrawable}（模糊底 + 底 + 高光
     * 三层），而 {@code StateListDrawable.selectDrawable} 在切焦点态时会调
     * {@code LayerDrawable.mutate()}；API 19 的 {@code mutate()} 走
     * {@code createConstantState(...)}，拿不到子层的常量状态就抛 NPE。
     * 实测崩在 {@code LayerDrawable$LayerState.<init>}，整台车机白屏
     * （见 {@code .gbtmp/glass.png} 的「Unfortunately, Lykeke has stopped」）。
     *
     * <p>返回的状态与原对象共享同一张位图引用，<b>不复制像素</b>，
     * 与「全工程只有一张模糊位图」的硬约束一致。
     */
    @Override
    public ConstantState getConstantState() {
        return new RegionState(bitmap, new Rect(src));
    }

    /** 只装「位图引用 + 源矩形」，不持有像素。 */
    private static final class RegionState extends ConstantState {
        private final Bitmap bitmap;
        private final Rect src;

        RegionState(Bitmap bitmap, Rect src) {
            this.bitmap = bitmap;
            this.src = src;
        }

        @Override
        public Drawable newDrawable() {
            return new WallpaperRegionDrawable(bitmap, src.left, src.top, src.right, src.bottom);
        }

        @Override
        public int getChangingConfigurations() {
            return 0;
        }
    }
}
