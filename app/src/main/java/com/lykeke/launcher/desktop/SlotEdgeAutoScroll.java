package com.lykeke.launcher.desktop;

/**
 * 横排槽位拖拽的「边缘自动滚动」判定（ui 层，纯逻辑，可 JVM 直验；差距表 #48）。
 *
 * <p><b>这一格滚动的是什么</b>：Dock 的槽位行是<b>不滚动的容器</b>
 * （{@link DockQuickSlotRow} 里各格按权重分宽，内容永远不会溢出视口），
 * 所以「边缘自动滚动」在这条底栏上的对象不是像素偏移，而是<b>槽位顺序</b>：
 * 手指停在某一侧边缘不动时，被拖的那一格继续朝那一侧逐格前进，其余槽位顺延。
 * 这正是用户按住不放、期望「它自己走过去」的那件事。
 *
 * <p><b>为什么必须补</b>：原来的换位只在 {@code ACTION_MOVE} 里按手指位置算落点
 * （{@link SlotDragReorder} 的 {@code applyDrag}）。手指压到边上<b>停住</b>时事件流不再
 * 产生 MOVE，于是换位也停住——用户看到的是「顶到边上就不动了」，只能反复抽搐手指。
 *
 * <p><b>阈值 48dp</b>：与界面规范里「可点区域不小于 48dp」同一支触控尺寸口径，
 * 48dp 也就是手指按住不放时能稳定触发自动滚动的距离。按密度折算成 px 后由调用方传给
 * {@link #update(float, int, int, boolean)}，本类<b>不读资源、不碰 View</b>。
 *
 * <p><b>匀速，不做弹性</b>：每个节拍前进一格（{@link #TICK_MS} 定速），没有加减速曲线、
 * 没有回弹插值。API 19 的软件绘制路径上跑变速曲线只会变成掉帧，而这里「一格一格走」
 * 本来就是最好读的反馈。
 *
 * <p><b>边界方向怎么选</b>：距离左边缘与右边缘都不足阈值时（窄容器里常见），
 * 取<b>更近</b>的那一侧；两侧等距时固定取左。判据只有这一处，调用方不再自己比大小。
 */
final class SlotEdgeAutoScroll {

    /** 无方向：手指不在任何一侧的触发区里。 */
    static final int NONE = 0;

    /** 朝左滚动到更前面的槽位。 */
    static final int LEFT = -1;

    /** 朝右滚动到更后面的槽位。 */
    static final int RIGHT = 1;

    /** 触发区宽度：手指距离容器某侧边缘不超过这个 dp 数即开始滚动。 */
    static final int THRESHOLD_DP = 48;

    /**
     * 节拍间隔（毫秒，匀速）。
     *
     * <p>取 120ms 而不是每帧一步：一格一格走过去用户跟得上，也看得清「刚才换到哪了」；
     * 每帧一步在 6 格底栏上会一瞬间滑到底，反而看不出顺序变化。
     */
    static final int TICK_MS = 120;

    /** 当前滚动方向，取值 {@link #LEFT} / {@link #NONE} / {@link #RIGHT}。 */
    private int direction = NONE;

    /**
     * 阈值 dp → px。
     *
     * <p>密度非法（≤0）时按 1 处理：宁可触发区偏窄，也不能因为除零 / 负数把判定变成恒真。
     *
     * @param density 屏幕密度（{@code DisplayMetrics.density}）
     * @return 触发区宽度（px），至少 1
     */
    static int thresholdPx(float density) {
        float safe = density > 0f ? density : 1f;
        return Math.max(1, Math.round(THRESHOLD_DP * safe));
    }

    /**
     * 手指横坐标落在哪一侧的触发区。纯函数，可单测。
     *
     * @param x           手指横坐标（相对容器左边缘，越界值照常参与计算）
     * @param rowWidth    容器宽度（px）
     * @param thresholdPx 触发区宽度（px）
     * @return {@link #LEFT} / {@link #RIGHT}；不在触发区返回 {@link #NONE}
     */
    static int directionOf(float x, int rowWidth, int thresholdPx) {
        if (rowWidth <= 0) {
            return NONE;
        }
        int limit = Math.max(1, thresholdPx);
        float fromLeft = x;
        float fromRight = rowWidth - x;
        if (fromLeft <= limit && fromLeft <= fromRight) {
            return LEFT;
        }
        if (fromRight <= limit) {
            return RIGHT;
        }
        return NONE;
    }

    /**
     * 记下这一刻的滚动方向并返回它。
     *
     * <p>{@code dragging} 为 false 时一律回落 {@link #NONE}：抬手 / 取消 / 换位结束之后
     * 不许再有任何一格在动（这是「拖出后停止」的判据，写在这里而不是散在调用方）。
     *
     * @param x           手指横坐标
     * @param rowWidth    容器宽度（px）
     * @param thresholdPx 触发区宽度（px）
     * @param dragging    是否仍在拖拽
     * @return 当前方向
     */
    int update(float x, int rowWidth, int thresholdPx, boolean dragging) {
        direction = dragging ? directionOf(x, rowWidth, thresholdPx) : NONE;
        return direction;
    }

    /** 最近一次 {@link #update} 判定的方向。 */
    int direction() {
        return direction;
    }

    /** 当前是否还需要继续滚动。 */
    boolean active() {
        return direction != NONE;
    }

    /** 清空方向（拖拽收尾时调用）。 */
    void reset() {
        direction = NONE;
    }
}
