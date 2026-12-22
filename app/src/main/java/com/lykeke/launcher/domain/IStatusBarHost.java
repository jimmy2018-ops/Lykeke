package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>这一半为什么只做接口</b>：差距表 #39 原文要两件事——「按包名隐藏 Dock」（能做）
 * 与「写系统状态栏隐藏位」（做不到）。后者的判据是 {@code StatusBarManager} 的
 * {@code disable(int)}，那是 {@code STATUS_BAR} / {@code EXPAND_STATUS_BAR} 两个
 * {@code signature|privileged} 级权限，非原厂拿不到；本工程<b>不新增这两个权限</b>
 * （派单红线：不许新增权限）。所以：
 * <ul>
 *   <li>接口 + 探测 + 默认降级 + 界面置灰 + 文档，四件套写全；</li>
 *   <li>有平台签名的人换一个实现就能接上，界面与判定一行不改；</li>
 *   <li>没有签名的人看到的是「本机做不到，缺什么，怎么申请」，不是一句「不支持」。</li>
 * </ul>
 *
 * <p><b>为什么探测与执行分成两个方法</b>：探测回答「这条路通不通」（一次性、可缓存），
 * 执行回答「这一次成没成」。两者混成一个 boolean 就会出现「上次通、这次没通，界面还写着能用」。
 *
 * <p>所有方法都不得抛异常；做不到时如实返回 false 并把原因写进 {@link #unavailableReason()}。
 */
public interface IStatusBarHost {

    /**
     * 本机这一档能不能改状态栏隐藏位。
     *
     * <p>默认实现恒 false：缺 {@code STATUS_BAR} / {@code EXPAND_STATUS_BAR} 两个系统级权限。
     *
     * @return true 表示这条路通
     */
    boolean isSupported();

    /**
     * 请求隐藏 / 显示状态栏。
     *
     * @param hidden true 表示请求隐藏
     * @return true 表示系统接受了这次请求
     */
    boolean setStatusBarHidden(boolean hidden);

    /**
     * 状态栏此刻是否被本应用隐藏（只读查询）。
     *
     * @return true 表示处于隐藏态；做不到时恒 false
     */
    boolean isStatusBarHidden();

    /** 做不到的原因（人话）。可用时返回空串，绝不返回 null。 */
    String unavailableReason();
}
