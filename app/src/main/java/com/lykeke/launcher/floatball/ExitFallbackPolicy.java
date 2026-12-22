package com.lykeke.launcher.floatball;

import com.lykeke.launcher.data.GlobalActionBridge;

/**
 *
 * <hr>
 * <p><b>补的是用户被困住的问题</b>：原话是「当没有打开无障碍功能，没办法返回桌面，
 * 没办法点悬浮球的返回。要么你就跳转到无障碍页面，要么你就搞些操作手势让车机用户可以
 * 滑动屏幕返回」。
 *
 * <p>实测复现（API 19，未授权无障碍）：悬浮球菜单里「返回」「最近任务」两项是灰的，
 * 点下去只弹一句「需在 系统设置 → 无障碍 里开启」，<b>但那句话不跳转</b>——
 * 用户只能自己摸到系统设置、还要在一长串服务里找到本应用。而「回桌面」在
 * 「本应用不是默认桌面」时同样只剩一句提示。三个出口一起断，人就出不去了。
 *
 * <p><b>三条兜底路径</b>（本类只判定「走哪条」，动作由 {@link HomeAction} 与
 * {@code FloatBallService} 执行）：
 * <ol>
 *   <li><b>无障碍可用</b> → 全局 HOME 动作（最可靠，任何应用在前台都能回）；</li>
 *   <li><b>本应用是默认桌面</b> → 直接拉起自己的桌面 Intent，<b>零授权</b>；</li>
 *   <li><b>两条都不通</b> → 一键跳系统无障碍设置页（{@link #nextStep} 返回
 *       {@link #STEP_OPEN_SETTINGS}），并在同一屏给出「边缘滑动手势」这条不需要授权的退路。</li>
 * </ol>
 *
 * <p><b>为什么判定要独立成可单测的纯函数</b>：这是「人会不会被困住」这件事，
 * 不能靠现场试。三条路的组合、边界（服务在但没授权、默认桌面但不是无障碍）全部在这里钉死。
 */
public final class ExitFallbackPolicy {

    /** 下一步：直接回桌面（无障碍全局动作可用）。 */
    public static final int STEP_GLOBAL_ACTION = 0;

    /** 下一步：拉起本应用桌面（本应用是默认桌面，零授权）。 */
    public static final int STEP_HOME_INTENT = 1;

    /** 下一步：跳系统无障碍设置页（前两条都不通时必须给这条，否则是死路）。 */
    public static final int STEP_OPEN_SETTINGS = 2;

    /**
     * 边缘滑动返回的触发宽度（屏幕宽度的百分比）。
     *
     * <p>取 12%：1280×768 上是左右各约 153px，与手机上常见的「返回手势区」同量级；
     * 太窄在颠簸车机上划不中，太宽会与 Dock 最左/最右图标抢起手。
     */
    public static final int EDGE_BAND_PERCENT = 12;

    /**
     * 边缘滑动要走过的最小横向位移（屏幕宽度的百分比）。
     *
     * <p>取 8%：1280 上约 102px。比 {@code TouchGestureRules.PAGE_SWIPE_MIN_PX}（48px）
     * 大一档——翻页是「在桌面上左右划」，返回是「从边上往里划」，后者更容易误触，
     * 所以要求划得更长才算数。
     */
    public static final int EDGE_SWIPE_MIN_PERCENT = 8;

    private ExitFallbackPolicy() {
    }

    /**
     * 无障碍此刻能不能执行全局动作。
     *
     * <p>判据只问「服务真连上了吗」——{@code isEnabled} 只看系统设置里那条记录，
     * 记录在而服务还没绑上时执行同样会失败。两条都得成立才算可用。
     *
     * @param serviceEnabled   系统设置里这条授权记录在不在
     * @param serviceConnected 服务对象此刻是不是真的绑上了
     * @return true 表示可以发全局动作
     */
    public static boolean accessibilityReady(boolean serviceEnabled, boolean serviceConnected) {
        return serviceEnabled && serviceConnected;
    }

    /**
     * 「回桌面」的下一步该做什么。
     *
     * @param accessibilityReady {@link #accessibilityReady} 的结论
     * @param isDefaultHome      本应用是不是默认桌面
     * @return {@link #STEP_GLOBAL_ACTION} / {@link #STEP_HOME_INTENT} / {@link #STEP_OPEN_SETTINGS}
     */
    public static int nextStep(boolean accessibilityReady, boolean isDefaultHome) {
        if (accessibilityReady) {
            return STEP_GLOBAL_ACTION;
        }
        if (isDefaultHome) {
            return STEP_HOME_INTENT;
        }
        // 两条都不通：必须给「跳设置页」这条，不许只弹一句提示就没了
        return STEP_OPEN_SETTINGS;
    }

    /**
     * 这一步是不是「需要引导用户去开无障碍」。
     *
     * <p>只有 {@link #STEP_OPEN_SETTINGS} 需要：其余两条都能当场出去，
     * 这时再推一个设置页只是噪音。
     *
     * @param step {@link #nextStep} 的结论
     * @return true 表示该给「一键去开无障碍」
     */
    public static boolean needsAccessibilityGuide(int step) {
        return step == STEP_OPEN_SETTINGS;
    }

    /**
     * 菜单里那两项（返回 / 最近任务）此刻是不是只能给说明。
     *
     * <p>与「回桌面」不同，这两项<b>没有</b>不要授权的替代路——全局返回是系统动作，
     * 没有授权就真的做不到。所以它们不可用时统一走「说明 + 一键跳设置页」，
     * 而不是像过去那样只弹一句说不到哪去的 Toast。
     *
     * @param accessibilityReady {@link #accessibilityReady} 的结论
     * @return true 表示此刻不可用
     */
    public static boolean navActionsBlocked(boolean accessibilityReady) {
        return !accessibilityReady;
    }

    /**
     * 屏幕宽度下，边缘手势带的宽度（像素）。
     *
     * @param screenWidthPx 屏幕宽度；非正时返回 0
     * @return 左右各一条带的宽度
     */
    public static int edgeBandPx(int screenWidthPx) {
        if (screenWidthPx <= 0) {
            return 0;
        }
        return screenWidthPx * EDGE_BAND_PERCENT / 100;
    }

    /**
     * 边缘滑动要走过的最小横向位移（像素）。
     *
     * @param screenWidthPx 屏幕宽度；非正时返回 0
     * @return 触发返回所需的最小 |dx|
     */
    public static int edgeSwipeMinPx(int screenWidthPx) {
        if (screenWidthPx <= 0) {
            return 0;
        }
        return screenWidthPx * EDGE_SWIPE_MIN_PERCENT / 100;
    }

    /**
     * 这一笔起手是不是在左/右边缘带内。
     *
     * @param startX        按下点 x
     * @param screenWidthPx 屏幕宽度
     * @return true 表示从边缘起手（可以升级成返回手势）
     */
    public static boolean isEdgeStart(int startX, int screenWidthPx) {
        if (screenWidthPx <= 0) {
            return false;
        }
        int band = edgeBandPx(screenWidthPx);
        return startX <= band || startX >= screenWidthPx - band;
    }

    /**
     * 这一笔够不够算一次「边缘滑动返回」。
     *
     * <p>两个条件同时成立：<b>从边缘起手</b>、并且<b>横向位移够长</b>。
     * 不看方向：从左边缘往右划、从右边缘往左划都是「回上一层」，
     * 与手机上的边缘返回同一条。
     *
     * @param startX        按下点 x
     * @param dx            相对按下点的横向位移（可负）
     * @param screenWidthPx 屏幕宽度
     * @return true 表示该触发返回
     */
    public static boolean isEdgeBackGesture(int startX, int dx, int screenWidthPx) {
        if (!isEdgeStart(startX, screenWidthPx)) {
            return false;
        }
        return Math.abs(dx) >= edgeSwipeMinPx(screenWidthPx);
    }

    /**
     * 无障碍没开时给车主的那一句人话。
     *
     * <p>写清两件事：<b>现在能做什么</b>（按下面那枚按钮去开 / 或者用边缘滑动），
     * 以及<b>为什么要开</b>。不写「请到设置里开启」这种指不到路的句子。
     *
     * @param actionName 那个动作的名字（「返回」「回桌面」「最近任务」）
     * @return 一句可读的说明；参数为空时返回空串（由调用方回落自己的默认文案）
     */
    public static String blockedHint(String actionName) {
        if (actionName == null || actionName.trim().isEmpty()) {
            return "";
        }
        return "「" + actionName + "」需要无障碍服务。按下面的按钮去开启；"
                + "没开也能用屏幕左右边缘向内滑动返回。";
    }

    /**
     * 全局动作号是否属于「受无障碍授权约束的那几项」。
     *
     * <p>息屏不在其中：它有自己的版本门槛（API 28），与授权是两件事。
     *
     * @param action {@link GlobalActionBridge} 的动作号
     * @return true 表示这一项没授权就做不到
     */
    public static boolean requiresAccessibility(int action) {
        return action == GlobalActionBridge.ACTION_BACK
                || action == GlobalActionBridge.ACTION_HOME
                || action == GlobalActionBridge.ACTION_RECENTS;
    }
}
