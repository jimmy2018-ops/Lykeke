package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 * 「应用容器卡片」（方向 B）矢量自绘图标集（UI 表现层）。
 *
 * <p>遵循 {@code 界面规范.md} §5：零第三方图标或位图资源，全部线性几何路径自绘，
 * 线宽 = {@code max(1.6px, 边长 × 0.10)}，端点与拐角统一 {@link Paint.Cap#ROUND} /
 * {@link Paint.Join#ROUND}；仅使用 API 1 兼容的 {@link RectF} 重载。
 */
final class AppContainerGlyphs {

    /** 自绘图标种类。 */
    enum Kind {
        EXPAND_UP,
        COLLAPSE_DOWN,
        PAGE_PREV,
        PAGE_NEXT,
        EMPTY_BOX_PLUS,
        ERROR_WARN
    }

    private static final float STROKE_RATIO = 0.10f;
    private static final float MIN_STROKE_PX = 1.6f;

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dangerDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final float dangerDotRadiusPx;

    AppContainerGlyphs(Context context) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        dangerDotPaint.setStyle(Paint.Style.FILL);
        dangerDotPaint.setColor(ContextCompat.getColor(context, R.color.sg_status_danger));
        dangerDotRadiusPx = context.getResources().getDimension(R.dimen.status_dot_size) / 2f;
    }

    void draw(Canvas canvas, Kind kind, int width, int height, int inkColor) {
        int side = Math.min(width, height);
        if (side <= 0 || kind == null) {
            return;
        }
        float cx = width / 2f;
        float cy = height / 2f;
        strokePaint.setColor(inkColor);
        strokePaint.setStrokeWidth(Math.max(MIN_STROKE_PX, side * STROKE_RATIO));

        if (kind == Kind.EXPAND_UP || kind == Kind.COLLAPSE_DOWN) {
            drawVerticalChevron(canvas, cx, cy, side, kind == Kind.EXPAND_UP);
        } else if (kind == Kind.PAGE_PREV || kind == Kind.PAGE_NEXT) {
            drawHorizontalChevron(canvas, cx, cy, side, kind == Kind.PAGE_PREV);
        } else if (kind == Kind.EMPTY_BOX_PLUS) {
            drawEmptyBoxPlus(canvas, cx, cy, side);
        } else if (kind == Kind.ERROR_WARN) {
            drawErrorWarn(canvas, cx, cy, side);
        }
    }

    private void drawVerticalChevron(Canvas canvas, float cx, float cy, float side, boolean up) {
        float dx = side * 0.26f;
        float dy = side * 0.14f;
        path.reset();
        if (up) {
            path.moveTo(cx - dx, cy + dy);
            path.lineTo(cx, cy - dy);
            path.lineTo(cx + dx, cy + dy);
        } else {
            path.moveTo(cx - dx, cy - dy);
            path.lineTo(cx, cy + dy);
            path.lineTo(cx + dx, cy - dy);
        }
        canvas.drawPath(path, strokePaint);
    }

    private void drawHorizontalChevron(Canvas canvas, float cx, float cy, float side, boolean left) {
        float dx = side * 0.15f;
        float dy = side * 0.28f;
        path.reset();
        if (left) {
            path.moveTo(cx + dx, cy - dy);
            path.lineTo(cx - dx, cy);
            path.lineTo(cx + dx, cy + dy);
        } else {
            path.moveTo(cx - dx, cy - dy);
            path.lineTo(cx + dx, cy);
            path.lineTo(cx - dx, cy + dy);
        }
        canvas.drawPath(path, strokePaint);
    }

    private void drawEmptyBoxPlus(Canvas canvas, float cx, float cy, float side) {
        float half = side * 0.36f;
        float radius = side * 0.14f;
        box.set(cx - half, cy - half, cx + half, cy + half);
        canvas.drawRoundRect(box, radius, radius, strokePaint);
        float arm = side * 0.16f;
        canvas.drawLine(cx - arm, cy, cx + arm, cy, strokePaint);
        canvas.drawLine(cx, cy - arm, cx, cy + arm, strokePaint);
    }

    private void drawErrorWarn(Canvas canvas, float cx, float cy, float side) {
        float r = side * 0.36f;
        box.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawOval(box, strokePaint);
        canvas.drawLine(cx, cy - side * 0.16f, cx, cy + side * 0.04f, strokePaint);
        float dotY = cy + side * 0.18f;
        canvas.drawCircle(cx, dotY, Math.max(2f, dangerDotRadiusPx), dangerDotPaint);
    }

    /** 轻量自绘图标视图：跟随外部墨色重绘。 */
    static final class GlyphView extends View {
        private final AppContainerGlyphs glyphs;
        private Kind kind;
        private int color;

        GlyphView(Context context, AppContainerGlyphs glyphs, Kind kind, int initialColor) {
            super(context);
            this.glyphs = glyphs;
            this.kind = kind;
            this.color = initialColor;
        }

        void setKind(Kind kind) {
            if (this.kind != kind) {
                this.kind = kind;
                invalidate();
            }
        }

        void setGlyphColor(int color) {
            if (this.color != color) {
                this.color = color;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            glyphs.draw(canvas, kind, getWidth(), getHeight(), color);
        }
    }
}
