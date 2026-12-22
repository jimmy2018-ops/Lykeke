package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 *
 * <hr>
 * <p><b>为什么需要一个新的 ViewGroup</b>：现有的卡片行是横向 {@code LinearLayout}——
 * 它只能把子视图排成一排，多出来的挤出去（既看不见也摸不到，这一带没有横向滚动）。
 * 「每行 2 张、多出来的换到下一行」这件事 {@code LinearLayout} 在竖向上做不到，
 * 必须自己量自己排。
 *
 * <p><b>1 列时不走本类</b>：宿主的 1 列档仍用原来那条横向 {@code LinearLayout}，
 * 因此出厂版式逐像素不变；本类只在 2 列档被换上（{@link #columns()} 为
 * {@link TileColumnGrid#ONE} 时它按单列铺，也照常工作，只是宿主不用它）。
 *
 * <p><b>三条坐标口径同出一源</b>（见 {@link TileColumnGrid}）：
 * <ol>
 *   <li><b>网格落位</b>：{@link #onLayout} 按列号与排号摆；</li>
 *   <li><b>拖动命中</b>：{@link #indexAt} 是反查，与落位用同一份 {@code cellWidth} /
 *       {@code topOffset}；</li>
 *   <li><b>长按拖拽重排</b>：拖动层问的就是 {@link #indexAt}，所以「拖到第二排第一个」
 *       不会掉回第一排（那正是「只改视觉不改命中」的典型症状）。</li>
 * </ol>
 *
 * <p><b>只改坐标，不改数据顺序</b>：子视图的先后就是配置里的顺序，本类<b>从不重排子视图</b>
 * ——切列数只是重新算一遍位置。因此切档不会丢卡，也不会打乱用户的排序。
 *
 * <p>不读配置、不落盘、不认识焦点与动效。
 */
public class TileColumnBand extends ViewGroup {

    /** 间距（px）：与卡片之间那一档 {@code card_spacing} 同源，由宿主注入。 */
    private final int gapPx;

    /** 每行几张，见 {@link TileColumnGrid}。 */
    private int columns = TileColumnGrid.DEFAULT;

    /** 本次布局算出的列宽与排高（px），{@link #onMeasure} 算一次、{@link #onLayout} 直接用。 */
    private int cellWidth;
    private int cellHeight;

    public TileColumnBand(Context context) {
        this(context, null);
    }

    public TileColumnBand(Context context, AttributeSet attrs) {
        super(context, attrs);
        gapPx = context == null ? 0
                : Math.round(context.getResources().getDimension(com.lykeke.launcher.R.dimen.card_spacing));
    }

    /**
     * 设每行几张并重排。
     *
     * <p>非法值先收敛（{@link TileColumnGrid#clamp}）；与当前值相同时不白排一次。
     *
     * @param columns 目标列数
     */
    void setColumns(int columns) {
        int safe = TileColumnGrid.clamp(columns);
        if (safe == this.columns) {
            return;
        }
        this.columns = safe;
        requestLayout();
    }

    /** 当前每行几张。 */
    int columns() {
        return columns;
    }

    /** 本带里现有几张卡。 */
    int cardCount() {
        return getChildCount();
    }

    /** 间距（px）。 */
    int gap() {
        return gapPx;
    }

    /**
     * 第 {@code index} 张卡落在第几列。
     *
     * @param index 子视图下标
     * @return 列号
     */
    int columnOf(int index) {
        return TileColumnGrid.columnOf(index, columns);
    }

    /**
     * 第 {@code index} 张卡落在第几排。
     *
     * @param index 子视图下标
     * @return 排号
     */
    int gridRowOf(int index) {
        return TileColumnGrid.gridRowOf(index, columns);
    }

    /**
     * 命中反查：带内坐标 {@code (x, y)} 该把卡插到第几位的<b>前面</b>。
     *
     * <p>入参是<b>相对本带左边缘 / 上边缘</b>的像素；调用方负责把屏幕坐标换算过来
     * （{@link #indexAtInWindow} 是现成的那一步）。
     *
     * @param x 带内横坐标
     * @param y 带内纵坐标
     * @return 0 ~ {@link #cardCount()}；带里没有卡时返回 0
     */
    int indexAt(float x, float y) {
        return TileColumnGrid.indexAt(x, y, getChildCount(), columns,
                getWidth(), cellHeight, gapPx);
    }

    /**
     * 命中反查（屏幕坐标版）：按本带在窗口里的位置换算到带内坐标。
     *
     * @param windowX 窗口横坐标
     * @param windowY 窗口纵坐标
     * @return 0 ~ {@link #cardCount()}
     */
    int indexAtInWindow(float windowX, float windowY) {
        int[] location = new int[2];
        getLocationInWindow(location);
        return indexAt(windowX - location[0], windowY - location[1]);
    }

    /**
     * 带内坐标落在第几排。
     *
     * @param y 带内纵坐标
     * @return 排号，恒在现有排数范围内
     */
    int gridRowAt(float y) {
        return TileColumnGrid.gridRowOfAt(y, cellHeight, columns, gapPx, getChildCount());
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int count = getChildCount();
        int rows = TileColumnGrid.gridRows(count, columns);
        cellWidth = TileColumnGrid.cellWidth(width, columns, gapPx);
        cellHeight = rows <= 0 ? 0 : Math.max(0, (height - gapPx * (rows - 1)) / rows);
        for (int i = 0; i < count; i++) {
            getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(Math.max(0, cellWidth), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.max(0, cellHeight), MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(resolveSize(width, widthMeasureSpec),
                resolveSize(TileColumnGrid.bandHeight(count, cellHeight, columns, gapPx),
                        heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        int count = getChildCount();
        int rows = TileColumnGrid.gridRows(count, columns);
        int cellW = TileColumnGrid.cellWidth(width, columns, gapPx);
        int cellH = rows <= 0 ? 0 : Math.max(0, (height - gapPx * (rows - 1)) / rows);
        cellWidth = cellW;
        cellHeight = cellH;
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            int x = TileColumnGrid.leftOffset(i, width, columns, gapPx);
            int y = TileColumnGrid.topOffset(i, cellH, columns, gapPx);
            child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
        }
    }

    /** 一块磁贴的摆放参数：宽高由本带统一给，因此这里只占位、不写尺寸。 */
    static LayoutParams paramsFor() {
        return new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
    }
}
