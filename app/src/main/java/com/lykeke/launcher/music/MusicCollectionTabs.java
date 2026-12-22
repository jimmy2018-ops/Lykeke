package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;

import java.util.List;

/**
 *
 * <p><b>它管的是「内容区里此刻显示哪一块」</b>：曲库自己的列表、收藏页、歌单页、
 * 最近播放页、以及盖在上面的分组详情页（专辑 / 艺人 / 文件夹）。
 *
 * <p><b>为什么单独一个类</b>：曲库页本身已经贴着 500 行门槛，而「把几块内容互斥显隐、
 * 切页时把焦点交给那一页」是一整套与曲库分类无关的事。写在曲库页里就是曲库页再涨一百行，
 * 且两种内容混在同一批方法里，谁也说不清哪段管哪边。
 *
 * <p><b>嵌入而不是各开一页</b>：派单 §3.2 明写「入口：曲库页加页签」——
 * 它们是曲库页的分类片，与「歌曲 / 专辑 / 歌手 / 文件夹」并排。左右键在七片之间走，
 * 焦点落在哪一片就显示哪一类。
 *
 * <p><b>互斥显隐</b>：任何时刻只显示一块。两层都是 {@code MATCH_PARENT}，
 * 同时画会互相透出来（曲库页背景是近透明的，底下那层整块透出来，看着像布局坏了
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicCollectionTabs {

    /** 内容区（曲库页的 FrameLayout）：各页嵌在这里。 */
    private final FrameLayout host;
    /** 曲库自己的列表（切到别的页时藏起来）。 */
    private final View libraryList;
    /** 曲库自己的状态块（切到别的页时藏起来）。 */
    private final View libraryState;
    /** 曲库自己的行容器（详情页进来时那一层要藏）。 */
    private final View libraryRows;
    /** 收藏页。 */
    private final MusicFavoritesPageView favorites;
    /** 歌单页。 */
    private final MusicPlaylistsPageView playlists;
    private final MusicRecentPageView recent;
    /** 当前盖在内容区上面的详情页（null 表示没有）。 */
    private View detail;
    /**
     * 上一拍 {@link #show(View)} 显示的那一块（null = 曲库自己的列表）。
     *
     * {@link #showOverlay(View)} 把四块（曲库列表 / 状态块 / 行容器 / 嵌入式三页）
     * 全藏了，浮层收起来时必须按「当时显示的是哪一块」还原；
     * 只把 {@code libraryList} 置 VISIBLE 会把「收藏」页上的「曲库列表」
     * 也翻出来（两块同时亮着）。
     */
    private View shown;
    /**
     *
     * <p>与 {@link #detail} 分开：详情页是「曲库里的某一组」（它的返回回到页签），
     * 浮层是「曲库里的一个动作页」（返回回到曲库列表）。两件的显隐复位时机不同，
     * 合成一个字段会让「收搜索页」把详情页一起清掉。
     */
    private View overlay;
    /** 歌单的真相（加曲用）。 */
    private final PlaylistStore playlistStore;
    /** 收藏的真相（收藏 / 取消收藏用）。 */
    private final FavoriteStore favoriteStore;
    private final RecentStore recentStore;
    /** 宿主上下文（造详情页用）。 */
    private final Context context;

    /**
     * @param context      宿主上下文
     * @param host         内容区（曲库页的 FrameLayout）
     * @param libraryList  曲库自己的列表
     * @param libraryState 曲库自己的状态块
     * @param libraryRows  曲库自己的行容器
     * @param favoriteStore 收藏的真相；null 时收藏页显示错误态
     * @param playlistStore 歌单的真相；null 时歌单页显示错误态
     * @param recentStore  最近播放的真相；null 时最近播放页显示错误态
     */
    MusicCollectionTabs(Context context, FrameLayout host, View libraryList, View libraryState,
                        View libraryRows, FavoriteStore favoriteStore, PlaylistStore playlistStore,
                        RecentStore recentStore) {
        this.host = host;
        this.libraryList = libraryList;
        this.libraryState = libraryState;
        this.libraryRows = libraryRows;
        this.playlistStore = playlistStore;
        this.favoriteStore = favoriteStore;
        this.recentStore = recentStore;
        this.context = context;
        this.favorites = new MusicFavoritesPageView(context, favoriteStore);
        this.playlists = new MusicPlaylistsPageView(context, playlistStore);
        this.recent = new MusicRecentPageView(context, recentStore);
        // 嵌进曲库页时本页不出标题与分隔线——那两件由曲库页出（页签行已经在上面了）。
        favorites.setChromeVisible(false);
        playlists.setChromeVisible(false);
        // **最近播放页要出自己的标题**（与收藏 / 歌单不同）：
        // 收藏 / 歌单的内容就是「曲库的一个分类」，标题是「收藏」「歌单」——
        // 页签上已经写着这两个字，再写一遍是重复；
        // 最近播放**不是曲库的一个分类**（它是按播放时间排的），
        // 页签上的「最近」两个字不足以说明「这是最近播放、按倒序、最多 50 首」，
        // 那一行副标题必须有个主标题顶着。所以它用**自己那份版式**
        // （page_music_detail.xml：标题 + 副标题 + 列表 + 底部动作条）。
        recent.setChromeVisible(true);
        addToHost(favorites);
        addToHost(playlists);
        addToHost(recent);
    }

    /** 把一页加进内容区（默认隐藏，靠显隐切换）。 */
    private void addToHost(View page) {
        if (host == null) {
            return;
        }
        host.addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        page.setVisibility(View.GONE);
    }

    /** 收藏页。 */
    MusicFavoritesPageView favorites() {
        return favorites;
    }

    /** 歌单页。 */
    MusicPlaylistsPageView playlists() {
        return playlists;
    }

    /** 最近播放页。 */
    MusicRecentPageView recent() {
        return recent;
    }

    /**
     * 切到某一页（收藏 / 歌单 / 最近），并把曲库自己的列表与状态块藏起来。
     *
     * @param page 要显示的那页；null 表示回到曲库自己的内容
     */
    void show(View page) {
        shown = page;
        if (libraryList != null) {
            libraryList.setVisibility(page == null ? View.VISIBLE : View.GONE);
        }
        if (libraryState != null) {
            libraryState.setVisibility(page == null ? View.VISIBLE : View.GONE);
        }
        if (favorites != null) {
            favorites.setVisibility(page == favorites ? View.VISIBLE : View.GONE);
        }
        if (playlists != null) {
            playlists.setVisibility(page == playlists ? View.VISIBLE : View.GONE);
        }
        if (recent != null) {
            recent.setVisibility(page == recent ? View.VISIBLE : View.GONE);
        }
    }

    /** 三页都收到曲库快照（按 path 查元数据用）。 */
    void setLibrary(List<LocalSong> songs) {        if (favorites != null) {
            favorites.setLibrary(songs);
        }
        if (playlists != null) {
            playlists.setLibrary(songs);
        }
        if (recent != null) {
            recent.setLibrary(songs);
        }
    }

    /** 三页都重读一次（收藏 / 歌单 / 最近在别处被改过之后）。 */
    void reload() {
        if (favorites != null) {
            favorites.reload();
        }
        if (playlists != null) {
            playlists.reload();
        }
        if (recent != null) {
            recent.reload();
        }
    }

    /**
     * 收藏页的起播出口：按 path 在曲库里找下标，找不到就不动。
     *
     * @param listener 宿主提供的起播动作
     */
    void bindPlay(final PlayByPath listener) {
        if (favorites != null) {
            favorites.setPlayRequest(new MusicFavoritesPageView.PlayRequest() {
                @Override
                public void onPlayRequested(LocalSong song) {
                    if (song != null && listener != null) {
                        listener.onPlayRequested(song);
                    }
                }
            });
        }
        if (playlists != null) {
            playlists.setPlayRequest(new MusicPlaylistsPageView.PlayRequest() {
                @Override
                public void onPlayRequested(LocalSong song) {
                    if (song != null && listener != null) {
                        listener.onPlayRequested(song);
                    }
                }
            });
            // 选单模式：用户为某一首选中了一条歌单 → 真的加进去。
            playlists.setPickRequest(new MusicPlaylistsPageView.PickRequest() {
                @Override
                public void onPlaylistPicked(Playlist playlist, String path) {
                    addTrackTo(playlist.id, path);
                }
            });
        }
        if (recent != null) {
            recent.setPlayRequest(new MusicRecentPageView.PlayRequest() {
                @Override
                public void onPlayRequested(LocalSong song) {
                    if (song != null && listener != null) {
                        listener.onPlayRequested(song);
                    }
                }
            });
        }
    }

    /**
     * 曲库自己的列表里起播了一首：最近播放页要跟着变。
     *
     * <p><b>为什么这里要主动刷</b>：「最近播放」是**在播放器真的出声那一刻**记下的
     * （{@code onTrack}），而那一拍走的是控制器回调——回调里刷列表会把正在
     * 渲染的列表重画一次（用户看到列表跳一下）。
     * 这里在用户点完之后再刷一次：顺序对了，画面也稳。
     */
    void onLibraryPlayed() {
        if (recent != null) {
            recent.reload();
        }
    }

    /**
     * 把某一首加进某条歌单。
     *
     * <p><b>数据只走 {@link PlaylistStore}</b>（{@code addTrack}）——页与控件不自己改表。
     * 对内置「喜欢」而言，加曲就是收藏（Store 内部已分流）。
     *
     * @param playlistId 目标歌单 id
     * @param path       曲目路径
     * @return true 表示真的加进去了（已在里面返回 false）
     */
    boolean addTrackTo(String playlistId, String path) {
        if (playlistStore == null || playlistId == null || path == null) {
            return false;
        }
        boolean added = playlistStore.addTrack(playlistId, path);
        reload();
        return added;
    }

    /**
     * 收藏 / 取消收藏这一首。
     *
     * <p>状态问 {@link FavoriteStore}（{@code toggle}），页自己不算——
     *
     * @param song 曲目
     */
    void toggleFavorite(LocalSong song) {
        if (song == null || song.path == null || favoriteStore == null) {
            return;
        }
        favoriteStore.toggle(song.path);
        // 收藏页与歌单页读的是同一份收藏，改完要让它们跟着变。
        reload();
    }

    /**
     *
     * <p><b>为什么拿它当 toggle 片名的依据</b>：曲库行尾的「收藏」片是 toggle，
     * 已收藏时再点一次会**取消收藏**，片子却一直写着「收藏」（矛盾）。
     * 状态问 {@link FavoriteStore}（{@code isFavorite}），页自己不算。
     *
     * @param song 曲目
     * @return 已收藏时为 true
     */
    boolean isFavorite(LocalSong song) {
        return favoriteStore != null && song != null && song.path != null
                && favoriteStore.isFavorite(song.path);
    }

    /**
     * 进入选单模式：为某一首挑一条歌单。
     *
     * @param path 要加入的曲目路径
     */
    void startPicking(String path) {
        if (playlists != null) {
            playlists.startPicking(path);
        }
    }


    /**
     * 打开一个分组详情页（专辑 / 艺人 / 文件夹）。
     *
     * <p><b>详情页盖在内容区上面</b>：把曲库自己的列表、状态块与当前那一块页签内容
     * 全藏起来，只留详情页。用户看到的就是「进了一个组」。
     *
     * @param detailPage 详情页；null 表示退回上一级
     */
    void showDetail(View detailPage) {
        View previous = detail;
        detail = detailPage;
        if (detail != null) {
            if (libraryList != null) {
                libraryList.setVisibility(View.GONE);
            }
            if (libraryState != null) {
                libraryState.setVisibility(View.GONE);
            }
            if (libraryRows != null) {
                libraryRows.setVisibility(View.GONE);
            }
            hideEmbedded();
            addToHost(detail);
            detail.setVisibility(View.VISIBLE);
            return;
        }
        // 退回：把详情页摘掉，内容区回到「曲库自己的列表」这一档（由调用方决定显示哪一块页签）。
        //
        // **顺序要紧**：先把上一页摘掉，再把字段清空——
        // 写成「先清字段再摘」的话，`previous` 已经是 null，那一页就永远摘不掉，
        // 它还挂在内容区里（下一层），两块内容叠着画。
        if (previous != null && host != null) {
            host.removeView(previous);
        }
        if (libraryList != null) {
            libraryList.setVisibility(View.VISIBLE);
        }
        if (libraryRows != null) {
            libraryRows.setVisibility(View.VISIBLE);
        }
    }

    /** 三块嵌入页全部藏起来（详情页在上面时）。 */
    private void hideEmbedded() {
        if (favorites != null) {
            favorites.setVisibility(View.GONE);
        }
        if (playlists != null) {
            playlists.setVisibility(View.GONE);
        }
        if (recent != null) {
            recent.setVisibility(View.GONE);
        }
    }

    /** 当前盖在内容区上面的详情页（null 表示没有）。 */
    View currentDetail() {
        return detail;
    }

    /** 歌单页内部还有一层吗（歌单详情 / 选单模式）：有就收掉它，返回 true（BACK 路由用）。 */
    boolean closePlaylistInnerLayer() {
        return playlists != null && playlists.closeInnerLayer();
    }

    /** 最近播放的真相（详情页 / 宿主偶尔要读）。 */
    RecentStore recentStore() {
        return recentStore;
    }

    /** 收藏的真相（详情页要用）。 */
    FavoriteStore favoriteStore() {
        return favoriteStore;
    }

    /** 宿主上下文（详情页造页用）。 */
    Context context() {
        return context;
    }

    /**
     *
     * <p><b>为什么复用这个类</b>：它已经管着「内容区里此刻显示哪一块」——
     * 搜索页也是内容区里的**一块**，与详情页同一层级（盖在所有行与状态卡之上）。
     * 另建一套显隐就是第二份真相，切页签 / 切导航项时两块会同时亮着。
     *
     * @param page 要盖上去的那一页；null 时什么都不做
     */
    void showOverlay(View page) {
        if (page == null || host == null) {
            return;
        }
        hideContentForOverlay();
        addToHost(page);
        page.setVisibility(View.VISIBLE);
        overlay = page;
    }

    /**
     * 摘掉整页浮层（搜索页收起来时）。
     *
     * @param page 要摘的那一页；不是当前浮层时零动作
     */
    void hideOverlay(View page) {
        if (page == null || page != overlay) {
            return;
        }
        if (host != null) {
            host.removeView(page);
        }
        overlay = null;
        // rows / 嵌入式三页），这里必须**按原来的那一块还原**：
        // 只还原 list 与 state 会让「收藏 / 歌单 / 最近」三页永久空白
        // （实测：在收藏页开搜索、点一首结果播放 → 回来整屏空白，走回「收藏」
        // 才又有字）；再走 <code>show(shown)</code> 才不会把两块同时翻出来。
        show(shown);
        if (libraryRows != null) {
            libraryRows.setVisibility(detail == null ? View.VISIBLE : View.GONE);
        }
    }

    /** 把曲库自己的列表 / 状态卡 / 行容器全藏起来（浮层盖上来时）。 */
    private void hideContentForOverlay() {
        if (libraryList != null) {
            libraryList.setVisibility(View.GONE);
        }
        if (libraryState != null) {
            libraryState.setVisibility(View.GONE);
        }
        if (libraryRows != null) {
            libraryRows.setVisibility(View.GONE);
        }
        hideEmbedded();
    }

    /**
     * 曲库自己的内容 vs 收藏 / 歌单 / 最近三页：同一时刻只显示一个。
     *
     * {@link #linkTopToTabs} 的理由）：焦点一进内容区，那一页动作条上
     * 横向并排的片就把 RIGHT 键吃掉了——实测连按 7 下 RIGHT 停在「歌单」上，
     * 第七片「最近」根本走不到。
     *
     * <p><b>口径</b>：焦点在页签行上时，RIGHT / LEFT 换页签（永远到得了最后一片），
     * DOWN 进入内容区；内容区里 UP 回到页签行。
     *
     * @param tab 当前分类下标（{@link MusicLibraryPageView#TAB_FAVORITE} 等）
     */
    void showForTab(int tab) {
        if (detail != null) {
            // 详情页开着的时候切页签：先把详情页收掉，否则两块内容会叠着画。
            showDetail(null);
        }
        if (tab == MusicLibraryPageView.TAB_FAVORITE) {
            // **进这一页时重读一次**：用户可能在别处收藏 / 取消收藏过。
            favorites().reload();
            show(favorites());
            return;
        }
        if (tab == MusicLibraryPageView.TAB_PLAYLIST) {
            // 同上：歌单可能在别处被新建 / 改名 / 删过。
            playlists().reload();
            show(playlists());
            return;
        }
        if (tab == MusicLibraryPageView.TAB_RECENT) {
            // 进这一页时重读一次：用户可能在别的页播了歌，最近列表变了。
            recent().reload();
            show(recent());
            return;
        }
        show(null);
    }

    /**
     * 把**顶部锚点**与内容区接上焦点链（锚点 DOWN → 内容区，内容区顶 UP → 锚点）。
     *
     * 左侧导航项为「曲库」时锚点是页签行；
     * 为「收藏 / 歌单 / 最近」时页签行不显示，锚点改成**左侧导航的当前项**。
     * 于是「内容区里按 UP 回顶部」在两种形态下都通，且**焦点不会掉到桌面**。
     *
     * <p><b>为什么需要这一句</b>：内容区在顶部锚点下面。焦点若停在锚点上，
     * 用户按 DOWN 要能进内容区；焦点进了内容区，用户按 UP 要能回锚点——
     * **否则「回到顶部换一块」这条路断了**。
     *
     * （`takeFocus()`），于是 RIGHT 被动作条吃掉——连按 7 下 RIGHT 停在「歌单」上，
     * 第七片「最近」根本走不到。改成「焦点留在顶部锚点、DOWN 才进内容区」，
     * 七片就都能走到，且 DOWN 进内容区的路径仍然通。
     *
     * @param host 曲库页（它知道顶部锚点在哪）
     */
    void linkTopToTabs(MusicLibraryPageView host) {
        if (host == null) {
            return;
        }
        View anchor = host.topAnchorView();
        if (anchor == null) {
            return;
        }
        View top = topStationOfShownPage();
        if (top == null) {
            // 曲库自己的列表（歌曲 / 专辑 / 歌手 / 文件夹四片）：接它自己的第一行。
            top = host.firstLibraryRow();
        }
        if (top == null) {
            // **这一块没有可聚焦的内容**（空态 / 错误态 / 加载态，或那一页是空的）。
            //
            // 此时**不能**把锚点的 DOWN 指向别处——不定就是「按 DOWN 不动」，
            // 定错了就会**穿透到桌面底下的卡片上**（实测：焦点跑到天气卡上，
            // 用户看到的是「曲库页按 DOWN 焦点凭空跳到桌面」）。
            //
            // 所以这里把锚点自己的 DOWN 钉在自己身上（按 DOWN 不动），
            // 焦点就永远留在这一块上——用户按 BACK 或左右换块都不会跑掉。
            anchor.setNextFocusDownId(MusicLibraryTabChips.idOf(anchor));
            return;
        }
        int anchorId = MusicLibraryTabChips.idOf(anchor);
        if (host.navAnchorIsNavigationRail()) {
            // **锚点是左侧导航的当前项时，不许改它的 DOWN**——
            // 导航项的 DOWN 属于导航轨自己那条竖链（曲库→收藏→歌单→最近，
            // 派单 §2 明写「左侧导航某项 | UP / DOWN | 相邻导航项」）。
            // 把它改指向内容区，导航轨就断了（实测：按第一下 DOWN 到「收藏」，
            // 第二下 DOWN 不动）。
            // 导航项进内容区走 **RIGHT**（派单 §2 那一行就是这么写的）。
        } else {
            anchor.setNextFocusDownId(MusicLibraryTabChips.idOf(top));
        }
        top.setNextFocusUpId(anchorId);
        // 嵌进来的那几页（收藏 / 歌单 / 最近 / 详情）自己接的链是
        // 「动作条 ⇄ 列表」——最上面那个焦点站的 UP 原来指向动作条，
        // 这里改成指向顶部锚点（用户在内容区里按 UP 回顶部，才又能换一块）。
        linkTopUpOfShownPage(anchorId);
    }

    /** 把当前显示的那一页最上面那个焦点站的 UP 接到页签行。 */
    private void linkTopUpOfShownPage(int tabId) {
        if (detail instanceof MusicCollectionPageView) {
            ((MusicCollectionPageView) detail).linkTopUp(tabId);
            return;
        }
        if (favorites != null && favorites.getVisibility() == View.VISIBLE) {
            favorites.linkTopUp(tabId);
            return;
        }
        if (playlists != null && playlists.getVisibility() == View.VISIBLE) {
            playlists.linkTopUp(tabId);
            return;
        }
        if (recent != null && recent.getVisibility() == View.VISIBLE) {
            recent.linkTopUp(tabId);
        }
    }

    /** 当前显示的那一页（嵌入页或详情页）最上面那个焦点站。 */
    View topStationOfShownPage() {
        if (detail != null) {
            return detail instanceof MusicCollectionPageView
                    ? ((MusicCollectionPageView) detail).topFocusStation() : null;
        }
        if (favorites != null && favorites.getVisibility() == View.VISIBLE) {
            return favorites.topFocusStation();
        }
        if (playlists != null && playlists.getVisibility() == View.VISIBLE) {
            return playlists.topFocusStation();
        }
        if (recent != null && recent.getVisibility() == View.VISIBLE) {
            return recent.topFocusStation();
        }
        return null;
    }

    /**
     * 把某一首加进某条歌单。
     *
     * @param listener 宿主提供的起播动作
     */
    interface PlayByPath {
        /** 用户点了这一首。 */
        void onPlayRequested(LocalSong song);
    }

    /** 页面卸载：把各页从内容区摘掉（它们是曲库页的子视图，跟着曲库页一起销毁）。 */
    void detach() {
        if (host != null) {
            host.removeView(favorites);
            host.removeView(playlists);
            host.removeView(recent);
            if (detail != null) {
                host.removeView(detail);
                detail = null;
            }
        }
    }

    /** 取内容区里的某个视图（曲库页按 id 找）。 */
    static View findById(View root, int id) {
        return root == null ? null : root.findViewById(id);
    }

    /** 内容区宿主（供曲库页取 id 用）。 */
    static ViewGroup hostOf(View root) {
        return root instanceof ViewGroup ? (ViewGroup) root : null;
    }

    /**
     * 内容区里的 FrameLayout（曲库页的 {@code fl_music_library_body}）。
     *
     * 内容区的 id 从 {@code fl_music_library_content} 改成 {@code fl_music_library_body}
     * ——原 id 与外层那个内容区 LinearLayout 撞了（同名 id 在一棵树里出现两次，
     * {@code findViewById} 只会命中第一个，行为不可预期）。
     */
    static FrameLayout contentOf(View root) {
        View found = findById(root, R.id.fl_music_library_body);
        return found instanceof FrameLayout ? (FrameLayout) found : null;
    }
}
