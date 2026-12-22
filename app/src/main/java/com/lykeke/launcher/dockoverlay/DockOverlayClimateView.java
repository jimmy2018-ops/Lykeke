package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.IClimateModel;

import java.util.List;

/**
 * 悬浮 Dock 展开态里的「车控读数」段（UI 表现层）：主驾温度 / 风量 / 座椅加热，最多三格。
 *
 * <p><b>整段自带前置分隔线</b>：段与前一格之间的竖线长在本段里面，所以整段 {@code GONE} 时
 * 分隔线跟着一起消失，不会在应用槽位与时间之间留下两道挨着的竖线、也不会占位。
 *
 * <p><b>本类不自取模型</b>：{@link IClimateModel} 一律由宿主（{@code DockOverlayWindow}）
 * 经 {@link #bind(IClimateModel, Runnable)} 注入，注入 null 就是「没有数据源」。这样
 * 设置页预览那段同一个行视图不会自己去摸进程单例，也就能被单测与预览复用。
 *
 * <p><b>不显示假数据</b>：显示与否完全由 {@link DockOverlayClimateSpec#cells} 决定——
 * 演示态（没有真实信号源）、空调关着、快照为 null 都返回空表，本类只照做
 * {@code setVisibility(GONE)}，不写「--」、不留空壳。
 *
 * <p><b>监听注册 / 注销</b>：绑定模型时注册，视图离开窗口时注销；注册与否由
 * {@link #listening} 单独记账，重复调用幂等（与 {@code desktop/DockClimateCell}
 * 同一范式）。模型内部用 {@code CopyOnWriteArrayList} 挂监听，同一个监听器重复 add
 * 会在回调时被叫多次，所以幂等这件事必须在注册侧守住。
 *
 * <p><b>点击</b>：整段一个点击区（子格都是不可点的 {@link TextView}，事件自然冒到本类），
 * 点了就回调宿主的 {@link Runnable}，由宿主转既有的 {@code HvacPanelManager}。
 * 悬浮 Dock 窗口 {@code FLAG_NOT_FOCUSABLE}，所以本类不做焦点，只做触摸。
 */
class DockOverlayClimateView extends LinearLayout implements IClimateModel.ClimateListener {

    /** 三格文本；顺序与 {@link DockOverlayClimateSpec#cells} 一致。 */
    private final TextView[] cells = new TextView[DockOverlayClimateSpec.MAX_CELLS];

    private final View divider;

    private IClimateModel model;

    /** 当前档位；新建的格按它取色，与 {@link DockOverlayRow#applyNight(boolean)} 同一份。 */
    private boolean night = true;

    /** 监听是否已挂在当前模型上；注册 / 注销幂等的唯一依据。 */
    private boolean listening;

    DockOverlayClimateView(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(false);        // 悬浮窗本身不获焦，段内也不留吃按键的节点
        divider = DockOverlayRow.divider(context, night);
        addView(divider, DockOverlayRow.dividerParams(context));
        int gap = context.getResources().getDimensionPixelSize(R.dimen.nav_bar_slot_margin);
        for (int i = 0; i < cells.length; i++) {
            cells[i] = label(context);
            // 格间留距：三格紧挨着会连成「23.5°风 3座 2」一串，分不出是三个读数。
            // 间距取工程既有的插槽间距档，不新造 dimen。
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.rightMargin = gap;
            addView(cells[i], lp);
        }
        setVisibility(GONE);        // 绑定之前没有读数：整段不占位
    }

    /**
     * 按日夜档换掉三格文字与自带那条前置分隔线的颜色。
     *
     * <p><b>与整行同一档</b>：取色只看 {@link DockOverlayPalette#secondaryRes(boolean)} 与
     * 当初直接用了夜间令牌，白天压在近白的底上同样发虚——所以它必须跟着行一起换。
     *
     * <p><b>幂等、可反复调</b>：宿主每次挂窗 / 重画都会调一次。
     *
     * @param night true 换夜间令牌，false 换日间令牌
     */
    void applyNight(boolean night) {
        this.night = night;
        int secondary = getResources().getColor(DockOverlayPalette.secondaryRes(night));
        for (int i = 0; i < cells.length; i++) {
            cells[i].setTextColor(secondary);
        }
        divider.setBackgroundColor(getResources().getColor(DockOverlayPalette.dividerRes(night)));
    }

    /**
     * 注入模型与点击回调；可重复调用，换模型时先从旧模型摘掉监听。
     *
     * @param source     空调状态机，null 表示没有数据源（整段不显示）
     * @param onActivate 点击整段的回调，可为 null
     */
    void bind(IClimateModel source, final Runnable onActivate) {
        if (source != model) {
            unlisten();
            model = source;
        }
        setOnClickListener(onActivate == null ? null : new OnClickListener() {
            @Override
            public void onClick(View v) {
                onActivate.run();
            }
        });
        setClickable(onActivate != null);
        listen();
        render();
    }

    /** 摘掉监听；重复调用幂等。窗口摘掉 / 服务销毁时由宿主调用。 */
    void unbind() {
        unlisten();
    }

    @Override
    public void onClimateChanged(ClimateState state) {
        render(state);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        listen();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        unlisten();
    }

    // ---------------- 内部 ----------------

    /** 按当前模型重算一次：空表 → 整段 GONE，否则逐格刷文字。 */
    private void render() {
        render(model == null ? null : model.getState());
    }

    /**
     * 单帧渲染：显示哪几格、每格写什么，全由业务层 {@link DockOverlayClimateSpec} 决定。
     *
     * @param state 最新快照，可为 null
     */
    private void render(ClimateState state) {
        boolean demo = model == null || model.isDemoMode();
        List<DockOverlayClimateSpec.Cell> wanted = DockOverlayClimateSpec.cells(state, demo);
        if (wanted.isEmpty()) {
            setVisibility(GONE);    // 演示态 / 无数据：整段不占位，也不显示「--」
            for (int i = 0; i < cells.length; i++) {
                cells[i].setText("");
            }
            return;
        }
        for (int i = 0; i < cells.length; i++) {
            boolean has = i < wanted.size();
            cells[i].setText(has ? wanted.get(i).text : "");
            cells[i].setContentDescription(has ? wanted.get(i).spoken : null);
            cells[i].setVisibility(has ? VISIBLE : GONE);
        }
        setVisibility(VISIBLE);
    }

    /** 一格文本：字号与文字色都走既有 dimens / colors，本类不写色值。 */
    private TextView label(Context context) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(R.dimen.text_card_body));
        view.setTextColor(context.getResources().getColor(DockOverlayPalette.secondaryRes(night)));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setSingleLine(true);
        view.setFocusable(false);
        return view;
    }

    /** 注册监听；未挂上窗口或没有模型时不注册，重复调用幂等。 */
    private void listen() {
        if (!listening && model != null && isAttachedToWindow()) {
            model.addListener(this);
            listening = true;
        }
    }

    /** 摘掉监听；重复调用幂等。 */
    private void unlisten() {
        if (listening && model != null) {
            model.removeListener(this);
        }
        listening = false;
    }
}
