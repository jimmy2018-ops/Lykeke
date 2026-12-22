package com.lykeke.launcher.floatball;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p><b>只管一件事</b>：记住用户选中的那个应用的包名与显示名，读时原样给出。
 * 不查包管理器、不认识 {@code Drawable}、不判断应用还在不在——那是
 * {@code desktop/AppIcons} 与 {@code desktop/LauncherManager} 的事。
 * 因此本类可 JVM 单测直验。
 *
 * <p><b>落盘口径</b>：两个键——{@link #KEY_PACKAGE} 与 {@link #KEY_LABEL}，
 * 都在既有前缀 {@code overlay_window_} 之下，所以既有「恢复出厂」的按前缀清理
 * （{@code domain/FactoryResetPlan}）会自动带上它们，不必再改那张表。
 *
 * <p><b>断电安全</b>：每次写都走 {@link ISettingsStore#putString}，
 * 底层实现同步 {@code commit()}（车机熄火即断电，配置不能攒）。
 *
 * <p><b>空值是合法出厂态</b>：没选过 / 用户清掉，两者都返回
 * {@link OverlayWindowAppSlot#EMPTY}，浮窗据此显示「点这里选一个应用放进浮窗」，
 * 不回落任何默认包名——替用户瞎挑一个应用，会在没装它的车机上留一个永远点不开的格子。
 */
public final class OverlayWindowAppStore {

    /** 落盘键：目标应用包名。 */
    public static final String KEY_PACKAGE = "overlay_window_app_pkg";

    /** 落盘键：目标应用显示名（应用卸载后仍能显示一行字，不至于回到空白框）。 */
    public static final String KEY_LABEL = "overlay_window_app_label";

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口，可为 null（纯内存态：读恒为空、写静默不动）
     */
    public OverlayWindowAppStore(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 当前选中的应用；没选过时为 {@link OverlayWindowAppSlot#EMPTY}（永不为 null）。 */
    public OverlayWindowAppSlot current() {
        if (storage == null) {
            return OverlayWindowAppSlot.EMPTY;
        }
        String pkg = storage.getString(KEY_PACKAGE, "");
        String label = storage.getString(KEY_LABEL, "");
        return OverlayWindowAppSlot.of(pkg, label);
    }

    /**
     * 换目标应用并立刻落盘。
     *
     * <p>传空 / null 表示「清掉」，两个键一起删——闪存里不该留一条半截记录
     * （有名称没包名会让界面画出一个点不开的格子）。
     *
     * @param slot 目标槽位；null 或空槽位视为清空
     * @return true 表示写盘成功（无存储源时恒 false，但内存态不受影响）
     */
    public boolean commit(OverlayWindowAppSlot slot) {
        if (storage == null) {
            return false;
        }
        if (slot == null || slot.isEmpty()) {
            boolean removed = storage.remove(KEY_PACKAGE);
            storage.remove(KEY_LABEL);
            return removed;
        }
        boolean written = storage.putString(KEY_PACKAGE, slot.packageName());
        storage.putString(KEY_LABEL, slot.label());
        return written;
    }
}
