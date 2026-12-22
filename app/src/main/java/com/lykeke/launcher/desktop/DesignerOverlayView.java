package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.designer.DesignerPalette;
import com.lykeke.launcher.designer.DesignerPaletteStore;
import com.lykeke.launcher.designer.DesignerController;
import com.lykeke.launcher.designer.DesignerStatus;
import com.lykeke.launcher.designer.DesignerStatusBar;
import com.lykeke.launcher.designer.DesignerViewport;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.ISaveOutcome;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.designer.TileRowCursor;
import com.lykeke.launcher.motion.OverlayRevealMotion;

import java.util.List;

/**
 * 桌面设计器编辑态覆盖层（ui 层）：铺满桌面，把当前布局直接变成可编辑画布。
 *
 * <p>职责边界：本类只做「转发按键 + 决定画什么」，顺序与显隐的唯一真相在
 * domain 层的 {@link IDesignerController}；本类不落盘、不读存储、不碰 SharedPreferences。
 * 磁贴本身仍由各模式视图（{@link WallpaperModeView} / {@link VehicleModeView}）渲染，
 * 本类只叠框，不改布局尺寸。
 *
 * <p><b>拆给谁了</b>（本类顶在 500 行门槛上，这几件事各归一处）：
 * {@link DesignerOverlayPainter} 管怎么画、{@link TileCarrySession} 管搬移段的光标与落点、
 * {@link TileTouchDrag} 管触摸拖动、{@link TileTagGeometry} 管按 token 取几何、
 * {@link DesignerKeyRoute} 管三段按键语义的分流、{@link DockDesignerLayer} 管 Dock 槽位那一层
 *
 * <p><b>所见即所得</b>：高亮框直接取真实磁贴视图在窗口里的位置（编辑态下隐藏的磁贴由
 * 模式视图以半透明幽灵显示），不另开预览页。覆盖层不认具体的模式视图类型，
 * 只遍历绑定进来的容器子 View、按 {@link TileTag} 认磁贴——
 * 壁纸模式与车辆模式共用同一条取几何的路径，不引新的容器接口。
 *
 * <p><b>无触摸屏（主通道）</b>：编辑态分两段。
 * <ul>
 *   <li><b>选择段</b>（默认）：上下键选磁贴、<b>左右键把选中卡移一格</b>、
 *       确认键切换显隐、长按确认键换格数、<b>长按菜单键拿起磁贴</b>、返回键放弃；</li>
 *       上下换行、左右换行内位置，落点画一道插入提示；确认键放下、返回键取消拿起。
 *       菜单键不再直接存盘，改为「长按拿起 / 短按存盘」，两种意图互不冲突。</li>
 * </ul>
 * 两段互斥，拿起期间不响应显隐 / 换格数 / 存盘，避免一次操作两种语义。
 *
 * （{@link TileTouchDrag}），方向键左右 = 移一格（{@link DesignerSizeBadge#stepCol}）。
 * 壁纸模式仍是「换顺序」（{@link TileReorderDrag}）——它的三行版式是固定的，
 * 拖动改不了位置。两种语义按当前编辑模式分流，互不影响。
 *
 * （前者只有「什么类型 / 排第几个」，后者才有显隐与尺寸），因此两者<b>互斥而不混排</b>：
 * Dock 层开着时本层只画槽位框，一个磁贴框都不画，按键全部先交给
 * {@link DesignerKeyRoute}。进入哪一层由 {@link DesignerHost} 决定。
 *
 * <p>分档：本类不判 {@code Build.VERSION.SDK_INT}，能力判定统一在
 * {@link IDesignerController#enterEditMode()} 与 {@code DockDesigner#enter()} 里过能力门
 * （见 docs/ARCHITECTURE.md §0.2）。
 */
public class DesignerOverlayView extends FrameLayout implements IDesignerController.Listener,
        DesignerKeyRoute.Target, DockDesignerLayer.Host {

    /** 编辑态回调，由宿主编排实现（提示文案与焦点归还都在宿主）。 */
    public interface OnDesignerListener {

        /**
         * 已退出编辑态。
         *
         * @param saved true 表示本次编辑已落盘，false 表示已回滚
         */
        void onDesignerExit(boolean saved);
    }

    /** 搬移段的提示后缀，拼在 {@code R.string.designer_hint} 后面（搬移时换掉默认后缀）。 */
    private static final String CARRY_HINT_SUFFIX = " · 方向键选落点 · 确认键放下 · 返回键取消";

    private static final String STYLE_HINT_SUFFIX = " · 上下换项 · 左右改档 · 确认键完成";

    /** 复用同一份矩形，避免每次重绘都 new。 */
    private final Rect tileBounds = new Rect();

    private final Rect liftedBounds = new Rect();

    private IDesignerController controller;
    private ViewGroup desktop;
    private OnDesignerListener listener;

    /** 画法（描边、文字、提示条、落点竖条）。 */
    private final DesignerOverlayPainter painter;

    /** 搬移段（拿起磁贴选落点）：状态与落点提示都在它里面，本类只转发按键。 */
    private TileCarrySession carry = new TileCarrySession(null);

    /** 收起动画进行中：控制器已退出编辑态，但本层还要把最后一帧画完，避免闪空白。 */
    private boolean closing;

    /** 触摸路由：车辆模式定格号、壁纸模式换顺序、双击换大小，全在它里面分流。 */
    private final DesignerTouchRoute touchRoute = new DesignerTouchRoute();

    private final DesignerLongPress longPress = new DesignerLongPress(this, touchRoute);

    private final DesignerBlankTap blankTap = new DesignerBlankTap(touchRoute,
            new DesignerBlankTap.Exit() {
                @Override
                public void confirmAndExit() {
                    endEdit(true);
                }
            });

    private final DesignerKeyRoute keys = new DesignerKeyRoute();

    private final DesignerStyleSession style = new DesignerStyleSession();

    private DockDesignerLayer dockLayer;

    private final DesignerStatusStrip statusStrip;

    private DesignerViewport viewport = DesignerViewport.EMPTY;

    private final DesignerPaletteSession palette;

    /**
     *
     * <p>由宿主经 {@link #setAccessibilityReady(boolean)} 传进来，本类不直接读
     * {@code GlobalActionBridge}——那是 data 层，UI 层直连会破分层红线；
     * 而「现在能不能发全局动作」本来就不该由覆盖层去问系统。
     */
    private boolean accessibilityReady = true;

    /**
     *
     * <p><b>补的是什么</b>：增删与调大小原本只有「确认键切显隐」「长按确认键循环格数」
     * 两条隐藏操作，屏幕上没有入口，触摸屏用户找不到（用户实报「没法删除 / 没法调大小」）。
     * 具体实现全在 {@link DesignerActionDock}（本类已贴 500 行门槛）。
     */
    private final DesignerActionDock actions = new DesignerActionDock(this);

    public DesignerOverlayView(Context context) {
        this(context, null);
    }

    public DesignerOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        painter = new DesignerOverlayPainter(context);
        statusStrip = new DesignerStatusStrip(context);
        palette = new DesignerPaletteSession(DesignerPaletteStore.create(context));
        statusStrip.setPaletteIndex(palette.index());
        style.bindPalette(palette);
        setWillNotDraw(false);
        // 编辑态必须自己拿焦点：方向键与返回键先到本层，不再往下漏给桌面控件
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
    }

    /**
     * 绑定数据来源与磁贴坐标来源。
     *
     * <p>搬移段跟着控制器换：控制器换了，旧光标里的旧下标就不再指向同一块磁贴。
     *
     * @param controller 设计器控制器，null 视为不可用
     * @param desktop    当前桌面模式的磁贴容器（壁纸 / 车辆模式视图）；
     *                   高亮框坐标按它的子 View 几何取，磁贴由 {@link TileTag} 标记认领
     */
    public void bind(IDesignerController controller, ViewGroup desktop) {
        if (this.controller != null) {
            this.controller.removeListener(this);
        }
        this.controller = controller;
        this.desktop = desktop;
        carry = new TileCarrySession(controller);
        touchRoute.bind(controller, carry);
        longPress.bind(desktop);
        actions.bind(controller);
        if (controller != null) {
            controller.addListener(this);
        }
        invalidate();
    }

    public void setOnDesignerListener(OnDesignerListener listener) {
        this.listener = listener;
    }

    /**
     *
     * <p>装配点只有一个——宿主的 {@code DesignerHost#beginEdit}。传 null 回到单列命中口径，
     * 因此 1 列档的拖动行为与加本功能之前一字不差。
     *
     * @param band 网格带；null 表示没有（单列档 / 车辆模式 / 网格带没建起来）
     */
    public void setGridBand(TileColumnBand band) {
        touchRoute.setGridBand(band);
    }


    /**
     * 按当前尺寸重算视口（设计基准 1280 的等比映射）。
     *
     * <p>在 {@link #onSizeChanged} 里调一次、外部也可主动调；尺寸没变时直接返回，
     * 不做无意义的重绘。三档车机屏 1280×720 / 1080×600 / 1024×600 的缩放比
     * 分别是 100% / 84% / 80%，同一份设计数据在三档上的摆位关系一致（单测钉死）。
     *
     * @param width  覆盖层（即整屏）宽
     * @param height 覆盖层（即整屏）高
     */
    void updateViewport(int width, int height) {
        DesignerViewport next = DesignerViewport.of(width, height);
        if (next.screenWidth() == viewport.screenWidth()
                && next.screenHeight() == viewport.screenHeight()) {
            return;
        }
        viewport = next;
        invalidate();
    }

    /** 当前视口（触摸换算与状态条读数用）。 */
    DesignerViewport viewport() {
        return viewport;
    }


    /**
     *
     * <p>只切状态条与徽标用的那一套角色色；磁贴本身的配色仍归主题色板管，
     * 那是两条独立链路（磁贴是用户内容，状态条是编辑态自身的界面）。
     *
     * @param index 预设索引；越界按出厂档处理，不抛异常
     */
    void setPaletteIndex(int index) {
        statusStrip.setPaletteIndex(index);
        invalidate();
    }

    /**
     * 换角色色板预设并落盘（方向键左右键在样式段的「配色」项上按的这一步）。
     *
     * <p>落盘与回读都在 {@link DesignerPaletteSession} 里：写不进去就不切，
     * 结论落到状态条第三段。这样「界面换了色但重启又回出厂档」不会发生。
     *
     * @param direction 正数下一套、负数上一套
     * @return true 表示确实换了一套并落盘成功
     */
    boolean stepPalette(int direction) {
        if (!palette.step(direction)) {
            statusStrip.setStatus(palette.status());
            invalidate();
            return false;
        }
        statusStrip.setPaletteIndex(palette.index());
        statusStrip.setStatus(palette.status());
        invalidate();
        return true;
    }

    /** 当前角色色板预设索引。 */
    int paletteIndex() {
        return palette.index();
    }

    /**
     * 换日夜档（角色色板有日夜两套）。
     *
     * <p>设计器覆盖层本身铺的是半透明遮罩，日夜档只影响状态条那三段文字的取色；
     * 档位由宿主从 {@code PageNightMode} 读出来传进来，本类不自己判时钟。
     *
     * @param night true 表示夜间档
     */
    void setNightMode(boolean night) {
        statusStrip.setNightMode(night);
        invalidate();
    }

    /**
     *
     * <p>不可用时底部提示条会追加一段「还能怎么退 + 去哪儿开开关」的说明。
     * 这是「关掉无障碍进编辑布局就返回不了」这条用户反馈的可见处置：
     * 返回键与返回钮已经能退，但用户得知道有它们。
     *
     * @param ready true 表示全局动作可用；默认 true（未注入时不多说一句）
     */
    void setAccessibilityReady(boolean ready) {
        if (this.accessibilityReady == ready) {
            return;
        }
        this.accessibilityReady = ready;
        invalidate();
    }

    /** 无障碍是否可用（提示条据此决定要不要多写一段退出说明）。 */
    boolean accessibilityReady() {
        return accessibilityReady;
    }


    /**
     * 状态条三段读数（模式名 / 选中项 / 保存结果）。
     *
     * <p>方向键改完任何一项之后，下一次重绘拿到的就是新读数——本条只读控制器，
     * 不另记一套状态，因此不存在「界面显示的选中项与真实选中项不一致」的可能。
     */
    DesignerStatusBar.Snapshot statusSnapshot() {
        return statusStrip.describe(controller);
    }

    /** 最近一次保存结论；没保存过时为 null。 */
    DesignerStatus status() {
        return statusStrip.status();
    }

    /**
     * 状态条底边的 y 坐标（px），给 Dock 编辑层的标题让位。
     *
     * @return 状态条底边 y；还没画过时为 0（标题退回顶边，不出屏）
     */
    float statusStripBottom() {
        return statusStrip.bottom();
    }

    /**
     * 记下本次编辑的落盘结论（退出时由 {@link #endEdit} 写入）。
     *
     * @param status 结论；null 表示「尚未保存」
     */
    void setStatus(DesignerStatus status) {
        statusStrip.setStatus(status);
        invalidate();
    }

    /** 当前是否处于编辑态。 */
    public boolean isEditing() {
        return controller != null && controller.isEditMode();
    }


    /** 收起「添加小部件」清单；返回 false 表示本来就没开。 */
    boolean closePickerIfOpen() {
        return actions.closePicker();
    }


    /**
     * 挂上 Dock 编辑层并淡入。
     *
     * @param layer 已进入编辑态的 Dock 层；null 表示摘除
     */
    void attachDockLayer(DockDesignerLayer layer) {
        this.dockLayer = layer;
        closing = false;
        OverlayRevealMotion.reveal(this, this, null);
        invalidate();
    }

    /** 当前是否在编辑 Dock（按键路由、绘制、返回层清单都问这一句）。 */
    public boolean isDockEditing() {
        return dockLayer != null && dockLayer.isEditing();
    }

    /**
     * 从外部结束 Dock 编辑态（桌面返回路由的出口）。
     *
     * <p>与编辑层自己的确认 / 放弃走<b>同一条收口</b>：调 {@link DockDesignerLayer#finish}，
     * 由它把结果回传给 {@link #onDockExit}，收口回调与焦点归还因此只写一处。
     * 幂等：没有 Dock 层在编辑时什么都不做。
     *
     * @param save true 确认并落盘；false 放弃并回滚
     */
    void exitDockEditing(boolean save) {
        if (dockLayer != null) {
            dockLayer.finish(save, this);
        }
    }

    // ---------------- DockDesignerLayer.Host ----------------

    @Override
    public void onDockChanged() {
        // 槽位数据已变：Dock 行要按新顺序重绘，覆盖层的框也跟着挪
        invalidate();
    }

    @Override
    public void onDockExit(boolean saved) {
        dockLayer = null;                  // 先摘层：收起动画期间不该再画半截编辑框
        concealAndNotify(saved);
    }

    /**
     * 进入编辑态。
     *
     * <p>显隐交给 {@link OverlayRevealMotion}。本层没有独立的面板层——遮罩与磁贴高亮
     * 都画在同一张画布上（{@link #onDraw} 里的 {@code painter.scrimColor()}），所以只把本层
     * 当遮罩做 alpha 淡入，不做 6dp 上浮：整层上浮会在顶边留一条 6dp 的桌面缝。
     * 焦点在动画开始前就已拿到，1 帧内按方向键有反应。
     *
     * @return true 表示确实进入了；控制器缺失或能力门不可用时为 false
     */
    public boolean beginEdit() {
        if (controller == null || isEditing()) {
            return false;
        }
        controller.enterEditMode();
        if (!controller.isEditMode()) {
            return false;
        }
        closing = false;
        actions.onEnterEdit();
        OverlayRevealMotion.reveal(this, this, null);
        invalidate();
        return true;
    }

    /**
     * 退出编辑态。
     *
     * <p>控制器先退出（磁贴幽灵态立即撤掉），本层等动画结束才置 GONE，
     * 收口回调 {@code onDesignerExit} 与视觉收完同一时刻，焦点也在这时还给桌面。
     *
     * @param save true 确认并落盘；false 放弃并回滚到进入前的布局
     */
    public void endEdit(final boolean save) {
        if (!isEditing()) {
            return;
        }
        // 顺序不能反——控制器一旦退出编辑态，selectedIndex 就归 -1，
        // 状态条会先闪一帧「未选中」，用户看到的是「保存后选中项丢了」。
        controller.exitEditMode(save);
        statusStrip.setStatus(save ? saveOutcome() : DesignerStatus.cancelled());
        concealAndNotify(save);
    }

    /**
     * 保存之后如实判断落盘是否成功。
     *
     * <p><b>为什么不能一律写 {@code saved()}</b>：车机上 {@code commit()} 会因闪存只读 /
     * 空间不足失败，而状态条是用户唯一能看见「到底存没存进去」的地方。一律写成功就是谎报——
     * 重启之后版式回退，用户会认为是设计器坏了。
     *
     * <p>结论来自 {@link ISaveOutcome}（附加接口）：控制器实现了就问它；没实现
     * （自定义实现方 / 单测的假对象）按成功处理，与引入本能力之前的行为一致。
     */
    private DesignerStatus saveOutcome() {
        if (controller instanceof ISaveOutcome && !((ISaveOutcome) controller).lastSaveSucceeded()) {
            return DesignerStatus.writeFailed("闪存写入未成功");
        }
        return DesignerStatus.saved();
    }

    /**
     * 收起动画 + 收口回调（磁贴编辑与 Dock 编辑共用的唯一收尾）。
     *
     * <p>两处各写一遍会漂移：一处忘了把 {@code closing} 置回 false，收起动画结束后
     * 整层就永远停在「还在收」的状态；另一处忘了发回调，焦点就还给不了桌面。
     */
    private void concealAndNotify(final boolean saved) {
        closing = true;
        OverlayRevealMotion.conceal(this, this, null, new Runnable() {
            @Override
            public void run() {
                closing = false;
                invalidate();
                if (listener != null) {
                    listener.onDesignerExit(saved);
                }
            }
        });
    }

    // ---------------- 按键路由（无触摸屏主通道） ----------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!isEditing()) {
            return super.onKeyDown(keyCode, event);
        }
        if (keys.onKeyDown(keyCode, event, this)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 编辑态按键抬起：菜单键<b>短按</b>在这里才确认并保存（分流规则见 {@link DesignerKeyRoute}）。
     *
     * 就立刻 {@code endEdit(true)}，编辑态当场结束，随后系统即便判出长按也再没有覆盖层
     * 而提示条一直在写它能用。挪到抬起之后：按住满 500ms 由长按分支进搬移段，
     * 抬起来时 {@code carry.isCarrying()} 已为真，这里直接跳过，不会顺手把编辑态也存了；
     * 轻点一下则在抬起时照旧「确认并保存」。
     */
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (!isEditing()) {
            return super.onKeyUp(keyCode, event);
        }
        if (keys.onKeyUp(keyCode, event, this)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    /**
     * 长按菜单键拿起磁贴 / 长按确认键换格数（分流规则见 {@link DesignerKeyRoute}）。
     *
     * 不再需要一条隐藏的长按入口。
     */
    @Override
    public boolean onKeyLongPress(int keyCode, KeyEvent event) {
        if (!isEditing()) {
            return super.onKeyLongPress(keyCode, event);
        }
        if (keys.onKeyLongPress(keyCode, this)) {
            return true;
        }
        return super.onKeyLongPress(keyCode, event);
    }

    /**
     * 触摸路径：交给 {@link DesignerTouchRoute} —— 车辆模式横向拖动定位置、壁纸模式换顺序、
     * 双击换大小。
     *
     * 右上角返回钮）。判据是「按下与抬起都没命中任何磁贴、且位移没越过系统 slop」——
     * 拖动换位与双击换大小都独占同一块卡，空白处的单击因此不会和它们抢语义。
     *
     * <p>退出走 {@code endEdit(true)}（确认并保存）而不是丢弃：
     * 用户点空白是想「编辑完了」，不是「刚才那些改动都不算」。要丢弃仍按返回键。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEditing()) {
            return super.onTouchEvent(event);
        }
        if (isDockEditing()) {
            // Dock 编辑层的点在它自己手里：本层只让触摸透过去，不判空白单击
            return super.onTouchEvent(event);
        }
        blankTap.onTouch(event, desktop, this, carry.isCarrying());
        if (touchRoute.handle(event, desktop, this)) {
            cycleSize();
        } else if (touchRoute.isDragActive()) {
            invalidate();                  // 拿起 / 跟手位移：影子与放大要每帧重画
        }
        longPress.onTouch(event, this);
        // 否则老车机上「拖完一松手，旋钮就没反应了」（细节见 DesignerKeyRoute#restoreFocus）。
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            DesignerKeyRoute.restoreFocus(this);
        }
        return true;
    }

    // ---------------- IDesignerController.Listener ----------------

    @Override
    public void onEnterEditMode() {
        invalidate();
    }

    @Override
    public void onExitEditMode(boolean saved) {
        carry.cancel();
        style.end();                       // 样式段随编辑态一起收，退出后残留会让下一次进编辑就画错徽标
        actions.onExitEdit();
        invalidate();
    }

    @Override
    public void onTileChanged(List<TileConfig> tiles) {
        actions.onSelectionChanged();      // 选中项可能变了：按钮可用性跟着走
        invalidate();                      // 顺序变了要重画框位置；磁贴重排由各模式视图自己响应
    }

    // ---------------- 绘制 ----------------

    /**
     *
     * <p>只在 {{@code width/height}} 真的变了才重算：视口是纯算术，但重算会连带
     * {@code invalidate()}，放在这里就会变成每帧一次无意义重绘。
     */
    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateViewport(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if ((!isEditing() && !closing) || controller == null) {
            return;                        // 收起动画期间还要把最后一帧画完
        }
        if (!viewport.isUsable()) {
            updateViewport(getWidth(), getHeight());   // 首帧前 onSizeChanged 还没跑过
        }
        canvas.drawColor(painter.scrimColor());
        // Dock 编辑层独占这次编辑：它开着时不画磁贴框，避免用户以为两层同时在改
        if (isDockEditing()) {
            dockLayer.draw(canvas, this);
            painter.drawHint(canvas, getWidth(), getHeight(), DockDesignerLayer.hintSuffix());
            return;
        }
        List<TileConfig> tiles = controller.tiles();
        int selected = controller.selectedIndex();
        for (int i = 0; i < tiles.size(); i++) {
            TileConfig tile = tiles.get(i);
            if (TileTagGeometry.boundsOf(desktop, this, tile.id(), tileBounds)) {
                painter.drawTile(canvas, tileBounds, tile, i == selected);
            }
        }
        carry.drawDropHint(canvas, painter.dropPaint(), desktop, this, density(), tileBounds);
        // 影子是「我正拿着它」，后者在下面才不会被前者的描边割断。
        if (touchRoute.liftBoundsInto(liftedBounds)) {
            painter.drawLiftShadow(canvas, liftedBounds);
        }
        // 网格徽标只在车辆模式画：壁纸模式是三行固定版式，没有格号可显示。
        TileConfig current = selectedTile(tiles, selected);
        if (style.isActive()) {
            painter.drawStyleBadge(canvas, getWidth(), getHeight(), style, current);
        } else if (controller.currentMode() == IDesignerController.MODE_VEHICLE) {
            painter.drawGridBadge(canvas, getWidth(), getHeight(), current,
                    DesignerSizeBadge.resolvedColOf(tiles, selected));
        }
        painter.drawHint(canvas, getWidth(), getHeight(),
                carry.isCarrying() ? CARRY_HINT_SUFFIX
                        : (style.isActive() ? STYLE_HINT_SUFFIX : null),
                !accessibilityReady);
        // 上面说「现在是什么状态」，下面说「怎么操作」，中间一个像素都不占。
        statusStrip.draw(canvas, viewport, statusStrip.describe(controller));
    }

    /** 当前选中的磁贴；没选中或越界返回 null（徽标据此决定要不要画）。 */
    private static TileConfig selectedTile(List<TileConfig> tiles, int selected) {
        return selected >= 0 && selected < tiles.size() ? tiles.get(selected) : null;
    }

    @Override
    protected void onDetachedFromWindow() {
        longPress.cancel();                // 摘下来之后不许再有迟到的那一帧去摸卡片
        if (controller != null) {
            controller.removeListener(this);
        }
        super.onDetachedFromWindow();
    }

    /** 屏幕密度（搬移段的落点竖条宽度按 dp 算）。 */
    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    // ---------------- 内部：按键行为（DesignerKeyRoute.Target） ----------------

    /** 是否在搬移段（拿起了一块磁贴、正在选落点）。 */
    @Override
    public boolean isCarrying() {
        return carry.isCarrying();
    }

    @Override
    public boolean handleDockKey(int keyCode) {
        return dockLayer != null && dockLayer.handleKey(keyCode, this);
    }

    public void closePicker() {
        actions.closePicker();
    }

    @Override
    public boolean isPickerOpen() {
        return actions.isPickerOpen();
    }

    @Override
    public boolean stepSelection(int direction) {
        // 重绘由控制器在 onTileChanged 里统一发（见 DesignerController.selectTile）。
        // 到尾部再按下键 = 进工具条：方向键用户接触「添加 / 移除 / 调大小」的唯一路径，
        // 没有它三个按钮对旋钮用户等于不存在（编辑态四个方向键短按早已占满）。
        int next = controller.selectedIndex() + direction;
        if (direction > 0 && next >= controller.tiles().size()) {
            return actions.focusToolbar();
        }
        controller.selectTile(next);
        actions.onSelectionChanged();
        return true;
    }

    /**
     * 左右键：车辆模式把选中卡移一格，壁纸模式在清单里换位。
     *
     * @param direction 正数向右、负数向左
     */
    @Override
    public boolean nudgeSelection(int direction) {
        if (controller.currentMode() == IDesignerController.MODE_VEHICLE) {
            DesignerSizeBadge.stepCol(controller, direction);
            invalidate();
            return true;
        }
        int from = controller.selectedIndex();
        int to = from + direction;
        if (from >= 0 && to >= 0 && to < controller.tiles().size()) {
            controller.moveTile(from, to);      // 壁纸模式：被移动的磁贴仍是选中项
            invalidate();
        }
        return true;
    }

    /** 确认键切换显隐。 */
    @Override
    public boolean toggleSelected() {
        int index = controller.selectedIndex();
        if (index >= 0) {
            controller.toggleVisible(index);
            invalidate();
        }
        return true;
    }

    /** 长按确认键 / 双击卡片：选中磁贴的格数进一位（见 {@link DesignerSizeBadge#cycle}）。 */
    @Override
    public boolean cycleSize() {
        DesignerSizeBadge.cycle(controller);
        invalidate();
        return true;
    }


    @Override
    public boolean isStyling() {
        return style.isActive();
    }

    /** 长按上键进入样式段：从「字号」起步，徽标随即换成样式读数。 */
    @Override
    public boolean beginStyling() {
        if (controller == null || controller.selectedIndex() < 0) {
            return false;
        }
        style.begin();
        invalidate();
        return true;
    }

    /**
     *
     * <p><b>配色为什么在样式段里而不是另开一段</b>：编辑态四个方向键短按已全部占用，
     * 长按确认（换格数）与长按菜单（搬移）也各有语义；再把「换配色」做成第四处长按，
     * 用户就会遇到「按住多久决定发生什么」。放进样式段之后，配色与字号 / 偏移 / 内边距
     * 共用一套「上下换项、左右改档」，方向键路径只多走一步，不多记一个键。
     *
     * @param direction 正数向下 / 向右
     * @param vertical  true 表示上下键（换项）
     */
    @Override
    public boolean styleStep(int direction, boolean vertical) {
        if (vertical) {
            style.stepItem(direction);
            invalidate();
            return true;
        }
        if (style.item() == DesignerStyleSession.ITEM_PALETTE) {
            stepPalette(direction);
            return true;
        }
        style.stepValue(controller, direction);
        invalidate();                     // 改档要立刻看见：磁贴由模式视图按配置重刷
        return true;
    }

    @Override
    public void exitStyling() {
        style.end();
        invalidate();
    }


    /**
     * 翻页：切同一模式内的版式页（{@code PAGE_UP} / {@code PAGE_DOWN}）。
     *
     * <p><b>逻辑全在控制器</b>：{@code DesignerController#stepPage} 已实现
     * 「回绕 / 换页即提交当前页 / 第 0 页零迁移 / 回滚快照跟着换页重建」四条，本方法
     * 只负责转手 + 重绘。控制器那边切页会 {@code notifyTiles()}，本类的
     * {@link #onTileChanged} 因此还会收到一次 {@code invalidate()}——重复一次无害，
     * 但这里必须自己调：{@link #stepPage} 有「同一个 page 不通知」的短路。
     *
     * {@code exitEditMode(true)} 把当前页落盘、再 {@code enterEditMode()} 在目标页
     * 重建回滚快照，所以<b>回来之后仍在编辑态</b>，本次按键不该交回系统。
     *
     * <p><b>换页之后按返回，放弃的是新页</b>：旧页在换页那一刻已经存下了。车机上没有撤销栈，
     * 要放弃一页改动就用返回、不换页——两条动作各自语义明确，不重叠。
     *
     * <p><b>落盘结论立即上状态条</b>：换页本身就是一次提交，用户有权当场看见
     * 「存进去了没有」（车机上 {@code commit()} 会因闪存只读 / 空间不足失败）。
     *
     * @param direction 正数向后、负数向前
     * @return true 表示确实换了一页
     */
    @Override
    public boolean stepPage(int direction) {
        if (!isEditing() || !(controller instanceof DesignerController)) {
            return false;
        }
        DesignerController real = (DesignerController) controller;
        int before = real.currentPage();
        real.stepPage(direction);
        if (real.currentPage() == before) {
            return false;                  // 方向为 0：没换页就交回系统
        }
        // 换页已提交当前页：状态条如实播报这次写盘的结论（成功 / 闪存失败）
        statusStrip.setStatus(saveOutcome());
        invalidate();
        return true;
    }

    /** 当前编辑到第几页（状态条读数与单测核对用）。 */
    int currentPage() {
        return controller instanceof DesignerController
                ? ((DesignerController) controller).currentPage() : 0;
    }

    /** 长按菜单键：拿起当前选中的磁贴，进入搬移段。 */
    @Override
    public boolean beginCarry() {
        if (!carry.begin()) {
            return false;
        }
        invalidate();
        return true;
    }

    /** 方向键推进落点光标；到边界时什么都不改。 */
    @Override
    public boolean moveCursor(TileRowCursor.Move move) {
        if (carry.move(move)) {
            invalidate();
        }
        return true;
    }

    @Override
    public void dropCarry() {
        carry.drop();
    }

    @Override
    public void cancelCarry() {
        carry.cancel();
    }

    /**
     * 确认并保存退出 / 放弃并回滚（菜单键短按与返回键的两个出口，成对使用）。
     */
    @Override
    public void saveAndExit() {
        endEdit(true);
    }

    @Override
    public void cancelAndExit() {
        endEdit(false);
    }

    @Override
    public void redraw() {
        invalidate();
    }
}
