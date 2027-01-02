package com.lykeke.launcher.cluster.skin;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

// 底部左能量区 + 底部右 READY/档位区：全程常驻，让位时不隐藏、无 yield。
final class ClusterSkinEnergyZone {

    private static final String READY_TEXT = "READY";
    private static final String[] GEAR_TEXTS = {"P", "R", "N", "D"};
    private static final float[] GEAR_X = {1652f, 1704f, 1756f, 1808f};

    private final Paint hairLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hairFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fuelStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pctPaint;
    private final Paint readyPaint;
    private final Paint gearPlain;
    private final Paint gearBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gearSel;

    private final RectF battFrame = new RectF(126f, 668f, 172f, 694f);
    private final RectF battCap = new RectF(173f, 675f, 177f, 687f);
    private final RectF battTrack = new RectF(126f, 702f, 276f, 706f);
    private final RectF battInner = new RectF(128f, 670f, 128f, 692f);
    private final RectF fuelBody = new RectF(350f, 662f, 374f, 694f);
    private final RectF fuelWin = new RectF(355f, 669f, 369f, 678f);
    private final RectF fuelTrack = new RectF(366f, 702f, 502f, 706f);
    private final RectF fuelFill = new RectF(366f, 702f, 366f, 706f);
    private final RectF gearBox = new RectF();
    private final Path boltPath = new Path();
    private final Path hosePath = new Path();
    ClusterSkinEnergyZone(Typeface face, ClusterSkinPalette p) {
        Typeface tf = face != null ? face : Typeface.create("sans-serif", Typeface.NORMAL);
        pctPaint = makeText(tf, 30f, Paint.Align.LEFT);
        readyPaint = makeText(tf, 21f, Paint.Align.LEFT);
        gearPlain = makeText(tf, 22f, Paint.Align.CENTER);
        gearSel = makeText(tf, 23f, Paint.Align.CENTER);

        hairLine.setStyle(Paint.Style.STROKE);
        hairLine.setStrokeWidth(1.5f);
        accentStroke.setStyle(Paint.Style.STROKE);
        accentStroke.setStrokeWidth(2f);
        subStroke.setStyle(Paint.Style.STROKE);
        subStroke.setStrokeWidth(2f);
        fuelStroke.setStyle(Paint.Style.STROKE);
        fuelStroke.setStrokeWidth(2.4f);
        fuelStroke.setStrokeCap(Paint.Cap.ROUND);
        fuelStroke.setStrokeJoin(Paint.Join.ROUND);
        buildPaths();
        setPalette(p);
    }

    private static Paint makeText(Typeface tf, float size, Paint.Align align) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(tf);
        p.setTextSize(size);
        p.setTextAlign(align);
        return p;
    }

    private void buildPaths() {
        boltPath.moveTo(106f, 670f);        boltPath.lineTo(98f, 679f);
        boltPath.lineTo(103f, 679f);
        boltPath.lineTo(101f, 687f);
        boltPath.lineTo(109f, 678f);
        boltPath.lineTo(104f, 678f);
        boltPath.close();

        hosePath.moveTo(374f, 670f);
        hosePath.lineTo(380f, 670f);
        hosePath.quadTo(385f, 670f, 385f, 675f);
        hosePath.lineTo(385f, 691f);
    }

    void setPalette(ClusterSkinPalette p) {
        if (p == null) {
            return;
        }
        hairLine.setColor(p.hair);
        hairFill.setColor(p.hair);
        accentStroke.setColor(p.accent);
        accentFill.setColor(p.accent);
        subStroke.setColor(p.sub);
        fuelStroke.setColor(p.sub);
        subFill.setColor(p.sub);
        pctPaint.setColor(p.ink);
        readyPaint.setColor(p.accent);
        gearPlain.setColor(p.faint);
        gearBoxPaint.setColor(p.gearRed);
        gearSel.setColor(p.textOnRed);
    }

    void draw(Canvas canvas, ClusterSkinSnapshot s) {
        if (canvas == null || s == null) {
            return;
        }
        drawHairlines(canvas);
        drawBattery(canvas, s);
        drawFuel(canvas, s);
        drawReadyAndGears(canvas, s);
    }

    private void drawHairlines(Canvas canvas) {
        canvas.drawLine(90f, 624f, 560f, 624f, hairLine);
        canvas.drawLine(1510f, 624f, 1830f, 624f, hairLine);
    }

    private void drawBattery(Canvas canvas, ClusterSkinSnapshot s) {
        canvas.drawCircle(105f, 679f, 17f, accentStroke);
        canvas.drawPath(boltPath, accentFill);
        canvas.drawRoundRect(battFrame, 5f, 5f, subStroke);
        canvas.drawRect(battCap, subFill);
        battInner.set(128f, 670f, s.battInnerRight, 692f);
        if (s.battInnerRight > 128f) {
            canvas.drawRect(battInner, accentFill);
        }
        canvas.drawRoundRect(battTrack, 2f, 2f, hairFill);
        if (s.battBarRight > 126f) {
            battTrack.right = s.battBarRight;
            canvas.drawRoundRect(battTrack, 2f, 2f, accentFill);
            battTrack.right = 276f;
        }
        canvas.drawText(s.battText, 192f, 691f, pctPaint);
    }

    private void drawFuel(Canvas canvas, ClusterSkinSnapshot s) {
        canvas.drawRoundRect(fuelBody, 4f, 4f, fuelStroke);
        canvas.drawRect(fuelWin, subFill);
        canvas.drawPath(hosePath, fuelStroke);
        canvas.drawRoundRect(fuelTrack, 2f, 2f, hairFill);
        if (s.fuelBarRight > 366f) {
            fuelFill.set(366f, 702f, s.fuelBarRight, 706f);
            canvas.drawRect(fuelFill, subFill);
        }
        canvas.drawText(s.fuelText, 402f, 691f, pctPaint);
    }

    private void drawReadyAndGears(Canvas canvas, ClusterSkinSnapshot s) {
        canvas.drawText(READY_TEXT, 1548f, 688f, readyPaint);
        for (int i = 0; i < GEAR_TEXTS.length; i++) {
            canvas.drawText(GEAR_TEXTS[i], GEAR_X[i], 688f, gearPlain);
        }
        if (s.gearIndex >= 0 && s.gearIndex < GEAR_TEXTS.length) {
            float cx = GEAR_X[s.gearIndex];
            gearBox.set(cx - 20f, 660f, cx + 20f, 698f);
            canvas.drawRoundRect(gearBox, 8f, 8f, gearBoxPaint);
            canvas.drawText(GEAR_TEXTS[s.gearIndex], cx, 688f, gearSel);
        }
    }
}
