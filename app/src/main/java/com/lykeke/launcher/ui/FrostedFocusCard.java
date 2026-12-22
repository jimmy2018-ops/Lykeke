package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p>复用 {@link AdaptiveFrostedTintDrawable} 与 {@link GlassArea}，不新增颜色值；
 * 使用无 {@code ConstantState} 依赖的状态绘制包装器叠加 2dp 焦点环与弱发光晕，
 * 避免 API 19 上 {@code StateListDrawable} 触发 {@code LayerDrawable#mutate()} 空指针，
 * 同时保证离线、白天、夜间及焦点切换下清晰可读且无白边带或黑块。
 */
public final class FrostedFocusCard {

    private FrostedFocusCard() {
    }

    /** 解包焦点包装层，供磨砂文字对比度查询内部 {@link AdaptiveFrostedTintDrawable}。 */
    static Drawable unwrapFrostedBase(Drawable d) {
        return d instanceof FocusOverlayDrawable ? ((FocusOverlayDrawable) d).base : d;
    }

    /**
     * 为紧凑卡片铺上自适应磨砂玻璃背景（含焦点环）并刷新子文本对比色。
     *
     * @param card             卡片外框视图
     * @param night            true 表示夜间档
     * @param externalBlurBase 桌面协调器传入的壁纸区域模糊底，可为 null（将按屏内坐标补采）
     * @param afterInk         基础字体重上色完成后的附加回调，可为 null
     */
    public static void apply(final View card, boolean night, final Drawable externalBlurBase,
                             final Runnable afterInk) {
        if (card == null || card.getContext() == null) {
            return;
        }
        LocalTextBackdrop.restoreTree(card);
        card.setTag(R.id.tag_owns_background, Boolean.TRUE);
        card.setTag(R.id.tag_owns_glass, Boolean.TRUE);
        card.setTag(R.id.tag_blur_panel_night, Boolean.valueOf(night));
        if (PagePanelStyle.hasPanelSize(card)) {
            applyNow(card, night, externalBlurBase, afterInk);
        } else {
            scheduleOnLayout(card, externalBlurBase, afterInk);
        }
        if (WallpaperBlur.current() == null) {
            BlurGlassPanel.ensureWallpaperBlur(card, false, afterInk);
        }
    }

    private static void applyNow(View card, boolean night, Drawable externalBlurBase,
                                 Runnable afterInk) {
        int padL = card.getPaddingLeft();
        int padT = card.getPaddingTop();
        int padR = card.getPaddingRight();
        int padB = card.getPaddingBottom();
        card.setBackground(buildFocusDrawable(card, night, externalBlurBase));
        if (padL != 0 || padT != 0 || padR != 0 || padB != 0) {
            card.setPadding(padL, padT, padR, padB);
        }
        BlurGlassPanel.applyFrostedInk(card, night);
        if (afterInk != null) {
            afterInk.run();
        }
    }

    private static void scheduleOnLayout(final View card, final Drawable externalBlurBase,
                                         final Runnable afterInk) {
        Object existing = card.getTag(R.id.tag_blur_ink_listener);
        if (existing instanceof LayoutApplyHook) {
            LayoutApplyHook oldHook = (LayoutApplyHook) existing;
            oldHook.externalBlurBase = externalBlurBase;
            oldHook.afterInk = afterInk;
            return;
        }
        LayoutApplyHook hook = new LayoutApplyHook(card, externalBlurBase, afterInk);
        card.setTag(R.id.tag_blur_ink_listener, hook);
        card.addOnLayoutChangeListener(hook);
    }

    private static Drawable buildFocusDrawable(View card, boolean night, Drawable externalBlurBase) {
        Resources res = card.getResources();
        Drawable normal = buildNormalLayer(card, res, night, externalBlurBase);
        float radius = res.getDimension(R.dimen.card_radius);
        int focusColor = res.getColor(night ? R.color.sg_focus_ring_night : R.color.sg_focus_ring_day);
        int focusHalo = res.getColor(night ? R.color.sg_focus_halo_night : R.color.sg_focus_halo_day);
        float focusWidth = Math.max(1f, res.getDimension(R.dimen.glass_focus_width));
        return new FocusOverlayDrawable(normal, radius, focusWidth, focusColor, focusHalo);
    }

    private static Drawable buildNormalLayer(View card, Resources res, boolean night,
                                             Drawable externalBlurBase) {
        int mode = night ? 1 : 0;
        int baseAlpha = GlassArea.fillAlpha(GlassArea.MAIN, mode);
        float radius = res.getDimension(R.dimen.card_radius);
        Drawable blurBase = externalBlurBase instanceof WallpaperRegionDrawable
                ? externalBlurBase
                : PagePanelStyle.panelBlurBase(card, res);
        return CardGlassBackdrop.buildLiquidPanelDrawable(
                card, res, night, GlassArea.MAIN, baseAlpha, radius, blurBase);
    }

    private static int applyFallbackAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** 兼容 API 19 的焦点叠层 Drawable：不依赖 ConstantState / mutate。 */
    private static final class FocusOverlayDrawable extends Drawable {
        private final Drawable base;
        private final float radius;
        private final float strokeWidth;
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ringRect = new RectF();
        private boolean focused;

        FocusOverlayDrawable(Drawable base, float radius, float strokeWidth,
                             int ringColor, int haloColor) {
            this.base = base;
            this.radius = radius;
            this.strokeWidth = strokeWidth;
            haloPaint.setStyle(Paint.Style.FILL);
            haloPaint.setColor(haloColor);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(strokeWidth);
            ringPaint.setColor(ringColor);
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] stateSet) {
            boolean baseChanged = base.setState(stateSet);
            boolean nextFocused = isFocusedOrPressed(stateSet);
            if (nextFocused != focused || baseChanged) {
                focused = nextFocused;
                invalidateSelf();
                return true;
            }
            return false;
        }

        private static boolean isFocusedOrPressed(int[] stateSet) {
            if (stateSet == null) {
                return false;
            }
            for (int st : stateSet) {
                if (st == android.R.attr.state_focused || st == android.R.attr.state_pressed) {
                    return true;
                }
            }
            return false;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            base.setBounds(bounds);
            float half = strokeWidth * 0.5f;
            ringRect.set(bounds.left + half, bounds.top + half,
                    bounds.right - half, bounds.bottom - half);
        }

        @Override
        public void draw(Canvas canvas) {
            base.draw(canvas);
            if (focused) {
                canvas.drawRoundRect(ringRect, radius, radius, haloPaint);
                canvas.drawRoundRect(ringRect, radius, radius, ringPaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            base.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            base.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static final class LayoutApplyHook implements View.OnLayoutChangeListener {
        private final View card;
        private Drawable externalBlurBase;
        private Runnable afterInk;

        LayoutApplyHook(View card, Drawable externalBlurBase, Runnable afterInk) {
            this.card = card;
            this.externalBlurBase = externalBlurBase;
            this.afterInk = afterInk;
        }

        @Override
        public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (!PagePanelStyle.hasPanelSize(card)) {
                return;
            }
            card.removeOnLayoutChangeListener(this);
            card.setTag(R.id.tag_blur_ink_listener, null);
            Object tag = card.getTag(R.id.tag_blur_panel_night);
            boolean night = tag instanceof Boolean ? (Boolean) tag : PageNightMode.isNight();
            applyNow(card, night, externalBlurBase, afterInk);
        }
    }
}
