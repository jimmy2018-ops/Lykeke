package com.lykeke.launcher.cover;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import com.lykeke.launcher.keepalive.KeepAliveController;

/**
 * 常驻封面服务：对外暴露本机 127.0.0.1 HTTP 接口。
 *
 * <p>外部组件（桌面卡片、导航、投屏端）通过
 * {@code http://127.0.0.1:18700/current.jpg} 直接取图，不需要知道
 * 服务的存在。服务用 {@link #start}/{@link #stop} 控制，
 * 当前实例通过 {@link #running()} 暴露给应用内其他组件更新封面。
 */
public class CoverService extends Service {

    private static final String TAG = "CoverService";
    /** 对外端口，外部组件用 http://127.0.0.1:18700/current.jpg 拉取。 */
    public static final int DEFAULT_PORT = 18700;

    private static volatile CoverService instance;

    private CoverServer server;
    private volatile boolean running;

    /** 启动服务。重复调用无副作用。 */
    public static void start(Context ctx) {
        ctx.startService(new Intent(ctx, CoverService.class));
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, CoverService.class));
    }

    /** 当前运行中的实例，未运行时为 null。 */
    public static CoverService running() {
        return instance;
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        server = new CoverServer(DEFAULT_PORT);
        try {
            server.start();
            running = true;
            Log.i(TAG, "封面服务已启动，端口 " + DEFAULT_PORT);
        } catch (Throwable t) {
            running = false;
            Log.e(TAG, "封面服务启动失败", t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    /**
     * 用户从最近任务划掉本应用时，把「该重启了」转交给保活编排：
     * 封面服务是常驻的 START_STICKY 服务，划掉任务时它会最先收到这个回调，
     * 正好当作一次保活补偿信号。控制器不存在时什么都不做，
     * 不为了一个封面服务把整个进程重新拉起来。
     */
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
        if (server != null) {
            server.stop();
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** 更新封面。服务未运行时静默忽略，由调用方决定是否先启动。 */
    public void updateCover(byte[] jpeg) {
        CoverServer s = server;
        if (s != null) {
            s.setCover(jpeg);
        }
    }
}
