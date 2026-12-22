package com.lykeke.launcher.desktop;

/**
 * 手势方向锁定（纯 Java，零 Android 依赖）。
 *
 * <p>桌面模式容器同时要接两种手势：左右滑切模式、上下拉通知栏。只看单次
 * MOVE 的横纵位移比是不够的——手指在竖直下拉时前几帧常带一点横向抖动，
 * 一旦横向分量先越过阈值，就会被当成滑切。所以先把「这一笔是横还是竖」
 * 锁死，再决定要不要交给滑切检测器：锁成竖直后，整笔手势再也不参与切模式。
 *
 * <p>锁定规则：位移还没越过 touch slop 时保持未定；越过后横位移占优锁横向，
 * 否则（含相等）锁竖直——宁可漏切一次，也不要在下拉通知栏时切走模式。
 *
 * <p>本类只吃整数位移，{@link android.view.MotionEvent} 的翻译留在调用方，
 * 因此可以在 JVM 上直接单测。
 */
public final class SwipeAxisLock {

    /** 还没判定方向：位移未越过 touch slop。 */
    public static final int AXIS_UNDECIDED = 0;

    /** 锁定为横向：可以走滑切模式。 */
    public static final int AXIS_HORIZONTAL = 1;

    /** 锁定为竖直：放行给下拉通知栏 / 竖直滚动，不切模式。 */
    public static final int AXIS_VERTICAL = 2;

    private SwipeAxisLock() {
    }

    /**
     * 计算本笔手势的方向锁定结果。
     *
     * @param current 当前锁定值，取值见 {@link #AXIS_UNDECIDED} 等
     * @param dx      相对按下点的横向位移（像素，可负）
     * @param dy      相对按下点的纵向位移（像素，可负）
     * @param slopPx  系统 touch slop（像素），一般取 {@code ViewConfiguration#getScaledTouchSlop()}
     * @return 锁定后的方向；已锁定的一律原样返回，不再改判
     */
    public static int resolve(int current, int dx, int dy, int slopPx) {
        if (current != AXIS_UNDECIDED) {
            return current;
        }
        int threshold = Math.max(1, slopPx);
        int absX = Math.abs(dx);
        int absY = Math.abs(dy);
        if (absX < threshold && absY < threshold) {
            return AXIS_UNDECIDED;
        }
        return absX > absY ? AXIS_HORIZONTAL : AXIS_VERTICAL;
    }
}
