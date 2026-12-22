package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.os.Handler;

import com.lykeke.launcher.floatball.FloatBallService;
import com.lykeke.launcher.music.BluetoothMusicSource;
import com.lykeke.launcher.music.MusicSessionTracker;
import com.lykeke.launcher.weather.Weather;

/**
 * 首屏之后才做的六件事（UI 层编排）：悬浮球、抽屉扫盘、天气、HUD、媒体会话跟踪、蓝牙音乐源。
 *
 * <p><b>为什么必须等首帧</b>：原来这六件事在 {@code mainHandler.post} 里就跑了，等于首帧之前
 * 现在统一经 {@link AfterFirstFrame} 在第一帧呈现后按序发起，不并发。
 *
 * <p><b>为什么从 {@link LauncherActivity} 抽出来</b>：那个文件已贴 500 行单文件上限，
 * 而这一块是完整的一件事——「首帧之后才开始的重量级初始化」，与桌面的视图组装、
 * 按键路由没有交集。抽出来之后桌面只剩两次调用（首帧启动、回到前台刷新天气）。
 *
 * <p><b>生命周期</b>：{@link #start()} 由 {@code onCreate} 发起一次；
 * {@link #refreshWeather()} 由 {@code onResume} 调（回前台要补一次最新天气）；
 * {@link #shutdown()} 由 {@code onDestroy} 调，停 HUD 与天气线程。重复调用均安全。
 *
 * <p>分层：只做「什么时候发起哪个组件的启动」，组件自身的逻辑都在各自包里；
 * 不 import domain / data，不落盘、不判系统版本。
 */
final class LauncherDeferredStart {

    /** 天气数据落点：交给壁纸模式视图刷新卡片。 */
    interface WeatherSink {
        /** @param weather 最新天气，可为 null */
        void onWeather(Weather weather);
    }

    private final Activity activity;
    private final Handler mainHandler;
    private final Runnable loadApps;
    private final WeatherSink weatherSink;

    private LauncherWeather weather;
    private HudHost hudHost;

    /**
     * @param activity    宿主桌面
     * @param mainHandler 主线程 Handler（天气回调要用）
     * @param loadApps    抽屉首次扫盘出口，可为 null
     * @param weatherSink 天气落点，可为 null（只要天气线程不要卡片）
     */
    LauncherDeferredStart(Activity activity, Handler mainHandler, Runnable loadApps,
                          WeatherSink weatherSink) {
        this.activity = activity;
        this.mainHandler = mainHandler;
        this.loadApps = loadApps;
        this.weatherSink = weatherSink;
    }

    /** 第一帧之后按序发起六件事；重复调用只会排两次任务，由 {@link AfterFirstFrame} 自己去重。 */
    void start() {
        if (activity == null) {
            return;
        }
        AfterFirstFrame.runOnce(activity, this::runAll);
    }

    private void runAll() {
        // 悬浮球：用户关过就不启（FloatBallService.start 自己判开关），首帧本来看不见它
        FloatBallService.start(activity);
        if (loadApps != null) {
            loadApps.run();
        }
        refreshWeather();
        hudHost = HudHost.create(activity);
        hudHost.start(activity);
        MusicSessionTracker.start(activity);
        BluetoothMusicSource.start(activity);
    }

    /** 刷一次天气；{@link LauncherWeather} 自己负责缓存与网络，本类只管发起与转发。 */
    void refreshWeather() {
        if (activity == null) {
            return;
        }
        if (weather == null) {
            weather = new LauncherWeather(activity, mainHandler, this::deliverWeather);
        }
        weather.refresh();
    }

    private void deliverWeather(Weather value) {
        if (weatherSink != null) {
            weatherSink.onWeather(value);
        }
    }

    /** 停 HUD 与天气线程；重复调用安全。 */
    void shutdown() {
        if (hudHost != null) {
            hudHost.stop();
            hudHost = null;
        }
        if (weather != null) {
            weather.shutdown();
            weather = null;
        }
    }
}
