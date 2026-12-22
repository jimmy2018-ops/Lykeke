package com.lykeke.launcher.climate;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.TextSizes;

/**
 * 圆形温度旋钮（ui 层自绘控件）。
 *
 * <p>外圈刻度 16 ~ 30，中心大字显示温度，下方「主驾 / 副驾」标签。
 * 交互支持左右半圆点按调温与上下方向键调温：
 * API 19 车机有无触摸屏两种形态，方控遍历时靠方向键即可操作。
 *
 * <p>本类只负责绘制与事件上报，不持有任何模型实例，
 * 也绝不碰 SharedPreferences —— 状态由上层接到 {@link #setOnTempChangeListener} 后
 * 自行交给 domain 层处理。
 */
public class TempDialView extends View {

    /** 外圈刻度下限（摄氏度）。 */
    public static final float TICK_MIN = ClimateState.TEMP_MIN;
    /** 外圈刻度上限（摄氏度）。 */
    public static final float TICK_MAX = ClimateState.TEMP_MAX;

    /** 主驾标签。 */
    public static final int LABEL_DRIVER = 0;
    /** 副驾标签。 */
    public static final int LABEL_PASSENGER = 1;

    private static final int SWEEP_START_DEG = 135;
    private static final int SWEEP_TOTAL_DEG = 270;
    /** 旋钮外圈轨道：未点亮态的深灰蓝（与风量条、座椅档位条共用同一令牌）。 */
    private static final int COLOR_TRACK_RES = R.color.climate_level_off;
    /** 未激活刻度线：比轨道再亮一档。 */
    private static final int COLOR_TICK_RES = R.color.dial_tick;
    /** 已激活刻度线：强调绿（复用既有色板令牌）。 */
    private static final int COLOR_TICK_ACTIVE_RES = R.color.accent;
    /** 中心大字：深底浅字的主文字档。 */
    private static final int COLOR_TEXT_RES = R.color.fg;
    /** 下方「主驾 / 副驾」标签与禁用态大字：弱文字档。 */
    private static final int COLOR_LABEL_RES = R.color.muted_fg;

    /** 圆弧绘制矩形；onDraw 每帧复用同一实例，避免绘制中分配对象（老车机性能敏感）。 */
    private final RectF arcRect = new RectF();
    private final RectF pillRect = new RectF();

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdropEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float tempC = 22.0f;
    private int label = LABEL_DRIVER;
    private boolean enabled = true;
    private int labelColor;
    private boolean localTextBackdrop;
    private OnTempChangeListener listener;

    /** 调温回调；由上层接到 domain 层。 */
    public interface OnTempChangeListener {
        /**
         * @param newTemp 目标温度（摄氏度，已由上层钳制与吸附）
         * @param source  来源：0 点按 / 1 点按左半圆 / 2 点按右半圆 / 3 方向键上 / 4 方向键下（对应 SOURCE_* 常量）
         */
        void onTempChange(float newTemp, int source);
    }

    public TempDialView(Context context) {
        super(context);
        init();
    }

    public TempDialView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TempDialView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setFocusable(true);
        setFocusableInTouchMode(true);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setColor(color(COLOR_TEXT_RES));
        textPaint.setTextAlign(Paint.Align.CENTER);
        labelColor = color(COLOR_LABEL_RES);
        labelPaint.setColor(labelColor);
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    /** 资源 id → ARGB：绘制路径上不再出现裸色值字面量。 */
    private int color(int colorRes) {
        return getResources().getColor(colorRes);
    }

    /** 设置当前温度，只影响绘制。 */
    public void setTempC(float c) {
        float next = ClimateState.clampTemp(c);
        if (next != tempC) {
            tempC = next;
            invalidate();
        }
    }

    /** 当前显示温度。 */
    public float getTempC() {
        return tempC;
    }

    /** 设置标签：{@link #LABEL_DRIVER} 或 {@link #LABEL_PASSENGER}。 */
    public void setLabel(int labelType) {
        int next = labelType == LABEL_PASSENGER ? LABEL_PASSENGER : LABEL_DRIVER;
        if (next != label) {
            label = next;
            invalidate();
        }
    }

    public int getLabel() {
        return label;
    }

    public void setOnTempChangeListener(OnTempChangeListener l) {
        this.listener = l;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = Math.min(w, h) / 2f - arcPaint.getStrokeWidth();
        drawTrack(canvas, cx, cy, radius);
        drawTicks(canvas, cx, cy, radius);
        drawCenterText(canvas, cx, cy, radius);
        drawLabelText(canvas, cx, cy, radius);
    }

    private void drawTrack(Canvas canvas, float cx, float cy, float radius) {
        float stroke = Math.max(6f, radius * 0.09f);
        arcPaint.setStrokeWidth(stroke);
        arcPaint.setColor(color(COLOR_TRACK_RES));
        // RectF 重载：API 1 起提供，minSdk 19 可用（8 参数 float 重载为 API 21+，会崩）
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawArc(arcRect, SWEEP_START_DEG, SWEEP_TOTAL_DEG, false, arcPaint);
    }

    /** 画 16~30 共 15 根刻度，当前温度之前的刻度高亮。 */
    private void drawTicks(Canvas canvas, float cx, float cy, float radius) {
        float stroke = Math.max(2f, radius * 0.04f);
        float inner = radius - Math.max(6f, radius * 0.09f);
        float outer = inner - stroke * 3f;
        int count = (int) ((TICK_MAX - TICK_MIN) / ClimateState.TEMP_STEP) + 1;
        int activeColor = color(COLOR_TICK_ACTIVE_RES);
        int idleColor = color(COLOR_TICK_RES);
        for (int i = 0; i < count; i++) {
            float value = TICK_MIN + i * ClimateState.TEMP_STEP;
            float angle = angleOf(value);
            float rad = (float) Math.toRadians(angle);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean active = value <= tempC + 0.001f && enabled;
            tickPaint.setStrokeWidth(stroke);
            tickPaint.setColor(active ? activeColor : idleColor);
            canvas.drawLine(cx + cos * inner, cy + sin * inner,
                    cx + cos * outer, cy + sin * outer, tickPaint);
        }
    }

    /** 温度值 → 圆弧角度；16 度在起点，30 度在终点。 */
    private static float angleOf(float value) {
        float ratio = (value - TICK_MIN) / (TICK_MAX - TICK_MIN);
        return SWEEP_START_DEG + ratio * SWEEP_TOTAL_DEG;
    }

    private void drawCenterText(Canvas canvas, float cx, float cy, float radius) {
        textPaint.setTextSize(TextSizes.byExtent(getContext(), radius, CENTER_RADIUS_RATIO));
        String text = formatTemp(tempC);
        float baseline = cy + textPaint.getTextSize() * 0.34f;
        if (localTextBackdrop) {
            drawPillBehind(canvas, text, cx, baseline, textPaint);
            textPaint.setColor(enabled
                    ? LocalTextBackdrop.primaryInk(getContext())
                    : LocalTextBackdrop.mutedInk(getContext()));
        } else if (!enabled) {
            textPaint.setColor(labelColor);
        }
        canvas.drawText(text, cx, baseline, textPaint);
    }

    private void drawLabelText(Canvas canvas, float cx, float cy, float radius) {
        labelPaint.setTextSize(TextSizes.byExtent(getContext(), radius, LABEL_RADIUS_RATIO));
        String text = labelText();
        float baseline = cy + radius * 0.72f;
        if (localTextBackdrop) {
            drawPillBehind(canvas, text, cx, baseline, labelPaint);
            labelPaint.setColor(LocalTextBackdrop.mutedInk(getContext()));
        }
        canvas.drawText(text, cx, baseline, labelPaint);
    }

    private void drawPillBehind(Canvas canvas, String text, float cx, float baseline, Paint paint) {
        float textW = paint.measureText(text);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float padX = Math.max(8f, getResources().getDimension(R.dimen.card_spacing));
        float padY = Math.max(3f, padX * 0.35f);
        float halfW = textW / 2f + padX;
        float top = Math.max(1f, baseline + fm.ascent - padY);
        float bottom = Math.min(getHeight() - 1f, baseline + fm.descent + padY);
        pillRect.set(Math.max(1f, cx - halfW), top,
                Math.min(getWidth() - 1f, cx + halfW), bottom);
        backdropPaint.setColor(LocalTextBackdrop.backdropColor(getContext()));
        backdropEdgePaint.setColor(LocalTextBackdrop.backdropEdgeColor(getResources()));
        float r = getResources().getDimension(R.dimen.card_spacing);
        float edgeW = Math.max(1f, getResources().getDimension(R.dimen.glass_edge_width));
        LocalTextBackdrop.drawCanvasPill(canvas, pillRect, r, edgeW, backdropPaint, backdropEdgePaint);
    }

    /**
     *
     * <p>原来写 {@code Math.max(24f, radius * 0.42f)}——24f 是<b>像素</b>的下限。
     * 主驾 / 副驾两个旋钮在面板里的尺寸不一样，小那个会撞到 24px 下限；
     * 320dpi 上 24px 只有 12sp，温度大字因此比旁边的标签还小。
     * 现在下限按 sp 由 {@link TextSizes} 统一给。
     */
    private static final float CENTER_RADIUS_RATIO = 0.42f;

    /** 主驾 / 副驾标签的基准字号：占半径的 16%（下限同理由库统一）。 */
    private static final float LABEL_RADIUS_RATIO = 0.16f;

    private String labelText() {
        return label == LABEL_PASSENGER ? "副驾" : "主驾";
    }

    /** 保留一位小数，整数温度不带小数点。 */
    private static String formatTemp(float c) {
        int rounded = Math.round(c * 10f);
        if (rounded % 10 == 0) {
            return String.valueOf(rounded / 10);
        }
        return String.valueOf(rounded / 10f);
    }

    @Override
    public boolean performClick() {
        boolean handled = super.performClick();
        if (listener != null) {
            listener.onTempChange(tempC, SOURCE_TAP);
        }
        return handled;
    }

    /**
     *
     * <p><b>原来错在哪</b>：只判左右半圆——点左半降温一档、点右半升温一档。
     * 用户在环上点 26° 那根刻度，期望直接到 26°，实际只是从当前温度挪了半度，
     * 于是「没办法触摸点击正确参数」。现在按<b>触点相对圆心的角度</b>换算成温度，
     * 换算规则在 {@link ClimateHitMath#tempAt} 一处。
     *
     * <p><b>按下即生效</b>（{@code ACTION_DOWN}）而不是抬手：车机上手指一按就想看到数字变，
     * 等抬手才响应会让人觉得「按了没反应」。{@code ACTION_MOVE} 继续跟手滑动调温——
     * 点选与拖动两件事因此共用同一条通路，不需要两套手势。
     *
     * <p><b>环外 / 环内都认</b>：用户手指略偏出圆环是常态，按角度算比直接忽略更符合预期。
     */
    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if (!enabled) {
            return false;
        }
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                requestFocus();          // 触摸也算选中：焦点跟着手指，方控接得上
                applyTouchTemp(event.getX(), event.getY());
                return true;
            case android.view.MotionEvent.ACTION_MOVE:
                applyTouchTemp(event.getX(), event.getY());
                return true;
            case android.view.MotionEvent.ACTION_UP:
                applyTouchTemp(event.getX(), event.getY());
                performClick();
                return true;
            default:
                return true;
        }
    }

    /**
     * 把触点换算成温度并回调。
     *
     * <p>数值没变就不回调——手指在同一处小幅抖动不该反复写空调指令。
     */
    private void applyTouchTemp(float x, float y) {
        float next = ClimateHitMath.tempAt(x, y, getWidth() / 2f, getHeight() / 2f,
                SWEEP_START_DEG, SWEEP_TOTAL_DEG, TICK_MIN, TICK_MAX, ClimateState.TEMP_STEP);
        if (Math.abs(next - tempC) < 0.001f) {
            return;
        }
        int source = next > tempC ? SOURCE_TAP_RIGHT : SOURCE_TAP_LEFT;
        tempC = next;                    // 先落地再回调：回调方可能立刻回读 getTempC()
        invalidate();
        if (listener != null) {
            listener.onTempChange(next, source);
        }
    }

    /**
     * 左右方向键调温（方控遍历场景）。
     *
     * 焦点进了主驾旋钮就再也出不去——因为本控件把 {@code DPAD_UP/DOWN} 吃掉去改温度，
     * {@code onKeyDown} 返回 true，{@code ViewRootImpl} 就拿不到机会做 {@code focusSearch}。
     * 空调面板是<b>上下排布</b>的一整列（旋钮行 / 功能键行 / 吹风行 / 座椅行），
     * 上下必须留给「换控件」，值变更改用左右——这也正是同页 {@link FanLevelView}
     * 与 {@link SeatLevelView} 早就采用的键位，三个自绘控件从此同一条规矩：
     * <b>左右调值、上下换控件</b>。
     *
     * <p>上下键一律交回 {@code super}（即返回 false），焦点链条才走得动。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!enabled) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                step(1, SOURCE_KEY_UP);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                step(-1, SOURCE_KEY_DOWN);
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    /** 步进一档并回调；温度由上层钳制与吸附，这里只做加减。 */
    private void step(int dir, int source) {
        float next = tempC + dir * ClimateState.TEMP_STEP;
        if (listener != null) {
            listener.onTempChange(next, source);
        }
        setTempC(next);
    }

    /** 关闭时置灰，不接受调温。 */
    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        super.setEnabled(enabled);
        invalidate();
    }

    /** 点按来源常量。 */
    public static final int SOURCE_TAP = 0;
    /** 点按左半圆。 */
    public static final int SOURCE_TAP_LEFT = 1;
    /** 点按右半圆。 */
    public static final int SOURCE_TAP_RIGHT = 2;
    public static final int SOURCE_KEY_UP = 3;
    public static final int SOURCE_KEY_DOWN = 4;

    /** 主副驾标签文字色，便于上层日夜模式统一切换。 */
    public void setLabelColor(int color) {
        labelColor = color;
        labelPaint.setColor(color);
        invalidate();
    }

    /** 中心文字色，便于上层日夜模式统一切换。 */
    public void setTextColor(int color) {
        textPaint.setColor(color);
        invalidate();
    }

    /** 刻度高亮色，便于上层日夜模式统一切换。 */
    public void setAccentColor(int color) {
        tickPaint.setColor(color);
        invalidate();
    }

    public void setLocalTextBackdrop(boolean enabled) {
        if (this.localTextBackdrop != enabled) {
            this.localTextBackdrop = enabled;
            invalidate();
        }
    }

}
