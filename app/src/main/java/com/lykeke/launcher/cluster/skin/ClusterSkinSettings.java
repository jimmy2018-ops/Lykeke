package com.lykeke.launcher.cluster.skin;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 三带式仪表皮肤的用户开关（配置类，非 UI）。
 *
 * <p><b>出厂默认关</b>（{@link #DEFAULT_ENABLED} = false）：皮肤会把副屏原本显示的内容
 * 整块盖掉，这是「用户主动同意才做」的改变，没开过就不该自己出现。字典里两条同源的先例是
 * {@code StatusBarHideSettings#DEFAULT_ENABLED} 与 {@code DockHideSettings#DEFAULT_ENABLED}。
 *
 * <p><b>为什么带 Context 的静态入口与实例方法并存</b>：调用方分两类——
 * <ul>
 *   <li>宿主（{@code ClusterSkinOverlay} / 桌面生命周期）手里有 Context，只想知道「开没开」，
 *       走 {@link #isEnabled(Context)} / {@link #setEnabled(Context, boolean)}，不必自己
 *       {@code SettingsStores.get}，也不必持有一份 {@link ISettingsStore}；</li>
 *   <li>单测与设置页手里是现成的存储口，走实例方法，注入内存实现即可，不碰 Android。</li>
 * </ul>
 * 两者共用同一份 {@link ISettingsStore}（{@code SettingsStores} 是进程单例），
 * 因此不会出现「宿主读到的和设置页写的不是同一份」。
 *
 * <p><b>落盘同步</b>：底层是 {@code StorageRepository} 的 {@code commit()}，
 * 车机熄火即断电，不攒批次。
 *
 * <p><b>键名不与既有键撞</b>：{@link #KEY_ENABLED} 前缀 {@code cluster_skin_}，
 * 与 {@code cluster/} 下既有的「零落盘」惯例（见 {@code ClusterPositionReset} 类头）不冲突——
 * 那一族是运行态现算，本键是真正的用户偏好，只此一条。
 */
public final class ClusterSkinSettings {

    /** 落盘键：三带式仪表皮肤总开关。 */
    public static final String KEY_ENABLED = "cluster_skin_enabled";

    /** 出厂档：默认关（理由见类头）。 */
    public static final boolean DEFAULT_ENABLED = false;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；为 null 时读返回出厂默认、写返回 false（单测 / 无 Context 场景）
     */
    public ClusterSkinSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    // ---------------- 宿主用的静态入口 ----------------

    /**
     * 皮肤总开关是否打开。
     *
     * @param context 任意 Context；为 null 时返回出厂默认（关）
     * @return true 表示用户开着皮肤
     */
    public static boolean isEnabled(Context context) {
        return new ClusterSkinSettings(storeOf(context)).isEnabled();
    }

    /**
     * 写下皮肤总开关并同步落盘。
     *
     * @param context 任意 Context；为 null 时直接返回 false（不写、也不假装成功）
     * @param enabled true 表示启用皮肤
     * @return 是否写入成功；false 时调用方不得改动界面上的内存态
     */
    public static boolean setEnabled(Context context, boolean enabled) {
        return new ClusterSkinSettings(storeOf(context)).setEnabled(enabled);
    }

    /**
     * 取存储口；Context 为 null 时返回 null，交给实例方法退化成默认档。
     *
     * <p>不在本类缓存 {@link ISettingsStore}：{@code SettingsStores} 自己就是进程单例，
     * 多存一份只会多一个需要失效的引用。
     */
    private static ISettingsStore storeOf(Context context) {
        return context == null ? null : SettingsStores.get(context);
    }

    // ---------------- 实例方法 ----------------

    /** 用户是否开着三带式仪表皮肤。 */
    public boolean isEnabled() {
        return storage != null && storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下开关并同步落盘。
     *
     * <p>同值不写（{@code ISettingsStore} 底层是 {@code commit()}，老车机闪存写入寿命有限）。
     *
     * @param enabled true 表示启用皮肤
     * @return 是否写入成功（同值视为成功，因为「落盘值已经是它」）
     */
    public boolean setEnabled(boolean enabled) {
        if (storage == null) {
            return false;
        }
        if (isEnabled() == enabled) {
            return true;
        }
        return storage.putBoolean(KEY_ENABLED, enabled);
    }
}
