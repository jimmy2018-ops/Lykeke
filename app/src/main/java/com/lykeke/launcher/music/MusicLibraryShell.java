package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 * 曲库页的**壳**：左侧竖向导航 + 4 个分类页签 + 「全部播放 + N 首」行
 *
 * <p><b>为什么单独一个类</b>：曲库页已经守着 500 行门槛（{@code check_thresholds}
 * 按纯代码行算），而这三件东西与「曲库里现在是什么内容」是两条互不相干的事：
 * 壳只管**摆哪几件、当前是哪一件**，
 * 页面只管**摆什么内容、点了做什么**。
 * 壳做成一个类之后，页面从 645 行回到 500 行以内，
 * 且「页签只在曲库项下出现」「当前项有竖条」这些口径只有一处。
 *
 * <p><b>三件的分工</b>：
 * <ul>
 *   <li><b>左侧导航</b>（4 项）：曲库 / 收藏 / 歌单 / 最近——「去哪一块」；</li>
 *   <li><b>分类页签</b>（4 片）：歌曲 / 专辑 / 歌手 / 文件夹
 *       ——「这一块里按什么分类看」，<b>只在「曲库」项下出现</b>；</li>
 *   <li><b>全部播放行</b>：按当前列表顺序起播——<b>只在「曲库」项下出现</b>。</li>
 * </ul>
 *
 * <p><b>零新增色值</b>：全部走 {@code sg_*} 双档令牌。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibraryShell {

    /** 左侧竖向导航。 */
    private final MusicLibraryNavRail navRail;
    /** 4 个分类页签。 */
    private final TextView[] tabs;
    /** 全部播放行。 */
    private final MusicLibraryPlayAllRow playAllRow;
    /** 页签行的容器。 */
    private final LinearLayout tabBar;
    /** 内容区标题。 */
    private final TextView title;

    /** 当前分类（只在「曲库」项下有意义）。 */
    private int tab = MusicLibraryPageView.TAB_SONGS;
    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * 造壳并挂进布局。
     *
     * @param context 宿主上下文
     * @param root    布局根
     * @param onNav   左侧导航选了第几项
     * @param onTab   页签焦点落在第几片
     * @param onPlay  「全部播放」被点了
     */
    MusicLibraryShell(Context context, View root, final NavPick onNav, final TabPick onTab,
                      final PlayPick onPlay) {
        title = root.findViewById(R.id.tv_music_library_title);
        tabBar = root.findViewById(R.id.ll_music_library_tabs);
        navRail = buildRail(context, root, onNav);
        tabs = buildTabs(context, onTab);
        playAllRow = buildPlayAll(context, root, onPlay);
    }

    /** 造左侧导航（四项）。 */
    private MusicLibraryNavRail buildRail(Context context, View root, final NavPick onNav) {
        FrameLayout host = root.findViewById(R.id.fl_music_library_nav);
        if (host == null) {
            return null;
        }
        MusicLibraryNavRail rail = new MusicLibraryNavRail(context, new MusicLibraryNavRail.PickListener() {
            @Override
            public void pick(int index) {
                if (onNav != null) {
                    onNav.pickNav(index);
                }
            }
        });
        host.addView(rail, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return rail;
    }

    /** 造 4 个分类页签（歌曲 / 专辑 / 歌手 / 文件夹）。 */
    private TextView[] buildTabs(Context context, final TabPick onTab) {
        String[] labels = new String[MusicLibraryPageView.TAB_COUNT];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = MusicLibraryTabChips.label(context, i);
        }
        return MusicLibraryTabChips.build(context, tabBar, labels,
                R.drawable.bg_music_library_row_day, new MusicLibraryTabChips.TabPick() {
                    @Override
                    public void pick(int index) {
                        if (onTab != null) {
                            onTab.pickTab(index);
                        }
                    }
                });
    }

    /** 造「全部播放 + N 首」行。 */
    private MusicLibraryPlayAllRow buildPlayAll(Context context, View root, final PlayPick onPlay) {
        LinearLayout host = root.findViewById(R.id.ll_music_library_playall);
        if (host == null) {
            return null;
        }
        MusicLibraryPlayAllRow row = new MusicLibraryPlayAllRow(context,
                new MusicLibraryPlayAllRow.OnPlay() {
                    @Override
                    public void onPlayAll() {
                        if (onPlay != null) {
                            onPlay.playAll();
                        }
                    }
                });
        host.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /**
     * 按当前导航项刷一遍「壳」：标题文案、页签行显隐、全部播放行显隐。
     *
     * <p><b>页签与全部播放行只在「曲库」项下出现</b>：
     * 收藏 / 歌单 / 最近是**另一块内容**，它们内部不再分那四类，
     * 留着页签只会让用户以为「收藏里也能按专辑看」。
     */
    void applyChrome() {
        boolean library = isLibrary();
        if (title != null) {
            title.setText(titleResOf(navItem()));
        }
        if (tabBar != null) {
            tabBar.setVisibility(library ? View.VISIBLE : View.GONE);
        }
        if (playAllRow != null) {
            playAllRow.setVisibility(library ? View.VISIBLE : View.GONE);
        }
        syncTabLook();
    }

    /** 当前导航项是不是「曲库」。 */
    boolean isLibrary() {
        return navRail == null || navRail.currentItem() == MusicLibraryNavRail.ITEM_LIBRARY;
    }

    /** 当前导航项的下标。 */
    int navItem() {
        return navRail == null ? MusicLibraryNavRail.ITEM_LIBRARY : navRail.currentItem();
    }

    /** 切到某个导航项（代码驱动，比如「加入歌单」跳到歌单项）。 */
    void setNavItem(int index) {
        if (navRail != null) {
            navRail.setCurrentItem(index);
        }
    }

    /** 导航项 → 内容区标题（与左侧当前项同名）。 */
    private static int titleResOf(int navItem) {
        switch (navItem) {
            case MusicLibraryNavRail.ITEM_FAVORITE:
                return R.string.music_library_tab_favorite;
            case MusicLibraryNavRail.ITEM_PLAYLIST:
                return R.string.music_library_tab_playlist;
            case MusicLibraryNavRail.ITEM_RECENT:
                return R.string.music_library_tab_recent;
            default:
                return R.string.music_library_title;
        }
    }

    /** 当前分类（只在「曲库」项下有意义）。 */
    int currentTab() {
        return tab;
    }

    /** 切到某一类分类。 */
    void setTab(int index) {
        tab = index;
        syncTabLook();
    }

    /** 当前那一片页签的控件。 */
    View currentTabView() {
        return MusicLibraryTabChips.currentChip(tabs, tab);
    }

    /** 页签行最左那一片（LEFT 回导航的落点）。 */
    View leftmostTabView() {
        return MusicLibraryTabChips.currentChip(tabs, 0);
    }

    /** 页签行最右那一片（RIGHT 进「全部播放」行的落点）。 */
    View rightmostTabView() {
        return MusicLibraryTabChips.currentChip(tabs, tabs.length - 1);
    }

    /** 左侧导航的当前项（内容区往上的落点 / RIGHT 进内容区的落点）。 */
    View navItemView() {
        return navRail == null ? null : navRail.currentItemView();
    }

    /**
     * 当前这一块的**顶部锚点**（内容区往上是它）。
     *
     * <p>口径（派单 §2）：导航项是「曲库」→ 锚点是页签行当前那一片；
     * 导航项是「收藏 / 歌单 / 最近」→ 页签行不显示，锚点改成左侧导航的当前项
     * （否则「内容区里按 UP 回顶部」就没有落点，焦点会掉到桌面）。
     */
    View topAnchorView() {
        if (isLibrary()) {
            View tabView = currentTabView();
            if (tabView != null) {
                return tabView;
            }
        }
        return navItemView();
    }

    /** 焦点交给左侧导航的当前项。 */
    void focusCurrent() {
        if (navRail != null) {
            navRail.focusCurrent();
        }
    }

    /** 全部播放行右边的「N 首」。 */
    void setCount(int songs) {
        if (playAllRow != null) {
            playAllRow.setCount(songs);
        }
    }

    /**
     *
     * @param res 计数文案的 res id
     */
    void setCountLabel(int res) {
        if (playAllRow != null) {
            playAllRow.setCountLabel(res);
        }
    }

    /** 全部播放行（焦点落点用）。 */
    View playAllView() {
        return playAllRow;
    }

    /** 按日夜档刷一遍整壳。 */
    void applyNight(boolean isNight) {
        night = isNight;
        if (navRail != null) {
            navRail.applyNight(night);
        }
        if (playAllRow != null) {
            playAllRow.applyLook(night);
        }
        syncTabLook();
    }

    /**
     * 按当前焦点把 4 个分类片重画一遍（选中态跟着焦点走）。
     *
     * <p><b>选中态跟着焦点走</b>：焦点落在哪一片，那一片就是选中样式
     * （选中底 + 主文字色），其余各片是常态底 + 次文字色。
     */
    private void syncTabLook() {
        MusicLibraryTabChips.syncLook(tabs, MusicLibraryTabChips.focusedIndex(tabs, tab),
                night, rowBackgroundRes(), selectedTabBackground());
    }

    /** 当前档的行底 drawable（近透明三层 + 焦点框）。 */
    private int rowBackgroundRes() {
        return night ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day;
    }

    /** 选中分类片的底：强调底那一支（sg_accent_soft_*）。 */
    private int selectedTabBackground() {
        return night ? R.drawable.bg_music_library_selected_night
                : R.drawable.bg_music_library_selected_day;
    }

    /**
     * 「左侧导航选了第几项」的回调。
     *
     * 本接口与 {@link TabPick} 原来都叫 {@code pick(int)}，
     * 而 {@code MusicLibraryScene.Wiring} <b>同时继承两者</b>——
     * Java 里两个同名同参的方法只能有<b>一个</b>实现，
     * 于是导航轨的 {@code onNav.pick(1)}（收藏）直接落进了页签那条分支，
     * 变成「切到第 1 类（专辑）」，页面根本不动。
     * 实测症状：点曲库页竖轨的收藏 / 歌单 / 最近，左侧竖条跟着走，
     * 但内容区一动不动（dump 里页签行还亮着、标题还是「曲库」）。
     * <b>两套下标空间本来就该各叫各的名字</b>，靠重载省一个名字是错的。
     */
    interface NavPick {
        /** @param index 导航项下标（{@link MusicLibraryNavRail#ITEM_LIBRARY} 等） */
        void pickNav(int index);
    }

    /** 「页签焦点落在第几片」的回调（名字与 {@link NavPick} 分开，理由见那边）。 */
    interface TabPick {
        /** @param index 片的下标（{@link MusicLibraryPageView#TAB_SONGS} 等） */
        void pickTab(int index);
    }

    /** 「全部播放被点了」的回调。 */
    interface PlayPick {
        /** 按当前列表顺序起播。 */
        void playAll();
    }
}
