package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

/**
 *
 * <p>两条红线在这里钉死：
 * <ol>
 *   <li><b>四种情形各有各的一句话</b>，不会「有数据但显示得像没数据」；</li>
 *   <li><b>文案里没有任何英文类名 / 方法名 / 包名 / action</b>，也不超过 20 字——
 *       车机屏幕上写 {@code UnknownHostException} 等于没说。</li>
 * </ol>
 */
public class WeatherSourceTextTest {

    /** 造一份有读数的天气。 */
    private static Weather reading(Weather.Source source, long fetchedAtMs) {
        Weather w = new Weather();
        w.tempC = Double.valueOf(20);
        w.sky = "晴";
        w.city = "上海市";
        w.fetchedAtMs = fetchedAtMs;
        w.source = source;
        return w;
    }

    @Test
    public void everyStatusHasItsOwnSentence() {
        assertEquals(WeatherSourceText.Status.CAR,
                WeatherSourceText.statusOf(reading(Weather.Source.CAR, 0L)));
        assertEquals(WeatherSourceText.Status.NETWORK,
                WeatherSourceText.statusOf(reading(Weather.Source.NETWORK, 0L)));
        assertEquals(WeatherSourceText.Status.CACHE,
                WeatherSourceText.statusOf(reading(Weather.Source.CACHE, 0L)));
        assertEquals(WeatherSourceText.Status.EMPTY,
                WeatherSourceText.statusOf(Weather.empty()));
    }

    @Test
    public void cacheIsAlwaysCalledStale() {
        // 缓存读回来的一律是旧数据，无论多新：这是「看得出来是旧数据」的唯一判据
        assertTrue(WeatherSourceText.isStale(reading(Weather.Source.CACHE, 0L)));
        assertFalse(WeatherSourceText.isStale(reading(Weather.Source.NETWORK, 0L)));
        assertFalse(WeatherSourceText.isStale(reading(Weather.Source.CAR, 0L)));
        assertFalse(WeatherSourceText.isStale(null));
    }

    @Test
    public void emptyStatusWinsOverSourceLabel() {
        // 有来源标签但一条读数都没有：仍按「没有数据」显示，不能让标签冒充数据
        Weather noReading = new Weather();
        noReading.source = Weather.Source.CAR;
        assertEquals(WeatherSourceText.Status.EMPTY, WeatherSourceText.statusOf(noReading));
        assertEquals(WeatherSourceText.EMPTY_TEXT, WeatherSourceText.of(noReading));
    }

    @Test
    public void nullWeatherIsEmpty() {
        assertEquals(WeatherSourceText.Status.EMPTY, WeatherSourceText.statusOf(null));
        assertEquals(WeatherSourceText.EMPTY_TEXT, WeatherSourceText.of((Weather) null));
    }

    @Test
    public void expiryOnlyAppliesToCachedData() {
        long now = 1_800_000_000_000L;
        long longAgo = now - 10L * 24 * 60 * 60 * 1000;
        // 缓存 + 超过 3 天 = 过期（整块压暗）
        assertTrue(WeatherSourceText.isExpired(reading(Weather.Source.CACHE, longAgo), now));
        // 同样是「十小时前」但来源不是缓存：不算过期，它不是我们能控制的时刻
        assertFalse(WeatherSourceText.isExpired(reading(Weather.Source.NETWORK, longAgo), now));
        // 缓存但很新：不算过期
        assertFalse(WeatherSourceText.isExpired(reading(Weather.Source.CACHE, now), now));
    }

    @Test
    public void allSentencesArePlainChineseAndShort() {
        for (WeatherSourceText.Status status : WeatherSourceText.Status.values()) {
            String text = WeatherSourceText.of(status);
            assertFalse("每个状态都要有一句话", text.isEmpty());
            assertTrue(status + " 超过 20 字：" + text, text.length() <= 20);
            assertFalse(status + " 含英文：" + text,
                    text.matches(".*[A-Za-z].*"));
            assertFalse(status + " 含包名点号：" + text, text.contains("."));
        }
    }

    @Test
    public void cacheSentenceSaysItIsOld() {
        // 文案本身必须让人看出「不是现在的天气」，不是中性词
        assertTrue(WeatherSourceText.CACHE_TEXT.contains("上次"));
    }
}
