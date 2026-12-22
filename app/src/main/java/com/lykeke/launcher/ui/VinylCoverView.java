package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.appcompat.widget.AppCompatImageView;

import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.motion.VinylSpin;

/**
 *
 * <p><b>为什么继承 {@link AppCompatImageView} 而不是另起一个自绘 View</b>：封面这一格已经在
 * 两处布局里定成 {@code ImageView}，{@code setImageBitmap} / {@code setImageResource} /
 * {@code scaleType} 调用方全在用。继承之后只需改 XML 标签名，调用方一行不用动，
 * 旋转只在 {@link #onDraw} 里多套一层 {@code canvas.rotate}。
 * 基类取 AppCompat 那一版是为了与全站其它图像控件共用同一层运行时兼容处理
 * （本工程主题继承 {@code Theme.AppCompat}）。
 *
 * <p><b>转速从哪来</b>：见 {@link VinylSpin}——33⅓ 转/分＝每秒 200°，播放时匀速转、
 * 暂停时立刻停住并<b>保留当前角度</b>（真实唱机按暂停是抬针，唱片停在那儿，不会弹回 0°）。
 *
 * <p><b>reduce motion 必须尊重</b>：{@link MotionGate#canAnimate()} 为 false 时不转，
 * 且<b>不排任何下一帧</b>——不是「转得慢一点」，是彻底静止。这与
 * {@code music/MusicWaveView} 同一口径：用户关掉动画就是不想看动态效果。
 *
 * <p><b>老车机成本</b>：逐帧只做三件事——减一次时间、算一次角度、必要时 {@code invalidate()}。
 * 没有 {@code ValueAnimator}、没有每帧新建对象、没有 Bitmap 重建（封面图由父类持有，
 * 本类只读它来画）。帧间隔按 {@link #FRAME_INTERVAL_MS} 收在约 20fps：唱片是慢速圆周运动，
 * 20fps 看不出跳格，比 60fps 省三分之二的唤醒。
 *
 * <p><b>不可见就停表</b>：磁贴被设计器搬走、切走模式、页面关掉时立刻
 * {@code removeCallbacks}，不空转（与歌词计时冻结同一条纪律）。
 */
public class VinylCoverView extends AppCompatImageView {

    /** 逐帧间隔：唱片转得慢，20fps 足够。 */
    private static final long FRAME_INTERVAL_MS = 50L;

    /** 当前角度（0~360）。暂停时保留，不归零。 */
    private float angle;

    /** 是否在播。 */
    private boolean playing;

    /** 是否已排了下一帧（防重复 post）：不需要动画时为 false。 */
    private boolean ticking;

    /** 上一帧的时间戳；0 表示还没起过步（首帧不推进，避免第一下跳一大步）。 */
    private long lastFrameAt;

    /** 复用同一个 Runnable：逐帧不新建对象（老车机 GC 敏感）。 */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            ticking = false;
            float before = angle;
            advance();
            if (angle != before) {
                invalidate();
            }
            scheduleIfNeeded();
        }
    };

    public VinylCoverView(Context context) {
        super(context);
    }

    public VinylCoverView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public VinylCoverView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    // ---------------- 外部驱动 ----------------

    /**
     * 播放 / 暂停。
     *
     * <p>切「暂停」立即停表并保留角度；切「播放」从当前角度接着转，
     * 不从 0 开始——唱片不会因为暂停过就跳回原位。
     *
     * @param playing true 表示在播
     */
    public void setPlaying(boolean playing) {
        if (this.playing == playing) {
            return;
        }
        this.playing = playing;
        lastFrameAt = 0L;                 // 重新起步：下一帧不累计暂停期间的时间
        sync();
    }

    /** 当前角度（0~360），供单测与装机核对。 */
    public float angle() {
        return angle;
    }

    /** 当前是否在转。 */
    public boolean isSpinning() {
        return ticking;
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        sync();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicking();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (changedView == this || changedView == getParent()) {
            sync();
        }
    }

    // ---------------- 逐帧 ----------------

    /**
     * 该不该转：<b>在播 + 系统允许动画 + 可见 + 已挂窗口</b>，四条同时成立。
     *
     * <p>抽成 public static 是为了让判定可单测——它决定了「reduce motion 时到底停没停」，
     * 这条验收不该只靠肉眼。
     *
     * @param playing    是否在播
     * @param canAnimate {@link MotionGate#canAnimate()}
     * @param visible    是否可见（自己与父容器都 VISIBLE）
     * @param attached   是否已挂到窗口
     * @return true 表示该转
     */
    public static boolean shouldSpin(boolean playing, boolean canAnimate,
                                     boolean visible, boolean attached) {
        return VinylSpin.shouldSpin(playing, canAnimate) && visible && attached;
    }

    /** 按当前状态起表 / 停表；幂等。 */
    private void sync() {
        if (shouldSpin(playing, MotionGate.canAnimate(), isShown(), isAttachedToWindow())) {
            scheduleIfNeeded();
            return;
        }
        stopTicking();
    }

    /** 没在跑就排一帧；显式判 {@code ticking} 防止重复 post 变成两条并行的时钟。 */
    private void scheduleIfNeeded() {
        if (ticking || !playing) {
            return;
        }
        ticking = true;
        postDelayed(tick, FRAME_INTERVAL_MS);
    }

    private void stopTicking() {
        removeCallbacks(tick);
        ticking = false;
        lastFrameAt = 0L;
    }

    /**
     * 推进一帧。
     *
     * <p>首帧只记时间不推进：否则 {@code lastFrameAt} 为 0 时 {@code now - 0} 会算出一个
     * 巨大的增量，唱片第一下就「跳」了小半圈。
     */
    private void advance() {
        long now = System.currentTimeMillis();
        if (lastFrameAt == 0L) {
            lastFrameAt = now;
            return;
        }
        long delta = now - lastFrameAt;
        lastFrameAt = now;
        angle = VinylSpin.advance(angle, delta, true);
    }

    // ---------------- 绘制 ----------------

    /**
     * 绕自身中心转 {@link #angle} 度后交给父类画图。
     *
     * <p>为什么不用 {@code setRotation}：那是 View 的属性动画路径，会走
     * {@code RenderNode} 的属性更新（API 19 上退化成 {@code invalidate} + 重建矩阵，
     * 且与父类的绘制矩阵混在一起）。在 {@code onDraw} 里 {@code save/rotate/restoreToCount}
     * 是纯 Canvas 矩阵运算，逐帧零分配，两个系统版本上行为完全一致。
     *
     * <p>圆心取「控件中心」而不是「图片中心」：{@code centerCrop} 时图片比控件大，
     * 按图片中心转会让唱片绕着偏心点甩。
     */
    @Override
    protected void onDraw(android.graphics.Canvas canvas) {
        if (angle == 0f) {
            super.onDraw(canvas);
            return;
        }
        int saved = canvas.save();
        canvas.rotate(angle, getWidth() / 2f, getHeight() / 2f);
        super.onDraw(canvas);
        canvas.restoreToCount(saved);
    }
}
