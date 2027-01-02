package com.lykeke.launcher.cluster.skin;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.lykeke.launcher.desktop.LynkCarPainter;

// 右侧胎压带：旋转 90° 顺时针的车模（头朝上）+ 四角读数与 bar 单位。
final class ClusterSkinTpmsZone {
    private static final float[] VALUE_X = {1572f, 1808f, 1572f, 1808f};
    private static final float[] VALUE_Y = {212f, 212f, 437f, 437f};
    private static final float[] BAR_Y = {236f, 236f, 461f, 461f};
    private static final String BAR_UNIT_TEXT = "bar";

    private final LynkCarPainter carPainter;
    private final RectF localCarBox = new RectF();
    private final Paint valueRight;
    private final Paint valueLeft;
    private final Paint unitRight;
    private final Paint unitLeft;
    private final Bitmap[] pillowBmps = new Bitmap[4];
    private final RectF[] pillowDsts = new RectF[4];
    private final Paint pillowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint[] pillowGroup = new Paint[]{pillowPaint};
    private final int[] pillowSaved = new int[1];
    private final Paint[] unitGroup;
    private final int[] unitSaved;
    private ClusterSkinPalette palette;

    ClusterSkinTpmsZone(Resources res, Typeface tf, int scrim, ClusterSkinPalette p) {
        carPainter = new LynkCarPainter(res, 1f);
        float hw = 81f;
        float hh = 81f / 1.95f;
        localCarBox.set(-hw, -hh, hw, hh);
        valueRight = makeText(tf, 38f, Paint.Align.RIGHT);
        valueLeft = makeText(tf, 38f, Paint.Align.LEFT);
        unitRight = makeText(tf, 17f, Paint.Align.RIGHT);
        unitLeft = makeText(tf, 17f, Paint.Align.LEFT);
        unitGroup = new Paint[]{unitRight, unitLeft};
        unitSaved = new int[2];
        initPillows(scrim);
        setPalette(p);
    }

    private static Paint makeText(Typeface tf, float sp, Paint.Align align) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(tf);
        p.setTextSize(sp);
        p.setTextAlign(align);
        return p;
    }
    private void initPillows(int scrim) {
        for (int i = 0; i < 4; i++) {
            int idx = ClusterSkinGeometry.BACKING_TPMS_FIRST + i;
            pillowBmps[i] = ClusterSkinRenderer.buildBackingBitmap(idx, scrim);
            pillowDsts[i] = ClusterSkinRenderer.backingOuterRect(idx);
        }
    }


    void setPalette(ClusterSkinPalette p) {
        if (p != null) {
            palette = p;
            unitRight.setColor(p.sub);
            unitLeft.setColor(p.sub);
        }
    }
    void draw(Canvas canvas, ClusterSkinSnapshot s, float fade) {
        if (canvas == null || s == null || !s.tpmsVisible || fade <= 0f) {
            return;
        }
        if (s.dayMode) {
            drawPillows(canvas, fade);
        }
        drawCar(canvas, s);
        drawLabels(canvas, s, fade);
    }
    private void drawPillows(Canvas canvas, float fade) {
        ClusterSkinAlphaBatch.apply(pillowGroup, pillowSaved, fade);
        for (int i = 0; i < pillowBmps.length; i++) {
            canvas.drawBitmap(pillowBmps[i], null, pillowDsts[i], pillowPaint);
        }
        ClusterSkinAlphaBatch.restore(pillowGroup, pillowSaved);
    }

    private void drawCar(Canvas canvas, ClusterSkinSnapshot s) {
        int save = canvas.save();
        canvas.translate(1690f, 330f);
        canvas.rotate(90f, 0f, 0f);
        carPainter.draw(canvas, localCarBox, s.nightMode, s.tireLevels);
        canvas.restoreToCount(save);
    }

    private void drawLabels(Canvas canvas, ClusterSkinSnapshot s, float fade) {
        ClusterSkinAlphaBatch.apply(unitGroup, unitSaved, fade);
        int alpha = ClusterSkinFormat.scaledAlpha(255, fade);
        for (int i = 0; i < 4; i++) {
            Paint vp = i % 2 == 0 ? valueRight : valueLeft;
            Paint up = i % 2 == 0 ? unitRight : unitLeft;
            int col = palette.tireValueColor(s.tireColorSlot[i]);
            vp.setColor((alpha << 24) | (col & 16777215));
            canvas.drawText(s.tireText[i], VALUE_X[i], VALUE_Y[i], vp);
            canvas.drawText(BAR_UNIT_TEXT, VALUE_X[i], BAR_Y[i], up);
        }
        ClusterSkinAlphaBatch.restore(unitGroup, unitSaved);
    }
}
