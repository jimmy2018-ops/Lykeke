package com.lykeke.launcher.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>要钉死的是<b>顺序</b>与<b>没有就没有</b>：车机先问、再公网、最后缓存；
 * 三条都不成时必须拿到一个空读数对象（{@link Weather.Source#NONE}），
 * 而不是 null、也不是补出来的 0 度多云。
 */
public class WeatherResolverTest {

    /** 造一份有读数的天气。 */
    private static Weather withTemp(double temp) {
        Weather w = new Weather();
        w.tempC = Double.valueOf(temp);
        w.sky = "晴";
        return w;
    }

    /** 依次记录调用顺序的桩。 */
    private static final class OrderRecorder implements WeatherResolver.Sources {

        private final StringBuilder order = new StringBuilder();
        private final Weather car;
        private final Weather network;
        private final Weather cache;

        OrderRecorder(Weather car, Weather network, Weather cache) {
            this.car = car;
            this.network = network;
            this.cache = cache;
        }

        @Override
        public Weather car() {
            order.append("car ");
            return car;
        }

        @Override
        public Weather network() {
            order.append("network ");
            return network;
        }

        @Override
        public Weather cache() {
            order.append("cache ");
            return cache;
        }

        String order() {
            return order.toString().trim();
        }

        void reset() {
            order.setLength(0);
        }
    }

    @Test
    public void carWinsWhenItAnswers() {
        OrderRecorder sources = new OrderRecorder(withTemp(21), withTemp(30), withTemp(11));
        Weather result = WeatherResolver.resolve(sources);
        assertEquals("车机先问，拿到就停手", "car", sources.order());
        assertEquals(Double.valueOf(21), result.tempC);
        assertEquals(Weather.Source.CAR, result.source);
    }

    @Test
    public void networkUsedWhenCarMissing() {
        OrderRecorder sources = new OrderRecorder(null, withTemp(30), withTemp(11));
        Weather result = WeatherResolver.resolve(sources);
        assertEquals("车机没有就走公网", "car network", sources.order());
        assertEquals(Double.valueOf(30), result.tempC);
        assertEquals(Weather.Source.NETWORK, result.source);
    }

    @Test
    public void cacheUsedWhenBothFail() {
        OrderRecorder sources = new OrderRecorder(null, null, withTemp(11));
        Weather result = WeatherResolver.resolve(sources);
        assertEquals("两条都不通才读缓存", "car network cache", sources.order());
        assertEquals(Double.valueOf(11), result.tempC);
        // 缓存来源必须如实标出来，界面才说得出「上次的天气」
        assertEquals(Weather.Source.CACHE, result.source);
    }

    @Test
    public void allFailReturnsEmptyNotFabricatedData() {
        OrderRecorder sources = new OrderRecorder(null, null, null);
        Weather result = WeatherResolver.resolve(sources);
        assertNotNull("三条都不成也必须给对象，不能让界面停在加载中", result);
        assertFalse("没有读数", result.hasReading());
        assertNull("不编温度", result.tempC);
        assertEquals("不编天空", "", result.sky);
        assertFalse("不编 AQI", result.hasAqi());
        assertEquals(Weather.Source.NONE, result.source);
    }

    @Test
    public void emptyReadingObjectCountsAsMissing() {
        // 公网「连上了但一个字没给」也是没有：不能因为对象非 null 就当成拿到了
        OrderRecorder sources = new OrderRecorder(Weather.empty(), Weather.empty(), withTemp(9));
        Weather result = WeatherResolver.resolve(sources);
        assertEquals(Weather.Source.CACHE, result.source);
        assertEquals(Double.valueOf(9), result.tempC);
    }

    @Test
    public void sourceLabelAlwaysComesFromResolver() {
        // 来源标签只有 resolver 一个写入口：桩返回一份自称 NETWORK 的数据，
        // 走缓存通道时必须被改标成 CACHE
        Weather cachedButClaimsNetwork = withTemp(5);
        cachedButClaimsNetwork.source = Weather.Source.NETWORK;
        OrderRecorder sources = new OrderRecorder(null, null, cachedButClaimsNetwork);
        Weather result = WeatherResolver.resolve(sources);
        assertEquals(Weather.Source.CACHE, result.source);
    }

    @Test
    public void emptyFactoryMarksNone() {
        Weather empty = Weather.empty();
        assertFalse(empty.hasReading());
        assertEquals(Weather.Source.NONE, empty.source);
        assertEquals(Weather.AQI_UNAVAILABLE, empty.aqi);
        assertTrue("空读数对象自己不携带任何读数", empty.daily.isEmpty());
    }
}
