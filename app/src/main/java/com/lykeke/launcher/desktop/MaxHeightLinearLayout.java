package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/**
 * 有最大高度上限的 LinearLayout（ui 层，纯布局约束）。
 *
 * 三段式之后，面板本身要跟内容一样高（约 350dp），但它又不能被内容撑到屏外。
 * 面板不能再用 {@link MaxHeightScrollView}——里面已经有一个滚动区，套两层会把
 * 底部设置行也卷进滚动，正是要修掉的那个毛病。
 *
 * <p>上限口径与 {@link MaxHeightScrollView} <b>完全同源</b>，都走 {@link MaxHeightMeasure}：
 * 两个容器对「最多这么高」的理解必须一致，否则同一屏上会出现「外层说 346dp、
 * 内层说 384dp」这种只有真机才看得出来的错位。
 *
 * <p><b>为什么不直接用 {@code android:maxHeight}</b>：LinearLayout 与 ScrollView 一样
 */
public class MaxHeightLinearLayout extends LinearLayout {

    /** 高度上限（像素）。0 表示不限制。 */
    private int maxHeightPx;

    public MaxHeightLinearLayout(Context context) {
        super(context);
    }

    public MaxHeightLinearLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public MaxHeightLinearLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /**
     * 设高度上限。
     *
     * @param maxHeightPx 上限像素；≤0 表示不限制
     */
    public void setMaxHeight(int maxHeightPx) {
        if (this.maxHeightPx == maxHeightPx) {
            return;
        }
        this.maxHeightPx = maxHeightPx;
        requestLayout();
    }

    /** 当前高度上限（像素）；0 表示不限制。装机核对用。 */
    public int maxHeight() {
        return maxHeightPx;
    }

    /** 先按「最多这么高」量一次，量出来超过上限就压到上限。口径见 {@link MaxHeightMeasure}。 */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int cap = MaxHeightMeasure.capOf(maxHeightPx, heightMeasureSpec);
        if (cap == MaxHeightMeasure.NO_CAP) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        super.onMeasure(widthMeasureSpec, MaxHeightMeasure.heightSpecFor(cap, heightMeasureSpec));
        if (MaxHeightMeasure.overflows(getMeasuredHeight(), cap)) {
            setMeasuredDimension(getMeasuredWidth(), cap);
        }
    }
}
