package com.lykeke.launcher.desktop;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 *
 * <p>遵循 {@code 界面规范.md} §15.4 线性单色规范，笔触统一使用圆头圆角描边，
 * 颜色由外部 {@link android.view.View} 随 {@code BackdropLuminance.inkOnGlass} 动态传入。
 */
final class VehicleControlGlyphs {

    enum Kind {
        CLIMATE,
        SEAT_MEMORY,
        DRIVE_MODE,
        TIRE,
        BLUETOOTH,
        CAMERA_360
    }

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();

    VehicleControlGlyphs() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    void draw(Canvas canvas, Kind kind, int width, int height, int color) {
        if (canvas == null || kind == null || width <= 0 || height <= 0) {
            return;
        }
        float size = Math.min(width, height);
        float cx = width * 0.5f;
        float cy = height * 0.5f;
        float r = size * 0.38f;
        stroke.setColor(color);
        stroke.setStrokeWidth(Math.max(1.8f, size * 0.085f));
        fill.setColor(color);
        switch (kind) {
            case CLIMATE:
                drawClimate(canvas, cx, cy, r);
                break;
            case SEAT_MEMORY:
                drawSeatMemory(canvas, cx, cy, r);
                break;
            case DRIVE_MODE:
                drawDriveMode(canvas, cx, cy, r);
                break;
            case TIRE:
                drawTire(canvas, cx, cy, r);
                break;
            case BLUETOOTH:
                drawBluetooth(canvas, cx, cy, r);
                break;
            case CAMERA_360:
                drawCamera360(canvas, cx, cy, r);
                break;
        }
    }

    private void drawClimate(Canvas canvas, float cx, float cy, float r) {
        for (int i = 0; i < 3; i++) {
            double rad = Math.toRadians(i * 60.0);
            float dx = (float) Math.cos(rad) * r;
            float dy = (float) Math.sin(rad) * r;
            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, stroke);
        }
        canvas.drawCircle(cx, cy, r * 0.16f, fill);
    }

    private void drawSeatMemory(Canvas canvas, float cx, float cy, float r) {
        path.reset();
        path.moveTo(cx - r * 0.55f, cy - r * 0.65f);
        path.lineTo(cx - r * 0.25f, cy + r * 0.40f);
        path.lineTo(cx + r * 0.65f, cy + r * 0.40f);
        canvas.drawPath(path, stroke);
        canvas.drawLine(cx - r * 0.35f, cy + r * 0.72f, cx + r * 0.55f, cy + r * 0.72f, stroke);
        canvas.drawCircle(cx - r * 0.62f, cy - r * 0.84f, r * 0.14f, stroke);
        // 右上角 memory 标记横杠
        canvas.drawLine(cx + r * 0.22f, cy - r * 0.52f, cx + r * 0.70f, cy - r * 0.52f, stroke);
        canvas.drawLine(cx + r * 0.22f, cy - r * 0.20f, cx + r * 0.56f, cy - r * 0.20f, stroke);
    }

    private void drawDriveMode(Canvas canvas, float cx, float cy, float r) {
        oval.set(cx - r, cy - r * 0.75f, cx + r, cy + r * 1.15f);
        canvas.drawArc(oval, 195f, 150f, false, stroke);
        float pivotY = cy + r * 0.35f;
        canvas.drawLine(cx, pivotY, cx + r * 0.55f, cy - r * 0.35f, stroke);
        canvas.drawCircle(cx, pivotY, r * 0.16f, fill);
        canvas.drawLine(cx - r * 0.65f, cy + r * 0.65f, cx + r * 0.65f, cy + r * 0.65f, stroke);
    }

    private void drawTire(Canvas canvas, float cx, float cy, float r) {
        oval.set(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f);
        canvas.drawArc(oval, 130f, 280f, false, stroke);
        canvas.drawLine(cx - r * 0.65f, cy + r * 0.82f, cx + r * 0.65f, cy + r * 0.82f, stroke);
        canvas.drawLine(cx, cy - r * 0.42f, cx, cy + r * 0.12f, stroke);
        canvas.drawCircle(cx, cy + r * 0.40f, r * 0.10f, fill);
    }

    private void drawBluetooth(Canvas canvas, float cx, float cy, float r) {
        path.reset();
        path.moveTo(cx - r * 0.42f, cy - r * 0.42f);
        path.lineTo(cx + r * 0.48f, cy + r * 0.40f);
        path.lineTo(cx, cy + r * 0.85f);
        path.lineTo(cx, cy - r * 0.85f);
        path.lineTo(cx + r * 0.48f, cy - r * 0.40f);
        path.lineTo(cx - r * 0.42f, cy + r * 0.42f);
        canvas.drawPath(path, stroke);
    }

    private void drawCamera360(Canvas canvas, float cx, float cy, float r) {
        oval.set(cx - r * 0.34f, cy - r * 0.62f, cx + r * 0.34f, cy + r * 0.62f);
        canvas.drawRoundRect(oval, r * 0.18f, r * 0.18f, stroke);
        oval.set(cx - r * 0.92f, cy - r * 0.48f, cx + r * 0.92f, cy + r * 0.82f);
        canvas.drawArc(oval, 25f, 300f, false, stroke);
    }
}
