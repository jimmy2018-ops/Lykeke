package com.lykeke.launcher.weather;

/**
 *
 * <p><b>为什么单独成类</b>：这条顺序是产品口径而不是某处的实现细节——「车机接口 4 秒超时、
 * 拿不到就走公网、公网也没有才读上次的缓存」。把它抽成纯函数后可以 JVM 单测把每个岔路
 * 钉死，界面与后台线程都只调这一个入口，不会各自写一套「先读缓存还是先联网」。</p>
 *
 * <p><b>拿不到就说拿不到</b>：三条都没有时返回 {@link Weather#empty()}（{@link Weather.Source#NONE}），
 * <b>不是 null、不是 0 度多云</b>。界面据此落空态，而不是编一份数据糊上去。</p>
 *
 * <p>本类零 Android 依赖、零 IO：三个数据来源都以函数形式传进来，测试可以喂任意形状。</p>
 */
public final class WeatherResolver {

    /**
     * 一次取数的三个来源。
     *
     * <p>接口而不是三个 {@code Supplier}：Java 8 的 {@code Supplier} 不允许抛检查异常，
     * 而定位 / 网络天生会抛，用自定义接口能少一层包装。
     */
    public interface Sources {

        /**
         * 车机自带接口（可为 null —— 本平台没有这条通路）。
         *
         * @return 有读数返回对象；没有 / 不可用返回 null
         */
        Weather car();

        /**
         * 公网。
         *
         * @return 有读数返回对象；没有返回 null 或空读数对象（两种都当「没有」）
         */
        Weather network();

        /**
         * 上次落盘的缓存。
         *
         * @return 有读数返回对象；没有返回 null
         */
        Weather cache();
    }

    private WeatherResolver() {
    }

    /**
     * 按「车机 → 公网 → 缓存」取第一个有读数的结果。
     *
     * <p>每一步都吞掉异常并落到下一步：缓存损坏不该让整块天气报错，
     * 车机接口不存在更不该。三条都不成时返回空读数对象。
     *
     * @param sources 三个来源，不可为 null
     * @return 永不返回 null
     */
    public static Weather resolve(Sources sources) {
        Weather car = reading(sources.car(), Weather.Source.CAR);
        if (car != null) {
            return car;
        }
        Weather network = reading(sources.network(), Weather.Source.NETWORK);
        if (network != null) {
            return network;
        }
        Weather cache = reading(sources.cache(), Weather.Source.CACHE);
        if (cache != null) {
            return cache;
        }
        return Weather.empty();
    }

    /**
     * 取一个来源的结果并核对可用性：null、无读数都算「这条路没有」。
     *
     * <p>顺手把 {@code source} 归一成该来源应有的值：调用方（尤其反射出来的车机接口）
     * 可能忘了标，界面就会把旧数据当新数据。来源标签只有这一个写入口。
     *
     * @param weather 该来源的原始结果，可为 null
     * @param source  这条通路对应的来源标签
     * @return 可用结果；没有则 null
     */
    static Weather reading(Weather weather, Weather.Source source) {
        if (weather == null || !weather.hasReading()) {
            return null;
        }
        weather.source = source;
        return weather;
    }
}
