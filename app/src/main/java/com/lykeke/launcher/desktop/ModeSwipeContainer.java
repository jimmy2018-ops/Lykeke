package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import com.lykeke.launcher.motion.FlingKinematics;
import com.lykeke.launcher.motion.ModeSlideMotion;
import com.lykeke.launcher.motion.MotionGate;

/**
 * 三模式滑动容器（UI 层）：壁纸 / 车辆 / 地图三页横向并排，滚动定位到当前页。
 *
 * <p><b>为什么不是「三选一 visibility」</b>：三页并排后，切换模式就是横向滚动到对应页，
 * 跟手拖动与翻页动效因此共用同一套坐标；本类只负责把「手指位移」翻译成页进度。</p>
 *
 * <p><b>只有当前页参与绘制与焦点</b>：非当前页设 {@link View#INVISIBLE}——仍参与布局
 * （否则没有横向坐标），但不绘制、不进焦点搜索，老车机上不做无用渲染，DPAD 也不会跑进
 * 看不见的模式里。<b>唯一例外是切换过渡的那 200ms</b>：旧页保持可见直到吸附动画收口，
 * 否则中间帧会露出空白；过渡期焦点已交给目标页，不会多出一个焦点落点。</p>
 *
 * <p><b>容器自己吃 DOWN</b>：三张模式视图与磁贴都不消费触摸，若本容器对 DOWN 也返回 false，
 * 事件流会被父容器（它可点击）接走，后面 MOVE 直接进父容器自己的 onTouchEvent，本容器连
 * {@link #dispatchTouchEvent} 都不会再被调用。所以子视图没消费的 DOWN 一律由本容器消费。</p>
 *
 * <p><b>点击语义随之一并搬进来</b>：DOWN 被本容器接走后，父容器再也收不到空白处的点击，
 * 因此「按下—没移出 touch slop—抬手」由本容器自己判定，单击走 {@link #performClick()}、
 * 手势一旦成立立即作废本轮点击，不会「切完模式又顺手开一次弹层」。</p>
 *
 * 多指不再作废整笔（两指只作废点击，三指另走 {@link OnThreeFingerSwipeListener}，
 * 判定细节在 {@link ThreeFingerTracker}）；下拉重新交给竖直出口。
 * 四条规矩的数值依据见 {@link TouchGestureRules} 的类注释，本类只负责把像素翻译成入参。</p>
 *
 * <p><b>磁贴不受影响</b>：磁贴自己消费 DOWN 时，本容器只走
 * {@link #onInterceptTouchEvent}，返回 false 就原样放行；卡片类子视图一旦接管手势
 * 会 {@code requestDisallowInterceptTouchEvent(true)}，边缘滑也不会把它抢走。</p>
 *
 * <p><b>子视图顺序即模式下标</b>：XML 里依次是壁纸（0）、车辆（1）、地图（2），
 * 与 {@link LauncherMode} 常量一一对应。</p>
 *
 * <p><b>方向锁定</b>：桌面同时要接「左右滑切模式」与竖直手势，只看单帧横纵位移比不够稳
 * （竖直滑动前几帧常带横向抖动），所以按笔锁方向（{@link SwipeAxisLock}）：越过 touch slop
 * 后横位移占优才锁横向、才把位移喂给动效；锁成竖直后整笔手势都不参与切模式。</p>
 *
 * <p><b>竖直手势走出口，不在这里判定业务</b>：锁成竖直后，越过
 * {@code VERTICAL_SWIPE_DP} 那一帧把起点与位移交给 {@link OnVerticalSwipeListener}；
 * 出口认领（返 true）才吞掉后续事件、并作废本轮点击与长按，不认领就原样放行给子视图。
 * 上下两个方向都交，具体做哪件事归 {@link VerticalGestureRouter}。</p>
 *
 * <p><b>一条动画路径</b>：手指拖动 → {@link ModeSlideMotion#follow} 跟手；抬手 / 旋钮 /
 * 方向键 → 宿主切模式 → {@link #setMode} → {@link ModeSlideMotion#settle}。手势与按键
 * 最终都落到同一个 settle，不存在「手势有动画、按键硬切」两套。</p>
 *
 * 自带的 fling——补之前松手就立刻停，触屏上「短距离快甩」被判成没滑、页面原地弹回。
 * 现在 {@code ACTION_UP} 时用 {@link VelocityTracker} 取一次末速度，交给
 * {@link FlingKinematics#landingPage(long, int, int)} 算出落点页（一次甩只翻一页、
 * 到边停、不回弹），再由 {@link ModeSlideMotion#flingTo(long, int)} 用
 * {@code OverScroller} 把进度减速推过去。</p>
 *
 * <p><b>位移判据仍然优先</b>：拖过半屏（{@link TouchGestureRules#PAGE_SWIPE_MIN_PX}）时
 * 还是走原来那条「交宿主切模式」的路，惯性只在<b>位移不够</b>时接管。
 * 这样「慢慢拖半屏再松手」与「原地快甩一下」各自得到它该有的结果，
 * 而 {@code ACTION_MOVE} 的跟手路径一个字没动。</p>
 */
public class ModeSwipeContainer extends FrameLayout {

    /** 本容器承载的模式页数（壁纸 / 车辆 / 地图）。 */
    private static final int MODE_COUNT = 3;

    /**
     * 滑切出口：抬手时把方向交给宿主。
     *
     * <p>宿主据此落盘并回调 {@link #setMode}，再走同一个 settle——
     * 手势与旋钮 / 方向键因此共用一条动画路径。</p>
     */
    public interface OnSwipeListener {
        /** @param direction 取值 {@link EdgeSwipeDetector#DIRECTION_LEFT} / {@link EdgeSwipeDetector#DIRECTION_RIGHT} */
        void onSwipe(int direction);
    }

    /**
     * 竖直手势出口：返 true 表示认领本笔手势（本容器吞掉后续事件，子视图收 CANCEL）。
     *
     * <p>上下两个方向都会交上来，由出口自己判「往下滑这次该不该做」。
     */
    public interface OnVerticalSwipeListener {
        /**
         * @param startX 按下点 X（像素）
         * @param startY 按下点 Y（像素）
         * @param dy     相对按下点的纵向位移（像素，向上为负）
         */
        boolean onVerticalSwipe(float startX, float startY, float dy);
    }

    /**
     *
     * <p>平台侧 {@code pointerCount >= 3} 就是「三指即接管」，本容器照此判定，
     * 但<b>只取横向位移</b>——平台那几个三指分支都读 {@code getY()}，
     * 与实测的三指横滑不一致，见观察记录 §5。
     *
     * <p><b>返 false 时事件照旧放行</b>（复审 P1）：出口说不认领（例如本机没有仪表投屏通道），
     * 容器立刻交还事件流，子视图与单指路径都恢复正常，不把用户的动作静默吞掉。
     */
    public interface OnThreeFingerSwipeListener {
        /**
         * @param dx 三指中心点相对按下点的横向位移（像素，可负）
         * @return 是否认领本笔手势（认领后本容器吞掉后续事件）
         */
        boolean onThreeFingerSwipe(int dx);
    }

    /** 竖直识别阈值：与边缘滑同值同口径，防手抖。 */
    private static final int VERTICAL_SWIPE_DP = 48;

    /** 测速器的输出单位：{@code computeCurrentVelocity(1000)} = 每秒像素。 */
    private static final int VELOCITY_UNITS_PER_SECOND = 1000;

    private int mode = LauncherMode.MODE_WALLPAPER;
    private EdgeSwipeDetector edgeDetector;
    /** 位移 + 淡入动效：跟手拖动与松手吸附共用它，本类不再自己 scrollTo。 */
    private final ModeSlideMotion slideMotion = new ModeSlideMotion(this, MODE_COUNT);
    /** 滑切出口：抬手时把方向交给宿主（宿主落盘后回调 {@link #setMode}）。 */
    private OnSwipeListener swipeListener;
    /** 竖直手势出口；null 表示不启用。 */
    private OnVerticalSwipeListener verticalListener;
    /** 三指横滑出口；null 表示不启用。 */
    private OnThreeFingerSwipeListener threeFingerListener;
    private final ThreeFingerTracker threeFinger = new ThreeFingerTracker();
    /** 本笔手势的竖直出口是否已认领：认领后不重复触发。 */
    private boolean verticalClaimed;
    /** 过渡期保持可见的旧页下标；-1 表示不在过渡中。 */
    private int transitionPage = -1;
    /** 是否已经按最终尺寸摆过位；首帧之前一律直接到位，不播动画。 */
    private boolean laidOut;
    /** 本笔手势是否已成为模式拖动（已跟手）。 */
    private boolean modeDragging;

    /** 点击有效位移：手指移出系统 touch slop 就算滑动，不再算点击。 */
    private final int tapSlopPx;
    /** 竖直识别阈值（像素）：越过后才问出口要不要认领。 */
    private final int verticalSwipePx;
    private final TapTracker tap;

    private float downX;
    private float downY;
    /** 本笔手势的方向锁定结果，见 {@link SwipeAxisLock}。 */
    private int axis = SwipeAxisLock.AXIS_UNDECIDED;
    /**
     * 本笔手势的测速器；只在按下时创建、抬手时回收。
     *
     * <p>常驻一个会被 {@code recycle()} 之后误用，每次按下重建是平台文档给的标准用法。</p>
     */
    private VelocityTracker velocity;
    /** 已喂给测速器的那一次派发的指纹（对象 / 事件时间 / 动作），用来丢弃重复喂入。 */
    private MotionEvent fedEvent;
    private long fedTime;
    private int fedAction;

    public ModeSwipeContainer(Context context) {
        this(context, null);
    }

    public ModeSwipeContainer(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ModeSwipeContainer(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        tapSlopPx = ViewConfiguration.get(context).getScaledTouchSlop();
        tap = new TapTracker(this, tapSlopPx);
        verticalSwipePx = Math.round(VERTICAL_SWIPE_DP
                * getResources().getDisplayMetrics().density);
        slideMotion.setOnSettledListener(this::finishTransition);
        // 惯性的落点由 ModeSlideMotion 从速度算出来，宿主此刻还不知道模式变了：
        // 这里做「落盘 + setMode」，与手势翻页走同一个出口，触摸只有一条落盘路径。
        slideMotion.setOnFlingLandingListener(landed -> {
            int direction = landed > mode
                    ? EdgeSwipeDetector.DIRECTION_LEFT : EdgeSwipeDetector.DIRECTION_RIGHT;
            if (swipeListener != null) {
                swipeListener.onSwipe(direction);
            } else {
                setMode(landed);
            }
        });
    }

    /** 挂边缘滑动检测器；传 null 表示不启用。 */
    public void setEdgeSwipeDetector(EdgeSwipeDetector edge) {
        this.edgeDetector = edge;
    }

    /** 挂竖直手势出口；传 null 表示不启用（默认）。上下两个方向都会被交上来。 */
    public void setOnVerticalSwipeListener(OnVerticalSwipeListener listener) {
        this.verticalListener = listener;
    }

    /** 挂三指横滑出口；传 null 表示不启用（默认）。 */
    public void setOnThreeFingerSwipeListener(OnThreeFingerSwipeListener listener) {
        this.threeFingerListener = listener;
    }

    /** 挂滑切出口：方向在抬手时判定，宿主据此落盘并切模式。 */
    public void setOnSwipeListener(OnSwipeListener listener) {
        this.swipeListener = listener;
    }

    public int getMode() {
        return mode;
    }

    /**
     * 切到指定模式：当前页可见并吸附到视口，其余页收起。
     * 首帧布局前调用只记状态，滚动位置由 {@link #onLayout} 补齐。
     */
    public void setMode(int newMode) {
        int previous = mode;
        mode = LauncherMode.clamp(newMode);
        if (mode != previous) {
            transitionPage = previous;      // 过渡期旧页继续画，否则中间帧是空白
        }
        applyVisibility();
        settleMode();
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        applyVisibility();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        // 原来子页一律 `child.layout(pageLeft, 0, …)`，把 padding 整个忽略掉——
        // 于是安全模式提示条出现时，宿主给本容器设的上内边距一点效果都没有，
        // 现在把上内边距让给子页，提示条自己占顶部那一条。
        int padTop = getPaddingTop();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == View.GONE) {
                continue;
            }
            int pageLeft = i * width;
            child.layout(pageLeft, padTop, pageLeft + width, height);
        }
        if (!laidOut || transitionPage < 0) {
            // 首帧补齐位置；后续布局变化（换分辨率）也直接到位，布局不是用户操作，不该有过渡
            laidOut = true;
            slideMotion.jumpTo(mode);
            finishTransition();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        tap.cancel();                       // 视图摘掉了：长按计时不能留在消息队列里
        slideMotion.cancel();               // 动画器不能攥着已销毁的视图
        releaseVelocity();                  // 测速器是 native 缓冲，视图没了必须还回去
        super.onDetachedFromWindow();
    }

    /**
     * 的当前位置落成滚动位置。
     *
     * <p><b>为什么必须重写</b>：{@code View#computeScroll()} 默认是空实现，只在
     * {@code View#updateDisplayListIfDirty} 里被调一次；不重写就没人从 {@code OverScroller}
     * 取位置，惯性会停在被 {@code flingTo} 唤起的那一帧。
     *
     * <p><b>父类必须调</b>：{@link FrameLayout} 自己不实现 {@code computeScroll}，
     * 但子视图有可能实现（例如磁贴行里的滚动容器）；沿父链走一遍是 framework
     * 对「父容器转调子容器」的既定约定，漏掉会让那些子视图的滚动一起停。
     */
    @Override
    public void computeScroll() {
        super.computeScroll();
        if (slideMotion.computeScroll()) {
            postInvalidateOnAnimation();    // 还有惯性：排下一帧，直到减速停住
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return feedDetectors(event);
    }

    /**
     * 模式区的触摸出口：检测器认领、或子视图没人消费的事件都由这里接管。
     *
     * <p>DOWN 恒返回 true——这是后续 MOVE 还能回到本容器的前提（见类注释）。
     * 点击与长按的判定也在这里，父容器不再参与空白处的触摸。</p>
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (feedDetectors(event)) {
            tap.cancel();                   // 手势成立：本轮点击与长按一并作废
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tap.begin(event.getX(), event.getY());
                break;
            case MotionEvent.ACTION_MOVE:
                tap.move(event.getX(), event.getY(), event.getPointerCount());
                break;
            case MotionEvent.ACTION_UP:
                tap.up();
                break;
            default:
                tap.cancel();               // 被父层打断 / 多指：不算点击
                break;
        }
        return true;
    }

    /**
     * 喂一次事件，返回本容器是否要吞掉它（吞掉则子视图收到 CANCEL）。
     *
     * <p>DOWN 时重置方向锁并记下起点——起点必须在这里记，不能等到
     * {@link TapTracker#begin}：磁贴自己消费 DOWN 时走不到 onTouchEvent，
     * 那时若没有起点，MOVE 算出来的位移是拿上一笔手势的坐标减出来的。
     *
     * <p>MOVE 时先锁方向：锁成竖直（子视图滚动）就整笔不再参与切模式，
     * 由子视图 / 上层照常处理；锁成横向且从屏幕边缘起手，才开始跟手。
     *
     * <ul>
     *   <li><b>两指</b>：只是不再算单指点击（{@link TapTracker} 内部作废），横滑跟手与竖直出口
     *       都不受影响——双指没有专门分支，也没把单指手势一起废掉；</li>
     *   <li><b>三指</b>：交给 {@link OnThreeFingerSwipeListener}，出口认领后整笔只走三指出口
     *       （三指即接管，本工程多一道出口确认：
     *       出口返 false 时不认领，事件照旧放行）。</li>
     * </ul>
     */
    private boolean feedDetectors(MotionEvent event) {
        int action = event.getActionMasked();
        trackVelocity(event);
        if (action == MotionEvent.ACTION_DOWN) {
            axis = SwipeAxisLock.AXIS_UNDECIDED;
            modeDragging = false;
            verticalClaimed = false;
            downX = event.getX();
            downY = event.getY();
            threeFinger.reset(Math.round(downX));
            return false;
        }
        // 三指一旦接管就整笔归它：MOVE 继续量位移，抬手收尾，一律吞事件
        if (threeFinger.isClaimed()) {
            if (action != MotionEvent.ACTION_MOVE) {
                releaseThreeFinger();
                return true;
            }
            // 滑够阈值那一帧问出口；它说不要就当场放行，不能因为是「已接管」继续吞。
            // 这里不调 releaseThreeFinger()：那会 end() 掉「本笔已拒绝」的标记，
            // 下一次 MOVE 又去问出口，toast 会被刷成一片。
            if (!threeFinger.track(event, threeFingerListener) && threeFinger.isDeclined()) {
                requestDisallowInterceptTouchEvent(false);
                return false;
            }
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_MOVE) {
            // track 的返回值就是出口的认领结果：false 表示「够三指但出口不要」，
            // 这时事件必须继续往下走（复审 P1：之前这里恒 claim，与接口语义相反）
            if (threeFinger.track(event, threeFingerListener)) {
                return claimThreeFinger();
            }
            if (threeFinger.isDeclined()) {
                return false;               // 出口拒绝：整笔放行，也不再滑成单指翻页
            }
        }
        if (action == MotionEvent.ACTION_MOVE) {
            return trackModeDrag(event);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            verticalClaimed = false;
            return endModeDrag(event);
        }
        return false;
    }

    /** 三指已接管：收回单指位移、作废点击，并把事件流留在本容器。 */
    private boolean claimThreeFinger() {
        tap.cancel();                       // 三指落地：本轮单击 / 长按作废
        if (modeDragging) {
            modeDragging = false;
            slideMotion.settle(mode);       // 收回可能已经跟手的单指位移
        }
        verticalClaimed = false;
        requestDisallowInterceptTouchEvent(true);
        return true;
    }

    /** 三指抬手：清状态并放开拦截，事件流交回系统。 */
    private void releaseThreeFinger() {
        threeFinger.end();
        requestDisallowInterceptTouchEvent(false);
        releaseVelocity();                  // 三指那条路不补惯性，测速器照旧要还回去
    }

    /** MOVE：横向边缘手势转成跟手位移；竖直交给出口判定，其余一律放行。 */
    private boolean trackModeDrag(MotionEvent event) {
        if (event.getPointerCount() > 1) {
            tap.cancel();                   // 两指起就不再算单指点击，但横滑跟手照旧
        }
        float dx = event.getX() - downX;
        float dy = event.getY() - downY;
        axis = SwipeAxisLock.resolve(axis, Math.round(dx), Math.round(dy), tapSlopPx);
        if (axis == SwipeAxisLock.AXIS_VERTICAL) {
            return trackVerticalGesture(dy);    // 竖直手势：交给出口，认领才吞事件
        }
        if (!modeDragging && isEdgeStart() && axis == SwipeAxisLock.AXIS_HORIZONTAL) {
            modeDragging = true;
            requestDisallowInterceptTouchEvent(true);
        }
        if (!modeDragging) {
            return false;
        }
        slideMotion.follow(-dx);            // 手指左移 → 下一页进场
        return true;
    }

    /**
     * 竖直手势：越阈值就把起点与位移交给出口；出口认领才吞事件。
     *
     * 容器不再自己拦下拉——「往下滑这次该做什么」归 {@link VerticalGestureRouter}，
     * 容器只认坐标。这条判据放在这里，是为了让出口将来改判时容器不必跟着改。
     *
     * <p>只在越阈值那一帧调用出口一次，之后由 {@code verticalClaimed} 记住；
     * 出口返回 false 时一律放行，不做拦截。
     */
    private boolean trackVerticalGesture(float dy) {
        if (verticalClaimed || verticalListener == null) {
            return verticalClaimed;
        }
        if (!TouchGestureRules.allowsPullDown() && dy >= 0) {
            return false;                   // 规范关闭下拉时整条不认（当前恒为开）
        }
        if (Math.abs(dy) < verticalSwipePx) {
            return false;
        }
        if (!verticalListener.onVerticalSwipe(downX, downY, dy)) {
            return false;                   // 不认领：原样放行给子视图
        }
        verticalClaimed = true;
        tap.cancel();                       // 手势成立：本轮点击 / 长按作废
        return true;                        // 认领：后续 MOVE / UP 归本容器
    }

    /**
     * UP / CANCEL：位移越过 {@link TouchGestureRules#PAGE_SWIPE_MIN_PX} 交宿主切模式；
     *
     * <p><b>为什么位移判据仍在前面</b>：拖过半屏是用户明确表达的翻页意图，
     * 它要的结果与惯性相同但过程不同（那条路要经过宿主落盘）。
     * 把惯性放在它后面，等于「明确拖过去的照旧、只甩一下的也认得出来」，
     * 两条判据各管一段，不会互相改写对方的结论。
     */
    private boolean endModeDrag(MotionEvent event) {
        if (!modeDragging) {
            releaseVelocity();
            return false;
        }
        modeDragging = false;
        requestDisallowInterceptTouchEvent(false);
        // 被系统打断（来电 / 父容器抢事件）不算甩：手指是被拿走的，末速度没有语义。
        // 取消那一笔只需把测速器还回去，落点仍是原页。
        int velocityPxPerS = event.getActionMasked() == MotionEvent.ACTION_CANCEL
                ? 0 : endVelocityPxPerS();
        releaseVelocity();                  // 取消分支不走 endVelocityPxPerS，这里统一收尾
        int direction = directionOf(event);
        if (direction != EdgeSwipeDetector.DIRECTION_NONE) {
            if (swipeListener != null) {
                swipeListener.onSwipe(direction);   // 宿主落盘后回调 setMode，再走同一个 settle
                return true;
            }
            slideMotion.settle(mode + stepOf(direction));
            return true;
        }
        int landing = FlingKinematics.landingPage(velocityPxPerS, mode, MODE_COUNT);
        if (landing != mode) {
            // 甩到的那一页在这一帧还是 INVISIBLE，惯性期间要让它参与绘制，否则滑过去是空白
            applyVisibilityFor(landing);
            slideMotion.flingTo(velocityPxPerS, landing);
            return true;
        }
        slideMotion.settle(mode);           // 没滑够也没甩够：吸附回原页，一页都不动
        return true;
    }

    /**
     * 把这一帧喂给测速器。
     *
     * <p><b>同一个事件会被送进来两次</b>：{@link #onInterceptTouchEvent} 与
     * {@link #onTouchEvent} 都走 {@link #feedDetectors}，而 framework 对同一笔事件
     * 是<b>同一个对象</b>顺着两条入口各派发一次。重复喂不会改变速度方向，但会让
     * 「最近几毫秒」的权重被同一帧放大，快甩与慢推的界限因此漂；按下那一帧更会白建
     * 一次测速器再扔掉。所以这里按「对象 + 事件时间 + 动作」三元组去重——
     * 三者全同只可能是同一次派发，真正的新事件至少事件时间会变。
     *
     * <p><b>只在按下时创建</b>：{@code VelocityTracker} 是一个小的循环缓冲，常驻一个实例
     * 等于每帧都在给一个「本笔手势压根没用上」的对象喂数据。平台文档给的标准用法就是
     * 「DOWN 建、UP 回收」，这里照做。
     *
     * <p>三指 / 多指期间照喂：{@code getXVelocity()} 取的是主指针（index 0），
     * 多指时主指针仍是用户真正在划的那一根。
     */
    private void trackVelocity(MotionEvent event) {
        if (event == fedEvent && event.getEventTime() == fedTime
                && event.getActionMasked() == fedAction) {
            return;                         // 同一次派发的第二个入口
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            releaseVelocity();              // 上一笔没收到 UP：就地还回去
            velocity = VelocityTracker.obtain();
        }
        fedEvent = event;
        fedTime = event.getEventTime();
        fedAction = event.getActionMasked();
        if (velocity != null) {
            velocity.addMovement(event);
        }
    }

    /**
     * 取这次抬手在<b>进度方向</b>上的末速度（像素 / 秒），并回收测速器。
     *
     * <p><b>为什么取反</b>：手指左移（{@code dx} 为负）等于「进度前进」，
     * 而测速器给的是手指自己的速度。{@link FlingKinematics} 收的是进度方向速度，
     * 符号在这里翻一次，容器之外的其它代码就不再需要各自记一遍方向约定。</p>
     *
     * <p>取不到（没有 DOWN / 已回收）时返回 0：等于「这次不甩」，落点留在原页。</p>
     */
    private int endVelocityPxPerS() {
        VelocityTracker tracker = velocity;
        if (tracker == null) {
            return 0;
        }
        tracker.computeCurrentVelocity(VELOCITY_UNITS_PER_SECOND);
        int progressVelocity = -Math.round(tracker.getXVelocity());
        releaseVelocity();
        return progressVelocity;
    }

    /** 回收测速器并清掉去重指纹；重复调用安全。 */
    private void releaseVelocity() {
        VelocityTracker tracker = velocity;
        velocity = null;
        fedEvent = null;                    // 下一笔手势的按下可能复用到同一个对象
        if (tracker != null) {
            tracker.recycle();
        }
    }

    /**
     * 抬手位移 → 方向。
     *
     * <p>阈值与横纵占比全部复用 {@link TouchGestureRules#PAGE_SWIPE_MIN_PX} 与
     * {@link EdgeSwipeDetector#directionOf}，不在这里另写一份——三处各写一份阈值，
     * 迟早出现「手势跟手能拖、抬手却不翻页」。
     */
    private int directionOf(MotionEvent event) {
        if (edgeDetector == null || event.getActionMasked() != MotionEvent.ACTION_UP) {
            return EdgeSwipeDetector.DIRECTION_NONE;
        }
        return edgeDetector.directionOf(Math.round(event.getX() - downX),
                Math.round(event.getY() - downY));
    }

    /** 方向 → 页下标增量：左滑去下一页，右滑回上一页。 */
    private static int stepOf(int direction) {
        return direction == EdgeSwipeDetector.DIRECTION_LEFT ? 1 : -1;
    }

    /** 本笔手势是否从屏幕左右边缘起手：只有边缘才参与切模式，中间留给磁贴。 */
    private boolean isEdgeStart() {
        if (edgeDetector == null) {
            return false;
        }
        int x = Math.round(downX);
        return edgeDetector.isFromLeftEdge(x) || edgeDetector.isFromRightEdge(x, getWidth());
    }

    // ---------------- 定位 ----------------

    /** 吸附到当前模式页：已布局就走动画，首帧之前直接到位。 */
    private void settleMode() {
        if (laidOut) {
            slideMotion.settle(mode);
        } else {
            slideMotion.jumpTo(mode);
        }
        if (transitionPage >= 0 && !MotionGate.canAnimate()) {
            finishTransition();             // 降级：立即收口，旧页马上收起
        }
    }

    /** 过渡结束：旧页重新收起，只剩当前页参与绘制与焦点。 */
    private void finishTransition() {
        if (transitionPage < 0) {
            return;
        }
        transitionPage = -1;
        applyVisibility();
    }

    private void applyVisibility() {
        for (int i = 0; i < getChildCount(); i++) {
            boolean shown = i == mode || i == transitionPage;
            getChildAt(i).setVisibility(shown ? View.VISIBLE : View.INVISIBLE);
        }
    }

    /**
     *
     * <p><b>为什么需要这一步</b>：非当前页平时是 {@link View#INVISIBLE}——不绘制、不进焦点搜索，
     * 老车机上不做无用渲染。惯性滑动会在几十毫秒里把滚动位置推过一整页，那一页此刻
     * 若还是 INVISIBLE，屏幕上看到的就是一片空白滑过去，然后落点页「啪」一下出现。
     *
     * <p><b>只放到惯性收口为止</b>：沿用过渡期那个字段 {@code transitionPage}，
     * 惯性结束时 {@link #finishTransition()} 会把它重新收起，focus 语义也因此与
     * 位移切换完全一致（惯性期间焦点仍在原页，收口后交给新页）。
     *
     * <p><b>不改 mode</b>：惯性只负责把画面滑过去，模式下标仍由宿主在
     * {@code LauncherManager} 落盘后回调 {@link #setMode} 决定——两条路径落盘时机不同，
     * 提前改 {@code mode} 会让「甩过去但没落盘」这种状态存在一瞬。
     *
     * @param target 落点页下标
     */
    private void applyVisibilityFor(int target) {
        if (target < 0 || target >= getChildCount() || target == mode) {
            return;
        }
        transitionPage = target;
        applyVisibility();
    }
}