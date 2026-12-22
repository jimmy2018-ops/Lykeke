package com.lykeke.launcher;

import android.app.Activity;
import android.os.Handler;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.WeatherCardText;
import com.lykeke.launcher.desktop.WeatherSourceText;
import com.lykeke.launcher.domain.WeatherLoader;
import com.lykeke.launcher.weather.Weather;

import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * 工具箱天气磁贴那两行读数（UI 与数据层的接缝）。
 *
 * <p><b>为什么从 {@code MainActivity} 抽出来</b>：取一次天气要碰三样东西——
 * 三级兜底的加载器（车机 → 公网 → 缓存）、后台线程、主线程回写两行文字。
 * 它与「工具箱这一页有哪些按钮」是两件事，宿主只需要在最上面放一个 {@link #load()}。
 *
 * <p><b>两行各自的职责</b>：主行写「城市 · 天空」，没有城市时退回
 * {@link WeatherSourceText} 那一句来源口径；副行写读数（温度 / AQI）。
 * 缺哪项就不拼哪项——{@code city + " · " + sky} 在天空为空时会留下「上海市 · 」这种半截话。
 *
 * <p><b>失败也是天气对象的一种状态</b>：旧写法把 {@code getMessage()}（英文异常串）
 * 直接写进副标题，用户看到的是 {@code java.net.UnknownHostException}。
 * 现在异常串不上屏，文案全部走 {@link WeatherSourceText} 的一句话。
 */
final class WeatherPanelBinder {

    /** 副行里温度与 AQI 之间的间隔（三段空格，与改动前逐字节相同）。 */
    private static final String READING_GAP = "   ";

    private final Activity activity;
    private final ExecutorService io;
    private final Handler main;
    private final TextView mainLine;
    private final TextView subLine;

    /**
     * @param activity 宿主页面（布局根与字符串都取自它）
     * @param io       后台线程（加载器要联网，不许在主线程跑）
     * @param main     主线程 Handler（回写两行文字）
     */
    WeatherPanelBinder(Activity activity, ExecutorService io, Handler main) {
        this.activity = activity;
        this.io = io;
        this.main = main;
        this.mainLine = activity.findViewById(R.id.tvWeatherMain);
        this.subLine = activity.findViewById(R.id.tvWeatherSub);
    }

    /**
     * 取一次天气（三级兜底，永不停在「加载中」）。
     *
     * <p>先写「正在取」再发请求：网络失败时用户看到的是一句人话的失败文案，
     * 而不是上一轮的旧读数。
     */
    void load() {
        mainLine.setText(R.string.weather_loading);
        subLine.setText("");
        io.execute(new Runnable() {
            @Override
            public void run() {
                final Weather reading = new WeatherLoader(activity).load();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        render(reading);
                    }
                });
            }
        });
    }

    /** 把一次结果写进两行文字。 */
    private void render(Weather reading) {
        String headline = WeatherCardText.citySkyLine(reading);
        mainLine.setText(headline.isEmpty() ? WeatherSourceText.of(reading) : headline);
        subLine.setText(readingLine(reading));
    }

    /**
     * 副行读数：温度 + AQI 分级，缺哪项就不拼哪项。
     *
     * <p>没有读数时返回空串（调用方照常写入，不会留旧值）；AQI 哨兵值不出现在屏幕上。
     *
     * @param reading 天气对象，可为 null
     * @return 一行文案
     */
    private static String readingLine(Weather reading) {
        StringBuilder sb = new StringBuilder();
        if (reading != null && reading.tempC != null) {
            sb.append(String.format(Locale.US, "%.1f°C", reading.tempC));
        }
        if (reading != null && reading.hasAqi()) {
            if (sb.length() > 0) {
                sb.append(READING_GAP);
            }
            sb.append("AQI ").append(reading.aqi).append(' ').append(Weather.aqiText(reading.aqi));
        }
        return sb.toString();
    }
}
