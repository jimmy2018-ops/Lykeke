package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.HvacBarMath;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * <p><b>数据源与底栏风量组合格是同一份</b>：读数文本走
 * {@link DockClimateCell#valueText(int, ClimateState)} 的 {@code KIND_FAN} 分支，
 * 档位写入走 {@link IHvacController#setFanSpeed(int)}——两者读的是同一台
 * {@link IClimateModel}、写的是同一个控制器。<b>本类不持有监听器、不启动线程、不自己取数</b>；
 * 状态变化由宿主（{@link DockQuickSlotRow#refreshClimate()}）转发进来。
 *
 * <p><b>确认键 = 循环档位</b>：与底栏风量格「点一下 = 循环」同一语义，档位换算复用
 * {@link HvacBarMath#fanTarget(int, int)}，<b>不在这里再写一遍「到顶回零」</b>——
 * 两处各写一份，迟早出现「底栏能循环、槽位卡在 7 档」。
 *
 * <p><b>拿不到读数显示 {@code --}</b>：模型缺失、能力门判定本机不支持空调，或还没绑定时
 * 一律画占位并压暗文字。<b>不写「0」</b>——那看着像真读数，比不显示更误导。
 *
 * <p><b>无触摸屏</b>：本槽可获焦，方向键在底栏里逐格走，确认键循环档位。
 * 重排模式下确认键交给容器解释为「保存并退出」，本槽不改档。
 *
 * <p><b>零图片资源</b>：扇叶是几何路径，与底栏风量格共用 {@link DockGlyphs#buildFanBlades}。
 *
 * <p>本类只依赖 {@code R}、{@code android.*} 与 climate 包里的只读契约，
 * 不 import domain / data / net，不读存储。
 */
public class DockFanSlot extends View {

    /** 无数据时的占位文本，与 {@link DockClimateCell} 同一串。 */
    static final String PLACEHOLDER = "--";

    /** 扇叶图标边长占格高的比例（与空调组合格同一档）。 */
    private static final float ICON_RATIO = 0.36f;

    /** 图标中心距左边缘的比例（与 {@link DockClimateCell} 同一排布口径）。 */
    private static final float ICON_LEFT_RATIO = 0.24f;

    /** 数值区左边界距左边缘的比例。 */
    private static final float TEXT_LEFT_RATIO = 0.42f;

    /** 数值字号允许缩到的最小比例（再小就不像读数了）。 */
    private static final float MIN_VALUE_SCALE = 0.7f;

    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF box = new RectF();

    /** 数值字号：§9.1 的「数字主读数」档，不在本类写 px。 */
    private final float valueTextSize;

    /**
     * 四支颜色不是 final：SmartBar 外观要换一套（柔和玻璃 的主 / 弱 / 强调 / 焦点四档）。
     *
     * <p><b>为什么留两套色档</b>：既有 Dock 色档是给「深色胶囊底」配的；SmartBar 的底
     * 是磨砂玻璃，两套色的亮度档不同，走错一套就有一档读不出来。
     */
    private int colorPrimary;
    private int colorMuted;
    private int colorAccent;
    private int colorFocusBorder;
    private int colorSelectedBg;

    private IClimateModel model;
    private IHvacController controller;
    private boolean usable;
    private boolean reorderSelected;
    private boolean reorderMode;

    /** 当前显示的数值文本（{@link #textOf} 生成，本类不自己拼字符串）。 */
    private String valueText = PLACEHOLDER;

    public DockFanSlot(Context context) {
        this(context, null);
    }

    public DockFanSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        textPaint.setTextAlign(Paint.Align.LEFT);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        glyphPaint.setStrokeJoin(Paint.Join.ROUND);
        valueTextSize = getResources().getDimension(R.dimen.text_number_main);
        colorPrimary = ContextCompat.getColor(context, R.color.dock_icon_primary);
        colorMuted = ContextCompat.getColor(context, R.color.dock_text_tertiary);
        colorAccent = ContextCompat.getColor(context, R.color.dock_accent);
        colorFocusBorder = ContextCompat.getColor(context, R.color.focus_border);
        colorSelectedBg = DockCellChrome.selectedBgColor(getResources(), PageNightMode.mode());
        render();
    }

    // ---------------- 绑定（只读快照，写走 IHvacController） ----------------

    /**
     * 绑定数据源与能力出口。可重复调用；任一为 null 表示没有数据源（显示占位并压暗）。
     *
     * @param model      空调状态机，只读快照
     * @param controller 空调同步框架，只用于问能力分档与下发档位；为 null 视为不可用
     */
    void bind(IClimateModel model, IHvacController controller) {
        this.model = model;
        this.controller = controller;
        this.usable = model != null && controller != null
                && controller.getTier() != IHvacController.TIER_UNSUPPORTED;
        render();
    }

    /** 模型变更后刷新读数；由宿主在收到空调状态回调时调用。 */
    void refresh() {
        render();
    }

    /** 重排模式开关：只影响视觉与确认键去向，换位由容器处理。 */
    void setReorderMode(boolean mode) {
        this.reorderMode = mode;
    }

    /** 重排模式下的「当前选中」高亮；与焦点框是两个视觉层，可同时存在。 */
    void setReorderSelected(boolean selected) {
        if (reorderSelected != selected) {
            reorderSelected = selected;
            invalidate();
        }
    }

    /** 当前显示的数值文本（无数据时为 {@code --}）；单测与装机核对用。 */
    String valueText() {
        return valueText;
    }

    // ---------------- 静态口径（纯函数，可单测） ----------------

    /**
     * 算这一格该显示的文本。纯函数，可单测。
     *
     * <p>与底栏风量组合格 {@link DockClimateCell#valueText(int, ClimateState)} 同一份实现：
     * 只是把「哪种格」写死成风量，避免调用方还得知道 kind 常量。
     *
     * @param state  空调快照，可为 null
     * @param usable 能力门是否放行（不放行一律占位，哪怕快照里有数）
     */
    static String textOf(ClimateState state, boolean usable) {
        return usable ? DockClimateCell.valueText(DockClimateCell.KIND_FAN, state)
                : PLACEHOLDER;
    }

    /**
     * 确认键 / 点一下之后的目标档位。纯函数，可单测。
     *
     * <p><b>先钳制再循环</b>：{@link HvacBarMath#fanTarget(int, int)} 的循环口径是
     * 「{@code level >= FAN_MAX} 回零，否则 +1」——它假定入参本来就在
     * {@code [FAN_MIN, FAN_MAX]} 里。脏快照（越界值）直接喂进去会算出
     * <b>负数或 8 档</b>，再经 {@code setFanSpeed} 下发出去。因此入参先过
     * {@link ClimateState#clampFan(int)}，循环只在合法区间里发生。
     *
     * @param currentLevel 当前档位；越界值按契约区间钳制
     * @return 循环后的档位（到顶回零），换算复用 {@link HvacBarMath}
     */
    static int nextLevel(int currentLevel) {
        return HvacBarMath.fanTarget(HvacBarMath.OP_TAP,
                ClimateState.clampFan(currentLevel));
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP && !reorderMode) {
            cycleFan();
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            // 重排模式：确认键由容器统一解释为「保存并退出」，本槽不自行改档
            if (!reorderMode) {
                cycleFan();
            }
            return true;
        }
        // 方向键交还父容器：底栏焦点遍历由系统做，本槽不自己算邻居
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 循环一档风量。
     *
     * <p>没有可用写通路时<b>什么都不做</b>，也不假装成功：读数只在模型真改了之后才变，
     * 用户看到的就是「没反应」，与车上真实状态一致。
     */
    private void cycleFan() {
        if (!usable || controller == null || model == null) {
            return;
        }
        ClimateState state = model.getState();
        int current = state == null ? ClimateState.FAN_MIN : state.fanLevel;
        controller.setFanSpeed(nextLevel(current));
    }

    // ---------------- 渲染 ----------------

    /**
     *
     * @param primary 主文字色
     * @param muted   弱文字色
     * @param mode    日夜档（未判定按日间）
     */
    void setSoftGlassLook(int primary, int muted, int mode) {
        this.colorPrimary = primary;
        this.colorMuted = muted;
        this.colorAccent = SoftGlassCardLook.accentColor(getResources(), mode);
        this.colorFocusBorder = SoftGlassCardLook.focusColor(getResources(), mode);
        this.colorSelectedBg = DockCellChrome.selectedBgColor(getResources(), mode);
        render();
    }

    /** 单帧渲染：读数文本、配色与可读名一起刷。 */
    private void render() {
        ClimateState state = model == null ? null : model.getState();
        String next = textOf(state, usable);
        boolean active = usable && state != null;
        valueText = next;
        // 界面只画读数，读屏要读全：「风量 3 档」；不可用时说清是读数没拿到
        setContentDescription(active
                ? getContext().getString(R.string.dock_slot_fan_spoken, next)
                : getContext().getString(R.string.dock_slot_fan_unavailable));
        invalidate();
    }

    /**
     * 取某态的字色：SmartBar 档走 柔和玻璃 三档，其余走既有 Dock 色档。
     *
     * @param active true 表示「有读数」，走主文字档
     */
    private int colorOf(boolean active) {
        if (colorPrimary != 0 && colorMuted != 0) {
            return active ? colorPrimary : colorMuted;
        }
        return ContextCompat.getColor(getContext(), active
                ? R.color.dock_icon_primary : R.color.dock_text_tertiary);
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float inset = Math.min(w, h) * 0.06f;
        box.set(inset, inset, w - inset, h - inset);
        drawBackground(canvas);
        ClimateState state = model == null ? null : model.getState();
        boolean active = usable && state != null;
        drawGlyph(canvas, active);
        drawValue(canvas, active);
    }

    /** 底色与焦点描边：常态透明（Dock 壳已是玻璃），选中 / 获焦才画。 */
    private void drawBackground(Canvas canvas) {
        float radius = DockCellChrome.cornerRadius(box.width(), box.height());
        glyphPaint.setColor(reorderSelected ? colorSelectedBg : DockCellChrome.idleFillColor());
        glyphPaint.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(box, radius, radius, glyphPaint);
        if (!isFocused() && !reorderSelected) {
            return;
        }
        DockCellChrome.applyFocusRing(glyphPaint, getResources(),
                reorderSelected ? colorAccent : colorFocusBorder);
        canvas.drawRoundRect(box, radius, radius, glyphPaint);
    }

    private void drawGlyph(Canvas canvas, boolean active) {
        float size = Math.min(box.width(), box.height()) * ICON_RATIO;
        float cx = box.left + box.width() * ICON_LEFT_RATIO;
        float cy = box.centerY();
        glyphPaint.setColor(active ? colorAccent : colorMuted);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeWidth(Math.max(1.6f, size * 0.12f));
        glyphPath.reset();
        DockGlyphs.buildFanBlades(glyphPath, cx, cy, size / 2f);
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /** 数值：单行、垂直居中；格太窄时缩字号，不截断（理由见 {@link DockClimateCell}）。 */
    private void drawValue(Canvas canvas, boolean active) {
        textPaint.setColor(colorOf(active));
        textPaint.setTextSize(valueTextSize);
        float left = box.left + box.width() * TEXT_LEFT_RATIO;
        float avail = box.right - left;
        if (avail <= 0f) {
            return;
        }
        String text = valueText;
        float need = textPaint.measureText(text);
        if (need > avail) {
            textPaint.setTextSize(Math.max(valueTextSize * (avail / need),
                    valueTextSize * MIN_VALUE_SCALE));
        }
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = box.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, left, baseline, textPaint);
    }
}
