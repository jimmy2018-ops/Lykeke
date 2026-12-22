package com.lykeke.launcher.desktop;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.designer.IDesignerController;

/**
 *
 * <p><b>为什么抽出来</b>：覆盖层顶在 500 行门槛上，而「这一笔触摸该走哪条路」本身是一小段
 * 完整的判定，塞回宿主必然超行。抽出来之后两条拖动路径与双击判定都只在这一个地方选，
 * 不会出现「宿主认这条、拖动认那条」的错配。
 *
 * <p><b>两种拖动语义按当前编辑模式分流</b>：
 * <ul>
 *   <li><b>车辆模式有网格</b>：横向拖到哪格就放哪格（{@link TileTouchDrag}），
 *       位置由用户直接拖出来；</li>
 *   <li><b>壁纸模式三行版式固定</b>：拖动只能换顺序（{@link TileReorderDrag}）。</li>
 * </ul>
 * 分流点只在这里一处，两条路径不会互相影响——这是「壁纸模式不许被车辆模式的新逻辑影响」
 * 这条验收项在代码层面的落点。
 *
 * 空白不是可双击的对象（见 {@link TileDoubleTapCycle#onAction}）。
 */
final class DesignerTouchRoute {

    /** 车辆模式：拖到哪格就放哪格。 */
    private TileTouchDrag gridDrag = new TileTouchDrag(null);

    /** 壁纸模式：拖动换顺序。 */
    private TileReorderDrag reorderDrag = new TileReorderDrag(null, null);

    /** 双击换大小判定。 */
    private final TileDoubleTapCycle doubleTap = new TileDoubleTapCycle();

    private IDesignerController controller;
    private TileCarrySession carry;

    /**
     * 绑定控制器与共用的搬移段。
     *
     * @param controller 设计器；null 时两条拖动路径全程静默
     * @param carry      搬移段（壁纸模式的拖动落位出口）
     */
    void bind(IDesignerController controller, TileCarrySession carry) {
        this.controller = controller;
        this.carry = carry;
        this.gridDrag = new TileTouchDrag(controller);
        this.reorderDrag = new TileReorderDrag(controller, carry);
        this.doubleTap.clear();            // 控件换了：旧连击链上的下标不再指向同一块磁贴
    }

    /**
     *
     * <p><b>为什么注入到这条路由而不是两条拖动各自持有</b>：网格带只影响壁纸模式那条路
     * （车辆模式本来就有自己的网格），路由才是「按模式分流」的地方；
     * 放在这里，两条路径不可能各拿到一个不同的带子。
     *
     * @param band 网格带；null 表示回到单列命中口径
     */
    void setGridBand(TileColumnBand band) {
        reorderDrag.setGrid(band);
    }

    /**
     * 处理一笔触摸事件。
     *
     * @param event   事件
     * @param desktop 磁贴容器（算几何用）
     * @param overlay 覆盖层（坐标系原点）
     * @return true 表示这一下构成一次「双击换大小」，宿主据此重绘
     */
    boolean handle(MotionEvent event, ViewGroup desktop, View overlay) {
        if (controller == null) {
            return false;
        }
        int action = event.getActionMasked();
        int hit = action == MotionEvent.ACTION_DOWN
                ? hitIndexAt(event.getX(), event.getY(), desktop, overlay) : -1;
        boolean grid = isGridMode();
        if (grid) {
            gridDrag.handle(event, desktop, overlay);
        } else {
            reorderDrag.handle(event, desktop, overlay);
        }
        // 拖动在越过 slop 起才算，而抬起那一刻 isDragging() 已被清掉——
        // 直接用会把「拖完松手」误判成一次点击，所以问 draggedLastGesture()。
        boolean dragged = grid ? gridDrag.draggedLastGesture() : reorderDrag.draggedLastGesture();
        return doubleTap.onAction(action, event.getEventTime(), hit, dragged);
    }

    /**
     * 此刻是否正拿着某张卡（含刚按满长按的那一帧）。
     *
     * <p>宿主拿它决定要不要重绘：拿起、跟手位移、影子跟着走，三件事都发生在
     * {@link #handle} 内部，而那条路只在「双击换大小」时才返回 true。
     * 没有这一条，卡片放大之后就不再跟手了——手指在动，画面是静的。
     */
    boolean isDragActive() {
        if (controller == null) {
            return false;
        }
        return isGridMode() ? gridDrag.isDragging() : reorderDrag.isDragging();
    }

    /** 当前编辑模式是否走网格（车辆模式有网格，壁纸模式没有）。 */
    private boolean isGridMode() {
        return controller.currentMode() == IDesignerController.MODE_VEHICLE;
    }

    /**
     *
     * <p><b>为什么要一个单独的「到点」入口</b>：长按的核心体验是「按住不动，卡片自己浮起来」。
     * 只在 {@code ACTION_MOVE} 里判时长的话，用户按住不动就永远不会收到任何事件——
     * 卡片浮不起来，得等手指动一下才「突然」放大，看着像是慢半拍。
     * 宿主用一个 {@code postDelayed} 到点调本方法，起拖那一帧就重绘。
     *
     * @param desktop 磁贴容器
     * @param overlay 覆盖层（坐标系原点）
     * @return true 表示确实拿起了一张卡
     */
    boolean armLongPress(ViewGroup desktop, View overlay) {
        if (controller == null) {
            return false;
        }
        return isGridMode() ? gridDrag.arm(desktop, overlay) : reorderDrag.arm(desktop, overlay);
    }

    /** 是否有一笔按下正等着长按到点（宿主据此决定要不要排那一次延迟）。 */
    boolean isPressPending() {
        if (controller == null) {
            return false;
        }
        return isGridMode() ? gridDrag.isPressPending() : reorderDrag.isPressPending();
    }

    /**
     * 正在被拿着的那张卡的矩形（放大 + 跟随手指之后的位置）。
     *
     * <p><b>为什么由路由给出而不是宿主各问一次</b>：拿起态归两条拖动路径各自持有，
     * 而覆盖层画影子时并不知道当前是哪种模式。路由本来就是「按模式分流」的唯一地方，
     * 把它做成一个出口，宿主那句 {@code onDraw} 就不必再判一次模式。
     *
     * @param out 结果矩形
     * @return true 表示此刻确实有卡片被拿着（宿主据此画影子）
     */
    boolean liftBoundsInto(android.graphics.Rect out) {
        return controller != null
                && (isGridMode() ? gridDrag.liftBoundsInto(out) : reorderDrag.liftBoundsInto(out));
    }

    /** 按下点命中的磁贴下标；两条拖动路径共用同一套命中判定。 */
    int hitIndexAt(float x, float y, ViewGroup desktop, View overlay) {
        return isGridMode()
                ? gridDrag.indexAt(x, y, desktop, overlay)
                : reorderDrag.indexAt(x, y, desktop, overlay);
    }

    /**
     *
     * <p>取平台值而不是写死像素：车机触摸屏比手机滞涩，写死一个阈值在颠簸路面上
     * 会把「划一下」判成点击。取不到（JVM 单测的空壳 android.jar 返回 0）时按 8dp 兜底。
     *
     * @param view 取 Context 与密度；为 null 时按 {@code 8}
     */
    float slopPx(View view) {
        if (view == null) {
            return 8f;
        }
        int slop = android.view.ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        if (slop > 0) {
            return slop;
        }
        float density = view.getResources() == null ? 1f
                : view.getResources().getDisplayMetrics().density;
        return 8f * (density > 0f ? density : 1f);
    }
}
