package com.lykeke.launcher.desktop;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import com.lykeke.launcher.R;

/**
 * 领克俯视小车统一画笔（顶部俯视：车头朝画布左侧 {@code left}，尾翼朝右 {@code right}）。
 *
 * <p>壁纸胎压卡 {@link LynkTireCarView} 与「三带新能源」仪表右胎压区共用这一份几何：
 * 车身/车窗/机盖折线/尾翼/后视镜/四轮胎的位置、比例、颜色令牌与描边宽度与壁纸胎压卡
 * 逐行一致。绘制调用方负责把画布摆到目标位置（仪表把画布平移到 (1690,330) 后顺时针
 * 转 90°，车头即朝上、左上 FL、右上 FR、左下 RL、右下 RR）。
 *
 * <p>颜色令牌只在构造器里读一次并预合成各 alpha 档位，之后 {@code draw} 路径只改
 * {@code Paint} 的整型颜色，不碰 Resources、不 new 对象；{@link #release()} 非破坏空实现。
 */
public final class LynkCarPainter {

    /** 车体外接框宽高比（宽 / 高）。 */
    public static final float CAR_ASPECT = 1.95f;

    private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cabinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tirePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path bodyPath = new Path();
    private final Path hoodCreasePath = new Path();
    private final Path windshieldPath = new Path();
    private final Path rearGlassPath = new Path();
    private final RectF carBox = new RectF();
    private final RectF roofRect = new RectF();
    private final RectF tireRect = new RectF();
    private final RectF mirrorRect = new RectF();
    private final RectF spoilerRect = new RectF();

    private final boolean colorsAvailable;
    private final int nightBodyFill;
    private final int nightBodyStroke;
    private final int nightCabin;
    private final int nightAccent;
    private final int dayBodyFill;
    private final int dayBodyStroke;
    private final int dayCabin;
    private final int dayAccent;
    private final int tireWarn;
    private final int tireDanger;
    private final int tireNormal;
    private final int tireOfflineNight;
    private final int tireOfflineDay;

    private boolean night;

    /**
     * @param resources 用于一次性解析色板；为 null 时保持默认画笔颜色（与壁纸旧行为一致）
     * @param strokeScale 描边宽度缩放（壁纸胎压卡传 density，仪表右胎压区传 1f）
     */
    public LynkCarPainter(Resources resources, float strokeScale) {
        colorsAvailable = resources != null;
        initPaints(strokeScale);
        if (!colorsAvailable) {
            nightBodyFill = 0;
            nightBodyStroke = 0;
            nightCabin = 0;
            nightAccent = 0;
            dayBodyFill = 0;
            dayBodyStroke = 0;
            dayCabin = 0;
            dayAccent = 0;
            tireWarn = Color.BLUE;
            tireDanger = Color.BLUE;
            tireNormal = Color.BLUE;
            tireOfflineNight = Color.BLUE;
            tireOfflineDay = Color.BLUE;
            return;
        }
        nightBodyFill = withAlpha(resources.getColor(R.color.sg_page_bg_night), 0xB8);
        nightBodyStroke = withAlpha(resources.getColor(R.color.sg_text_secondary_night), 0xCC);
        nightCabin = withAlpha(resources.getColor(R.color.sg_page_bg_night), 0xB0);
        nightAccent = resources.getColor(R.color.focus_border);
        dayBodyFill = withAlpha(resources.getColor(R.color.sg_page_bg_day), 0xD8);
        dayBodyStroke = withAlpha(resources.getColor(R.color.tire_body_stroke), 0xE6);
        dayCabin = withAlpha(resources.getColor(R.color.sg_text_primary_day), 0xA8);
        dayAccent = resources.getColor(R.color.accent_blue_day);
        tireWarn = resources.getColor(R.color.sg_status_warn);
        tireDanger = resources.getColor(R.color.sg_status_danger);
        tireNormal = resources.getColor(R.color.sg_climate_cold);
        tireOfflineNight = withAlpha(tireNormal, 0xA6);
        tireOfflineDay = withAlpha(tireNormal, 0xB8);
        refreshThemePaints(false);
    }

    private void initPaints(float strokeScale) {
        bodyFillPaint.setStyle(Paint.Style.FILL);
        bodyStrokePaint.setStyle(Paint.Style.STROKE);
        bodyStrokePaint.setStrokeWidth(Math.max(1.2f, 1.4f * strokeScale));
        cabinPaint.setStyle(Paint.Style.FILL);
        accentPaint.setStyle(Paint.Style.STROKE);
        accentPaint.setStrokeCap(Paint.Cap.ROUND);
        accentPaint.setStrokeWidth(Math.max(1.6f, 2.0f * strokeScale));
        tirePaint.setStyle(Paint.Style.FILL);
    }

    /** 切换昼/夜画笔颜色（只在模式变化时改 Paint 颜色，供壁纸卡与仪表日/夜切换调用）。 */
    public void refreshThemePaints(boolean night) {
        if (!colorsAvailable) {
            return;
        }
        this.night = night;
        if (night) {
            bodyFillPaint.setColor(nightBodyFill);
            bodyStrokePaint.setColor(nightBodyStroke);
            cabinPaint.setColor(nightCabin);
            accentPaint.setColor(nightAccent);
        } else {
            bodyFillPaint.setColor(dayBodyFill);
            bodyStrokePaint.setColor(dayBodyStroke);
            cabinPaint.setColor(dayCabin);
            accentPaint.setColor(dayAccent);
        }
    }

    /**
     * 在给定外接框内绘制整车与四轮胎色块（车体保持与壁纸胎压卡完全一致的几何与顺序）。
     *
     * @param canvas 目标画布（调用方已做好平移/缩放/旋转）
     * @param box 未旋转车体长宽外接框（宽:高 = 1.95:1，车头在 box.left）
     * @param night 是否夜间配色
     * @param statuses 4 轮分级：0=FL、1=FR、2=RL、3=RR（null/越界按 OFFLINE）
     */
    public void draw(Canvas canvas, RectF box, boolean night, int[] statuses) {
        if (canvas == null || box == null) {
            return;
        }
        carBox.set(box);
        if (this.night != night) {
            refreshThemePaints(night);
        }
        drawWheelTires(canvas, statuses);
        drawCarBody(canvas);
        drawCabinGlass(canvas);
        drawLynkSignatures(canvas);
    }

    /** 非破坏释放：画笔与路径均为长期持有对象，不回收任何共享位图。 */
    public void release() {
        // 本类不持有 Bitmap，无需回收；保留接口供 View 释放链路对称调用。
    }

    private void drawWheelTires(Canvas canvas, int[] statuses) {
        float w = carBox.width();
        float h = carBox.height();
        float tireW = w * 0.145f;
        float tireH = h * 0.155f;
        float r = tireH * 0.36f;
        float frontX = carBox.left + w * 0.19f;
        float rearX = carBox.left + w * 0.695f;
        float topY = carBox.top + h * 0.02f;
        float bottomY = carBox.bottom - tireH - h * 0.02f;

        drawOneTire(canvas, frontX, topY, tireW, tireH, r, statusAt(statuses, 1));
        drawOneTire(canvas, frontX, bottomY, tireW, tireH, r, statusAt(statuses, 0));

        drawOneTire(canvas, rearX, topY, tireW, tireH, r, statusAt(statuses, 3));
        drawOneTire(canvas, rearX, bottomY, tireW, tireH, r, statusAt(statuses, 2));
    }

    private void drawOneTire(Canvas canvas, float x, float y, float tw, float th, float r, int status) {
        tirePaint.setColor(tireColor(status));
        tireRect.set(x, y, x + tw, y + th);
        canvas.drawRoundRect(tireRect, r, r, tirePaint);
    }

    private void drawCarBody(Canvas canvas) {
        float l = carBox.left + carBox.width() * 0.03f;
        float r = carBox.right - carBox.width() * 0.03f;
        float t = carBox.top + carBox.height() * 0.12f;
        float b = carBox.bottom - carBox.height() * 0.12f;
        float bw = r - l;
        float bh = b - t;
        float cy = (t + b) * 0.5f;

        bodyPath.reset();

        bodyPath.moveTo(l + bw * 0.06f, t + bh * 0.18f);
        bodyPath.quadTo(l - bw * 0.01f, cy, l + bw * 0.06f, b - bh * 0.18f);

        bodyPath.quadTo(l + bw * 0.22f, b + bh * 0.04f, l + bw * 0.52f, b - bh * 0.03f);
        bodyPath.quadTo(l + bw * 0.78f, b + bh * 0.02f, r - bw * 0.07f, b - bh * 0.12f);

        bodyPath.quadTo(r + bw * 0.015f, cy, r - bw * 0.07f, t + bh * 0.12f);

        bodyPath.quadTo(l + bw * 0.78f, t - bh * 0.02f, l + bw * 0.52f, t + bh * 0.03f);
        bodyPath.quadTo(l + bw * 0.22f, t - bh * 0.04f, l + bw * 0.06f, t + bh * 0.18f);
        bodyPath.close();

        canvas.drawPath(bodyPath, bodyFillPaint);
        canvas.drawPath(bodyPath, bodyStrokePaint);

        float mx = l + bw * 0.34f;
        float mw = bw * 0.055f;
        float mh = bh * 0.10f;
        mirrorRect.set(mx, t - mh * 0.65f, mx + mw, t + mh * 0.25f);
        canvas.drawRoundRect(mirrorRect, mh * 0.3f, mh * 0.3f, bodyFillPaint);
        canvas.drawRoundRect(mirrorRect, mh * 0.3f, mh * 0.3f, bodyStrokePaint);

        mirrorRect.set(mx, b - mh * 0.25f, mx + mw, b + mh * 0.65f);
        canvas.drawRoundRect(mirrorRect, mh * 0.3f, mh * 0.3f, bodyFillPaint);
        canvas.drawRoundRect(mirrorRect, mh * 0.3f, mh * 0.3f, bodyStrokePaint);
    }

    private void drawCabinGlass(Canvas canvas) {
        float l = carBox.left + carBox.width() * 0.03f;
        float bw = carBox.width() * 0.94f;
        float t = carBox.top + carBox.height() * 0.12f;
        float bh = carBox.height() * 0.76f;
        float cy = t + bh * 0.5f;

        windshieldPath.reset();
        windshieldPath.moveTo(l + bw * 0.30f, t + bh * 0.18f);
        windshieldPath.quadTo(l + bw * 0.26f, cy, l + bw * 0.30f, t + bh * 0.82f);
        windshieldPath.lineTo(l + bw * 0.43f, t + bh * 0.78f);
        windshieldPath.quadTo(l + bw * 0.40f, cy, l + bw * 0.43f, t + bh * 0.22f);
        windshieldPath.close();
        canvas.drawPath(windshieldPath, cabinPaint);

        roofRect.set(l + bw * 0.45f, t + bh * 0.22f, l + bw * 0.70f, t + bh * 0.78f);
        canvas.drawRoundRect(roofRect, bh * 0.08f, bh * 0.08f, cabinPaint);

        rearGlassPath.reset();
        rearGlassPath.moveTo(l + bw * 0.72f, t + bh * 0.23f);
        rearGlassPath.lineTo(l + bw * 0.84f, t + bh * 0.29f);
        rearGlassPath.quadTo(l + bw * 0.86f, cy, l + bw * 0.84f, t + bh * 0.71f);
        rearGlassPath.lineTo(l + bw * 0.72f, t + bh * 0.77f);
        rearGlassPath.close();
        canvas.drawPath(rearGlassPath, cabinPaint);
    }

    private void drawLynkSignatures(Canvas canvas) {
        float l = carBox.left + carBox.width() * 0.03f;
        float r = carBox.right - carBox.width() * 0.03f;
        float bw = r - l;
        float t = carBox.top + carBox.height() * 0.12f;
        float bh = carBox.height() * 0.76f;

        hoodCreasePath.reset();
        hoodCreasePath.moveTo(l + bw * 0.09f, t + bh * 0.24f);
        hoodCreasePath.lineTo(l + bw * 0.24f, t + bh * 0.22f);
        hoodCreasePath.moveTo(l + bw * 0.09f, t + bh * 0.76f);
        hoodCreasePath.lineTo(l + bw * 0.24f, t + bh * 0.78f);
        canvas.drawPath(hoodCreasePath, accentPaint);

        spoilerRect.set(r - bw * 0.075f, t + bh * 0.14f, r - bw * 0.025f, t + bh * 0.86f);
        canvas.drawRoundRect(spoilerRect, bw * 0.015f, bw * 0.015f, cabinPaint);
    }

    private int tireColor(int status) {
        if (!colorsAvailable) {
            return Color.BLUE;
        }
        switch (status) {
            case CardStateMapper.TIRE_WARN:
                return tireWarn;
            case CardStateMapper.TIRE_DANGER:
                return tireDanger;
            case CardStateMapper.TIRE_OFFLINE:
                return night ? tireOfflineNight : tireOfflineDay;
            case CardStateMapper.TIRE_NORMAL:
            default:
                return tireNormal;
        }
    }

    private static int statusAt(int[] statuses, int index) {
        return statuses != null && index >= 0 && index < statuses.length
                ? statuses[index] : CardStateMapper.TIRE_OFFLINE;
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 16777215);
    }
}
