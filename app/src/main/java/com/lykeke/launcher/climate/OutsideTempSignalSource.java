package com.lykeke.launcher.climate;

/**
 *
 * <p>自动调温按「车内外温差」决定风量与温度，缺了车外温度就没有任何依据，
 * 因此它必须先回答「本机有没有车外温度信号」。
 *
 * <p><b>拿不到就如实说拿不到</b>：{@link #isReady()} 只在确实读到车外温度时返回 true；
 * 界面据此置灰「自动调温（实验性）」，不拿一个编出来的温度当依据。
 *
 * <p>本批次没有可注入的真实车外温度通道，默认源 {@link #UNAVAILABLE} 恒为不可用；
 * 将来 data 层探到公开温度通道后，用同一接口注入真实现，业务侧与界面都不用改。
 *
 * <p>分层：本接口是 domain 层契约，只被 {@code climate/} 的业务控制器依赖，
 * 不依赖任何 View、不落盘、不做网络外联。
 */
public interface OutsideTempSignalSource {

    /**
     * 本机是否真的具备车外温度信号。
     *
     * @return true 表示可以读到车外温度；false 表示拿不到信号
     */
    boolean isReady();

    /**
     * 读取当前车外温度。
     *
     * @return 车外温度（摄氏度）；拿不到返回 {@code null}
     */
    Float outsideTempC();

    /**
     * 本批次默认源：本机没有车外温度信号，任何读取都返回不可用与空值。
     */
    OutsideTempSignalSource UNAVAILABLE = new OutsideTempSignalSource() {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public Float outsideTempC() {
            return null;
        }
    };
}
