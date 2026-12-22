package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;

import com.lykeke.launcher.domain.WeatherLoader;
import com.lykeke.launcher.weather.Weather;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 桌面的天气刷新：把 {@link WeatherLoader} 的三级兜底放到后台线程，回主线程交给卡片。
 *
 * <p>从 {@link LauncherActivity} 里拆出来：定位 + 取数 + 回主线程更新视图
 * 是一条完整的小链路，跟桌面的模式切换、按键路由没有关系。
 *
 * 而失败被一行日志吞掉，界面永远停在「天气加载中…」，用户以为「明明能联网却拿不到」。
 * 现在的顺序（实现都在 {@link WeatherLoader}，这里只负责线程与投递）：
 * <ol>
 *   <li>车机自带接口（4 秒超时）——不花公网流量，断网也能用；</li>
 *   <li>公网 open-meteo；</li>
 *   <li>上次落盘的缓存，并<b>明确标成「上次的天气」</b>；</li>
 *   <li>三样都没有 → 空读数对象，界面落空态，不编数据。</li>
 * </ol>
 *
 * <p><b>只回一次</b>：先摆缓存再刷新会让卡片先显示旧数据、几百毫秒后又跳成新数据，
 * 车机上看着像在闪。现在一次到位——拿到什么显示什么，底部那行说明是哪种情形。
 */
final class LauncherWeather {

    /** 拉取结果回调，保证在主线程。 */
    interface Callback {
        void onWeather(Weather weather);
    }

    private final Handler mainHandler;
    private final Callback callback;
    private final WeatherLoader loader;

    /** 串行执行：同一时刻只允许一次天气请求，避免快速来回切桌面时堆积请求。 */
    private ExecutorService io;

    LauncherWeather(Context context, Handler mainHandler, Callback callback) {
        this.mainHandler = mainHandler;
        this.callback = callback;
        this.loader = new WeatherLoader(context);
    }

    /**
     * 后台刷新一次：三级兜底全在同一个后台线程里跑完，只回一次结果。
     *
     * <p>结果一定是「有意义的」：要么有读数（车机 / 公网 / 缓存），要么是空读数对象。
     * 界面因此不会停在「加载中」——这正是本轮要修的静默失败。
     */
    void refresh() {
        if (io == null) {
            io = Executors.newSingleThreadExecutor();
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                publish(loader.load());
            }
        });
    }

    /** 结果回主线程交给卡片。 */
    private void publish(final Weather weather) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onWeather(weather);
            }
        });
    }

    /** 桌面销毁时调用。 */
    void shutdown() {
        if (io != null) {
            io.shutdownNow();
            io = null;
        }
    }
}
