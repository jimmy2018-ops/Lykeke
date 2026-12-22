package com.lykeke.launcher.task;

/**
 * 「打开网址」的系统跳转抽象（domain 层接口，平台实现见 {@link PlatformUrlOpener}）。
 *
 * <p>与 {@link IHotspotSwitch} 同一分工：执行器只问两件事——「这台车机有没有能把
 * 网页打开的应用」和「把这一条交出去成不成」，具体走哪个 Intent、怎么查安装情况
 * 全在平台实现里。这样 {@link OpenUrlExecutor} 的每条分支都能在 JVM 上钉死。
 *
 * <p>实现方必须遵守两条：
 * <ol>
 *   <li>只接受 {@link UrlRules#isAllowed} 为 true 的网址（白名单在 {@link UrlRules}，
 *       不在实现里另写一份）；</li>
 *   <li>任何情况下都不抛异常，失败一律返回 false。</li>
 * </ol>
 */
public interface IUrlOpener {

    /**
     * 本机有没有能打开网页的应用。
     *
     * @param url 已通过合法性判定的网址
     * @return true 表示至少有一个应用能处理
     */
    boolean hasBrowser(String url);

    /**
     * 发起跳转。
     *
     * <p>实现方内部应先确认 {@link #hasBrowser(String)}，别把「没装浏览器」变成一次
     * 未捕获的 {@code ActivityNotFoundException}。
     *
     * @param url 已通过合法性判定的网址
     * @return true 表示系统接受了本次请求；被拒绝时返回 false
     */
    boolean open(String url);
}
