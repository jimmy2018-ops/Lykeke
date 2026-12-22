package com.lykeke.launcher.ui;

import android.app.Activity;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ColorPickerSettings;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.ui.colorpicker.DialogColorPickerBinding;

import java.util.Locale;

/**
 *
 * <p><b>为什么单独成类</b>：这一段自带三件只有它才有的事——能力探测（本机能不能自己调色）、
 * 一个跨页面的弹层绑定、以及「关掉弹层之后把读数刷一遍」的回调。
 * 页面本身只管「把这一段摆进布局」，不必知道弹层长什么样。
 *
 * <p><b>为什么是「不出现」而不是「置灰」</b>：这一颗按钮的含义是「本机可以自己调色」。
 * 某些车机固件若裁掉了这条能力，置灰只会留下一个永远点不动的按钮，用户反复试、反复失败；
 * 不出现时预设色板照常可用，整页功能一个不少。这与派单原话「无权限时静默隐藏入口，
 * 不改其他功能」一致。
 */
final class CustomColorSection {

    /** 关掉弹层之后的回执：读数要跟着变，否则用户以为没生效。 */
    interface Host {

        /**
         * 用户确定了某支自定义色。
         *
         * @param color ARGB 色值
         */
        void onCustomColorConfirmed(int color);
    }

    private final View root;
    private final Activity host;
    private final CustomColorSection.Host outcome;
    private final View entry;
    private final View hint;
    private DialogColorPickerBinding binding;

    /** 最后一次确定的候选色（供状态行用；没开过弹层时为 0）。 */
    private int candidateColor;

    private CustomColorSection(View root, Activity host, CustomColorSection.Host outcome) {
        this.root = root;
        this.host = host;
        this.outcome = outcome;
        this.entry = root.findViewById(R.id.btn_daynight_custom_color);
        this.hint = root.findViewById(R.id.tv_daynight_custom_color_hint);
    }

    /**
     * 在本机允许时把这一段接上；不允许时把入口与提示一起藏起来。
     *
     * @param root     页面根（也是取两颗视图的地方）；null 时什么都不做
     * @param host     宿主 Activity；null 时（纯 JVM 单测）这一段不接
     * @param settings 设置存取口；null 时（纯 JVM 单测）弹层内的落盘口为空
     * @param outcome 弹层关掉之后的回执
     * @return 接上了返回这一段（调用方据此取读数），没接上返回 null
     */
    static CustomColorSection bind(View root, Activity host, ISettingsStore settings,
                                   CustomColorSection.Host outcome) {
        if (root == null) {
            return null;
        }
        CustomColorSection section = new CustomColorSection(root, host, outcome);
        if (host == null || section.entry == null || !DialogColorPickerBinding.available(host)) {
            section.hide();
            return null;
        }
        section.show(settings);
        return section;
    }

    /** 最后一次确定的候选色；没开过弹层时为 0。 */
    int candidateColor() {
        return candidateColor;
    }

    /** 页面销毁 / 换页时摘掉弹层（它挂在宿主 Activity 上，留着会泄漏）。 */
    void release() {
        binding = null;
    }

    /** 当前这支自定义色的读数（含对比度）；没有候选色时为空串。 */
    String statusText(int background) {
        if (candidateColor == 0 || host == null) {
            return "";
        }
        return host.getString(R.string.color_picker_current,
                hexOf(candidateColor),
                com.lykeke.launcher.domain.ColorPickerGuard.format(
                        com.lykeke.launcher.domain.ColorPickerGuard.ratio(
                                candidateColor, background)));
    }

    /** 入口与提示一起藏起来（本机没有这条能力）。 */
    private void hide() {
        if (entry != null) {
            entry.setVisibility(View.GONE);
        }
        if (hint != null) {
            hint.setVisibility(View.GONE);
        }
    }

    /** 入口与提示一起露出来，并把弹层接上。 */
    private void show(ISettingsStore settings) {
        entry.setVisibility(View.VISIBLE);
        if (hint != null) {
            hint.setVisibility(View.VISIBLE);
        }
        binding = new DialogColorPickerBinding(host,
                settings == null ? null : new ColorPickerSettings(settings),
                com.lykeke.launcher.theme.ThemeApplier.getInstance());
        // 关掉弹层后刷一次状态行：不刷的话用户点完「确定」看到的读数还是旧的，会以为没生效
        binding.setOutcome(new DialogColorPickerBinding.Outcome() {
            @Override
            public void onClosed(boolean confirmed, int color) {
                candidateColor = color;
                if (outcome != null) {
                    outcome.onCustomColorConfirmed(color);
                }
            }
        });
        entry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (binding != null) {
                    binding.show();
                }
            }
        });
    }

    /** ARGB → {@code #RRGGBB}（只给人看）。 */
    private static String hexOf(int argb) {
        return String.format(Locale.US, "#%06X", argb & 0xFFFFFF);
    }
}
