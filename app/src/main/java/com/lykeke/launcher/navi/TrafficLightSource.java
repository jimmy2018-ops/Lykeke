package com.lykeke.launcher.navi;

/**
 * 红绿灯灯态信号源契约（domain 层，纯 Java）。
 *
 * <p>三个方法就是这条信号的全部：<b>现在有没有</b>、<b>此刻是什么</b>、<b>变了叫我</b>。
 * 读法固定为「先问 {@link #isReady()}，再取 {@link #current()}」——这两步的顺序写进契约里，
 * 因为「无信号不占位」这条硬要求完全依赖它：视图只有先问出一个 false 才能整块收起来。
 *
 * <p><b>{@link #UNAVAILABLE} 是默认实现，也是唯一一个「恒 false / 恒 null」的实现</b>：
 * 本机拿不到广播时挂的就是它。它不是占位代码——正是它让界面在无信号时彻底不出现，
 * 也正因为有它，上层不必为「没有信号源」写第二条分支。
 */
public interface TrafficLightSource {

    /**
     * 此刻是否有可画的灯态。
     *
     * @return true 才允许取 {@link #current()} 并显示视图
     */
    boolean isReady();

    /**
     * 此刻的灯态快照。
     *
     * @return 灯态；{@link #isReady()} 为 false 时返回 null
     */
    TrafficLight current();

    /**
     * 登记一个变化回调（灯态更新与「信号消失」都走它）。
     *
     * @param listener 回调；null 忽略
     */
    void addListener(Listener listener);

    /**
     * 注销回调。
     *
     * <p>与 {@link #addListener(Listener)} 成对：桌面卡片会随模式切换反复 inflate，
     * 只有登记没有注销就等于每切一次多留一个死视图。
     *
     * @param listener 回调；null 忽略
     */
    void removeListener(Listener listener);

    /** 灯态变化回调。 */
    interface Listener {
        /**
         * 灯态变了。
         *
         * @param light 新灯态；传 null 表示信号消失（视图应收起，不留空壳）
         */
        void onTrafficLightChanged(TrafficLight light);
    }

    /**
     * 此刻该不该显示红绿灯视图（唯一判据，纯函数）。
     *
     * <p><b>这是「无信号不占位」那条硬要求的全部实现</b>：四个条件缺一不可——
     * 源存在、源自报 ready、取得到快照、快照本身可画。任一条不成立就是 {@code false}，
     * 视图随即 {@code GONE}，连一个像素的高度都不占。
     *
     * <p>为什么不只判 {@link #isReady()}：有的源会把「读秒归零」这一瞬间仍报 ready，
     * 此时画出来就是一个 {@code 0} 或空圆——那正好是「留空壳」，本方法把这一档也挡掉。
     *
     * @param source 信号源，可为 null
     * @return true 才允许显示
     */
    static boolean shouldShow(TrafficLightSource source) {
        if (source == null || !source.isReady()) {
            return false;
        }
        TrafficLight light = source.current();
        return light != null && light.isDrawable();
    }

    /** 恒不可用：本机没有灯态信号时的唯一实现。 */
    TrafficLightSource UNAVAILABLE = new TrafficLightSource() {
        @Override
        public boolean isReady() {
            return false;
        }

        @Override
        public TrafficLight current() {
            return null;
        }

        @Override
        public void addListener(Listener listener) {
            // 恒不可用，没有「变了」这件事可通知
        }

        @Override
        public void removeListener(Listener listener) {
            // 同上：一个都没登记过
        }
    };
}
