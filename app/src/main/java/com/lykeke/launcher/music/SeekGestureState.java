package com.lykeke.launcher.music;

/**
 * 拖动状态机（业务领域层，<b>零 android import</b>）。
 *
 * <p><b>它解决什么问题</b>：拖动期间每 500ms 有一次 ticker 回调，
 * 它会拿播放器的真实位置去刷进度条。若不把「用户手指正按着」这件事记下来，
 * 手指还没松开、进度就被 ticker 拽回播放器的真实位置——用户看到的是「拖不动」。
 *
 * <p>所以状态只有两个：{@link State#IDLE}（跟随播放器）与 {@link State#DRAGGING}
 * （跟随手指）。判定入口只有 {@link #shouldIgnoreExternalProgress()} 一句：
 * 拖动中一律忽略外部进度。
 *
 * <p><b>为什么不用布尔</b>：布尔只能表达两态，说不出「松手了但要等 seek 结果」。
 * 这一轮不需要第三态，但必须留出 {@link #commit()} / {@link #cancel()} 两个<b>不同</b>的
 * 出口——提交是「这个位置交给播放器了」，取消是「当作没拖过、下次 tick 回真实位置」，
 * 合并成一个「结束」会让失败回弹与正常提交走同一条路，回弹就做不出来。
 *
 * <p>纯 Java：本类在 JVM 单测里被逐条走完（开始 / 预览 / 提交 / 取消 / 重复调用）。
 */
public final class SeekGestureState {

    /** 状态：只有两个。 */
    public enum State {
        /** 没在拖，进度跟播放器。 */
        IDLE,
        /** 手指按着 / 方向键正在步进，进度跟预览值。 */
        DRAGGING
    }

    private State state = State.IDLE;

    /** 预览位置（毫秒）：拖动中界面显示的、以及松手要提交的值。 */
    private int previewMs;

    /** 开始拖动时播放器的真实位置：取消时用它回弹。 */
    private int originMs;

    /** 目前状态。 */
    public State state() {
        return state;
    }

    /** 是否正在拖动（等价于 {@code state() == DRAGGING}）。 */
    public boolean isDragging() {
        return state == State.DRAGGING;
    }

    /** 预览位置（毫秒）；没在拖动时返回最后一次提交 / 取消时的值，不表示真实播放位置。 */
    public int previewMs() {
        return previewMs;
    }

    /**
     * 拖动中是否要忽略外部进度（ticker 刷新）。
     *
     * <p>这是本类唯一被 View 主路径调用的判定：true = 别动进度条。
     *
     * @return true 表示拖动中，外部进度不得覆盖预览值
     */
    public boolean shouldIgnoreExternalProgress() {
        return state == State.DRAGGING;
    }

    /**
     * 开始拖动。
     *
     * <p>重复调用不重置原点：手指抖动会连发多次 DOWN，若每次都把原点改成当前预览值，
     * 取消时就回不到真正开始拖之前的位置。
     *
     * @param positionMs 此刻播放器的真实位置
     */
    public void begin(int positionMs) {
        if (state == State.DRAGGING) {
            return;
        }
        originMs = positionMs;
        previewMs = positionMs;
        state = State.DRAGGING;
    }

    /**
     * 预览到一个新位置（拖动中每移动一次 / 每次方向键步进）。
     *
     * @param ms 目标毫秒；不在拖动中调用是空操作（没有 begin 就没有预览）
     */
    public void preview(int ms) {
        if (state != State.DRAGGING) {
            return;
        }
        previewMs = ms;
    }

    /**
     * 提交：返回要 seek 到的毫秒，并回到 {@link State#IDLE}。
     *
     * <p><b>调用方必须按返回值决定后续</b>：seek 失败时不能自己把界面留在预览值上，
     * 要靠 {@link #cancel()} 或下一次 tick 回真实位置。
     *
     * @return 目标毫秒；不在拖动中返回 {@link #NO_POSITION}
     */
    public int commit() {
        if (state != State.DRAGGING) {
            return NO_POSITION;
        }
        int target = previewMs;
        state = State.IDLE;
        previewMs = target;
        return target;
    }

    /**
     * 取消：丢弃预览、回到 {@link State#IDLE}，并返回拖动开始时的真实位置。
     *
     * <p>用于 seek 失败回弹：界面据此把进度条拨回播放器位置，而不是停在拖到的位置。
     *
     * @return 拖动开始前的位置；不在拖动中返回 {@link #NO_POSITION}
     */
    public int cancel() {
        if (state != State.DRAGGING) {
            return NO_POSITION;
        }
        int origin = originMs;
        state = State.IDLE;
        previewMs = origin;
        return origin;
    }

    /** 没有可用位置时的哨兵值（与 {@code NowPlaying.NO_POSITION} 同义）。 */
    public static final int NO_POSITION = -1;
}
