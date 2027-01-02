package com.lykeke.launcher.cluster.skin;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

// 中舞台：暖色光晕、地面软阴影、原方向车模、底部能量波。
final class ClusterSkinCenterZone {
    private final Bitmap car;
    private final Bitmap glowDay;
    private final Bitmap glowNight;
    private final Bitmap shadowDay;
    private final Bitmap shadowNight;
    private final Paint bmPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wave = new Path();
    private final RectF glowDst = new RectF(560f, 160f, 1360f, 580f);
    private final RectF shadowDst = new RectF(705f, 484f, 1215f, 516f);
    private final RectF carDst = new RectF(624f, 170f, 1296f, 510f);
    private final Paint[] group;
    private final int[] saved;

    ClusterSkinCenterZone(Bitmap car, ClusterSkinPalette pDay, ClusterSkinPalette pNight) {
        this.car = car;
        int gr = pDay.glowRed;
        int gg = pDay.glowGreen;
        int gb = pDay.glowBlue;
        glowDay = makeBlob(800, 420, 23, gr, gg, gb);
        glowNight = makeBlob(800, 420, 36, gr, gg, gb);
        shadowDay = makeBlob(510, 32, 38, 0, 0, 0);
        shadowNight = makeBlob(510, 32, 71, 0, 0, 0);

        strokeSetup(glowPaint, 16f);
        strokeSetup(linePaint, 3.5f);
        buildWave();
        buildWaveGrad(pDay);
        group = new Paint[]{bmPaint, glowPaint, linePaint};
        saved = new int[group.length];
        setPalette(pDay);
    }

    private static void strokeSetup(Paint p, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    private static Bitmap makeBlob(int w, int h, int maxA, int r, int g, int b) {
        int[] px = new int[w * h];
        int rgb = (r << 16) | (g << 8) | b;
        for (int y = 0; y < h; y++) {
            float dy = (y + 0.5f) * 2f / h - 1f;
            for (int x = 0; x < w; x++) {
                float dx = (x + 0.5f) * 2f / w - 1f;
                int a = ClusterSkinFormat.radialGlowAlpha(maxA, dx, dy);
                px[y * w + x] = (a << 24) | rgb;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.setPixels(px, 0, w, 0, 0, w, h);
        return bmp;
    }

    private void buildWave() {
        wave.moveTo(500f, 690f);
        wave.cubicTo(600f, 690f, 622f, 632f, 720f, 632f);
        wave.lineTo(1200f, 632f);
        wave.cubicTo(1298f, 632f, 1320f, 690f, 1420f, 690f);
    }

    private void buildWaveGrad(ClusterSkinPalette pDay) {
        LinearGradient lg = new LinearGradient(500f, 0f, 1420f, 0f,
                pDay.waveColors, pDay.wavePositions, Shader.TileMode.CLAMP);
        linePaint.setShader(lg);
    }

    void setPalette(ClusterSkinPalette p) {
        if (p != null) {
            glowPaint.setColor(p.waveUnderglowColor);
        }
    }

    void draw(Canvas canvas, ClusterSkinSnapshot s, float fade) {
        if (canvas == null || s == null || !s.centerVisible || fade <= 0f) {
            return;
        }
        ClusterSkinAlphaBatch.apply(group, saved, fade);
        drawLayers(canvas, s);
        ClusterSkinAlphaBatch.restore(group, saved);
    }

    private void drawLayers(Canvas canvas, ClusterSkinSnapshot s) {
        Bitmap glow = s.dayMode ? glowDay : glowNight;
        Bitmap shadow = s.dayMode ? shadowDay : shadowNight;
        canvas.drawBitmap(glow, null, glowDst, bmPaint);
        canvas.drawBitmap(shadow, null, shadowDst, bmPaint);
        if (car != null) {
            canvas.drawBitmap(car, null, carDst, bmPaint);
        }
        canvas.drawPath(wave, glowPaint);
        canvas.drawPath(wave, linePaint);
    }
}
