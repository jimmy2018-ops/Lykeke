package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;

/**
 * 比例适配条（UI 表现层，差距表 #13）。
 *
 * <p><b>它和 {@code LinearLayout} 的 weight 差在哪</b>：本类<b>自己定测量与摆放</b>——
 * {@link #onMeasure} 一次算清每段的净宽度，{@link #onLayout} 按算好的宽度逐段落位。
 * 两个具体差别（算术全在 {@link FitStripLayout}，本类只搬数字）：
 * <ul>
 *   <li><b>余数不丢</b>：三段分 1000px 时权重法每段 333px、右边空 1px；
 *       本类按小数部分补齐，和永远是 1000；</li>
 *   <li><b>有下限</b>：每段有最小宽度，宽不够时按「宁可溢出也不压到看不清」处理，
 *       而不是把文字裁成一条缝。</li>
 * </ul>
 *
 * <p><b>为什么不用 {@code layout_weight} 就完事</b>：见上。这一段是差距表 #13 的核心，
 * 只改参数改不出来——权重法的两条性质写在 {@code LinearLayout#measureHorizontal} 里，
 * 不是配置项。
 *
 * <p><b>零新增资源</b>：间距与最小宽度由调用方按既有 {@code dimens} 传进来
 * （{@link #configure}），本类不写死任何 dp 数值，也不新增 {@code dimens} 条目。
 *
 * <p><b>无触摸屏</b>：本类是纯布局容器，自身既不可聚焦也不吃按键，方向键全归子视图。
 *
 * <p><b>性能</b>：测量期只做一次 {@code int[]} 分配（段数固定、次数与重绘次数同级），
 * 绘制期零分配——{@code onLayout} 不 new 任何对象。
 */
public class FitStripView extends ViewGroup {

    /** 未配置时的默认间距（像素）：0 表示段与段紧挨着。 */
    private static final int DEFAULT_GAP_PX = 0;

    /** 每段的权重，下标与子视图一一对应；由 {@link SegmentParams} 收集。 */
    private int[] weights = new int[0];

    /** 段间距（像素）。 */
    private int gapPx = DEFAULT_GAP_PX;

    /** 每段最小宽度（像素）；{@link FitStripLayout#NO_MIN_WIDTH} 表示不限。 */
    private int minWidthPx = FitStripLayout.NO_MIN_WIDTH;

    /** 上一次测量算出的各段宽度（{@code onLayout} 直接用，不重算）。 */
    private int[] widths = new int[0];

    public FitStripView(Context context) {
        super(context);
    }

    public FitStripView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /**
     * 配置比例参数。
     *
     * <p>任何时候都能调（构造后、运行期改档都行），下一次测量即生效。
     *
     * @param gapPx      段间距（像素），负数按 0
     * @param minWidthPx 每段最小宽度（像素），负数按 0；{@link FitStripLayout#NO_MIN_WIDTH} 表示不限
     */
    public void configure(int gapPx, int minWidthPx) {
        this.gapPx = Math.max(0, gapPx);
        this.minWidthPx = Math.max(0, minWidthPx);
        requestLayout();
    }

    /** 当前生效的段间距（像素）；供单测核对「配置真的落到了布局上」。 */
    public int gapPx() {
        return gapPx;
    }

    /** 上一次测量出的各段宽度；供单测核对余数补齐。 */
    public int[] measuredWidths() {
        int[] copy = new int[widths.length];
        System.arraycopy(widths, 0, copy, 0, widths.length);
        return copy;
    }

    // ---------------- 测量与摆放 ----------------

    /**
     * 测量：宽度取父容器给的（或建议最小宽），高度取各段里最高的那个。
     *
     * <p><b>为什么先量一次子视图再定宽度</b>：子视图的内容决定「最多能给多高」，
     * 而宽度是本类自己算的（不靠子视图撑），所以先用「不限宽」量一遍拿到高度，
     * 再按算出的净宽度逐段量第二遍——第二遍不改变高度，只让子视图知道自己的实际宽度
     * （否则换行文字会按旧宽度折行）。
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int count = getChildCount();
        collectWeights(count);
        int suggested = FitStripLayout.minTotalWidth(weights, gapPx, minWidthPx);
        int width = resolveWidth(widthMeasureSpec, suggested);
        widths = FitStripLayout.measure(width, weights, gapPx, minWidthPx);
        int height = measureChildrenForHeight(count, heightMeasureSpec);
        setMeasuredDimension(width, resolveHeight(heightMeasureSpec, height));
        measureChildrenAtFinalWidth(count,
                MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.AT_MOST));
    }

    /** 摆放：按 {@link FitStripLayout#lefts} 算出的左边界逐段落位。 */
    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int[] lefts = FitStripLayout.lefts(widths, 0, gapPx);
        int count = getChildCount();
        for (int i = 0; i < count && i < lefts.length; i++) {
            getChildAt(i).layout(lefts[i], 0,
                    lefts[i] + widths[i], getHeight());
        }
    }

    /** 宽度：父容器定死了就听它的，否则取建议最小宽（不主动撑满，交给父容器决定）。 */
    private int resolveWidth(int spec, int suggested) {
        int mode = MeasureSpec.getMode(spec);
        int size = MeasureSpec.getSize(spec);
        if (mode == MeasureSpec.EXACTLY) {
            return size;
        }
        if (mode == MeasureSpec.AT_MOST) {
            return Math.min(size, Math.max(suggested, 0));
        }
        return Math.max(suggested, 0);
    }

    /** 高度：父容器定死听它的，否则取内容高。 */
    private int resolveHeight(int spec, int contentHeight) {
        int mode = MeasureSpec.getMode(spec);
        int size = MeasureSpec.getSize(spec);
        if (mode == MeasureSpec.EXACTLY) {
            return size;
        }
        return Math.min(contentHeight, mode == MeasureSpec.AT_MOST ? size : contentHeight);
    }

    /** 每一段的权重从自己的 LayoutParams 读；缺省按 1（均分），不出现「忘了配就是 0 宽」。 */
    private void collectWeights(int count) {
        if (weights.length != count) {
            weights = new int[count];
        }
        for (int i = 0; i < count; i++) {
            SegmentParams params = segmentParamsOf(getChildAt(i));
            weights[i] = params == null ? 1 : params.weight;
        }
    }

    /**
     * 第一遍：宽度不限，只为拿到每段「内容撑出来」的高度。
     *
     * <p>父容器把高度定死时直接按那个高度量（{@code EXACTLY}），否则按 {@code AT_MOST}
     * 让子视图自己报内容高——两种情况下本类都只关心「最高那段有多高」。
     */
    private int measureChildrenForHeight(int count, int heightSpec) {
        int mode = MeasureSpec.getMode(heightSpec);
        int limit = mode == MeasureSpec.UNSPECIFIED
                ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                : MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(heightSpec)), mode);
        int tallest = 0;
        for (int i = 0; i < count; i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), limit);
            tallest = Math.max(tallest, getChildAt(i).getMeasuredHeight());
        }
        return tallest;
    }

    /** 第二遍：按算出的净宽度量一次，让子视图按真实宽度折行。 */
    private void measureChildrenAtFinalWidth(int count, int childHeightSpec) {
        for (int i = 0; i < count && i < widths.length; i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(widths[i], MeasureSpec.EXACTLY),
                    childHeightSpec);
        }
    }

    // ---------------- 参数 ----------------

    /**
     * 生成默认参数：权重 1（均分）。
     *
     * <p>{@code generateDefaultLayoutParams} 只在「代码 addView 且没给参数」时被调，
     * 所以必须在这里给一个合理默认值，否则权重全是 0、所有段都是 0 宽。
     */
    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new SegmentParams(1);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new SegmentParams(1);
    }

    @Override
    protected LayoutParams generateLayoutParams(LayoutParams source) {
        return new SegmentParams(source instanceof SegmentParams ? ((SegmentParams) source).weight : 1);
    }

    @Override
    protected boolean checkLayoutParams(LayoutParams params) {
        return params instanceof SegmentParams;
    }

    /** 取出子视图的比例参数；不是本类的参数时返回 null（调用方按均分兜底）。 */
    private static SegmentParams segmentParamsOf(android.view.View child) {
        if (child == null) {
            return null;
        }
        LayoutParams params = child.getLayoutParams();
        return params instanceof SegmentParams ? (SegmentParams) params : null;
    }

    /** 一段的比例参数：只有「权重」这一项，宽度由本类算，子视图写的 width 不生效。 */
    public static class SegmentParams extends ViewGroup.LayoutParams {

        /** 段权重；0 表示这一段不占宽度（例如临时隐藏的段）。 */
        public int weight;

        public SegmentParams(int weight) {
            super(0, LayoutParams.MATCH_PARENT);
            this.weight = Math.max(0, weight);
        }
    }
}
