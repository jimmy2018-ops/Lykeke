package com.lykeke.launcher.ui;

/**
 *
 * <p><b>为什么有这个接口</b>：{@code ui/} 不许 import {@code data/}（{@code ARCHITECTURE.md}
 * §1.2「禁止 UI 直接 new data 类」）。{@code ProbeWriteAction} 原本直连四个 data 类
 * （探测器 / 写请求 / 写通路实现 / 驻车状态），越了那条红线。改成构造注入后，
 * 本类只认这个出口，真正碰反射与厂商 SDK 的实现放在组合根（{@code ProbeWriteBridge}）。
 *
 * <p><b>为什么接口放在 {@code ui/} 而不是 {@code domain/}</b>：本口只有这一个页面用，
 * 塞进 {@code domain/} 会让业务层多背一份「诊断页怎么探写能力」的知识。放在使用方一侧，
 * 由组合根实现，是构造注入的常规形态。
 *
 * <p><b>安全语义由实现负责，契约把话说死</b>：
 * <ul>
 *   <li>{@link #currentPowerValue()} <b>读不到就必须返回 {@code null}</b>，
 *       调用方据此<b>放弃真写</b>——宁可不测，也不拿一个编出来的值去改车；</li>
 *   <li>{@link #writeBack(int)} 只接受<b>调用方给的当前值</b>，实现不得自己编新值；</li>
 *   <li>{@link #parked()} 只有<b>确证</b>在驻车才为 true，未知一律 false。</li>
 * </ul>
 */
public interface IHvacWritePort {

    /**
     * 探测用的字段编号（空调总开关）。
     *
     * <p>由实现给出，页面不认识字段编号本身——那是 {@code data/IHvacWriteChannel.HvacWrite} 的知识。
     *
     * @return 字段编号
     */
    int probeField();

    /**
     * 空调总开关的<b>真实</b>当前值。
     *
     * <p>「真实」是硬要求：读的是车辆信号源当下回报的值，不是界面上次显示的值，
     * 也不是演示态的默认值。拿不到就返回 {@code null}，调用方会因此整步放弃。
     *
     * @return 1 表示开着、0 表示关着；{@code null} 表示本机读不到真实值
     */
    Integer currentPowerValue();

    /**
     * 静态三步是否全过（类在 / 写方法在 / 权限过）。
     *
     * <p>纯只读、无副作用，页面构造时调一次决定按钮是否可用。
     *
     * @return true 表示可以进入确认框
     */
    boolean staticReady();

    /**
     * 是否<b>确证</b>车辆在驻车。
     *
     * @return true 表示允许真写一次
     */
    boolean parked();

    /**
     * 把 {@code power} 写回车上一次（第 ④ 步）。
     *
     * @param power 要写回的值，必须是 {@link #currentPowerValue()} 给出的那个数
     * @return {@code null} 表示这一次真的写成了；非 null 是「没写成」的人话原因
     */
    String writeBack(int power);
}
