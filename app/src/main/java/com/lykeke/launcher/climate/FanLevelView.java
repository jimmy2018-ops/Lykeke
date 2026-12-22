package com.lykeke.launcher.climate;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.TextSizes;

/**
 * 风扇 7 档竖条（ui 层自绘控件）。
 *
 * <p>7 根等宽竖条，当前档位及以下高亮，0 档全灰（风量关闭）。
 * 支持左右方向键与左右半圆点按调档，覆盖无触摸屏车机场景。
 *
 * <p>只负责绘制与档位步进，不持有模型、不碰 SharedPreferences。
 */
public class FanLevelView extends View {

    /** 档位下限。 */
    public static final int LEVEL_MIN = ClimateState.FAN_MIN;
    /** 档位上限。 */
    public static final int LEVEL_MAX = ClimateState.FAN_MAX;
    /** 竖条数量。 */
    public static final int BAR_COUNT = LEVEL_MAX - LEVEL_MIN + 1;

    /** 未点亮竖条的底色（与座椅档位条、温度旋钮轨道共用同一令牌）。 */
    private static final int COLOR_OFF_RES = R.color.climate_level_off;
    /** 点亮竖条：强调绿（复用既有色板令牌）。 */
    private static final int COLOR_ON_RES = R.color.accent;
    /** 顶部标签「风量 N」：深底浅字里的弱文字档。 */
    private static final int COLOR_LABEL_RES = R.color.muted_fg;
    /** 竖条区文字：深底浅字的主文字档。 */
    private static final int COLOR_TEXT_RES = R.color.fg;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();

    private int level = ClimateState.FAN_MIN;
    private boolean enabled = true;
    private boolean localTextBackdrop;
    private OnFanLevelChangeListener listener;

    /** 档位变化回调；由上层转到 domain 层。 */
    public interface OnFanLevelChangeListener {
        /** @param newLevel 目标档位 0 ~ 7 */
        void onFanLevelChange(int newLevel);
    }

    public FanLevelView(Context context) {
        super(context);
        init();
    }

    public FanLevelView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public FanLevelView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setFocusable(true);
        setFocusableInTouchMode(true);
        textPaint.setColor(color(COLOR_TEXT_RES));
        textPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setColor(color(COLOR_LABEL_RES));
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    /** 资源 id → ARGB：绘制路径上不再出现裸色值字面量。 */
    private int color(int colorRes) {
        return getResources().getColor(colorRes);
    }

    /** 设置档位，越界钳制；只影响绘制。 */
    public void setLevel(int newLevel) {
        int clamped = ClimateState.clampFan(newLevel);
        if (clamped != level) {
            level = clamped;
            invalidate();
        }
    }

    public int getLevel() {
        return level;
    }

    public void setOnFanLevelChangeListener(OnFanLevelChangeListener l) {
        this.listener = l;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float labelHeight = labelHeightPx();
        float labelBottom = drawLabel(canvas, w, labelHeight);
        drawBars(canvas, w, h, labelBottom);
    }

    /**
     * 标签行的高度（px），同时也是标签字号。
     *
     * 11f 是<b>像素</b>——在 320dpi 屏上只有 5.5sp，这个标签正好是本面板里最矮的一档，
     * 矮下来就直接撞到那个下限，于是「风量 N」小到读不出。现在下限由
     * {@link TextSizes} 统一按 sp 给，比例仍是 0.15。
     *
     * <p>再夹一道「不超过视图高的 40%」：极端矮的控件上，10sp 会吃掉一大半高度、
     * 把七根竖条压没。夹的是排版安全，不是字号档。
     */
    private float labelHeightPx() {
        float byRatio = TextSizes.byExtent(getContext(), getHeight(), LABEL_HEIGHT_RATIO);
        float cap = getHeight() * MAX_LABEL_HEIGHT_RATIO;
        return cap > 0f ? Math.min(byRatio, cap) : byRatio;
    }

    /** 标签行高度占控件高的比例（排版意图，与字号比例是两件事）。 */
    private static final float MAX_LABEL_HEIGHT_RATIO = 0.4f;

    /** 标签字号占控件高的比例：标签本身就是这一行里唯一的字，比例即设计意图。 */
    private static final float LABEL_HEIGHT_RATIO = 0.15f;

    /** 顶部标签：风量 + 当前档位。 */
    private float drawLabel(Canvas canvas, float w, float labelHeight) {
        labelPaint.setTextSize(labelHeight);
        String text = "风量 " + level;
        if (!localTextBackdrop) {
            canvas.drawText(text, w / 2f, labelPaint.getTextSize(), labelPaint);
            return labelHeight;
        }
        Paint.FontMetrics fm = labelPaint.getFontMetrics();
        float padY = Math.max(2f, getResources().getDimension(R.dimen.card_spacing) * 0.25f);
        float padX = Math.max(6f, getResources().getDimension(R.dimen.card_spacing) * 0.75f);
        float edgeW = Math.max(1f, getResources().getDimension(R.dimen.glass_edge_width));
        float baseline = edgeW + padY - fm.ascent;
        float halfW = labelPaint.measureText(text) / 2f + padX;
        float bottom = Math.min(getHeight(), baseline + fm.descent + padY);
        pillRect.set(Math.max(edgeW, w / 2f - halfW), edgeW,
                Math.min(w - edgeW, w / 2f + halfW), bottom);
        backdropPaint.setColor(LocalTextBackdrop.backdropColor(getContext()));
        backdropEdgePaint.setColor(LocalTextBackdrop.backdropEdgeColor(getResources()));
        LocalTextBackdrop.drawCanvasPill(canvas, pillRect,
                getResources().getDimension(R.dimen.card_spacing), edgeW,
                backdropPaint, backdropEdgePaint);
        labelPaint.setColor(LocalTextBackdrop.primaryInk(getContext()));
        canvas.drawText(text, w / 2f, baseline, labelPaint);
        return bottom;
    }

    /** 竖条区左右留白（px）：与 {@link #drawBars} 的 {@code x = 8f} 同一份数字。 */
    private static final float BAR_INSET_PX = 8f;

    /** 7 根等宽竖条，从底部往上长；档位越高，点亮的条越多。 */
    private void drawBars(Canvas canvas, float w, float h, float labelHeight) {
        float top = labelHeight + 8f;
        float bottom = h - labelHeight - 8f;
        if (bottom <= top || w <= 0f) {
            return;
        }
        float gap = 4f;
        float barW = (w - BAR_INSET_PX * 2f - gap * (BAR_COUNT - 1)) / BAR_COUNT;
        if (barW <= 0f) {
            return;
        }
        int onColor = color(COLOR_ON_RES);
        int offColor = color(COLOR_OFF_RES);
        float x = BAR_INSET_PX;
        for (int i = 0; i < BAR_COUNT; i++) {
            boolean on = enabled && i < level;
            barPaint.setColor(on ? onColor : offColor);
            canvas.drawRect(x, top, x + barW, bottom, barPaint);
            x += barW + gap;
        }
    }

    /**
     *
     * <p><b>原来错在哪</b>：只判左右半块——点左半减一档、点右半加一档。
     * 用户想直接要 5 档，得点四下；点在 5 档那一格上反而只加到 4 档，
     * 这就是用户说的「没办法触摸点击正确参数」。现在按触点在竖条区的<b>横坐标</b>
     * 直接算落第几格，换算规则在 {@link ClimateHitMath#levelAt} 一处。
     *
     * <p><b>触摸范围与绘制范围对齐</b>：竖条区是 {@code [16, w-16)}（与
     * {@link #drawBars} 的 {@code x = 8f; barW = (w - 16 - gap*6)/7} 同一份算术），
     * 触点先减去这段左边距再分段，否则整段会向右偏半格。
     *
     * <p><b>热区下限</b>：控件本身只有 {@code hvac_fan_width} 宽，窄屏上可能不足 48dp。
     * 手指落在控件外一点仍按最近的一格算（{@link #clampToOwnWidth}），
     * 而不是让这次点击整个丢掉。
     */
    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if (!enabled) {
            return false;
        }
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                requestFocus();          // 触摸也算选中：焦点跟着手指，方控接得上
                applyTouchLevel(event.getX());
                return true;
            case android.view.MotionEvent.ACTION_MOVE:
                applyTouchLevel(event.getX());
                return true;
            case android.view.MotionEvent.ACTION_UP:
                applyTouchLevel(event.getX());
                performClick();
                return true;
            default:
                return true;
        }
    }

    /** 把触点换算成档位并回调；档位没变就不回调（避免抖动反复写空调指令）。 */
    private void applyTouchLevel(float x) {
        float left = BAR_INSET_PX;
        float width = getWidth() - BAR_INSET_PX * 2f;
        int next = ClimateHitMath.levelAt(clampToOwnWidth(x) - left, Math.round(width),
                BAR_COUNT, LEVEL_MIN, LEVEL_MAX);
        if (next == level) {
            return;
        }
        level = next;                    // 先落地再回调：回调方可能立刻回读 getLevel()
        invalidate();
        if (listener != null) {
            listener.onFanLevelChange(next);
        }
    }

    /** 触点夹进控件横向范围：用户点偏出去一点也算按到了最边上一格。 */
    private float clampToOwnWidth(float x) {
        if (x < 0f) {
            return 0f;
        }
        float max = getWidth();
        return x > max ? max : x;
    }

    /** 左右方向键调档（方控遍历场景）。 */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!enabled) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                step(1);
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    /** 步进一档并回调；档位由上层最终钳制。 */
    private void step(int dir) {
        int next = level + dir;
        if (listener != null) {
            listener.onFanLevelChange(next);
        }
        setLevel(next);
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        super.setEnabled(enabled);
        invalidate();
    }

    /** 高亮色，便于上层日夜模式统一切换。 */
    public void setOnColor(int color) {
        barPaint.setColor(color);
        invalidate();
    }

    /** 标签色，便于上层日夜模式统一切换。 */
    public void setLabelColor(int color) {
        labelPaint.setColor(color);
        invalidate();
    }

    /** 文字色，便于上层日夜模式统一切换。 */
    public void setTextColor(int color) {
        textPaint.setColor(color);
        invalidate();
    }

    public void setLocalTextBackdrop(boolean enabled) {
        if (this.localTextBackdrop != enabled) {
            this.localTextBackdrop = enabled;
            invalidate();
        }
    }
}
