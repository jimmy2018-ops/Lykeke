package com.lykeke.launcher.task;

/**
 * WiFi 热点开关的抽象（domain 层接口，平台实现见 {@link PlatformHotspotSwitch}）。
 *
 * <p>把「读热点状态 / 改热点状态」两件事从 {@link HotspotExecutor} 里隔离出来：
 * 执行器只关心「现在是什么状态、要变成什么状态、系统认不认」，
 * 具体走哪个反射方法、拿不到 WifiManager 时怎么办，全在平台实现里。
 *
 * <p>单测用假件实现本接口即可模拟 {@code WifiManager} 的
 * {@code isWifiApEnabled()} / {@code setWifiApEnabled(cfg, on)} 行为，
 * 不需要真机、不需要 Robolectric。
 */
public interface IHotspotSwitch {

    /**
     * 当前热点是否已开启。
     *
     * @return true 表示热点开着；拿不到系统服务或系统异常时返回 false（按未开处理）
     */
    boolean isEnabled();

    /**
     * 请求打开 / 关闭热点。
     *
     * @param on true 打开，false 关闭
     * @return true 表示系统接受了本次请求；权限不足、方法不存在、系统拒绝时返回 false
     */
    boolean setEnabled(boolean on);
}
