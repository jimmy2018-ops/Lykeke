package com.lykeke.launcher.desktop;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p><b>为什么落盘键只有这一个</b>：列数是<b>用户偏好</b>，不是版式数据。
 * 卡片清单、顺序、格数仍归 {@code designer_tiles_N} 那一族（{@code DesignerController}）；
 * 在这里再存一份顺序就等于有两个真值，熄火断电时两次 {@code commit()} 之间断掉，
 * 会出现「列数说两列、清单却是按一列排的」。因此本类只管一个整数，
 * 重排<b>只改坐标不改数据顺序</b>（见 {@link TileColumnGrid}）。
 *
 * <p><b>为什么走 {@link ISettingsStore}</b>：与 {@code DockLayoutSettings} 同一口径——
 * UI 层不 import {@code storage}，落盘实现（{@code commit()} 同步写闪存）
 * 仍留在数据层。熄火即断电，Dock 高度档与列数必须同一种写盘语义。
 */
public final class TileColumnSettings {

    /** 落盘键：每行卡片数。 */
    public static final String KEY_COLUMNS = "desktop_tile_columns";

    private TileColumnSettings() {
    }

    /**
     * 读列数（脏值回出厂档）。
     *
     * @param storage 设置存取口；null 时返回出厂档
     * @return {@link TileColumnGrid#ONE} 或 {@link TileColumnGrid#TWO}
     */
    public static int columns(ISettingsStore storage) {
        if (storage == null) {
            return TileColumnGrid.DEFAULT;
        }
        return TileColumnGrid.clamp(storage.getInt(KEY_COLUMNS, TileColumnGrid.DEFAULT));
    }

    /**
     * 写列数并同步落盘。
     *
     * @param storage 设置存取口；null 时静默失败（不抛）
     * @param columns 目标列数，越界先收敛
     * @return true 表示写盘成功
     */
    public static boolean setColumns(ISettingsStore storage, int columns) {
        return storage != null
                && storage.putInt(KEY_COLUMNS, TileColumnGrid.clamp(columns));
    }

    /**
     * 切到另一档并落盘（设置项每按一次换一档）。
     *
     * @param storage 设置存取口；null 时静默失败
     * @return 切换后的列数
     */
    public static int toggle(ISettingsStore storage) {
        int next = TileColumnGrid.next(columns(storage));
        setColumns(storage, next);
        return next;
    }
}
