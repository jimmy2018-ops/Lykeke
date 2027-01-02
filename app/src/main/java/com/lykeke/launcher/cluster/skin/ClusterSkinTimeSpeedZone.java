package com.lykeke.launcher.cluster.skin;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

/**
 * 左带时间与车速/功率带（附章 §C：无时钟外框、无环形速度表、无装饰刻度弧）。
 *
 * <p>时间取状态时钟文本（为空时由协调器在非绘制阶段给系统 HH:mm 兜底），
 * 速度 212sp 常规字重居中，功率无读数显示 {@code -- kW} 且不画蓝色条，
 * 有读数时从 x=225 零点向左（负功率）或向右（正功率）画蓝条并给真实正负号。
 * 本类所有 Paint 与数组在构造器一次性创建，draw 路径零 new、零字符串拼接。
 */
final class ClusterSkinTimeSpeedZone {

    private static final String SPEED_UNIT_TEXT = "km/h";

    private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint speedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint speedUnitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint powerLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint[] group;
    private final int[] saved;

    ClusterSkinTimeSpeedZone(Typeface typeface, ClusterSkinPalette initialPalette) {
        Typeface face = typeface != null ? typeface : Typeface.create("sans-serif", Typeface.NORMAL);
        configText(clockPaint, face, ClusterSkinGeometry.CLOCK_SP, Paint.Align.LEFT);
        configText(speedPaint, face, ClusterSkinGeometry.SPEED_SP, Paint.Align.CENTER);
        configText(speedUnitPaint, face, ClusterSkinGeometry.SPEED_UNIT_SP, Paint.Align.CENTER);
        configText(powerLabelPaint, face, ClusterSkinGeometry.POWER_LABEL_SP, Paint.Align.RIGHT);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(ClusterSkinGeometry.POWER_TRACK_WIDTH);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeWidth(ClusterSkinGeometry.POWER_TRACK_WIDTH);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeWidth(ClusterSkinGeometry.POWER_ZERO_WIDTH);
        tickPaint.setStrokeCap(Paint.Cap.BUTT);
        dividerPaint.setStyle(Paint.Style.STROKE);
        dividerPaint.setStrokeWidth(ClusterSkinGeometry.DIVIDER_WIDTH);

        group = new Paint[]{clockPaint, speedPaint, speedUnitPaint, powerLabelPaint,
                trackPaint, barPaint, tickPaint, dividerPaint};
        saved = new int[group.length];
        setPalette(initialPalette);
    }

    void setPalette(ClusterSkinPalette p) {
        if (p == null) {
            return;
        }
        clockPaint.setColor(p.ink);
        speedPaint.setColor(p.ink);
        speedUnitPaint.setColor(p.sub);
        powerLabelPaint.setColor(p.sub);
        trackPaint.setColor(p.hair);
        barPaint.setColor(p.blue);
        tickPaint.setColor(p.ink);
        dividerPaint.setColor(p.hair);
    }

    void draw(Canvas canvas, ClusterSkinSnapshot s, float fade) {
        if (canvas == null || s == null || fade <= 0f) {
            return;
        }
        ClusterSkinAlphaBatch.apply(group, saved, fade);
        drawClockAndSpeed(canvas, s);
        drawPower(canvas, s);
        ClusterSkinAlphaBatch.restore(group, saved);
    }

    private void drawClockAndSpeed(Canvas canvas, ClusterSkinSnapshot s) {
        if (s.clockText != null && s.clockText.length() > 0) {
            canvas.drawText(s.clockText, ClusterSkinGeometry.CLOCK_X,
                    ClusterSkinGeometry.CLOCK_BASELINE_Y, clockPaint);
        }
        if (s.speedText != null) {
            canvas.drawText(s.speedText, ClusterSkinGeometry.SPEED_CENTER_X,
                    ClusterSkinGeometry.SPEED_BASELINE_Y, speedPaint);
        }
        canvas.drawText(SPEED_UNIT_TEXT, ClusterSkinGeometry.SPEED_UNIT_X,
                ClusterSkinGeometry.SPEED_UNIT_BASELINE_Y, speedUnitPaint);
    }

    private void drawPower(Canvas canvas, ClusterSkinSnapshot s) {
        float left = ClusterSkinGeometry.POWER_TRACK_LEFT;
        float right = ClusterSkinGeometry.POWER_TRACK_RIGHT;
        float y = ClusterSkinGeometry.POWER_TRACK_Y;
        canvas.drawLine(left, y, right, y, trackPaint);
        if (s.drawPowerBar) {
            canvas.drawLine(ClusterSkinGeometry.POWER_ZERO_X, y, s.powerBarEndX, y, barPaint);
        }
        canvas.drawLine(ClusterSkinGeometry.POWER_ZERO_X, ClusterSkinGeometry.POWER_ZERO_TOP,
                ClusterSkinGeometry.POWER_ZERO_X, ClusterSkinGeometry.POWER_ZERO_BOTTOM, tickPaint);
        canvas.drawText(s.powerText, ClusterSkinGeometry.POWER_LABEL_X,
                ClusterSkinGeometry.POWER_LABEL_BASELINE_Y, powerLabelPaint);
        canvas.drawLine(ClusterSkinGeometry.DIVIDER_X, ClusterSkinGeometry.DIVIDER_TOP,
                ClusterSkinGeometry.DIVIDER_X, ClusterSkinGeometry.DIVIDER_BOTTOM, dividerPaint);
    }

    private static void configText(Paint paint, Typeface face, float sizePx, Paint.Align align) {
        paint.setTypeface(face);
        paint.setTextSize(sizePx);
        paint.setTextAlign(align);
        paint.setStyle(Paint.Style.FILL);
    }
}
