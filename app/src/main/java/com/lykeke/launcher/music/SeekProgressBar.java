package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.ProgressBar;

import com.lykeke.launcher.R;

/**
 * 可拖动的播放进度条（UI 表现层）。
 *
 * <p><b>为什么继承 {@link ProgressBar} 而不是重写一个新控件</b>：本页的视觉
 * {@code ProgressBar} 本来就负责画（{@code progressDrawable} / max / progress 一条不少），
 * 本类只接管「触摸」与「左右键」两件事。
 *
 * <p><b>触控高 ≥44dp</b>：进度条本体只有几 dp 粗，手指很难点中。做法是<b>上下补 padding</b>
 * 把可点区域撑到 44dp，<b>视觉高度一个像素都不改</b>——撑的是控件框，不是那条进度线。
 *
 * <p><b>不可拖时必须彻底安静</b>：{@link #setSeekable(boolean)} 传 false 时
 * ①{@code setFocusable(false)} + {@code setFocusableInTouchMode(false)}（方向键不会停在它身上、
 * 也就不会出现「按左右键没反应但焦点被吃掉」）、②{@code setClickable(false)}、
 * ③{@code onTouchEvent} 返回 false 不消费。三条缺一条都会在无触摸屏车机上表现为
 * 「焦点走到一条按不动的进度条上，方向键从此不通」。
 *
 * <p><b>换算全部外置</b>：本类不做任何毫秒 / 比例运算，一律调 {@link SeekMath}；
 * 拖动态一律问 {@link SeekGestureState}。这样「拖到 50% 到底是多少毫秒」能在一台没有
 * 设备的 JVM 上验完。
 *
 * {@code progressBarStyleHorizontal} 的默认 drawable——它在<b>日间白底</b>上几乎看不见
 * （实测：轨与滑块都读不出来，界面规范 §8.9 要求的「2dp 轨 + 8dp 滑块」等于没有）。
 * 现在三样东西自己画，颜色由 {@link #setDayNightColors(int, int, int)} 按黑白档灌进来，
 * 尺寸仍按规范：轨 2dp、滑块直径 8dp、滑块外圈 2dp 页底色描边（让滑块压在轨道上时也有边）。
 */
public class SeekProgressBar extends ProgressBar {

    /** 触摸 / 焦点回调。拖动过程中的每一步都会回调一次。 */
    public interface OnSeekListener {
        /**
         * 拖动开始（手指按下 / 方向键第一次步进）。
         *
         * @param positionMs 此刻播放器的真实位置
         */
        void onSeekStart(int positionMs);

        /**
         * 预览位置变化（拖动中）。
         *
         * @param positionMs 目标位置（已钳制在 0..duration）
         */
        void onSeekPreview(int positionMs);

        /**
         * 提交：松手 / 方向键抬起后的一次 seek。
         *
         * @param positionMs 目标位置
         */
        void onSeekCommit(int positionMs);

        /** 拖动被取消（ACTION_CANCEL / 拖到一半失去窗口）。 */
        void onSeekCancel();
    }

    /** 进度条用千分度（与页面既有 max 一致），避免老车机上出现小数进度。 */
    public static final int STEPS = 1000;

    /** 触控区最小高度：车规 44dp。 */
    private static final int MIN_TOUCH_DP = 44;

    /** 轨道高度（dp）：界面规范 §8.9「2dp 轨」。 */
    private static final int TRACK_HEIGHT_DP = 2;

    /** 滑块半径（dp）：界面规范 §8.9「8dp 滑块」= 直径 8dp。 */
    private static final int THUMB_RADIUS_DP = 4;

    /** 滑块外圈描边宽度（dp）：页底色，让滑块压在轨道上时仍有一条清楚的边。 */
    private static final int THUMB_RING_DP = 2;

    private final SeekGestureState gesture = new SeekGestureState();

    /** 轨道色（弱文字档）。 */
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 已播段与滑块色（强调色）。 */
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 滑块外圈描边色（页底色）。 */
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 复用同一个矩形，逐帧零分配。 */
    private final RectF rect = new RectF();

    private OnSeekListener listener;
    private boolean seekable;
    private int durationMs;
    private int positionMs;

    public SeekProgressBar(Context context) {
        super(context);
        init();
    }

    public SeekProgressBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SeekProgressBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setMax(STEPS);
        trackPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        ringPaint.setStyle(Paint.Style.FILL);
        applyTouchPadding();
        applySeekable();
    }

    // ---------------- 外部接口 ----------------

    /**
     *
     * <p><b>为什么不用平台默认 drawable</b>：默认那套在日间白底上轨与滑块都读不出来。
     * 三支颜色全部来自既有 {@code sg_*} 角色，**不新增任何色值**：
     * 轨道走弱文字档、已播段与滑块走强调档、滑块外圈走页底色。
     *
     * @param track 轨道色
     * @param fill  已播段与滑块色
     * @param ring  滑块外圈描边色
     */
    public void setDayNightColors(int track, int fill, int ring) {
        trackPaint.setColor(track);
        fillPaint.setColor(fill);
        ringPaint.setColor(ring);
        invalidate();
    }

    /**
     * 设置是否可拖。
     *
     * @param seekable true = 可拖可聚焦；false = 不可拖、不可聚焦、触摸不消费
     */
    public void setSeekable(boolean seekable) {
        if (this.seekable == seekable) {
            return;
        }
        this.seekable = seekable;
        if (!seekable) {
            gesture.cancel();
        }
        applySeekable();
    }

    /** 当前是否可拖。 */
    public boolean isSeekable() {
        return seekable;
    }

    /**
     * 绑定拖动回调。
     *
     * @param listener 回调；null 表示只显示不交互
     */
    public void setOnSeekListener(OnSeekListener listener) {
        this.listener = listener;
    }

    /**
     * 外部同步真实进度（ticker 每 500ms 一次）。
     *
     * <p><b>拖动中直接丢弃</b>：手指还按着时被 ticker 拽回播放器位置，用户会以为拖不动。
     * 判定问 {@link SeekGestureState#shouldIgnoreExternalProgress()}，不在这里自己判。
     *
     * @param positionMs 播放器报来的位置
     * @param durationMs 播放器报来的总时长；≤0 表示没有真实时长
     */
    public void syncProgress(int positionMs, int durationMs) {
        this.durationMs = durationMs > 0 ? durationMs : 0;
        this.positionMs = this.durationMs <= 0 ? 0 : Math.min(Math.max(positionMs, 0), this.durationMs);
        if (gesture.shouldIgnoreExternalProgress()) {
            return;
        }
        setProgress(progressOf(this.positionMs));
    }

    /** 当前总时长（毫秒）；0 表示没有真实时长。 */
    public int durationMs() {
        return durationMs;
    }

    /** 拖动状态机（只读，供单测与页面判定）。 */
    SeekGestureState gestureState() {
        return gesture;
    }

    // ---------------- 绘制 ----------------

    /**
     *
     * <p><b>为什么不再用平台默认 drawable</b>：默认那套在日间白底上轨与滑块都读不出来
     * {@code sg_*} 双档走，改它就要改全局资源；自己画则只影响这一个控件。
     *
     * <p><b>尺寸照规范</b>：轨 2dp、滑块直径 8dp、滑块外圈 2dp 页底色描边
     * （滑块压在轨道上时仍有边，不与轨道糊成一块）。
     *
     * <p><b>零分配</b>：矩形复用 {@link #rect}，三支 Paint 都是字段级复用。
     */
    @Override
    protected void onDraw(Canvas canvas) {
        // 刻意不调 super.onDraw：平台默认那套轨道 / 滑块正是不想画的东西
        // （日间白底上读不出来，见本方法注释）。本控件的视觉全部由下面三样自绘。
        int width = getWidth();
        if (width <= 0) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        float left = getPaddingLeft();
        float right = getWidth() - getPaddingRight();
        float usable = right - left;
        if (usable <= 0f) {
            return;
        }
        float trackHeight = TRACK_HEIGHT_DP * density;
        float thumbRadius = THUMB_RADIUS_DP * density;
        float ringWidth = THUMB_RING_DP * density;
        float centerY = getHeight() / 2f;
        float thumbX = left + usable * fraction();
        // 轨道：整条铺满弱文字档
        rect.set(left, centerY - trackHeight / 2f, right, centerY + trackHeight / 2f);
        canvas.drawRoundRect(rect, trackHeight / 2f, trackHeight / 2f, trackPaint);
        // 已播段：强调色，从起点铺到滑块
        if (thumbX > left) {
            rect.set(left, centerY - trackHeight / 2f, thumbX, centerY + trackHeight / 2f);
            canvas.drawRoundRect(rect, trackHeight / 2f, trackHeight / 2f, fillPaint);
        }
        // 滑块：先画一圈页底色描边，再画实心圆
        canvas.drawCircle(thumbX, centerY, thumbRadius + ringWidth, ringPaint);
        canvas.drawCircle(thumbX, centerY, thumbRadius, fillPaint);
    }

    /** 当前进度比例（0~1）；拿不到时长时返回 0。 */
    private float fraction() {
        int max = getMax();
        if (max <= 0) {
            return 0f;
        }
        return Math.min(1f, Math.max(0f, (float) getProgress() / max));
    }

    // ---------------- 触摸 ----------------

    /**
     * 触摸：DOWN 开始拖、MOVE 只预览、UP 提交、CANCEL 取消。
     *
     * <p>不可拖时返回 false——事件继续往上传，父容器照常处理（不制造触摸黑洞）。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!seekable || durationMs <= 0) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                gesture.begin(positionMs);
                applyPreview(msAt(event.getX()));
                notifyStart();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (gesture.isDragging()) {
                    applyPreview(msAt(event.getX()));
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!gesture.isDragging()) {
                    return false;
                }
                applyPreview(msAt(event.getX()));
                commitPreview();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (!gesture.isDragging()) {
                    return false;
                }
                gesture.cancel();
                setProgress(progressOf(positionMs));
                if (listener != null) {
                    listener.onSeekCancel();
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    // ---------------- 方向键 ----------------

    /**
     * 方向键：左右 ±5s，上下交回焦点导航。
     *
     * <p>UP / DOWN 必须 {@code return super.onKeyDown}——进度条在页面中部，
     * 吞掉上下键就把「焦点往下走到控制三键」这条路掐断了。
     *
     * <p>每次按键既是预览也是提交：车机的方向键没有「按住再松手」的拖动语义，
     * 按一下就该立刻跳一次，界面不能等到某个额外的确认动作。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!seekable || durationMs <= 0) {
            return super.onKeyDown(keyCode, event);
        }
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
            return super.onKeyDown(keyCode, event);
        }
        if (event.getRepeatCount() > 0) {
            return true;            // 长按连发：吃掉但不重复跳，避免一下跳几十秒
        }
        int direction = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                ? SeekMath.DIRECTION_FORWARD : SeekMath.DIRECTION_BACK;
        gesture.begin(positionMs);
        applyPreview(SeekMath.stepMs(positionMs, direction, durationMs));
        notifyStart();
        commitPreview();
        return true;
    }

    // ---------------- 内部 ----------------

    /**
     * 一条规则只写一处：可拖时三条都开，不可拖时三条都关。
     *
     * <p>无障碍描述跟着一起切：可拖时才念「可拖动、左右键 5 秒」，
     * 不可拖时清空——读屏软件不该对着一条按不动的进度条念操作提示。
     */
    private void applySeekable() {
        setFocusable(seekable);
        setFocusableInTouchMode(seekable);
        setClickable(seekable);
        setContentDescription(seekable ? getContext().getString(R.string.music_seek_desc) : null);
    }

    /** 上下补 padding 把可点高度撑到 ≥44dp；只撑外框，不动视觉高度。 */
    private void applyTouchPadding() {
        int minPx = (int) (MIN_TOUCH_DP * getResources().getDisplayMetrics().density + 0.5f);
        int pad = Math.max(0, (minPx - getMinimumHeight()) / 2);
        setPadding(getPaddingLeft(), Math.max(getPaddingTop(), pad),
                getPaddingRight(), Math.max(getPaddingBottom(), pad));
        setMinimumHeight(minPx);
    }

    /** 触摸位置 x → 目标毫秒（交给 SeekMath，本类不乘除）。 */
    private int msAt(float x) {
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        if (width <= 0) {
            return 0;
        }
        float fraction = (x - getPaddingLeft()) / (float) width;
        return SeekMath.msFromFraction(fraction, durationMs);
    }

    /** 落预览值并画出来。 */
    private void applyPreview(int ms) {
        gesture.preview(ms);
        setProgress(progressOf(ms));
        if (listener != null) {
            listener.onSeekPreview(ms);
        }
    }

    private void notifyStart() {
        if (listener != null) {
            listener.onSeekStart(positionMs);
        }
    }

    /**
     * 提交：先把状态机推回 {@link SeekGestureState.State#IDLE}，再把目标值交给回调去真的 seek。
     *
     * <p><b>顺序不能反、也不能省</b>：{@code gesture.commit()} 是唯一让
     * {@link SeekGestureState#shouldIgnoreExternalProgress()} 重新返回 false 的出口。
     * 漏掉它，状态永远停在 DRAGGING，之后每次 {@link #syncProgress(int, int)} 都被拦掉——
     * 表现就是「拖过一次以后进度条再也不动」，seek 失败的回弹同样被吞。
     *
     * <p>{@code commit()} 返回 {@link SeekGestureState#NO_POSITION} 说明此刻没在拖
     * （重复提交 / 已取消），此时不得再回调，否则会多送一次无主 seek。
     */
    private void commitPreview() {
        int target = gesture.commit();
        if (target == SeekGestureState.NO_POSITION) {
            return;
        }
        if (listener != null) {
            listener.onSeekCommit(target);
        }
    }

    /** 毫秒 → 千分度进度（交给 SeekMath 算比例，本类只做比例 → 步进）。 */
    private int progressOf(int ms) {
        return Math.round(SeekMath.fractionFromMs(ms, durationMs) * STEPS);
    }
}
