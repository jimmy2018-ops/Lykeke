package com.lykeke.launcher.cluster.skin;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * 顶部中央薄导航带（附章 §C：仅 {@code hasNav()} 为真时绘制，无方卡、无大底色块）。
 *
 * <p>构成：日间 x=430..1490, y=0..132 纵向渐变（色板日间托底色 alpha 85% 平滑到 0）；
 * 转向图标下垫该区域薄底板图，箭头为 ink 色纯路径四选一（右/左/直行/掉头，
 * 判型顺序在 {@link ClusterSkinFormat} 中保证掉头优先于左、左优先于右、右优先于直行）；
 * 距离数字 + 单位（从距离文本拆出，绝不重复画单位）+ 路名/剩余文案（单行、限宽椭圆截断）。
 * 夜间完全无渐变薄底，只保留导航字形本身。
 */
final class ClusterSkinNavZone {

    private static final float BAND_TOP_ALPHA_FACTOR = 0.85f;

    private final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint roadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path[] turnPaths;
    private final Bitmap dayPillow;
    private final RectF pillowDst;
    private final Paint[] chromePaints;
    private final int[] chromeSaved;
    private final Paint[] textPaints;
    private final int[] textSaved;

    ClusterSkinNavZone(Typeface typeface, int dayScrimArgb, ClusterSkinPalette initialPalette) {
        Typeface face = typeface != null ? typeface : Typeface.create("sans-serif", Typeface.NORMAL);
        numPaint.setTypeface(face);
        numPaint.setTextSize(ClusterSkinGeometry.NAV_TEXT_SP_DISTANCE);
        numPaint.setTextAlign(Paint.Align.LEFT);
        unitPaint.setTypeface(face);
        unitPaint.setTextSize(ClusterSkinGeometry.NAV_TEXT_SP_UNIT);
        unitPaint.setTextAlign(Paint.Align.LEFT);
        roadPaint.setTypeface(face);
        roadPaint.setTextSize(ClusterSkinGeometry.NAV_TEXT_SP_ROAD);
        roadPaint.setTextAlign(Paint.Align.LEFT);

        arrowPaint.setStyle(Paint.Style.STROKE);
        arrowPaint.setStrokeWidth(ClusterSkinGeometry.NAV_ICON_STROKE);
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);
        arrowPaint.setStrokeJoin(Paint.Join.ROUND);

        float bandX = ClusterSkinGeometry.NAV_BAND_LEFT;
        int topColor = ClusterSkinGeometry.applyAlphaFactor(dayScrimArgb, BAND_TOP_ALPHA_FACTOR);
        int bottomColor = ClusterSkinGeometry.applyAlphaFactor(topColor, 0f);
        bandPaint.setShader(new LinearGradient(bandX, ClusterSkinGeometry.NAV_BAND_TOP,
                bandX, ClusterSkinGeometry.NAV_BAND_BOTTOM,
                new int[]{topColor, bottomColor}, null, Shader.TileMode.CLAMP));

        turnPaths = buildTurnPaths();
        dayPillow = ClusterSkinRenderer.buildBackingBitmap(ClusterSkinGeometry.BACKING_NAV, dayScrimArgb);
        pillowDst = ClusterSkinRenderer.backingOuterRect(ClusterSkinGeometry.BACKING_NAV);

        chromePaints = new Paint[]{bandPaint, pillowPaint};
        chromeSaved = new int[chromePaints.length];
        textPaints = new Paint[]{arrowPaint, numPaint, unitPaint, roadPaint};
        textSaved = new int[textPaints.length];
        setPalette(initialPalette);
    }

    void setPalette(ClusterSkinPalette p) {
        if (p == null) {
            return;
        }
        arrowPaint.setColor(p.ink);
        numPaint.setColor(p.ink);
        unitPaint.setColor(p.ink);
        roadPaint.setColor(p.ink);
    }

    void draw(Canvas canvas, ClusterSkinSnapshot s, float fade) {
        if (canvas == null || s == null || !s.hasNav || fade <= 0f) {
            return;
        }
        if (s.dayMode) {
            drawDayChrome(canvas, fade);
        }
        ClusterSkinAlphaBatch.apply(textPaints, textSaved, fade);
        drawArrowAndText(canvas, s);
        ClusterSkinAlphaBatch.restore(textPaints, textSaved);
    }

    private void drawDayChrome(Canvas canvas, float fade) {
        ClusterSkinAlphaBatch.apply(chromePaints, chromeSaved, fade);
        canvas.drawRect(ClusterSkinGeometry.NAV_BAND_LEFT, ClusterSkinGeometry.NAV_BAND_TOP,
                ClusterSkinGeometry.NAV_BAND_RIGHT, ClusterSkinGeometry.NAV_BAND_BOTTOM, bandPaint);
        canvas.drawBitmap(dayPillow, null, pillowDst, pillowPaint);
        ClusterSkinAlphaBatch.restore(chromePaints, chromeSaved);
    }

    private void drawArrowAndText(Canvas canvas, ClusterSkinSnapshot s) {
        int kind = s.navTurnKind >= 0 && s.navTurnKind < turnPaths.length ? s.navTurnKind : 0;
        canvas.drawPath(turnPaths[kind], arrowPaint);
        if (s.navNum != null && s.navNum.length() > 0) {
            canvas.drawText(s.navNum, ClusterSkinFormat.NAV_DISTANCE_X,
                    ClusterSkinGeometry.NAV_TEXT_BASELINE_Y, numPaint);
        }
        if (s.navUnit != null && s.navUnit.length() > 0) {
            canvas.drawText(s.navUnit, s.navUnitX, ClusterSkinGeometry.NAV_UNIT_BASELINE_Y, unitPaint);
        }
        if (s.navRoad != null && s.navRoad.length() > 0 && s.navRoadMaxWidth > 0f) {
            canvas.drawText(s.navRoad, s.navRoadX, ClusterSkinGeometry.NAV_TEXT_BASELINE_Y, roadPaint);
        }
    }

    private Path[] buildTurnPaths() {
        Path right = new Path();
        right.moveTo(770f, 44f);
        right.lineTo(798f, 44f);
        right.moveTo(789f, 35f);
        right.lineTo(798f, 44f);
        right.lineTo(789f, 53f);

        Path left = new Path();
        left.moveTo(798f, 44f);
        left.lineTo(770f, 44f);
        left.moveTo(779f, 35f);
        left.lineTo(770f, 44f);
        left.lineTo(779f, 53f);

        Path straight = new Path();
        straight.moveTo(784f, 58f);
        straight.lineTo(784f, 30f);
        straight.moveTo(775f, 39f);
        straight.lineTo(784f, 30f);
        straight.lineTo(793f, 39f);

        Path uturn = new Path();
        uturn.moveTo(792f, 56f);
        uturn.lineTo(792f, 40f);
        uturn.cubicTo(792f, 30f, 776f, 30f, 776f, 40f);
        uturn.lineTo(776f, 49.5f);
        uturn.moveTo(769f, 42.5f);
        uturn.lineTo(776f, 49.5f);
        uturn.lineTo(783f, 42.5f);

        return new Path[]{right, left, straight, uturn};
    }
}
