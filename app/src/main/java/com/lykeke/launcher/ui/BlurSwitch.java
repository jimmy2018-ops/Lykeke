package com.lykeke.launcher.ui;

import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p>从 {@link DayNightSettingsPage} 抽出来只为两件事：把开关的读写与显隐收在一个小类里
 * （那一页已贴着单文件行数上限），以及让「行出不出现」与「开关有没有效果」共用同一个
 * 能力门布尔——分两处算，迟早出现「开关在，但点了没反应」。
 *
 * <p><b>能力门不过时整段不出现</b>（不是置灰）：下限 API 17 让结果事实上恒可用，
 * 但判定必须真的去问 {@code ICapabilityGate}，不许写死 true。
 *
 * <p><b>即时落盘</b>：开关一变就走 {@link ISettingsStore#putBoolean}（底层 {@code commit()}
 * 同步写闪存），车机熄火断电也不丢用户的选择。出厂档 <b>开启</b>（
 * 默认关着用户就永远看不到它；关掉后落盘值覆盖出厂档，回到半透明面板。
 */
final class BlurSwitch {

    private final ISettingsStore settings;
    private final TextView valueText;

    /** 本机是否该出现这一行（能力门结论）；false 时整段 GONE。 */
    private final boolean available;

    /**
     * @param page     日夜设置页本身：取上下文并把能力门结论注入 {@link PanelBlurPainter}
     * @param gate     能力门；null 视为不可用
     * @param settings 设置存取；null 时开关只留在内存态，不崩
     * @param row      开关行；null 时（纯 JVM 单测）只做状态流转
     * @param value    行尾的「已开启 / 已关闭」文字；允许 null
     * @param onToggle 点击开关行后要执行的整页刷新；null 时只切状态
     */
    BlurSwitch(View page, com.lykeke.launcher.domain.ICapabilityGate gate,
               ISettingsStore settings, View row, TextView value, Runnable onToggle) {
        this.settings = settings;
        this.valueText = value;
        this.available = PagePanelStyle.bindBlurAvailability(page, gate);
        if (available) {
            bindRow(row, onToggle);
        }
        render();
    }

    /** 本机该不该显示这一行。控制器据此决定整段的可见性。 */
    boolean isAvailable() {
        return available;
    }

    /**
     * 当前开没开：读落盘键，出厂档取 {@link PagePanelStyle#DEFAULT_BLUR_ENABLED}（默认开）；
     * 没有存储源时按出厂档回答，免得设置页显示「已关闭」而卡片其实已经贴了玻璃。
     *
     * <p>读写必须与 {@link PagePanelStyle#isBlurEnabled()} 用同一个默认值：两处各写一个
     * 默认值，就会出现「开关显示关着、实际效果开着」这种自相矛盾的档位。
     */
    boolean isEnabled() {
        return settings == null ? PagePanelStyle.DEFAULT_BLUR_ENABLED
                : settings.getBoolean(DayNightSettingsPage.KEY_BLUR_ENABLED,
                        PagePanelStyle.DEFAULT_BLUR_ENABLED);
    }

    /**
     * 切换并立即落盘。
     *
     * @return 切换后是否处于开启态
     */
    boolean toggle() {
        boolean next = !isEnabled();
        if (settings != null) {
            settings.putBoolean(DayNightSettingsPage.KEY_BLUR_ENABLED, next);
        }
        render();
        return next;
    }

    /**
     * 绑定开关行。
     *
     * <p>点击回调交回页面（{@code onToggle}），因为「切状态」之后还要重刷整页版面与别的
     * 已开着页面，那是页面的活；本类只负责状态与落盘。
     *
     * @param row      开关行；null 时（纯 JVM 单测）跳过
     * @param onToggle 点击后要执行的整页刷新；null 时只切状态
     */
    private void bindRow(View row, final Runnable onToggle) {
        if (row == null) {
            return;
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onToggle != null) {
                    onToggle.run();
                }
            }
        });
    }

    /** 把状态落到行尾文字上；无布局（纯 JVM 单测）时是空操作。 */
    private void render() {
        if (valueText != null) {
            valueText.setText(isEnabled()
                    ? R.string.daynight_display_on : R.string.daynight_display_off);
        }
    }
}
