package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 *
 * <hr>
 * <p><b>两个键，默认值都朝「安全」那一侧</b>：
 * <ul>
 *   <li>{@link #KEY_FORCE_STOP_ENABLED}——「强制停止其它应用」总开关，<b>出厂 false</b>。
 *       派单硬要求「不许默认开启，不许悄悄杀」；</li>
 *   <li>{@link #KEY_FORCE_STOP_PACKAGES}——要被停止的包名清单，出厂为空。</li>
 * </ul>
 * 两个键分开的理由与 {@code dockoverlay/DockHideSettings} 一致：用户临时关掉开关，
 * 再打开时清单应当还在，不必重配一遍。
 *
 * <p><b>为什么默认值写成公开常量</b>：界面、单测、文档三处都在讲「默认关」，
 * 写成三份字面量迟早漂移。这里一处定义，三处引用。
 *
 * <p><b>写一律同步落盘</b>：底层是 {@code commit()}，车机熄火即断电，不攒。
 *
 * <p>零 Android import，可在 JVM 单测里用内存实现直验。
 */
public final class SteeringKeySettings {

    /** 落盘键：强制停止总开关。 */
    public static final String KEY_FORCE_STOP_ENABLED = "steering_force_stop_enabled";

    /** 落盘键：要强制停止的包名清单（换行分隔）。 */
    public static final String KEY_FORCE_STOP_PACKAGES = "steering_force_stop_packages";

    /** 出厂档：<b>关</b>。派单硬要求，别改。 */
    public static final boolean DEFAULT_ENABLED = false;

    /**
     * 清单上限。
     *
     * <p>与 {@link ForegroundYield#MAX_HIDDEN} 同一裁量：这是「按包名逐个比对」的判定，
     * 每次按键跑一次；车机上要停的包通常就一两个（影音 / 投屏），8 个已经远超需要。
     */
    public static final int MAX_PACKAGES = 8;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；null 时读返回出厂默认、写静默失败（单测 / 无 Context 场景）
     */
    public SteeringKeySettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 用户是否打开了「强制停止其它应用」。出厂 false。 */
    public boolean forceStopEnabled() {
        return storage != null && storage.getBoolean(KEY_FORCE_STOP_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下开关并同步落盘。
     *
     * @param enabled true 表示允许强制停止
     * @return 是否写入成功；写失败时调用方不得改动界面上的内存态
     */
    public boolean setForceStopEnabled(boolean enabled) {
        return storage != null && storage.putBoolean(KEY_FORCE_STOP_ENABLED, enabled);
    }

    /** 要被强制停止的包名集合（不可修改，永不为 null）。 */
    public Set<String> forceStopPackages() {
        return ForegroundYield.parse(storage == null ? null
                : storage.getString(KEY_FORCE_STOP_PACKAGES, ""));
    }

    /**
     * 覆写要停止的包名清单并同步落盘。
     *
     * @param packages 目标包名；null / 空集写成空串
     * @return 是否写入成功
     */
    public boolean setForceStopPackages(Set<String> packages) {
        return storage != null && storage.putString(KEY_FORCE_STOP_PACKAGES, serialize(packages));
    }

    /**
     * 序列化 + 截断（纯函数，可单测）。
     *
     * <p><b>按字典序取前 {@link #MAX_PACKAGES} 个</b>：顺序固定，同一份清单每次写出的字节
     * 完全相同（车机闪存写入寿命有限）；超限时截断而不是拒绝写入——
     * 拒绝会让用户点了保存却什么都没发生。
     *
     * @param packages 包名集合；null / 空集返回空串
     * @return 换行分隔的串，永不为 null
     */
    public static String serialize(Set<String> packages) {
        Set<String> kept = new LinkedHashSet<String>();
        if (packages != null) {
            List<String> sorted = new ArrayList<String>(packages);
            Collections.sort(sorted);
            for (String pkg : sorted) {
                if (kept.size() >= MAX_PACKAGES) {
                    break;
                }
                if (pkg != null && !pkg.trim().isEmpty()) {
                    kept.add(pkg.trim());
                }
            }
        }
        return ForegroundYield.serialize(kept);
    }
}
