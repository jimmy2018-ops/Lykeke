package com.lykeke.launcher.climate;

/**
 *
 * <p>加热通风记忆要先回答「本机有没有座椅控制信号」。
 * 这条判断与版本无关，是<b>这台车的事实</b>：同为 API 19 的两台车，一台开放了座椅
 * 控制、一台没有。因此不放在能力门里比版本，由本接口的<b>注入源</b>回答。
 *
 * <p><b>拿不到就如实说拿不到</b>：实现只在确实拿到厂商座椅通道时让
 * {@link #isReady()} 返回 true；没拿到就 false，界面据此置灰并给出人话原因，
 * 不拿演示值冒充、不假装成功。
 *
 * <p>本批次没有可注入的真实座椅通道，默认源 {@link #UNAVAILABLE} 恒为不可用；
 * 将来 data 层探到厂商座椅接口后，用同一接口注入真实现，业务侧与界面都不用改。
 *
 * <p>分层：本接口是 domain 层契约，只被 {@code climate/} 的业务控制器依赖，
 * 不依赖任何 View、不落盘、不做网络外联。
 */
public interface SeatSignalSource {

    /**
     * 本机是否真的具备座椅控制信号。
     *
     * @return true 表示座椅档位可以真下发到车上；false 表示拿不到信号
     */
    boolean isReady();

    /**
     * 注册「解锁 / 开门」事件（留给将来需要上车触发的功能）。
     *
     * <p>返回是否注册成功：无座椅信号的源直接拒绝，调用方据此不假装已接上。
     *
     * @param listener 事件回调；为 null 时忽略
     * @return true 表示事件通道已接上
     */
    boolean registerUnlockListener(UnlockListener listener);

    /**
     * 摘掉先前注册的解锁事件回调；未注册过时是空操作。
     *
     * <p>供开关关闭时退订，避免一个常驻源上挂着已经失效的监听。
     *
     * @param listener 先前注册的回调；为 null 时忽略
     */
    void unregisterUnlockListener(UnlockListener listener);

    /** 解锁 / 开门事件回调。 */
    interface UnlockListener {

        /** 车辆解锁或车门打开一次。 */
        void onUnlocked();
    }

    /**
     * 本批次默认源：本机没有座椅信号，任何查询都如实回答不可用。
     *
     * <p>这是「没接信号源」时的收口，不是漏接：业务侧拿到它就是置灰，
     * 不会出现「按钮亮着、点了没反应」的假成功。
     */
    SeatSignalSource UNAVAILABLE = new SeatSignalSource() {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public boolean registerUnlockListener(UnlockListener listener) {
            return false;
        }

        @Override
        public void unregisterUnlockListener(UnlockListener listener) {
        }
    };
}
