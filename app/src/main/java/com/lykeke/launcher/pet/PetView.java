package com.lykeke.launcher.pet;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;

/**
 * 桌宠视图（UI 表现层）：把状态机、皮肤、刷新节拍三件事接起来。
 *
 * <p><b>为什么是自绘 View 而不是 ImageView + 帧动画</b>：整套形象是「正圆 + 渐变 + 两只眼睛」，
 * 全都可以用 {@link Canvas} 画出来，任意分辨率都不糊，APK 一个像素素材都不加。
 *
 * <p><b>性能口径（派单「车机专项」第 1 条）</b>：
 * <ul>
 *   <li>只有 {@link PetSurface#needsFrame} 说「该刷」时才 {@code postInvalidateDelayed}，
 *       活跃态上限 20fps；</li>
 *   <li>休眠态间隔拉成一整个 8 秒周期（静止零重绘的实际形态）；</li>
 *   <li>视图被摘掉（{@code onDetachedFromWindow}）就<b>停表</b>，不再排任何帧；</li>
 *   <li>三个输入（在播 / 空闲时长 / 有无事件）全部由宿主在真实事件到来时推，
 *       本类<b>不起轮询线程</b>：{@link SystemClock} 只用来取「现在几点」，不用来判「该不该睡」。</li>
 * </ul>
 *
 * <p><b>输入从哪来</b>：{@link Host} 由宿主（{@code FloatBallService}）实现。
 * 状态机要知道「现在有没有在播 / 多久没操作 / 有没有事件」，这三件都是宿主的知识；
 * 本类只问一次、算一次、画一帧。
 */
public final class PetView extends View {

    /** 宿主接口：三样事实由宿主回答，本类不猜。 */
    public interface Host {

        /** 现在有没有在播音乐。 */
        boolean isPlaying();

        /** 距上次用户操作过了多久（毫秒）。 */
        long idleMs();

        /** 此刻有没有要提醒的事件。 */
        boolean hasEvent();

        /**
         * 是否<b>确证</b>在行驶档。
         *
         * <p>判不出来时必须返回 false。返回 true 时桌宠一律进休眠——这是「驾驶中降级」的
         * 唯一入口；本工程只认「收到过写着 D 档的广播」，没收到过一律 false
         * （见 {@code data/ParkingState} 与设计说明 §4）。
         */
        boolean isDriving();
    }

    private final PetStateMachine machine = new PetStateMachine();
    private final PetSurface surface = new PetSurface();
    private final SelfDrawnPetSkin skin;

    private Host host;

    /** 是否接着画（视图在窗上、宿主已接上）。false 时下一帧不再排。 */
    private boolean running;

    public PetView(Context context) {
        super(context);
        this.skin = new SelfDrawnPetSkin(PetPalette.of(context));
        setFocusable(false);
        setClickable(false);
    }

    /**
     * 接上宿主并开始跑。重复调用安全。
     *
     * @param host 宿主；null 表示停
     */
    public void attach(Host host) {
        this.host = host;
        running = host != null;
        advance(true);
    }

    /** 断开宿主并停表（视图被摘掉 / 桌宠被关掉时调）。 */
    public void detach() {
        running = false;
        host = null;
    }

    /** 当前状态（供宿主做无障碍描述、供单测断言）。 */
    public PetState state() {
        return machine.state();
    }

    /**
     * 用户刚碰了一下：立刻点亮一次提醒，并按新状态重排节拍。
     *
     * <p>由宿主在触摸 / 方向键时调——这是休眠态两条退出路径之一
     * （另一条是播放态变化，那时宿主会调 {@link #refresh()}）。
     */
    public void onUserTouched() {
        machine.remind(SystemClock.uptimeMillis());
        advance(true);
    }

    /**
     * 外部事实变了（播放态 / 事件 / 驾驶态）：立刻重算一次并重排节拍。
     *
     * <p>不靠定时器轮询：播放态变化本身就是一条系统广播，宿主在回调里推一次即可。
     */
    public void refresh() {
        advance(true);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        skin.resize(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = SystemClock.uptimeMillis();
        surface.onFrame(now);
        skin.draw(canvas, machine.state(), machine.progressIn(now));
        scheduleNext();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = host != null;
        advance(true);
    }

    @Override
    protected void onDetachedFromWindow() {
        // 摘掉就停表：不留任何还会回调的帧
        running = false;
        super.onDetachedFromWindow();
    }

    /**
     * 重算状态：换态才重排节拍。
     *
     * @param force true 表示即使状态没变也重排一次（输入事实变了，相位可能要按新的重算）
     */
    private void advance(boolean force) {
        if (!running || host == null) {
            return;
        }
        PetState before = machine.state();
        PetState after = machine.update(SystemClock.uptimeMillis(), host.isPlaying(),
                host.idleMs(), host.hasEvent(), host.isDriving());
        if (force || after != before) {
            surface.applyState(after);
            postInvalidate();
        }
    }

    /** 排下一帧；静止态与已停表时不排（这就是「静止零重绘」）。 */
    private void scheduleNext() {
        if (!running || !surface.animating()) {
            return;
        }
        postInvalidateDelayed(surface.intervalMs());
    }
}
