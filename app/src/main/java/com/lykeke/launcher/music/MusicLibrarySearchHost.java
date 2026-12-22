package com.lykeke.launcher.music;

import android.content.Context;

import android.view.View;
import android.widget.FrameLayout;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link MusicLibraryPageView} 卡在 500 行纯代码门槛上
 * （{@code check_thresholds.py}），而「造一个搜索页、把结果交回列表、收页交还焦点」
 * 是一段与「曲库现在显示什么分类」无关的话。搬出来之后页面只剩
 * {@link #open()} / {@link #close()} 两句。
 *
 * <p><b>为什么开在本页里而不是另起 Activity</b>：与分组详情页同一口径——
 * 它是「曲库里的搜索」，返回语义是「回到曲库页」（不是回桌面、也不是回音乐页）。
 * 另开一页要另写一遍打开 / 关闭 / 焦点交接 / 返回路由，
 *
 * <p><b>结果落在哪</b>：搜索页里点一首就起播，然后**自动收页**回到曲库——
 * 用户的心智是「找到这首、放给我听」，不是「留在结果里再看一遍」。
 *
 * <p><b>焦点交接</b>：收页之后焦点回搜索入口。搜索页被摘掉时焦点跟着它一起没了，
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibrarySearchHost {

    /** 内容区的承载（搜索页盖在它上面）。 */
    private final MusicCollectionTabs tabs;
    /** 搜索入口（收页后焦点交给它）。 */
    private final View entry;
    /** 起播出口（页面提供，宿主不认识控制器）。 */
    private final PlaySink sink;
    /** 当前曲库快照（每次开页都重新灌一份）。 */
    private final LibrarySource library;

    /** 当前开着的搜索页；null 表示没开。 */
    private MusicLibrarySearchPageView page;

    /**
     * 曲库快照的来源（页面实现）。
     */
    interface LibrarySource {
        /** 当前曲库快照。 */
        List<LocalSong> songs();
    }

    /**
     * 起播出口（页面实现）。
     */
    interface PlaySink {
        /** 用户选中了某一首。 */
        void play(LocalSong song);
    }

    /**
     * @param tabs    内容区承载（搜索页由它托管显隐）
     * @param entry   搜索入口（收页后焦点交给它）
     * @param sink    起播出口
     * @param library 曲库快照来源
     */
    MusicLibrarySearchHost(MusicCollectionTabs tabs, View entry, PlaySink sink,
                           LibrarySource library) {
        this.tabs = tabs;
        this.entry = entry;
        this.sink = sink;
        this.library = library;
    }

    /**
     * 开搜索页（已在开时零动作，不叠第二层）。
     *
     * <p>曲库快照在**开页那一刻**灌进去：曲库可能刚扫完新的一批，
     * 搜索页里读的必须是这一眼看到的那一份。
     */
    void open() {
        if (tabs == null || page != null) {
            return;
        }
        MusicLibrarySearchPageView created = new MusicLibrarySearchPageView(
                tabs.context(), new MusicLibrarySearchPageView.Host() {
                    @Override
                    public void onPlay(LocalSong song) {
                        close();
                        if (sink != null) {
                            sink.play(song);
                        }
                    }

                    @Override
                    public void onClose() {
                        close();
                    }
                });
        created.setLibrary(library == null
                ? Collections.<LocalSong>emptyList() : library.songs());
        page = created;
        tabs.showOverlay(created);
    }

    /**
     * 收搜索页，并把焦点交回搜索入口。
     *
     * <p>没开时零动作（连点两次返回不会把曲库页一起收掉）。
     */
    void close() {
        if (page == null) {
            return;
        }
        if (tabs != null) {
            tabs.hideOverlay(page);
        }
        page = null;
        if (entry != null) {
            entry.post(new Runnable() {
                @Override
                public void run() {
                    // 普通 requestFocus() 会直接返回 false，焦点落空、方向键在这页出不去。
                    entry.requestFocusFromTouch();
                }
            });
        }
    }

    /** 搜索页是否开着。 */
    boolean isOpen() {
        return page != null;
    }

    /** 当前搜索页；null 表示没开。 */
    View current() {
        return page;
    }

    /** 搜索入口控件（焦点链要它）；槽位不存在时是 null。 */
    View entryView() {
        return entry;
    }

    /** 内容区里给搜索页腾出来的槽位（页面造入口时用）。 */
    static FrameLayout slot(View root, int id) {
        View found = root == null ? null : root.findViewById(id);
        return found instanceof FrameLayout ? (FrameLayout) found : null;
    }

    /**
     *
     * <p><b>为什么这一步也搬进来</b>：{@link MusicLibraryPageView} 卡在 500 行纯代码门槛上，
     * 而「找槽位 → 造入口 → 接点击 → 建宿主」是一整段闭环，搬走之后页面只剩一句调用。
     *
     * @param context     宿主上下文
     * @param contentRoot 曲库页的布局根（入口槽位在里面）
     * @param tabs        内容区承载（搜索页由它托管显隐）
     * @param sink        起播出口
     * @param library     曲库快照来源
     * @return 装好的宿主（即使槽位不存在也返回一个不可用的实例，页面不必判空两遍）
     */
    static MusicLibrarySearchHost attach(Context context, View contentRoot,
                                         MusicCollectionTabs tabs, PlaySink sink,
                                         LibrarySource library) {
        final MusicLibrarySearchHost[] holder = new MusicLibrarySearchHost[1];
        FrameLayout slot = slot(contentRoot, com.lykeke.launcher.R.id.fl_music_library_search);
        View entry = null;
        if (slot != null && tabs != null) {
            entry = new MusicLibrarySearchEntry(context, new Runnable() {
                @Override
                public void run() {
                    if (holder[0] != null) {
                        holder[0].open();
                    }
                }
            });
            slot.addView(entry);
        }
        holder[0] = new MusicLibrarySearchHost(tabs, entry, sink, library);
        return holder[0];
    }
}
