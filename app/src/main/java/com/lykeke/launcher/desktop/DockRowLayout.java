package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * 底栏横排容器（ui 层自写 ViewGroup）：一格一个宽度，不靠 LinearLayout 的权重。
 *
 * <p><b>排布规则</b>（每个子项带一份 {@link Lp}：基础宽 / 最小宽 / 权重）：
 * <ol>
 *   <li>只有<b>第一个</b>权重 &gt; 0 的子项吃剩余空间，其余一律按基础宽固定；</li>
 *   <li>剩余 = 容器内容宽 − 所有固定项基础宽之和；</li>
 *   <li>剩余为负时，固定项按<b>同一系数</b>等比收缩，缩到各自最小宽为止，不换行、不隐藏；</li>
 *   <li>子项之间没有间距，{@link #onLayout} 从左往右首尾相接。</li>
 * </ol>
 *
 * <p><b>为什么不用 LinearLayout 的 weight</b>：权重把「每个子项占几份」和「谁该吃剩余」
 * 混成一件事，元素一多就算不清，最后总有一段被挤成细条。这里把宽度显式写在 {@link Lp} 上，
 * 只有一格认领剩余，其余格宽一眼可数。
 *
 * <p><b>可测</b>：分配算法的本体是纯静态函数 {@link #distribute(int, int[], int[], float[])}，
 * 不碰任何 View，JVM 单测可直接验算；{@link #onMeasure} 只把它的结果换成 MeasureSpec。
 *
 * <p>分层：纯几何容器，不 import domain / data / net，不读资源、不落盘、不判系统版本。
 */
public class DockRowLayout extends ViewGroup {

    /** 一格的三元组：基础宽（px）｜最小宽（px，收缩下限）｜权重（&gt;0 者吃剩余，只有第一个生效）。 */
    public static class Lp extends ViewGroup.LayoutParams {

        /** 基础宽：不参与吃剩余时，该格按这个宽度出图（px）。 */
        public final int baseWidth;

        /** 最小宽：等比收缩到该值为止（px），0 表示不设下限。 */
        public final int minWidth;

        /** 权重：只用于判定「谁是吃剩余的那一格」，大于 0 且最先出现者生效。 */
        public final float weight;

        /**
         * @param baseWidth 基础宽（px）
         * @param minWidth  最小宽（px），0 表示不设下限
         * @param weight    权重，&gt; 0 表示可吃剩余空间（只有第一个生效）
         */
        public Lp(int baseWidth, int minWidth, float weight) {
            super(baseWidth, ViewGroup.LayoutParams.MATCH_PARENT);
            this.baseWidth = baseWidth;
            this.minWidth = minWidth;
            this.weight = weight;
        }
    }

    public DockRowLayout(Context context) {
        this(context, null);
    }

    public DockRowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(false);        // 焦点只落在格子上，容器本身不抢
    }

    // ---------------- 分配算法（纯函数，可单测） ----------------

    /**
     * 按「一格吃剩余 + 其余固定 + 余量为负时等比收缩」算每一格的实际宽度。
     *
     * <p>返回数组与入参一一对应；正常情况下合计恰好等于 {@code totalWidth}。
     * 唯一例外是所有固定项都已缩到最小宽仍放不下——那时宁可溢出也不隐藏任何一格。
     *
     * @param totalWidth 容器可用于子项的宽度（px，已扣内边距），为负按 0 处理
     * @param baseWidths 各格基础宽（px）
     * @param minWidths  各格最小宽（px），0 表示不设下限
     * @param weights    各格权重；第一个 &gt; 0 的格吃剩余空间，没有则全部按基础宽
     * @return 各格实际宽度（px）
     */
    public static int[] distribute(int totalWidth, int[] baseWidths, int[] minWidths,
                                   float[] weights) {
        int count = baseWidths == null ? 0 : baseWidths.length;
        int[] out = new int[count];
        if (count == 0) {
            return out;
        }
        int total = Math.max(0, totalWidth);
        int flex = firstWeighted(weights, count);
        int fixedSum = 0;
        for (int i = 0; i < count; i++) {
            if (i == flex) {
                continue;
            }
            out[i] = Math.max(0, baseWidths[i]);
            fixedSum += out[i];
        }
        if (flex < 0) {
            // 没有格子认领剩余：全按基础宽；放不下就整体等比收缩
            if (fixedSum > total) {
                fitInto(out, -1, minWidths, total);
            }
            return out;
        }
        // 吃剩余那格先按剩余取，但不低于自己的下限；它占了超额，固定项就要按同一系数让出来
        int remaining = total - fixedSum;
        out[flex] = Math.max(floorOf(minWidths, flex), remaining);
        fitInto(out, flex, minWidths, Math.max(0, total - out[flex]));
        return out;
    }

    /** 第一个权重 &gt; 0 的下标；没有返回 -1。 */
    private static int firstWeighted(float[] weights, int count) {
        if (weights == null) {
            return -1;
        }
        for (int i = 0; i < count && i < weights.length; i++) {
            if (weights[i] > 0f) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 把除 {@code skip} 外的格子按同一系数缩到合计 = {@code target}，再按最小宽兜底。
     *
     * <p>只缩不涨：合计已经不大于 {@code target} 时原样返回。
     */
    private static void fitInto(int[] out, int skip, int[] min, int target) {
        int sum = sumExcept(out, skip);
        if (sum <= target) {
            return;
        }
        float factor = target <= 0 ? 0f : (float) target / (float) sum;
        for (int i = 0; i < out.length; i++) {
            if (i != skip) {
                out[i] = Math.max(floorOf(min, i), Math.round(out[i] * factor));
            }
        }
        trimDeficit(out, skip, min, target);
    }

    /**
     * 最小宽兜底 + 逐个取整后仍可能多出几像素：差额从「离最小宽最远」的格子逐格扣掉。
     *
     * <p>全部缩到最小宽仍不够就停下（宁可溢出），因为再扣就是负数——那是裁掉一格，
     * 比溢出一像素更糟。
     */
    private static void trimDeficit(int[] out, int skip, int[] min, int target) {
        int deficit = sumExcept(out, skip) - Math.max(0, target);
        while (deficit > 0) {
            int widest = -1;
            int bestRoom = 0;
            for (int i = 0; i < out.length; i++) {
                if (i == skip) {
                    continue;
                }
                int room = out[i] - floorOf(min, i);
                if (room > bestRoom) {
                    bestRoom = room;
                    widest = i;
                }
            }
            if (widest < 0) {
                return;
            }
            int cut = Math.min(deficit, bestRoom);
            out[widest] -= cut;
            deficit -= cut;
        }
    }

    private static int floorOf(int[] min, int index) {
        return min != null && index < min.length ? Math.max(0, min[index]) : 0;
    }

    /** 除 {@code skip} 外所有格的宽度之和。 */
    private static int sumExcept(int[] widths, int skip) {
        int sum = 0;
        for (int i = 0; i < widths.length; i++) {
            if (i != skip) {
                sum += widths[i];
            }
        }
        return sum;
    }

    // ---------------- 测量与排布 ----------------

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int count = getChildCount();
        int[] base = new int[count];
        int[] min = new int[count];
        float[] weight = new float[count];
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            Lp lp = asLp(child);
            if (child.getVisibility() == GONE) {
                continue;           // 不显示的子项不占宽，省下的宽度自动回到吃剩余那格
            }
            base[i] = lp != null ? lp.baseWidth : naturalWidth(child);
            min[i] = lp != null ? lp.minWidth : 0;
            weight[i] = lp != null ? lp.weight : 0f;
        }
        int content = Math.max(0, MeasureSpec.getSize(widthMeasureSpec))
                - getPaddingLeft() - getPaddingRight();
        int[] cells = distribute(content, base, min, weight);
        int childHeight = Math.max(0, MeasureSpec.getSize(heightMeasureSpec))
                - getPaddingTop() - getPaddingBottom();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            child.measure(MeasureSpec.makeMeasureSpec(Math.max(0, cells[i]), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(Math.max(0, MeasureSpec.getSize(widthMeasureSpec)),
                Math.max(0, MeasureSpec.getSize(heightMeasureSpec)));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int x = getPaddingLeft();
        int childTop = getPaddingTop();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            int w = child.getMeasuredWidth();
            child.layout(x, childTop, x + w, childTop + child.getMeasuredHeight());
            x += w;         // 子项之间没有间距
        }
    }

    /** 子视图的布局参数统一用 {@link Lp}；外部塞进来的普通参数兜底成「按自然宽、不吃剩余」。 */
    private static Lp asLp(View child) {
        ViewGroup.LayoutParams params = child.getLayoutParams();
        return params instanceof Lp ? (Lp) params : null;
    }

    /** 没有 {@link Lp} 时的宽度：按子视图自己的内容量一次。 */
    private static int naturalWidth(View child) {
        child.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return child.getMeasuredWidth();
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new Lp(0, 0, 0f);
    }

    @Override
    protected LayoutParams generateLayoutParams(LayoutParams params) {
        return new Lp(params != null ? params.width : 0, 0, 0f);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        // 底栏格子一律代码装配，不做 XML 属性解析；给一份「按自然宽」的默认参数即可
        return new Lp(0, 0, 0f);
    }

    @Override
    protected boolean checkLayoutParams(LayoutParams params) {
        return params instanceof Lp;
    }
}
