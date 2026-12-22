package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 悬浮 Dock 展开态右侧的「回桌面」按钮（UI 表现层）。
 *
 * <p><b>永不抢焦点</b>：与 {@link DockOverlayMediaControls} 同一红线（PM 裁决 #1），
 * {@code focusable=false}、{@code focusableInTouchMode=false}，防止打断导航应用按键。
 *
 * <p><b>自绘线性房子图标</b>：按 {@code 界面规范.md} §5（线宽 = 边长 × 0.10，
 * ROUND 端点与拐角），颜色只经 {@link DockOverlayPalette#textRes(boolean)} 取。
 */
final class DockOverlayHomeButton extends View {

    private static final float ALPHA_NORMAL = 1.0f;
    private static final float ALPHA_PRESSED = 0.60f;
    private static final float ALPHA_DISABLED = 0.35f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int iconSizePx;
    private boolean night = true;

    DockOverlayHomeButton(Context context) {
        super(context);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setContentDescription(context.getString(R.string.dock_overlay_home_desc));
        iconSizePx = context.getResources().getDimensionPixelSize(R.dimen.dock_overlay_home_icon);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        applyNight(true);
        syncAlpha();
    }

    @Override
    protected void dispatchSetPressed(boolean pressed) {
        super.dispatchSetPressed(pressed);
        syncAlpha();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        syncAlpha();
    }

    /** 按四态约定刷新可见反馈：禁用 0.35、按压 0.60、常态 1.0（且永不抢焦点）。 */
    private void syncAlpha() {
        if (!isEnabled()) {
            setAlpha(ALPHA_DISABLED);
            return;
        }
        setAlpha(isPressed() ? ALPHA_PRESSED : ALPHA_NORMAL);
    }

    /** 随日夜档刷新图标墨色。 */
    void applyNight(boolean night) {
        this.night = night;
        paint.setColor(getResources().getColor(DockOverlayPalette.textRes(night)));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float size = Math.min(iconSizePx, Math.min(w, h) * 0.65f);
        float half = size * 0.5f;
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        paint.setStrokeWidth(Math.max(1.6f, size * 0.10f));
        buildHouseOutline(cx, cy, half);
        canvas.drawPath(path, paint);
    }

    /** 线性房子轮廓：屋顶折线 + 门墙框（不填充实心块，遵循 柔和玻璃 线性描边规格）。 */
    private void buildHouseOutline(float cx, float cy, float half) {
        path.reset();
        path.moveTo(cx - half * 0.95f, cy - half * 0.05f);
        path.lineTo(cx, cy - half * 0.90f);
        path.lineTo(cx + half * 0.95f, cy - half * 0.05f);
        path.moveTo(cx - half * 0.65f, cy + half * 0.15f);
        path.lineTo(cx - half * 0.65f, cy + half * 0.85f);
        path.lineTo(cx + half * 0.65f, cy + half * 0.85f);
        path.lineTo(cx + half * 0.65f, cy + half * 0.15f);
    }
}
