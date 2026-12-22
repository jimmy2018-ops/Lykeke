package com.lykeke.launcher.music;

import java.util.Collections;
import java.util.List;

/**
 * {@link MusicLibraryPageView} 抽出）。
 *
 * <p><b>它管的是「用户现在在看哪一块」</b>：
 * <ul>
 *   <li>左侧竖向导航四项（曲库 / 收藏 / 歌单 / 最近）；</li>
 *   <li>「曲库」项下的四个分类页签（歌曲 / 专辑 / 歌手 / 文件夹）；</li>
 *   <li>切块之后该显隐哪几片（页签行 / 全部播放行）与该显示哪一块内容。</li>
 * </ul>
 *
 * <p><b>为什么抽出来</b>：曲库页卡在 500 行纯代码门槛，而这一整套
 * 「导航项 → 内容块」的映射与「曲库里现在是什么内容」是两条互不相干的话。
 *
 * <p><b>页签只在「曲库」项下出现</b>（§8.11.1）：
 * 收藏 / 歌单 / 最近是<b>另一块内容</b>，它们内部不再分那四类。
 *
 * <p><b>分层</b>：本类只 import {@code java.util} 与本包的 UI 类。
 */
final class MusicLibraryNavigator {

    /** 壳（导航轨 / 页签行 / 全部播放行）。 */
    private final MusicLibraryShell shell;

    /** 嵌入页的承载（收藏 / 歌单 / 最近）。 */
    private final MusicCollectionTabs tabs;

    /** 曲库页（切块之后要把焦点与顶部锚点接回去）。 */
    private final MusicLibraryPageView page;

    /**
     * @param shell 壳
     * @param tabs  嵌入页的承载；可为 {@code null}
     * @param page  曲库页
     */
    MusicLibraryNavigator(MusicLibraryShell shell, MusicCollectionTabs tabs,
                          MusicLibraryPageView page) {
        this.shell = shell;
        this.tabs = tabs;
        this.page = page;
    }

    /**
     * 左侧导航选了第几项。
     *
     * @param index 导航项下标（{@link MusicLibraryNavRail#ITEM_LIBRARY} 等）
     */
    void onNavPicked(int index) {
        selectNavItem(index);
    }

    /**
     * 切到左侧导航的第几项（**包内可见**：debug 取证页要用它切项拍图）。
     *
     * <p>四项的分工（派单 §1.1 / §1.3）：曲库项显示 4 个分类页签 + 全部播放行 + 曲库自己的列表；
     * 收藏 / 歌单 / 最近三项显示各自那一页的内容（沿用早期迭代的实现，不重写业务与行渲染）。
     *
     * @param index 导航项下标
     */
    void selectNavItem(int index) {
        new Throwable("R332PROBE selectNavItem " + index).printStackTrace();
        // **导航轨的当前项也要跟着走**（竖条与文字色都靠它）。
        // 用户点某一项时轨子自己已经切过了，这一句是给**代码驱动**的那条路用的
        // （「加入歌单」跳到歌单项 / debug 取证页拍图）。
        if (shell != null) {
            shell.setNavItem(index);
        }
        if (index == MusicLibraryNavRail.ITEM_LIBRARY) {
            showLibrary();
            return;
        }
        showCollection(collectionTabOf(index));
    }

    /** 左侧导航项 → 内容区标识（{@code TAB_FAVORITE} 等）。 */
    private static int collectionTabOf(int navItem) {
        if (navItem == MusicLibraryNavRail.ITEM_FAVORITE) {
            return MusicLibraryPageView.TAB_FAVORITE;
        }
        if (navItem == MusicLibraryNavRail.ITEM_PLAYLIST) {
            return MusicLibraryPageView.TAB_PLAYLIST;
        }
        return MusicLibraryPageView.TAB_RECENT;
    }

    /** 切到「曲库」项：显示 4 个分类页签与曲库自己的列表。 */
    private void showLibrary() {
        if (shell == null) {
            return;
        }
        shell.setTab(MusicLibraryPageView.TAB_SONGS);
        if (tabs != null) {
            tabs.showForTab(MusicLibraryPageView.TAB_SONGS);
            tabs.linkTopToTabs(page);
        }
        shell.applyChrome();
        page.refresh();
    }

    /**
     * 切到「收藏 / 歌单 / 最近」项：显示那一页的内容，**不显示分类页签**。
     *
     * <p><b>为什么页签只在「曲库」项下出现</b>：那四片说的是
     * 「这一块里按什么分类看」（歌曲 / 专辑 / 歌手 / 文件夹），
     * 而收藏 / 歌单 / 最近是**另一块内容**——它们是「曲库里收藏的歌」、
     * 「我建的歌单」、「最近听过的」，每一块内部不再分这四类。
     * 页签留着只会让用户以为「收藏里也能按专辑看」。
     *
     * @param which {@link MusicLibraryPageView#TAB_FAVORITE} 等
     */
    void showCollection(int which) {
        if (shell == null) {
            return;
        }
        if (tabs != null) {
            tabs.showForTab(which);
            tabs.linkTopToTabs(page);
        }
        shell.applyChrome();
        page.refresh();
    }

    /**
     * 切到某一类分类（只在「曲库」项下有意义）。
     *
     * @param index 分类下标
     */
    void selectTab(int index) {
        if (shell == null || index < 0 || index >= MusicLibraryPageView.TAB_COUNT) {
            return;
        }
        if (index == shell.currentTab() && shell.isLibrary()) {
            // 已经在这一片上了（例如焦点来回走）：只刷一次外观，不重画内容。
            return;
        }
        shell.setTab(index);
        page.refresh();
    }

    /** 当前分类。 */
    int currentTab() {
        return shell == null ? MusicLibraryPageView.TAB_SONGS : shell.currentTab();
    }

    /** 空表（防御性：调用方忘了判空时用它）。 */
    static List<LocalGrouping.Group> emptyGroups() {
        return Collections.emptyList();
    }
}
