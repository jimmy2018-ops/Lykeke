package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.hud.HudPrefs;
import com.lykeke.launcher.hud.HudPrefsStore;

/**
 *
 * <p>从 {@code HudSettingsPage} 拆成独立一段，理由有两个：
 * <ol>
 *   <li>两者生命周期不同 —— 设备配置要「选完再保存」，可调项是「按一下立即生效」。
 *       塞进同一个 save 会逼用户改完亮度再点一次保存才生效。</li>
 *   <li>页面已经 305 纯代码行，再挂三组控件直奔门槛。</li>
 * </ol>
 *
 * <p><b>值域与步进只认 {@link HudPrefs}</b>：本类不写任何范围数字，
 * 加减档走 {@code brightnessUp/Down}、{@code speedAdjustUp/Down}，
 * 到顶到底由 {@link HudPrefs} 钳住，按键连点不会把值打飞。
 *
 * <p><b>写盘失败要回滚</b>：{@link HudPrefsStore#saveAndVerify} 返回 false 时
 * 界面保持上一份 —— 屏幕显示 80 而闪存里还是 60，下次上车会对不上。
 *
 * <p><b>方向键可达</b>：五个按钮都是标准 {@code Button}，天然可获焦；
 * 焦点链条由所属页面统一 {@code FocusChain.link} 串起来（本类不重复接链）。
 */
final class HudTuningSection {

    private final HudPrefsStore store;
    private final TextView statusText;
    private final View host;

    private final TextView brightnessValue;
    private final TextView speedValue;
    private final Button extendedButton;

    /** 当前生效的一份；写盘失败时界面仍显示它。 */
    private HudPrefs current;

    /**
     * @param host       段落根（{@code view_hud_tuning} 的根视图）
     * @param store      可调项存取口；null 时整段只显示默认值、按键无动作（纯 JVM 单测路径）
     * @param statusText 页面底部状态行，可为 null
     */
    HudTuningSection(View host, HudPrefsStore store, TextView statusText) {
        this.host = host;
        this.store = store;
        this.statusText = statusText;
        this.current = store == null ? HudPrefs.defaults() : store.load();
        this.brightnessValue = (TextView) find(R.id.tv_hud_brightness_value);
        this.speedValue = (TextView) find(R.id.tv_hud_speed_value);
        this.extendedButton = (Button) find(R.id.btn_hud_extended);
        bindStep(R.id.btn_hud_brightness_up, true);
        bindStep(R.id.btn_hud_brightness_down, false);
        bindStep(R.id.btn_hud_speed_up, true);
        bindStep(R.id.btn_hud_speed_down, false);
        bindExtended();
        render();
    }

    /**
     * 生产装配：把 {@code view_hud_tuning} 塞进给定容器并接线。
     *
     * @param container  要添加进去的容器，null 时返回 null
     * @param store      可调项存取口
     * @param statusText 页面状态行，可为 null
     */
    static HudTuningSection attach(LinearLayout container, HudPrefsStore store, TextView statusText) {
        if (container == null) {
            return null;
        }
        Context context = container.getContext();
        View root = LayoutInflater.from(context).inflate(R.layout.view_hud_tuning, container, false);
        container.addView(root);
        return new HudTuningSection(root, store, statusText);
    }

    /** 当前生效的可调项。 */
    HudPrefs prefs() {
        return current;
    }

    // ---------------- 动作 ----------------

    /**
     * 一个加减键。
     *
     * <p>亮度与限速校正各两个键，四个键的接线只写这一处：按 viewId 判定它属于哪一组，
     * 不再写四份几乎一样的监听器。
     */
    private void bindStep(int viewId, final boolean up) {
        View button = find(viewId);
        if (button == null) {
            return;
        }
        final boolean brightness = viewId == R.id.btn_hud_brightness_up
                || viewId == R.id.btn_hud_brightness_down;
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (brightness) {
                    apply(up ? current.brightnessUp() : current.brightnessDown());
                } else {
                    apply(up ? current.speedAdjustUp() : current.speedAdjustDown());
                }
            }
        });
    }

    private void bindExtended() {
        if (extendedButton == null) {
            return;
        }
        extendedButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                apply(current.toggleExtended());
            }
        });
    }

    /**
     * 落盘并刷新。写盘失败就保持原值，不假装成功。
     *
     * @param next 目标值；与当前值相同（到顶 / 到底）时不写盘，但仍刷一次状态行，
     *             让用户看出「已经到头」而不是「点了没反应」
     */
    void apply(HudPrefs next) {
        if (next == null) {
            return;
        }
        if (store != null && !next.equals(current) && !store.saveAndVerify(next)) {
            render();
            setStatusFailed();
            return;
        }
        current = next;
        render();
        setStatusSaved();
    }

    // ---------------- 渲染 ----------------

    private void render() {
        if (brightnessValue != null) {
            brightnessValue.setText(brightnessValue.getContext()
                    .getString(R.string.hudset_brightness_value, current.brightness()));
        }
        if (speedValue != null) {
            speedValue.setText(speedValue.getContext()
                    .getString(R.string.hudset_speed_adjust_value, current.speedAdjustText()));
        }
        if (extendedButton != null) {
            extendedButton.setText(current.extended()
                    ? R.string.hudset_extended_on : R.string.hudset_extended_off);
        }
        // 到顶 / 到底的键置灰但**仍可点**：点了给一句「已到头」，不让用户怀疑按键坏了
        dim(R.id.btn_hud_brightness_up,
                current.brightness() + HudPrefs.BRIGHTNESS_STEP <= HudPrefs.BRIGHTNESS_MAX);
        dim(R.id.btn_hud_brightness_down,
                current.brightness() - HudPrefs.BRIGHTNESS_STEP >= HudPrefs.BRIGHTNESS_MIN);
        dim(R.id.btn_hud_speed_up, current.speedAdjust() < HudPrefs.SPEED_ADJ_MAX);
        dim(R.id.btn_hud_speed_down, current.speedAdjust() > HudPrefs.SPEED_ADJ_MIN);
    }

    private void dim(int viewId, boolean active) {
        View button = find(viewId);
        if (button != null) {
            button.setAlpha(active ? 1f : 0.45f);
        }
    }

    private void setStatusSaved() {
        Context context = statusText == null ? null : statusText.getContext();
        if (context == null) {
            return;
        }
        statusText.setText(context.getString(R.string.hudset_tuning_saved,
                current.brightness(), current.speedAdjustText(),
                context.getString(current.extended()
                        ? R.string.hudset_extended_on : R.string.hudset_extended_off)));
    }

    private void setStatusFailed() {
        if (statusText != null) {
            statusText.setText(R.string.hudset_tuning_failed);
        }
    }

    private View find(int id) {
        return host == null ? null : host.findViewById(id);
    }
}
