package com.lykeke.launcher.music;

import android.view.View;

/**
 *
 * <p><b>它管的是「搜索页的开 / 收 / 现在开着没有」</b>——
 * 与「曲库现在显示什么分类」是两条互不相干的事。
 *
 * <p><b>为什么抽出来</b>：曲库页卡在 500 行纯代码门槛，而这几个「转一手」的方法
 * 与页面本身的业务无关。
 *
 * <p><b>分层</b>：本类只 import {@code android.view.View} 与本包的 UI 类。
 */
final class MusicLibrarySearchAccess {

    /** 搜索页的开 / 收（由 {@link MusicLibraryScene} 造好）。 */
    private final MusicLibrarySearchHost host;

    /** A–Z 索引栏（格子数取证页要）。 */
    private final MusicAzRail azRail;

    /**
     * @param host   搜索页的开 / 收
     * @param azRail A–Z 索引栏；可为 {@code null}
     */
    MusicLibrarySearchAccess(MusicLibrarySearchHost host, MusicAzRail azRail) {
        this.host = host;
        this.azRail = azRail;
    }

    /** 打开搜索页。 */
    void open() {
        if (host != null) {
            host.open();
        }
    }

    /** 收掉搜索页（回到曲库页，焦点回搜索入口）。 */
    void close() {
        if (host != null) {
            host.close();
        }
    }

    /** 搜索页是否开着（BACK 路由与取证页看这一句）。 */
    boolean isOpen() {
        return host != null && host.isOpen();
    }

    /** 当前搜索页（取证页取句柄用）；null 表示没开。 */
    View current() {
        return host == null ? null : host.current();
    }

    /** 当前 A–Z 栏的格子数（0 = 整条隐藏）。 */
    int azCellCount() {
        return azRail == null ? 0 : azRail.cellCount();
    }
}
