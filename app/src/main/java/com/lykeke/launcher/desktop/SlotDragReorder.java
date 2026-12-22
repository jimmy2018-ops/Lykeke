package com.lykeke.launcher.desktop;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.List;

/**
 * 横排槽位的长按拖拽换位（ui 层，纯 View 操作；契约见 {@code docs/ARCHITECTURE.md} §2.15）：长按起拖、
 * 跟手赋值 translationX、按拖起格中心 x 实时换位；零动画、不缩放、不抬 Z。不 import domain/data/net。
 *
 * SlotEdgeAutoScroll#THRESHOLD_DP} dp）时，被拖的那一格继续朝那一侧<b>逐格前进</b>，
 * 其余槽位顺延，用户不必反复抽搐手指。判据与节拍在 {@link SlotEdgeAutoScroll}（纯逻辑、可单测），
 * 本类只负责「把方向换成一次相邻换位」并在收尾时把定时器掐掉。
 *
 * <p><b>为什么边缘态不再按位置算落点</b>：位置落点只跟手指坐标有关，手指不动它就恒返回同一个下标。
 * 若边滚边算位置，两次相邻换位会互相抵消（前进一格 → 下一次 MOVE 又退回），表现为抖动。
 * 因此边缘触发期间<b>只由节拍驱动</b>前进，离开触发区立即交回位置落点。
 */
public final class SlotDragReorder {
    public interface Listener {
        void onSwap(int from, int to);          // 相邻换位：from 位条目移到 to 位
        void onDragEnd(boolean committed);      // true = 抬手；false = 取消
    }
    private final ViewGroup row;
    private final Listener listener;
    private final int longPressMs = ViewConfiguration.getLongPressTimeout();
    private final int slopPx;
    /** 边缘自动滚动的判据与节拍间隔；状态随拖拽生灭。 */
    private final SlotEdgeAutoScroll edge = new SlotEdgeAutoScroll();
    /** 触发区宽度（px）：按 48dp 折算，构造时算一次。 */
    private final int edgeThresholdPx;
    /** 边滚节拍是否已经在排队（防止密集 MOVE 反复重排、把 120ms 延迟永远推后）。 */
    private boolean edgeScheduled;
    private float downX;
    private float downY;
    private View dragChild;
    private int dragIndex = -1;
    private int grabOffset;     // 手指落在格内哪一点：跟手时保持这个偏移
    private float lastX;
    private boolean dragging;
    private final View.OnLayoutChangeListener layoutFix = (v, l, t, r, b, ol, ot, or, ob) ->
            dragChild.setTranslationX(lastX - grabOffset - dragChild.getLeft());
    /** @param row 横排子视图容器（宽度可不等）；listener 换位与收尾出口，非 null */
    public SlotDragReorder(ViewGroup row, Listener listener) {
        this.row = row;
        this.listener = listener;
        this.slopPx = ViewConfiguration.get(row.getContext()).getScaledTouchSlop();
        this.edgeThresholdPx = SlotEdgeAutoScroll.thresholdPx(
                row.getResources().getDisplayMetrics().density);
    }

    /**
     * 边缘自动滚动的节拍：每 {@link SlotEdgeAutoScroll#TICK_MS} 朝当前方向前进一格。
     *
     * <p>自己给自己续期（而不是由 {@link #applyDrag} 重排）：手指停在边上时根本不会再产生
     * MOVE 事件，续期的唯一触发点只能是这个节拍本身。
     */
    private final Runnable edgeTick = new Runnable() {
        @Override
        public void run() {
            if (!dragging || !edge.active() || !stepToward(edge.direction())) {
                edgeScheduled = false;      // 到边 / 已抬手 / 已离开触发区：节拍到此为止
                return;
            }
            row.postDelayed(this, SlotEdgeAutoScroll.TICK_MS);
        }
    };
    /** 长按到点：让命中格走它自己的长按回调，起拖发生在那个回调里。 */
    private final Runnable longPress = this::fireLongPress;
    public void attachTo(View child) {
        if (child != null) {
            child.setOnLongClickListener(v -> {     // 返回 true：长按起拖后抬手不许打开应用
                startDrag(v);
                return true;
            });
        }
    }
    public boolean onIntercept(MotionEvent e) {
        return feed(e);
    }
    public boolean onTouch(MotionEvent e) {
        return feed(e) || dragging;
    }
    public boolean isDragging() { return dragging; }
    private void fireLongPress() {
        for (int i = 0; i < row.getChildCount(); i++) {
            View c = row.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE && downX >= c.getLeft() && downX < c.getRight()
                    && downY >= c.getTop() && downY < c.getBottom()) {
                c.performLongClick();
                return;
            }
        }
    }
    void detachFrom(View child) {
        if (child != null) {
            child.setOnLongClickListener(null);
            child.setLongClickable(false);
        }
    }
    public void release() {
        endDrag(false);
        for (int i = 0; i < row.getChildCount(); i++) {
            detachFrom(row.getChildAt(i));   // 摘监听同时清掉长按可点性
        }
    }
    private boolean feed(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {   // 起点：记坐标并起长按计时
            endDrag(false);     // 上一笔没收到 UP 的残留拖拽就地作废
            lastX = downX = e.getX();
            downY = e.getY();
            row.postDelayed(longPress, longPressMs);
            return false;           // DOWN 放行，格子照常按下 / 获焦
        }
        if (!dragging) {
            // 真的出 slop / 抬手 / 多指才掐掉长按；slop 内的 MOVE 必须放行，否则微抖即失效。
            if (action != MotionEvent.ACTION_MOVE || e.getPointerCount() != 1
                    || Math.hypot(e.getX() - downX, e.getY() - downY) > slopPx) {
                row.removeCallbacks(longPress);
            }
            return false;
        }
        if ((action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP)
                || e.getPointerCount() != 1) {
            endDrag(false);             // 多指 / 取消 = 回滚
            return true;
        }
        applyDrag(e.getX());            // 跟手 + 实时换位（抬手的坐标也要走一遍）
        if (action == MotionEvent.ACTION_UP) {
            endDrag(true);              // 抬手 = 确认；末次落位已在上面算过
        }
        return true;
    }
    /** 跟手并实时换位：位移直接赋值（不是动画），落点按拖起格的当前中心 x 算。 */
    private void applyDrag(float x) {
        lastX = x;
        dragChild.setTranslationX(lastX - grabOffset - dragChild.getLeft());
        // 边缘态由节拍驱动前进，这一笔只更新方向，不按位置算落点（理由见类注释）
        if (edge.update(x, row.getWidth(), edgeThresholdPx, true) != SlotEdgeAutoScroll.NONE) {
            scheduleEdgeTick();
            return;
        }
        cancelEdgeTick();
        float center = lastX - grabOffset + dragChild.getWidth() / 2f;
        swapTo(indexAtCenter(row.getChildCount(), bounds(true), bounds(false), Math.round(center)));
    }

    /**
     * 确保节拍在跑。
     *
     * <p><b>为什么要有 {@code edgeScheduled} 这个标志</b>：拖拽期间 MOVE 事件很密
     * （IMX6 上也是一帧一个以上）。若每次 MOVE 都「摘掉再排一个」，120ms 的延迟永远
     * 等不到到期，边滚就一次也不会发生——这是一个<b>看起来对、跑起来死</b>的写法。
     * 现在只在「还没有节拍在排队」时排一个；节拍自己在 {@code run()} 里续期。
     */
    private void scheduleEdgeTick() {
        if (edgeScheduled) {
            return;
        }
        edgeScheduled = true;
        row.postDelayed(edgeTick, SlotEdgeAutoScroll.TICK_MS);
    }

    /** 掐掉节拍并清掉「已在排队」标志。 */
    private void cancelEdgeTick() {
        row.removeCallbacks(edgeTick);
        edgeScheduled = false;
    }

    /**
     * 朝某一侧前进一格：直接把被拖的格挪到相邻位置，其余槽位顺延。
     *
     * <p>走到头就停下（不绕回去）——底栏首尾绕回会让「按住右边缘」变成永远滚不完的圈。
     *
     * @param direction {@link SlotEdgeAutoScroll#LEFT} / {@link SlotEdgeAutoScroll#RIGHT}
     * @return true 表示真的换了一格
     */
    boolean stepToward(int direction) {
        if (!dragging || dragChild == null || direction == SlotEdgeAutoScroll.NONE) {
            return false;
        }
        int target = dragIndex + (direction == SlotEdgeAutoScroll.LEFT ? -1 : 1);
        if (target < 0 || target >= row.getChildCount()) {
            return false;               // 到边了：方向仍在，但已经无处可去
        }
        swapTo(target);
        return true;
    }
    private int[] bounds(boolean left) {
        int count = row.getChildCount();
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = left ? row.getChildAt(i).getLeft() : row.getChildAt(i).getRight();
        }
        return out;
    }
    private void startDrag(View child) {
        if (dragging || child.getParent() != row) {
            return;
        }
        row.removeCallbacks(longPress);
        cancelEdgeTick();       // 上一笔的边滚节拍不许带进这一次
        edge.reset();
        dragIndex = row.indexOfChild(child);
        grabOffset = Math.round(downX) - child.getLeft();
        lastX = downX;
        dragChild = child;
        dragging = true;
        child.addOnLayoutChangeListener(layoutFix);
        ViewParent parent = row.getParent();   // 挡父容器为真：对自己调会连本行拦截一起关掉
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(true);
        }
    }
    /**
     * 逐格走向落点下标，每步只做相邻换位（{@link Listener#onSwap} 的 from/to 恒差 1）。
     * {@code target == dragIndex} 什么都不做：手指还在原格，若按方向挪一格就成了「往回退」，
     * 净结果由 MOVE 事件数奇偶决定；一帧跨多格（快甩）用 while 补齐。
     */
    private void swapTo(int target) {
        while (target >= 0 && target < row.getChildCount() && target != dragIndex
                && dragChild.getParent() == row) {
            int to = target > dragIndex ? dragIndex + 1 : dragIndex - 1;
            row.removeViewAt(dragIndex);
            row.addView(dragChild, to);
            int from = dragIndex;
            dragIndex = to;
            dragChild.setTranslationX(lastX - grabOffset - dragChild.getLeft());
            if (listener != null) {
                listener.onSwap(from, to);
            }
        }
    }
    private void endDrag(boolean committed) {
        row.removeCallbacks(longPress);
        cancelEdgeTick();       // 抬手 / 取消 / 多指 / 残留：边滚一律就地停住
        edge.reset();
        View child = dragChild;
        boolean was = dragging;
        dragChild = null;
        dragIndex = -1;
        dragging = false;   // 位移归零：抬手与取消都不留残影
        if (child != null) {
            child.removeOnLayoutChangeListener(layoutFix);
            child.setTranslationX(0f);
        }
        ViewParent parent = row.getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(false);
        }
        if (was && listener != null) {
            listener.onDragEnd(committed);
        }
    }
    /** 按「拖起格的当前中心 x」求落点下标（中心包含法，宽度可不等）；恒在 [0,count-1]，count≤0 返回 -1。 */
    public static int indexAtCenter(int count, int[] leftAt, int[] rightAt, int centerX) {
        int best = count <= 0 ? -1 : 0;
        int bestGap = Integer.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            if (centerX >= leftAt[i] && centerX < rightAt[i]) {
                return i;
            }
            int gap = Math.abs(centerX - (leftAt[i] + rightAt[i]) / 2);
            if (gap < bestGap) {
                bestGap = gap;
                best = i;
            }
        }
        return best;
    }
    /** 就地换位：把 from 位元素移到 to 位；越界或 from == to 时原样返回、不做改动（返回 false）。 */
    public static <T> boolean moveInPlace(List<T> list, int from, int to) {
        if (list == null || from == to || from < 0 || to < 0
                || from >= list.size() || to >= list.size()) {
            return false;
        }
        list.add(to, list.remove(from));
        return true;
    }
}
