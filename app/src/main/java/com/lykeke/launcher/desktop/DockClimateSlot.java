package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.HvacBarManager;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.Locale;

/**
 *
 * <p><b>复用既有读数来源，不另起一份</b>：温度文本走 {@link DockClimateCell#valueText(int, ClimateState)}，
 * 与底栏两个空调组合格是<b>同一行代码</b>。本工程曾经因为「温度格式化写了两份」出现过
 * 底栏显示 22.5°、面板显示 22.4° 的口径分叉，所以这里一律转发、不自己 {@code String.format}。
 *
 * <p><b>拿不到读数时显示占位「--」</b>：{@code bind()} 之前、模型缺失、
 * 或能力门判定本机不支持空调时，一律画 {@code --} 并把文字压暗。
 * <b>不写「0.0°」</b>——那看着像真读数，比不显示更误导。本槽也<b>绝不抛异常</b>：
 * 模型是只读快照，读它不会失败；缺件时走 {@code null} 分支。
 *
 * <p><b>点它是入口</b>：与两个组合格一样，点一下 / 按确认键打开空调横向快控条
 * {@link HvacBarManager#toggle(Context)}。本类<b>不写模型</b>，写入口只有快控条一处。
 *
 * <p><b>无触摸屏</b>：本槽可获焦，方向键在底栏里逐格走，确认键等同点击。
 *
 * <p>本类只依赖 {@code R}、{@code android.*} 与 climate 包里的只读契约，
 * 不 import domain / data / net。
 */
public class DockClimateSlot extends LinearLayout {

    /** 无数据时的占位数值，与 {@link DockClimateCell} 同一串。 */
    static final String PLACEHOLDER = "--";

    private final TextView valueView;

    private IClimateModel model;
    private IHvacController controller;
    private boolean usable;

    /**
     * SmartBar 档的字色（柔和玻璃 主 / 弱两档）与开关。
     *
     * <p><b>为什么留两套色档</b>：既有 Dock 色档是给「深色胶囊底」配的；SmartBar 的底
     * 是磨砂玻璃，两套色的亮度档不同。
     */
    private int flyPrimary;
    private int flyMuted;
    private boolean flyLook;

    /** 当前显示的数值文本。 */
    private String valueText = PLACEHOLDER;

    public DockClimateSlot(Context context) {
        this(context, null);
    }

    public DockClimateSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        // 透明：Dock 胶囊底已承担背景；Color.TRANSPARENT 是平台常量，不单立色板令牌
        setBackgroundColor(android.graphics.Color.TRANSPARENT);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        valueView = new TextView(context);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_number_main));
        valueView.setSingleLine(true);
        // 槽位一窄就把「22.5°」变成「22....」（实拍 .gbtmp/temp.png），
        // 车外温度直接读不出来。这里改成：单行、不省略；宽度由 wrap_content 保证
        // （见 DockQuickSlotRow#slotParams），真放不下时宁可画出去也不出乱码。
        valueView.setEllipsize(null);
        valueView.setGravity(Gravity.CENTER);
        addView(valueView);
        render();
    }

    // ---------------- 绑定（只读快照，不写模型） ----------------

    /**
     * 绑定数据源与能力出口。可重复调用；任一为 null 表示没有数据源（显示占位并压暗）。
     *
     * @param model      空调状态机，只读快照
     * @param controller 空调同步框架，只用于问能力分档；为 null 视为不可用
     */
    public void bind(IClimateModel model, IHvacController controller) {
        this.model = model;
        this.controller = controller;
        this.usable = model != null && controller != null
                && controller.getTier() != IHvacController.TIER_UNSUPPORTED;
        render();
    }

    /** 模型变更后刷新数值；由宿主在收到空调状态回调时调用。 */
    public void refresh() {
        render();
    }

    /** 当前显示的数值文本（无数据时为 {@code --}）；单测与装机核对用。 */
    public String valueText() {
        return valueText;
    }

    /**
     * 算这一格该显示的文本。纯函数，可单测。
     *
     * <p>与 {@link DockClimateCell#valueText(int, ClimateState)} 同一份实现：
     * 只是把「哪种格」写死成主驾温度，避免调用方还得知道 kind 常量。
     *
     * @param state  空调快照，可为 null
     * @param usable 能力门是否放行（不放行一律占位，哪怕快照里有数）
     */
    static String textOf(ClimateState state, boolean usable) {
        return usable ? DockClimateCell.valueText(DockClimateCell.KIND_TEMP_DRIVER, state)
                : PLACEHOLDER;
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            openPanel();
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            openPanel();
            return true;
        }
        // 方向键交还父容器：底栏焦点遍历由系统做，本槽不自己算邻居
        return super.onKeyDown(keyCode, event);
    }

    /** 打开空调横向快控条：改档位、开关都在那一排大图标里，本槽只做入口。 */
    private void openPanel() {
        if (getContext() != null) {
            HvacBarManager.toggle(getContext());
        }
    }

    // ---------------- 渲染 ----------------

    /**
     *
     * @param primary  主文字色
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        this.flyPrimary = primary;
        this.flyMuted = muted;
        this.flyLook = true;
        render();
    }

    /** 单帧渲染：数值、配色与可读名一起刷。 */
    private void render() {
        ClimateState state = model == null ? null : model.getState();
        String next = textOf(state, usable);
        valueView.setText(next);
        valueView.setTextColor(colorOf(usable && state != null));
        // 界面只画数值，读屏要读全：「主驾温度 24.5°」；不可用时说清是读数没拿到
        setContentDescription(usable && state != null
                ? getContext().getString(R.string.dock_slot_climate_spoken, next)
                : getContext().getString(R.string.dock_slot_climate_unavailable));
        valueText = next;
    }

    /**
     * 取某态的字色：SmartBar 档走 柔和玻璃 三档，其余走既有 Dock 色档。
     *
     * @param active true 表示「有读数」，走主文字档
     */
    private int colorOf(boolean active) {
        if (flyLook) {
            return active ? flyPrimary : flyMuted;
        }
        return ContextCompat.getColor(getContext(), active
                ? R.color.dock_icon_primary : R.color.dock_text_tertiary);
    }
}
