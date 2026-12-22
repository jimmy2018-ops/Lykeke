package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.KeyCaptureSourceRegistry;
import com.lykeke.launcher.keys.GlobalKeyReceiver;
import com.lykeke.launcher.keys.GlobalKeySettings;

/**
 *
 * <p><b>为什么单独一个类</b>：{@code ui/KeyMapPage} 已经贴着单文件 500 行门槛。
 * 这一段是自带开关 + 两行状态 + 落盘反馈的一个完整单元，与「选键 / 选动作」两段
 * 没有共享状态，抽出来不破坏任何边界——两半都只碰 {@link GlobalKeySettings} 与既有资源。
 *
 * <p><b>状态行为什么是必给的</b>：全局方控有两条通道，前置条件完全不同
 * （媒体键不用授权、全键要在系统设置里开无障碍）。用户打开开关后如果什么都没发生，
 * 唯一能让他知道「还差哪一步」的就是这一行字。
 *
 * <p><b>落盘失败不翻界面</b>：界面显示的开关状态必须等于盘上真实状态，
 * 否则车主下次开机发现开关自己变回去了。
 *
 * <p><b>无 Context 的 JVM 单测</b>：布局没加载时 {@code root} 为 null，
 * 构造与查找都是空操作，开关仍然可读写（走注入的 {@link GlobalKeySettings.Store}）。
 */
final class KeyMapGlobalSection {

    private final View root;
    private final GlobalKeySettings.Store injected;

    private Button toggle;
    private TextView channels;
    private TextView priority;
    private GlobalKeySettings.Store settings;
    /** 无障碍授权判定口（domain 层收口，第一次问到时才建）。 */
    private KeyCaptureSourceRegistry registry;

    /**
     * @param root     本页根视图（用它 findViewById）；null 表示 JVM 单测（无布局）
     * @param injected 开关读写口；null 表示走生产 {@link GlobalKeySettings#real}
     */
    KeyMapGlobalSection(View root, GlobalKeySettings.Store injected) {
        this.root = root;
        this.injected = injected;
    }

    /** 找控件并接上点击。可在任意时刻调用；重复调用无副作用。 */
    void bind() {
        if (root == null) {
            return;
        }
        toggle = (Button) root.findViewById(R.id.btn_key_map_global_toggle);
        channels = (TextView) root.findViewById(R.id.tv_key_map_global_channels);
        priority = (TextView) root.findViewById(R.id.tv_key_map_global_priority);
        if (toggle != null) {
            toggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggle();
                }
            });
        }
        render();
    }

    /**
     * 翻转开关并落盘，然后重画。
     *
     * @return 写盘是否成功；失败时界面维持原状态
     */
    boolean toggle() {
        GlobalKeySettings.Store store = store();
        boolean target = !store.isEnabled();
        boolean applied = store.setEnabled(target);
        render();
        return applied;
    }

    /** 当前开关状态。 */
    boolean enabled() {
        return store().isEnabled();
    }

    /** 刚翻到的状态对应的提示资源（成功与失败共用同一句：界面状态永远等于盘上状态）。 */
    int lastToggleStatusRes(boolean applied, boolean target) {
        if (!applied) {
            return R.string.key_map_global_status_saved_off;
        }
        return target ? R.string.key_map_global_status_saved_on
                : R.string.key_map_global_status_saved_off;
    }

    /** 全键通道是否已授权（复用全工程唯一的无障碍授权判定，不另写一份）。 */
    boolean accessibilityGranted() {
        Context context = root == null ? null : root.getContext();
        return context != null && registry(context).accessibilityGranted();
    }

    // ---------------- 内部 ----------------

    /**
     * 无障碍授权判定口（domain 层 {@link KeyCaptureSourceRegistry}）。
     *
     * <p>本段只问「用户给没给全键权限」，判定本体在 data 层的
     * {@code KeyCaptureAccessibilitySource}；经 domain 的 {@code GrantProbe} 收口后，
     * UI 不必知道实现类叫什么，也不会多探一次系统设置。
     *
     * <p>惰性取、取到就缓存：{@code getInstance} 本身是进程单例，
     * 这里缓存只是为了不每次都过一遍 {@code root.getContext()}。
     */
    private KeyCaptureSourceRegistry registry(Context context) {
        if (registry == null) {
            registry = KeyCaptureSourceRegistry.getInstance(context);
        }
        return registry;
    }

    /** 开关读写口：注入了用注入的，否则走生产实现。 */
    private GlobalKeySettings.Store store() {
        if (settings == null) {
            settings = injected != null ? injected
                    : GlobalKeySettings.real(root == null ? null : root.getContext());
        }
        return settings;
    }

    /** 重画开关文案、底色与通道状态。 */
    void applyStyle(boolean night) {
        if (toggle != null) {
            FrostedPageChrome.styleGlassButton(toggle, night, store().isEnabled());
        }
    }

    private void render() {
        boolean on = store().isEnabled();
        if (toggle != null) {
            toggle.setText(on ? R.string.key_map_global_on : R.string.key_map_global_off);
            FrostedPageChrome.styleGlassButton(toggle, PageNightMode.isNight(), on);
        }
        if (channels != null) {
            channels.setText(accessibilityGranted()
                    ? R.string.key_map_global_status_all
                    : R.string.key_map_global_status_need_a11y);
        }
        if (priority != null) {
            // 判据在 GlobalKeyReceiver.isPrivileged（ApplicationInfo.FLAG_SYSTEM），
            // 普通安装恒为 false —— 那时如实写「本机不生效」。
            priority.setText(priorityEffective()
                    ? R.string.key_map_global_priority_effective
                    : R.string.key_map_global_priority_ineffective);
        }
    }

    /**
     *
     * <p>没有 Context（纯 JVM 单测）时按「不生效」处理：那句话是保守的那个，
     * 单测与无布局场景下都不会把「已生效」这种更强的说法说出去。
     *
     * @return true 表示本机把本应用当系统应用装（{@code FLAG_SYSTEM}）
     */
    boolean priorityEffective() {
        Context context = root == null ? null : root.getContext();
        return context != null && GlobalKeyReceiver.priorityEffective(context);
    }
}
