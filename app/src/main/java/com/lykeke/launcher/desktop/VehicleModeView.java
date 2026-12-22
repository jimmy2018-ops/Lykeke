package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.designer.CardGrid;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.pip.EmbedCardView;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.vehicle.IVehicleSignalBinder;
import com.lykeke.launcher.vehicle.VehicleSignalBinder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p>只做展示与焦点编排：卡片清单从 {@link IDesignerController} 读（{@link #MODE_VEHICLE} 那份），
 * 本类按清单顺序从左到右摆放、按 visible 收敛显隐，不改配置本身，也不落盘。
 * 进本模式时把车辆卡片交给 domain 层的 {@link IVehicleSignalBinder} 绑定探测结果，
 * 退出时不保留任何数据。胎压卡没有数据源时自显「离线」，车辆卡拿不到信号时自显
 * 「本固件未开放车辆信号」，均不做任何编造。</p>
 *
 * 壁纸被压得只剩边缘一点，整屏又闷又重。现在内容区在 XML 里按 {@code layout_weight}
 * 切成「留白 96 : 卡带 104」，壁纸拿走近半个屏幕；卡片只在下面那条横带里，
 * 宽度由各自的尺寸档决定（算法见 {@link VehicleCardBand}），不再一律撑满。
 * <b>三档因此是真的</b>：切档改的是卡片的实际宽度，不是只换一个标签。</p>
 *
 * <p><b>行号在车辆模式只是顺序</b>：卡片全部挂在同一条带里，从左到右的顺序就是清单顺序；
 * {@link com.lykeke.launcher.designer.TileRowRules} 仍然给车辆模式算行号（两段各一块），
 * 那个行号只用来决定「搬移 / 左右换位时清单怎么排」，不再对应屏幕上的上下两段。
 * 之所以不去改行模型：它是磁贴落盘格式与搬移光标的地基，动它会连壁纸模式一起赔进去。</p>
 *
 * <p><b>车辆信号懒起</b>：{@link #setActive(boolean)} 只记「宿主要本模式」这个意图，
 * 真正的 OBD 蓝牙连接与 4 条 820A 本态轮询由 {@link #syncSignals()} 统一起停，
 * 判定条件是「要本模式 + 已挂窗口 + 本视图与窗口都可见」三条同时成立。
 * 落盘模式为车辆时冷启动也只是恢复「哪一页可见」，首帧出来、页面真可见后才连 OBD；
 * 切走 / 被盖住 / 视图摘掉立即停。这是项目约定「极简启动」的落地，也是
 * {@link TireHost} 自述「不进启动路径」的实现依据。</p>
 *
 * <p><b>卡片动态建</b>：XML 只留卡带容器（高度比例、左右留白、底栏让位写在那里），
 * 卡片由 {@link #bindDesigner(IDesignerController)} 按清单建出来挂进去——
 * 用户隐藏的卡不出现在带里，重排后的顺序就是真实挂载顺序。</p>
 *
 * <p><b>编辑态幽灵</b>：编辑态下被隐藏的磁贴也铺出来，否则隐藏项既选不中也切不回来。
 * 「未启用」由覆盖层的虚线框表达（{@link GhostTileStyle}），<b>磁贴本身不压 alpha</b>——
 * 压了卡底与文字会一起变淡，卡里的读数就再也读不出来。显隐的唯一真相始终在控制器。</p>
 *
 * <p><b>无触摸屏</b>：卡片自带焦点，方向键在卡片间遍历；首块可见卡拿初始焦点。</p>
 *
 * 与 {@link IDesignerController#TILE_EMBED}（他 App 小窗）。两张都<b>出厂隐藏</b>，
 * 也都首用才建——出厂路径不多造两个视图，冷启动不多走一步。
 * 小部件卡的<b>内容</b>不归本类灌：系统里那份唯一的 host view 由 {@code WidgetHost} 统一
 * 调配（同一个 provider 建两份会崩，见 {@code WidgetHost} 的类注释）；
 * 小窗卡的开关与启动也不归本类，归 {@code pip/EmbedCardHost}。本类只建视图、排位、转日夜档。
 */
public class VehicleModeView extends FrameLayout implements IDesignerController.Listener {

    private final WallpaperBackdropView backdrop;
    /** 下方卡片带：宽度按尺寸档算，见 {@link VehicleCardBand}。 */
    private final VehicleCardBand band;
    private final IVehicleSignalBinder signalBinder;

    private IDesignerController designer;
    private List<TileConfig> tileConfigs = Collections.emptyList();
    private boolean designEditMode;

    /** 当前挂出来的卡片；胎压卡只在真用到时建一次，重排不重建。 */
    private TireCardView tireCard;
    private Runnable onTireSettings;
    private VehicleCardView vehicleCard;

    private final VehicleExtraTiles extras = new VehicleExtraTiles(this);

    private CabinFlowBlock cabinFlow;

    /** 当前日夜档：卡片懒建，建出来时按这一档上色。 */
    private int dayNightMode = DayNightHelper.MODE_DAY;

    /**
     *
     * 这一层负责测壁纸、算 alpha、刷所有卡片。采样时机由
     * {@link WallpaperBackdropView} 驱动（换壁纸 / 切档 / 布局完成各一次），不是每帧算。
     */
    private final CardBackdropHost cardBackdrop;

    /** 宿主请求的激活态（切到车辆模式时为 true），只是意图，不等于信号已在跑。 */
    private boolean active;

    /** 车辆信号当前是否已起：只在「宿主要本模式 + 本视图真可见 + 已挂到窗口」三条同时成立时为 true。 */
    private boolean signalsRunning;

    public VehicleModeView(Context context) {
        this(context, null);
    }

    public VehicleModeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        inflate(context, R.layout.view_mode_vehicle, this);
        View contentRoot = getChildAt(0);          // 内层根：不设背景，壁纸底铺满
        backdrop = (WallpaperBackdropView) contentRoot.findViewById(R.id.wp_backdrop_vehicle);
        band = (VehicleCardBand) contentRoot.findViewById(R.id.ll_vehicle_band);
        signalBinder = VehicleSignalBinder.getInstance(context);
        cardBackdrop = new CardBackdropHost(this, backdrop);
        bindCabinFlow();
        arrangeTiles();          // 没接设计器也先铺出厂两张卡，模式页不会是空白
        registerAdaptiveCards();
        cardBackdrop.bind();
    }

    /**
     *
     * <p>两张卡都实现 {@link AdaptiveGlassCard}，于是这里只认这一个接口。
     */
    private void registerAdaptiveCards() {
        registerCard(tireCard());
        registerCard(vehicleCard());
    }

    /** 登记一张卡片 + 它的主文字。 */
    private void registerCard(AdaptiveGlassCard card) {
        if (card == null) {
            return;
        }
        cardBackdrop.registerCard(card);
        if (card instanceof VehicleCardView) {
            cardBackdrop.registerPrimaryText(((VehicleCardView) card).primaryText());
        }
    }

    /**
     *
     * <p><b>为什么在构造期建</b>：这一块没有额外数据源、没有线程、不读盘，
     * 建一次的成本只是几个 {@code Paint} 与一条 {@code Path}——不值得为它再做一层懒加载分支。
     * 但它的<b>帧</b>是懒的：视图不可见 / 没有人开空调时一帧都不排（见 {@link CabinFlowView}）。
     *
     * <p>布局里没有落点（被裁掉的旧版布局）时静默跳过，不让构造失败。
     */
    private void bindCabinFlow() {
        View host = findViewById(R.id.ll_cabin_flow_host);
        if (!(host instanceof ViewGroup)) {
            return;
        }
        cabinFlow = new CabinFlowBlock(getContext());
        ((ViewGroup) host).addView(cabinFlow.view(),
                new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                        LayoutParams.MATCH_PARENT));
        cabinFlow.setDayNightMode(dayNightMode);
        cardBackdrop.registerCard(cabinFlow.glassCard());
    }

    /** 当前车厢气流块；布局里没有落点时为 null。 */
    CabinFlowBlock cabinFlow() {
        return cabinFlow;
    }

    // ---------------- 设计器接线 ----------------

    /**
     * 绑定磁贴配置来源：注册即按落盘配置排一次版，之后跟随配置变化。可重复调用。
     *
     * @param controller 设计器控制器，为 null 时保持出厂两张卡
     */
    public void bindDesigner(IDesignerController controller) {
        if (designer == controller) {
            return;
        }
        if (designer != null) {
            designer.removeListener(this);
        }
        designer = controller;
        if (controller != null) {
            controller.addListener(this);          // 注册时立刻回灌一次当前清单
            // 回调只带「当前编辑模式」的清单；本视图按车辆模式再取一次，
            // 免得用户正在编辑壁纸模式时，车辆模式的版式停在出厂态
            applyConfig(controller.tiles(IDesignerController.MODE_VEHICLE));
            return;
        }
        applyConfig(Collections.<TileConfig>emptyList());
    }

    @Override
    public void onEnterEditMode() {
        if (!isEditingMyMode()) {
            return;                 // 编辑的是别的模式：本视图不该跟着铺幽灵态
        }
        designEditMode = true;
        // 所以这里必须重排一次，只切显隐是看不到幽灵态的
        arrangeTiles();
    }

    @Override
    public void onExitEditMode(boolean saved) {
        designEditMode = false;
        // 退出编辑要把幽灵态收回去：卡片带的子视图个数变了，宽度必须跟着重算
        arrangeTiles();
    }

    @Override
    public void onTileChanged(List<TileConfig> tiles) {
        // 回调只代表「当前编辑模式的清单变了」；本视图只认车辆模式那份，别的模式改了不动
        if (!isEditingMyMode()) {
            return;
        }
        applyConfig(tiles);
    }

    /** 设计器当前编辑的是不是本视图负责的车辆模式。 */
    private boolean isEditingMyMode() {
        return designer != null && designer.currentMode() == IDesignerController.MODE_VEHICLE;
    }

    /** 换一份配置并重排真实视图（设计器是所见即所得的，不另开预览页）。 */
    private void applyConfig(List<TileConfig> tiles) {
        tileConfigs = tiles == null ? Collections.<TileConfig>emptyList() : tiles;
        arrangeTiles();
    }

    // ---------------- 宿主转发的展示入口 ----------------

    /**
     * 模式切换时调用：true 记下「宿主要车辆模式」，false 摘壁纸监听并停掉车辆信号。
     *
     * <p><b>只记意图，不在这里起信号</b>：冷启动时落盘模式就是车辆，本方法在
     * {@code onCreate} 里就会被调到，那时页面还没上屏。真正的起停统一由
     * {@link #syncSignals()} 按「宿主要本模式 + 本视图真可见 + 已挂到窗口」判定，
     * 冷启动路径因此既不连 OBD、也不起 4 条轮询线程。</p>
     */
    public void setActive(boolean active) {
        this.active = active;
        backdrop.setActive(active);
        syncSignals();
    }

    // ---------------- 生命周期：信号起停的唯一判定点 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncSignals();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // 此时补算一次采样（换壁纸 / 切档 / 布局完成各一次，不是每帧算）。
        if (cardBackdrop != null) {
            cardBackdrop.resample();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSignals();          // 视图摘掉了：轮询线程与 OBD 连接一条都不许留
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncSignals();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncSignals();
    }

    /**
     * 车辆信号起停的唯一判定：三条同时成立才起，任一不成立就停。
     *
     * <p><b>起走 post，停走同步</b>：起信号要碰系统蓝牙服务，压在首帧遍历里会拖慢冷启动，
     * 因此投递到当前遍历之后——首屏先画出来，再连 OBD。停必须立刻做，
     * 多等一帧就多一次「已经切走了还在轮询」。</p>
     *
     * <p>幂等：重复调用只会重排同一个任务，已在跑时 {@link #startSignals()} 自己也会挡掉。</p>
     */
    private void syncSignals() {
        removeCallbacks(startSignalsTask);
        if (!shouldRunSignals()) {
            stopSignals();
            return;
        }
        post(startSignalsTask);
    }

    /** 首帧之后再起信号：投递时已可见，执行时再校验一次（期间可能又被切走）。 */
    private final Runnable startSignalsTask = new Runnable() {
        @Override
        public void run() {
            if (shouldRunSignals()) {
                startSignals();
            }
        }
    };

    /** 是否该跑车辆信号：宿主要本模式 + 已挂窗口 + 本视图与窗口都可见。 */
    private boolean shouldRunSignals() {
        return active
                && isAttachedToWindow()
                && getVisibility() == View.VISIBLE
                && getWindowVisibility() == View.VISIBLE;
    }

    /** 起信号：绑卡片 → 接探测结果 → 连 OBD / 起 4 条原生本态轮询。 */
    private void startSignals() {
        if (signalsRunning) {
            return;
        }
        signalsRunning = true;
        bindTireCard();
        signalBinder.bind(vehicleCard());
        // 胎压是主动查看：进本模式才去连 OBD（连不上/没配地址就落演示态），退出即断开
        TireHost.get(getContext()).startReading();
        // 车门车窗：进本模式才轮询 820A 原生本态并推入车门行，惰性启动（不动现有 TireHost 接线）
        DoorHost.get(getContext()).bind(vehicleCard());
        DoorHost.get(getContext()).start();
        // 能量 / 仪表里程 / 灯光：同为 820A 原生本态，进本模式才轮询
        EnergyHost.get(getContext()).bind(vehicleCard());
        EnergyHost.get(getContext()).start();
        MileageHost.get(getContext()).bind(vehicleCard());
        MileageHost.get(getContext()).start();
        LightingHost.get(getContext()).bind(vehicleCard());
        LightingHost.get(getContext()).start();
        // 车辆模式是「这台车现在怎么样」那一屏，海拔是其中一行。
        AltitudeHost.get(getContext()).bind(vehicleCard());
        AltitudeHost.get(getContext()).setDemand(true);
    }

    /**
     * 停信号：断开 OBD + 停 4 条轮询 + 解绑卡片。
     *
     * <p>没起过就直接返回：冷启动（落盘为壁纸 / 地图）时不会为了调 stop
     * 白构造 TireHost / DoorHost / EnergyHost / MileageHost / LightingHost 五个单例。</p>
     */
    private void stopSignals() {
        if (!signalsRunning) {
            return;
        }
        signalsRunning = false;
        TireHost.get(getContext()).stopReading();
        if (tireCard != null) {
            TireHost.get(getContext()).unbind(tireCard);
        }
        // 离开车辆模式：stop 停轮询 + unbind 释放卡片，两步都不能漏（照 TireHost 三行齐做）
        DoorHost.get(getContext()).stop();
        DoorHost.get(getContext()).unbind();
        // EnergyHost.stop() 内部还会解注册厂商 PHEV 回调，漏调会让回调句柄留在系统层
        EnergyHost.get(getContext()).stop();
        EnergyHost.get(getContext()).unbind();
        MileageHost.get(getContext()).stop();
        MileageHost.get(getContext()).unbind();
        LightingHost.get(getContext()).stop();
        LightingHost.get(getContext()).unbind();
        AltitudeHost.get(getContext()).setDemand(false);
        AltitudeHost.get(getContext()).unbind(vehicleCard);
    }

    /** 首块可见磁贴拿焦点，保证旋钮一进本模式就有落点。 */
    public void requestInitialFocus() {
        // 因此先给它焦点。这样「进车辆模式按一下确认键」就是开主驾空调，
        // 不必先跳过整条卡片带。
        if (cabinFlow != null && cabinFlow.cabinView() != null
                && cabinFlow.cabinView().requestFocus()) {
            return;
        }
        for (int i = 0; i < band.getChildCount(); i++) {
            View child = band.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE) {
                child.requestFocus();
                return;
            }
        }
        requestFocus();
    }

    /**
     * 日夜切换：转发给车辆模式的四张卡。
     *
     * <p>卡片是懒建的，当前档位先记下来：日后才建出来的卡补上同一档，
     * 不会出现夜里新建出一张浅色卡。两块外来内容卡的转发在
     * {@link VehicleExtraTiles#setDayNightMode(int)}。</p>
     */
    public void setDayNightMode(int dayNightMode) {
        this.dayNightMode = dayNightMode;
        if (tireCard != null) {
            tireCard.setDayNightMode(dayNightMode);
        }
        if (vehicleCard != null) {
            vehicleCard.setDayNightMode(dayNightMode);
        }
        extras.setDayNightMode(dayNightMode);
        if (cabinFlow != null) {
            cabinFlow.setDayNightMode(dayNightMode);   // 早期迭代 #24：车厢剖面同样跟档上色
        }
        if (backdrop != null) {
            backdrop.setNightMode(dayNightMode);   // 车辆模式的壁纸底座同样铺视频，一并压暗
        }
        if (cardBackdrop != null) {
            cardBackdrop.setDayNightMode(dayNightMode);
        }
    }

    // ---------------- 内部：排布 ----------------

    /**
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        if (tireCard != null) {
            tireCard.setSoftGlassLook(mode);
        }
        if (vehicleCard != null) {
            vehicleCard.setSoftGlassLook(mode);
        }
        extras.setSoftGlassLook(mode);
        if (backdrop != null) {
            // 壁纸底座压到同档基调：卡片于是「浮」在底上而不是「贴」在底上。
            backdrop.setSoftGlassLook(mode);
        }
    }

    /**
     *
     * <p><b>为什么单独一个入口</b>：卡片与外来内容卡的档位由各自的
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

    /**
     * 按配置重排：卡片按清单顺序挂进卡片带，<b>起点与宽度由各自的起始格号 / 格数决定</b>。
     *
     * <p><b>这里是「大小与位置真生效」的落点</b>：宽度不再写死成撑满，也不是按尺寸档查表，
     * 而是把每张卡的 {@code col}（碰撞由 {@link CardGrid#resolveCols} 解好）与
     * {@code spanOf()} 交给 {@link VehicleCardBand#setLayout(int[], int[])}。
     */
    /**
     * 按配置重排：卡片按清单顺序挂进卡片带，<b>起点与宽度由各自的起始格号 / 格数决定</b>。
     *
     * <p><b>这里是「大小与位置真生效」的落点</b>：宽度不再写死成撑满，也不是按尺寸档查表，
     * 而是把每张卡的 {@code col}（碰撞由 {@link CardGrid#resolveCols} 解好）与
     * {@code spanOf()} 交给 {@link VehicleCardBand#setLayout(int[], int[])}。
     *
     * 分宽度的，把 {@code GONE} 的卡也挂进去会让同屏可见的卡一起变窄。
     * 编辑态下隐藏的卡才挂出来（幽灵态），退出编辑再摘掉。
     */
    private void arrangeTiles() {
        band.removeAllViews();
        List<TileConfig> shown = new ArrayList<TileConfig>(tileConfigs.size());
        for (TileConfig tile : tileConfigs) {
            if (designEditMode || tile.visible()) {
                shown.add(tile);
            }
        }
        if (shown.isEmpty()) {
            addTile(tireCard(), IDesignerController.TILE_TIRE);
            addTile(vehicleCard(), IDesignerController.TILE_VEHICLE);
            band.setLayout(new int[]{0, IDesignerController.GRID_CELLS / 2},
                    new int[]{IDesignerController.GRID_CELLS / 2, IDesignerController.GRID_CELLS / 2});
            applyVisibility();
            return;
        }
        int[] cols = new int[shown.size()];
        int[] spans = new int[shown.size()];
        for (int i = 0; i < shown.size(); i++) {
            TileConfig tile = shown.get(i);
            View card = cardOf(tile.id());
            cols[i] = tile.col();
            spans[i] = tile.spanOf();
            if (card == null) {
                continue;                    // 不认的配置不挂空壳
            }
            addTile(card, tile.id());
        }
        band.setLayout(CardGrid.resolveCols(cols, spans), spans);
        applyVisibility();
    }

    /** 磁贴 token → 卡片视图；未知 token 返回 null（不认的配置不挂空壳）。 */
    private View cardOf(String tileId) {
        if (IDesignerController.TILE_TIRE.equals(tileId)) {
            return tireCard();
        }
        if (IDesignerController.TILE_VEHICLE.equals(tileId)) {
            return vehicleCard();
        }
        if (IDesignerController.TILE_WIDGET.equals(tileId)) {
            return createWidgetTile();
        }
        if (IDesignerController.TILE_EMBED.equals(tileId)) {
            return createEmbedCard();
        }
        return null;
    }

    /** 挂一张卡，并打上 token 标记供编辑覆盖层取几何；宽度留给卡片带按档位算。 */
    private void addTile(View card, String tileId) {
        TileTag.mark(card, tileId);
        band.addView(card, new ViewGroup.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        // 的唯一收口，跟显隐与幽灵态同一个地方落，改档因此当场可见（设计器里的即时预览）。
        applyTextStyle(card, tileId);
    }

    /**
     * 把这块磁贴的三档排版刷上去。
     *
     * <p>配置里没有这块磁贴时按默认档处理（与壁纸模式同一口径）：没接设计器 / 老存档缺项时
     * 版式保持出厂样子，不会因为「查不到配置」就留一份上一次的放大字号。
     */
    private void applyTextStyle(View card, String tileId) {
        for (TileConfig config : tileConfigs) {
            if (config.id().equals(tileId)) {
                TileStyleApplier.apply(card, config.textStyle(),
                        config.alignStyle(), config.paddingStyle());
                return;
            }
        }
        TileStyleApplier.apply(card, com.lykeke.launcher.designer.TileTextStyle.TEXT_MEDIUM,
                com.lykeke.launcher.designer.TileTextStyle.ALIGN_CENTER,
                com.lykeke.launcher.designer.TileTextStyle.PADDING_STANDARD);
    }

    /** 胎压卡：首次用到才建，之后复用同一实例（重排不重建、不丢读数）。 */
    private TireCardView tireCard() {
        if (tireCard == null) {
            tireCard = new TireCardView(getContext());
            tireCard.setDayNightMode(dayNightMode);
            tireCard.setOnOpenSettingsListener(onTireSettings);
        }
        return tireCard;
    }

    void setTireSettingsListener(Runnable listener) {
        this.onTireSettings = listener;
        if (tireCard != null) {
            tireCard.setOnOpenSettingsListener(listener);
        }
    }

    /** 车辆状态卡：同上，首用才建。 */
    private VehicleCardView vehicleCard() {
        if (vehicleCard == null) {
            vehicleCard = new VehicleCardView(getContext());
            vehicleCard.setDayNightMode(dayNightMode);
        }
        return vehicleCard;
    }

    /**
     *
     * <p><b>为什么建完要回调</b>：卡片是本类建的（只有它知道怎么进卡片带），
     * 内容却是 {@code WidgetHost} 灌的。把「建好了」这一个事件交出去，
     * 两边各管一件事，本类不必认识小部件控制器。
     */
    private WidgetTileView createWidgetTile() {
        return extras.widgetTile();
    }

    private EmbedCardView createEmbedCard() {
        return extras.embedCard();
    }

    /** 当前挂着的第三方小部件卡；没建过时为 null（宿主对接线用）。 */
    public WidgetTileView widgetTile() {
        return extras.currentWidgetTile();
    }

    /** 当前挂着的他 App 小窗卡；没建过时为 null（宿主对接线用）。 */
    public EmbedCardView embedCard() {
        return extras.currentEmbedCard();
    }

    /**
     *
     * <p>卡片是本类建的，内容却是宿主灌的：把「建好了」这一个事件交出去，
     * 本类就不必认识小部件控制器与他 App 小窗宿主，两边各管一件事。
     */
    public interface TileCreatedListener extends VehicleExtraTiles.Listener {
    }

    /** 挂接线回调；传 null 表示本模式不接受新卡接线。 */
    public void setTileCreatedListener(TileCreatedListener listener) {
        extras.setListener(listener);
    }

    /** 卡片已在行里就把胎贴/信号订阅补上（隐藏后再显示、重排后都要补）。 */
    private void bindTireCard() {
        if (tireCard != null) {
            TireHost.get(getContext()).bind(tireCard);
        }
    }

    // ---------------- 内部：显隐 ----------------

    /** 生效显隐：编辑态一律铺出来（隐藏的走幽灵态），否则按配置收敛。 */
    private void applyVisibility() {
        applyTile(tireCard, IDesignerController.TILE_TIRE);
        applyTile(vehicleCard, IDesignerController.TILE_VEHICLE);
        extras.applyVisibility(designEditMode, this::isConfiguredVisible);
    }

    private void applyTile(View tile, String tileId) {
        if (tile == null) {
            return;
        }
        boolean wanted = isConfiguredVisible(tileId);
        tile.setVisibility(designEditMode || wanted ? View.VISIBLE : View.GONE);
        // 幽灵态不压整块 alpha：卡底与文字一起淡＝对比度被削两次，见 GhostTileStyle
        GhostTileStyle.apply(tile);
    }

    /** 配置里这块磁贴是否显示；没有配置（未接设计器）时按显示处理。 */
    private boolean isConfiguredVisible(String tileId) {
        for (TileConfig tile : tileConfigs) {
            if (tile.id().equals(tileId)) {
                return tile.visible();
            }
        }
        return true;
    }
}
