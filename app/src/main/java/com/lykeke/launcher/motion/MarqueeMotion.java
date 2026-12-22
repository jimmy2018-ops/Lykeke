package com.lykeke.launcher.motion;

import android.view.View;
import android.widget.TextView;

/**
 *
 * <p><b>只用 {@link TextView} 自带的 marquee，不自绘、不起定时器</b>。
 * 平台实现是 {@code TextView} 内部一个 {@code Choreographer} 驱动的偏移量，
 * 只在视图可见且确实需要滚动时才跑；换成自写属性动画或 {@code Timer} 会变成
 * 「一个随时在跑的常驻循环」，正面撞 {@code docs/动效层架构.md} 的红线 3
 * （除焦点呼吸外不允许常驻循环动画）。
 *
 * <p><b>只在真的放不下时才滚</b>：{@link #apply(TextView)} 量一次实际文字宽度，
 * 放得下就把 {@code ellipsize} 停在 END（静止、不滚动）。让一段本来就放得下的字
 * 滚来滚去是纯粹的分心，而且在车机上没人能"读完"一行晃动的字。
 *
 * <p><b>必须尊重 reduce motion</b>：系统关掉动画（{@link MotionGate#canAnimate()}
 * 为 false）时<b>不滚</b>，退回截断。滚动是持续运动，比一次性过渡更该被关掉。
 * 运行中用户改设置也要收口：{@link #apply(TextView)} 每次都重新问一句
 * {@link MotionGate}，宿主在 {@code onResume} / 尺寸变化时调一次即可。
 *
 * <p><b>为什么不直接写 {@code android:marqueeRepeatLimit}</b>：布局里 XML 是静态的，
 * 一写就代表"永远滚"，无法表达 reduce motion 与"放得下就不滚"这两条。
 * 本类把这两个判断都做成可单测的纯函数（{@link #needsScroll}），
 * {@link TextView} 只承担"照做"。
 *
 * <p>分层：纯静态工具，不 import domain / data / net，不持有 View 长期引用。
 */
public final class MarqueeMotion {

    /** 循环次数：滚动 3 次后停下，不留一条永远在动的文字。 */
    private static final int REPEAT_LIMIT = 3;

    private MarqueeMotion() {
    }

    /**
     * 该文本是否需要滚动。纯函数，可单测。
     *
     * <p>三条同时满足才滚：<b>文字真的比可用宽度宽</b>、<b>允许动画</b>、<b>有非空文本</b>。
     *
     * @param textWidth 文字实际宽度（px，用 {@code TextPaint.measureText} 实测）
     * @param available 可用宽度（px）
     * @param canAnimate {@link MotionGate#canAnimate()} 的结果
     */
    public static boolean needsScroll(float textWidth, float available, boolean canAnimate) {
        if (!canAnimate || textWidth <= 0f || available <= 0f) {
            return false;
        }
        return textWidth > available;
    }

    /**
     * 按当前状态给 TextView 上好滚动或静止，并立即生效。
     *
     * <p>幂等：重复调用只是重新判一次，不会叠加任何监听或定时器。
     *
     * @param view 目标文本视图；为 null 时忽略
     */
    public static void apply(TextView view) {
        if (view == null) {
            return;
        }
        CharSequence text = view.getText();
        if (text == null || text.length() == 0) {
            return;                         // 空文本无从判定：保持宿主原有设置
        }
        float available = availableWidth(view);
        boolean scroll = needsScroll(view.getPaint().measureText(text.toString()),
                available, MotionGate.canAnimate());
        if (scroll) {
            startMarquee(view);
        } else {
            stopMarquee(view);
        }
    }

    /**
     * 文本区可用宽度（px）：控件宽度扣掉左右内边距。
     *
     * <p>宽度还没量出来（首次 {@code onAttachedToWindow} 时是 0）时返回 0，
     * 由 {@link #needsScroll} 判成"不滚"——不会把一整行文字误判成需要滚动。
     */
    static float availableWidth(TextView view) {
        int width = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
        return width > 0 ? width : 0f;
    }

    /** 上滚动：单行 + MARQUEE + 不抢焦点 + 循环次数有上限。 */
    private static void startMarquee(TextView view) {
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        // 不抢焦点：marquee 靠 isSelected 驱动，与焦点无关——
        // 让方向键走到这里只是路过，不会因为"获焦才滚"而时滚时停。
        view.setFocusable(false);
        view.setSelected(true);
        view.setMarqueeRepeatLimit(REPEAT_LIMIT);
    }

    /** 停滚动并退回截断：reduce motion 打开时的终态，界面上就是一行普通省略号。 */
    private static void stopMarquee(TextView view) {
        view.setSelected(false);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setSingleLine(true);
    }
}
