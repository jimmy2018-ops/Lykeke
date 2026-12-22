package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.ui.TextSizes;

/**
 *
 * <p><b>画什么</b>：一张侧视车厢剖面——车顶 / 车身 / 车窗 / 四个座位，
 * 每个座位上方一个出风口；座位开空调时，出风口到座位之间有一串光点沿路径流动。
 * <b>全部 {@link Canvas} 自绘，零图片素材</b>（本工程的红线）。
 *
 * <p><b>状态驱动</b>：哪个座位开空调、风量多大，决定「哪几条流在动、动多快、多亮」。
 * 这些判定全在 {@link CabinFlow}（纯逻辑、可单测），本类只负责：
 * 读 {@link CabinFlow#advance} 的结论 → 该画就画 → 排下一帧。
 *
 * <p><b>性能（与桌宠同一口径）</b>：
 * <ul>
 *   <li>帧率上限 ≤20fps：只按 {@link CabinFlow#FRAME_INTERVAL_MS} 排帧；</li>
 *   <li><b>静止零重绘</b>：没有任何座位在吹时，{@code advance} 返回 false，
 *       本类<b>一帧都不排</b>；</li>
 *   <li>视图摘掉（{@code onDetachedFromWindow}）立刻停表；</li>
 *   <li>{@code draw} 里一个对象都不 new：{@link Paint} / {@link Path} / 粒子数组全在
 *       构造时备好，分辨率变化时才重建路径。</li>
 * </ul>
 *
 * <p><b>方向键可达</b>：本视图可获焦；左右键换座位、上下键调该座位风量、
 * 确认键开关该座位的空调。焦点在哪个座位上由本类自己圈出来（自绘焦点框），
 * 不依赖系统 focus 背景——车厢是一整块自绘图，系统的选择器画不出来。
 *
 * <ul>
 *       出去」，可短按 DOWN 仍被本视图吞着调风量——用户得先按好几下左走到端、再
 *       按一下才出得去，实报就是「连按好几次才走得出去」。现在风量已是 0 时按
 *       DOWN 直接还键，{@code LauncherActivity.onKeyDown} 的 {@code super} 让系统
 *       做一次焦点导航，几何上一按就落到卡片带第一张卡；</li>
 *   <li><b>风量不是 0 时，下键照旧减一档</b>——「上下调风量」这个既有能力一个字
 *       没丢（§11 要求方向键能走完全部功能）。座位本来就关着（风量 0）时<b>一按
 *       就出去</b>；正在吹的座位减到 0 档（该座位随之关掉）后再按一次就出块；</li>
 *   <li><b>为什么不把下键整个让给「出去」</b>：系统只在 {@code ACTION_DOWN} 上做
 *       焦点导航（{@code ViewRootImpl.performFocusNavigation}）。而下键只要还吞着，
 *       焦点就离不开这块；「按住下键调风量」也走不通——真按住时第一拍同样是
 *       {@code repeatCount == 0}，那时还键就轮不到长按，不还键就还是出不去。
 *       所以按「减到 0 再按一下就出块」来分，两头都顾上。触摸路径一字未改。</li>
 * </ul>
 *
 * <p><b>为什么上键仍然调风量</b>：UP 是最前面的边界，系统焦点导航在它这里本来
 * 就没有候选（车厢块顶之上没有可聚焦控件），还键也走不出去；与其把 UP 也还出去
 * 白白丢掉一个可用键位，不如留在既有的「调风量」语义上。
 *
 * <b>只做了方向键、一行触摸处理都没有</b>——用户实报「点了没反应」。现在两条路都通：
 * <ul>
 *   <li><b>点某个座位</b>（含座位下方那行「风量 N / 关」）：切换该座位的空调，
 *       与方向键的确认键完全同一个出口（{@link #toggleSeat}）；</li>
 *   <li><b>点车厢图的其它任何地方</b>：回调 {@link SeatListener#onPanelRequested()}，
 *       由宿主打开空调面板——「点了车厢没反应」因此不会再有。</li>
 * </ul>
 * 命中判定在 {@link #seatAt}，按归一化坐标算，与绘制用同一份 {@link CabinGeometry}，
 * 三档屏下「看到哪就点到哪」。
 *
 * <p><b>减少动画</b>：{@link MotionGate#canAnimate()} 为 false 时彻底静止
 * （不排帧，但把当前一帧画出来，用户仍看得见「哪几个座位在吹」）。
 */
public class CabinFlowView extends View {

    /** 一个座位最多几颗粒子（与 {@link CabinFlow} 的最大档一致，留一点余量）。 */
    private static final int MAX_PARTICLES = 12;

    /** 焦点座位（自绘焦点框用）。 */
    private int focusedSeat = CabinGeometry.SEAT_DRIVER;

    /** 座位被选中时的回调（父容器用它同步风量条等外部控件）。 */
    public interface SeatListener {
        /** 焦点座位变了。 */
        void onSeatFocused(int seat);

        /** 某座位开关被切换。 */
        void onSeatToggled(int seat, boolean active, int fan);

        /**
         *
         * <p>为什么不用「点空白就什么都不做」：用户点这张图的本意就是调空调，
         * 空一个像素都不响应等于功能缺失。宿主（{@code CabinFlowBlock}）据此调
         * 既有的 {@code HvacPanelManager}。
         */
        void onPanelRequested();
    }

    private final CabinFlow flow = new CabinFlow();
    private SeatListener seatListener;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint seatPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bodyPath = new Path();
    private final Path glassPath = new Path();
    private final Path accentPath = new Path();
    private final Paint wheelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float frontWheelX;
    private float rearWheelX;
    private float wheelCy;
    private float wheelR;

    /** 每帧复用的粒子位置缓冲（draw 里不 new）。 */
    private final float[] particles = new float[MAX_PARTICLES];

    /** 座位圆角矩形的复用边界框（draw 里不 new）。 */
    private final RectF seatRect = new RectF();

    /**
     *
     * <p>绘制与命中判定<b>都</b>用它，不再用整个视图：这块视图在车辆模式里只有
     * 约 1240×120 px（宽高比 10.3:1），铺满整块就把车厢压成一条横杠，
     * 座位标注的字也被底边切掉——用户报的「穿模」就是它。算法在 {@link CabinViewport}。
     */
    private final float[] box = new float[]{0f, 0f, 0f, 0f};

    /** 是否接着排帧（视图在窗上且宿主没停用）。 */
    private boolean running;

    /** 日夜档：{@link DayNightHelper#MODE_DAY} / {@link DayNightHelper#MODE_NIGHT}。 */
    private int dayNightMode = DayNightHelper.MODE_DAY;

    /** 下一帧的投递体（构造时建一次，反复复用）。 */
    private final Runnable nextFrame = new Runnable() {
        @Override
        public void run() {
            if (running) {
                invalidate();
            }
        }
    };

    public CabinFlowView(Context context) {
        super(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        // 内容框先算一次：构造期还不知道最终尺寸，但绘制与命中判定都不能拿到全 0 的框
        updateBox();
        initPaints();
    }

    /**
     * 日夜档切换：重取色并重画一次。
     *
     * @param mode {@code DayNightHelper} 的整数档
     */
    public void setDayNightMode(int mode) {
        this.dayNightMode = mode;
        initPaints();
        invalidate();
    }

    /** 挂座位事件回调。 */
    public void setSeatListener(SeatListener listener) {
        this.seatListener = listener;
    }

    /** 当前焦点座位。 */
    public int focusedSeat() {
        return focusedSeat;
    }

    /** 该座位是否在吹。 */
    public boolean isSeatActive(int seat) {
        return flow.isSeatActive(seat);
    }

    /** 该座位风量。 */
    public int fanOf(int seat) {
        return flow.fanOf(seat);
    }

    /** 当前是否在流动（供宿主与单测核对「静止零重绘」）。 */
    public boolean isFlowing() {
        return flow.isFlowing();
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        // 摘掉就停表：不再排任何帧（静止零重绘的硬保证）
        running = false;
        removeCallbacks(nextFrame);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        running = visibility == VISIBLE && isAttachedToWindow();
        if (running) {
            invalidate();
        } else {
            removeCallbacks(nextFrame);
        }
    }

    // ---------------- 方向键 ----------------

    /**
     * 一个方向键按下在本视图里的「去向」——纯函数，便于单测（同 {@code AlertBandKeyRoute} 口径）。
     *
     * <p>把「按什么键、焦点在第几个座位、这个座位当前几档风」翻译成一个动作枚举，
     * {@link #onKeyDown} 只负责把枚举落到副作用上。这样键路由本身可以在纯 JVM 里
     * 逐条断言，不用 new 出一个带 Canvas 的 View。
     *
     * @param keyCode  键码
     * @param seat     当前焦点座位（0 起）
     * @param seatCount 座位总数
     * @param fan      当前焦点座位此刻的风量档（0~7；0 视为没开空调）
     */
    static int keyAction(int keyCode, int seat, int seatCount, int fan) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            // 左右到端还吞着不放的话，焦点就再也离不开这块。
            return seat > 0 ? KEY_ACTION_FOCUS_LEFT : KEY_ACTION_PASS;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return seat < seatCount - 1 ? KEY_ACTION_FOCUS_RIGHT : KEY_ACTION_PASS;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return KEY_ACTION_FAN_UP;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            // 风量还不是 0 时，下键照旧减一档——「上下调风量」这个既有能力一个字没丢。
            //
            // 为什么这样分：本视图是进车辆模式的初始焦点，而系统只在 ACTION_DOWN 上
            // 做焦点导航（ViewRootImpl.performFocusNavigation）。下键只要还吞着，焦点
            // 得去」）。而「按住下键调风量」走不通——真按住时第一拍也是
            // repeatCount == 0，那时还键就轮不到长按，不还键就还是出不去。
            // 「减到 0 再按一下就出去」两头都顾上：从 1 档按到 0 档（该座位随之关掉）
            // 再按一次就出块；座位本来就关着（风量 0）时<b>一按就出去</b>。
            return fan > 0 ? KEY_ACTION_FAN_DOWN : KEY_ACTION_PASS;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            return KEY_ACTION_TOGGLE_SEAT;
        }
        return KEY_ACTION_PASS;
    }

    /** {@link #keyAction} 的结论：本拍不接管，按键还出去（交回系统焦点导航 / 上层路由）。 */
    static final int KEY_ACTION_PASS = 0;
    /** 焦点换到左边一个座位。 */
    static final int KEY_ACTION_FOCUS_LEFT = 1;
    /** 焦点换到右边一个座位。 */
    static final int KEY_ACTION_FOCUS_RIGHT = 2;
    /** 当前座位风量加一档。 */
    static final int KEY_ACTION_FAN_UP = 3;
    /** 当前座位风量减一档。 */
    static final int KEY_ACTION_FAN_DOWN = 4;
    /** 开关当前座位空调。 */
    static final int KEY_ACTION_TOGGLE_SEAT = 5;

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event == null) {
            return super.onKeyDown(keyCode, event);
        }
        int action = keyAction(keyCode, focusedSeat, CabinGeometry.SEAT_COUNT,
                flow.fanOf(focusedSeat));
        if (action == KEY_ACTION_FOCUS_LEFT) {
            return moveFocus(-1) || super.onKeyDown(keyCode, event);
        }
        if (action == KEY_ACTION_FOCUS_RIGHT) {
            return moveFocus(1) || super.onKeyDown(keyCode, event);
        }
        if (action == KEY_ACTION_FAN_UP) {
            stepFan(1);
            return true;
        }
        if (action == KEY_ACTION_FAN_DOWN) {
            stepFan(-1);
            return true;
        }
        if (action == KEY_ACTION_TOGGLE_SEAT) {
            toggleSeat(focusedSeat);
            return true;
        }
        // Activity 的 super → 系统焦点导航按几何把焦点送到下面那排卡片
        // （实测：卡带首张卡 y=518，车厢块底 y=370，一按就到）。
        return super.onKeyDown(keyCode, event);
    }

    /** 换焦点座位；方向键不会转圈（到端就停），与其它页的焦点链一致。 */
    private boolean moveFocus(int step) {
        int next = focusedSeat + step;
        if (next < 0 || next >= CabinGeometry.SEAT_COUNT) {
            return false;                       // 到端：没换座位，按键要还出去
        }
        focusedSeat = next;
        if (seatListener != null) {
            seatListener.onSeatFocused(focusedSeat);
        }
        invalidate();
        return true;
    }


    /**
     * 触摸：点到座位就切该座位，点到别处就请求打开空调面板。
     *
     * <p><b>为什么在按下（DOWN）就生效而不是抬起</b>：这整块是不可滚动的自绘区，
     * 没有「先按后滑」的语义要区分；按下即响应在车机上手感更直接，也少一次
     * 「按住不放算不算点击」的判定。抬起 / 取消只做收尾，不再触发第二次。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null) {
            return super.onTouchEvent(event);
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // 触摸进入：先把焦点接过来，否则旋钮用户离开后焦点框停在别处，
            // 「我点的这个座位」与「焦点圈的那个座位」会对不上。
            requestFocus();
            handleTap(event.getX(), event.getY());
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            return true;                       // 已在 DOWN 处理过，这里只吞掉，不再触发
        }
        return true;
    }

    /**
     * 一次点击的落地：命中座位 → 切该座位；否则 → 请求开面板。
     *
     * @param x 触摸点 x（本视图坐标）
     * @param y 触摸点 y
     */
    private void handleTap(float x, float y) {
        int seat = seatAt(x, y);
        if (seat >= 0) {
            focusedSeat = seat;
            if (seatListener != null) {
                seatListener.onSeatFocused(seat);
            }
            toggleSeat(seat);
            return;
        }
        if (seatListener != null) {
            seatListener.onPanelRequested();
        }
    }

    /**
     * 触摸点落在哪个座位上；不在任何座位上返回 -1。
     *
     * <p>几何本身在 {@link CabinFlowHit}（纯函数、可在 JVM 单测里逐点断言），
     * 本方法只把<b>内容框</b>的尺寸喂进去——不是整个视图的。两者在图被拉伸的地方会差很多，
     * 用视图尺寸判断会出现「看到座位在左边、点到的是右边」。
     *
     * @param x 触摸点 x（本视图坐标）
     * @param y 触摸点 y
     * @return 座位编号；未命中返回 -1
     */
    public int seatAt(float x, float y) {
        if (box[CabinViewport.WIDTH] <= 0f || box[CabinViewport.HEIGHT] <= 0f) {
            updateBox();
        }
        // 先平移到内容框原点，再按框尺寸归一化：框外的点因此必然落到 [0,1] 之外
        float localX = x - box[CabinViewport.LEFT];
        float localY = y - box[CabinViewport.TOP];
        return CabinFlowHit.seatAt(localX, localY,
                Math.round(box[CabinViewport.WIDTH]), Math.round(box[CabinViewport.HEIGHT]));
    }

    /** 重算内容框并同步车厢路径（尺寸变化时调一次；绘制里不调用）。 */
    private void updateBox() {
        float[] computed = CabinViewport.contentBox(getWidth(), getHeight());
        System.arraycopy(computed, 0, box, 0, 4);
        rebuildBody();
    }

    /** 调当前座位的风量；0 → 1 时自动打开该座位。 */
    private void stepFan(int step) {
        int current = flow.fanOf(focusedSeat);
        int next = current + step;
        if (next < 0) {
            next = 0;
        }
        if (next > 7) {
            next = 7;
        }
        boolean active = next > 0;
        flow.setSeatActive(focusedSeat, active);
        flow.setSeatFan(focusedSeat, next);
        notifyToggle(focusedSeat, active, next);
        invalidate();
    }

    /** 开关当前座位空调（关掉时风量保留，下次开还是那一档）。 */
    private void toggleSeat(int seat) {
        boolean active = !flow.isSeatActive(seat);
        flow.setSeatActive(seat, active);
        if (active && flow.fanOf(seat) == 0) {
            flow.setSeatFan(seat, 3);        // 出厂默认 3 档，与空调面板一致
        }
        notifyToggle(seat, active, flow.fanOf(seat));
        invalidate();
    }

    private void notifyToggle(int seat, boolean active, int fan) {
        if (seatListener != null) {
            seatListener.onSeatToggled(seat, active, fan);
        }
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateBox();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = SystemClock.uptimeMillis();
        // 只有 advance 说「这一帧该画」时才推进相位；静止时它恒返回 false，本帧不排下一帧。
        boolean animating = running && MotionGate.canAnimate();
        if (animating) {
            flow.advance(now);
        }
        if (box[CabinViewport.WIDTH] <= 0f) {
            updateBox();
        }
        // 全部绘制平移到内容框原点：车厢始终以「保持比例」的框为准，不被视图拉伸
        canvas.save();
        canvas.translate(box[CabinViewport.LEFT], box[CabinViewport.TOP]);
        paintCabin(canvas);
        paintSeats(canvas);
        paintFlow(canvas);
        paintFocus(canvas);
        canvas.restore();
        scheduleNext(now, animating);
    }

    /** 排下一帧：不流 / 不 running / 减少动画 → 一帧都不排（这就是静止零重绘）。 */
    private void scheduleNext(long now, boolean animating) {
        if (!animating || !flow.isFlowing()) {
            return;
        }
        postInvalidateDelayed(CabinFlow.FRAME_INTERVAL_MS);
    }

    /** 内容框宽（px）：所有横向几何都以它为基准，不用视图宽。 */
    private int boxWidth() {
        return Math.round(box[CabinViewport.WIDTH]);
    }

    /** 内容框高（px）。 */
    private int boxHeight() {
        return Math.round(box[CabinViewport.HEIGHT]);
    }

    /** 画车厢轮廓：车顶弧线 + 车底 + 前后风挡 + 车窗。 */
    private void paintCabin(Canvas canvas) {
        canvas.drawPath(bodyPath, bodyPaint);
        canvas.drawPath(bodyPath, strokePaint);
        int w = boxWidth();
        int h = boxHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        canvas.drawPath(glassPath, glassPaint);
        canvas.drawPath(accentPath, wheelPaint);
        if (wheelR > 0f) {
            canvas.drawCircle(frontWheelX, wheelCy, wheelR, wheelPaint);
            canvas.drawCircle(rearWheelX, wheelCy, wheelR, wheelPaint);
        }
    }

    /** 画四个座位：座垫 + 靠背，活跃座位高亮。 */
    private void paintSeats(Canvas canvas) {
        int w = boxWidth();
        int h = boxHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float halfW = CabinGeometry.seatHalfWidth() * w;
        float seatTop = CabinGeometry.yAt(CabinGeometry.seatY(0), h);
        float cushionH = h * 0.05f;
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            float cx = CabinGeometry.xAt(CabinGeometry.seatX(seat), w);
            boolean active = flow.isSeatActive(seat);
            seatPaint.setColor(seatColor(active));
            seatRect.set(cx - halfW, seatTop, cx + halfW, seatTop + cushionH);
            canvas.drawRoundRect(seatRect, cushionH / 2f, cushionH / 2f, seatPaint);
            // 靠背：座垫右后方一小段，用来指认「这是座椅」而不是一块色板
            seatRect.set(cx + halfW * 0.35f, seatTop - cushionH * 1.2f,
                    cx + halfW, seatTop);
            canvas.drawRoundRect(seatRect, cushionH / 2f, cushionH / 2f, seatPaint);
            paintSeatFan(canvas, seat, cx, seatTop + cushionH);
        }
    }

    /**
     * 座位下方一行「风量 N」；只有该座位开空调时才写数字，否则写「关」。
     *
     * 基线又贴在座位下沿，于是字有一半落在视图底边之外被切掉——乘上内容框的平移之后
     * 这个偏移需要在框内留够空位，因此基线改成按框高比例算。
     */
    private void paintSeatFan(Canvas canvas, int seat, float cx, float baselineY) {
        boolean active = flow.isSeatActive(seat);
        String text = active ? String.valueOf(flow.fanOf(seat))
                : getContext().getString(R.string.cabin_seat_off);
        textPaint.setTextSize(seatTextSize());
        float half = textPaint.measureText(text) / 2f;
        float baseline = seatBaselineY(baselineY);
        canvas.drawText(text, cx - half, baseline, textPaint);
    }

    /**
     * 座位标注的基线：座位下沿再往下一点，但<b>必须留在内容框内</b>。
     *
     * @param cushionBottom 座垫下沿 y（内容框坐标）
     */
    private float seatBaselineY(float cushionBottom) {
        float wanted = cushionBottom + textPaint.getTextSize() * 1.2f;
        float limit = boxHeight() - textPaint.getTextSize() * 0.15f;
        return Math.min(wanted, limit);
    }

    /**
     * 座位标注的字号（px）：设计基准 13sp，按<b>内容框</b>尺寸收放。
     *
     * {@code Paint.setTextSize} 的参数是<b>像素</b>，而 16 这个数值看着像 sp——
     * 在 320dpi 上它只有 8sp，四个「风量 N」小得几乎读不出。
     *
     * 1240×120 时几何均值把字号压到下限，字与座位对不上；现在传内容框尺寸，
     * 字号跟着车厢的真实比例走。
     */
    private float seatTextSize() {
        return TextSizes.fit(getContext(), SEAT_TEXT_SP, boxWidth(), boxHeight());
    }

    /** 座位标注的设计基准字号（sp，在 1280×720 基准屏上就是这个尺寸）。 */
    private static final float SEAT_TEXT_SP = 13f;

    /** 画流动粒子：出风口 → 座位中心的线性插值路径上铺一串光点。 */
    private void paintFlow(Canvas canvas) {
        int w = boxWidth();
        int h = boxHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            int count = flow.positionsOf(seat, particles);
            if (count == 0) {
                continue;
            }
            float vx = CabinGeometry.xAt(CabinGeometry.ventX(seat), w);
            float vy = CabinGeometry.yAt(CabinGeometry.ventY(seat), h);
            float sx = CabinGeometry.xAt(CabinGeometry.seatX(seat), w);
            float sy = CabinGeometry.yAt(CabinGeometry.seatY(seat), h);
            float alpha = CabinFlow.alphaScale(flow.fanOf(seat));
            particlePaint.setAlpha(Math.round(255 * alpha));
            for (int i = 0; i < count; i++) {
                float t = particles[i];
                float px = vx + (sx - vx) * t;
                // 沿路径微微下坠（风从上方出风口吹向座位），让流向看得懂
                float py = vy + (sy - vy) * t + (float) Math.sin(t * Math.PI) * h * 0.02f;
                float radius = Math.max(2.2f, h * 0.015f * (1f - 0.30f * t));
                canvas.drawCircle(px, py, radius, particlePaint);
            }
        }
    }

    /** 自绘焦点框：系统选择器画不到自绘内容上，这里自己圈一下当前座位。 */
    private void paintFocus(Canvas canvas) {
        if (!isFocused()) {
            return;
        }
        int w = boxWidth();
        int h = boxHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = CabinGeometry.xAt(CabinGeometry.seatX(focusedSeat), w);
        float cy = CabinGeometry.yAt(CabinGeometry.seatY(focusedSeat), h);
        float rx = Math.max(14f, h * 0.16f);
        float top = cy - h * 0.14f;
        float bottom = cy + h * 0.16f;
        seatRect.set(cx - rx, top, cx + rx, bottom);
        canvas.drawRoundRect(seatRect, rx * 0.45f, rx * 0.45f, focusPaint);
    }

    // ---------------- 取色与路径（只在构造 / 换档 / 换尺寸时跑） ----------------

    /** 按当前日夜档重取所有画笔颜色。 */
    private void initPaints() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean night = DayNightHelper.isNightMode(dayNightMode);
        float density = context.getResources().getDisplayMetrics().density;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1.2f, density * 1.2f));
        strokePaint.setColor(context.getResources().getColor(
                night ? R.color.sg_text_secondary_night : R.color.sg_text_secondary_day));
        bodyPaint.setStyle(Paint.Style.FILL);
        int bodyColor = context.getResources().getColor(
                night ? R.color.sg_page_bg_night : R.color.sg_page_bg_day);
        bodyPaint.setColor(android.graphics.Color.argb(night ? 0x18 : 0x14,
                android.graphics.Color.red(bodyColor),
                android.graphics.Color.green(bodyColor),
                android.graphics.Color.blue(bodyColor)));
        applyAccentPaints(context, night, density);
    }

    private void applyAccentPaints(Context context, boolean night, float density) {
        glassPaint.setStyle(Paint.Style.FILL);
        glassPaint.setColor(context.getResources().getColor(R.color.sg_climate_cold));
        glassPaint.setAlpha(GLASS_ALPHA);
        particlePaint.setStyle(Paint.Style.FILL);
        particlePaint.setColor(context.getResources().getColor(R.color.sg_climate_cold));
        wheelPaint.setStyle(Paint.Style.STROKE);
        wheelPaint.setStrokeCap(Paint.Cap.ROUND);
        wheelPaint.setStrokeWidth(Math.max(1.4f, density * 1.4f));
        wheelPaint.setColor(context.getResources().getColor(
                night ? R.color.focus_border : R.color.accent_blue_day));
        focusPaint.setStyle(Paint.Style.STROKE);
        focusPaint.setStrokeWidth(Math.max(2f, density * 2f));
        focusPaint.setColor(com.lykeke.launcher.ui.SoftGlassScheme.color(
                context.getResources(), com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_RING,
                night ? 1 : 0));
        int primaryInk = context.getResources().getColor(
                night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day);
        textPaint.setColor(primaryInk);
        textPaint.setTextSize(TextSizes.fit(context, SEAT_TEXT_SP, boxWidth(), boxHeight()));
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        seatBaseColor = primaryInk;
        seatActiveColor = context.getResources().getColor(R.color.sg_climate_cold);
    }

    /** 接入磨砂卡片自适应主字色，确保车厢内座椅标识对比度 ≥4.5:1。 */
    public void setAdaptiveInk(int primaryInk) {
        if (primaryInk == 0) {
            return;
        }
        seatBaseColor = primaryInk;
        strokePaint.setColor(primaryInk);
        textPaint.setColor(primaryInk);
        invalidate();
    }

    /** 车窗玻璃的透明度（1/255 口径）：淡淡的蓝，透出壁纸又不抢粒子。 */
    private static final int GLASS_ALPHA = 48;

    /** 座位底色（未开空调）与强调色（开着）。 */
    private int seatBaseColor;
    private int seatActiveColor;

    /** 座位颜色：开着 = 强调色，关着 = 主文字色。 */
    private int seatColor(boolean active) {
        return active ? seatActiveColor : seatBaseColor;
    }

    /**
     * 车厢路径：只在尺寸变化时重建（draw 里不碰 Path）。
     *
     * 用视图宽高算出来的车厢也是一条横杠——那正是「穿模」的现场。
     * 内容框保持比例，路径因此始终是一辆看得出形状的车。
     */
    private void rebuildBody() {
        bodyPath.reset();
        glassPath.reset();
        accentPath.reset();
        int w = boxWidth();
        int h = boxHeight();
        if (w <= 0 || h <= 0) {
            wheelR = 0f;
            return;
        }
        float left = CabinGeometry.xAt(0.05f, w);
        float right = CabinGeometry.xAt(0.95f, w);
        float bottom = CabinGeometry.yAt(0.86f, h);
        // 领克轿跑侧视轮廓：低趴前杠 + 北极光机盖折线 + 溜背车顶 + 小尾翼
        bodyPath.moveTo(left + w * 0.03f, bottom);
        bodyPath.quadTo(left, h * 0.68f, left + w * 0.02f, h * 0.50f);
        bodyPath.quadTo(CabinGeometry.xAt(0.10f, w), h * 0.36f, CabinGeometry.xAt(0.22f, w), h * 0.34f);
        bodyPath.lineTo(CabinGeometry.xAt(0.35f, w), h * 0.10f);
        bodyPath.quadTo(CabinGeometry.xAt(0.50f, w), h * 0.07f, CabinGeometry.xAt(0.64f, w), h * 0.11f);
        bodyPath.quadTo(CabinGeometry.xAt(0.79f, w), h * 0.24f, CabinGeometry.xAt(0.91f, w), h * 0.34f);
        bodyPath.lineTo(right, h * 0.30f);
        bodyPath.lineTo(right - w * 0.02f, h * 0.52f);
        bodyPath.quadTo(right, h * 0.72f, right - w * 0.04f, bottom);
        bodyPath.close();

        // 侧窗温室透明条
        glassPath.moveTo(CabinGeometry.xAt(0.24f, w), h * 0.35f);
        glassPath.lineTo(CabinGeometry.xAt(0.36f, w), h * 0.15f);
        glassPath.lineTo(CabinGeometry.xAt(0.62f, w), h * 0.15f);
        glassPath.quadTo(CabinGeometry.xAt(0.74f, w), h * 0.22f, CabinGeometry.xAt(0.80f, w), h * 0.35f);
        glassPath.close();

        // 前机盖北极光日行灯折线点缀
        accentPath.moveTo(CabinGeometry.xAt(0.08f, w), h * 0.44f);
        accentPath.lineTo(CabinGeometry.xAt(0.17f, w), h * 0.37f);

        frontWheelX = CabinGeometry.xAt(0.16f, w);
        rearWheelX = CabinGeometry.xAt(0.84f, w);
        wheelCy = bottom;
        wheelR = Math.max(4f, h * 0.11f);
    }
}
