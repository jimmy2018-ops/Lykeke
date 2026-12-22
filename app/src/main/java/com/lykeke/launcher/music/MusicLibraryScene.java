package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么抽出来</b>：曲库页卡在 500 行纯代码门槛上（{@code check_thresholds.py}），
 * 而「捡视图 → 造壳 → 造嵌入页 → 造搜索入口与索引栏」这一串只做一次，
 * 且与「用户按了什么」无关。搬出来之后页面只剩构造与事件两段。
 *
 * <p><b>为什么不拆成几个类各造一件</b>：这五件之间有**顺序依赖**——
 * 壳要先有（嵌入页的焦点链要问顶部锚点）、嵌入页要有（搜索页盖在它上面）、
 * 索引栏最后造（它要按列表的行下标跳转）。顺序约束拆到几个类里就只能靠文档，
 * 而文档会失守；一次倒序就是「搜索页盖不住列表」那种错。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibraryScene {

    /** inflate 出来的布局根（整页底色要画在它身上）。 */
    final View contentRoot;
    /** 曲库自己的行容器。 */
    final LinearLayout rowHost;
    /** 曲库自己的列表（ScrollView，本类内部按类型用）。 */
    final View listBox;
    /** 状态卡。 */
    final MusicLibraryStatePanel statePanel;
    /** 壳：左侧导航 + 4 页签 + 全部播放行。 */
    final MusicLibraryShell shell;
    /** 「收藏 / 歌单 / 最近」三页的承载。 */
    final MusicCollectionTabs collectionTabs;
    /** 顶部搜索入口（槽位不存在时是 null）。 */
    final MusicLibrarySearchEntry searchEntry;
    /** 「歌手」页签右侧的 A–Z 索引栏（内容区不存在时是 null）。 */
    final MusicAzRail azRail;
    /** 返回占位与重扫出口。 */
    final View backButton;
    final View rescanButton;
    /** 搜索页的开 / 收。 */
    final MusicLibrarySearchHost searchHost;

    private MusicLibraryScene(LinearLayout page, Context ctx, Wiring lib) {
        contentRoot = page.getChildCount() > 0 ? page.getChildAt(0) : page;
        rowHost = page.findViewById(R.id.ll_music_library_rows);
        ScrollView scroller = page.findViewById(R.id.sv_music_library_list);
        listBox = scroller;
        statePanel = new MusicLibraryStatePanel(contentRoot);
        rescanButton = statePanel.rescanButton();
        backButton = page.findViewById(R.id.btn_music_library_back);
        shell = new MusicLibraryShell(ctx, contentRoot, lib, lib, lib);
        collectionTabs = buildTabs(page, ctx, lib);
        searchHost = MusicLibrarySearchHost.attach(ctx, contentRoot, collectionTabs, lib, lib);
        searchEntry = searchHost.entryView() instanceof MusicLibrarySearchEntry
                ? (MusicLibrarySearchEntry) searchHost.entryView() : null;
        FrameLayout body = MusicCollectionTabs.contentOf(contentRoot);
        azRail = body == null || scroller == null
                ? null : MusicAzRail.attach(body, rowHost, scroller);
    }

    /**
     * 铺整个骨架（唯一入口）。
     *
     * @param page 曲库页（构造里已经 inflate 过布局）
     * @param ctx  宿主上下文
     * @param lib  骨架要回调的那几件事
     * @return 装好的骨架
     */
    static MusicLibraryScene build(LinearLayout page, Context ctx, Wiring lib) {
        return new MusicLibraryScene(page, ctx, lib);
    }

    /** inflate 布局并返回布局根（页面构造第一步）。 */
    static View inflate(LinearLayout page, Context ctx) {
        LayoutInflater.from(ctx).inflate(R.layout.page_music_library, page, true);
        return page.getChildCount() > 0 ? page.getChildAt(0) : page;
    }

    /** 造嵌入的三页（收藏 / 歌单 / 最近）并接上起播出口。 */
    private static MusicCollectionTabs buildTabs(LinearLayout page, Context ctx, final Wiring lib) {
        View root = page.getChildCount() > 0 ? page.getChildAt(0) : page;
        FrameLayout content = MusicCollectionTabs.contentOf(root);
        if (content == null) {
            return null;
        }
        View rows = page.findViewById(R.id.ll_music_library_rows);
        View list = page.findViewById(R.id.sv_music_library_list);
        MusicCollectionTabs tabs = new MusicCollectionTabs(ctx, content, list,
                new MusicLibraryStatePanel(root).card(), rows,
                MusicStores.favorites(ctx), MusicStores.playlists(ctx),
                MusicStores.recents(ctx));
        tabs.linkTopToTabs(asPage(page));
        tabs.bindPlay(new MusicCollectionTabs.PlayByPath() {
            @Override
            public void onPlayRequested(LocalSong song) {
                lib.onPlayRequested(song);
            }
        });
        return tabs;
    }

    /** 页面本体（{@link MusicLibraryPageView}）；{@code linkTopToTabs} 要它的类型。 */
    private static MusicLibraryPageView asPage(LinearLayout page) {
        return page instanceof MusicLibraryPageView ? (MusicLibraryPageView) page : null;
    }

    /**
     * 骨架要回调给页面的那几件事（页面实现；骨架不认它的其余部分）。
     *
     * <p>五个父接口都是既有回调的形状，本类只是把「谁实现它们」收窄到 {@link Wiring}——
     * 于是骨架不必认识 {@code MusicLibraryPageView}，页面也不必把五个接口各写一遍。
     */
    interface Wiring extends MusicLibraryShell.NavPick, MusicLibraryShell.TabPick,
            MusicLibraryShell.PlayPick, MusicLibrarySearchHost.PlaySink,
            MusicLibrarySearchHost.LibrarySource {

        /** 嵌入页（收藏 / 歌单 / 最近）里点了某一首。 */
        void onPlayRequested(LocalSong song);
    }
}
