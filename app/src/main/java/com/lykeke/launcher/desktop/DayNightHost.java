package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;

import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.IDayNightController;
import com.lykeke.launcher.log.AppLog;

/**
 * 桌面上的日夜调度接线点（P6，对应 docs/ARCHITECTURE.md 2.8 节）。
 *
 * <p>把 {@link DayNightController} 的生命周期挂到 {@link LauncherActivity}：
 * 进桌面时起调度、退桌面时停，中间把模式变化转给桌面换配色。
 * 控制器本身在 daynight 包（domain 层），本类只做「谁在什么时机调它」的编排，
 * 不碰闹钟、不读配置、不判系统版本、不改任何 View。
 *
 * <p>启动不阻塞：按 ARCHITECTURE 第 4 节，调度注册 post 到首帧之后，
 * 首屏先画出来再挂闹钟，冷启动路径上不碰 AlarmManager 与传感器服务。
 *
 * <p>与 {@link HudHost} 同一模式：Activity 只持有一个薄壳，生命周期方法各一行。
 */
final class DayNightHost {

    private static final String TAG = "DayNight";

    /** 配色应用出口：由 Activity 提供，本类不碰任何 View。 */
    interface ThemeSink {
        /** @param mode {@link DayNightHelper#MODE_DAY} / {@link DayNightHelper#MODE_NIGHT} */
        void applyMode(int mode);
    }

    private final ThemeSink sink;

    private DayNightController controller;

    /** 模式变化 → 换配色；降级 / 设置非法只记脱敏日志，不弹窗打断驾驶。 */
    private final IDayNightController.Listener listener = new IDayNightController.Listener() {
        @Override
        public void onModeChanged(int newMode) {
            sink.applyMode(newMode);
        }

        @Override
        public void onError(String reason) {
            AppLog.w(TAG, reason);
        }
    };

    private DayNightHost(ThemeSink sink) {
        this.sink = sink;
    }

    /**
     * 装配并启动：首帧之后挂上下一次切换闹钟。
     *
     * @param activity 宿主桌面；为 null 时返回一个空壳，后续 stop() 仍是安全的空操作
     * @param sink     配色出口，不可为 null
     * @return 宿主持有的接线对象，销毁时调 {@link #stop()}
     */
    static DayNightHost attach(final Activity activity, ThemeSink sink) {
        final DayNightHost host = new DayNightHost(sink);
        if (activity == null) {
            return host;
        }
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (decor == null) {
            host.startNow(activity);
            return host;
        }
        decor.post(new Runnable() {
            @Override
            public void run() {
                host.startNow(activity);
            }
        });
        return host;
    }

    /** 首帧后启动；宿主已销毁则跳过，避免给即将回收的页面挂回调。 */
    private void startNow(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        controller = DayNightController.getInstance(activity);
        controller.start(listener);
    }

    /** 停调度并摘掉回调，可重复调用。 */
    void stop() {
        if (controller != null) {
            controller.stop();
            controller = null;
        }
    }
}
