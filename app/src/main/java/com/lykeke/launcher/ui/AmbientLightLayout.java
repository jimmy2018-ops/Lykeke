package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;

/**
 *
 * <p>原生 {@link LinearLayout} 在 {@code layout_width="0dp"} + {@code layout_weight}
 * 下以 {@code EXACTLY} 测量子项，窄屏时会忽略 {@code android:minWidth="180dp"}。
 * 本容器在 {@link #onMeasure(int, int)} 中按「左 34% 且至少 180dp、右取余」真实分配宽度，
 * 并在测量右栏前把右内容区实得宽度通知宿主判定 {@code < 360dp} 子卡垂直堆叠。
 */
public class AmbientLightLayout extends LinearLayout {

    static final float LEFT_RATIO = 0.34f;
    static final float MIN_LEFT_DP = 180f;
    static final float LEFT_WEIGHT = 34f;
    static final float RIGHT_WEIGHT = 66f;

    interface OnRightContentMeasuredListener {
        void onRightContentMeasured(int rightContentWidthPx);
    }

    private OnRightContentMeasuredListener rightContentMeasuredListener;

    public AmbientLightLayout(Context context) {
        super(context);
    }

    public AmbientLightLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AmbientLightLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    void setOnRightContentMeasuredListener(OnRightContentMeasuredListener listener) {
        this.rightContentMeasuredListener = listener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (getOrientation() == HORIZONTAL) {
            applyHorizontalSplit(widthMeasureSpec, heightMeasureSpec);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private void applyHorizontalSplit(int widthMeasureSpec, int heightMeasureSpec) {
        View leftRail = findViewById(R.id.ambient_left_rail_scroll);
        View rightWorkbench = findViewById(R.id.ambient_right_workbench);
        if (leftRail == null || rightWorkbench == null
                || leftRail.getVisibility() == GONE
                || rightWorkbench.getVisibility() == GONE) {
            return;
        }
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            setChildWidthAndWeight(leftRail, 0, LEFT_WEIGHT);
            setChildWidthAndWeight(rightWorkbench, 0, RIGHT_WEIGHT);
            return;
        }
        int totalWidth = MeasureSpec.getSize(widthMeasureSpec);
        int nonSplit = measureNonSplitWidth(
                leftRail, rightWorkbench, widthMeasureSpec, heightMeasureSpec);
        int available = Math.max(0,
                totalWidth - getPaddingLeft() - getPaddingRight() - nonSplit);
        float density = getResources() != null
                ? getResources().getDisplayMetrics().density : 0f;
        int[] split = computeSplitWidths(available,
                minLeftPx(leftRail.getMinimumWidth(), density));
        setChildWidthAndWeight(leftRail, split[0], 0f);
        setChildWidthAndWeight(rightWorkbench, split[1], 0f);
        if (rightContentMeasuredListener != null) {
            int contentWidth = rightContentWidthPx(split[1],
                    rightWorkbench.getPaddingLeft(), rightWorkbench.getPaddingRight());
            rightContentMeasuredListener.onRightContentMeasured(contentWidth);
        }
    }

    private int measureNonSplitWidth(View leftRail, View rightWorkbench,
                                     int widthMeasureSpec, int heightMeasureSpec) {
        int used = 0;
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child == null || child.getVisibility() == GONE) {
                continue;
            }
            used += horizontalMargins(child);
            if (child != leftRail && child != rightWorkbench) {
                used += fixedChildWidth(child, widthMeasureSpec, heightMeasureSpec);
            }
        }
        return used;
    }

    private static int horizontalMargins(View child) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        if (lp instanceof MarginLayoutParams) {
            MarginLayoutParams mlp = (MarginLayoutParams) lp;
            return mlp.leftMargin + mlp.rightMargin;
        }
        return 0;
    }

    private int fixedChildWidth(View child, int widthMeasureSpec, int heightMeasureSpec) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        if (lp != null && lp.width > 0) {
            return lp.width;
        }
        measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0);
        return Math.max(0, child.getMeasuredWidth());
    }

    private static void setChildWidthAndWeight(View child, int widthPx, float weight) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) lp;
            llp.width = widthPx;
            llp.weight = weight;
        }
    }

    /** 纯 Java 计算双栏像素宽：[左栏(34% 且 ≥ minLeft, 不越界), 右栏(取余)]。 */
    static int[] computeSplitWidths(int availableWidthPx, int minLeftWidthPx) {
        if (availableWidthPx <= 0) {
            return new int[]{0, 0};
        }
        int clampedMin = Math.max(0, minLeftWidthPx);
        int desiredLeft = Math.round(availableWidthPx * LEFT_RATIO);
        int left = Math.max(desiredLeft, clampedMin);
        if (left > availableWidthPx) {
            left = availableWidthPx;
        }
        int right = Math.max(0, availableWidthPx - left);
        return new int[]{left, right};
    }

    static int minLeftPx(int viewMinWidthPx, float density) {
        if (viewMinWidthPx > 0) {
            return viewMinWidthPx;
        }
        if (density > 0f) {
            return Math.round(MIN_LEFT_DP * density);
        }
        return 0;
    }

    static int rightContentWidthPx(int rightWidthPx, int paddingLeftPx, int paddingRightPx) {
        return Math.max(0, rightWidthPx
                - Math.max(0, paddingLeftPx) - Math.max(0, paddingRightPx));
    }

    static boolean shouldStackRightContent(int rightWidthPx, int paddingLeftPx,
                                           int paddingRightPx, float density) {
        return AmbientLightUiState.shouldStackSubCards(
                rightContentWidthPx(rightWidthPx, paddingLeftPx, paddingRightPx), density);
    }
}
