package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>它管的是「曲库这一块画哪几行、点了做什么」</b>：
 * <ul>
 *   <li>「歌曲」一片：合流列表（本机在前、远端在后）；</li>
 *   <li>「专辑 / 歌手 / 文件夹」三片：分组列表（分组规则一律问 {@link LocalGrouping}）；</li>
 *   <li>「全部播放」：按本机曲库顺序起播（走既有 {@code playAt} 链路）。</li>
 * </ul>
 *
 * <p><b>为什么抽出来</b>：曲库页卡在 500 行纯代码门槛，而「画哪一行」与
 * 「页面现在是什么形态」是两条互不相干的话。
 *
 * <p><b>「全部播放」只排本机</b>（§8.14.5）：它走 {@code MusicPageController#playAt(0)}，
 * 那条路按<b>本机曲库</b>顺序重建队列；远端曲目没有本机路径，进不了队列。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibraryContent {

    /** 宿主上下文。 */
    private final Context context;

    /** 行容器。 */
    private final LinearLayout rowHost;

    /** 远端来源那座桥。 */
    private final MusicRemoteBridge remote;

    /** 合流列表的铺行器。 */
    private final MusicLibraryMergedRows mergedRows;

    /** 本机曲库快照（分组 / 排序 / 「全部播放」用它）。 */
    private List<LocalSong> songs = Collections.emptyList();

    /** 当前分类下的分组表（A–Z 索引栏要它）。 */
    private List<LocalGrouping.Group> groups = Collections.emptyList();

    /** 当前分类（渲染与 A–Z 栏都看它）。 */
    private int tab = MusicLibraryPageView.TAB_SONGS;

    /**
     * @param context    宿主上下文
     * @param rowHost    行容器
     * @param remote     远端来源那座桥
     * @param mergedRows 合流列表的铺行器
     */
    MusicLibraryContent(Context context, LinearLayout rowHost, MusicRemoteBridge remote,
                         MusicLibraryMergedRows mergedRows) {
        this.context = context;
        this.rowHost = rowHost;
        this.remote = remote;
        this.mergedRows = mergedRows;
    }

    /** 灌一份本机曲库快照。 */
    void setSongs(List<LocalSong> list) {
        songs = list == null ? Collections.<LocalSong>emptyList() : list;
    }

    /**
     * 当前分类对应的分组表（A–Z 索引栏要它）。
     *
     * @return 分组表；当前分类不分组时是空表
     */
    List<LocalGrouping.Group> groups() {
        return groups;
    }

    /**
     * 当前是不是「歌手」那一片（A–Z 索引栏只在它下面出现）。
     *
     * @return true 表示在「歌手」页签下
     */
    boolean artistTab() {
        return tab == MusicLibraryPageView.TAB_ARTIST;
    }

    /**
     * 铺行。
     *
     * @param tab        当前分类（{@link MusicLibraryPageView#TAB_SONGS} 等）
     * @param night      当前是否夜间档
     * @param background 行底 drawable（按档取）
     * @param onGroup    点一个组做什么（进该组的详情页）
     */
    void render(int tab, boolean night, int background, final OnGroup onGroup) {
        if (rowHost == null) {
            return;
        }
        rowHost.removeAllViews();
        groups = Collections.emptyList();
        this.tab = tab;
        if (tab == MusicLibraryPageView.TAB_SONGS) {
            mergedRows.render(remote.merged(), night, background);
            MusicGlassInk.adapt(rowHost, night);
            return;
        }
        groups = groupsOf(tab);
        for (LocalGrouping.Group group : groups) {
            rowHost.addView(groupRow(group, background, night, onGroup));
        }
        MusicGlassInk.adapt(rowHost, night);
    }

    /** 当前分类对应的分组表。 */
    private List<LocalGrouping.Group> groupsOf(int index) {
        if (index == MusicLibraryPageView.TAB_ARTIST) {
            return LocalGrouping.byArtist(songs);
        }
        if (index == MusicLibraryPageView.TAB_ALBUM) {
            return LocalGrouping.byAlbum(songs);
        }
        if (index == MusicLibraryPageView.TAB_FOLDER) {
            return LocalGrouping.byFolder(songs);
        }
        return Collections.emptyList();
    }

    /** 一行组（渲染细节见 {@link MusicLibraryRows}）。 */
    private View groupRow(final LocalGrouping.Group group, int background, boolean night,
                          final OnGroup onGroup) {
        return MusicLibraryRows.groupRow(context, group, background, night,
                new MusicLibraryRows.OnRowAction() {
                    @Override
                    public void run(LocalGrouping.Group picked) {
                        if (onGroup != null) {
                            onGroup.onGroup(picked);
                        }
                    }
                });
    }

    /**
     * 点一个组做什么。
     */
    interface OnGroup {
        /**
         * 用户点了这个组。
         *
         * @param group 那一个组
         */
        void onGroup(LocalGrouping.Group group);
    }
}
