package com.lykeke.launcher.ui;

import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemePalette;
import com.lykeke.launcher.theme.ThemePaletteStore;

/**
 *
 * <p><b>为什么是「上一种 / 下一种 + 读数」而不是一排气块</b>：目标车机靠旋钮 / 方向键走完，
 * 一排十块在 600px 高的屏上要占两行还排不下；两个按钮 + 一行读数在任何尺寸下都排得开，
 * 方向键顺序天然是「上一种 → 下一种」两站。触摸点按与确认键走同一条
 * {@code performClick()}，两套输入等价。
 *
 * <p><b>不碰存储细节</b>：落盘经 {@link ThemePaletteStore}（domain），生效经
 * {@link ThemeApplier}（domain）。本类只做「取当前索引 → 算下一档 → 交给应用器 → 落盘 →
 * 回读核对 → 刷文字」这一条链，一处写清。
 *
 * <p><b>落盘成功后立刻回读</b>：车机上 {@code commit()} 会因闪存只读 / 空间不足失败。
 * 只看返回值就会出现「界面说换了、重启又回出厂档」，因此用
 * {@link ThemePaletteStore#saveAndVerify(int)}：写进去 + 读回来对得上才算成功。
 *
 * <p><b>为什么预设色板仍然是默认路径</b>：{@code #118} / {@code #119}（HSV 取色器与取色弹层）
 * （{@code domain/ColorPickerGuard} 三档护栏），于是取色器可以存在，但<b>不取代</b>预设：
 * 十支预设是「两下就选好且一定读得清」的那条路，取色器是「我就要这支」的那条路，
 * 入口在 {@code DialogColorPickerBinding}，两者共用同一份 {@code ThemeApplier} 与落盘。
 */
final class ThemePaletteRow {

    private final ThemeApplier applier;
    private final ThemePaletteStore store;
    private final TextView valueText;
    private final Runnable onChanged;

    /**
     * @param page      页面根视图（取两个按钮与读数）
     * @param applier   主题色应用器；为 null 时整段只显示不生效（纯 JVM 单测）
     * @param store     落盘口；为 null 时不落盘（纯 JVM 单测）
     * @param onChanged 每次改档后要执行的整页刷新（状态行文案）；允许为 null
     */
    ThemePaletteRow(View page, ThemeApplier applier, ThemePaletteStore store, Runnable onChanged) {
        this.applier = applier;
        this.store = store;
        this.onChanged = onChanged;
        this.valueText = page == null ? null : (TextView) page.findViewById(
                R.id.tv_daynight_palette_value);
        if (page != null) {
            bindStep(page.findViewById(R.id.btn_daynight_palette_prev), -1);
            bindStep(page.findViewById(R.id.btn_daynight_palette_next), 1);
        }
        render();
    }

    /** 绑定一个步进按钮；{@code delta} 为 {@code -1} 上一档 / {@code +1} 下一档。 */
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

    /** 当前色板索引；应用器缺失时回落默认档。 */
    int index() {
        return applier == null ? ThemePalette.DEFAULT_INDEX : applier.paletteIndex();
    }

    /** 当前色板名字（读数第一段）。 */
    String name() {
        return ThemePalette.entry(index()).name();
    }

    // ---------------- 动作 ----------------

    /**
     * 往前 / 往后走一档并立刻生效、落盘。
     *
     * <p>顺序是「先落盘 → 再生效」：闪存写失败时界面上不会出现「已经换了但其实没存」的假象，
     * 用户看到的是读数没动 + 一行如实说明。
     *
     * @param delta {@code -1} 或 {@code +1}
     * @return true 表示已成功落盘并回读一致
     */
    boolean step(int delta) {
        if (applier == null || delta == 0) {
            render();
            return false;
        }
        int target = delta > 0 ? ThemePalette.next(index()) : ThemePalette.previous(index());
        boolean saved = store == null || store.saveAndVerify(target);
        if (saved) {
            applier.setPalette(target);     // 换色 → 应用器回调 → 全站界面按新色重绘
        }
        render();
        if (onChanged != null) {
            onChanged.run();
        }
        return saved;
    }

    /**
     * 把落盘索引灌回应用器（页面打开 / 冷启动装配时调一次）。
     *
     * <p>装配路径与 {@link #step(int)} 分开：启动时界面还没注册监听，
     * 不需要「值有没有变」的语义，只要把状态定下来并算一次色。
     */
    void restore() {
        if (applier == null || store == null) {
            render();
            return;
        }
        applier.restorePalette(store.load());
        render();
    }

    // ---------------- 渲染 ----------------

    /** 把状态落到读数上；无布局（纯 JVM 单测）时整段是空操作。 */
    void render() {
        if (valueText == null) {
            return;
        }
        int index = index();
        valueText.setText(valueText.getContext().getString(R.string.daynight_palette_value,
                ThemePalette.entry(index).name(), index + 1, ThemePalette.size()));
    }
}
