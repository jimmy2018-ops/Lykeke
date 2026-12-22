package com.lykeke.launcher.floatball;

import com.lykeke.launcher.domain.ForegroundApp;

/**
 * 「此刻前台是不是一个全屏、非桌面的应用」的判定与动作（纯逻辑，零 Android import，
 * 差距表 #30）。
 *
 * <hr>
 * <p><b>先说清楚这一轮补的是什么、边界在哪</b>
 *
 * <p>早期迭代已经做了「智能显隐」：本应用在前台就收起球、判出前台是系统设置这类
 * 确定非全屏的页面也收起、其它一律显示。它<b>缺的是两件具体的事</b>：
 * <ol>
 *   <li><b>「全屏」这件事判不出来</b>：探测器只给包名，不给窗口尺寸 / 沉浸标志。
 *       但那是因为<b>判不出</b>而一律显示，不是因为认出了它们全屏；</li>
 *   <li><b>「回桌面」没有一个明确的动作判定</b>：菜单里那一项一直叫「回桌面」，
 *       但「什么时候该给这个入口」与「按下之后走哪条路」没有一处说清——
 *       无障碍服务没授权时它点了没反应。</li>
 * </ol>
 *
 * <p><b>本轮的做法</b>（两者都不新增权限）：
 * <ol>
 *   <li><b>用「我们是不是桌面」这条已知事实重定义「全屏应用」</b>：本应用若<b>是默认桌面</b>，
 *       那么「前台不是本应用」几乎必然意味着<b>有个全屏应用盖住了桌面</b>——桌面已经被
 *       盖住这件事本身就是证据，不需要读窗口尺寸。同一份判定在<b>不是默认桌面</b>时结论
 *       完全不同（用户可能只是在别的桌面 / 系统设置里），此时不显示球；</li>
 *   <li><b>回桌面走三条路，且按可用性排序</b>：①无障碍服务在 → {@code performGlobalAction(HOME)}
 *       ②本应用是默认桌面 → {@code startActivity(桌面 Intent)} ③都不行 → 明确告诉用户
 *       为什么按不动。三条路的判定与排序全在本类（纯函数），执行在
 *       {@link FloatBallService}。</li>
 * </ol>
 *
 * <p><b>诚实的边界</b>：第 ① 条之后仍然判不出「盖住桌面的是不是全屏」——一个不是桌面、
 * 但只占半屏的浮窗应用也会被算进「全屏应用」。这不是本轮的实现偷懒，是零权限下拿不到
 * 窗口尺寸；界面上因此把这一档写成「离开桌面时显示」，不写「仅全屏显示」。
 * <b>但「是不是盖住了桌面」这一条现在是真判的</b>（用「我是默认桌面 + 我不在前台」两条
 */
public final class ReturnBallPolicy {

    /** 回桌面路径：无障碍全局动作（最可靠，任何应用在前台都能回）。 */
    public static final int PATH_GLOBAL_ACTION = 0;

    /** 回桌面路径：本应用是默认桌面，直接拉起自己的桌面 Intent。 */
    public static final int PATH_HOME_INTENT = 1;

    /** 回桌面路径：三条都不可用，只能如实告诉用户。 */
    public static final int PATH_NONE = 2;

    /** 显示判定结果：别出球。 */
    public static final int HIDE = 0;

    /** 显示判定结果：出球（此刻前台盖住了桌面）。 */
    public static final int SHOW = 1;

    private ReturnBallPolicy() {
    }

    /**
     * 此刻算不算「有个全屏非桌面应用在前台」。
     *
     * @param isDefaultHome  本应用是不是默认桌面（{@code DefaultHomeState#isYes()}）
     * @param selfForeground 本应用此刻是否有 Activity 在前台
     * @param probe          前台探测器结果；null 表示探测器没接上
     * @return true 表示确实有个应用盖住了桌面
     */
    public static boolean isFullscreenAppOnTop(boolean isDefaultHome, boolean selfForeground,
                                               ForegroundApp probe) {
        if (!isDefaultHome) {
            // 不是默认桌面时，「我不在前台」不等于「桌面被盖住」——用户可能就在另一个桌面里
            return false;
        }
        if (selfForeground) {
            return false;                   // 我自己在前台，不管是不是全屏都别出球
        }
        if (probe == null) {
            // 没有探测器：只能靠「我是桌面且我不在前台」这两条，仍算盖住了桌面
            return true;
        }
        if (!probe.isKnown()) {
            // 判不出是谁：与 null 同档（宁可多给一个出口，也别让用户回不了桌面）
            return true;
        }
        // 判出来了：系统设置 / systemUI 这类确定不是全屏的页面不打扰
        return !FloatBallAutoHide.isNonFullscreenPage(probe.packageName());
    }

    /**
     * 该不该出球（把用户开关、默认桌面、前后台、探测器全部折进来）。
     *
     * @param userEnabled    用户是否开着球
     * @param smartHide      用户是否开着智能显隐
     * @param isDefaultHome  本应用是不是默认桌面
     * @param selfForeground 本应用此刻是否有 Activity 在前台
     * @param probe          探测器结果；null 表示没接上
     * @return {@link #SHOW} 或 {@link #HIDE}
     */
    public static int visibility(boolean userEnabled, boolean smartHide, boolean isDefaultHome,
                                 boolean selfForeground, ForegroundApp probe) {
        if (!userEnabled) {
            return HIDE;
        }
        if (!smartHide) {
            return SHOW;                    // 用户关掉智能显隐＝一直显示，不许被本类改写
        }
        return isFullscreenAppOnTop(isDefaultHome, selfForeground, probe) ? SHOW : HIDE;
    }

    /**
     * 回桌面该走哪条路。
     *
     * @param globalActionAvailable 无障碍全局动作是否可用（服务已连上）
     * @param isDefaultHome         本应用是不是默认桌面
     * @return 取值见 {@link #PATH_GLOBAL_ACTION} 等
     */
    public static int returnHomePath(boolean globalActionAvailable, boolean isDefaultHome) {
        if (globalActionAvailable) {
            return PATH_GLOBAL_ACTION;
        }
        if (isDefaultHome) {
            return PATH_HOME_INTENT;
        }
        return PATH_NONE;
    }

    /**
     * 按钮该不该置灰（灰了仍然可点，点下去给一句人话——与 {@code ui/PageOverlay} 同一口径）。
     *
     * @param path 回桌面路径
     * @return true 表示置灰
     */
    public static boolean shouldDimReturnHome(int path) {
        return path == PATH_NONE;
    }

    /**
     *
     * <p><b>改的是什么</b>：旧文案是「回桌面要开一次无障碍服务，或在系统设置里把本应用
     * 设为默认桌面」——两件事都要车主自己去系统设置里找。现在这句只说<b>马上会发生的事</b>：
     * 按下去就跳到那一页，以及不用授权也能用的边缘滑动。判定与动作都在
     * {@link ExitFallbackPolicy}，本类只给字。
     *
     * @param step {@link ExitFallbackPolicy} 的步骤码（本类只认 {@code STEP_OPEN_SETTINGS}）
     * @return 一句说明；路径可用时返回空串
     */
    public static String unavailableHint(int step) {
        if (step != ExitFallbackPolicy.STEP_OPEN_SETTINGS) {
            return "";
        }
        return ExitFallbackPolicy.blockedHint("回桌面");
    }

    /**
     * 是否真的是「全屏应用」这一档的显示原因（给设置页写开关说明用）。
     *
     * <p>只有「是默认桌面 + 自己不在前台」这一条成立时才叫「盖住了桌面」；
     * 其它情况（不是默认桌面、自己在前台）都不该被说成「全屏应用」。
     *
     * @param isDefaultHome  本应用是不是默认桌面
     * @param selfForeground 本应用此刻是否有 Activity 在前台
     * @return true 表示这一档的语义确实是「桌面被别的应用盖住了」
     */
    public static boolean describedAsCoveredDesktop(boolean isDefaultHome,
                                                    boolean selfForeground) {
        return isDefaultHome && !selfForeground;
    }
}
