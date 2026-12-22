package com.lykeke.launcher.music;

import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么抽出来</b>：曲库页卡在 500 行纯代码门槛，而「本机行点了收藏 / 加入歌单 /
 * 改标签分别做什么」是一段与「曲库现在显示什么分类」无关的话。
 * 抽出来之后页面只剩「起播 / 收藏 / 挑歌单」三个动作各一句，
 *
 * <p><b>四件事的分工</b>：
 * <ul>
 *   <li><b>起播</b>：走曲库页自己的 {@code playAt} 链路（队列按曲库顺序重建）；</li>
 *   <li><b>收藏</b>：走曲库页自己的 {@code FavoriteStore} 口径；</li>
 *   <li><b>加入歌单</b>：切到歌单页去挑一条歌单；</li>
 *       那是<b>另一个页</b>，要占满 overlay、要接 BACK 路由（宿主的职责）。</li>
 * </ul>
 *
 * <p><b>分层</b>：本类只 import {@code android.view.View} 与本包的 UI 类。
 */
final class MusicLibraryLocalActions {

    /** 曲库页（起播 / 收藏 / 挑歌单 / 宿主出口都在那儿）。 */
    private final MusicLibraryPageView page;

    /**
     * @param page 曲库页
     */
    MusicLibraryLocalActions(MusicLibraryPageView page) {
        this.page = page;
    }

    /**
     * 造出本机行那几件事的出口。
     *
     * @return 出口（永远非 null）
     */
    MusicLibraryMergedRows.LocalActions build() {
        return new MusicLibraryMergedRows.LocalActions() {
            @Override
            public void onPlay(LocalSong song) {
                if (page != null) {
                    page.playLocal(song);
                }
            }

            @Override
            public void onToggleFavorite(LocalSong song) {
                if (page != null) {
                    page.toggleFavorite(song);
                }
            }

            /**
             *
             * <p>问 {@code MusicCollectionTabs} → {@code FavoriteStore}，
             * 本类与行都不存第二份真相。
             */
            @Override
            public boolean isFavorite(LocalSong song) {
                MusicCollectionTabs tabs = page == null ? null : page.collectionTabs();
                return tabs != null && tabs.isFavorite(song);
            }

            @Override
            public void onAddToPlaylist(LocalSong song) {
                if (page != null) {
                    page.pickPlaylistFor(song);
                }
            }

            /**
             * 交给宿主开「编辑标签」页。
             *
             * <p><b>为什么由宿主开那一页</b>：编辑标签页要占满 overlay、要接 BACK 路由、
             * 要在关掉之后把焦点交回曲库页——这几件都是宿主的职责
             * （与「音乐服务器」入口同一口径）。
             */
            @Override
            public void onEditTag(LocalSong song) {
                if (page != null) {
                    page.requestTagEdit(song);
                }
            }
        };
    }

    /** 远端行播不了时说的话要往哪儿去（页面把它写进状态行）。 */
    MusicLibraryMergedRows.OnExplain explainSink() {
        return new MusicLibraryMergedRows.OnExplain() {
            @Override
            public void onCannotPlay(String reason) {
                if (page != null) {
                    page.showSourceStatus(reason);
                }
            }
        };
    }
}
