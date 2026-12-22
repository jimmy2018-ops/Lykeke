package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.CardGrid;

/**
 * 车辆模式的卡片带：一条横向带，每张卡的<b>起点与宽度</b>都由用户自己定（UI 表现层）。
 *
 * 切档只改了覆盖层上那个「1×1 / 2×1 / 2×2」小标签，卡片外观一个像素没动。
 * 宽度算法搬进本类之后，「格号 / 格数 → 像素」只有一个地方可改，模式视图只负责按顺序挂卡。
 *
 * {@code col} 与占几格 {@code span}；起点与宽度都直接由用户拖出来 / 双击切出来。
 * 老的三档尺寸按 2 倍换算成格数（{@link com.lykeke.launcher.designer.TileConfig#spanOfSize(int)}），
 *
 * <p><b>两条排布规则</b>：
 * <ol>
 *   <li>卡加起来<b>不超过 6 格</b>：按格宽给宽度，右边的空间<b>空着不铺</b>——
 *       所以一张占 1 格的卡只占整行 1/6，右侧明显留白，一眼看得出格数真的变了；</li>
 *   <li>卡加起来<b>超过 6 格</b>：按格数等比压缩。压完仍铺满整行、不丢卡，
 *       格数差依然可辨。不能直铺的理由很实在：这一行没有横向滚动，
 *       多出来的宽度既看不见也摸不到。</li>
 * </ol>
 *
 * <p><b>为什么自己算宽高而不用 layout_weight</b>：权重只能「把剩余空间分完」，
 * 表达不了「只占 1/6、剩下 5/6 空着」这件事。自己量自己排，一次布局就到位，
 * 也不需要在父容器的 onLayout 里回头改子视图参数（那会触发第二轮布局）。
 *
 * <p><b>碰撞调整不在这里</b>：哪张卡被挤到哪一格是 {@link CardGrid#resolveCols(int[], int[])}
 * 算的（纯函数，控制器按方向键移格也用同一份）。本类只认「已经解好的格号」，不重复推导——
 * 两处各推一遍必然会有一天算出两个答案。
 *
 * <p><b>只做排布</b>：不读配置、不落盘、不认识焦点。
 */
public class VehicleCardBand extends ViewGroup {

    static final int BAND_CELLS = CardGrid.CELLS;

    /** 每张卡解好的起始格号，顺序即从左到右。 */
    private int[] startCells = new int[0];

    /** 每张卡占几格，与 {@link #startCells} 等长。 */
    private int[] spans = new int[0];

    /** 本次布局算出的每张卡宽度（px），onMeasure 算一次、onLayout 直接用。 */
    private int[] laidWidths = new int[0];

    /** 本次布局算出的每张卡左边缘（px），与 {@link #laidWidths} 等长。 */
    private int[] laidLefts = new int[0];

    private final int gapPx;

    public VehicleCardBand(Context context) {
        this(context, null);
    }

    public VehicleCardBand(Context context, AttributeSet attrs) {
        super(context, attrs);
        gapPx = Math.round(context.getResources().getDimension(R.dimen.card_spacing));
    }

    /**
     * 算每张卡的宽度（px）。纯算术，不碰 View，单测可直验。
     *
     * <p>分母是 {@link CardGrid#basisOf(int[], int[])}：总格数不超过 6 时就是 6（右边留白），
     * 超过时跟着变大（等比压缩铺满）。
     *
     * @param cellCounts       每张卡占几格（顺序即从左到右），非正数按 1 格算
     * @param availableWidthPx 卡片带可用宽度；非正数时全部返回 0
     * @param gapPx            卡与卡之间的横向间距
     * @return 与入参等长的宽度数组
     */
    static int[] widthsPx(int[] cellCounts, int availableWidthPx, int gapPx) {
        int[] starts = new int[cellCounts == null ? 0 : cellCounts.length];
        for (int i = 0; i < starts.length; i++) {
            starts[i] = -1;                    // 全部自动：只关心宽度时不参与碰撞
        }
        return widthsPx(starts, cellCounts, availableWidthPx, gapPx);
    }

    /**
     * 算每张卡的宽度（px），考虑起始格号与碰撞。
     *
     * @param cols             每张卡的起始格号；{@link com.lykeke.launcher.designer.IDesignerController#COL_AUTO} 表示自动
     * @param cellCounts       每张卡占几格，非正数按 1 格算
     * @param availableWidthPx 卡片带可用宽度；非正数时全部返回 0
     * @param gapPx            卡与卡之间的横向间距
     * @return 与 {@code cellCounts} 等长的宽度数组
     */
    static int[] widthsPx(int[] cols, int[] cellCounts, int availableWidthPx, int gapPx) {
        int count = cellCounts == null ? 0 : cellCounts.length;
        int[] widths = new int[count];
        if (count == 0 || availableWidthPx <= 0) {
            return widths;
        }
        int usable = availableWidthPx - Math.max(0, gapPx) * (count - 1);
        if (usable <= 0) {
            return widths;
        }
        int[] resolved = CardGrid.resolveCols(cols, cellCounts);
        int basis = CardGrid.basisOf(resolved, cellCounts);
        for (int i = 0; i < count; i++) {
            widths[i] = (int) ((long) usable * spanAt(cellCounts, i) / basis);
        }
        return widths;
    }

    /**
     * 算每张卡的左边缘（px）。纯算术，单测可直验。
     *
     * <p><b>为什么必须逐张累加、不能拿「格号 × 一格宽」直接乘</b>：格宽是整数截断的，
     * 一旦乘上格号，截断误差会随格号放大——实测第 3 格就差 1 个像素，两张卡会叠在一起。
     * 逐张累加用的是「上一张的右边缘 + 间距 + 中间空着的格子」，
     *
     * @param startCells       每张卡解好的起始格号（升序、互不重叠）
     * @param spans            每张卡占几格
     * @param availableWidthPx 卡片带可用宽度
     * @param gapPx            卡与卡之间的横向间距
     * @return 与 {@code startCells} 等长的左边缘数组
     */
    static int[] leftsPx(int[] startCells, int[] spans, int availableWidthPx, int gapPx) {
        int count = startCells == null ? 0 : startCells.length;
        int[] lefts = new int[count];
        if (count == 0 || availableWidthPx <= 0) {
            return lefts;
        }
        int gap = Math.max(0, gapPx);
        int usable = availableWidthPx - gap * (count - 1);
        if (usable <= 0) {
            return lefts;
        }
        int basis = CardGrid.basisOf(startCells, spans);
        // 首张卡：它前面空着的格子就是它的起点
        long x = (long) usable * Math.max(0, startCells[0]) / basis;
        for (int i = 0; i < count; i++) {
            lefts[i] = (int) x;
            if (i + 1 < count) {
                int span = spanAt(spans, i);
                int blank = Math.max(0, startCells[i + 1] - startCells[i] - span);
                x += (long) usable * span / basis + gap + (long) usable * blank / basis;
            }
        }
        return lefts;
    }

    /**
     * 换一批布局并重排。
     *
     * @param startCells 每张卡的起始格号（已解好碰撞），null 视为空
     * @param nextSpans  每张卡占几格，null 或长度不足按 1 格
     */
    void setLayout(int[] startCells, int[] nextSpans) {
        this.startCells = startCells == null ? new int[0] : startCells.clone();
        this.spans = nextSpans == null ? new int[0] : nextSpans.clone();
        requestLayout();
    }

    /** 当前每张卡解好的起始格号（测试与排布提示用）。 */
    int[] startCells() {
        return startCells.clone();
    }

    /** 当前每张卡占几格。 */
    int[] spans() {
        return spans.clone();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int available = MeasureSpec.getSize(widthMeasureSpec);
        laidWidths = widthsPx(startCells, spans, available, gapPx);
        laidLefts = leftsPx(startCells, spans, available, gapPx);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int compactMax = getResources().getDimensionPixelSize(R.dimen.tire_card_compact_height);
        int cardHeight = compactMax > 0 ? Math.min(height, compactMax) : height;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int width = widthAt(laidWidths, i);
            int targetH = (child instanceof TireCardView || child instanceof VehicleCardView)
                    ? cardHeight : height;
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(targetH, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(resolveSize(available, widthMeasureSpec),
                resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int bandHeight = bottom - top;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int x = i < laidLefts.length ? laidLefts[i] : 0;
            int cardWidth = widthAt(laidWidths, i);
            int childHeight = (child instanceof TireCardView || child instanceof VehicleCardView)
                    ? Math.min(bandHeight, child.getMeasuredHeight()) : bandHeight;
            int y = Math.max(0, bandHeight - childHeight);
            child.layout(x, y, x + cardWidth, y + childHeight);
        }
    }

    /** 第 i 张卡的宽度；数组短了按 0。 */
    private static int widthAt(int[] widths, int i) {
        return widths != null && i >= 0 && i < widths.length ? widths[i] : 0;
    }

    /** 第 i 张卡占几格；非正数按 1 格。 */
    private static int spanAt(int[] spans, int i) {
        if (spans == null || i < 0 || i >= spans.length) {
            return 1;
        }
        return Math.max(1, spans[i]);
    }
}
