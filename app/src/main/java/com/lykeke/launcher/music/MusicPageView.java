package com.lykeke.launcher.music;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudListView;
import com.lykeke.launcher.cloud.CloudPlaySource;
import com.lykeke.launcher.radio.RadioSession;
import com.lykeke.launcher.radio.RadioSnapshot;
import com.lykeke.launcher.ui.CoverGlowPainter;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.ViewOffset;

import java.util.Collections;
import java.util.List;

/**
 * 音乐全屏页（UI 层）。
 *
 * <p>封面位 + 标题/歌手 + 五行歌词（上二行 / 当前行（擦除）/ 下二行，当前行走 {@link LyricWipeTextView} 擦除高亮）
 * + 进度条 + 控制三键 + 底部来源横排。控件一律来自 {@code page_music_full.xml}，
 * 本页只做「绑事件 + 刷界面」，播放编排、曲库扫描、歌词读文件都在
 * {@link MusicPageController} 里。
 *
 * {@link MusicSourceBar} 管，封面与曲目文字由 {@link CoverPresenter} 管——
 * 本页只留「事件 → 控制器」这一层。
 *
 * 只在蓝牙来源态下把系统通知里的曲目刷到本页。蓝牙枚举值删除后它们恒为不可达，
 * 且调用链还要求 {@code LauncherPages} 每次通知都往一个已经只认自己曲库的页面推数据。
 * 系统通知的曲目仍归桌面卡片与 Dock 媒体格消费（{@link com.lykeke.launcher.desktop.MusicCardView}
 * / {@link com.lykeke.launcher.desktop.DockMediaInfo}），本页的曲目只来自播放内核。
 *
 * <p><b>两套输入</b>：触摸与方向键都要能走完。方向键入口在 {@link MusicPageFocusGate}，
 * 云盘列表自带行内焦点（{@link CloudListView}）。
 *
 * 纯转发的监听实现（控制器回调 / 封面观察者 / 拖动回调），见 {@link MusicPageEvents}：
 * 它们是「把一次回调翻成几行界面操作」的对照表，与这套版式本身的渲染没有交集。
 * <b>页面不再实现那三个接口</b>，而是把 {@code MusicPageEvents} 这一台实例挂到
 * 控制器 / 封面加载器 / 进度条上——回调链一个节点都没变，只是转发层换了住处。
 * 版式、绘制顺序、上色点全部原样留在本类。
 */
public class MusicPageView extends LinearLayout implements
        com.lykeke.launcher.theme.IThemeApplier.Listener {

    /** 环形渐变终点色 = 主色压暗到此系数（零 res 改动，见 {@link LyricRingPainter#dimOf}）。 */
    private static final float RING_DIM_FACTOR = 0.45f;

    /**
     *
     * <p><b>补的是用户实报的死路</b>：点「云盘」只弹一句「还没配置云盘地址，请先到设置里填写」，
     * 而全工程没有任何一个叫「设置」的云盘页——用户按这句话去找一定扑空。
     * 现在提示块里就有一枚「去填云盘地址」按钮，点了直接开云盘设置页。
     *
     * <p><b>为什么不在这里直接 new 设置页</b>：{@code ui/CloudSettingsPage} 在 {@code ui} 包、
     * 要 {@code CloudCredentialStore}；音乐页在 {@code music} 包，两边都不知道对方存在。
     * 所以由宿主（{@code desktop/LauncherPages}）注入一个动作——页面只认「按下去做一件事」。
     */
    public interface CloudSetupLauncher {

        /** 用户按了「去填云盘地址」。 */
        void openCloudSetup();
    }

    /**
     *
     * <p><b>为什么是注入而不是本页 new 那一页</b>：曲库页要挂在桌面的 overlay 上，
     * 而 overlay 与 BACK 路由由 {@code desktop/LauncherPages} 掌握。
     * 与 {@link CloudSetupLauncher} 同一口径：页面只认「按下去做一件事」。
     */
    public interface LibraryLauncher {

        /** 用户按了「曲库」。 */
        void openLibrary();
    }

    /** 曲库页出口；null 时那枚入口不显示（不留一个按了没反应的钮）。 */
    private LibraryLauncher libraryLauncher;

    private MusicQueueLauncher queueLauncher;

    private static final int ACTION_PREVIOUS = 0;
    private static final int ACTION_TOGGLE = 1;
    private static final int ACTION_NEXT = 2;

    final MusicPageController controller;
    /** 控制器是不是本页自建的：只有自建的才由本页 {@link #onDetachedFromWindow} 关闭。 */
    private final boolean ownsController;
    final CoverPresenter cover;
    final MusicSourceBar sourceBar;
    final MusicRecentRecorder recentRecorder;
    /** 按来源改版式（云盘态让高度给目录列表），见 {@link SourceLayout}。 */
    private final SourceLayout sourceLayout;
    /**
     *
     * 搜台、扫描、收藏、三张站点表都要有入口，单块面板装不下（它还得独占方向键）。
     * 三块合进 {@link RadioSection}，本页只留一句显隐。
     */
    final RadioSection radioSection;

    /**
     *
     * <p>装配细节全在 {@link EmptyLibraryHint}；本页只给它一个重扫出口，
     * 并在曲目数 / 来源变化时刷一次显隐。
     */
    final EmptyLibraryHint emptyHint;

    /**
     *
     * <p>只有「切云盘时发现没配地址」才显示；提示文字与「去填云盘地址」按钮在同一个容器里，
     * 所以只要提示在屏上，出口就一定在屏上——这正是这一轮要修的「文案指路、路却不存在」。
     */
    private View cloudSetupBlock;
    /** 云盘设置页的出口，由宿主注入；null 时按钮不显示（不留一个按了没反应的钮）。 */
    private CloudSetupLauncher cloudSetupLauncher;

    LyricPane lyricPane;
    PlayTimeLabels timeLabels;
    private UpNextLabel upNextLabel;
    SeekProgressBar progress;
    private ImageView playIcon;
    private TextView playLabel;
    private MusicWaveView wave;

    List<LyricLine> lines = Collections.emptyList();
    boolean playing;
    /** 封面外圈：环形歌词进度（#54）与径向辉光（#29）。 */
    private final LyricRingPainter ringPainter;
    final CoverGlowPainter glowPainter;
    /**
     *
     * <p><b>为什么抽出</b>：本类开工时已 550 行纯代码（门槛 500）——
     * 那一段七十多行的取色 / 换底与播放编排无关，搬走之后页面才有额度接
     * 「分享歌词」入口。行为与抽出前逐行等价。
     */
    private final MusicPageInk ink;
    /**
     *
     * <p><b>投屏是播放域的动作</b>，所以入口在音乐页（不是曲库页）：
     * 用户在这里按「投屏」，推出去的就是此刻正在放的那一首。
     *
     * <p><b>为什么是 final</b>：投屏运行时与它的入口是**一对**，
     * 入口建好之后就不该再被换成另一个（换了就会出现「按的是新入口、
     * 跑的是旧运行时」）。所以在构造期一次建好。
     */
    private final MusicCastEntry castEntry;
    /** 投屏运行时（回调翻成界面状态）。 */
    private final MusicCastHost castHost;

    /**
     *
     * <p>它同时是控制器监听 / 封面观察者 / 拖动监听：三条都只是「一次回调 → 几行界面操作」，
     * 与版式和绘制无关。页面把这一台实例挂到三个注册点上，回调链节点与抽出前一致。
     */
    private final MusicPageEvents events;
    /**
     *
     * <p><b>为什么从 {@code MusicPageInk} 搬到这里</b>：模糊底靠
     * {@link com.lykeke.launcher.ui.PageGlassSurface#blurredBaseFor} 按页根宽高去取，
     * 而构造期页根还没量过尺寸（宽高 0）→ 取不到 → 玻璃退化成「没有模糊底」那一档。
     * {@link com.lykeke.launcher.ui.PageGlassBinder} 自带「布局跑完再铺一次」，
     * 所以<b>铺玻璃这件事必须由页根自己持有</b>，不能挂在一次上色里——
     * 上色只在构造期与切档时各跑一次，永远等不到布局。
     *
     * <p><b>为什么本页要自己 new 而不是复用 {@link MusicPageInk}</b>：当时
     * {@code MusicPageInk} 直接调 {@code PageGlassSurface.apply(...)} 绕过了 binder，
     * 于是全站八个二级页里只有这一页永远停在「无模糊底」那一档——
     * 现在与其它七页（驾驶模式 / 更新 / 定时任务 / HUD 扫描 / 壁纸 / Dock / 小部件）
     * <b>同一套机制、同一个入口</b>。
     */
    private final com.lykeke.launcher.ui.PageGlassBinder glass;

    /**
     *
     * <p>四个入口（曲库 / 播放队列 / 投屏 / 分享歌词）原来贴在屏幕最底，
     * 正好压在桌面 Dock 那条水平带上（实拍可见「未播放」与「曲库」叠字，
     * 且那一带的触摸会被 Dock 抢走）。现在全部搬进这条竖轨。
     */
    private MusicPageActionRail actionRail;

    public MusicPageView(Context context) {
        this(context, null);
    }

    /**
     *
     * <p><b>为什么要复用</b>：桌面音乐卡片切源用的也是这个控制器
     * （{@code desktop/DesktopMusicHost} 持有同一份）。全屏页若再 {@code new} 一个，
     * 卡片切到本地时起播的是桌面那份，而全屏页显示的是自己那份的空曲库——
     * 用户看到「切了、页面上却没歌」。一份控制器是「切换真的影响播放」的前提。
     *
     * @param context    上下文
     * @param shared     宿主持有的控制器；null 时自建一份（单独使用本页的旧路径仍可用）
     */
    public MusicPageView(Context context, MusicPageController shared) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_music_full, this, true);
        // ownsController：只有自建的那份才由本页关闭。宿主那份归宿主释放
        ownsController = shared == null;
        controller = shared != null ? shared : new MusicPageController(context);
        recentRecorder = new MusicRecentRecorder(context);
        int accent = getResources().getColor(R.color.accent);
        glowPainter = new CoverGlowPainter(accent);
        ringPainter = new LyricRingPainter(getResources(), accent,
                LyricRingPainter.dimOf(accent, RING_DIM_FACTOR));
        collectViews();
        cover = new CoverPresenter(context,
                (ImageView) findViewById(R.id.iv_music_page_art),
                (TextView) findViewById(R.id.tv_music_page_title),
                (TextView) findViewById(R.id.tv_music_page_artist));
        buildPanes(this);
        emptyHint = MusicPageParts.emptyHint(this, controller);
        sourceLayout = new SourceLayout(this);
        radioSection = MusicPageParts.radioSection(this, context);
        sourceBar = MusicPageParts.sourceBar(this, context);
        radioHost = new RadioPageBinding(radioGateway, radioSection);
        radioSection.bind(radioHost);
        sourceBar.setCloudActions(cloudPicker);
        bindControls();
        events = new MusicPageEvents(this);
        bindListeners(context);
        ink = new MusicPageInk(this, cover, lyricPane, timeLabels, upNextLabel, playLabel, wave,
                ringPainter, glowPainter, emptyHint, radioSection);
        castHost = new MusicCastHost(context, null);
        castEntry = new MusicCastEntry(this, castHost);
        // 不再是「构造期铺一次、模糊底永远取不到」。必须在 buildActionRail 之前建好：
        // 竖轨坐在这块玻璃上面。
        glass = new com.lykeke.launcher.ui.PageGlassBinder(this, R.id.music_page_root);
        glass.bind();
        // 竖轨由 bindPageEntries 造（**只造一次**——见那一句的注释）。
        bindPageEntries(context);
        sourceBar.rebuild(controller.source(), sourceChipActions);
        syncLyricsVisibility(controller.source());
        applyDayNightPalette();
        adaptiveInk = new MusicAdaptiveInkRefresher(this, new Runnable() {
            @Override
            public void run() {
                applyDayNightPalette();
            }
        });
    }

    /**
     *
     * <p>见 {@link MusicAdaptiveInkRefresher} 的类注释——那一条链讲清了
     * 「为什么构造期与 {@code onAttachedToWindow()} 那两次刷都白刷」。
     */
    private final MusicAdaptiveInkRefresher adaptiveInk;

    /**
     *
     * <p><b>为什么单独成方法</b>：构造体已经贴着「单函数 ≤50 行」的门槛
     * 这一段本身是一句「页面有哪些入口、装在哪儿」的正文，抽出来放这里最贴切。
     *
     * <p><b>顺序要紧</b>：竖轨**先**造好（后面三个入口都要从它那里拿项），
     * 然后接焦点，再接三个入口的出口。
     */
    private void bindPageEntries(Context context) {
        buildActionRail();
        linkRailIntoContent();
        focusGate.setFallback(actionRailItem(MusicPageActionRail.ITEM_LIBRARY));
        focusGate.takeOnAttach();
        LyricShareEntry.bind(this);
        castEntry.bind();
        castHost.setListener(castEntry);
    }

    /**
     *
     * <p><b>为什么高度由代码算</b>：竖轨的下沿要让开桌面 Dock 那条水平带，
     * 而 Dock 高度有三档（紧凑 / 标准 / 宽松），写死在 XML 里必有一档压住 Dock。
     * 这里按「可用高 − 让位」算出来，让位那一条令牌是
     * {@code music_page_rail_bottom_inset}（三档各自按本档 Dock 高 + Dock 下边距取值）。
     *
     * <p><b>为什么不在构造期算死</b>：构造期视图还没量过尺寸，
     * {@code getHeight()} 恒为 0——那时候算出来的竖轨高度也是 0。
     * 因此这里先挂一个「宽度已知、高度待定」的参数，
     * 再在 {@link #onSizeChanged} 里按真实高度补上。
     *
     * <p><b>为什么条目不满格</b>：四项共 4 × 64dp，剩下的那段空在下沿——
     * 那正是让开 Dock 的那一段。竖轨自己不满格，条目就不会压到 Dock 上。
     */
    private void buildActionRail() {
        FrameLayout host = findViewById(R.id.fl_music_page_rail);
        if (host == null) {
            return;
        }
        actionRail = new MusicPageActionRail(getContext());
        int width = getResources().getDimensionPixelSize(R.dimen.music_page_rail_width);
        int topInset = getResources().getDimensionPixelSize(R.dimen.music_page_rail_top_inset);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width,
                FrameLayout.LayoutParams.MATCH_PARENT);
        params.topMargin = topInset;
        host.addView(actionRail, params);
    }

    /**
     *
     * <p><b>为什么用 {@code onSizeChanged} 而不是构造期算</b>：
     * 构造期视图还没量过，{@code getHeight()} 恒为 0。
     *
     * @param w  新宽
     * @param h  新高
     * @param oldW 旧宽
     * @param oldH 旧高
     */
    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        applyActionRailHeight(h);
        // 要等布局回来补刷一次——采样（{@code ui/BackdropLuminance}）要视图
        // 有宽高且在窗口上，构造期两者都不满足 → 恒采不到 → 墨色只能按档兜底，
        // 也就是改前那个样子。
        //
        // 「壁纸模糊位图已就绪」（它是异步解码出来的），而自适应链要的是后者。
        // 补刷改由 {@link MusicAdaptiveInkRefresher} 负责：它把「视图有尺寸 +
        // 在窗口上 + 壁纸位图就绪」三条一起等齐，齐了才刷那一次。
    }

    /**
     *
     * <p><b>为什么上下都要扣</b>：竖轨是 {@code fl_music_page_rail}（整页高）的子视图，
     * 它自己带一个上边距（{@code music_page_rail_top_inset}，让开桌面左上角那两行时间），
     * 高度再扣掉下边那一段（{@code music_page_rail_bottom_inset}，让开 Dock），
     * 它的<b>下沿</b>才真的停在 Dock 那条带之上。
     *
     * @param available 可用高度（px）
     */
    private void applyActionRailHeight(int available) {
        if (actionRail == null || available <= 0) {
            return;
        }
        ViewGroup.LayoutParams params = actionRail.getLayoutParams();
        if (params == null) {
            return;
        }
        int bottom = getResources().getDimensionPixelSize(
                R.dimen.music_page_rail_bottom_inset);
        int top = getResources().getDimensionPixelSize(R.dimen.music_page_rail_top_inset);
        int height = Math.max(0, available - bottom - top);
        if (params.height != height) {
            params.height = height;
            actionRail.setLayoutParams(params);
        }
    }

    /**
     * 竖轨里某一项（接线用）。
     *
     * @param index 项号（{@link MusicPageActionRail#ITEM_LIBRARY} 等）
     * @return 那一项；竖轨不在或下标越界时返回 null
     */
    View actionRailItem(int index) {
        return actionRail == null ? null : actionRail.itemView(index);
    }

    /**
     *
     * <p><b>接哪一枚</b>：内容区里第一枚可聚焦的控件——播放控制三键里的「上一首」。
     * 竖轨在最左，按 RIGHT 进内容区最自然的一站就是正在放的那一首歌旁边。
     *
     * <p><b>接不上也不留坑</b>：那一枚不在（页面切到云盘态）时就不接，
     * RIGHT 自然走几何搜索——不会把焦点送进一个看不见的地方。
     */
    private void linkRailIntoContent() {
        if (actionRail == null) {
            return;
        }
        View content = findViewById(R.id.btn_music_page_prev);
        actionRail.linkRightInto(content);
        actionRail.linkLeftBack(content);
    }

    /**
     * 竖轨里某一项的**文字块**（改文案 / 改字色用）。
     *
     * @param index 项号
     * @return 那一项的文字；竖轨不在或下标越界时返回 null
     */
    TextView actionRailLabel(int index) {
        return actionRail == null ? null : actionRail.labelOf(index);
    }

    /**
     *
     * <p><b>为什么单独成方法</b>：构造体已经贴着「单函数 ≤50 行」的门槛。
     * 这三句是同一件事（「让外面那三套系统在变化时叫到本页」），
     * 与「按 id 造控件」「造上色对象」都是并列的一段，拆开之后构造体回到 37 行。
     *
     * @param context 宿主上下文（封面加载器要它）
     */
    private void bindListeners(Context context) {
        controller.setListener(events);
        CoverLoader.get(context).addObserver(events);
        progress.setOnSeekListener(events);
    }

    /**
     * 造三块「分栏面板」：右栏歌词、左栏时刻、左栏底部「接下来播什么」。
     *
     * 这三块是同一件事（左右分栏的三处文字位），且都不持有外部依赖、只吃页面自己，
     * 拆出去之后构造体再往里加东西不至于立刻撞线。
     *
     * 「选中某一行 → 跳到那一行」由 {@link MusicPageController#seekTo(int)} 执行，
     * 界面层只负责把「跳到第几毫秒」这句话说出来。
     *
     * @param page 宿主页面（三块都挂成它的子视图或读它的布局）
     */
    private void buildPanes(MusicPageView page) {
        lyricPane = new LyricPane(page);
        lyricPane.setSeekSink(new LyricPane.SeekSink() {
            @Override
            public void onSeekTo(long positionMs) {
                seekLyricTo(positionMs);
            }
        });
        timeLabels = new PlayTimeLabels(page);
        upNextLabel = new UpNextLabel(page);
    }

    /**
     *
     * <p><b>为什么是「纯转发」</b>：真正 seek 的活由 {@link MusicPageController} 做
     * （它才有播放内核与拒绝回调），界面层不重写播放器逻辑。
     *
     * @param positionMs 目标毫秒
     */
    private void seekLyricTo(long positionMs) {
        if (controller == null || positionMs < 0L || positionMs > Integer.MAX_VALUE) {
            return;
        }
        controller.seekTo((int) positionMs);
    }

    /**
     *
     * <p>只由 {@code MusicPageParts.emptyHint} 的重扫出口调——
     * 它是包内方法而不是 private，因为那段回调搬到了 {@link MusicPageParts}。
     */
    void toastRescanStarted() {
        toast(R.string.music_rescan_started);
    }

    /**
     * 当前曲目（「分享歌词」拼文本要用）。
     *
     * @return 当前曲目；没有在播的曲目时返回 {@code null}
     */
    LocalSong currentSong() {
        return controller == null ? null : controller.current();
    }

    /**
     * 当前歌词的纯文本行（丢掉时间轴）。
     *
     * @return 纯文本行；没有歌词时是空表（永不为 {@code null}）
     */
    List<String> lyricTexts() {
        return LyricShareText.textsOf(lines);
    }

    /** 来源片重建一次（抽出去的 {@link MusicPageInk} 要它——上色顺序见那边的类注释）。 */
    void rebuildSourceChips() {
        if (sourceBar != null && controller != null) {
            sourceBar.rebuild(controller.source(), sourceChipActions);
        }
    }

    /**
     * 绕封面外框画辉光（#29）与环形歌词进度（#54）。
     *
     * 辉光 → {@code super.dispatchDraw}（封面与文字）→ 环形进度。
     * <ol>
     *   <li><b>辉光在 super 之前</b>：它是「封面后面那一层」。原来写在 super 之后，
     *       一圈 30% 不透明的光糊在唱片<b>表面</b>上，看着像封面发绿，不像光晕；</li>
     *   <li><b>环形进度仍在最后</b>：3dp 的细环要压在封面边缘之上才看得清，
     *       它本来就该是「最上面那一层」。</li>
     * </ol>
     * 三者的先后不是风格问题——一前一后对调就是「有光晕」与「糊了」的区别。
     *
     * <ul>
     *   <li><b>坐标</b>：画笔拿到的是 {@code anchor.getLeft()/getTop()}（相对父容器），
     *       而画布是本页的坐标系。封面嵌在多层容器里，直接用会整体画高一百多像素。
     *       这里先用 {@link ViewOffset#in} 把封面换算到本页坐标系，再交给画笔；</li>
     *   <li><b>空态</b>：原来只判 {@code art.getVisibility()==VISIBLE}，而空曲库时
     *       封面所在的「正在播放」块是 GONE、封面自己仍是 VISIBLE——于是空态还画着一圈光。
     *       改成判 {@code art.isShown()}（视图及其所有祖先都可见才算显示在屏上），
     *       空态一张光都不画。</li>
     * </ul>
     */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        ImageView art = cover.artView();
        // isShown()：封面真的显示在屏上（自身 + 所有祖先都可见）。空曲库时
        // 「正在播放」块 GONE，封面自身仍是 VISIBLE，必须靠它才能把光也收掉。
        int[] origin = art != null && art.isShown() ? ViewOffset.in(art, this) : null;
        // 拿回落色硬顶在夜间档就是一圈白罩在黑胶占位图上（实拍：一大团灰雾）。
        if (origin != null && glowPainter.hasSampledCover()) {
            glowPainter.draw(canvas, art, glowPainter.color(), origin[0], origin[1]);
        }
        super.dispatchDraw(canvas);
        if (origin != null) {
            ringPainter.drawAround(canvas, art, LyricRingPainter.fractionOf(lines,
                    LyricTimeline.indexOf(lines, events.lastPositionMs()), durationMsOf()),
                    origin[0], origin[1]);
        }
    }

    /** 当前曲目总长（毫秒）；0 表示拿不到真实时长（环进度据此不画）。 */
    private int durationMsOf() {
        return events == null ? 0 : events.durationMs();
    }

    /**
     * 重新挂窗口时把封面观察者接回来：桌面音乐页是「摘下 → 加回」的开关方式
     * （{@code LauncherPages}），摘时必须注销（否则静态单例一直引用已释放的页面），
     * 加回就必须再注册一次，否则收不到封面回调，一直停在占位图。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        CoverLoader.get(getContext()).addObserver(events);
        //
        // 曲库页 / 队列页与音乐页共用同一份控制器，打开它们时监听者会被换走
        // （setListener(libraryPage)），本页 onDetachedFromWindow 又只摘自己。
        // 返回音乐页时走的正是这里——若不重挂，页会停在占位态：
        // 实测曲库页点歌后队列已建（prefs music_queue_v1 index=0）、AudioFocus 已请求、
        // ExoPlayer 已 Init，但返回后的音乐页仍显示「音乐 / 点一下开始播放」。
        if (controller != null && !ownsController) {
            controller.setListener(events);
        }
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
        applyDayNightPalette();
        // 才可能齐；齐了之后补刷一次自适应墨色（见 MusicAdaptiveInkRefresher）。
        if (adaptiveInk != null) {
            adaptiveInk.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        CoverLoader.get(getContext()).removeObserver(events);
        // 不摘的话，用户改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
        if (glass != null) {
            glass.unbind();
        }
        if (castEntry != null) {
            castEntry.release();
        }
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
        // 页面摘下窗口后视图没有 window token，采样条件永远不齐——
        // 重试继续跑就是白占主线程。
        if (adaptiveInk != null) {
            adaptiveInk.stop();
        }
        // 宿主那份控制器由宿主释放（关页只是退出页面，桌面卡片还要继续用它切源），
        // 这里只把监听交还——不交还的话曲子继续往一个已销毁的视图里写字。
        //
        // 而 openMusicLibrary() 是先构造曲库页（构造期已把自己挂成监听者）、
        // 再把本页从 overlay 摘掉——无条件 restoreListener(null) 会把刚挂上的
        // 曲库页监听者一并摘成 null（实测：曲库扫出 1 首，界面仍停在「曲库是空的 / 0 首」）。
        if (ownsController) {
            controller.close();
        } else if (controller != null) {
            controller.detachListener(events);
        }
    }

    /** 主题色变了（日夜切档）：整页按新档重刷一遍黑白配色。 */
    @Override
    public void onThemeChanged(com.lykeke.launcher.theme.ThemeColors colors) {
        applyDayNightPalette();
    }

    /**
     *
     * <p><b>为什么音乐页一直没跟日夜</b>：它的布局根底色、标题、歌手、歌词三行、
     * 播放键、来源芯片全是写死的深色令牌（{@code @color/bg} / {@code @color/fg} /
     * {@code @color/muted_fg} / {@code @color/accent}），全页没有一处读日夜档。
     * 日间档下整页仍是深底，与桌面「白天是白」对不上（用户当面提的就是这一条）。
     *
     * <p>本方法是<b>唯一</b>上色点：底、三档字色、波形、环形进度、封面辉光、
     * 播放键与来源芯片的底全在这里按 {@code SoftGlassScheme} 的角色取。
     * 页面里不再出现第二个取色口径。
     */
    private void applyDayNightPalette() {
        if (ink == null) {
            return;
        }
        ink.apply();
        if (actionRail != null) {
            actionRail.applyNight(PageNightMode.mode() == 1);
        }
    }

    /**
     *
     * <p>只有收音机态显示。进这一态时<b>立刻刷一次</b>读数：绑定是上一句
     * {@code useRadioSource()} 里刚发起的，此刻大概率还没连上，界面会如实显示
     * 「正在连接」；随后每次按键都会重新刷（{@link RadioPanel#refresh()}），
     * 用户按一下就能看到真值。不做定时轮询——收音机没有进度，静止的读数不需要节拍。
     *
     * @param source 当前来源
     */
    void syncRadioPanel(CloudPlaySource source) {
        radioSection.apply(source == CloudPlaySource.RADIO, true);
    }

    /**
     * 按来源切版式：云盘态把歌词区与黑胶封面收起，把高度让给目录列表。
     *
     * <p>三处改动（歌词区显隐、封面段权重、黑胶封面显隐）全在 {@link SourceLayout} 一处，
     * 本页只转发一行——理由见该类的类注释。
     *
     * @param source 当前来源
     */
    void syncLyricsVisibility(CloudPlaySource source) {
        sourceLayout.apply(source);
    }

    /**
     *
     * <p><b>为什么要有这个口</b>：空曲库那一态在真机上极难复现
     * （要真的把 U 盘拔了、而且启动时就没扫到歌），
     * 于是「空态长什么样」此前只能靠猜。
     *
     * <p><b>为什么不伪造渲染</b>：本方法只替换<b>一条输入</b>
     * （「本机曲库是空的」），其余全部走生产路径：
     * <ul>
     *   <li>显隐仍由 {@link EmptyLibraryHint} 的唯一判定处决定；</li>
     *   <li>空态块里的文案与那枚「重新扫描曲库」按钮都是真的、都能按；</li>
     *   <li>配色仍走 {@link MusicPageInk} 的当档上色。</li>
     * </ul>
     * 换句话说：拍出来的那张图就是生产渲染，只是这台机器恰好没歌。
     *
     * <p><b>生产路径不受影响</b>：正式包里没有任何调用点，
     * 只有 debug 取证页会调它（{@code GlassProbeActivity}）。
     *
     * @param empty true 表示强制空态；false 表示回到内容驱动
     */
    public void forceEmptyLibrary(boolean empty) {
        if (emptyHint == null) {
            return;
        }
        emptyHint.forceEmpty(empty);
        emptyHint.sync(controller == null ? null : controller.source(),
                controller == null ? 0 : controller.songCount());
    }

    /**
     *
     * <p><b>为什么波形跟着进度而不是自己计时</b>：进度是播放器的真值，
     * 波形自己再计一份表就会与歌错位（暂停不动、拖动之后还在原处）。
     * 本方法只做一次转发，柱高怎么算全在 {@link WaveformData}（纯函数，可单测）。
     *
     * @param positionMs 当前播放位置
     */
    void advanceWave(int positionMs) {
        if (wave == null) {
            return;
        }
        wave.setPlaying(playing);
        wave.setWavePosition(positionMs);
    }

    /**
     *
     * <p>队列是控制器手里那一份（{@link MusicPageController#queue()}），
     * 本页只读不写——改队列是队列页的事。
     */
    void syncUpNext() {
        if (upNextLabel == null || controller == null) {
            return;
        }
        // 还没起播时队列可能是「最后一首」，那一行会写「这是队列里的最后一首」——
        upNextLabel.sync(controller.current() == null ? null : controller.queue());
    }

    // ---------------- 内部 ----------------

    final MusicPageFocusGate focusGate = new MusicPageFocusGate(this);

    /** 三片来源片的动作。 */
    final MusicSourceBar.Actions sourceChipActions = new MusicSourceBar.Actions() {
        @Override
        public void useLocal() {
            controller.useLocalSource();
        }

        @Override
        public void useCloud() {
            int result = controller.useCloudSource();
            if (result == MusicPageController.CLOUD_OK) {
                syncCloudSetupBlock(false);
                return;
            }
            // 其余失败（连不上 / 密码问题）仍然只用 Toast——那些不是「去填一下就能好」。
            syncCloudSetupBlock(result == MusicPageController.CLOUD_NOT_CONFIGURED);
            toast(result == MusicPageController.CLOUD_NOT_CONFIGURED
                    ? R.string.music_cloud_not_configured : R.string.music_cloud_unavailable);
        }

        @Override
        public void useBluetooth() {
            if (!BluetoothMusicSource.launch(getContext())) {
                toast(R.string.vehicle_control_bt_unavailable);
            }
        }

        /**
         *
         * <p><b>三个码给三句不同的话</b>：
         * <ul>
         *   <li>{@code RADIO_UNSUPPORTED}——这台车没有这个服务（永久事实，别再试）；</li>
         *   <li>{@code RADIO_CONNECTING}——请求已发出，在等结果。此时<b>不弹提示</b>：
         *       收音机块已经亮出「正在连接车机收音机…」，再弹一个 Toast 等于同一句话说两遍；
         *       真正的失败由 {@code onRadioFailed} 统一提示；</li>
         *   <li>{@code RADIO_BUSY}——上一次还没收口。同样不弹：用户看到的就是
         *       「还在连」，这正是当前正在发生的事。</li>
         * </ul>
         * 其余（{@code RADIO_UNAVAILABLE}）当场就失败，立刻说一句。
         */
        @Override
        public int useRadio() {
            int result = controller.useRadioSource();
            if (result == MusicSourceHost.RADIO_CONNECTING
                    || result == MusicSourceHost.RADIO_BUSY) {
                return result;
            }
            if (result != MusicSourceHost.RADIO_OK) {
                toast(result == MusicSourceHost.RADIO_UNSUPPORTED
                        ? R.string.music_radio_no_service : R.string.music_radio_unavailable);
            }
            return result;
        }
    };

    /**
     *
     * <p>真正的动作落点在 {@link RadioPageBinding}：九个码翻成协议调用、点台要「先切波段
     * 再设频率」、收藏要先读快照——那些判断与页面的歌词 / 封面 / 云盘没有交集，
     * 留在页面里只会把本类顶过 500 行门槛。
     */
    private final RadioPageBinding radioHost;

    /**
     * 收音机三个来源问题（等级 / 快照 / 会话）的转接口，供 {@link RadioPageBinding} 取用。
     *
     * <p>控制器手里握着 {@code RadioServiceClient}，本页只把它的三句话转出去，
     * 不让动作层认识控制器的其余接口（云盘、歌词、曲库都与它无关）。
     */
    private final RadioGateway radioGateway = new RadioGateway() {
        @Override
        public int level() {
            return controller.radioLevel();
        }

        @Override
        public RadioSnapshot snapshot() {
            return controller.radioSnapshot();
        }

        @Override
        public RadioSession session() {
            return controller.radioSession();
        }
    };

    /** 云盘列表点了一条：目录就进，音频就播。 */
    private final MusicSourceBar.CloudActions cloudPicker = new MusicSourceBar.CloudActions() {
        @Override
        public void onEntryPicked(CloudEntry entry) {
            if (entry.isDir()) {
                controller.openCloudDir(entry.path);
                return;
            }
            controller.playCloudEntry(entry);
        }

        @Override
        public void onUp() {
            controller.cloudUp();
        }
    };

    private void collectViews() {
        progress = (SeekProgressBar) findViewById(R.id.pb_music_page_prog);
        playIcon = (ImageView) findViewById(R.id.iv_music_page_play_icon);
        playLabel = (TextView) findViewById(R.id.tv_music_page_btn_play);
        wave = (MusicWaveView) findViewById(R.id.wave_music_page);
        cloudSetupBlock = findViewById(R.id.ll_music_page_cloud_setup);
        progress.setMax(SeekProgressBar.STEPS);
    }

    /**
     *
     * <p>没注入时那个按钮一直 {@code GONE}：宁可不显示，也不留一个按下去没反应的钮。
     *
     * @param launcher 打开云盘设置页的动作；null 表示本页没有这个出口
     */
    public void setCloudSetupLauncher(final CloudSetupLauncher launcher) {
        this.cloudSetupLauncher = launcher;
        View button = findViewById(R.id.btn_music_page_cloud_setup);
        if (button == null) {
            return;
        }
        if (launcher == null) {
            button.setVisibility(GONE);
            return;
        }
        button.setVisibility(VISIBLE);
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                launcher.openCloudSetup();
            }
        });
    }

    /**
     *
     * <p>与 {@link #setLibraryLauncher} 同一口径：没注入时入口不显示。
     *
     * @param launcher 打开队列页的动作；null 表示本页没有这个出口
     */
    public void setQueueLauncher(MusicQueueLauncher launcher) {
        this.queueLauncher = launcher;
        MusicPageEntryBinder.bindQueueEntry(this, launcher);
    }

    /**
     *
     * <p>与 {@link #setCloudSetupLauncher} 同一口径：没注入时入口不显示。
     *
     * @param launcher 打开曲库页的动作；null 表示本页没有这个出口
     */
    public void setLibraryLauncher(LibraryLauncher launcher) {
        this.libraryLauncher = launcher;
        MusicPageEntryBinder.bindLibraryEntry(this, launcher);
    }

    /**
     *
     * <p>只由「切云盘的结果码」驱动：{@code CLOUD_NOT_CONFIGURED} 时显示，其余一律收起。
     * 切成功也要收起——用户填完地址回来再点一次云盘，那块提示必须跟着消失。
     *
     * （{@link MusicPageController#useCloudSource()} 不配置就保持不变并返回结果码），
     * 所以 {@code onSourceChanged} 一次都不会来，{@link SourceLayout} 仍停在本地版式：
     * 「本地曲库为空」190px + 「还没配置云盘地址」142px + 歌词 192px + 波形 64px
     * + 控制键 92px = 680px，加上页边距，把最下面的控制键与<b>整个来源片</b>推出屏外——
     * 用户看到的就是错位。
     * <p>因此这块提示一旦亮出来，就<b>同时按云盘态收一次版式</b>：
     * 说的和做的一致（正在引导用户去配云盘，页面就该是云盘态的紧凑版），
     * 收起时再按当前来源还原一次。判定仍只有 {@link SourceLayout} 一处。
     *
     * @param show true 表示亮出「还没配置云盘地址 + 去填云盘地址」
     */
    void syncCloudSetupBlock(boolean show) {
        if (cloudSetupBlock == null) {
            return;
        }
        // 没出口就没有可点的按钮，整块不显示（否则又是一句指不到路的提示）
        boolean visible = show && cloudSetupLauncher != null;
        cloudSetupBlock.setVisibility(visible ? VISIBLE : GONE);
        // 提示亮着 → 按云盘态的紧凑版式排；收起 → 回到当前来源该有的版式
        sourceLayout.apply(visible ? CloudPlaySource.CLOUD : controller.source());
        if (!visible) {
            return;
        }
        // 方向键要停得到那枚按钮：车机上没有触摸屏也必须走得过去。
        // 这枚按钮是可点条目，不带 touchFocus，touch mode 下普通 requestFocus 会返回 false。
        View button = findViewById(R.id.btn_music_page_cloud_setup);
        if (button != null) {
            button.requestFocusFromTouch();
        }
    }

    /**
     * 装上播放控制三键的点击。
     *
     * 那一段不再留在本页。
     */
    private void bindControls() {
        bindControl(R.id.btn_music_page_prev, ACTION_PREVIOUS);
        bindControl(R.id.btn_music_page_play, ACTION_TOGGLE);
        bindControl(R.id.btn_music_page_next, ACTION_NEXT);
    }

    /** 三键共用一个监听：动作码决定调哪个控制器方法，不写三份匿名类。 */
    private void bindControl(int viewId, final int action) {
        findViewById(viewId).setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                perform(action);
            }
        });
    }

    private void perform(int action) {
        if (action == ACTION_PREVIOUS) {
            controller.playPrevious();
        } else if (action == ACTION_NEXT) {
            controller.playNext();
        } else {
            controller.toggle();
        }
    }

    void updatePlayButton() {
        playIcon.setImageResource(playing ? R.drawable.ic_music_pause : R.drawable.ic_music_play);
        playLabel.setText(playing ? R.string.music_pause : R.string.music_play);
        if (wave != null) {
            wave.setPlaying(playing);
        }
        // 这里只报「在不在播」——判定不该有两份。
        ImageView art = cover.artView();
        if (art instanceof com.lykeke.launcher.ui.VinylCoverView) {
            ((com.lykeke.launcher.ui.VinylCoverView) art).setPlaying(playing);
        }
    }

    /**
     * 五行歌词：上二行 / 当前行（擦除）/ 下二行。
     *
     * 包括「歌词为空时那句人话」。本页只转发一次。
     */
    void renderLyric(int positionMs) {
        if (lyricPane != null) {
            lyricPane.render(lines, positionMs, controller != null && controller.current() != null);
        }
    }

    /**
     *
     * 左栏歌手那一行写的是「歌手 – 专辑」；曲目数与时长在旧版是混在这一行里的，
     * 曲目数在曲库页看更合适。于是这一行只留「歌手 – 专辑」——
     * 它是「这一首是谁唱的」，不是「曲库里有多少歌」。
     *
     * @param song 当前曲目
     * @return 歌手行文本
     */
    String artistOf(LocalSong song) {
        String artist = cover.emptyFallback(song.artist, R.string.music_unknown_artist);
        String album = song.album == null ? "" : song.album.trim();
        if (album.isEmpty()) {
            return artist;
        }
        return artist + " · " + album;
    }

    void toast(int stringRes, String... args) {
        String text = args.length == 0
                ? getContext().getString(stringRes)
                : getContext().getString(stringRes, (Object[]) args);
        Toast.makeText(getContext(), text, Toast.LENGTH_SHORT).show();
    }

    /**
     *
     * <p><b>为什么在页面这一层接</b>：焦点在歌词块上时，按键先到那一格；
     * {@code TextView} 自己不消费 {@code DPAD_UP} / {@code DPAD_DOWN}，
     * 按键会照常冒到页面，由这里转给 {@link LyricPane#onKeyDown(int, KeyEvent)}。
     * <b>判定只有一处</b>（在歌词块那一格），不在两个地方各接一遍。
     *
     * <p><b>其余按键照旧上浮</b>：歌词没获焦时不消费任何键，
     * 页面原有的焦点链（竖轨 / 播放控制 / 进度条）不受影响。
     *
     * @param keyCode 键码
     * @param event   事件
     * @return true 表示本页消费了这次按键
     */
    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (lyricPane != null && lyricPane.onKeyDown(keyCode, event)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
