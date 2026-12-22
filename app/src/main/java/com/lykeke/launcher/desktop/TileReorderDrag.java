package com.lykeke.launcher.desktop;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.designer.TileRowRules;

import java.util.List;

/**
 *
 * <p><b>为什么壁纸模式仍是「换顺序」</b>：壁纸模式的版式是三行各司其职
 * （上排大卡位 / 下排大卡 / 小卡行），行与区间由 XML 与尺寸档定，拖动改不了「在第几格」——
 * 那里没有网格。把它也改成定格号只会得到一个改不动的位置，等于骗人。
 * 车辆模式才是网格化的地方（见 {@link TileTouchDrag}）。
 *
 * <p><b>与按键路径共用同一个出口</b>：本类经 {@link TileCarrySession} 维护落点光标、
 * 调 {@link IDesignerController#moveTileToRow(int, int, int)} 落位，与方向键搬移段
 * 完全同一条路，因此<b>不可能</b>对「能摆到哪一行」有两套说法。
 *
 * 点一下选中卡片很容易变成「顺手挪了位置」。现在按住不动到点才拿起，
 * 拿起时卡片放大 1.1 倍（{@link TileDragLift}）——用户从视觉上就知道「现在拿着了」。
 *
 * <p><b>拖动期间不动清单</b>：只推光标，松手那一次才真的搬——中途反悔（系统发
 * {@code ACTION_CANCEL}）零成本丢弃。
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 顶在 500 行上限上，
 * 而本段自带一套坐标系换算与状态机，塞进宿主必然超行。
 */
final class TileReorderDrag {

    private final IDesignerController controller;
    private final TileCarrySession carry;
    private final Rect bounds = new Rect();
    /** 被拿着那块卡的原位（落下判定用它，不用它被拖走后的位置）。 */
    private final Rect liftedBase = new Rect();
    /** 长按判定（按住多久才算抓起）。 */
    private final TileLongPressGate press = new TileLongPressGate();
    /** 拿起态（放大 + 跟手位移 + 父链不裁剪）。 */
    private final TileDragLift lift = new TileDragLift();

    /**
     *
     * <p>为 null 表示单列档——那时仍按「该行每块的水平中线」判位置，与加本功能之前一致。
     * 由宿主在编辑态绑定桌面容器时注入（见 {@link #setGrid}）。
     */
    private TileColumnBand grid;
    /** 已按满长按时长、正在真的搬：只有它为 true 时 {@code ACTION_UP} 才会落位。 */
    private boolean dragging;
    /** 按下已选中并进入待定态（还没按满长按时长，也可能永远不满）。 */
    private boolean pressed;
    /** 刚结束的这一轮是否真的搬过；{@link #down} 时清空。 */
    private boolean lastGestureDragged;
    /** 按下点（覆盖层坐标），用来算跟手位移。 */
    private float downX;
    private float downY;
    /** 被拿起磁贴的下标；{@code pressed} 时有效。 */
    private int dragIndex = -1;

    /**
     * @param controller 设计器；为 null 时本类全程静默
     * @param carry      搬移段（共用的光标与落位出口）
     */
    TileReorderDrag(IDesignerController controller, TileCarrySession carry) {
        this.controller = controller;
        this.carry = carry;
    }

    /** 当前是否在拖（已按满长按时长）。 */
    boolean isDragging() {
        return dragging;
    }

    /**
     *
     * <p><b>为什么由宿主注入而不是本类自己 findViewById</b>：网格带是
     * {@link WallpaperModeView} 内部建出来的容器，本类不认识那个视图的层数；
     * 而「哪个容器是网格带」本来就是宿主才知道的事实。单列档传 null，老路径原样。
     *
     * @param band 网格带；null 表示回到单列命中口径
     */
    void setGrid(TileColumnBand band) {
        this.grid = band;
    }

    /** 刚结束的这一轮手势是否真的搬过（抬起之后才有意义，理由见 {@link #up(boolean)}）。 */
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
        if (controller == null || carry == null) {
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

    /** 按下：命中磁贴就选中，进入待定态（<b>先不起拖</b>，等长按时长）。 */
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
        lastGestureDragged = false;
        press.press(event.getEventTime());
        return true;
    }

    /**
     * 长按到点了：不等手指再动，当场把卡拿起来。
     *
     * <p>由宿主的 {@code postDelayed} 调（见 {@link DesignerTouchRoute#armLongPress}）。
     * 与 {@link #ensureDragging} 共用 {@link #beginLift}，两条入口只有一份拿起逻辑。
     *
     * @param desktop 磁贴容器
     * @param overlay 覆盖层
     * @return true 表示这一刻确实拿起了某张卡
     */
    boolean arm(ViewGroup desktop, View overlay) {
        if (dragging || !pressed) {
            return false;
        }
        return beginLift(desktop, overlay);
    }

    /** 是否有一笔按下还没升级成拖动（宿主据此决定要不要排长按延迟）。 */
    boolean isPressPending() {
        return pressed && !dragging;
    }

    /**
     * 移动 / 抬起前的一次性升级：<b>按满长按时长</b>才真正开始搬。
     *
     * @param now     当前时间（与按下事件同一基准）
     * @param desktop 磁贴容器（被拿起卡的几何与裁剪链）
     * @param overlay 覆层（取长按时长、坐标系原点）
     * @return true 表示此刻已进入拖动（或本来就在拖动）
     */
    private boolean ensureDragging(long now, ViewGroup desktop, View overlay) {
        if (dragging) {
            return true;
        }
        if (!pressed) {
            return false;
        }
        if (!press.isDue(now, TileLongPressGate.timeoutOf(overlay))) {
            return false;
        }
        return beginLift(desktop, overlay);
    }

    /**
     * 真正拿起：开搬移段、放大、记录裁剪链。
     *
     * @return true 表示确实拿起了（清单空 / 没选中时为 false，且不进拖动态）
     */
    private boolean beginLift(ViewGroup desktop, View overlay) {
        if (!carry.begin()) {
            pressed = false;                 // 拿不起来：这一轮不再升级
            return false;
        }
        if (tileView(desktop) == null) {
            carry.cancel();
            pressed = false;
            return false;
        }
        press.release();
        dragging = true;
        lift.lift(tileView(desktop), desktop, baseOf(desktop, overlay));
        return true;
    }

    /** 拖动中：把手指位置跟手映射成位移，并按落点挑行与行内位置。 */
    private boolean move(MotionEvent event, ViewGroup desktop, View overlay) {
        if (!ensureDragging(event.getEventTime(), desktop, overlay)) {
            return false;
        }
        lift.moveBy(event.getX() - downX, event.getY() - downY);
        // 两条都落在同一个出口 carry.aimAt(...)，因此不会对「能摆到哪」有两套说法。
        if (grid != null && grid.getParent() != null) {
            int position = gridSpacePosition(event.getX(), event.getY(), desktop, overlay);
            if (position < 0) {
                return true;                 // 拖到带子之外：保持上一帧落点，影子还在跟手
            }
            carry.aimAt(carriedRow(), position);
            return true;
        }
        int row = rowAt(event.getX(), event.getY(), desktop, overlay);
        if (row < 0) {
            return true;                     // 拖到空白处：保持上一帧落点，但影子还在跟手
        }
        int position = positionAt(row, event.getX(), desktop, overlay);
        carry.aimAt(row, position);
        return true;
    }

    /**
     * 网格档下「落点属于哪一行」。
     *
     * <p>网格带里的卡全归同一个容器，而 {@link TileCarrySession} 的落点仍是「行 + 行内位置」
     * 这个二元组。这里把它折成 {@link TileRowRules#ROW_MAIN}（大卡行）：网格带在版式层
     * 就是「一行」，行内位置由带子按排 + 列算出的序号表达。
     */
    private static int carriedRow() {
        return TileRowRules.ROW_MAIN;
    }

    /**
     * 多列档下的落点：屏幕坐标 → 网格带内的「第几个位置之前」。
     *
     * <p>带子只认自己的子视图顺序，因此排号与列号都由 {@link TileColumnBand} 一次算出，
     * 本类不做第二遍坐标算术（那正是「视觉改了、命中没改」的病灶）。
     *
     * @return 0 ~ 卡数；拖到带子之外返回 -1
     */
    private int gridSpacePosition(float x, float y, ViewGroup desktop, View overlay) {
        if (grid == null || overlay == null) {
            return -1;
        }
        int[] bandLocation = new int[2];
        int[] overlayLocation = new int[2];
        grid.getLocationInWindow(bandLocation);
        overlay.getLocationInWindow(overlayLocation);
        float localX = x - (bandLocation[0] - overlayLocation[0]);
        float localY = y - (bandLocation[1] - overlayLocation[1]);
        if (localX < 0f || localY < 0f
                || localX > grid.getWidth() || localY > grid.getHeight()) {
            return -1;
        }
        return grid.indexAt(localX, localY);
    }

    /** 松手：先放平，确认则落位（写盘时机交给控制器），取消则只丢光标。 */
    private boolean up(boolean commit) {
        boolean wasDragging = dragging;
        lastGestureDragged = wasDragging;
        dragging = false;
        pressed = false;
        press.release();
        dragIndex = -1;
        lift.clear();                        // 必须在 drop 之前：落位会重建卡片带
        if (!wasDragging) {
            return false;                    // 按一下没动：这是一次点击，不动清单
        }
        if (commit) {
            carry.drop();
        } else {
            carry.cancel();
        }
        return true;
    }

    /** 被拿起那张卡的视图；取不到返回 null。 */
    private View tileView(ViewGroup desktop) {
        List<TileConfig> tiles = controller.tiles();
        if (dragIndex < 0 || dragIndex >= tiles.size()) {
            return null;
        }
        return TileTagGeometry.find(desktop, tiles.get(dragIndex).id());
    }

    /** 被拿起那张卡在覆盖层坐标系里的原始矩形。 */
    private Rect baseOf(ViewGroup desktop, View overlay) {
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
     * 触摸点命中的磁贴下标（包内可见，双击判定与拖动共用同一套命中判定）。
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
     * 触摸点所在的行。
     *
     * <p>判定按「该行任意一块磁贴的矩形是否罩住手指」：上排与下排可能同高、横向错开，
     * 只看 y 会把上排右侧的空白算进上排。
     *
     * <p><b>被拿着那块用它的原位判</b>：卡片拿起后我们给它设了位移与放大，
     * {@code getLocationInWindow} 会把这些变换算进去——按现状取几何的话，被拖的卡
     * 永远罩着手指，落点就永远算回它自己原来的地方（「怎么拖都掉回原位」）。
     * 因此那一块改用 {@link TileDragLift#baseInto} 拿拿起前的矩形。
     *
     * @return 行号；没落在任何一行上返回 -1
     */
    private int rowAt(float x, float y, ViewGroup desktop, View overlay) {
        List<TileConfig> tiles = controller.tiles();
        int[] rows = TileRowRules.resolveRows(controller.currentMode(), tiles);
        boolean liftedDrawn = lift.baseInto(liftedBase);
        for (int i = 0; i < tiles.size() && i < rows.length; i++) {
            if (!boundsFor(i, tiles, desktop, overlay, liftedDrawn)
                    || !bounds.contains((int) x, (int) y)) {
                continue;
            }
            return rows[i];
        }
        return -1;
    }

    /**
     * 触摸点在目标行内的第几位：按该行每块磁贴的水平中线判定，落在谁左半边就插到谁前面。
     *
     * @return 行内位置；该行一块都没布局时返回 0（插到行首）
     */
    private int positionAt(int row, float x, ViewGroup desktop, View overlay) {
        List<TileConfig> tiles = controller.tiles();
        int[] rows = TileRowRules.resolveRows(controller.currentMode(), tiles);
        boolean liftedDrawn = lift.baseInto(liftedBase);
        int position = 0;
        for (int i = 0; i < tiles.size() && i < rows.length; i++) {
            if (rows[i] != row || !boundsFor(i, tiles, desktop, overlay, liftedDrawn)) {
                continue;
            }
            if (x < bounds.centerX()) {
                return position;
            }
            position++;
        }
        return position;
    }

    /**
     * 取第 i 块磁贴用于落点判定的矩形。
     *
     * @param index       磁贴下标
     * @param tiles       当前清单
     * @param desktop     磁贴容器
     * @param overlay     覆盖层（坐标系原点）
     * @param liftedDrawn {@link #liftedBase} 本轮是否已填好
     * @return true 表示取到了几何（结果写进 {@link #bounds}）
     */
    private boolean boundsFor(int index, List<TileConfig> tiles, ViewGroup desktop, View overlay,
                              boolean liftedDrawn) {
        if (liftedDrawn && index == dragIndex) {
            bounds.set(liftedBase);
            return true;
        }
        return TileTagGeometry.boundsOf(desktop, overlay, tiles.get(index).id(), bounds);
    }
}
