package com.lykeke.launcher.pip;

/**
 * 内嵌路径的选择（纯函数，零 Android import）。
 *
 * <p><b>为什么单独一个类</b>：本工程有三条「把别的应用放到用户眼前」的路，
 * 优先级与失败条件全是可以写成真值表的判断：
 * <ol>
 *   <li><b>虚拟屏</b>（{@link VirtualDisplayTier#TIER_FOREIGN_APP}）：真内嵌，画面在我们视图树里；</li>
 *   <li><b>自由窗口卡片</b>（{@code IEmbedWindowController}）：把矩形交给系统，
 *       对方窗口压在卡片上；</li>
 *   <li><b>全屏打开</b>：兜底，保证「点了能打开」这条底线。</li>
 * </ol>
 * 三条路的选择散在界面里就会变成「这台车上点一下跳到全屏、那台车上什么都不发生」。
 * 收成一个函数之后，卡片宿主只问一句「这次该走哪条」，界面不再判断版本。
 *
 * <p><b>降级不许断</b>：任何一档判不出来都往<b>下</b>掉一档，绝不停在「什么都不做」。
 * 这是本项目对降级的统一口径——不能嵌不是功能缺失，点了没反应才是。
 */
public final class VirtualDisplayRoute {

    /** 走虚拟屏真内嵌。 */
    public static final int ROUTE_VIRTUAL_DISPLAY = 0;

    /** 走自由窗口卡片（系统把对方窗口压在卡片矩形上）。 */
    public static final int ROUTE_FREEFORM_CARD = 1;

    /** 全屏打开目标应用（最后一条兜底）。 */
    public static final int ROUTE_FULL_SCREEN = 2;

    private VirtualDisplayRoute() {
    }

    /**
     * 按三项事实决定这次走哪条路。
     *
     * <p>判据按优先级从上往下，第一条成立即返回：
     * <ol>
     *   <li>虚拟屏这一档能不能装他 App → {@link #ROUTE_VIRTUAL_DISPLAY}；</li>
     *   <li>自由窗口能不能用 → {@link #ROUTE_FREEFORM_CARD}；</li>
     *   <li>都不是 → {@link #ROUTE_FULL_SCREEN}。</li>
     * </ol>
     *
     * @param virtualDisplayTier {@link VirtualDisplayTier#of(int)} 的三档值
     * @param freeformAvailable  本车机是否开放了自由窗口（自由窗口那条路的判据）
     * @return 三条 {@code ROUTE_*} 之一，永不返回 null / 越界值
     */
    public static int select(int virtualDisplayTier, boolean freeformAvailable) {
        if (VirtualDisplayTier.canEmbedAppOf(virtualDisplayTier)) {
            return ROUTE_VIRTUAL_DISPLAY;
        }
        return freeformAvailable ? ROUTE_FREEFORM_CARD : ROUTE_FULL_SCREEN;
    }

    /**
     * 这条路径是不是「真的把对方画面嵌进来了」。
     *
     * <p>自由窗口那条路在用户体验上也是「卡片里能点」，但画面归系统合成，
     * 本工程的视图树里没有它——所以这里只认虚拟屏。宿主用它决定要不要
     * 额外接管触摸注入。
     *
     * @param route {@link #ROUTE_VIRTUAL_DISPLAY} 等三条常量
     * @return true 仅当虚拟屏
     */
    public static boolean isEmbedded(int route) {
        return route == ROUTE_VIRTUAL_DISPLAY;
    }

    /**
     * 这条路径的短名，只用于日志与诊断（不含用户可见文案）。
     *
     * @param route 三档之一
     * @return 稳定的英文短名；越界值返回 {@code "full_screen"}
     */
    public static String nameOf(int route) {
        switch (route) {
            case ROUTE_VIRTUAL_DISPLAY:
                return "virtual_display";
            case ROUTE_FREEFORM_CARD:
                return "freeform_card";
            case ROUTE_FULL_SCREEN:
            default:
                return "full_screen";
        }
    }
}
