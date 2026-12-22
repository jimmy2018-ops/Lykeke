package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>自绘一条线而不是塞一个带 divider 背景的 View</b>：Dock 一格的宽度是自适应的
 * （{@link DockRowLayout} 会等比收缩），用图片或 {@code ColorDrawable} 当背景只能画满整格，
 * 线会跟着格子一起变粗。本类在 {@code onDraw} 里画一条固定 1dp 宽、上下各留白的竖线，
 * 格宽怎么变线粗细都不变。
 *
 * <p><b>不可获焦、不可点</b>：分隔线没有语义，方向键停在这里只会让用户以为卡住了。
 * 重排模式仍能改掉它（换类型 / 换位）——那由容器按下标操作完成，不需要本视图获焦。
 *
 * <p>颜色取既有令牌 {@code dock_divider}，粗细按屏幕密度折算，<b>零新增色值 / 尺寸条目</b>。
 */
public class DockSeparatorSlot extends View {

    /** 线的上下留白占格高的比例。 */
    private static final float INSET_RATIO = 0.22f;

    /** 线宽（dp）：再细在 1080×600 上就看不见了，再粗就成了一道挡板。 */
    private static final float LINE_WIDTH_DP = 1f;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float strokeWidth;

    public DockSeparatorSlot(Context context) {
        this(context, null);
    }

    public DockSeparatorSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        strokeWidth = Math.max(1f, LINE_WIDTH_DP * getResources().getDisplayMetrics().density);
        linePaint.setColor(ContextCompat.getColor(context, R.color.dock_divider));
        linePaint.setStrokeWidth(strokeWidth);
        setContentDescription(context.getString(R.string.dock_slot_separator_spoken));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float top = h * INSET_RATIO;
        // 线宽落在格宽中央：左右不对称会看成「这一格偏了」
        canvas.drawLine(w / 2f, top, w / 2f, h - top, linePaint);
    }
}
