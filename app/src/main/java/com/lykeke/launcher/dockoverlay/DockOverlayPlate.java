package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.AttributeSet;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassSpecularDrawable;

/**
 * 悬浮 Dock 外壳底板（UI 表现层）：全站统一的 {@link GlassArea#DOCK} 液态玻璃胶囊。
 *
 * <p><b>四层结构</b>（与桌面 {@code DockBarView} SmartBar 同源，不垫黑块、无白边带）：
 * <ol>
 *   <li>玻璃填充层（纯白 / 纯黑，alpha ≤ {@link GlassArea#DOCK_MAX_FILL_ALPHA}）；</li>
 *   <li>方向性 1dp 发丝边（{@link CardGlassBackdrop#directionalEdge}：上亮下暗）；</li>
 *   <li>边缘折射 + 高光 + 厚度（{@link GlassSpecularDrawable}，胶囊模式 {@code setCapsule(true)}）；</li>
 *   <li>顶高光（顶部 30% 极弱渐变 {@link GlassArea#sheenColor}）。</li>
 * </ol>
 *
 * <p><b>圆角恒为实际高度一半</b>（胶囊态）：收起态细横条（16dp）与展开态半高行（48dp+）
 * 在 {@link #onSizeChanged} 变高时自动重算圆角半径，保证两端永远是正半圆胶囊。
 *
 * <p><b>为什么是 public</b>：设置页预览在 {@code page_dock_overlay.xml} 直接声明本类。
 */
public class DockOverlayPlate extends LinearLayout {

    private int style = DockOverlayStyle.DEFAULT_STYLE;
    private boolean night;
    private boolean applied;
    private int lastHeight = -1;

    public DockOverlayPlate(Context context) {
        this(context, null);
    }

    /** XML 充气构造：与单参版本走同一套初始化。 */
    public DockOverlayPlate(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(android.view.Gravity.CENTER_VERTICAL);
        setFocusable(false);
        setMinimumHeight(context == null ? 0
                : context.getResources().getDimensionPixelSize(R.dimen.dock_overlay_strip_height));
    }

    /**
     * 换档：样式或日夜任一变化都按 {@link GlassArea#DOCK} 重建液态玻璃胶囊底。
     *
     * @param style 三档样式之一，越界按默认档
     * @param night true 用夜间档底色
     */
    void applyStyle(int style, boolean night) {
        int clamped = DockOverlayStyle.clampStyle(style);
        if (applied && this.style == clamped && this.night == night) {
            return;
        }
        this.style = clamped;
        this.night = night;
        this.applied = true;
        rebuildGlass();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0 && h != lastHeight) {
            lastHeight = h;
            if (applied) {
                rebuildGlass();
            }
        }
    }

    private void rebuildGlass() {
        if (getContext() == null) {
            return;
        }
        Resources res = getResources();
        int mode = night ? 1 : 0;
        float radius = capsuleRadius(res);
        int edgeWidth = Math.max(1, Math.round(res.getDimension(R.dimen.glass_edge_width)));
        int baseFill = GlassArea.fillOf(res, GlassArea.DOCK, mode);
        int fillAlpha = Math.min(GlassArea.DOCK_MAX_FILL_ALPHA,
                Math.round(255f * DockOverlayStyle.baseAlpha(style)));
        int fillColor = CardGlassBackdrop.withAlpha(baseFill, fillAlpha);
        int edgeColor = GlassArea.edgeColor(res, GlassArea.DOCK, mode);
        int sheenColor = GlassArea.sheenColor(res, mode);

        Drawable fill = buildFillLayer(fillColor, radius, edgeWidth);
        Drawable edge = CardGlassBackdrop.directionalEdge(edgeColor, radius, edgeWidth, GlassArea.DOCK);
        GlassSpecularDrawable specular = new GlassSpecularDrawable(radius, edgeColor, sheenColor, edgeWidth, 1);
        specular.setCapsule(true);
        Drawable sheen = buildSheenLayer(sheenColor, radius);

        int padL = getPaddingLeft();
        int padT = getPaddingTop();
        int padR = getPaddingRight();
        int padB = getPaddingBottom();
        setBackground(new LayerDrawable(new Drawable[]{fill, edge, specular, sheen}));
        setPadding(padL, padT, padR, padB);
    }

    private Drawable buildFillLayer(int fillColor, float radius, int edgeWidth) {
        GradientDrawable shape;
        if (DockOverlayStyle.isGradient(style)) {
            shape = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{fillColor, Color.TRANSPARENT});
        } else {
            shape = new GradientDrawable();
            shape.setColor(fillColor);
        }
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(radius);
        // 透明描边换取 AOSP 半像素内缩，与桌面 DockBarView / CardGlassBackdrop 同构
        shape.setStroke(edgeWidth, Color.TRANSPARENT);
        return shape;
    }

    private static Drawable buildSheenLayer(int sheenColor, float radius) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{sheenColor, Color.TRANSPARENT, Color.TRANSPARENT});
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(radius);
        return shape;
    }

    private float capsuleRadius(Resources res) {
        int h = getHeight();
        if (h > 0) {
            return h / 2f;
        }
        return res.getDimension(R.dimen.nav_bar_radius);
    }

    /**
     * 把不透明度按档乘进 8 位 ARGB（颜色本体不动）。
     *
     * <p>包私有静态，供同包单测直接核对透明比例。
     */
    static int withAlpha(int color, float alpha) {
        int a = Math.round(255f * alpha);
        if (a < 0) {
            a = 0;
        } else if (a > 255) {
            a = 255;
        }
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
