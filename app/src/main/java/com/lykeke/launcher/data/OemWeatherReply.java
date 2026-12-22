package com.lykeke.launcher.data;

import com.lykeke.launcher.weather.Weather;

import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 *
 * <p><b>为什么单独一个类</b>：厂商的天气回调是异步的、接口形态由厂商决定，
 * 这里有三个彼此独立的问题要处理——<b>等多久</b>、<b>收哪一份</b>、<b>怎么取值</b>。
 * 混在 {@link EcarxWeatherSource} 里会让那个类越过 500 行红线，也让「超时不卡」这条
 * 无法单测（真机上没有厂商库，永远走不到 await）。</p>
 *
 * <p><b>三条口径</b>：<ul>
 *   <li><b>只收有效读数</b>：回调对象用 getter 取不出任何一项（温度 / 天空）就当没数据，
 *       绝不用 0 度「多云」补位；</li>
 *   <li><b>先到先得</b>：第一份有读数的胜出，后面的不再覆盖，避免同一请求里
 *       缓存值与实况值互相盖；</li>
 *   <li><b>到点就走</b>：{@link #await(long)} 到上界即返回 null，不叠加等待——
 *       界面因此不会停在「天气加载中…」。</li>
 * </ul>
 *
 * <p>取值靠 getter 名字的多重兜底：不同批次 SDK 的命名不一致（温度有
 * {@code getTemperature} / {@code getTemp} / {@code getcTemperature} 三种写法），
 * 按候选表依次试，第一个调得通的胜出。</p>
 */
final class OemWeatherReply {

    /** 天气现象的取值方法候选名（按优先级）。 */
    private static final String[] SKY_GETTERS = {"getWeatherPhenomena"};

    /** 温度的取值方法候选名（按优先级；不同批次 SDK 命名不一致）。 */
    private static final String[] TEMP_GETTERS = {"getTemperature", "getTemp", "getcTemperature"};

    /** 城市的取值方法候选名（按优先级）。 */
    private static final String[] CITY_GETTERS = {"getCity", "getCityName", "getLocationName"};

    private final CountDownLatch done = new CountDownLatch(1);
    private final AtomicReference<Weather> weather = new AtomicReference<Weather>();

    /**
     * 收一份回调数据；有读数才留，先到的胜出。
     *
     * <p>线程安全：厂商可能在任意线程回调，{@link AtomicReference} 保证只留第一份。
     *
     * @param payload 回调参数里的那个对象，可为 null（null 直接忽略）
     */
    void offer(Object payload) {
        Weather parsed = parse(payload);
        if (parsed == null) {
            return;
        }
        if (weather.compareAndSet(null, parsed)) {
            done.countDown();
        }
    }

    /**
     * 等到有数据或超时。
     *
     * @param timeoutMs 等待上界（毫秒）
     * @return 有读数返回对象；超时 / 被打断 / 中途没数据返回 null
     */
    Weather await(long timeoutMs) {
        if (timeoutMs <= 0) {
            return null;
        }
        try {
            done.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // 调用方线程要停：恢复中断位并当作没拿到，别把打断吞掉
            Thread.currentThread().interrupt();
            return null;
        }
        return weather.get();
    }

    /**
     * 从回调对象里取读数。
     *
     * @param payload 回调对象，可为 null
     * @return 有读数返回对象（来源标成车机）；一项都取不到返回 null
     */
    static Weather parse(Object payload) {
        if (payload == null) {
            return null;
        }
        Double temp = number(payload, TEMP_GETTERS);
        String sky = text(payload, SKY_GETTERS);
        if (temp == null && (sky == null || sky.isEmpty())) {
            // 温度与天空一个都没有：这份回调不构成读数，交给调用方走下一级兜底
            return null;
        }
        Weather result = new Weather();
        result.tempC = temp;
        result.sky = sky == null ? "" : sky;
        result.city = Weather.cleanCity(text(payload, CITY_GETTERS));
        result.source = Weather.Source.CAR;
        return result;
    }

    /** 按候选方法名依次取数字；全都没有返回 null。 */
    private static Double number(Object payload, String[] names) {
        Object value = firstValue(payload, names);
        if (!(value instanceof Number)) {
            return null;
        }
        double number = ((Number) value).doubleValue();
        return Double.isNaN(number) ? null : Double.valueOf(number);
    }

    /** 按候选方法名依次取字符串；全都没有返回 null（空串也算没有）。 */
    private static String text(Object payload, String[] names) {
        Object value = firstValue(payload, names);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /** 依次试候选方法名，第一个无参且能调通的返回值就是结果。 */
    private static Object firstValue(Object payload, String[] names) {
        for (String name : names) {
            Object value = call(payload, name);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /** 调一个无参 getter；方法不存在 / 抛错 / 返回 null 都算没有。 */
    private static Object call(Object payload, String name) {
        try {
            Method method = payload.getClass().getMethod(name);
            if (method.getParameterTypes().length != 0) {
                return null;
            }
            return method.invoke(payload);
        } catch (Throwable ignored) {
            // 厂商 getter 抛错与「没有这个方法」同义：换下一个候选名
            return null;
        }
    }
}
