package com.lykeke.launcher.camera360;

/**
 *
 * <ul>
 *   <li>车机侧 {@code com.ecarx.action.*} 广播族里只有档位与雷达两路被实测过，
 *       没有一条公开的「转向灯」action；</li>
 *   <li>820A 厂商 SDK 的 {@code ILighting} 只有 15 个设备枚举
 *       （{@code DEVICE_*_LAMPS} 近光/远光/雾灯/刹车灯…），<b>转向灯不在这个枚举里</b>
 *       （见 {@code docs/820A剩余3块车控架构.md} 第 138 / 311 行）；</li>
 *   <li>本机无设备、无平台签名，无法验证「哪条广播/哪个属性是转向灯」。</li>
 * </ul>
 * 所以这一路<b>不能凭空实现</b>，但也不能把功能删掉。本接口就是那条缝：
 * 现在没有任何实现能拿到信号，界面据此置灰并写明原因；将来某个固件有了信号，
 * 只需要写一个实现交给 {@link Camera360Controller#setTurnSignalSource}，
 * 界面自动从「本机不支持」变成可配，<b>一行界面代码都不用改</b>。
 *
 * <p><b>契约口径</b>：
 * <ul>
 *   <li>{@link #isAvailable()} 回答「本机现在真能读到转向灯吗」，读不到一律 false——
 *       宁可置灰，不要给一个永远返回「关」的假源；</li>
 *   <li>{@link #read()} 返回三态之一（{@link #SIDE_NONE} / {@link #SIDE_LEFT} /
 *       {@link #SIDE_RIGHT}），它是<b>瞬时</b>状态，源自己不做防抖与延时，
 *       那些归 {@link Camera360Controller} 的既有管线；</li>
 *   <li>所有方法都不得抛异常（读失败降级为 {@link #SIDE_NONE} 并写 {@link #reason()}）。</li>
 * </ul>
 *
 * <p>零 Android import，可在 JVM 单测里直接实现与断言。
 */
public interface TurnSignalSource {

    /** 没有打转向灯（也包含「左右都灭」的双闪间隙）。 */
    int SIDE_NONE = 0;

    /** 左转向灯。 */
    int SIDE_LEFT = 1;

    /** 右转向灯。 */
    int SIDE_RIGHT = 2;

    /**
     * 本机此刻能不能读到转向灯。
     *
     * <p>false 时界面把「转向灯触发」那一项置灰并显示 {@link #reason()}，
     * 但<b>配置项本身保留</b>（用户已存的开关不会被抹掉）。
     *
     * @return true 表示这一路信号可用
     */
    boolean isAvailable();

    /**
     * 读一次瞬时转向灯状态。
     *
     * @return {@link #SIDE_NONE} / {@link #SIDE_LEFT} / {@link #SIDE_RIGHT}；不可用时恒为
     *         {@link #SIDE_NONE}
     */
    int read();

    /** 不可用原因（人话文案）；可用时返回空串，绝不返回 null。 */
    String reason();
}
