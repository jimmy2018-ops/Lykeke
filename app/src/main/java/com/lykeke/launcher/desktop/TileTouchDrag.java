package com.lykeke.launcher.desktop;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.designer.CardGrid;
import com.lykeke.launcher.designer.DesignerViewport;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;

import java.util.List;

/**
 *
 * 位置由用户直接拖出来，顺序不再是用户需要理解的概念，所以本类只做一件事：
 * 跟手把手指位置换算成起始格号，松手那一刻写进 {@link IDesignerController#setCol(int, int)}。
 *
 * 用户想点一下选中某张卡，手指歪一点卡片就跟着跑。现在按住不动满
 * {@link TileLongPressGate} 给的时长才算抓起；时长取平台值，不写死数字。
 *
 * <p><b>只认横向</b>：卡片带只有一行，纵向拖动没有落点可去。起拖判定与方向无关，
 * 起拖之后的落点只看 x，因此「长按之后上下蹭一下」不会把卡挪到别的格。
 *
 * <p><b>放平必须在写格号之前</b>：写格号会让模式视图重建卡片带，手里这个 View 可能已经
 * 不在树上，那时再归零缩放就落空了——下次进编辑态会看到一张「天生放大」的卡。
 *
 * <p><b>壁纸模式不走这条路</b>：壁纸模式的三行版式固定，拖动在那里仍是换顺序
 * （{@link TileReorderDrag}），宿主分流。
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 贴着 500 行门槛，
 * 而本段自带一套坐标系换算与状态机，塞进宿主必然超行。
 */
final class TileTouchDrag {

    private final IDesignerController controller;
    private final Rect bounds = new Rect();
    /** 长按判定（按住多久才算抓起）。 */
    private final TileLongPressGate press = new TileLongPressGate();
    /** 拿起态（放大 + 跟手位移 + 父链不裁剪）。 */
    private final TileDragLift lift = new TileDragLift();
    /** 已按满长按时长、正在真的拖：只有它为 true 时松手才会写格号。 */
    private boolean dragging;
    /** 按下已选中并进入待定态（还没按满长按时长，也可能永远不满）。 */
    private boolean pressed;
    /** 本轮是否真的拖过；{@link #down} 时清空。 */
    private boolean lastGestureDragged;
    /** 按下点（覆盖层坐标），用来量位移、以及算拖到了第几格。 */
    private float downX;
    private float downY;
    /** 被拖的那张卡在清单里的下标；{@code pressed} 时有效。 */
    private int dragIndex = -1;
    /** 拖动中实时算出的目标格号；松手时写它。 */
    private int targetCol = IDesignerController.COL_AUTO;

    /**
     * @param controller 设计器；为 null 时本类全程静默
     */
    TileTouchDrag(IDesignerController controller) {
        this.controller = controller;
    }

    /** 当前是否在拖（已按满长按时长）。 */
    boolean isDragging() {
        return dragging;
    }

    /** 拖动中算出的目标格号；没在拖时无意义。 */
    int targetCol() {
        return targetCol;
    }

    /**
     * 刚结束的这一轮手势是否真的拖过（在 {@code ACTION_UP} / {@code ACTION_CANCEL}
     * 之后有意义）。
     *
     * <p><b>为什么不能直接用 {@link #isDragging()}</b>：{@code up()} 会在返回前把
     * {@code dragging} 清掉，宿主在抬起那一刻问到的永远是 false——双击判定就会把
     * 「拖完松手」误当成一次点击。本方法记的是这一轮的事实，抬手后才复位。
     */
    boolean draggedLastGesture() {
        return lastGestureDragged;
    }

    /** 拿起中的卡片矩形（放大 + 跟随位移后的位置）；没在拖时返回 false。 */
    boolean liftBoundsInto(Rect out) {
        return lift.boundsInto(out);
    }

    /**
     * 处理一笔触摸事件。
     *
     * @param event   事件
     * @param desktop 磁贴容器（算几何用）
     * @param overlay 覆盖层（坐标系原点）
     * @return true 表示清单可能变了或需要重绘
     */
    boolean handle(MotionEvent event, ViewGroup desktop, View overlay) {
        if (controller == null) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return down(event, desktop, overlay);
            case MotionEvent.ACTION_MOVE:
                return move(event, desktop, overlay);
            case MotionEvent.ACTION_UP:
                return up(true);
            case MotionEvent.ACTION_CANCEL:
                return up(false);
            default:
                return false;
        }
    }

    /**
     * 按下：命中磁贴就选中，进入待定态（<b>先不起拖</b>，等长按时长）。
     *
     * <p>选中是必须的：用户在拖之前得先知道「拖的是哪一张」，而本工程的焦点环就画在选中项上。
     */
    private boolean down(MotionEvent event, ViewGroup desktop, View overlay) {
        int hit = tileIndexAt(event.getX(), event.getY(), desktop, overlay);
        if (hit < 0) {
            return false;
        }
        controller.selectTile(hit);
        downX = event.getX();
        downY = event.getY();
        dragging = false;
        pressed = true;
        dragIndex = hit;
        targetCol = IDesignerController.COL_AUTO;
        lastGestureDragged = false;
        press.press(event.getEventTime());
        return true;
    }

    /**
     * 长按到点了：不等手指再动，当场把卡拿起来。
     *
     * <p>由宿主的 {@code postDelayed} 调（见 {@link DesignerTouchRoute#armLongPress}）。
     * 与 {@link #ensureDragging} 共用 {@link #beginLift}，两条入口因此只有一份拿起逻辑。
     *
     * @param desktop 磁贴容器
     * @param overlay 覆盖层
     * @return true 表示这一刻确实拿起了某张卡
     */
    boolean arm(ViewGroup desktop, View overlay) {
        if (dragging || !pressed || dragIndex < 0) {
            return false;
        }
        return beginLift(desktop, overlay);
    }

    /** 是否有一笔按下还没升级成拖动（宿主据此决定要不要排长按延迟）。 */
    boolean isPressPending() {
        return pressed && !dragging;
    }

    /**
     * 移动 / 抬起前的一次性升级：<b>按满长按时长</b>才真正开始拖。
     *
     * @param now     当前时间（与按下事件同一基准）
     * @param desktop 磁贴容器（取被拿起卡的几何，供影子用）
     * @param overlay 覆盖层（取长按时长；同时作为裁剪链终点与几何原点）
     * @return true 表示此刻已进入拖动（或本来就在拖动）
     */
    private boolean ensureDragging(long now, ViewGroup desktop, View overlay) {
        if (dragging) {
            return true;
        }
        if (!pressed || dragIndex < 0) {
            return false;
        }
        if (!press.isDue(now, TileLongPressGate.timeoutOf(overlay))) {
            return false;                    // 还没按满：这一轮仍是一次点击
        }
        return beginLift(desktop, overlay);
    }

    /**
     * 真正拿起：置拖动标志、放大、记录裁剪链。
     *
     * @return true 表示确实拿起了（清单空 / 找不到那张卡时为 false，且不进拖动态）
     */
    private boolean beginLift(ViewGroup desktop, View overlay) {
        View card = tileView(desktop);
        if (card == null) {
            return false;
        }
        press.release();                     // 长按已兑现：本轮不再重复计时
        dragging = true;
        lift.lift(card, desktop, liftBase(desktop, overlay));
        return true;
    }

    /**
     * 拖动中：按手指位置算目标格号，同时跟手位移。
     *
     * <p>没进入拖动时什么都不做——位移不再能自己把卡拿起来，否则「按一下就歪了」的老问题
     * 会原样回来。这一轮仍然会被双击判定当成点击，符合预期。
     */
    private boolean move(MotionEvent event, ViewGroup desktop, View overlay) {
        if (!ensureDragging(event.getEventTime(), desktop, overlay)) {
            return false;
        }
        lift.moveBy(event.getX() - downX, event.getY() - downY);
        targetCol = colAt(event.getX(), desktop, overlay);
        return true;                         // 位移变了就要重画：影子每帧都跟着走
    }
    /** 松手：先放平（缩放归零），确认则写格号（写盘时机交给控制器），取消则只丢目标。 */
    private boolean up(boolean commit) {
        boolean wasDragging = dragging;
        lastGestureDragged = wasDragging;
        dragging = false;
        pressed = false;
        press.release();
        int index = dragIndex;
        int col = targetCol;
        dragIndex = -1;
        targetCol = IDesignerController.COL_AUTO;
        lift.clear();                        // 必须在 setCol 之前：写格号会重建卡片带
        if (!wasDragging) {
            return false;                    // 没按满就松手：这是一次点击，不动清单
        }
        if (commit && index >= 0 && col != IDesignerController.COL_AUTO) {
            controller.setCol(index, col);
        }
        return true;
    }

    /** 被拖那张卡的视图；取不到返回 null（缩放那一步自然跳过）。 */
    private View tileView(ViewGroup desktop) {
        List<TileConfig> tiles = controller.tiles();
        if (dragIndex < 0 || dragIndex >= tiles.size()) {
            return null;
        }
        return TileTagGeometry.find(desktop, tiles.get(dragIndex).id());
    }

    /** 被拖那张卡在覆盖层坐标系里的原始矩形；取不到时返回空矩形。 */
    private Rect liftBase(ViewGroup desktop, View overlay) {
        Rect base = new Rect();
        List<TileConfig> tiles = controller.tiles();
        if (dragIndex >= 0 && dragIndex < tiles.size()) {
            TileTagGeometry.boundsOf(desktop, overlay, tiles.get(dragIndex).id(), base);
        }
        return base;
    }

    /** 触摸点落在哪块磁贴上；没命中返回 -1。 */
    private int tileIndexAt(float x, float y, ViewGroup desktop, View overlay) {
        List<TileConfig> tiles = controller.tiles();
        for (int i = 0; i < tiles.size(); i++) {
            if (TileTagGeometry.boundsOf(desktop, overlay, tiles.get(i).id(), bounds)
                    && bounds.contains((int) x, (int) y)) {
                return i;
            }
        }
        return -1;
    }

    /**
     *
     * <p><b>为什么要公开这一条</b>：双击换大小（{@link TileDoubleTapCycle}）也要知道
     * 「这一下按在哪块卡上」，而它必须与拖动用<b>同一套</b>命中判定——各写一份就会出现
     * 「拖动认这块、双击认那块」的错配。控制器缺失时返回 -1，不抛。
     *
     * @param x       覆盖层坐标 x
     * @param y       覆盖层坐标 y
     * @param desktop 磁贴容器
     * @param overlay 覆盖层（坐标系原点）
     * @return 磁贴下标；没命中返回 -1
     */
    int indexAt(float x, float y, ViewGroup desktop, View overlay) {
        if (controller == null) {
            return -1;
        }
        return tileIndexAt(x, y, desktop, overlay);
    }

    /**
     * 手指位置换算成第几格。
     *
     * 把屏幕像素换成「基准 1280 宽下的第几格」，再用<b>这张卡自己的格数</b>钳到
     * 「放得进网格」的范围（见 {@link CardGrid#clampColForSpan(int, int)}）。
     * 走基准坐标之后同一个物理比例在 1280 / 1080 / 1024 上落到同一格。
     *
     * <p><b>为什么要按卡宽钳</b>：占 4 格的卡拖到第 4 格，右边缘到第 7 格就出了 6 格网格，
     * 后面自动排的卡被顶到第 8 格，整条带会被判成「超出网格」而整体等比压缩——
     * 用户只是拖了一张卡，所有卡却一起缩水了。
     *
     * @return 起始格号；容器没布局时返回自动值（不猜）
     */
    private int colAt(float x, ViewGroup desktop, View overlay) {
        if (desktop == null || overlay == null || desktop.getWidth() <= 0) {
            return IDesignerController.COL_AUTO;
        }
        int[] containerLocation = new int[2];
        int[] selfLocation = new int[2];
        desktop.getLocationInWindow(containerLocation);
        overlay.getLocationInWindow(selfLocation);
        float localX = x - (containerLocation[0] - selfLocation[0]);
        // 容器宽度就是可用宽度：卡片带铺满内容区，因此屏幕宽直接用容器宽即可，
        // 不必再问一次窗口尺寸（覆盖层与容器同属一屏，两者宽度一致）。
        DesignerViewport viewport = DesignerViewport.of(desktop.getWidth(), desktop.getHeight());
        int cell = viewport.cellAt(Math.round(localX), CardGrid.CELLS);
        return CardGrid.clampColForSpan(cell, spanOfDragged());
    }

    /** 正在拖的那张卡占几格；没有可拖的卡时按 1 格算。 */
    private int spanOfDragged() {
        List<TileConfig> tiles = controller.tiles();
        if (dragIndex < 0 || dragIndex >= tiles.size()) {
            return 1;
        }
        return tiles.get(dragIndex).spanOf();
    }
}
