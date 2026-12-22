package com.lykeke.launcher.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 *
 * <p><b>为什么不再用一圈同色的 {@link android.graphics.drawable.GradientDrawable} 描边</b>：
 * 同色描边在夜间档是「12% 白压在深色卡面上」——实测边/内对比只有 <b>1.36:1</b>
 * 「四个边一条明显白色带」。两者不能同真，所以边必须<b>有方向</b>。
 *
 * <p><b>方向取哪边</b>：照参考实现（{@code glasswork} 的 {@code index.html} 实测）——
 * 上沿中段亮度 0.8793、下沿 0.4209，即「上亮下暗」的单向渐变；
 * 本类就是一整圈描边加一支纵向 {@link LinearGradient}：
 * 上沿取顶色、下沿取底色、左右两侧自然过渡到中段色。
 *
 * <p><b>只画边，不画底</b>：底由调用方的填充层负责，本类不碰填充，
 * 因此不会改变卡面亮度（G4 边像素白带占比那套判据不受影响）。
 */
public final class EdgeStrokeDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float radius;
    private final int width;
    private final int topColor;
    private final int middleColor;
    private final int bottomColor;

    /**
     * @param radius        圆角半径（px）
     * @param width         描边宽度（px）
     * @param topColor      上沿颜色（含 alpha）
     * @param middleColor   两侧中段颜色（含 alpha）
     * @param bottomColor   下沿颜色（含 alpha）
     */
    EdgeStrokeDrawable(float radius, int width,
                       int topColor, int middleColor, int bottomColor) {
        this.radius = Math.max(0f, radius);
        this.width = Math.max(0, width);
        this.topColor = topColor;
        this.middleColor = middleColor;
        this.bottomColor = bottomColor;
        paint.setStyle(Paint.Style.STROKE);
    }

    /**
     *
     * <p><b>为什么圆角必须能改</b>：Dock 胶囊的圆角是「高 ÷ 2」，而构造时
     * 视图还没量出高度——那时算出来是 0。宿主（{@code DockBarView#applySmartBarRadius}）
     * 会在布局后把圆角补给填充层；本层若不同步，边就画成**方角**，
     * 整条胶囊看上去「方了」，与填充层的圆角对不上。
     *
     * @param radius 圆角半径（px）；负值按 0 处理
     */
    public void setRadius(float radius) {
        this.radius = Math.max(0f, radius);
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        if (width <= 0 || getBounds().isEmpty()) {
            return;
        }
        rect.set(getBounds());
        // 描边以路径为中线，内缩半个线宽才落在边界内侧（与 GradientDrawable 的描边同观感）。
        float half = width / 2f;
        rect.inset(half, half);
        if (rect.width() <= 0f || rect.height() <= 0f) {
            return;
        }
        paint.setStrokeWidth(width);
        paint.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                new int[]{topColor, middleColor, bottomColor},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(android.graphics.ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return android.graphics.PixelFormat.TRANSLUCENT;
    }

    /**
     * {@link android.graphics.drawable.LayerDrawable} 在 API 19 上被
     * {@code StateListDrawable#mutate()} 触发时会遍历每一层的 ConstantState，
     * 本类若返回 null，{@code LayerDrawable$LayerState.<init>} 直接 NPE——
     * 首帧就崩（{@code CardGlassBackdrop.build} 那一行）。
     * GradientDrawable 之类的系统 drawable 都返回非 null，所以老代码不会踩到。
     */
    @Override
    public ConstantState getConstantState() {
        return new EdgeState(this);
    }

    /** 与 {@link EdgeStrokeDrawable} 一一对应的常量态（只保存构造参数，不含 paint 状态）。 */
    private static final class EdgeState extends ConstantState {

        private final float radius;
        private final int width;
        private final int topColor;
        private final int middleColor;
        private final int bottomColor;

        EdgeState(EdgeStrokeDrawable source) {
            this.radius = source.radius;
            this.width = source.width;
            this.topColor = source.topColor;
            this.middleColor = source.middleColor;
            this.bottomColor = source.bottomColor;
        }

        @Override
        public Drawable newDrawable() {
            return new EdgeStrokeDrawable(radius, width, topColor, middleColor, bottomColor);
        }

        @Override
        public int getChangingConfigurations() {
            return 0;
        }
    }
}
