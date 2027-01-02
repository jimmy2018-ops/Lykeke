package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 壁纸胎压卡小车视图：只做尺寸内接、昼/夜与四轮胎分级状态转发，几何与配色统一委托
 * {@link LynkCarPainter}（与「三带新能源」仪表右胎压区共用同一份画笔，像素逐点一致）。
 *
 * <p>公开 API 保持不变：构造器（Context 单参 / Context + AttributeSet 双参）、
 * {@link #setNight(boolean)}、{@link #setWheelStatuses(int, int, int, int)}；参数顺序
 * 0=FL、1=FR、2=RL、3=RR 与原实现一致。
 */
public class LynkTireCarView extends View {

    private static final float CAR_ASPECT = 1.95f;

    private final RectF carBox = new RectF();

    private final int[] wheelStatuses = new int[]{
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE
    };

    private boolean night;
    private float density = 1f;
    private final LynkCarPainter painter;

    public LynkTireCarView(Context context) {
        this(context, null);
    }

    public LynkTireCarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        if (context != null && context.getResources() != null) {
            density = context.getResources().getDisplayMetrics().density;
        }
        painter = new LynkCarPainter(context != null ? context.getResources() : null, density);
    }

    public void setNight(boolean night) {
        if (this.night == night) {
            return;
        }
        this.night = night;
        refreshThemePaints();
        invalidate();
    }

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
        painter.refreshThemePaints(night);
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

        painter.draw(canvas, carBox, night, wheelStatuses);
    }
}
