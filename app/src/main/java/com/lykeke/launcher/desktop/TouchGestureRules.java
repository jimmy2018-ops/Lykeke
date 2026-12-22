package com.lykeke.launcher.desktop;

/**
 * 车机触摸手势规范（纯 Java，零 Android 依赖，可 JVM 单测）。
 *
 * <p><b>为什么单独一个类</b>：桌面手势的阈值与「哪些方向算数」必须能被逐条验算，
 * 而不是散在 {@link ModeSwipeContainer}、{@link DesktopGestureHost}、
 * {@link VerticalGestureRouter} 里各写一半。视图只负责把像素翻译成这里的入参，
 * 判据只写这一份。
 *
 * 150px + 禁多指 + 禁下拉，没有任何实测量支撑；本轮按车机上量到的触控数据逐条改回来，
 * 每条数值都注明依据（量测记录见差距表 §2）：
 *
 * <ol>
 *   <li><b>翻页阈值 {@value #PAGE_SWIPE_MIN_PX}px</b> —— 取全屏最先收到三指事件的入口
 *       （{@code dispatchTouchEvent}）上的 {@code 48.0f}：那一处是裸像素、
 *       不做 density 折算，与画布层的 {@code df(160)} 不是同一个坐标系，
 *       所以翻页这一档也按裸像素算。画布层与边缘带另有 160 / 120 两处，见观察记录第 2 节。</li>
 *   <li><b>接受多指，且三指有明确语义</b> —— {@link #allowsMultiTouch()} 为 true：
 *       三指横滑就是翻页。
 *   <li><b>下拉照旧映射</b> —— {@link #allowsPullDown()} 为 true。原生的手势表里没有「下拉」
 *       之前的语义：带外中部下滑 = 上一条视频壁纸（见 {@link VerticalGestureRouter}）。</li>
 *   <li><b>返回仍不靠边缘滑</b> —— 原生有一个「右边缘 120px 带内竖直滑」的分支，但它翻的
 *       是页不是「返回」；返回入口在本工程仍是返回键与返回钮。</li>
 * </ol>
 *
 * <p><b>为什么翻页仍要求边缘起手</b>：翻页（切模式）是三页并排的结构性动作，中间区域
 * 留给磁贴拖拽。边缘带宽度本身由 {@link EdgeSwipeDetector} 持有。
 *
 * <p><b>三指飞屏是产品自定义的</b>：平台没有「三指滑 → 仪表投屏」这条路径，投屏走的是
 * OEM binder。本工程的 {@link #THREE_FINGER_SWIPE_MIN_PX} 因此沿用翻页的 48px
 * 作为「一次手势要滑多远」的通用量，语义（滑一下切一次投屏）由产品定义。
 */
public final class TouchGestureRules {

    /**
     * 单指翻页的最小横向位移（像素）。
     *
     * <p>取全屏触摸入口 {@code dispatchTouchEvent} 上的 {@code 48.0f}。<b>不按 density
     * 折算</b>：这一档就是裸像素，折算过的是画布层那一档（{@code df(160)}），
     * 两者不是同一个坐标系。
     */
    public static final int PAGE_SWIPE_MIN_PX = 48;

    /** 三指手势的最小横向位移（像素），与 {@link #PAGE_SWIPE_MIN_PX} 同源。 */
    public static final int THREE_FINGER_SWIPE_MIN_PX = 48;

    /** 三指手势的指头数。 */
    public static final int THREE_FINGER_POINTERS = 3;

    private TouchGestureRules() {
    }

    /**
     * 多指手势是否允许触发动作。
     *
     * 也没有双指缩放）。写成方法而不是常量，是为了让调用点读起来是「问一句规矩」。
     *
     * @return 恒为 true
     */
    public static boolean allowsMultiTouch() {
        return true;
    }

    /**
     * 下拉手势是否允许触发业务动作。
     *
     *
     * @return 恒为 true
     */
    public static boolean allowsPullDown() {
        return true;
    }

    /**
     * 是否允许「边缘滑动返回」。
     *
     * 翻的是页不是返回，返回入口是返回键与返回钮」。那条理由在<b>有返回键</b>的前提下成立，
     * 而车主实测的事实是：无障碍没开、本应用又不是默认桌面时，
     * 「悬浮球的返回」与「回桌面」三个出口一起断，<b>人被关在别人的应用里出不来</b>。
     * 因此这一档必须有一条不要任何授权的手势退路——就是这一条。
     *
     * <p>阈值与判据在 {@code floatball/ExitFallbackPolicy}（边缘带宽度、最小位移各一处），
     * 本方法只回答「这条手势允不允许存在」。
     *
     * @return 恒为 true
     */
    public static boolean allowsEdgeBack() {
        return true;
    }

    /**
     * 这段横向位移够不够一次翻页。
     *
     * <p>单指与三指共用同一条判据（两处数值都是 48），写成方法是为了让两个调用点
     * 说的是同一句话——各写一份阈值迟早出现「单指能翻、三指不翻」。
     *
     * @param dx 相对按下点的横向位移（像素，可负）
     * @return 达到 {@link #PAGE_SWIPE_MIN_PX} 返回 true
     */
    public static boolean isPageSwipeDistance(int dx) {
        return Math.abs(dx) >= PAGE_SWIPE_MIN_PX;
    }
}
