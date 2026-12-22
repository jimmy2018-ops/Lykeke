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
 * 座椅档位条（ui 层自绘控件）。
 *
 * <p>三段式方块，段数 = 档位（0 ~ 3）。0 档全灰，1 ~ 3 档从左到右依次点亮，
 * 控件种类是「档位条」，配色、尺寸全部本工程自绘。
 *
 * <p>只负责绘制与方向键步进，不持有模型、不碰 SharedPreferences。
 */
public class SeatLevelView extends View {

    /** 档位上限。 */
    public static final int MAX_LEVEL = ClimateState.SEAT_LEVEL_MAX;
    /** 段数（与档位上限一致）。 */
    public static final int SEGMENT_COUNT = MAX_LEVEL;

    /** 未点亮段底色（与风量条、温度旋钮轨道共用同一令牌）。 */
    private static final int COLOR_OFF_RES = R.color.climate_level_off;
    /** 加热模式点亮色：琥珀警示档（复用既有色板令牌）。 */
    private static final int COLOR_ON_HEAT_RES = R.color.warn;
    /** 档位文字：深底浅字的主文字档。 */
    private static final int COLOR_TEXT_RES = R.color.fg;
    /** 顶部标签「加热 / 通风 N」：弱文字档。 */
    private static final int COLOR_LABEL_RES = R.color.muted_fg;

    /** 加热模式：暖色。 */
    public static final int MODE_HEAT = 0;
    /** 通风模式：冷色。 */
    public static final int MODE_VENT = 1;

    /** 通风模式点亮色：冷色，与加热的琥珀成一对；独立成令牌，改焦点环不该连带改它。 */
    private static final int COLOR_ON_VENT_RES = R.color.seat_vent_on;

    private final Paint blockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();

    private int level;
    private int mode = MODE_HEAT;
    private boolean enabled = true;
    private boolean localTextBackdrop;
    private OnSeatLevelChangeListener listener;

    /** 档位变化回调；由上层转到 domain 层。 */
    public interface OnSeatLevelChangeListener {
        /** @param newLevel 目标档位 0 ~ 3 */
        void onSeatLevelChange(int newLevel);
    }

    public SeatLevelView(Context context) {
        super(context);
        init();
    }

    public SeatLevelView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SeatLevelView(Context context, AttributeSet attrs, int defStyleAttr) {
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
        int clamped = ClimateState.clampSeatLevel(newLevel);
        if (clamped != level) {
            level = clamped;
            invalidate();
        }
    }

    public int getLevel() {
        return level;
    }

    /** 设置模式：{@link #MODE_HEAT} 或 {@link #MODE_VENT}。 */
    public void setMode(int newMode) {
        int next = newMode == MODE_VENT ? MODE_VENT : MODE_HEAT;
        if (next != mode) {
            mode = next;
            invalidate();
        }
    }

    public int getMode() {
        return mode;
    }

    public void setOnSeatLevelChangeListener(OnSeatLevelChangeListener l) {
        this.listener = l;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float labelHeight = labelHeightPx();
        float labelBottom = drawLabel(canvas, w, labelHeight);
        drawSegments(canvas, w, h, labelBottom);
    }

    /**
     * 标签行高度 / 字号（px）。
     *
     * 320dpi 上只有 5.5sp——这个标签和风量标签一样在面板里最矮的一档，
     * 撞到下限就小到读不出。下限改由 {@link TextSizes} 按 sp 统一给，比例仍是 0.16。
     */
    private float labelHeightPx() {
        float byRatio = TextSizes.byExtent(getContext(), getHeight(), LABEL_HEIGHT_RATIO);
        float cap = getHeight() * MAX_LABEL_HEIGHT_RATIO;
        return cap > 0f ? Math.min(byRatio, cap) : byRatio;
    }

    /** 标签字号占控件高的比例。 */
    private static final float LABEL_HEIGHT_RATIO = 0.16f;

    /** 标签行最多吃掉多少控件高（留够下面三段方块）。 */
    private static final float MAX_LABEL_HEIGHT_RATIO = 0.4f;

    /** 顶部标签：加热 / 通风 + 区域名。 */
    private float drawLabel(Canvas canvas, float w, float labelHeight) {
        labelPaint.setTextSize(labelHeight);
        String text = labelText();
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

    private String labelText() {
        String kind = mode == MODE_VENT ? "通风" : "加热";
        return kind + " " + level;
    }

    /** 三段等宽方块，段间距固定 4dp。 */
    private void drawSegments(Canvas canvas, float w, float h, float labelHeight) {
        float top = labelHeight + 6f;
        float bottom = h - 4f;
        float gap = 4f;
        float total = w - SEGMENT_INSET_PX * 2f;
        float segW = (total - gap * (SEGMENT_COUNT - 1)) / SEGMENT_COUNT;
        if (segW <= 0f || bottom <= top) {
            return;
        }
        int onColor = onColor();
        int offColor = color(COLOR_OFF_RES);
        float x = SEGMENT_INSET_PX;
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            boolean on = enabled && i < level;
            blockPaint.setColor(on ? onColor : offColor);
            canvas.drawRect(x, top, x + segW, bottom, blockPaint);
            x += segW + gap;
        }
    }

    private int onColor() {
        return color(mode == MODE_VENT ? COLOR_ON_VENT_RES : COLOR_ON_HEAT_RES);
    }

    /** 段区左右留白（px）：与 {@link #drawSegments} 的 {@code x = 8f} 同一份数字。 */
    private static final float SEGMENT_INSET_PX = 8f;

    /**
     *
     * <p><b>原来错在哪</b>：只判左右半块——点左半减一档、点右半加一档。
     * 三段式控件上「点第三段」本该直接到 3 档，实际只到当前档 +1。
     * 现在按触点的<b>横坐标</b>直接算落第几段，换算规则在
     * {@link ClimateHitMath#levelAt} 一处（与风量条同一份）。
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
        float clamped = x < 0f ? 0f : Math.min(x, getWidth());
        // 段号 → 档位：第 1 段是 1 档（1..3），0 档（关闭）仍由方向键左键回到
        int next = ClimateHitMath.levelAt(clamped - SEGMENT_INSET_PX,
                Math.round(getWidth() - SEGMENT_INSET_PX * 2f),
                SEGMENT_COUNT, ClimateState.SEAT_LEVEL_MIN + 1, MAX_LEVEL);
        if (next == level) {
            return;
        }
        level = next;                    // 先落地再回调：回调方可能立刻回读 getLevel()
        invalidate();
        if (listener != null) {
            listener.onSeatLevelChange(next);
        }
    }

    /** 左右方向键步进（方控遍历场景）。 */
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
            listener.onSeatLevelChange(next);
        }
        setLevel(next);
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        super.setEnabled(enabled);
        invalidate();
    }

    /** 点亮色，便于上层日夜模式统一切换。 */
    public void setOnColor(int color) {
        blockPaint.setColor(color);
        invalidate();
    }

    /** 段文字色，便于上层日夜模式统一切换。 */
    public void setTextColor(int color) {
        textPaint.setColor(color);
        invalidate();
    }

    /** 标签色，便于上层日夜模式统一切换。 */
    public void setLabelColor(int color) {
        labelPaint.setColor(color);
        invalidate();
    }

    public void setLocalTextBackdrop(boolean enabled) {
        if (this.localTextBackdrop != enabled) {
            this.localTextBackdrop = enabled;
            invalidate();
        }
    }
}
