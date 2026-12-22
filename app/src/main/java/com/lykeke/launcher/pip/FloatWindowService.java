package com.lykeke.launcher.pip;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;

/**
 * 导航悬浮小窗服务（Service / UI 宿主）。
 *
 * <p><b>启动路径</b>：只在导航开始时由桌面拉起（参考 {@code floatball.FloatBallService}
 * 的 WindowManager 范式），导航结束后自杀，不进桌面冷启动路径，不拖慢首屏。
 *
 * <p><b>接线分工</b>：窗口生命周期 / 拖动 / 落盘归 domain 层
 * {@link FloatWindowController}；内容渲染与按键归 {@link NavMiniCardView}；
 * 导航状态订阅归 {@link NavBridgeSubscriber}。本类只做三件事——创建三者、
 * 把回调接起来、按导航状态启停自己。
 *
 * <p><b>降级</b>：API 23+ 没有 {@code SYSTEM_ALERT_WINDOW} 时，controller 会回调
 * {@link IFloatWindowController.Listener#onError}，本类记一条日志后自杀，不弹系统设置页、
 * 不崩、不反复重试；API 19~22 无需该权限，直接显示。
 */
public class FloatWindowService extends Service {

    private static final String TAG = "FloatWindow";

    /** 兜底超时轮询间隔：导航广播停了以后靠它把小窗收掉。 */
    private static final long TICK_MS = 5_000L;

    private IFloatWindowController controller;
    private NavMiniCardView card;
    private NavBridgeSubscriber subscriber;
    private Handler handler;

    /** 导航开始时拉起；已在运行则只是重入一次 onStartCommand，不会再加窗。 */
    public static void start(Context context) {
        if (context == null) {
            return;
        }
        try {
            context.startService(new Intent(context, FloatWindowService.class));
        } catch (Exception e) {
            Log.w(TAG, "start failed", e);
        }
    }

    /** 主动收起小窗并停服务；重复调用安全。 */
    public static void stop(Context context) {
        if (context == null) {
            return;
        }
        try {
            context.stopService(new Intent(context, FloatWindowService.class));
        } catch (Exception e) {
            Log.w(TAG, "stop failed", e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        controller = new FloatWindowController(new AndroidWindowHost(this),
                StorageRepository.getInstance(this), CapabilityGate.getInstance());
        card = new NavMiniCardView(this);
        card.setListener(cardListener);
        subscriber = new NavBridgeSubscriber(AmapBridge.getInstance(this));
        subscriber.setCallback(navCallback);
        // 注册即回放当前引导信息：导航已经在进行时，这里会立刻触发 onNavStarted
        subscriber.attach();
        if (!subscriber.isNavigating()) {
            stopSelf();
            return;
        }
        handler.postDelayed(staleCheck, TICK_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        if (subscriber != null) {
            subscriber.detach();
        }
        if (controller != null && controller.isShowing()) {
            controller.hide();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- 接线 ----------------

    /** 导航事件 → 小窗显隐与内容刷新。 */
    private final NavBridgeSubscriber.Callback navCallback = new NavBridgeSubscriber.Callback() {
        @Override
        public void onNavStarted(NavBridgeSubscriber.NavState state) {
            card.update(state);
            controller.show(card, windowListener);
        }

        @Override
        public void onNavUpdated(NavBridgeSubscriber.NavState state) {
            card.update(state);
        }

        @Override
        public void onNavStopped() {
            if (controller.isShowing()) {
                controller.hide();
            }
            stopSelf();
        }
    };

    /** 窗口事件：显示后把焦点给小窗，权限缺失则记日志退出。 */
    private final IFloatWindowController.Listener windowListener = new IFloatWindowController.Listener() {
        @Override
        public void onShown() {
            card.requestFocus();
        }

        @Override
        public void onHidden() {
            // 位置已由 controller 落盘，这里无需额外处理
        }

        @Override
        public void onPositionChanged(int x, int y) {
            // 位置变化不需要业务响应，controller 已即时落盘
        }

        @Override
        public void onError(String reason) {
            Log.w(TAG, reason);
            stopSelf();
        }
    };

    /** 小窗按键 / 关闭按钮 → 平移与关闭。 */
    private final NavMiniCardView.Listener cardListener = new NavMiniCardView.Listener() {
        @Override
        public void onMoveRequested(int dx, int dy) {
            int[] pos = controller.position();
            controller.setPosition(pos[0] + dx, pos[1] + dy);
        }

        @Override
        public void onCloseRequested() {
            if (controller.isShowing()) {
                controller.hide();
            }
            stopSelf();
        }
    };

    /** 导航广播停发后的兜底收窗。 */
    private final Runnable staleCheck = new Runnable() {
        @Override
        public void run() {
            subscriber.tick(System.currentTimeMillis());
            handler.postDelayed(this, TICK_MS);
        }
    };
}
