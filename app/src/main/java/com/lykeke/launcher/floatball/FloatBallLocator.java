package com.lykeke.launcher.floatball;

import android.content.Context;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;

/**
 * 悬浮球窗口定位（UI 表现层协作对象）：谁决定窗口放哪、放完往哪落盘。
 *
 * <p><b>为什么从 Service 里拆出来</b>：{@code FloatBallService} 同时背着窗口生命周期、
 * 菜单交互、无障碍导航三件事，再塞进「边界夹取 + 落点落盘 + 菜单方位 + 屏变重夹」会越过
 * 单文件 500 行红线。这四件是<b>同一件事</b>——窗口摆在哪——所以归到一个类里，
 * Service 只剩调用。</p>
 *
 * <p><b>三个协作者的边界</b>：几何算术在 {@link FloatBallGeometry}，落盘格式在
 * {@link FloatBallAnchor}，屏幕与系统栏度量在 {@link FloatBallScreen}，菜单方位在
 * {@link FloatBallMenuPlacement}。本类只做串接与窗口写入，不自己算数、不碰存储、
 * 不认屏幕尺寸。</p>
 *
 * <p><b>拖动期间不落盘</b>：{@code ACTION_MOVE} 一帧一次 {@code commit()} 会把闪存写烂并拖慢手指。
 * 拖动中只挪窗口；{@code ACTION_UP} 一次性 {@code commit()}——车机熄火断电也只会丢「最后一次
 * 没抬手的拖动」，不会丢已经拖好并放手的位置。</p>
 */
final class FloatBallLocator implements FloatBallDragController.Listener {

    private static final String TAG = "FloatBallLocator";

    /** 气泡默认落点距屏幕右上角的边距（dp，随密度换算）。 */
    private static final int EDGE_DP = 14;

    private final Context context;
    private final WindowManager windowManager;
    /** 悬浮窗根视图；改宽高 / gravity 都要回到它上面 update。 */
    private final View ballRoot;
    /** 气泡子视图：尺寸从它量，拖动也从它接。 */
    private final View bubble;
    private final WindowManager.LayoutParams params;

    private FloatBallAnchor anchor;
    private FloatBallGeometry bounds;
    /** 菜单展开前的落点：收起时要还原成它，展开只是临时加宽窗口。 */
    private FloatBallAnchor.Position collapsed;
    /** 窗口是否已 addView。未挂上时只能改参数，调 updateViewLayout 会抛「not attached」。 */
    private boolean attached;
    /**
     *
     * <p><b>为什么放在这里而不是自己判</b>：长按的语义是「切外观」，
     * 与窗口摆在哪毫无关系。本类只是 {@code FloatBallDragController.Listener} 的实现者，
     * 负责把手指手势转给宿主；它<b>不判断长按该干什么</b>，
     * 否则「长按 = 切外观」这条业务决定就被钉死在定位器里了。
     */
    private final Runnable longPressSink;

    /**
     * @param context       宿主 Context（取屏幕尺寸、存取落点）
     * @param windowManager 悬浮窗管理器
     * @param ballRoot      悬浮窗根视图
     * @param bubble        气泡子视图
     * @param params        窗口参数（本类就地改写 x / y / width）
     * @param longPressSink 长按回调；null 表示不关心长按
     */
    FloatBallLocator(Context context, WindowManager windowManager, View ballRoot,
                     View bubble, WindowManager.LayoutParams params, Runnable longPressSink) {
        this.context = context;
        this.windowManager = windowManager;
        this.ballRoot = ballRoot;
        this.bubble = bubble;
        this.params = params;
        this.longPressSink = longPressSink;
        this.anchor = new FloatBallAnchor(context, new FloatBallGeometry(0, 0, 0, 0, 0, 0, 0, 0));
    }

    /**
     * 首次定位：按落盘值（没有就是右上角）把窗口摆好，并把可落点区间建起来。
     *
     * <p>必须在 {@code addView} <b>之前</b>调：这时窗口还没挂上，
     * {@code updateViewLayout} 会抛 {@code IllegalArgumentException: not attached}，
     * 所以本方法只写参数不通知窗口管理器（{@link #attach()} 之后才同步）。</p>
     */
    void restore() {
        rebindBounds();
        apply(anchor.load(edgePx()));
    }

    /** 窗口已 {@code addView}：此后所有位置变更都要同步到屏。 */
    void attach() {
        attached = true;
    }

    /**
     * 首帧后校正一次。
     *
     * <p>{@link #restore()} 跑在布局之前，气泡宽高还是 0，夹边界会把「贴右上角」算成
     * 屏幕最右边而露出一半。等首帧量到真实尺寸后按新尺寸重建区间、重夹并落盘，
     * 位置才真正停对。</p>
     */
    void settle() {
        rebindBounds();
        FloatBallAnchor.Position position = clamped(x(), y());
        apply(position);
        anchor.save(position.x(), position.y());
    }

    /** 屏变 / 换分辨率：按新尺寸重新夹一次，旧落点不会留在屏外。 */
    void onScreenChanged() {
        settle();
        if (collapsed != null) {
            collapsed = clamped(collapsed.x(), collapsed.y());
        }
    }

    /** 复位到右上角，并清掉落盘（下次冷启动也回右上角）。 */
    void reset() {
        anchor.clear();
        apply(anchor.resetPosition(edgePx()));
    }

    /** 展开菜单前记下当前落点。 */
    void rememberCollapsed() {
        collapsed = new FloatBallAnchor.Position(x(), y());
    }

    /** 展开中的菜单视图；收起时用它还原贴边与宽度（收起入口拿不到那个参数）。 */
    private View expandedMenu;

    /**
     * 展开：把窗口撑成「菜单 + 气泡」两列，并让两块各占一侧（互不重叠）。
     *
     * 气泡也贴窗口同一侧，于是<b>菜单整块盖住气泡</b>——实拍证据（API 19 / 1280×768）：
     * 窗口 {@code [1046,0][1266,396]}，气泡 {@code [1230,360][1266,396]}，
     * 球正压在「新开浮动窗口」那一行上。用户看到的就是「一点球，球就没了，只剩菜单」。
     *
     * <p>现在窗口 = 菜单宽 + 气泡宽，菜单与气泡分列两侧；气泡的屏幕坐标展开前后不变。
     *
     * @param menu       菜单视图（量它的高）
     * @param menuWidth  菜单本身的宽（不含气泡那一列）
     */
    void placeExpanded(View menu, int menuWidth) {
        expandedMenu = menu;
        int anchorX = (collapsed == null ? x() : collapsed.x()) + bubbleLeft();
        int anchorY = (collapsed == null ? y() : collapsed.y()) + bubbleTop();
        int ballWidth = FloatBallScreen.measure(bubble, false);
        int ballHeight = FloatBallScreen.measure(bubble, true);
        FloatBallScreen screen = FloatBallScreen.of(context);
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(anchorX, anchorY,
                ballWidth, ballHeight, menuWidth, menuHeightPx(menu, screen),
                screen.width(), screen.height());
        params.x = placement.windowX();
        params.y = placement.windowY();
        params.width = placement.windowWidth();
        // 高度仍然交给 WRAP_CONTENT：菜单展开那一刻它的实测高可能还没刷新（上一帧是 GONE），
        // 写死一个可能过期的像素高会把菜单切掉一截。竖直方向沿用改前的算法与兜底。
        int horizontal = placement.bubbleAtRight() ? Gravity.RIGHT : Gravity.LEFT;
        int vertical = placement.bubbleAtBottom() ? Gravity.BOTTOM : Gravity.TOP;
        // 气泡与菜单必须贴不同的边，否则不管窗口多宽两者都会叠在一起。
        applyGravity(bubble, horizontal | vertical);
        applyGravity(menu, (placement.bubbleAtRight() ? Gravity.LEFT : Gravity.RIGHT) | vertical);
        // 菜单只占它自己那一列：布局里写的是 match_parent（改前窗口就等于菜单宽），
        // 现在窗口是两列，match_parent 会让菜单把气泡那一列也吃掉。
        applyMenuWidth(menu, menuWidth);
    }

    /** 收起：窗口缩回气泡大小，气泡回到右上（贴边方位由布局默认值定）。 */
    void restoreCollapsed() {
        applyGravity(bubble, Gravity.RIGHT | Gravity.TOP);
        applyGravity(expandedMenu, Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        applyMenuWidth(expandedMenu, 0);
        params.width = WindowManager.LayoutParams.WRAP_CONTENT;
        apply(clamped(collapsed == null ? x() : collapsed.x(),
                collapsed == null ? y() : collapsed.y()));
        collapsed = null;
        expandedMenu = null;
    }

    /** 窗口当前左上角 x。 */
    int x() {
        return params.x;
    }

    /** 窗口当前左上角 y。 */
    int y() {
        return params.y;
    }

    // ---------------- 拖动回调 ----------------

    /**
     * 按下时气泡的屏幕坐标（不是窗口坐标）。
     *
     * <p><b>为什么要加到气泡上</b>：气泡可以独立于窗口贴左 / 贴右、贴上 / 贴下
     * （展开菜单时它会换角）。拖动位移是「手指相对气泡」的，若拿窗口原点当基准，
     * 菜单展开态下算出来的目标位置会整体偏掉一个菜单宽度。</p>
     */
    @Override
    public int originX() {
        return params.x + bubbleLeft();
    }

    @Override
    public int originY() {
        return params.y + bubbleTop();
    }

    /** 目标位置是按「气泡」给的，换算回窗口原点再夹、再写。 */
    @Override
    public void onDrag(int x, int y) {
        apply(clamped(x - bubbleLeft(), y - bubbleTop()));
    }

    @Override
    public void onDragFinished() {
        FloatBallAnchor.Position position = clamped(params.x, params.y);
        apply(position);
        // 落盘存的是窗口原点，与 FloatBallAnchor 的换算口径一致
        anchor.save(position.x(), position.y());
    }

    /**
     *
     * <p>长按的语义是「切外观」，与窗口摆在哪无关——本类是定位器，
     * 没有资格决定外观。所以这里只转发，不落下任何状态。
     */
    @Override
    public void onLongPress() {
        if (longPressSink != null) {
            longPressSink.run();
        }
    }

    /** 气泡在窗口内的左偏移；未布局前为 0。 */
    private int bubbleLeft() {
        return bubble == null ? 0 : bubble.getLeft();
    }

    /** 气泡在窗口内的上偏移；未布局前为 0。 */
    private int bubbleTop() {
        return bubble == null ? 0 : bubble.getTop();
    }

    // ---------------- 内部 ----------------

    /**
     * 菜单展开后的像素高。
     *
     * <b>整屏高</b>交出去，于是「上方空间不够」恒成立，菜单与气泡一律被摆到底部——
     * 球<b>从右上角跳到屏幕下方</b>。实拍（API 19 / 1280×768）：收起态窗口
     * {@code (1218,39)}，点一下球之后变成 {@code (1010,0)} 且气泡跑到 {@code y=360..396}，
     * 球当场从指下溜走。
     *
     * <p>现在改成「量不到就按布局算」：菜单是竖向 {@code LinearLayout}，
     * 六行 × 一行高 + 两倍 4dp 外边距 + 两倍 6dp 内边距，全在布局里，能直接乘出来。
     * 这个估算只用于<b>挑上下方位</b>，最终高度仍然是 {@code WRAP_CONTENT}，排错了也不会裁内容。
     *
     * @param menu   菜单视图
     * @param screen 屏幕信息（宽高用来挑默认档）
     */
    private int menuHeightPx(View menu, FloatBallScreen screen) {
        int measured = FloatBallScreen.measure(menu, true);
        return measured > 0 ? measured : estimatedMenuHeight(screen);
    }

    /**
     * 按布局结构估算菜单高（像素）。
     *
     * <p>行高与内外边距全部来自 {@code layout_float_ball.xml} 的写死值：
     * 6 行 × 56dp + 每行 4dp×2 外边距 + 容器 6dp×2 内边距。这里做的是<b>同一份布局的算术</b>，
     * 不是另写一套尺寸——布局真改了，这个估算偏大偏小都只影响「往上还是往下展开」，
     * 不会影响菜单自己被画成多高（那是 {@code WRAP_CONTENT} 的事）。
     *
     * @param screen 屏幕信息；null 时用 0（调用方会退回整屏高那套兜底）
     */
    private int estimatedMenuHeight(FloatBallScreen screen) {
        if (context == null) {
            return screen == null ? 0 : screen.height();
        }
        float dp = context.getResources().getDisplayMetrics().density;
        int rows = 6;
        return Math.round((rows * 56 + rows * 4 * 2 + 6 * 2) * dp);
    }

    /**
     * 按当前屏幕与气泡实测尺寸重建可落点区间，并让 {@link FloatBallAnchor} 一起换新。
     *
     * <p><b>为什么两样必须同时换</b>：{@code anchor} 在构造时把区间存成 final 字段。
     * 只重建 {@code bounds} 不重建 {@code anchor}，复位与落盘就会用「首帧前那套 0 尺寸」
     * 的区间去算——实测真机上表现为复位落到 x=1010 而不是 998，球偏出 12px。
     * 所以区间只有这一个入口，两处永远同源。</p>
     */
    private void rebindBounds() {
        bounds = recomputeBounds();
        anchor = new FloatBallAnchor(context, bounds);
    }

    /** 夹进当前可落点区间；区间未知时原样返回。 */
    private FloatBallAnchor.Position clamped(int x, int y) {
        if (bounds == null) {
            return new FloatBallAnchor.Position(x, y);
        }
        return new FloatBallAnchor.Position(bounds.clampX(x), bounds.clampY(y));
    }

    /**
     * 按当前屏幕与**收起态窗口**尺寸重建可落点区间；屏幕未知时返回全 0 区间（不夹取）。
     *
     * {@code minWidth/minHeight} 撑到 {@code @dimen/float_ball_touch_size}，窗口比球大一圈。
     * 若仍用球宽夹取，贴右边缘时窗口（也就是那圈热区）会伸出屏幕。
     * 球贴窗口右边 / 上边，所以窗口贴边时球的屏幕位置与改动前逐像素相同。</p>
     *
     * <p><b>为什么不直接量根视图</b>：菜单展开时根视图就是菜单那么宽，那时量会把区间
     * 算成菜单尺寸，收起后球就回不到贴边位置。收起态窗口尺寸 = max(球, 热区下限)，
     * 与任何瞬时状态无关，所以这样算。</p>
     */
    private FloatBallGeometry recomputeBounds() {
        FloatBallScreen screen = FloatBallScreen.of(context);
        FloatBallGeometry geometry = screen.geometryFor(collapsedWidth(), collapsedHeight());
        return geometry == null ? new FloatBallGeometry(0, 0, 0, 0, 0, 0, 0, 0) : geometry;
    }

    /** 收起态窗口宽：球与热区下限取大（布局里根视图的 minWidth 是同一个口径）。 */
    private int collapsedWidth() {
        return Math.max(FloatBallScreen.measure(bubble, false), touchSizePx());
    }

    /** 收起态窗口高：球与热区下限取大。 */
    private int collapsedHeight() {
        return Math.max(FloatBallScreen.measure(bubble, true), touchSizePx());
    }

    /** 热区下限（像素）：{@code @dimen/float_ball_touch_size}，唯一真相源。 */
    private int touchSizePx() {
        return context == null
                ? 0
                : context.getResources().getDimensionPixelSize(R.dimen.float_ball_touch_size);
    }

    /** 写窗口参数并同步到屏（未挂上时只写参数）。 */
    private void apply(FloatBallAnchor.Position position) {
        if (position == null) {
            return;
        }
        params.x = position.x();
        params.y = position.y();
        if (!attached || windowManager == null || ballRoot == null) {
            return;
        }
        try {
            windowManager.updateViewLayout(ballRoot, params);
        } catch (Exception e) {
            // 窗口已被系统回收（悬浮窗权限被撤）时会抛；不崩溃，下次 update 自然重试
            Log.w(TAG, "move view failed", e);
        }
    }

    /** 单个子视图的 layout_gravity；类型不匹配（布局被换过）时静默跳过。 */
    private void applyGravity(View view, int gravity) {
        if (view == null || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (layoutParams.gravity == gravity) {
            return;
        }
        layoutParams.gravity = gravity;
        view.setLayoutParams(layoutParams);
    }

    /**
     * 菜单在窗口内的宽度：展开态固定为菜单自己那一列，收起后还原成 {@code MATCH_PARENT}。
     *
     * <p><b>为什么不能一直是 {@code match_parent}</b>：布局里菜单写的是 {@code match_parent}
     * {@code match_parent} 会让菜单铺满整个窗口、把气泡那一列一起盖掉——正是本轮要修的那件事。
     * 所以展开时钉成菜单列宽，收起时还原，两态各自正确。
     *
     * @param menu  菜单视图
     * @param width 菜单列宽（像素）；≤0 时还原成 {@code MATCH_PARENT}
     */
    private void applyMenuWidth(View menu, int width) {
        if (menu == null || !(menu.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) menu.getLayoutParams();
        int target = width > 0 ? width : FrameLayout.LayoutParams.MATCH_PARENT;
        if (layoutParams.width == target) {
            return;
        }
        layoutParams.width = target;
        menu.setLayoutParams(layoutParams);
    }

    /** 默认边距（14dp）换算成像素。 */
    int edgePx() {
        return EDGE_DP * Math.round(context.getResources().getDisplayMetrics().density);
    }
}
