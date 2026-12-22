package com.lykeke.launcher.pet;

/**
 * 桌宠的刷新节拍（UI 表现层的性能闸门，纯逻辑可单测）。
 *
 * <p><b>为什么要单独一个类</b>：车机 CPU 弱，动画是最耗电的一档。派单要求
 * 「不许 60fps 陪跑 —— 只在有动画时刷新，帧率上限 ≤20fps，静止时零重绘」。
 * 这三句必须能被测；而 {@code View#postInvalidateDelayed} 在 JVM 单测里是桩
 * （{@code returnDefaultValues = true}），单测证明不了它。所以「什么时候该刷」
 * 抽成纯逻辑对象，{@link android.view.View} 只在真的该刷时被碰一次。
 *
 * <p><b>三条规则，逐条对应验收</b>：
 * <ol>
 *   <li><b>帧率上限 ≤20fps</b>：活跃态两帧之间至少 {@link #FRAME_INTERVAL_MS}（50ms），
 *       由 {@code postInvalidateDelayed} 排下一帧，不靠 60Hz 的 {@code Choreographer} 白跑；</li>
 *   <li><b>静止零重绘</b>：休眠态（眼睛闭、光晕恒定，只有两个小点极慢漂移）间隔拉到
 *       一整个 8 秒周期，{@link #intervalMs()} 返回 {@code cycleMs}；
 *       {@link #setAnimating(boolean)} 传 false 时连一帧都不排；</li>
 *   <li><b>关掉就没有节拍器</b>：桌宠关掉时宿主根本不创建 {@code PetView}
 *       （见 {@link PetAppearance#shouldShowPet}），本类连实例都不存在。</li>
 * </ol>
 *
 * <p><b>为什么按「距今多久」而不是「第几帧」算</b>：不同车机的刷新源节奏不一样，
 * 按累计帧数估时间会漂。这里只认宿主递进来的单调时钟（{@code SystemClock.uptimeMillis()}）。
 */
public final class PetSurface {

    /** 活跃态两帧之间的最小间隔（毫秒）：1000 / 20 = 50，即 20fps 上限。 */
    public static final int FRAME_INTERVAL_MS = 50;

    /** 上一帧的绘制时刻；{@code Long.MIN_VALUE} 表示还没画过（第一帧立刻画）。 */
    private long lastFrameMs = Long.MIN_VALUE;

    /** 是否处于「该刷新」的活跃态。 */
    private boolean animating;

    /** 当前节奏档（由 {@link #applyState} 按状态推进）。 */
    private long intervalMs = FRAME_INTERVAL_MS;

    /**
     * 标记「现在要有动画」。
     *
     * @param animating true 表示按当前间隔排帧；false 表示静止（连一帧都不排）
     */
    public void setAnimating(boolean animating) {
        this.animating = animating;
        if (!animating) {
            lastFrameMs = Long.MIN_VALUE;   // 重新动起来时第一帧立刻画，不白等一个间隔
        }
    }

    /** 当前是否需要动画（宿主据此决定要不要排下一帧）。 */
    public boolean animating() {
        return animating;
    }

    /**
     * 这一帧该不该真的画。
     *
     * @param nowMs 当前单调时刻
     * @return true 表示已经过了最小间隔；false 表示调用方<b>什么都不做</b>（不画、不排帧）
     */
    public boolean needsFrame(long nowMs) {
        if (!animating) {
            return false;
        }
        return lastFrameMs == Long.MIN_VALUE || nowMs - lastFrameMs >= intervalMs;
    }

    /**
     * 记一次真正排出去的帧。只该在 {@link #needsFrame} 返回 true 之后、真画的时候调一次。
     *
     * @param nowMs 本帧时刻
     */
    public void onFrame(long nowMs) {
        lastFrameMs = nowMs;
    }

    /**
     * 按状态把节拍器推到正确档位。
     *
     * <p>休眠态<b>不停表，只把间隔拉成一整个周期</b>（8 秒）：静止画面里唯一的动
     * 是旁边两个小点，为它跑 20fps 不值；每周期画一帧就够看出「它在慢慢飘」。
     *
     * @param state 新状态；null 视为静止
     */
    public void applyState(PetState state) {
        if (state == null) {
            setAnimating(false);
            return;
        }
        intervalMs = intervalOf(state);
        setAnimating(true);
    }

    /** 当前节奏档的毫秒数（供宿主排下一帧、供单测断言休眠真的被拉长）。 */
    public long intervalMs() {
        return intervalMs;
    }

    /**
     * 该状态下的刷新间隔。
     *
     * @param state 状态；null 返回 {@link #FRAME_INTERVAL_MS}
     * @return 毫秒。活跃三态是 50ms（20fps 上限），休眠是一整个周期
     */
    public static long intervalOf(PetState state) {
        if (state == null) {
            return FRAME_INTERVAL_MS;
        }
        return state == PetState.SLEEPING ? state.cycleMs() : FRAME_INTERVAL_MS;
    }

    /**
     * 该状态是不是「真的在动」。
     *
     * <p>休眠态返回 false：两次刷新之间画面<b>完全不变</b>，
     * 所以调度上按「静止」对待（间隔当周期用，不当帧用）。
     *
     * @param state 状态
     */
    public static boolean animates(PetState state) {
        return state != null && state != PetState.SLEEPING;
    }
}
