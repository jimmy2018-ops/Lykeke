package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudPlaySource;
import com.lykeke.launcher.music.source.MergedSong;
import com.lykeke.launcher.music.source.SourceSync;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>信息结构</b>（左侧侧栏 + 四分类页签 + 全部播放行，
 * <b>界面完全自绘</b>，布局 / 配色 / 图标 / 文案 / 字体全部本项目自有）：
 * <ul>
 *   <li><b>左侧竖向导航</b>：曲库 / 收藏 / 歌单 / 最近，四项；</li>
 *   <li><b>4 个分类页签</b>（歌曲 / 专辑 / 歌手 / 文件夹）——<b>只在「曲库」项下出现</b>；</li>
 *   <li><b>「全部播放 + N 首」行</b>：整行可点 = 按当前列表顺序起播；</li>
 *   <li><b>空态</b>：圆角描边大卡 + 粗标题 + 两行说明。</li>
 * </ul>
 *
 * <p><b>壳与内容分开</b>：左侧导航 / 页签行 / 全部播放行归 {@link MusicLibraryShell}，
 * 本类只管**内容**：摆哪一块内容、点了做什么、五态怎么判。
 *
 * <p><b>数据一律来自 {@link LocalGrouping}</b>：分组、排序、搜索的规则只有那一处，
 * 本页<b>不自己写任何分组 / 排序逻辑</b>（派单 §2 的硬要求）。
 * 曲库快照来自 {@link MusicPageController} 的 {@code onSongs} 回调。
 *
 * <p><b>播放接既有链路</b>：起播调 {@link MusicPageController#playAt(int)}，
 * 与音乐页共用同一份控制器——因此「在曲库里选的歌」与「音乐页里那一首」是同一首。
 *
 * <p><b>五态</b>：正常 / 空（曲库为空）/ 错误（扫描失败）/ 加载（扫描中骨架）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicLibraryPageView extends LinearLayout implements MusicPageController.Listener,
        IThemeApplier.Listener {

    /**
     * 四个分类的顺序（**只在「曲库」项下出现**）。
     *
     * 后面三片被提到了左侧导航（它们是「去哪一块」，不是「这一块里按什么分类看」）。
     */
    public static final int TAB_SONGS = 0;
    public static final int TAB_ALBUM = 1;
    public static final int TAB_ARTIST = 2;
    public static final int TAB_FOLDER = 3;

    /** 分类总数（4）。 */
    public static final int TAB_COUNT = 4;

    /**
     * 收藏 / 歌单 / 最近三项的**内容区标识**。
     *
     * 但 {@link MusicCollectionTabs#showForTab(int)} 仍按「切到哪一块内容」接线，
     * 于是用这三个常量当它的入参。它们**不是分类页签**——
     * 分类页签只有 {@link #TAB_SONGS} ~ {@link #TAB_FOLDER} 那 4 个。
     */
    public static final int TAB_FAVORITE = 10;
    public static final int TAB_PLAYLIST = 11;
    public static final int TAB_RECENT = 12;

    /**
     * 页面出口。
     *
     * <p><b>为什么用接口而不是直接调控制器</b>：本页要能被「从音乐页进来、
     * 按返回回音乐页」，这段路由由宿主（{@code desktop/LauncherPages}）掌握，
     * 本页不认识宿主。
     */
    public interface Host {

        /** 用户按了返回（BACK 键或那枚「返回」按钮）。 */
        void onLibraryClosed();

        /** 用户按了「重新扫描曲库」。 */
        void onRescanRequested();

        /**
         *
         * <p><b>为什么由宿主开而不是本页自己开</b>：本页是覆盖在音乐页之上的，
         * 而「添加来源」页是<b>另一个页</b>——它要占满 overlay、要接 BACK 路由、
         * 要在关掉之后把焦点交回曲库页。这几件都是宿主的职责
         * （与 {@code openMusicLibrary} / {@code openMusicQueue} 同一口径）。
         */
        void onMusicSourcesRequested();

        /**
         *
         * <p><b>为什么由宿主开那一页</b>：编辑标签页要占满 overlay、要接 BACK 路由、
         * 要在关掉之后把焦点交回曲库页——这三件都是宿主的职责
         * （与 {@link #onMusicSourcesRequested()} 同一口径）。
         *
         * @param song 要改标签的那一首本机曲
         */
        void onTagEditRequested(LocalSong song);
    }

    private final MusicPageController controller;
    private final boolean ownsController;
    private final Host host;

    private MusicLibraryScene scene;
    /** 曲库快照（主线程回调）。 */
    private List<LocalSong> songs = Collections.emptyList();
    /** 扫描中（加载态）。 */
    private boolean scanning;
    /** 扫盘收尾的判定（把「这一批与上一批相同吗」那几行搬出去了）。 */
    private final MusicLibraryScanState scanState = new MusicLibraryScanState();
    /** 扫描失败（错误态）。 */
    private boolean failed;
    private MusicDetailHost detailHost;
    private final MusicRecentRecorder recentRecorder;
    private MusicLibraryFocusLinker linker;
    /** 当前是否夜间档（行底 drawable 选哪一支）。 */
    private boolean night;
    private MusicLibraryPalette palette;
    /**
     *
     * <p>见 {@link MusicRemoteBridge}——它把「合流」「拼播放来源」「给一句人话」
     * 三件事收在一处，曲库页只剩「铺哪一行、点了做什么」。
     */
    private final MusicRemoteBridge remote;
    /**
     */
    private MusicLibraryMergedRows mergedRows;
    /**
     */
    private MusicLibraryContent content;
    /**
     */
    private MusicLibrarySearchAccess searchAccess;
    /**
     */
    private final MusicSources sources;
    /**
     */
    private MusicLibrarySourcesHost sourcesHost;
    /**
     */
    private MusicLibraryStateView stateView;

    public MusicLibraryPageView(Context context, MusicPageController shared, Host host) {
        super(context);
        this.controller = shared;
        this.ownsController = shared == null;
        this.host = host;
        this.recentRecorder = new MusicRecentRecorder(context);
        this.sources = MusicSources.get(context);
        this.remote = new MusicRemoteBridge(
                sources == null ? null : sources.library(), controller);
        setOrientation(VERTICAL);
        MusicLibraryScene.inflate(this, context);
        scene = MusicLibraryScene.build(this, context, new SceneWiring());
        buildDetailHost();
        navigator = new MusicLibraryNavigator(scene.shell, scene.collectionTabs, this);
        // 焦点链接线要在**壳与嵌入页都造好之后**才建：
        // 它要问「内容区顶那一站在哪」，
        // 而那一站可能在曲库自己的行里，也可能在嵌入页（收藏 / 歌单 / 最近）的行里。
        linker = new MusicLibraryFocusLinker(scene.rowHost, scene.shell,
                scene.statePanel.card(), scene.collectionTabs);
        linker.setSearchEntry(scene.searchEntry);
        palette = new MusicLibraryPalette(this, scene.contentRoot, scene.statePanel, scene.shell,
                scene.searchEntry, scene.backButton, scene.rescanButton, new Runnable() {
                    @Override
                    public void run() {
                        // 行底 drawable 跟着档换、行文字色也要重刷：只在已经有行时重铺，
                        // 免得构造期把空列表又铺一遍。
                        if (rowHost() != null && rowHost().getChildCount() > 0) {
                            renderRows();
                        }
                    }
                });
        bindButtons();
        stateView = new MusicLibraryStateView(scene, remote);
        buildSourcesEntry();
        applyPalette();
        watchAfterLayout();
        subscribeSharedState();
        refresh();
        if (sourcesHost != null) {
            sourcesHost.startSync();
        }
    }

    /**
     * 等布局跑完补刷一次（早期迭代的两处「构造期采不到」）。
     *
     * <p><b>为什么要等布局</b>：采样（{@code ui/BackdropLuminance}）要视图有宽高且在窗口上，
     * 构造期两者都不满足 → 恒采不到 → 墨色只能按档兜底，也就是改前那个样子
     * （第一版修复「前后两帧逐字节相同」就是这么来的）。布局回来后卡已有尺寸，
     * 这时才采得到它压着的那块壁纸。
     */
    private void watchAfterLayout() {
        addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                removeOnLayoutChangeListener(this);
                if (scene != null && scene.statePanel != null) {
                    scene.statePanel.ensureGlassSurface();
                }
                // 「按实测面亮度自适应」之后，也要等布局回来补刷一次。理由同上：
                // 采样要视图有宽高且在窗口上，构造期恒采不到。
                if (scene != null && scene.shell != null) {
                    scene.shell.applyNight(night);
                }
                // 同样要等布局回来补刷一次（构造期采样恒为 NaN → 只能按档兜底）。
                // 这一步**排在最后**：补刷之后，这一行字不再被任何一处改色。
                if (palette != null) {
                    MusicLibraryTitleInk.apply(
                            findViewById(R.id.tv_music_library_title), night);
                }
            }
        });
    }

    /**
     * 订阅两处进程级状态（控制器与日夜档）。
     *
     * <p>控制器那一句只在共享控制器存在时挂；日夜档一律订阅——切档时本页要立刻翻成
     * 另一档的底与字色，否则用户在夜间看到的还是白底黑字的那一档。
     */
    private void subscribeSharedState() {
        if (controller != null) {
            controller.setListener(this);
        }
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
    }

    /**
     *
     * <p><b>为什么是代码造而不是 XML 写死</b>：入口要按档换底、要接动作，
     * 那两件只有代码能做（与搜索入口同一做法）。
     */
    private void buildSourcesEntry() {
        sourcesHost = new MusicLibrarySourcesHost(remote, sources, new Runnable() {
            @Override
            public void run() {
                refreshMerged();
                refresh();
            }
        });
        sourcesHost.build(this, new Runnable() {
            @Override
            public void run() {
                if (host != null) {
                    host.onMusicSourcesRequested();
                }
            }
        });
        if (linker != null) {
            linker.setSourcesEntry(sourcesHost.entry());
        }
        if (palette != null) {
            palette.setSourcesEntry(sourcesHost.entry());
            palette.setSourceStatus(sourcesHost.statusView());
        }
    }
    /**
     * 远端状态行写一句人话（空串时整条隐藏）。
     *
     * @param text 那句话
     */
    void showSourceStatus(String text) {
        if (sourcesHost != null) {
            sourcesHost.show(text);
        }
    }

    /**
     *
     * <p><b>为什么不再让本页直接实现那五个接口</b>：那五个接口的回调全是「转一手」，
     * 写在本类里要走十几行匿名类；收在内层类里页面只剩真正的业务（切页签、起播、重扫）。
     */
    private final class SceneWiring implements MusicLibraryScene.Wiring {
        /**
         *
         * <p>原来导航与页签共用 {@code pick(int)}，而 {@code Wiring} 同时继承两个接口——
         * Java 只允许一个实现，于是导航项 1/2/3（收藏 / 歌单 / 最近）
         * 全被当成页签 1/2/3 去切分类，内容区一动不动。
         * 两套下标空间本来就该各叫各的，这里不再靠 {@code index >= TAB_FAVORITE} 猜。
         *
         * @param index 导航项下标（{@link MusicLibraryNavRail#ITEM_LIBRARY} 等）
         */
        @Override
        public void pickNav(int index) {
            onNavPicked(index);
        }

        /**
         * 分类页签焦点落在第几片。
         *
         * @param index 片的下标（{@link MusicLibraryPageView#TAB_SONGS} 等）
         */
        @Override
        public void pickTab(int index) {
            selectTab(index);
        }

        @Override
        public void playAll() {
            MusicLibraryPageView.this.playAll();
        }

        @Override
        public void play(LocalSong song) {
            MusicLibraryPageView.this.playLocal(song);
        }

        @Override
        public List<LocalSong> songs() {
            return songs;
        }

        @Override
        public void onPlayRequested(LocalSong song) {
            MusicLibraryPageView.this.playLocal(song);
        }
    }

    /**
     * 挂上窗口时把焦点交给左侧导航的当前项。
     *
     * <p><b>为什么必须显式抢焦点</b>：本页是覆盖在音乐页之上的，音乐页被摘走时
     * 焦点跟着它一起没了（焦点不会自动落到本页的第一片上）。
     * 实测：进本页之后连按 DOWN，焦点 nowhere 可去——导航项根本拿不到焦点，
     * 「上下键在四项之间走」这条交互整条是死的。
     *
     * <p><b>为什么落在导航而不是内容区</b>：左侧导航是这一页的**入口**
     * （上下在四项之间走），内容区在它右边。先落在入口上，
     * 用户第一次按 RIGHT 就进内容区——与派单 §2 的焦点链一致。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (shell() != null) {
            shell().focusCurrent();
        }
    }

    /** 曲库自己的行容器（造行 / 焦点链 / 索引栏都要它）。 */
    private LinearLayout rowHost() { return scene == null ? null : scene.rowHost; }

    /** 「收藏 / 歌单 / 最近」三页的承载（可能为 null：内容区不存在时）。包内可见：局部动作片要问它 favorite 态。 */
    MusicCollectionTabs collectionTabs() {
        return scene == null ? null : scene.collectionTabs;
    }

    /** 当前壳（导航 / 页签 / 全部播放行）；未装配时是 null。 */
    private MusicLibraryShell shell() {
        return scene == null ? null : scene.shell;
    }

    /** 当前 A–Z 索引栏；未装配时是 null。 */
    private MusicAzRail azRail() { return scene == null ? null : scene.azRail; }

    /** 空 / 错误 / 加载态那张卡；曲库自己的列表（状态卡按它显隐）。 */
    private MusicLibraryStatePanel statePanel() {
        return scene == null ? null : scene.statePanel;
    }

    /** 曲库自己的列表。 */
    private View listBox() {
        return scene == null ? null : scene.listBox;
    }

    /**
     * {@link MusicLibraryScene} 里造好了）。
     *
     * <p><b>为什么详情宿主留在这里</b>：它要控制器，而控制器是本页持有的东西；
     * 放进骨架就得把控制器也传过去，骨架就从「摆视图」变成「管播放」了。
     */
    private void buildDetailHost() {
        if (collectionTabs() != null) {
            detailHost = new MusicDetailHost(collectionTabs(), controller, this);
        }
    }

    /** 日夜档变了：重刷整页配色（底、字色、分隔线、行底 drawable）。 */
    @Override
    public void onThemeChanged(ThemeColors colors) {
        applyPalette();
    }

    /**
     * 按日夜档取色（全部走 {@code sg_*} 双档令牌）。
     *
     * 而那段与「曲库现在是什么内容」无关）。本方法只转发一句，
     * 并把「当前档是不是夜间」同步给本页（造行时要选行底 drawable）。
     */
    private void applyPalette() {
        if (palette == null) {
            return;
        }
        night = com.lykeke.launcher.ui.PageNightMode.isNight();
        palette.apply();
    }

    /** 当前档的行底 drawable（近透明三层 + 焦点框）。 */
    private int rowBackgroundRes() {
        return palette == null
                ? (night ? R.drawable.bg_music_library_row_night
                        : R.drawable.bg_music_library_row_day)
                : palette.rowBackgroundRes();
    }

    /**
     */
    public void openSearch() {
        searchAccess().open();
    }

    /** 收掉搜索页（回到曲库页，焦点回搜索入口）。 */
    public void closeSearch() {
        searchAccess().close();
    }

    /** 搜索页是否开着（BACK 路由与取证页看这一句）。 */
    public boolean isSearchOpen() { return searchAccess().isOpen(); }

    /** 当前搜索页（取证页取句柄用）；null 表示没开。 */
    public View searchPageView() { return searchAccess().current(); }

    /**
     * BACK：曲库页内部还有一层开着就收掉它，返回 true 表示这一次 BACK 被内部层吃掉。
     *
     * {@code closeMusicLibrary()} 的，各页自己的 {@code onKeyDown} 根本收不到这个键——
     * 于是搜索页 / 分组详情页 / 歌单详情 / 选单模式里按 BACK 会把整个曲库页关掉（回到音乐页）。
     * 内部层必须由宿主这里逐层问出来：搜索页 → 分组详情页 → 歌单内部层。
     */
    public boolean closeInnerLayer() {
        if (isSearchOpen()) {
            closeSearch();
            return true;
        }
        if (detailHost != null && detailHost.closeIfOpen()) {
            return true;
        }
        return collectionTabs() != null && collectionTabs().closePlaylistInnerLayer();
    }

    /** 搜索页那一块的开 / 收（懒建：它要骨架造好之后的搜索宿主）。 */
    private MusicLibrarySearchAccess searchAccess() {
        if (searchAccess == null && scene != null) {
            searchAccess = new MusicLibrarySearchAccess(scene.searchHost, scene.azRail);
        }
        return searchAccess;
    }

    /** 当前 A–Z 栏的格子数（0 = 整条隐藏）。 */
    int azCellCount() {
        return searchAccess() == null ? 0 : searchAccess().azCellCount();
    }

    /** 接上返回与重扫两枚按钮。 */
    private void bindButtons() {
        if (scene == null) {
            return;
        }
        if (scene.backButton != null) {
            scene.backButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    close();
                }
            });
        }
        if (scene.rescanButton != null) {
            scene.rescanButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (host != null) {
                        host.onRescanRequested();
                    }
                }
            });
        }
    }

    // ---------------- MusicPageController.Listener ----------------

    @Override
    public void onSongs(List<LocalSong> newSongs) {
        List<LocalSong> next = newSongs == null ? Collections.<LocalSong>emptyList() : newSongs;
        // **扫盘结束怎么知道**：见 {@link MusicLibraryScanState} 的注释。
        boolean settled = scanState.settle(next);
        songs = next;
        scanning = !settled;
        // 收藏 / 歌单两页要按 path 查元数据（曲名 / 歌手 / 专辑 / 时长），曲库一变就得跟着换。
        if (collectionTabs() != null) {
            collectionTabs().setLibrary(songs);
        }
        refreshMerged();
        refresh();
    }

    /**
     *
     * 远端那部分保持同步器给的顺序。合流表本身由 {@link MusicRemoteBridge} 记住。
     */
    private void refreshMerged() {
        remote.merge(LocalGrouping.sorted(songs, LocalGrouping.SORT_TITLE));
    }

    @Override
    public void onTrack(LocalSong song, boolean playing) {
        // 曲库页本身不高亮当前曲（高亮在真正的队列页上，那边跟着 PlayQueue 的游标走）。
        // 但「最近播放」要在这里记一笔：曲库页开着的时候（最近页 / 详情页都在它里面），
        // 起播走的就是这条回调。
        recentRecorder.onTrack(song, playing);
    }


    /**
     */
    private MusicLibraryNavigator navigator;
    /**
     *
     * @param index 导航项下标
     */
    private void onNavPicked(int index) {
        if (navigator != null) {
            navigator.onNavPicked(index);
        }
    }

    /**
     * 切到左侧导航的第几项（**包内可见**：debug 取证页要用它切项拍图）。
     *
     * <p>四项的分工（派单 §1.1 / §1.3）：曲库项显示 4 个分类页签 + 全部播放行 + 曲库自己的列表；
     * 收藏 / 歌单 / 最近三项显示各自那一页的内容（沿用早期迭代的实现，不重写业务与行渲染）。
     *
     * @param index 导航项下标（{@link MusicLibraryNavRail#ITEM_LIBRARY} 等）
     */
    void selectNavItem(int index) {
        if (navigator != null) {
            navigator.selectNavItem(index);
        }
    }

    /**
     * 切到某一类分类（只在「曲库」项下有意义）。
     *
     * @param index 分类下标
     */
    public void selectTab(int index) {
        if (navigator != null) {
            navigator.selectTab(index);
        }
    }

    /** 当前分类。 */
    public int currentTab() {
        return navigator == null ? TAB_SONGS : navigator.currentTab();
    }

    /**
     *
     * 专辑 / 艺人 / 文件夹三类现在都有自己的详情页（标题 + 副标题 + 曲目 + 底部动作），
     * 直接列曲目就等于把详情页的功能绕过去了——用户按「播放这一组」按不到。
     *
     * @param group 组；null 时什么都不做
     */
    public void openGroup(LocalGrouping.Group group) {
        if (group == null) {
            return;
        }
        openDetail(detailKindOf(currentTab()), group);
    }

    /** 当前分类对应哪一种详情页（专辑 / 艺人 / 文件夹）。 */
    private static int detailKindOf(int tab) {
        if (tab == TAB_ARTIST) {
            return MusicDetailPageView.KIND_ARTIST;
        }
        if (tab == TAB_FOLDER) {
            return MusicDetailPageView.KIND_FOLDER;
        }
        return MusicDetailPageView.KIND_ALBUM;
    }

    /**
     * 回到分类总览（从详情页退回来时由 {@link #closeDetail()} 走）。
     */
    public void closeGroup() {
        closeDetail();
    }

    /** 关闭本页（回音乐页）。 */
    public void close() {
        if (host != null) {
            host.onLibraryClosed();
        }
    }

    // ---------------- 渲染 ----------------

    /** 按当前形态铺行。 */
    private void renderRows() {
        // 收藏 / 歌单 / 最近三项有自己的内容区：曲库自己的行不铺
        // （那三页的显隐由 MusicCollectionTabs 管），否则会画两遍。
        if (shell() != null && shell().isLibrary() && content() != null) {
            content().setSongs(songs);
            content().render(shell().currentTab(), night, rowBackgroundRes(),
                    new MusicLibraryContent.OnGroup() {
                        @Override
                        public void onGroup(LocalGrouping.Group group) {
                            openGroup(group);
                        }
                    });
        } else if (rowHost() != null) {
            rowHost().removeAllViews();
        }
        syncAzRail();
    }

    /** 内容渲染器（懒建：它要行容器，而行容器在骨架造好之后才有）。 */
    private MusicLibraryContent content() {
        if (content == null && rowHost() != null) {
            content = new MusicLibraryContent(getContext(), rowHost(), remote, mergedRows());
        }
        return content;
    }

    /** 合流列表的铺行器（懒建：它要行容器，而行容器在骨架造好之后才有）。 */
    private MusicLibraryMergedRows mergedRows() {
        if (mergedRows == null && rowHost() != null) {
            MusicLibraryLocalActions actions = new MusicLibraryLocalActions(this);
            mergedRows = new MusicLibraryMergedRows(rowHost(), remote,
                    actions.build(), actions.explainSink());
        }
        return mergedRows;
    }

    /**
     *
     * <p><b>只在「歌手」页签下出现</b>：专辑 / 文件夹的组名同样是字符串，
     * 但用户对那两个维度不是按字母记的；三处都挂一条会让「这一条跳什么」含糊。
     * 非「歌手」页签下传空表，栏会整条藏起来（无内容时整条隐藏）。
     */
    private void syncAzRail() {
        if (azRail() == null || content() == null) {
            return;
        }
        boolean artist = content().artistTab();
        azRail().sync(artist, artist ? content().groups()
                : Collections.<LocalGrouping.Group>emptyList(), night);
    }

    /** 把焦点链接起来（派单 §2 的那张表）。 */
    private void linkFocusChain() {
        if (linker != null) {
            linker.link();
        }
    }

    /**
     * 刷新整页：按当前形态重建列表，并判五态。
     *
     * <p><b>分组数据一律问 {@link LocalGrouping}</b>：本页不自己归并、不自己排序。
     */
    public void refresh() {
        renderRows();
        linkFocusChain();
        if (collectionTabs() != null) {
            collectionTabs().linkTopToTabs(this);
        }
        applyState();
    }

    /**
     *
     * <p>「加入歌单」那一条走它——用户点了一行的「加入歌单」之后要跳到歌单页去挑一条歌单。
     *
     * @param which 内容区标识（{@link #TAB_PLAYLIST} 等）
     */
    void showCollection(int which) {
        if (navigator != null) {
            navigator.showCollection(which);
        }
    }

    /**
     * 「全部播放」：按当前列表顺序起播。
     *
     * <p><b>起播走既有链路</b>：{@link MusicPageController#playAt(int)} 按曲库顺序
     * 整条重建队列并从第 0 首起播——这就是「按当前列表顺序播」的定义。
     * 不在本页重排一次再播：顺序的定义只能有一条。
     */
    private void playAll() {
        if (controller == null) {
            return;
        }
        controller.playAt(0);
        if (collectionTabs() != null) {
            collectionTabs().onLibraryPlayed();
        }
    }

    /**
     * 收藏 / 取消收藏这一首。
     *
     * <p>状态问 {@link FavoriteStore}（{@code isFavorite}），页自己不算——
     */
    void toggleFavorite(LocalSong song) {
        if (collectionTabs() == null) {
            return;
        }
        collectionTabs().toggleFavorite(song);
        renderRows();
    }

    /**
     * 「加入歌单」：切到歌单页去挑一条歌单。
     *
     * <p><b>为什么用「切到歌单页挑」而不是弹一个浮层</b>：车机上没有触摸屏，
     * 浮层要自己管焦点、返回与五态；切页挑是「换一页」——焦点链、返回语义、
     * 五态全部沿用既有的，一行新代码都不用。
     */
    void pickPlaylistFor(LocalSong song) {
        if (song == null || song.path == null || collectionTabs() == null || shell() == null) {
            return;
        }
        collectionTabs().startPicking(song.path);
        shell().setNavItem(MusicLibraryNavRail.ITEM_PLAYLIST);
        showCollection(TAB_PLAYLIST);
    }


    /**
     * 另开一页要另写一遍打开 / 关闭 / 焦点交接 / 返回路由，而这几件正是本工程反复踩坑的地方）。
     *
     * @param kind  {@link MusicDetailPageView#KIND_ALBUM} 等
     * @param group 那一组
     */
    public void openDetail(int kind, LocalGrouping.Group group) {
        if (detailHost != null) {
            detailHost.open(kind, group);
        }
    }

    /** 收回详情页，回到曲库页的那一片（页签还在原来的位置，列表也回到原来的内容）。 */
    public void closeDetail() {
        if (detailHost != null) {
            detailHost.close();
        }
    }

    /** 把焦点交回左侧导航的当前项（详情页摘掉之后焦点跟着它一起没了）。 */
    void focusOnCurrentTab() {
        if (shell() != null) {
            shell().focusCurrent();
        }
    }

    /** 当前这一块的顶部锚点（内容区与顶部接焦点链用）。 */
    View topAnchorView() {
        return shell() == null ? null : shell().topAnchorView();
    }

    /**
     * 当前这一块的顶部锚点是不是**左侧导航的当前项**。
     *
     * <p>「收藏 / 歌单 / 最近」三项下页签行不显示，锚点就落在导航轨上。
     * 那时**不能**改导航项的 DOWN（那是导航轨自己那条竖链），
     * 导航项进内容区走 RIGHT。
     *
     * @return true 表示锚点是导航项
     */
    boolean navAnchorIsNavigationRail() {
        return shell() != null && !shell().isLibrary();
    }

    /**
     * 灌一份曲库快照（**仅 debug 取证页用**：模拟器上扫不出曲库，列表态验不了）。
     *
     * <p>走的是页面自己的 {@link MusicPageController.Listener#onSongs} 那条回调，
     * 页面自己判五态、自己铺行——画出来的是**真的行**，不是拼出来的假行。
     */
    void injectLibrary(List<LocalSong> list) {
        onSongs(list);
    }

    /**
     *
     * <p><b>为什么需要这一口</b>：页面构造时拉的那一次是在「配置还没写」之前，
     * 于是拉了个空。取证页先写配置、再调它，才能拍到真的远端行。
     *
     * <p>生产路径用不到它——生产路径是「用户先配好、再进曲库页」。
     */
    void refreshSources() {
        refreshMerged();
        if (sourcesHost != null) {
            sourcesHost.startSync();
        }
    }

    /**
     * 曲库自己那一块内容的第一行（页签行 DOWN 落点用）。
     *
     * <p>**必须判显隐**：切到「收藏 / 歌单 / 最近」三项时，曲库自己的行容器被藏起来了
     * （GONE），但它的子视图还在（视图只是不画，焦点树里仍算数）。
     * 不判的话，顶部锚点按 DOWN 会落到一个**看不见的**行上——
     * 实测：焦点落在那儿，UP 键回不来，用户看到的是「按 DOWN 焦点凭空消失」。
     *
     * @return 第一行的正文站；当前没有行时返回 null
     */
    View firstLibraryRow() {
        if (rowHost() == null || rowHost().getChildCount() == 0
                || rowHost().getVisibility() != VISIBLE) {
            return null;
        }
        View row = rowHost().getChildAt(0);
        return row.getVisibility() == VISIBLE ? MusicLibraryFocusChain.bodyOf(row) : null;
    }

    /**
     *
     * <p><b>本机行才有这一枚片</b>——远端歌没有本机文件可写。
     *
     * @param song 要改标签的那一首
     */
    void requestTagEdit(LocalSong song) {
        if (song == null || host == null) {
            return;
        }
        host.onTagEditRequested(song);
    }

    /** 起播一首（走既有控制器链路）。 */
    void playLocal(LocalSong song) {
        int index = controller == null || song == null ? -1 : indexOfSong(songs, song);
        if (index < 0) {
            return;
        }
        controller.playAt(index);
        // 最近播放页要跟着变（它在曲库页里面）。
        if (collectionTabs() != null) {
            collectionTabs().onLibraryPlayed();
        }
    }

    /** 在表里找一首的下标；找不到返回 -1。 */
    private static int indexOfSong(List<LocalSong> list, LocalSong song) {
        if (list == null || song == null) {
            return -1;
        }
        for (int i = 0; i < list.size(); i++) {
            LocalSong item = list.get(i);
            if (item != null && item.path != null && item.path.equals(song.path)) {
                return i;
            }
        }
        return -1;
    }

    // ---------------- 五态 ----------------

    /**
     *
     * <p>本方法只把「曲库现在是什么」三件事交给那一格：本机曲数、扫描失败没有、还在扫没有。
     * 摆在屏上的四态与「N 首」的口径都在那边，页面不再各写一份。
     */
    private void applyState() {
        stateView.render(songs, failed, scanning);
    }

    /** 页面卸载：把控制器的监听交还。 */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (controller != null) {
            if (ownsController) {
                controller.close();
            } else {
                controller.restoreListener(null);
            }
        }
    }

    /**
     *
     * <p><b>BACK</b>：本页关掉、回到来处（音乐页）。
     * <b>左右</b>由焦点树完成（导航 RIGHT 进内容区 / 页签 LEFT 回导航）。
     * 列表内的上下浏览由焦点树完成。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            close();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
