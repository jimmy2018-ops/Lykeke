package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p>整车车头朝左（俯视图右前在上、左前在下、右后在上尾、左后在下尾）：
 * 前杠导风口轮廓 + 引擎盖双道北极光日行灯刃 + 三段黑色全景窗幕（前挡风 / 全景天窗 / 后窗）
 * + 后视镜 + 车尾扰流尾翼；四角各自按实时轮位状态绘制圆角胎块。
 * 全部色值引用仓库既有颜色令牌，不新增色值，不夹带外部图片资源。
 */
public class LynkTireCarView extends View {

    private static final float CAR_ASPECT = 1.95f;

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

    private final int[] wheelStatuses = new int[]{
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE
    };

    private boolean night;
    private float density = 1f;

    public LynkTireCarView(Context context) {
        this(context, null);
    }

    public LynkTireCarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        if (context != null && context.getResources() != null) {
            density = context.getResources().getDisplayMetrics().density;
        }
        initPaints();
    }

    private void initPaints() {
        bodyFillPaint.setStyle(Paint.Style.FILL);
        bodyStrokePaint.setStyle(Paint.Style.STROKE);
        bodyStrokePaint.setStrokeWidth(Math.max(1.2f, 1.4f * density));
        cabinPaint.setStyle(Paint.Style.FILL);
        accentPaint.setStyle(Paint.Style.STROKE);
        accentPaint.setStrokeCap(Paint.Cap.ROUND);
        accentPaint.setStrokeWidth(Math.max(1.6f, 2.0f * density));
        tirePaint.setStyle(Paint.Style.FILL);
        refreshThemePaints();
    }

    /** 切换日夜模式配色（只用现有 colors.xml 令牌）。 */
    public void setNight(boolean night) {
        if (this.night == night) {
            return;
        }
        this.night = night;
        refreshThemePaints();
        invalidate();
    }

    /** 刷新四个轮位的状态（数组顺序：FL / FR / RL / RR）。 */
    public void setWheelStatuses(int fl, int fr, int rl, int rr) {
        if (wheelStatuses[0] == fl && wheelStatuses[1] == fr
                && wheelStatuses[2] == rl && wheelStatuses[3] == rr) {
            return;
        }
        wheelStatuses[0] = fl;
        wheelStatuses[1] = fr;
        wheelStatuses[2] = rl;
        wheelStatuses[3] = rr;
        invalidate();
    }

    private void refreshThemePaints() {
        Resources res = getResources();
        if (res == null) {
            return;
        }
        if (night) {
            bodyFillPaint.setColor(withAlpha(res.getColor(R.color.sg_page_bg_night), 0xB8));
            bodyStrokePaint.setColor(withAlpha(res.getColor(R.color.sg_text_secondary_night), 0xCC));
            cabinPaint.setColor(withAlpha(res.getColor(R.color.sg_page_bg_night), 0xB0));
            accentPaint.setColor(res.getColor(R.color.focus_border));
        } else {
            bodyFillPaint.setColor(withAlpha(res.getColor(R.color.sg_page_bg_day), 0xD8));
            bodyStrokePaint.setColor(withAlpha(res.getColor(R.color.tire_body_stroke), 0xE6));
            cabinPaint.setColor(withAlpha(res.getColor(R.color.sg_text_primary_day), 0xA8));
            accentPaint.setColor(res.getColor(R.color.accent_blue_day));
        }
    }

    private int tireColor(int status) {
        Resources res = getResources();
        if (res == null) {
            return Color.BLUE;
        }
        switch (status) {
            case CardStateMapper.TIRE_WARN:
                return res.getColor(R.color.sg_status_warn);
            case CardStateMapper.TIRE_DANGER:
                return res.getColor(R.color.sg_status_danger);
            case CardStateMapper.TIRE_OFFLINE:
                return withAlpha(res.getColor(R.color.sg_climate_cold), night ? 0xA6 : 0xB8);
            case CardStateMapper.TIRE_NORMAL:
            default:
                return res.getColor(R.color.sg_climate_cold);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float padH = 4f * density;
        float padV = 5f * density;
        float availW = Math.max(1f, w - padH * 2f);
        float availH = Math.max(1f, h - padV * 2f);
        float drawW = Math.min(availW, availH * CAR_ASPECT);
        float drawH = drawW / CAR_ASPECT;
        float left = (w - drawW) * 0.5f;
        float top = (h - drawH) * 0.5f;
        carBox.set(left, top, left + drawW, top + drawH);

        drawWheelTires(canvas);
        drawCarBody(canvas);
        drawCabinGlass(canvas);
        drawLynkSignatures(canvas);
    }

    private void drawWheelTires(Canvas canvas) {
        float w = carBox.width();
        float h = carBox.height();
        float tireW = w * 0.145f;
        float tireH = h * 0.155f;
        float r = tireH * 0.36f;
        float frontX = carBox.left + w * 0.19f;
        float rearX = carBox.left + w * 0.695f;
        float topY = carBox.top + h * 0.02f;
        float bottomY = carBox.bottom - tireH - h * 0.02f;

        // Top-Left = 右前 (FR, wheelStatuses[1]); Bottom-Left = 左前 (FL, wheelStatuses[0])
        drawOneTire(canvas, frontX, topY, tireW, tireH, r, wheelStatuses[1]);
        drawOneTire(canvas, frontX, bottomY, tireW, tireH, r, wheelStatuses[0]);
        // Top-Right = 右后 (RR, wheelStatuses[3]); Bottom-Right = 左后 (RL, wheelStatuses[2])
        drawOneTire(canvas, rearX, topY, tireW, tireH, r, wheelStatuses[3]);
        drawOneTire(canvas, rearX, bottomY, tireW, tireH, r, wheelStatuses[2]);
    }

    private void drawOneTire(Canvas canvas, float x, float y, float tw, float th, float r,
                             int status) {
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
        // Front bumper (left, sculpted rounded nose)
        bodyPath.moveTo(l + bw * 0.06f, t + bh * 0.18f);
        bodyPath.quadTo(l - bw * 0.01f, cy, l + bw * 0.06f, b - bh * 0.18f);
        // Bottom fender + door waist + rear quarter
        bodyPath.quadTo(l + bw * 0.22f, b + bh * 0.04f, l + bw * 0.52f, b - bh * 0.03f);
        bodyPath.quadTo(l + bw * 0.78f, b + bh * 0.02f, r - bw * 0.07f, b - bh * 0.12f);
        // Tail edge (right)
        bodyPath.quadTo(r + bw * 0.015f, cy, r - bw * 0.07f, t + bh * 0.12f);
        // Top fender + waist + front quarter
        bodyPath.quadTo(l + bw * 0.78f, t - bh * 0.02f, l + bw * 0.52f, t + bh * 0.03f);
        bodyPath.quadTo(l + bw * 0.22f, t - bh * 0.04f, l + bw * 0.06f, t + bh * 0.18f);
        bodyPath.close();

        canvas.drawPath(bodyPath, bodyFillPaint);
        canvas.drawPath(bodyPath, bodyStrokePaint);

        // Wing mirrors behind A-pillar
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

        // Front windshield
        windshieldPath.reset();
        windshieldPath.moveTo(l + bw * 0.30f, t + bh * 0.18f);
        windshieldPath.quadTo(l + bw * 0.26f, cy, l + bw * 0.30f, t + bh * 0.82f);
        windshieldPath.lineTo(l + bw * 0.43f, t + bh * 0.78f);
        windshieldPath.quadTo(l + bw * 0.40f, cy, l + bw * 0.43f, t + bh * 0.22f);
        windshieldPath.close();
        canvas.drawPath(windshieldPath, cabinPaint);

        // Panoramic dark roof / sunroof
        roofRect.set(l + bw * 0.45f, t + bh * 0.22f, l + bw * 0.70f, t + bh * 0.78f);
        canvas.drawRoundRect(roofRect, bh * 0.08f, bh * 0.08f, cabinPaint);

        // Tapered rear window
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

        // Twin signature Aurora DRL hood blades
        hoodCreasePath.reset();
        hoodCreasePath.moveTo(l + bw * 0.09f, t + bh * 0.24f);
        hoodCreasePath.lineTo(l + bw * 0.24f, t + bh * 0.22f);
        hoodCreasePath.moveTo(l + bw * 0.09f, t + bh * 0.76f);
        hoodCreasePath.lineTo(l + bw * 0.24f, t + bh * 0.78f);
        canvas.drawPath(hoodCreasePath, accentPaint);

        // 03+ sporty rear wing spoiler bar
        spoilerRect.set(r - bw * 0.075f, t + bh * 0.14f, r - bw * 0.025f, t + bh * 0.86f);
        canvas.drawRoundRect(spoilerRect, bw * 0.015f, bw * 0.015f, cabinPaint);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
