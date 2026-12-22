package com.lykeke.launcher.dashboard;

/**
 * 仪表投屏契约（domain 层，纯 Java）。
 *
 * <p><b>两个方向，两件不同的事</b>：
 * <ul>
 *   <li><b>推数据</b>（只读方向）：把导航信息、车道信息往仪表推，不注册任何回调接口、
 *       不实现仪表回传动作（开始/停止/静音/收藏/历史），全部方法无返回值——能不能推由
 *       {@link #isSupported()} 回答；</li>
 *       由 {@link #setPresentation(boolean)} 执行、{@link #canSetPresentation()} 回答可行性。
 *       两者判据不同：本机完全可能「推得进去但开不了画面」，也可能反过来。</li>
 * </ul>
 *
 * <p>为什么开关必须进契约、不许由调用方反射绕开：开关要碰 OEM 的 {@code DimInteraction}
 * 与 {@code DimSupportManager}，那些类名只许留在 data 层；上层（desktop / keys / ui）
 * 若自己 {@code Class.forName}，OEM 标识就散进了业务层，分层立刻破掉。
 *
 * <p><b>不抛异常</b>：实现内部逐方法兜底，任何情况下不向上抛（含 {@code Error}）；
 * 失败只记日志，由返回值表达。
 *
 * <p><b>不阻塞</b>：只做一次反射调用即返回，不 sleep、不做 IO、不开线程；只在主线程调用。
 *
 * <p><b>null 语义</b>：{@code updateLaneInfo(null)} = 清空车道；
 * {@code updateNavigationInfo(null)} = 按未导航推；{@link #clear()} = 全清。
 *
 * <p><b>幂等</b>：{@link #notifyStarted()} / {@link #notifyStopped()} / {@link #clear()} /
 * {@link #setPresentation(boolean)} 均可重复调用。
 */
public interface IDashboardCast {

    /** 本机能不能<b>推数据</b>：{@code create()} 与 {@code getNaviInteraction()} 都成功才 true。 */
    boolean isSupported();

    /** 推整包导航信息。info 为 null 时按「未导航」处理，不清空其它分项。 */
    void updateNavigationInfo(NaviCastInfo info);

    /** 推车道信息。lanes 为 null 或空数组 = 清空车道。 */
    void updateLaneInfo(LaneCastInfo[] lanes);

    /** 导航开始：通知仪表进入逐向导航态。 */
    void notifyStarted();

    /** 导航结束：通知仪表退出逐向导航态（不负责清数据，清数据用 {@link #clear()}）。 */
    void notifyStopped();

    /** 清空投屏：状态置 0 + 车道清空 + 退出逐向导航，三件事各自独立兜底。 */
    void clear();

    /**
     * 开关仪表投屏。
     *
     * @param on true=让仪表显示导航画面，false=退出
     * @return 真的做成返回 true；两条出口都失败返回 false（不假装成功）
     */
    boolean setPresentation(boolean on);

    /** 本机能不能开关投屏（与能否推数据是两件不同的事）。 */
    boolean canSetPresentation();
}
