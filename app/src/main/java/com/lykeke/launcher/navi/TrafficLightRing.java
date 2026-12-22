package com.lykeke.launcher.navi;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 红绿灯的灯态大圆（自绘，navi 包内的视觉件）。
 *
 * <p>画三样：底环（整圈轨道）、进度弧（剩余读秒占本轮的比例）、圆心实心圆（灯色本体）。
 * 颜色<b>只用既有状态色令牌</b>：红 {@code sg_status_danger}、绿 {@code sg_status_ok}、
 * 黄 {@code sg_status_warn}、轨道 {@code sg_status_offline}——这四个都是
 * {@code 界面规范.md} §1.4「状态与功能色（两档共用）」里已登记的角色，
 * 本类<b>没有新增任何 hex</b>。
 *
 * <p><b>灯色为 {@link TrafficLight.Lamp#UNKNOWN} 时整块不画</b>（不是画个灰圆占位）：
 * 视图容器的 {@code GONE} 由 {@link TrafficLightView} 负责，本类再把「无灯色」这一档
 * 画成空，两道都堵上「留个空壳」的可能。
 *
 * <p><b>API 19 兼容</b>：圆弧走 {@code drawArc(RectF, …)} 这个 API 1 就有的重载，
 * 不用 float 版（那个是 API 21，API 19 的 Dalvik 会 {@code NoSuchMethodError}，
 * 见 {@code 仓库校验闸门} 的登记事故）。
 */
public final class TrafficLightRing extends View {

    /** 进度弧的起始角：12 点方向。 */
    private static final float START_ANGLE = -90f;
    private static final int FULL_SWEEP = 360;
    /** 底环线宽占比（相对半径），0.12 在任何一档尺寸下都看得见、也不吃掉圆心。 */
    private static final float STROKE_RATIO = 0.12f;
    /** 圆心实心圆的半径占比（相对半径）：留够两位读秒数的宽度。 */
    private static final float LAMP_RATIO = 0.74f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 复用同一个矩形，draw 里不 new（老车机上每帧 new 一个 RectF 会掉帧）。 */
    private final RectF arcBounds = new RectF();

    private TrafficLight.Lamp lamp = TrafficLight.Lamp.UNKNOWN;
    private int progress = 0;

    public TrafficLightRing(Context context) {
        this(context, null);
    }

    public TrafficLightRing(Context context, AttributeSet attrs) {
        super(context, attrs);
        initPaints();
    }

    private void initPaints() {
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(getResources().getColor(R.color.sg_status_offline));
        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        lampPaint.setStyle(Paint.Style.FILL);
    }

    /**
     * 换一版灯态。
     *
     * @param newLamp  灯色；null 按 UNKNOWN（不画）
     * @param newProgress 圆环进度 0~100
     */
    void setState(TrafficLight.Lamp newLamp, int newProgress) {
        this.lamp = newLamp == null ? TrafficLight.Lamp.UNKNOWN : newLamp;
        this.progress = Math.max(0, Math.min(100, newProgress));
        int color = colorOf(lamp);
        progressPaint.setColor(color);
        lampPaint.setColor(color);
        invalidate();
    }

    /** 灯色 → 既有状态色令牌（红 / 绿 / 黄各一支，没有第四支）。 */
    private static int colorResOf(TrafficLight.Lamp lamp) {
        switch (lamp) {
            case RED:
                return R.color.sg_status_danger;
            case GREEN:
                return R.color.sg_status_ok;
            case YELLOW:
                return R.color.sg_status_warn;
            default:
                return R.color.sg_status_offline;
        }
    }

    private int colorOf(TrafficLight.Lamp value) {
        return getResources().getColor(colorResOf(value));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (lamp == TrafficLight.Lamp.UNKNOWN) {
            return;
        }
        float radius = Math.min(getWidth(), getHeight()) / 2f;
        if (radius <= 0f) {
            return;
        }
        float stroke = radius * STROKE_RATIO;
        trackPaint.setStrokeWidth(stroke);
        progressPaint.setStrokeWidth(stroke);
        float arcRadius = radius - stroke / 2f;
        arcBounds.set(radius - arcRadius, radius - arcRadius, radius + arcRadius, radius + arcRadius);
        canvas.drawArc(arcBounds, 0f, FULL_SWEEP, false, trackPaint);
        drawProgress(canvas);
        canvas.drawCircle(radius, radius, radius * LAMP_RATIO, lampPaint);
    }

    private void drawProgress(Canvas canvas) {
        if (progress <= 0) {
            return;
        }
        float sweep = FULL_SWEEP * progress / 100f;
        canvas.drawArc(arcBounds, START_ANGLE, sweep, false, progressPaint);
    }
}
