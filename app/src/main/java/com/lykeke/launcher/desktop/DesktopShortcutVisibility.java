package com.lykeke.launcher.desktop;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 * 壁纸模式下「桌面快捷方式」这一段的显示开关（业务领域层，只依赖 {@link ISettingsStore}）。
 *
 * <hr>
 * <p><b>补的是什么</b>：快捷方式那一段在壁纸上是<b>常驻</b>的——清单为空时它出一格
 * 「按这里添加」，于是一个新装车的桌面第一屏就多出一块用户没要过的东西。
 * 现在这一段<b>出厂默认隐藏</b>，想要的人自己在设置里打开。
 *
 * <p><b>为什么隐藏要拆成一个独立的键，而不是「把清单清空」</b>：
 * {@code desktop_shortcuts} 是用户配的<b>数据</b>。隐藏只是「先别显示」，
 * 关掉之后清单必须原样还在——否则用户关一次开关就得重配一遍，
 * 而这正是「用户配过的东西不许被设置项吃掉」的反面。
 * 两个键各管一件事：{@link DesktopShortcuts#KEY_SHORTCUTS} 管清单内容，
 * 本类 {@link #KEY_VISIBLE} 管显不显示。
 *
 * <p><b>出厂档必须是「隐藏」</b>：这是会改变已有界面的开关，用户没开过就不该自己生效
 * （与 {@code DockHideSettings#DEFAULT_ENABLED}、{@code DockOverlaySettings} 同一口径）。
 *
 * <p><b>写一律同步落盘</b>：底层 {@code commit()}，车机熄火即断电，不攒。
 *
 * <p><b>分层</b>：不 import {@code storage} / {@code data} / {@code ui}；
 * 落盘实现留在数据层，UI 只认 {@link ISettingsStore}。
 */
public final class DesktopShortcutVisibility {

    /**
     * 落盘键：壁纸模式是否显示桌面快捷方式段。
     *
     * <p>值只有 true / false，读不到或读到脏值都回落 {@link #DEFAULT_VISIBLE}。
     */
    public static final String KEY_VISIBLE = "desktop_shortcuts_visible";

    /**
     * 出厂档：<b>隐藏</b>。
     *
     * <p>用户反馈的原话是「桌面上那格『按这里添加』我没要过」——默认不显示，
     * 要的人从设置里打开，比他先看到再去找怎么关更省事。
     */
    public static final boolean DEFAULT_VISIBLE = false;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；为 null 时读返回出厂档、写静默失败（单测 / 无 Context 场景）
     */
    public DesktopShortcutVisibility(ISettingsStore storage) {
        this.storage = storage;
    }

    /**
     * 静态读（与 {@link #isVisible()} 同一口径）：给只持一个 {@link ISettingsStore} 的
     * 调用方（设置页的开关段）用，免得为读一个布尔先造一个实例。
     *
     * @param storage 设置存取口；null 时返回出厂档
     * @return true 表示显示
     */
    public static boolean isVisible(ISettingsStore storage) {
        return storage != null && storage.getBoolean(KEY_VISIBLE, DEFAULT_VISIBLE);
    }

    /**
     * 静态写（与 {@link #setVisible(boolean)} 同一口径）：同值不写，省一次闪存写入。
     *
     * @param storage 设置存取口；null 时静默失败（不抛）
     * @param visible 目标状态
     * @return 是否已处于目标态
     */
    public static boolean setVisible(ISettingsStore storage, boolean visible) {
        if (storage == null) {
            return false;
        }
        if (isVisible(storage) == visible) {
            return true;
        }
        return storage.putBoolean(KEY_VISIBLE, visible);
    }

    /**
     * 当前该不该显示快捷方式段。
     *
     * @return true 表示显示（用户在设置里打开过）
     */
    public boolean isVisible() {
        return isVisible(storage);
    }

    /**
     * 记下开关并同步落盘。
     *
     * <p><b>同值不写</b>：省一次闪存写入（车机的闪存寿命比手机更金贵）；
     * 返回 true 表示「落盘之后读出来就是这个值」，而不是「真的写了一次」。
     *
     * @param visible true 表示以后显示快捷方式段
     * @return 是否已处于目标态；写失败时调用方不得改动界面上的内存态
     */
    public boolean setVisible(boolean visible) {
        return setVisible(storage, visible);
    }

    /**
     * 打开显示开关并落盘（快捷菜单那一行在隐藏状态下点进来时用）。
     *
     * @return 是否已处于显示态
     */
    public boolean show() {
        return setVisible(true);
    }
}
