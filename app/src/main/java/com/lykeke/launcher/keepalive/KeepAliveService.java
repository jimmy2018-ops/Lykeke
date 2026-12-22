package com.lykeke.launcher.keepalive;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

/**
 * 保活常驻服务（平台层，兼容 API 19）：保活编排的物理载体。
 *
 * <p>为什么单独一个 Service，而不复用 {@code cover.CoverService}：封面服务是用户可以
 * 手动开关的业务服务（关掉它不该把保活也关掉），两者职责不同，混在一起会互相干扰。
 *
 * <p>三个正规保活点都在这里：
 * <ul>
 *   <li>{@link #onStartCommand} 返回 {@code START_STICKY}——被系统回收后自动重建；</li>
 *   <li>能力门支持时进前台（常驻通知，见 {@link KeepAliveNotification}）；</li>
 *   <li>{@link #onTaskRemoved} 把「用户划掉任务」转交给
 *       {@link KeepAliveController#onTaskRemoved()} 调度重启。</li>
 * </ul>
 *
 * <p>分档不停留在本类：是否进前台由 {@link KeepAliveController} 问
 * {@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_FOREGROUND_SERVICE} 后
 * 通过启动 extra 传进来，本类只负责执行，不判 {@code android.os.Build}；
 * API 26+ 的通知类全部隔离在 {@link KeepAliveNotification}，低版本车机永远不会加载到它。
 */
public class KeepAliveService extends Service {

    private static final String TAG = "KeepAlive";

    /** 启动 extra：true 表示能力门支持前台服务，进去时挂常驻通知。 */
    static final String EXTRA_FOREGROUND = "foreground";

    private static volatile KeepAliveService instance;

    private volatile boolean running;

    /** 启动服务。重复调用无副作用。 */
    public static void start(Context ctx, boolean foreground) {
        if (ctx == null) {
            return;
        }
        Intent intent = new Intent(ctx, KeepAliveService.class);
        intent.putExtra(EXTRA_FOREGROUND, foreground);
        try {
            ctx.startService(intent);
        } catch (Exception e) {
            Log.w(TAG, "常驻服务启动失败: " + e.getClass().getSimpleName());
        }
    }

    public static void stop(Context ctx) {
        if (ctx == null) {
            return;
        }
        try {
            ctx.stopService(new Intent(ctx, KeepAliveService.class));
        } catch (Exception e) {
            Log.w(TAG, "常驻服务停止失败: " + e.getClass().getSimpleName());
        }
    }

    /** 当前运行中的实例，未运行时为 null。 */
    public static KeepAliveService running() {
        return instance;
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        running = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = true;
        if (intent != null && intent.getBooleanExtra(EXTRA_FOREGROUND, false)) {
            enterForeground();
        }
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        KeepAliveController controller = KeepAliveController.peekInstance();
        if (controller != null) {
            controller.onTaskRemoved();
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * 进前台。通知类隔离在 API 26+ 专用的 {@link KeepAliveNotification} 里，
     * 只有能力门通过（即 API 26+）才会加载到它，API 19 车机不会因此崩。
     */
    private void enterForeground() {
        try {
            KeepAliveNotification.enter(this);
        } catch (Throwable t) {
            // 通知失败不影响常驻服务继续跑，降级为普通 Service
            Log.w(TAG, "前台通知失败: " + t.getClass().getSimpleName());
        }
    }
}
