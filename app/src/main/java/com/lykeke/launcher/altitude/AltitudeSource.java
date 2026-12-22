package com.lykeke.launcher.altitude;

/**
 * 海拔来源契约（数据层，零 {@code android.*}）。
 *
 * <p>三个方法就是全部：{@link #current()} 读当前值、{@link #start()} 开始、
 * {@link #stop()} 停。**没有 Listener**：海拔是「一张卡上的一行字」，
 * 界面打开时按自己的节拍问一次 {@code current()} 就够了；反过来推回调会让
 * 界面生命周期与定位回调绑在一起，卡一收起来就得记得反注册——那是老车机上
 * 最容易漏、也最费电的一类泄漏。
 *
 * <p><b>生命周期契约</b>（实现方必须照此执行，{@code AltitudePlatformTest} 逐条钉住）：
 * <ol>
 *   <li>构造<b>不</b>注册任何监听。构造只发生在用户打开海拔显示的那一刻，
 *       但即便如此也不许在构造函数里动手——{@code 项目约定.md} §3「极简启动」；</li>
 *   <li>{@link #start()} 幂等：重复调用不重复注册；</li>
 *   <li>{@link #stop()} 幂等，且停掉之后 {@link #current()} 仍返回上一次的读数
 *       （界面还能显示「最后一次已知海拔」），但不再更新；</li>
 *   <li>{@link #current()} 永远不抛异常，拿不到数据就返回
 *       {@link AltitudeReading#UNAVAILABLE}，**绝不返回 0 米**。</li>
 * </ol>
 */
public interface AltitudeSource {

    /**
     * 当前海拔读数。
     *
     * @return 读数；没有可用数据时为 {@link AltitudeReading#UNAVAILABLE}，绝不返回 {@code null}
     */
    AltitudeReading current();

    /** 开始采集（只在用户打开海拔显示时调）。幂等。 */
    void start();

    /** 停止采集并反注册所有监听。幂等。 */
    void stop();
}
