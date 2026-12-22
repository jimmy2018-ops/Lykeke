package com.lykeke.launcher.desktop;

/**
 * 边缘左右滑的几何口径（UI 层，纯计算）。
 *
 * <p><b>为什么只在边缘</b>：桌面中间是磁贴区，磁贴自己要吃拖拽与点击。
 * 只有从屏幕左右边缘起手、横向位移越过阈值的滑动才算切模式，
 * 中间区域的位移不参与切模式，原样交给磁贴。
 *
 * <p><b>只算几何，不管事件</b>：本类只回答「这个 x 在不在边缘带里」和
 * 「这段位移算不算一次横向滑动」，状态机在 {@link ModeSwipeContainer}——
 * 跟手拖动需要逐帧位移，而逐帧位移必须与点击判定共用同一个按下点，
 * 两处各记一份起点必然会漂。
 *
 * 这里只保证「本类不自己另立一个阈值」：{@link #directionOf(int, int)}
 * 与 {@link TouchGestureRules} 说的是同一句话。
 *
 * <p><b>可单测</b>：只吃整数坐标与宽度，不碰 {@link android.view.MotionEvent}。
 *
 * <p><b>方向约定</b>：向左滑 = {@link #DIRECTION_LEFT}（下一个模式），
 * 向右滑 = {@link #DIRECTION_RIGHT}（上一个模式），由宿主决定怎么切。
 */
public class EdgeSwipeDetector {

    /** 没识别到有效滑动。 */
    public static final int DIRECTION_NONE = 0;
    /** 向左滑：下一个模式。 */
    public static final int DIRECTION_LEFT = 1;
    /** 向右滑：上一个模式。 */
    public static final int DIRECTION_RIGHT = 2;

    private final int edgeWidthPx;

    /**
     * @param edgeWidthPx 边缘触发区宽度（像素），≤0 时按 1 处理
     */
    public EdgeSwipeDetector(int edgeWidthPx) {
        this.edgeWidthPx = Math.max(1, edgeWidthPx);
    }

    /** x 是否落在左边缘触发区。 */
    public boolean isFromLeftEdge(int x) {
        return x >= 0 && x < edgeWidthPx;
    }

    /** x 是否落在右边缘触发区；界面还没量出宽度时一律不算。 */
    public boolean isFromRightEdge(int x, int screenWidth) {
        return screenWidth > 0 && x > screenWidth - edgeWidthPx;
    }

    /**
     * 位移 → 方向：横位移必须达到 {@link TouchGestureRules#PAGE_SWIPE_MIN_PX}、
     * 且明显大于纵向位移，否则视为没滑动。
     *
     * <p>阈值不在本类持有：翻页距离是车机规范的一部分，由
     * {@link TouchGestureRules} 统一说一次，本类只做方向分档。
     *
     * @return {@link #DIRECTION_LEFT} / {@link #DIRECTION_RIGHT} / {@link #DIRECTION_NONE}
     */
    public int directionOf(int dx, int dy) {
        int absX = Math.abs(dx);
        if (!TouchGestureRules.isPageSwipeDistance(dx) || absX <= Math.abs(dy)) {
            return DIRECTION_NONE;
        }
        return dx < 0 ? DIRECTION_LEFT : DIRECTION_RIGHT;
    }
}
