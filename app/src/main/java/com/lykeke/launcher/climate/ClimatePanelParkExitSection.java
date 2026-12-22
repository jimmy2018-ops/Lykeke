package com.lykeke.launcher.climate;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link ClimatePanelView} 已经负责温度 / 风量 / 座椅 / 六个开关
 * 与焦点链，再塞一段「下车策略」就变成两个不相干的业务挤在一个类里。这一段只干一件事：
 * 三个策略按钮 ↔ {@link ParkExitCoordinator} 的策略值，外加一行如实状态。
 *
 * <p><b>本机读不到下车信号时的处置</b>（与 360 页的转向灯那一段同一口径）：
 * 三个按钮置灰且不可获焦（方向键不会停在死按钮上），状态行当场写「本机不支持下车联动」
 * 并附原因；<b>控件与已存的策略都保留</b>——将来接上信号源，同一个页面自动变回可配。
 *
 * <p><b>只读结论不重复判定</b>：能不能用只有一个来源
 * （{@link ParkExitCoordinator#isAvailable()}），本类不自己猜。
 *
 * <p><b>不支持触摸屏也一样能走完</b>：三个按钮都是标准可聚焦 {@code Button}，
 * 方向键逐项聚焦、确认键执行。
 */
final class ClimatePanelParkExitSection {

    /** 策略顺序：与界面三个按钮、{@link #POLICIES} 一一对应。 */
    private static final int[] POLICIES = {
            ParkExitPolicy.KEEP,
            ParkExitPolicy.TURN_OFF,
            ParkExitPolicy.REMIND_ONLY,
    };

    /** 三个按钮（顺序同 {@link #POLICIES}）。 */
    private final Button[] buttons = new Button[POLICIES.length];

    private final ParkExitCoordinator coordinator;
    private final boolean available;
    private final String unavailableReason;
    private final Context context;

    private TextView statusText;

    /**
     * @param host    面板根视图（用它 {@code findViewById}）
     * @param context 渲染文案用；null 时状态行保持原样
     */
    ClimatePanelParkExitSection(View host, Context context) {
        this.context = context;
        this.coordinator = new ParkExitCoordinator(settingsStore(context));
        this.available = coordinator.isAvailable();
        this.unavailableReason = coordinator.unavailableReason();
        collect(host);
    }

    /** 落盘口：空调的配置与其它页同一份（{@code ISettingsStore}），不另建一个存储。 */
    private static ISettingsStore settingsStore(Context context) {
        return context == null ? null : SettingsStores.get(context);
    }

    private void collect(View host) {
        if (host == null) {
            return;
        }
        buttons[0] = (Button) host.findViewById(R.id.btnHvacParkKeep);
        buttons[1] = (Button) host.findViewById(R.id.btnHvacParkOff);
        buttons[2] = (Button) host.findViewById(R.id.btnHvacParkRemind);
        statusText = (TextView) host.findViewById(R.id.tvHvacParkExitStatus);
    }

    /** 接三个按钮的点击并渲染一次当前档。可重复调用（渲染幂等）。 */
    void bind() {
        for (int i = 0; i < buttons.length; i++) {
            final int policy = POLICIES[i];
            Button button = buttons[i];
            if (button == null) {
                continue;
            }
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    choose(policy);
                }
            });
        }
        render();
    }

    /**
     * 选一档策略并立即落盘回读。
     *
     * @param policy 目标策略
     */
    void choose(int policy) {
        if (!available) {
            return;                 // 置灰态下不该走到这里；防一次误触把盘上写脏
        }
        boolean ok = coordinator.setPolicy(policy);
        renderButtons(coordinator.policy());
        if (statusText == null || context == null) {
            return;
        }
        statusText.setText(ok
                ? context.getString(R.string.hvac_park_exit_status_saved, labelOf(policy))
                : context.getString(R.string.hvac_park_exit_status_failed));
    }

    /** 渲染：按可用性决定是否可点，按当前档决定哪个按钮是亮底。 */
    void render() {
        renderButtons(coordinator.policy());
        renderStatus(coordinator.policy());
    }

    private void renderButtons(int current) {
        for (int i = 0; i < buttons.length; i++) {
            Button button = buttons[i];
            if (button == null) {
                continue;
            }
            boolean on = POLICIES[i] == current;
            LocalTextBackdrop.restoreTree(button);
            ClimatePanelButtons.paint(button, ClimatePanelButtons.Role.TOGGLE, on);
            button.setEnabled(available);
            button.setFocusable(available);
            button.setAlpha(1f);
            if (!available && !on && PageNightMode.isNight() && context != null) {
                button.setTextColor(LocalTextBackdrop.mutedInk(context));
            }
        }
    }

    /** 状态行：可用时写当前档，不可用时写「本机不支持」+ 原因（不静默）。 */
    private void renderStatus(int current) {
        if (statusText == null || context == null) {
            return;
        }
        statusText.setText(available
                ? context.getString(R.string.hvac_park_exit_status_current, labelOf(current))
                : context.getString(R.string.hvac_park_exit_status_unavailable, unavailableReason));
    }

    /**
     * 策略值 → 界面文案资源。
     *
     * @param policy 策略值，越界按默认档
     */
    static int labelResOf(int policy) {
        int safe = ParkExitPolicy.clamp(policy);
        if (safe == ParkExitPolicy.TURN_OFF) {
            return R.string.hvac_park_exit_off;
        }
        if (safe == ParkExitPolicy.REMIND_ONLY) {
            return R.string.hvac_park_exit_remind;
        }
        return R.string.hvac_park_exit_keep;
    }

    /** 策略值 → 文案字符串。 */
    private String labelOf(int policy) {
        return context == null ? "" : context.getString(labelResOf(policy));
    }

    /** 三个策略按钮是否可点（供面板整体置灰与单测核对）。 */
    boolean isAvailable() {
        return available;
    }
}
