package com.lykeke.launcher.domain.motion;

import android.content.Context;

import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.desktop.LauncherMode;
import com.lykeke.launcher.volume.IVolumePort;
import com.lykeke.launcher.volume.VolumeStreams;

/**
 * 场景执行上下文实现（data 层）。
 *
 * <p>把 SceneExecutionContext 的能力翻译成既有系统服务调用：
 * <ul>
 *   <li>空调控制 → {@link IHvacController}（实现类 {@code climate/HvacController}）</li>
 *   <li>日夜切换 → {@link DayNightController}</li>
 *   <li>音量控制 → {@link AudioVolumePort} + {@link VolumeStreams#MUSIC}</li>
 *   <li>壁纸模式 → {@link com.lykeke.launcher.designer.DesignerController}</li>
 * </ul>
 *
 * <p><b>构造注入</b>：所有依赖从构造注入，便于单测；为 null 时对应能力静默降级。
 */
public final class SceneExecutionContextImpl implements SceneExecutionContext {

    private final Context context;
    private final IHvacController hvacController;
    private final DayNightController dayNightController;
    private final IVolumePort volumePort;

    /**
     * @param context 应用 Context；为 null 时所有写操作失败
     * @param hvacController 空调控制器；为 null 时空调相关操作失败
     * @param dayNightController 日夜控制器；为 null 时日夜切换失败
     * @param volumePort 音量端口；为 null 时音量控制失败
     */
    public SceneExecutionContextImpl(Context context, IHvacController hvacController,
                                     DayNightController dayNightController, IVolumePort volumePort) {
        this.context = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.hvacController = hvacController;
        this.dayNightController = dayNightController;
        this.volumePort = volumePort;
    }

    @Override
    public IHvacController getHvacController() {
        return hvacController;
    }

    @Override
    public MusicPort getMusicController() {
        return null;
    }

    @Override
    public boolean switchDayNight(boolean night) {
        if (dayNightController == null || context == null) {
            return false;
        }
        int mode = night ? DayNightHelper.MODE_NIGHT : DayNightHelper.MODE_DAY;
        dayNightController.setManualMode(mode);
        return true;
    }

    @Override
    public boolean isNightMode() {
        if (dayNightController == null) {
            return false;
        }
        return dayNightController.currentMode() == DayNightHelper.MODE_NIGHT;
    }

    @Override
    public int getCurrentVolume() {
        if (volumePort == null) {
            return 0;
        }
        return volumePort.currentVolume(VolumeStreams.MUSIC);
    }

    @Override
    public boolean setVolume(int volume) {
        if (volumePort == null) {
            return false;
        }
        int max = volumePort.maxVolume(VolumeStreams.MUSIC);
        if (max <= 0) {
            return false;
        }
        // 音量档位 0-15，需映射到实际最大值
        int level = Math.max(0, Math.min(volume, max));
        return volumePort.setVolume(VolumeStreams.MUSIC, level, 0);
    }

    @Override
    public boolean switchWallpaperMode(int wallpaperMode) {
        // 桌面三模式 0=壁纸 1=车辆 2=地图（见 desktop/LauncherMode）。
        // 三个动作里恒有一个失败 —— 实测（emulator-5560）就恒报「执行失败」。
        if (context == null) {
            return false;
        }
        if (wallpaperMode < LauncherMode.MODE_WALLPAPER
                || wallpaperMode > LauncherMode.MODE_MAP) {
            return false;
        }
        try {
            LauncherManager manager = LauncherManager.getInstance(context);
            if (manager == null) {
                return false;
            }
            manager.setLauncherMode(wallpaperMode);
            // 写完读回核对：写不进时取回来的仍是旧值，不能报成功
            return manager.getLauncherMode() == wallpaperMode;
        } catch (RuntimeException broken) {
            return false;
        }
    }
}
