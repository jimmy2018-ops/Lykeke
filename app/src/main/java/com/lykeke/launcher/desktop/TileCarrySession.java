package com.lykeke.launcher.desktop;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.designer.TileRowCursor;
import com.lykeke.launcher.designer.TileRowRules;

import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 顶在 500 行上限上，
 * 而搬移段自带一份光标状态、一套按键分派、一段落点提示绘制，塞进宿主必然超行。
 * 抽出来也正好让「搬移」这件事只有一个地方可改。
 *
 * <p><b>两段互斥</b>：没拿起时方向键归宿主（选磁贴 / 换位）；拿起后整个方向键都归本类，
 * 宿主据此把按键分派进来。拿起期间清单<b>一个字不动</b>——只在确认放下那一刻调一次
 * {@link IDesignerController#moveTileToRow(int, int, int)}，所以返回键取消是零成本的。
 *
 * <p><b>落点提示</b>：在光标所在的「行内第 position 块」左边缘画一道 {@value #BAR_DP}dp 竖条，
 * 高度取那一行的真实磁贴高度，用户一眼能看出要插进哪一行、插在谁前面。
 * 颜色取 {@code R.color.focus_border}，与选中框同一个强调色，不新增颜色资源。
 *
 * <p>不落盘、不读存储、不碰 SharedPreferences：落位与持久化都在 domain 层。
 */
final class TileCarrySession {

    /** 落点竖条宽度（dp）。 */
    private static final float BAR_DP = 6f;

    private final IDesignerController controller;

    /** 落点光标；null 表示没在搬移。 */
    private TileRowCursor cursor;

    /** 被拿起磁贴的下标；{@code cursor} 非 null 时有效。 */
    private int carriedIndex = -1;

    /**
     * @param controller 设计器；为 null 时本类全程静默（不进入搬移段）
     */
    TileCarrySession(IDesignerController controller) {
        this.controller = controller;
    }

    /** 当前是否在搬移段。 */
    boolean isCarrying() {
        return cursor != null;
    }

    /**
     * 拿起当前选中的磁贴。
     *
     * <p>起手光标落在磁贴自己原来的行与行内位置：第一下方向键就能看到落点提示，
     * 用户不必猜「现在选的是哪」。
     *
     * @return true 表示进入了搬移段；没选中或清单为空时为 false
     */
    boolean begin() {
        if (controller == null) {
            return false;
        }
        int index = controller.selectedIndex();
        if (index < 0 || index >= controller.tiles().size()) {
            return false;
        }
        carriedIndex = index;
        cursor = TileRowCursor.initial(rows(), index);
        return true;
    }

    /**
     * 方向键推进落点。
     *
     * @return true 表示光标确实动了（宿主据此决定是否重绘）
     */
    boolean move(TileRowCursor.Move move) {
        if (cursor == null) {
            return false;
        }
        TileRowCursor next = cursor.move(rows(), TileRowRules.rowCount(controller.currentMode()), move);
        if (next == cursor) {
            return false;
        }
        cursor = next;
        return true;
    }

    /**
     * 直接指定落点（触摸拖动用）。
     *
     * <p>与方向键的 {@link #move(TileRowCursor.Move)} 写同一份光标：两条输入路径
     * 因此不可能对「能摆到哪一行」有两套说法。
     *
     * @return true 表示光标确实变了（宿主据此决定是否重绘）
     */
    boolean aimAt(int row, int position) {
        if (cursor == null || controller == null) {
            return false;
        }
        TileRowCursor next = cursor.aim(rows(),
                TileRowRules.rowCount(controller.currentMode()), row, position);
        if (next == cursor) {
            return false;
        }
        cursor = next;
        return true;
    }

    /**
     * 确认键放下：把拿起的磁贴搬到光标处。
     *
     * <p>「拿起来又放回原处」也是合法意图，不该强迫用户再按一次返回键——控制器对
     * 「位置没变」自己会静默返回，本类只负责收尾。
     */
    void drop() {
        if (cursor == null) {
            return;
        }
        int index = carriedIndex;
        int row = cursor.row();
        int position = cursor.position();
        clear();
        if (index >= 0) {
            controller.moveTileToRow(index, row, position);
        }
    }

    /** 取消拿起：清单一个字没动，只清光标。 */
    void cancel() {
        clear();
    }

    private void clear() {
        cursor = null;
        carriedIndex = -1;
    }

    /** 当前清单的行号数组；控制器缺失时给空数组。 */
    private int[] rows() {
        if (controller == null) {
            return new int[0];
        }
        return TileRowRules.resolveRows(controller.currentMode(), controller.tiles());
    }

    /**
     * 画落点提示。
     *
     * @param canvas       画布
     * @param paint        已配好颜色的画笔（由调用方复用）
     * @param desktop      磁贴容器，用来取真实几何
     * @param overlay      覆盖层，坐标系原点
     * @param density      屏幕密度
     * @param scratch      复用的矩形（避免每次重绘都 new）
     */
    void drawDropHint(Canvas canvas, Paint paint, android.view.ViewGroup desktop,
                      android.view.View overlay, float density, Rect scratch) {
        if (cursor == null || controller == null) {
            return;
        }
        List<TileConfig> tiles = controller.tiles();
        int[] rows = TileRowRules.resolveRows(controller.currentMode(), tiles);
        int count = TileRowRules.countInRow(rows, cursor.row());
        if (count <= 0) {
            return;                          // 目标行空了：没有可参照的磁贴，不画误导性的条
        }
        int at = TileRowRules.indexInRow(rows, cursor.row(),
                Math.min(cursor.position(), count - 1));
        if (at < 0 || at >= tiles.size()
                || !TileTagGeometry.boundsOf(desktop, overlay, tiles.get(at).id(), scratch)) {
            return;
        }
        float barWidth = Math.max(1f, BAR_DP * density);
        RectF bar = new RectF(scratch.left, scratch.top, scratch.left + barWidth, scratch.bottom);
        canvas.drawRoundRect(bar, barWidth / 2f, barWidth / 2f, paint);
    }
}
