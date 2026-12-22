package com.lykeke.launcher.ui;

import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.BrightnessPolicy;
import com.lykeke.launcher.domain.BrightnessSettings;

/**
 *
 * <p>从 {@link DayNightSettingsPage} 抽出来，只为把这一段的三件事收在一处：
 * <b>读写落盘</b>（{@link BrightnessSettings}）、<b>写窗口</b>（{@link BrightnessHost}）、
 * <b>刷三处文字</b>（自动档状态 / 百分比 / 提示）。页面只负责接进焦点链并把结果说一句人话。
 *
 * <p><b>为什么亮度值走整数百分比</b>：见 {@link BrightnessPolicy} 类注释——
 * 落盘只存一个整数，浮点只在写窗口那一刻出现，反复加减不会攒出 0.8199999 这种值。
 *
 * <p><b>为什么「调暗 / 调亮」是按钮而不是滑条</b>：目标车机虽有触摸屏，但同时要求
 * 方向键 / 旋钮能走完；滑条在纯按键环境下要么不可用、要么要自己实现一套按键步进，
 * 而两个 48dp 按钮天然满足「方向键逐项聚焦、确认键改值」。
 */
final class BrightnessRow {

    private final BrightnessHost host;
    private final TextView autoValue;
    private final TextView percentText;
    private final Runnable onChanged;

    /**
     * @param page       页面根视图（取自动档开关行与两个按钮）
     * @param host       亮度接线；为 null 时整段只读不写（单测 / 无窗口场景）
     * @param onChanged  每次改值后要执行的整页刷新（状态行文案）；允许为 null
     */
    BrightnessRow(View page, BrightnessHost host, Runnable onChanged) {
        this.host = host;
        this.onChanged = onChanged;
        this.autoValue = page == null ? null : (TextView) page.findViewById(
                R.id.tv_daynight_brightness_value);
        this.percentText = page == null ? null : (TextView) page.findViewById(
                R.id.tv_daynight_brightness_percent);
        if (page != null) {
            bindAutoRow(page);
            bindStep(page.findViewById(R.id.btn_daynight_brightness_down), -1);
            bindStep(page.findViewById(R.id.btn_daynight_brightness_up), 1);
        }
        render();
    }

    /** 绑定「跟随日夜」整行：确认键与点按走同一条 {@code performClick()}。 */
    private void bindAutoRow(View page) {
        View row = page.findViewById(R.id.btn_daynight_brightness_auto);
        if (row == null) {
            return;
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleAuto();
            }
        });
    }

    /** 绑定一个步进按钮；{@code delta} 为 {@code -1} 调暗 / {@code +1} 调亮。 */
    private void bindStep(View button, final int delta) {
        if (button == null) {
            return;
        }
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                step(delta);
            }
        });
    }

    // ---------------- 状态 ----------------

    /** 当前是不是「跟随日夜」。 */
    boolean isAuto() {
        return host != null && host.isAuto();
    }

    /** 当前实际生效的百分比（自动档按最近一次日夜档折算）。 */
    int percent() {
        return host == null ? BrightnessPolicy.autoPercent(false) : host.currentPercent();
    }

    // ---------------- 动作 ----------------

    /**
     * 在「跟随日夜」与「手动」之间切换。
     *
     * <p>切成手动时以<b>此刻生效的值</b>为起点，亮度不跳；从手动切回自动时
     * 立刻按当前日夜档重算，用户当场就能看到差别。
     *
     * @return true 表示写入成功（失败由页面提示，不假装成功）
     */
    boolean toggleAuto() {
        if (host == null) {
            return false;
        }
        boolean ok = isAuto() ? host.setPercent(percent()) : host.setAuto();
        render();
        notifyChanged();
        return ok;
    }

    /**
     * 单步调亮 / 调暗；当前是自动档时自动转为手动档（用户已经在拧了，意图明确）。
     *
     * @param delta {@code -1} 或 {@code +1}
     * @return true 表示写入成功
     */
    boolean step(int delta) {
        if (host == null) {
            return false;
        }
        boolean ok = host.step(BrightnessPolicy.STEP_PERCENT * delta);
        render();
        notifyChanged();
        return ok;
    }

    /** 日夜档变了：自动档要跟着重算（手动档不受影响）。 */
    void applyMode(int dayNightMode) {
        if (host != null) {
            host.applyMode(dayNightMode);
        }
        render();
    }

    // ---------------- 渲染 ----------------

    /** 把状态落到三处文字上；无布局（纯 JVM 单测）时整段是空操作。 */
    void render() {
        boolean auto = isAuto();
        if (autoValue != null) {
            autoValue.setText(auto
                    ? R.string.daynight_display_on : R.string.daynight_display_off);
        }
        if (percentText != null) {
            percentText.setText(percentText.getContext().getString(
                    R.string.daynight_brightness_percent, percent()));
        }
    }

    private void notifyChanged() {
        if (onChanged != null) {
            onChanged.run();
        }
    }
}
