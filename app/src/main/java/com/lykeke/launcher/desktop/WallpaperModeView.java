package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.music.LyricStageView;
import com.lykeke.launcher.music.LyricWindowListener;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.weather.Weather;

import java.util.Collections;
import java.util.List;

/**
 * 壁纸模式视图：壁纸铺底 + 大字时间 + 磁贴（顺序与显隐由设计器配置决定）。
 *
 * <p>只做展示与焦点编排，不碰存储：磁贴清单从 {@link IDesignerController} 读
 * （{@link IDesignerController#MODE_WALLPAPER} 那份），本类按 order 摆放、按 visible 收敛显隐，
 * 不改配置本身，也不落盘。
 *
 * <p><b>排布规则</b>：按每块磁贴的尺寸档（{@code TileConfig.size()}）分容器——
 * {@link IDesignerController#SIZE_LARGE} 大卡里清单第一块进上排大卡位（时钟右侧），其余按序进下排；
 * {@link IDesignerController#SIZE_SMALL} / {@link IDesignerController#SIZE_WIDE} 小卡进最下面的小卡行。
 * 左右换位因此是看得见的——升到首位就变成大卡。容器参数与格数计算在
 * {@link TileLayoutHelper} 里只写一处，本类只管把视图挂上去。
 *
 * <p><b>出厂版式不变</b>：播放 / 天气 / 胎压三块大卡的位置、权重、间距与加尺寸档之前完全一致；
 * 时钟 / 里程 / 能量三块 1×1 小卡都<b>出厂隐藏</b>（顶部已有大字时钟，同一屏重复显示同一时间违反
 * 「信息只说一次」，见 {@code docs/新版式设计方向.md} §9.4 第 3 条），用户要它们在编辑态自己开。
 *
 * <p><b>编辑态幽灵</b>：编辑态下被隐藏的磁贴也铺出来，否则隐藏项既选不中也切不回来。
 * 「未启用」的视觉标记由覆盖层画虚线框表达（{@link GhostTileStyle}），
 * <b>磁贴本身不压 alpha</b>——压了卡片底与文字会一起变淡，副标题直接读不出来。
 *
 * <p><b>播放磁贴</b>：音乐磁贴在真有歌播放时才出现，这是内容态不是布局态，
 * 与配置的 visible 是「与」关系（配置里隐藏了就始终不出现）。
 *
 * <p><b>迷你时钟只在排版流里</b>：时钟 / 里程 / 能量三块小磁贴都由 {@link TileLayoutHelper}
 * 摆进小卡行 {@code ll_wallpaper_small}（后两块出厂隐藏）。该行永久 {@code GONE}、不占位，
 * 大卡行按 {@code layout_weight} 吃掉剩余高度，因此卡片与 Dock 之间不会留空白带。
 * 桌面上不存在第二块绝对定位的浮动时钟——绝对定位的浮卡会盖住下排大卡（实测压在胎压卡上），
 * 也不进焦点遍历的排版流。
 *
 * <p><b>桌面快捷方式</b>：独立容器 {@code ll_wallpaper_shortcuts} 位于 AppContainerBarView
 * 下方，内含 {@link DesktopShortcutRow}，清单读 {@link IDesktopShortcuts}
 * （用户数据，不进设计器白名单）；空表时整段收起。
 *
 * 本类只建视图与排位，内容由 {@link WidgetHost} 灌。磁贴里的系统小部件视图来自别的进程，
 * 本类不碰它的渲染与配色。
 *
 * 三段数据各走一个既有出口——时间来自 {@link WallpaperClock}（同一份格式化结果，
 * 不写第二份 {@code SimpleDateFormat}）、天气来自 {@link #updateWeather}、
 * 里程来自 {@link MileageHost}（与里程小磁贴同一份快照，不另起线程）。
 * <b>不足两段整卡不显示</b>：判据是卡片的 {@link CombinedCardView#hasContent()}，
 * 与音乐卡「无歌不显示」同一套「内容态与配置显隐取与」的口径——
 * 卡片自己不设显隐，避免两处各设一次打架。
 */
public class WallpaperModeView extends FrameLayout implements IDesignerController.Listener {

    private final WallpaperBackdropView backdrop;
    private final TextView clockView;
    private final TextView dateView;
    private final LinearLayout tilesTopRow;
    private final LinearLayout tilesRow;
    private final LinearLayout tilesSmallRow;

    /**
     * 全在 {@link TileColumnWiring} 里。本类只持有它，并在重排时问一句「现在是几列」。
     */
    private final TileColumnWiring columns;

    /** 网格带（设计器拖拽落点要用）；与 {@link TileColumnWiring#band()} 同一个实例。 */
    private final TileColumnBand gridBand;

    private final ClockTapWiring clockTap;
    private final WeatherCardView weatherCard;
    private final MusicCardView musicCard;
    private final TireCardView tireCard;
    private final ClockTileView clockTile;
    private final MileageTileView mileageTile;
    private final EnergyTileView energyTile;
    private final WidgetTileView widgetTile;
    private final CombinedCardView combinedCard;

    /** 磁贴 token → 视图的登记表：重排取视图、覆盖层打 tag、焦点与动效遍历都走它，不各写一遍。 */
    private final WallpaperTileRegistry tiles = new WallpaperTileRegistry();

    /** 小卡行末尾的快捷方式段（用户数据，不进设计器白名单）。 */
    private final DesktopShortcutRow shortcutRow;
    private LinearLayout shortcutRowHost;

    /** 壁纸模式「快捷方式段该不该显示」的判定 + 行显隐写入（出厂隐藏，见 {@link ShortcutRowVisibility}）。 */
    private final ShortcutRowVisibility shortcutVisibility = new ShortcutRowVisibility();
    private final VehicleControlStripView vehicleControlStrip;
    private final AppContainerWiring appContainer;

    /** 版式规划：按磁贴尺寸档决定进哪个容器（上排大卡 / 下排大卡 / 小卡行）。 */
    private final TileLayoutHelper layout;

    private final WallpaperTileArranger arranger;

    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            refreshClock();
            ticker.postDelayed(this, WallpaperClock.delayToNextMinute());
        }
    };

    /**
     *
     * <p>没有它，用户把车机时间从 14:05 改成 22:26 之后，桌面要等下一次整分钟 tick
     * 才跟着变——这一分钟里屏幕上是错的时刻，用户会以为「这个桌面不读系统时间」。
     * 平时推进仍由 {@link #tickRunnable} 对齐整分钟做，两条路互不重叠。
     */
    private final SystemTimeWatcher timeWatcher = new SystemTimeWatcher();

    private Weather weather;
    private IDesignerController designer;
    private List<TileConfig> tileConfigs = Collections.emptyList();
    private boolean musicPlaying;
    private boolean designEditMode;
    /** 视图是否已从窗口摘下：摘下后里程需求一律记 false，防止摘挂竞态把线程叫回来。 */
    private boolean detached;
    private LyricStageView lyricStage;
    /** 最近一次收到的日夜档：舞台晚挂上时据此补一次色（新建视图不会自己知道当前档）。 */
    private int dayNightMode = DayNightHelper.MODE_DAY;
    /** 磁贴动效接线：挂焦点呼吸 / 按压，首次露脸播一次错峰入场。 */
    private final TileMotionWiring tileMotion;

    /** 顶部大字时钟：格式化 / 日夜字色 / 日期行天气后缀三件事都在它里面。 */
    private final WallpaperClock clock;

    private final BackdropInkHost inkHost;

    /**
     *
     * 这一层负责测壁纸、算 alpha、刷所有卡片。采样时机由
     * {@link WallpaperBackdropView} 驱动（换壁纸 / 切档 / 布局完成各一次），不是每帧算。
     */
    private final CardBackdropHost cardBackdrop;

    public WallpaperModeView(Context context) {
        this(context, null);
    }

    public WallpaperModeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        inflate(context, R.layout.view_mode_wallpaper, this);
        View contentRoot = getChildAt(0);          // 内层根：不设背景，壁纸底铺满
        backdrop = (WallpaperBackdropView) contentRoot.findViewById(R.id.wp_backdrop);
        clockView = (TextView) contentRoot.findViewById(R.id.tv_wallpaper_clock);
        dateView = (TextView) contentRoot.findViewById(R.id.tv_wallpaper_date);
        tilesTopRow = (LinearLayout) contentRoot.findViewById(R.id.ll_wallpaper_top);
        tilesRow = (LinearLayout) contentRoot.findViewById(R.id.ll_wallpaper_tiles);
        tilesSmallRow = (LinearLayout) contentRoot.findViewById(R.id.ll_wallpaper_small);
        weatherCard = (WeatherCardView) contentRoot.findViewById(R.id.card_weather_wallpaper);
        weatherCard.setShowClock(false);           // 卡内自带时钟让位给壁纸大字时间
        musicCard = (MusicCardView) contentRoot.findViewById(R.id.card_music_wallpaper);
        tireCard = (TireCardView) contentRoot.findViewById(R.id.card_tire_wallpaper);
        clockTile = new ClockTileView(context);        // 小磁贴不进 XML：出厂初始化路径不碰它
        clock = new WallpaperClock(clockView, dateView, clockTile);
        mileageTile = new MileageTileView(context);    // 同上：出厂隐藏，构造期不占小卡行
        energyTile = new EnergyTileView(context);
        widgetTile = new WidgetTileView(context);      // 同上：出厂隐藏，等宿主灌内容
        combinedCard = new CombinedCardView(context);  // 同上：出厂隐藏，等三段数据到齐
        combinedCard.setVisibility(GONE);              // 构造期一段数据都没有，先别占位
        combinedCard.setOnContentChanged(this::syncCombinedCard);
        registerTiles();                               // 覆盖层按 tag 认磁贴，不认视图类型
        layout = new TileLayoutHelper(context, musicCard, weatherCard,
                WallpaperTileArranger.leftMarginOf(tireCard));
        layout.setColumns(TileColumnSettings.columns(
                com.lykeke.launcher.domain.SettingsStores.get(context)));
        shortcutRow = new DesktopShortcutRow(context);
        shortcutRow.setOnContentChanged(this::syncSmallRow);
        shortcutRowHost = attachShortcutRow(contentRoot);
        vehicleControlStrip = (VehicleControlStripView) contentRoot.findViewById(
                R.id.view_vehicle_control_strip);
        appContainer = AppContainerWiring.attach(this, contentRoot, tilesTopRow,
                tilesRow, vehicleControlStrip, tilesSmallRow,
                contentRoot.findViewById(R.id.view_app_container_bar));
        columns = TileColumnWiring.attach(context,
                contentRoot instanceof LinearLayout ? (LinearLayout) contentRoot : null,
                tilesTopRow, tilesRow, layout);
        columns.initColumns(layout.columns());
        gridBand = columns.band();
        // 它建得比 appContainer 晚，所以第一道遮罩空过后在第二道补上。
        appContainer.addOverlapView(gridBand);
        clockTap = new ClockTapWiring(clockView, dateView);
        arranger = new WallpaperTileArranger(tiles, tilesTopRow, tilesRow, tilesSmallRow, gridBand);
        tileMotion = new TileMotionWiring(tilesTopRow, tilesRow, tilesSmallRow, gridBand, tiles.all());
        inkHost = new BackdropInkHost(this, backdrop, clock, clockView, dateView, dayNightMode);
        cardBackdrop = new CardBackdropHost(this, backdrop);
        bindAdapters();
    }

    /** 把快捷方式段挂进 {@code ll_wallpaper_shortcuts}（高度取小卡格子档，与磁贴同高）。 */
    private LinearLayout attachShortcutRow(View root) {
        LinearLayout host = (LinearLayout) root.findViewById(R.id.ll_wallpaper_shortcuts);
        if (host != null) host.addView(shortcutRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(TileLayoutHelper.SMALL_HEIGHT_DP
                        * getResources().getDisplayMetrics().density)));
        return host;
    }

    private void bindAdapters() {
        tileMotion.bindFocusAndPress();
        refreshClock();
        inkHost.bind();
        registerCards();
        cardBackdrop.bind();
    }

    /**
     *
     * <p>清单只有这一处：三张核心卡 + 四块自持底的小磁贴 + 快捷方式空态格。
     * 快捷方式那一格<b>登记在 plates 而不是 cards</b>——它落在小卡行末尾，
     * 并进卡片采样并集会让卡片自己的底厚跟着漂。
     */
    private void registerCards() {
        CardRegistration cards = CardRegistration.of(cardBackdrop);
        cards.register(weatherCard);
        cards.register(musicCard);
        cards.register(tireCard);
        cards.register(combinedCard);
        cards.register(clockTile);
        cards.register(mileageTile);
        cards.register(energyTile);
        cards.register(widgetTile);
        cards.registerPlate(shortcutRow);
        if (vehicleControlStrip != null) { vehicleControlStrip.registerWith(cards); } appContainer.registerWith(cards);
        cards.primary(weatherCard == null ? null : weatherCard.primaryText());
        cards.primary(musicCard == null ? null : musicCard.primaryText());
        cards.primary(clockTile == null ? null : clockTile.primaryText());
    }

    // ---------------- 设计器接线 ----------------

    /**
     * 绑定磁贴配置来源：注册即按落盘配置排一次版，之后跟随配置变化。可重复调用。
     *
     * @param controller 设计器控制器，为 null 时保持出厂版式
     */
    public void bindDesigner(IDesignerController controller) {
        if (designer == controller) return;
        if (designer != null) designer.removeListener(this);
        designer = controller;
        if (controller != null) {
            controller.addListener(this);          // 注册时立刻回灌一次当前清单
            // 回调只带「当前编辑模式」的清单，本视图按自己的模式再取一次，
            // 免得用户编辑车辆模式时，壁纸模式的版式停在出厂态
            applyConfig(controller.tiles(IDesignerController.MODE_WALLPAPER));
            return;
        }
        applyConfig(Collections.<TileConfig>emptyList());
    }

    /** 磁贴登记：token → 视图（打 tag + 记查找表都在 registry 里做）；登记顺序即出厂顺序。 */
    private void registerTiles() {
        tiles.register(IDesignerController.TILE_WEATHER, weatherCard);
        tiles.register(IDesignerController.TILE_MUSIC, musicCard);
        tiles.register(IDesignerController.TILE_TIRE, tireCard);
        tiles.register(IDesignerController.TILE_CLOCK, clockTile);
        tiles.register(IDesignerController.TILE_MILEAGE, mileageTile);
        tiles.register(IDesignerController.TILE_ENERGY, energyTile);
        tiles.register(IDesignerController.TILE_WIDGET, widgetTile);
        tiles.register(IDesignerController.TILE_COMBINED, combinedCard);
    }

    @Override
    public void onEnterEditMode() {
        // 编辑的是别的模式：本视图不该跟着铺幽灵态
        if (!isEditingMyMode()) return;
        designEditMode = true;
        applyVisibility();
    }

    @Override
    public void onExitEditMode(boolean saved) {
        designEditMode = false;
        applyVisibility();
    }

    @Override
    public void onTileChanged(List<TileConfig> tiles) {
        // 回调只代表「当前编辑模式的清单变了」；本视图只认壁纸模式那份，车辆模式改了不动
        if (!isEditingMyMode()) return;
        applyConfig(tiles);
    }

    /** 设计器当前编辑的是不是本视图负责的壁纸模式。 */
    private boolean isEditingMyMode() {
        return designer != null && designer.currentMode() == IDesignerController.MODE_WALLPAPER;
    }

    /** 顺序变了要重排真实视图：设计器是所见即所得的，不另开预览页。 */
    private void applyConfig(List<TileConfig> tiles) {
        tileConfigs = tiles == null ? Collections.<TileConfig>emptyList() : tiles;
        arrangeTiles();
    }

    // ---------------- 宿主转发的展示入口 ----------------

    /**
     * 模式切换时调用：true 绑定壁纸监听，false 摘监听释放播放资源。
     *
     * {@code LauncherModeSwitcher.apply()} 在 {@code onCreate} 里调，那时整棵视图树还没测量，
     * 每张卡宽高都是 0；入场的 alpha=0 会在首帧录制之前落进显示列表，内容列从此不再重录，
     * 屏幕就停在「状态全对、全空」的坏态（API 19 / 22 冷启动实测）。
     * 「等到布局算完再播」这件事归 {@link TileMotionWiring}——播的时机与播什么本就属于它。
     */
    public void setActive(boolean active) {
        backdrop.setActive(active); if (!active) appContainer.collapse();
        // 首次露脸才播入场，之后每次切回来都不重播
        if (active) tileMotion.playEnterOnce(this);
    }

    /** 天气刷新后由宿主转发。 */
    public void updateWeather(Weather w) {
        this.weather = w;
        weatherCard.updateWeather(w);
        clock.updateWeather(weather, dayNightMode);   // 日期行后缀跟随天气刷新
        combinedCard.updateWeather(w);                // 组合卡的天气段（早期迭代 #35）
    }

    /** 当前天气对象（最近一次刷新的结果）：宿主开详情页时取用，不再另发网络请求。 */
    public Weather weather() {
        return weather;
    }

    /** 音乐播放态：有歌才显示播放磁贴，无歌收回。 */
    public void updateNowPlaying(NowPlaying now) {
        musicPlaying = now != null && now.isValid();
        musicCard.updateNowPlaying(now);
        applyVisibility();
    }


    /** 挂成最后一层（默认 GONE）；同一实例重复挂载＝替换旧的。摘挂机制在 {@link LyricStageView#attachTo}。 */
    public void attachLyricStage(View stage) {
        lyricStage = LyricStageView.attachTo(this, lyricStage, stage);
        // 新舞台不知道当前档：挂上即补一次，否则夜间档下会先亮成日间档
        if (lyricStage != null) lyricStage.setDayNightMode(dayNightMode);
    }

    /** 显示舞台：置 VISIBLE 并 requestFocus；未挂载时无操作。 */
    public void showLyricStage() {
        if (lyricStage != null) lyricStage.showStage();
    }

    /** 收起舞台：置 GONE；未挂载时无操作。 */
    public void hideLyricStage() {
        if (lyricStage != null) lyricStage.hideStage();
    }

    /** 舞台是否正在显示。 */
    public boolean isLyricStageShowing() {
        return lyricStage != null && lyricStage.isStageShowing();
    }

    /** 音乐卡歌词热区被激活 → 请求打开舞台；由宿主接。 */
    public void setOnLyricStageRequested(OnClickListener listener) {
        musicCard.setOnLyricStageRequested(listener);
    }

    /** 五行窗口回调接到音乐卡已有的取词器（本类不自己再取一份词，也不另起表）。 */
    public void setLyricWindowListener(LyricWindowListener listener) {
        musicCard.setWindowListener(listener);
    }

    /**
     *
     * <p>转一手给音乐卡：取词器的持有者是卡片，本类不认识
     * {@code DesktopLyricController}——与 {@link #setLyricWindowListener} 同一套分工。
     *
     * @param radius 邻行半径；负数按 0 处理
     */
    public void setLyricWindowRadius(int radius) {
        musicCard.setWindowRadius(radius);
    }

    /**
     *
     * @return true 表示这次按键由舞台消费（调用方不得再拿去切桌面模式）
     */
    public boolean handleLyricStageModeKey() {
        return lyricStage != null && lyricStage.handleModeKey();
    }

    /** 音乐磁贴「打开音乐页」回调：宿主接全屏页开关（卡片不自己开页面）。 */
    public void setMusicOpenListener(final MusicCardView.OnOpenPageListener listener) {
        musicCard.setOnOpenPageListener(listener);
    }

    /**
     *
     * <p>转一手给卡片：卡片认识 {@code music/MusicSourceHost}，不认识桌面宿主；
     * 谁持有控制器由宿主决定，与「卡片不自己开页面」同一套分工。
     *
     * @param host 真正换源的对象；null 时卡片上的来源片不做任何动作
     */
    public void bindMusicSourceHost(final com.lykeke.launcher.music.MusicSourceHost host) {
        musicCard.bindSourceHost(host);
    }

    /** 天气磁贴「看详情」回调：宿主接全屏页开关（卡片不自己开页面，与音乐卡同一范式）。 */
    public void setWeatherDetailListener(final WeatherCardView.OnOpenDetailListener l) {
        weatherCard.setOnOpenDetailListener(l);
    }

    void setTireSettingsListener(Runnable l) {
        if (tireCard != null) tireCard.setOnOpenSettingsListener(l);
    }

    void setVehicleControlListener(VehicleControlStripView.Listener l) {
        if (vehicleControlStrip != null) vehicleControlStrip.setListener(l);
    }

    public WidgetTileView widgetTile() {
        return widgetTile;
    }

    /**
     *
     * <p>Dock 不在壁纸模式页里（它是 {@code activity_launcher} 的兄弟视图），
     * 由 {@code LauncherActivity} 在装配期交给本页，本页再转给
     * {@link CardBackdropHost}——采样与取值仍只有那一处。
     *
     * @param bar Dock；null 时忽略
     */
    public void setDock(DockBarView bar) {
        if (cardBackdrop != null) {
            cardBackdrop.registerDock(bar);
        }
    }

    /**
     * 日夜切换：转发给全部会变配色的磁贴。
     *
     * <p>全部磁贴与壁纸底座都跟着换，漏掉任何一块都会在日夜切换时留一块不换色的卡。
     * 子视图可能为 null（布局缺件或尚未建），逐个判空。</p>
     *
     * 因此本方法在 柔和玻璃 外观下要额外刷一遍 柔和玻璃 外观本身。
     */
    public void setDayNightMode(int dayNightMode) {
        this.dayNightMode = dayNightMode;              // 舞台晚挂上时据此补色
        setTileDayNightMode(dayNightMode);
        if (inkHost != null) { inkHost.setDayNightMode(dayNightMode); }
        refreshClock();                                // 时钟/日期立刻跟着换字色，不等下一分钟
        // **顺序**：卡片刚刷完字色 → 兜底再走一次（兜底永远最后一道）。
        if (cardBackdrop != null) {
            cardBackdrop.setDayNightMode(dayNightMode);
            cardBackdrop.reapplyInkFallback();
        }
    }

    /**
     * 全部磁贴 + 壁纸底座 + 歌词舞台换档，逐个判空（布局缺件或尚未建）。
     *
     * <p>拆成两段只为守住单函数圈复杂度门槛（≤10）：大卡一段、小卡与底座一段，
     * <b>覆盖的对象与顺序与拆之前完全一致</b>，没有任何一块磁贴被漏掉或换两次。
     */
    private void setTileDayNightMode(int dayNightMode) {
        setCardDayNightMode(dayNightMode);
        setSmallTileDayNightMode(dayNightMode);
    }

    /** 上排 / 下排的大卡与快捷方式段。 */
    private void setCardDayNightMode(int dayNightMode) {
        if (weatherCard != null) { weatherCard.setDayNightMode(dayNightMode); }
        if (shortcutRow != null) { shortcutRow.setDayNightMode(dayNightMode); }
        if (vehicleControlStrip != null) { vehicleControlStrip.setDayNightMode(dayNightMode); } appContainer.setDayNightMode(dayNightMode);
        if (musicCard != null) { musicCard.setDayNightMode(dayNightMode); }
        if (tireCard != null) { tireCard.setDayNightMode(dayNightMode); }
        if (combinedCard != null) { combinedCard.setDayNightMode(dayNightMode); }
    }

    /** 小卡行四块 + 壁纸底座 + 歌词舞台：都跟随同一个档，不新立第三套日夜判定。 */
    private void setSmallTileDayNightMode(int dayNightMode) {
        if (clockTile != null) { clockTile.setDayNightMode(dayNightMode); }
        if (mileageTile != null) { mileageTile.setDayNightMode(dayNightMode); }
        if (energyTile != null) { energyTile.setDayNightMode(dayNightMode); }
        if (widgetTile != null) { widgetTile.setDayNightMode(dayNightMode); }
        if (backdrop != null) { backdrop.setNightMode(dayNightMode); }   // 夜间视频壁纸压暗
        if (lyricStage != null) { lyricStage.setDayNightMode(dayNightMode); }
    }
    /** 首块可见磁贴拿焦点，保证旋钮一进桌面就有落点。 */
    public void requestInitialFocus() {
        View target = firstVisibleTile();
        if (target != null) { target.requestFocus(); }
    }


    /**
     * 切到 柔和玻璃 外观：五块磁贴全部换成 柔和玻璃 玻璃底 + 柔和玻璃 三档文字。
     *
     * <p><b>为什么一次切五块而不是各磁贴自己判</b>：「柔和玻璃 外观长什么样」只有一处
     * 真相（{@link com.lykeke.launcher.ui.SoftGlassScheme} 的角色映射），五块磁贴各判一次
     * 就是五份可能走样的真相。
     * 本类是壁纸模式共有的上色出口，一次把五块刷齐。
     *
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        applySoftGlassToCards(mode);
        applySoftGlassToSmallTiles(mode);
        // 旧写法固定取 focus_border（蓝），两档都是蓝框。
        tileMotion.applyFocusColor(mode);
        // 蒙层已把整屏压成白场 / 黑场，壁纸自身的明暗不再决定字色；
        // 不跟着改就会停在既有外观那套「按采样选深 / 浅」上——
        // 日间档 + 深色壁纸 → 选出浅字，压在被白蒙层抬亮的底上，实测只有 1.77:1。
        clock.setSoftGlassLook(true);
        refreshClock();
        if (backdrop != null) {
            // 壁纸底座压到同档基调：卡片于是「浮」在底上而不是「贴」在底上。
            backdrop.setSoftGlassLook(mode);
        }
        // 兜底挑出来的黑字 / 白字被那一手覆盖回去了（顺序错了就等于没兜底）。
        if (cardBackdrop != null) {
            cardBackdrop.reapplyInkFallback();
        }
    }

    /**
     *
     * <p><b>为什么单独一个入口</b>：卡片与小部件的档位由各自的
     * {@code setDayNightMode} 内部处理（它们一收到新档就重刷 柔和玻璃 三档），
     * 不必再从外面刷一遍；只有<b>壁纸底座</b>那一层不归任何卡片管，
     * 需要宿主单独推一次。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassDayNight(int mode) {
        if (backdrop != null) {
            backdrop.setSoftGlassDayNight(mode);
        }
    }

    /** 五块大卡与快捷方式段切 柔和玻璃 外观。 */
    private void applySoftGlassToCards(int mode) {
        if (weatherCard != null) weatherCard.setSoftGlassLook(mode);
        if (musicCard != null) musicCard.setSoftGlassLook(mode);
        if (tireCard != null) tireCard.setSoftGlassLook(mode);
        if (combinedCard != null) combinedCard.setSoftGlassLook(mode);
    }

    /** 小卡行四块切 柔和玻璃 外观。 */
    private void applySoftGlassToSmallTiles(int mode) {
        if (clockTile != null) clockTile.setSoftGlassLook(mode);
        if (mileageTile != null) mileageTile.setSoftGlassLook(mode);
        if (energyTile != null) energyTile.setSoftGlassLook(mode);
        if (widgetTile != null) widgetTile.setSoftGlassLook(mode);
        // 仍用 bg_shortcut_hint_*（55% 白实底），实测是一块白板。
        if (shortcutRow != null) shortcutRow.setSoftGlassLook(mode);
        if (vehicleControlStrip != null) vehicleControlStrip.setSoftGlassLook(mode); appContainer.setSoftGlassLook(mode);
    }

    /** onResume 手动刷一次；平时 ticker 对齐整分钟走。 */
    public void refreshClock() {
        clock.refresh(dayNightMode);
        // 「3 小时前」这类标注必须跟着分钟走：断网时天气不会再来刷新，标注却还要自己往前爬
        weatherCard.refreshAge();
        combinedCard.updateClock(clock.clockText());
    }

    // ---------------- 桌面快捷方式（小卡行末尾） ----------------

    /**
     * 绑定快捷方式数据来源：注册即按落盘清单排一次，之后跟随数据变化。可重复调用。
     * 清单为空时整段 {@code GONE}——桌面不显示任何占位格（出厂就是空的）。
     */
    public void bindShortcuts(IDesktopShortcuts shortcuts) {
        shortcutRow.bind(shortcuts);
        syncSmallRow();
    }

    /** 注入「是否显示快捷方式段」的判定（出厂隐藏）；null 退回「有内容就显示」的改前行为。 */
    public void setShortcutsVisibility(java.util.concurrent.Callable<Boolean> visible) {
        shortcutVisibility.bind(visible);
        syncSmallRow();
    }

    /** 设置页切了「显示桌面快捷方式」之后让桌面立即跟上（无需重启），由宿主在开关回调里调。 */
    public void refreshShortcutsVisibility() { shortcutRow.refreshContent(); syncSmallRow(); }

    /** 快捷方式点击 / 确认键回调，由宿主转发。 */
    public void setOnShortcutActivate(DockAppSlotView.OnActivate l) {
        shortcutRow.setOnActivate(l);
    }

    /**
     * 传进来的就是宿主已有的「打开快捷方式选择弹层」，与快捷菜单那一行同一条路；
     * null 时空表不出「按这里添加」那一格。
     */
    public void setOnShortcutAdd(Runnable l) {
        shortcutRow.setOnAddRequested(l);
    }

    /** 小卡行整行显隐：快捷方式段自己排在行末，磁贴与它都没有可显示项时整行收起。
     *
     * <p>包私有（非 private）：{@link AppContainerWiring} 在收起遮罩后需要立即重算一次，
     * 避免展开期间由 {@code bindShortcuts} 新增的内容因遮罩残留而停在 GONE。
     * <b>必须</b>在 {@link AppContainerWiring#isMaskingOverlaps()} 为 true 时跳过写入，
     * 否则会把遮罩中的 tilesSmallRow 强行置回 VISIBLE，穿透浮卡玻璃显出底层快捷方式行。 */
    void syncSmallRow() {
        shortcutRow.moveToEnd();
        if (tilesSmallRow != null) tilesSmallRow.setVisibility(GONE);
        if (!appContainer.isMaskingOverlaps()) shortcutVisibility.apply(shortcutRowHost);
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (inkHost != null) {
            inkHost.resample();
        }
        // 此时补算一次采样（不是每帧算）。
        if (cardBackdrop != null) {
            cardBackdrop.resample();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        detached = false;
        ticker.removeCallbacks(tickRunnable);
        ticker.postDelayed(tickRunnable, WallpaperClock.delayToNextMinute());
        timeWatcher.start(getContext(), this::refreshClock);
        // 重新挂载补回回调（注册幂等）
        if (designer != null) designer.addListener(this);
        // 壁纸模式的胎贴只订阅模型快照，不主动连 OBD（启动路径不碰蓝牙）；
        // 用户在车辆模式里读到的实时胎压，回到壁纸模式一样看得见
        TireHost.get(getContext()).bind(tireCard);
        // 里程 / 能量小卡同理：只订既有单例的快照，不在这里起轮询、不新增线程
        MileageHost.get(getContext()).bind(mileageTile);
        MileageHost.get(getContext()).bind(combinedCard);   // 组合卡里程段，同一份快照
        EnergyHost.get(getContext()).bind(energyTile);
        // 出厂里程两块与能量小卡都隐藏 → 都记 false，不起轮询
        syncMileageDemand();
        syncEnergyDemand();
    }

    @Override
    protected void onDetachedFromWindow() {
        ticker.removeCallbacks(tickRunnable);
        detached = true;
        timeWatcher.stop();
        // 单例控制器的回调表不能攥着销毁的视图
        if (designer != null) designer.removeListener(this);
        TireHost.get(getContext()).unbind(tireCard);
        MileageHost.get(getContext()).unbind(mileageTile);
        MileageHost.get(getContext()).unbind(combinedCard);
        EnergyHost.get(getContext()).unbind(energyTile);
        // 视图摘掉了就没有可见的里程 / 能量消费方：各路账都销掉，线程不留着空跑
        MileageHost.get(getContext()).setWallpaperDemand(false);
        EnergyHost.get(getContext()).setWallpaperDemand(false);
        super.onDetachedFromWindow();
    }

    /** 到下一个整分钟还剩多少毫秒；不对齐就会与 Dock 时间槽差一分钟。 */
    // ---------------- 内部：排布 ----------------

    /**
     * 按配置重排：每块磁贴按尺寸档进各自容器；配置为空时保持出厂版式只收敛显隐。
     * 小卡行传真实可用宽度进去：固定 152dp 一格时，时钟 + 里程 + 能量 + 8 个快捷方式
     * 会溢出 1024 宽的车机屏，超出部分既看不见也摸不到（这行没有横向滚动）。
     */
    private void arrangeTiles() {
        if (tileConfigs.isEmpty()) {
            applyVisibility();
            return;
        }
        columns.syncContainers();
        arranger.apply(layout.plan(tileConfigs,
                TileLayoutHelper.availableWidthOf(tilesSmallRow, this)));
        applyVisibility();
        // 切档那一刻必须立刻要一帧新布局，否则屏幕停在切换前那一帧
        columns.requestRelayout(this);
    }

    // ---------------- 内部：显隐 ----------------

    /** 生效显隐：编辑态一律铺出来（隐藏的走幽灵态），否则按配置 + 内容态收敛。 */
    private void applyVisibility() {
        applyTile(weatherCard, IDesignerController.TILE_WEATHER, true);
        applyTile(tireCard, IDesignerController.TILE_TIRE, true);
        applyTile(musicCard, IDesignerController.TILE_MUSIC, musicPlaying);
        applyTile(clockTile, IDesignerController.TILE_CLOCK, true);
        applyTile(mileageTile, IDesignerController.TILE_MILEAGE, true);
        applyTile(energyTile, IDesignerController.TILE_ENERGY, true);
        applyTile(widgetTile, IDesignerController.TILE_WIDGET, true);
        applyTile(combinedCard, IDesignerController.TILE_COMBINED, combinedCard.hasContent());
        syncSmallRow();
        syncRowWeightSums();
    }

    /**
     * 组合卡的内容态变了（凑够两段 / 掉到不足两段）→ 重算一次显隐。
     *
     * <p><b>为什么只在内容态上重算、不重排</b>：显隐是「这块卡此刻该不该出现」，
     * 与它在清单里排第几无关；重排会连累其它磁贴的尺寸与左边距，属于无谓抖动。
     */
    private void syncCombinedCard() {
        if (combinedCard == null) {
            return;
        }
        applyTile(combinedCard, IDesignerController.TILE_COMBINED, combinedCard.hasContent());
    }

    private void applyTile(View tile, String tileId, boolean contentOn) {
        boolean wanted = contentOn && isConfiguredVisible(tileId);
        int before = tile.getVisibility();
        tile.setVisibility(designEditMode || wanted ? View.VISIBLE : View.GONE);
        //
        // 磁贴隐藏时宽度是 0（没被排进容器），采样时取不到它压着的那一块，
        // 于是它的模糊底一直是 null——显示出来的那一刻底是「没有玻璃」的样子。
        // 显隐一变就补一次采样，磁贴才能接上同一套玻璃材质。
        if (before == View.GONE && tile.getVisibility() == View.VISIBLE) {
            resampleAfterLayout();
        }
        // 幽灵态不压整块 alpha：卡底与文字一起淡＝对比度被削两次，见 GhostTileStyle
        GhostTileStyle.apply(tile);
        applyTextStyle(tile, tileId);
        if (tile == mileageTile || tile == combinedCard) {
            syncMileageDemand();
        }
        if (tile == energyTile) {
            syncEnergyDemand();
        }
    }

    /**
     *
     * <p><b>为什么不能立刻采样</b>：磁贴刚从 GONE 变 VISIBLE 时，
     * 它的宽高还是 0（LinearLayout 还没把它排进去），
     * 此刻取样取不到它压着的那一块，采样结果仍是「没有底」。
     * 因此把采样推到<b>下一帧布局之后</b>——那时宽高已定，
     * 取到的那一块才是它真正压着的位置。
     *
     * <p><b>为什么用 post 而不是 onLayout</b>：onLayout 是本页自己的布局回调，
     * 磁贴所在的是<b>内层</b> LinearLayout，它的 onLayout 在本页的 onLayout
     * <b>之后</b>才跑（FrameLayout 先摆子视图）。post 一帧则一定在两者的布局之后。
     */
    private void resampleAfterLayout() {
        if (cardBackdrop == null) {
            return;
        }
        post(new Runnable() {
            @Override
            public void run() {
                if (cardBackdrop != null) {
                    cardBackdrop.resample();
                }
            }
        });
    }

    /**
     *
     * <p><b>为什么挂在 {@link #applyTile}</b>：那是「这块卡现在什么态」的唯一收口——显隐、
     * 幽灵态、排版档都在那里落地。挂在编辑回调或内容回调上都会漏：组合卡从「一段」涨到「两段」
     * 时走的是 {@code hasContent()} 那条路，不经过任何编辑动作。
     *
     * <p><b>为什么看 {@code getVisibility()} 而不是配置里的 visible</b>：配置里 visible 只是
     * 「用户开没开」，真正决定它此刻画不画的是内容态与编辑态的与（组合卡不到两段就整卡隐藏）。
     * 轮询该按真实成本收费，就得以最终显隐为准——否则「打开了但因没数据被隐藏」的组合卡
     * 会让线程为一张看不见的卡常年跑着。
     *
     * <p><b>摘下来的视图一律不算需求</b>：{@link #onDetachedFromWindow} 之后若还有人调
     * {@link #applyVisibility()}，不能再把线程从坟墓里叫起来。
     *
     * <p>出厂两块里程视图都隐藏（里程小磁贴 / 组合卡），因此冷启动一次都调不到 true，
     * 壁纸模式对启动路径的影响为零。
     */
    private void syncMileageDemand() {
        boolean anyVisible = !detached && (isShown(mileageTile) || isShown(combinedCard));
        MileageHost.get(getContext()).setWallpaperDemand(anyVisible);
    }

    /**
     * {@link #syncMileageDemand()} 同形）。
     *
     * <p><b>为什么挂在 {@link #applyTile}</b>：那是「这块卡现在什么态」的唯一收口，
     * 显隐、幽灵态、排版档都在那里落地。挂在编辑回调上会漏——编辑态退出的重绘、
     * 与 {@link #arrangeTiles()} 的收敛都不经过任何编辑动作。
     *
     * <p><b>为什么看 {@code getVisibility()} 而不是配置里的 visible</b>：配置里 visible 只是
     * 「用户开没开」，真正决定它此刻画不画的是内容态与编辑态的与。轮询该按真实成本收费，
     * 就得以最终显隐为准。
     *
     * <p>出厂这块小卡隐藏 → 冷启动一次都调不到 true，壁纸模式对启动路径的影响为零。
     */
    private void syncEnergyDemand() {
        boolean visible = !detached && isShown(energyTile);
        EnergyHost.get(getContext()).setWallpaperDemand(visible);
    }

    /** 视图此刻是否真的画在桌面上（不含 detached 判定：那一条在 sync*Demand 里）。 */
    private static boolean isShown(View view) {
        // getParent() 也要判：小磁贴不进 XML，出厂没被 arranger 摆进容器时它只是「默认 VISIBLE」而已，
        // 一个不挂在任何容器里的视图不会画出来，不该被算成消费者去点亮轮询。
        return view != null && view.getParent() != null && view.getVisibility() == View.VISIBLE;
    }

    /**
     *
     * <p>为什么挂在 {@code applyTile} 里：那是「这块卡现在长什么样」的唯一收口，
     * 显隐、幽灵态、排版档三件事都在这里落地。挂在别处就会出现「切了模式字回到默认、
     * 进了设计器又变回来」这种只在一半路径上生效的问题。
     *
     * <p>配置里没有这块磁贴时按默认档处理（与 {@link #isConfiguredVisible} 同一口径）：
     * 没接设计器 / 老存档缺项时版式保持出厂样子。
     */
    private void applyTextStyle(View tile, String tileId) {
        for (TileConfig config : tileConfigs) {
            if (config.id().equals(tileId)) {
                TileStyleApplier.apply(tile, config.textStyle(), config.alignStyle(), config.paddingStyle());
                return;
            }
        }
        TileStyleApplier.apply(tile, com.lykeke.launcher.designer.TileTextStyle.TEXT_MEDIUM,
                com.lykeke.launcher.designer.TileTextStyle.ALIGN_CENTER,
                com.lykeke.launcher.designer.TileTextStyle.PADDING_STANDARD);
    }

    /** 配置里这块磁贴是否显示；没有配置（未接设计器）时按显示处理。 */
    private boolean isConfiguredVisible(String tileId) {
        for (TileConfig tile : tileConfigs) { if (tile.id().equals(tileId)) return tile.visible(); }
        return true;
    }

    /** 首个可见磁贴：按上排大卡 → 下排 → 小卡行的真实挂载顺序取，与配置顺序天然一致。 */
    private View firstVisibleTile() {
        ViewGroup[] containers = {tilesTopRow, tilesRow, gridBand};
        for (ViewGroup container : containers) {
            if (container == null) continue;
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (isTileView(child) && child.getVisibility() == View.VISIBLE) return child;
            }
        }
        return null;
    }

    /**
     *
     * <p>只暴露协作者而不在���类加七个公开方法，是为了守住单文件行数门槛。
     */
    TileColumnWiring columns() { return columns; }

    ClockTapWiring clockTap() { return clockTap; }

    /**
     *
     * <p>壁纸模式下仅挂载底部横条与展开后的分页浮卡骨架、四态切换与焦点路由；
     * 应用列表加载、快捷打开与别名/包变更监听等业务/数据接线由宿主与工程师通过
     * 返回的 {@link AppContainerWiring} 注入，本视图与 UI 层不触碰底层实现。
     * 通过 {@link AppContainerContract.ActionListener} 回传点击/重试/应用菜单动作，
     * 四态切换接口覆盖加载、空态、错误态与内容态，保持 UI 与底层单向依赖。</p>
     */
    public AppContainerWiring appContainer() {
        return appContainer;
    }

    /** 按当前列数重排一次（换档 / 回读之后由宿主调）。 */
    void rearrange() { arrangeTiles(); }

    /** 本视图是否管这块磁贴（焦点遍历用它把磁贴与文本块区分开）。 */
    private boolean isTileView(View child) { return tiles.contains(child); }

    /**
     *
     * <p><b>为什么必须排在显隐之后</b>：格数版本的排布要给大卡行设
     * {@code weightSum}，而系统一旦拿到显式分母就<b>只认它</b>、不再自己数可见子视图。
     * 编辑态里隐藏卡挂了幽灵态（VISIBLE），出厂态它们是 GONE——同一份清单两种显隐，
     * 分母必须跟着变，否则出厂态两张卡会按「四张卡」分宽度，整行一起缩水。
     *
     * <p>判据与 {@link TileLayoutHelper#plan} 一致：只有用户真的设过格数才启用网格分母，
     * 老配置 / 出厂版式把分母交回系统，逐像素不变。
     */
    private void syncRowWeightSums() {
        boolean grid = TileLayoutHelper.hasExplicitSpan(tileConfigs);
        TileLayoutHelper.syncRowWeightSum(tilesRow, grid);
        // 上排大卡位与小卡行不参与格数分配：上排只有一块卡永远撑满，小卡行按 px 宽度排
        TileLayoutHelper.syncRowWeightSum(tilesTopRow, false);
        TileLayoutHelper.syncRowWeightSum(tilesSmallRow, false);
    }
}
