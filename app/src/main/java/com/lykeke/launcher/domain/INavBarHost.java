package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>它把两件事分开回答，混在一起就是骗人</b>：
 * <ol>
 *   <li><b>接管系统导航栏窗口</b>（{@link #tryAttachNavWindow()} /
 *       {@link #isProvidingSystemInsets()}）——要 {@code TYPE_NAVIGATION_BAR_PANEL}
 *       与 insets 供给，那是<b>系统签名</b>那一档，本工程拿不到。
 *       实现必须如实返回 false，并把原因写进 {@link #navWindowReason()}；</li>
 *   <li><b>四个导航动作</b>（{@link #performBack()} / {@link #performHome()} /
 *       {@link #performRecents()} / {@link #performDisplayOff()}）——走
 *       {@code AccessibilityService#performGlobalAction}，那是<b>公开 API + 无障碍权限</b>，
 *       任何车主都能自己授权。<b>这一半真做</b>。</li>
 * </ol>
 * 本工程不把两半揉成一个 {@code tryAttachNavWindow()} 就完事：
 * 做得到的写 true，做不到的写 false 并说明缺什么。
 *
 * <hr>
 * <p><b>为什么接口上不出现 {@code AccessibilityService}</b>：那是 Framework 实例化的类，
 * JVM 单测造不出来。接口只认「动作号 + 布尔结果」，真实实现活在
 * {@code floatball/AccessibilityNavBarHost}（复用既有 {@code GlobalActionService}，
 * 不新增服务），降级实现是 {@link UnavailableNavBarHost}。
 *
 * <p>所有方法都不得抛异常；任何读不到的东西按「不可用」返回，并让
 * {@link #navWindowReason()} / {@link #displayOffReason()} 说清为什么。
 */
public interface INavBarHost {

    /** 返回上一屏。 */
    int ACTION_BACK = 1;

    /** 回桌面。 */
    int ACTION_HOME = 2;

    /** 打开最近任务。 */
    int ACTION_RECENTS = 3;

    /** 息屏（对应 {@code GLOBAL_ACTION_LOCK_SCREEN}，28 起才有）。 */
    int ACTION_DISPLAY_OFF = 4;

    /**
     * 尝试接管系统导航栏窗口。
     *
     * <p><b>本工程永远返回 false</b>：那条路要系统签名（{@code TYPE_NAVIGATION_BAR_PANEL}），
     * 非原厂拿不到。方法保留不删的理由是「接口先行」——接上签名的人换实现即可，
     * 界面与判定一行不用改。
     *
     * @return true 表示真的接管了系统导航栏窗口
     */
    boolean tryAttachNavWindow();

    /**
     * 本应用此刻是否在向系统供给导航栏 insets。
     *
     * <p>只有 {@link #tryAttachNavWindow()} 成功之后才可能为 true；
     * 本工程恒 false（没有那条窗口，也就没有 insets 可供给）。
     *
     * @return true 表示 insets 由本应用负责
     */
    boolean isProvidingSystemInsets();

    /**
     * 执行一个导航动作。
     *
     * @param action {@link #ACTION_BACK} / {@link #ACTION_HOME} / {@link #ACTION_RECENTS}
     *               / {@link #ACTION_DISPLAY_OFF}
     * @return true 表示系统接受了这次请求
     */
    boolean perform(int action);

    /** 回桌面。等价于 {@code perform(ACTION_HOME)}。 */
    boolean performHome();

    /** 打开最近任务。等价于 {@code perform(ACTION_RECENTS)}。 */
    boolean performRecents();

    /** 返回上一屏。等价于 {@code perform(ACTION_BACK)}。 */
    boolean performBack();

    /** 息屏。等价于 {@code perform(ACTION_DISPLAY_OFF)}。 */
    boolean performDisplayOff();

    /**
     * 本设备这一档能不能执行该动作。
     *
     * @param action 动作号
     * @return true 表示这条路通（不代表这一刻一定能执行成功）
     */
    boolean canPerform(int action);

    /**
     * 该动作此刻不能执行的原因（人话）。可用时返回空串，绝不返回 null。
     *
     * @param action 动作号
     */
    String reasonOf(int action);

    /** 接管系统导航栏窗口做不到的原因；本工程恒为一句非空说明。 */
    String navWindowReason();

    /** 息屏做不到的原因（28 以下是这样）；能做到时返回空串。 */
    String displayOffReason();
}
