package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;

/**
 *
 * <p><b>为什么单独一个类</b>：曲库页已经贴着 500 行门槛，而「开一页详情、
 * 收掉它、把焦点交回页签」是一段与曲库分类无关的话。抽出来之后曲库页只剩
 * 「进组时开详情页」这一句，细节（造页、接返回、焦点交接）有地方放。
 *
 * <p><b>为什么详情页开在曲库页里面</b>：它是「曲库里的某一组」，
 * 返回语义是「回到曲库页的那一片」（不是回桌面、也不是回音乐页）。
 * 另开一页要另写一遍打开 / 关闭 / 焦点交接 / 返回路由，
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicDetailHost {

    /** 详情页盖在曲库页内容区上（由 {@link MusicCollectionTabs} 管显隐）。 */
    private final MusicCollectionTabs tabs;
    /** 播放编排（详情页的播放 / 加入队列要走它）。 */
    private final MusicPageController controller;
    /** 曲库页（收掉详情页后要把焦点交回它的页签）。 */
    private final MusicLibraryPageView library;

    /**
     * @param tabs       曲库页内容区的承载
     * @param controller 播放编排；null 时详情页的播放 / 加入队列不生效
     * @param library    曲库页（焦点交回用）
     */
    MusicDetailHost(MusicCollectionTabs tabs, MusicPageController controller,
                    MusicLibraryPageView library) {
        this.tabs = tabs;
        this.controller = controller;
        this.library = library;
    }

    /**
     * 打开某一组的详情页。
     *
     * @param kind  {@link MusicDetailPageView#KIND_ALBUM} 等
     * @param group 那一组
     */
    void open(int kind, LocalGrouping.Group group) {
        if (group == null || tabs == null) {
            return;
        }
        MusicDetailPageView page = MusicDetailPageView.create(kind, context(),
                controller, tabs.favoriteStore());
        if (page == null) {
            return;
        }
        page.setGroup(group);
        page.setCloseRequest(new MusicDetailPageView.CloseRequest() {
            @Override
            public void run() {
                close();
            }
        });
        tabs.showDetail(page);
        page.takeFocus();
        // 内容区里最上面那个焦点站与页签行接上：
        // 用户在详情页里按 UP 能回到页签行（详情页的动作条在**下方**，
        // UP 本来就走到列表第一行，再往上才回到页签行）。
        tabs.linkTopToTabs(library);
    }

    /** 收回详情页，回到曲库页的那一片（页签还在原来的位置，列表也回到原来的内容）。 */
    void close() {
        if (tabs == null) {
            return;
        }
        tabs.showDetail(null);
        if (library != null) {
            // 焦点回到当前页签：详情页摘掉之后焦点跟着它一起没了。
            library.focusOnCurrentTab();
        }
    }

    /**
     * 详情页开着吗？开着就收掉它（含焦点交还）并返回 true。
     *
     * 走到曲库页那一支时，先问曲库页内部还有没有一层开着（搜索页 → 详情页 → 歌单内部层）；
     * 详情页的收起不只有 {@code showDetail(null)}，还要把焦点交回当前页签（{@link #close()} 管这两件）。
     */
    boolean closeIfOpen() {
        if (tabs == null || tabs.currentDetail() == null) {
            return false;
        }
        close();
        return true;
    }

    /** 把焦点交回当前那一片页签。 */
    void focusOnCurrentTab() {
        if (library != null) {
            library.focusOnCurrentTab();
        }
    }

    /**
     * 曲库自己那一块内容的第一行（页签行 DOWN 落点用）。
     *
     * <p><b>为什么需要</b>：页签行与内容区之间的焦点链要有一条明确的边——
     * 页签行按 DOWN 进内容区，内容区顶那一行按 UP 回页签行。
     * 曲库自己的行是整行一个焦点站（{@link MusicLibraryRows}），
     * 所以第一行本身就是那个焦点站。
     *
     * @return 第一行的正文站；当前没有行时返回 null
     */
    View firstLibraryRow() {
        return library == null ? null : library.firstLibraryRow();
    }

    /** 宿主上下文（造详情页用）。 */
    private Context context() {
        return tabs == null ? null : tabs.context();
    }
}
