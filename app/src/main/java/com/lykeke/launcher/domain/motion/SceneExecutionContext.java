package com.lykeke.launcher.domain.motion;

import com.lykeke.launcher.climate.IHvacController;

/**
 * 场景执行上下文（domain 层）。
 *
 * <p>提供场景执行所需的现有能力访问接口，不暴露 Android API 细节。
 */
public interface SceneExecutionContext {

    /**
     * 获取空调控制器，用于设置温度/风量/模式等。
     *
     * @return 空调控制器实例；若不支持返回 null
     */
    IHvacController getHvacController();

    /**
     * 获取音乐页面控制器，用于控制播放/音量/来源等。
     *
     * （全仓搜不到该接口，工程因此编译不过）。音乐侧实际存在的控制器是
     * {@link com.lykeke.launcher.music.MusicPageController}——它在 UI 层，
     * 本接口方法仍然只在 domain 层被两个场景调用，而两个场景目前
     * <b>都不用音乐</b>（一个写空调、一个写日夜+音量+壁纸）。
     * 所以先不把不存在的类型编进契约：改成 {@code MusicPort}
     * （domain 层的窄接口，什么都不实现，等真要控音乐时再补）。
     *
     * @return 音乐端口；不支持时返回 null
     */
    MusicPort getMusicController();

    /**
     * 切换日夜模式。
     *
     * @param night true 表示切夜间档，false 表示切白天档
     * @return 是否成功
     */
    boolean switchDayNight(boolean night);

    /**
     * 是否启用夜间档。
     *
     * @return true 表示当前是夜间档
     */
    boolean isNightMode();

    /**
     * 获取当前音量（0-15）。
     *
     * @return 当前音量值
     */
    int getCurrentVolume();

    /**
     * 设置音量。
     *
     * @param volume 音量值（0-15）
     * @return 是否成功
     */
    boolean setVolume(int volume);

    /**
     * 切换壁纸模式页。
     *
     * @param wallpaperMode 壁纸模式：0=静态，1=动态，2=视频
     * @return 是否成功
     */
    boolean switchWallpaperMode(int wallpaperMode);

    /**
     *
     * <p><b>为什么先空着</b>：两个内置场景都不碰音乐，硬造一个假接口只会变成
     * 下一个「引用了不存在的类」。等真要控音乐时，这里才加方法，
     * 并由 {@code SceneExecutionContextImpl} 接上
     * {@code music/MusicPageController}。
     */
    interface MusicPort {
    }
}
