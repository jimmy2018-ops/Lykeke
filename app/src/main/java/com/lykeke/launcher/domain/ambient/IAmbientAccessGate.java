package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯页面准入门契约（domain 层，纯 Java；由 composition 注入实现）。
 *
 * <p>ARCHITECTURE.md §2.24.8.1：只查当前 FeatureAccess / EffectiveGate 内存门，
 * open、后台构造前、刷新授权前各复核一次；失败关闭资源并报告 DENIED。
 */
public interface IAmbientAccessGate {

    /** 当前是否允许打开氛围灯页面（纯内存判定，不读盘、不探测）。 */
    boolean canOpen();
}
