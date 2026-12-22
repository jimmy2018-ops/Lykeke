package com.lykeke.launcher.weather;

/**
 *
 * <p><b>为什么要有这层抽象</b>：目标车机的 820A 平台自带一套厂商天气服务，
 * 用它能拿到「车机当前所在地」的实况，比走公网少一次外联——老车机断网时这是唯一的活路。
 * 但厂商接口的类名、方法名、回调类型全是 OEM 标识符，按项目红线只能出现在 {@code data/} 层。
 * 于是业务层只认这个接口，{@code data/EcarxWeatherSource} 才是真正反射的那一份。</p>
 *
 * <p><b>契约</b>：<ul>
 *   <li>必须<b>永不抛异常</b>。车机上没有厂商库是常态，接口不可用就返回 {@code null}，
 *       由调用方继续走下一级兜底；</li>
 *   <li>必须有<b>超时上界</b>。厂商回调是异步的，超时没回就当没拿到，绝不把界面卡在
 *       「天气加载中…」；</li>
 *   <li>拿不到就返回 {@code null}，<b>不返回半截假数据</b>——没有读数时宁可返回 null，
 *       让调用方去走网络与缓存，也不补一个 0 度或「多云」。</li>
 * </ul>
 */
public interface OemWeatherSource {

    /**
     * 车机 SDK 是否在本机可用（类在不在、工厂方法能不能找到）。
     *
     * <p><b>与 {@link #query} 同一判据</b>：探测走的反射查找与实际调用是同一段代码，
     * 不允许出现「探测说支持、调用却失败」两套逻辑。
     *
     * @return 可用返回 true
     */
    boolean available();

    /**
     * 问一次车机天气，阻塞到拿到或超时。
     *
     * @param latitude  纬度
     * @param longitude 经度
     * @return 有读数的天气对象；接口缺失 / 超时 / 回调没数据时返回 {@code null}
     */
    Weather query(double latitude, double longitude);
}
