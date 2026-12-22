package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.lighting.LightingSignalSource;
import com.lykeke.launcher.lighting.LightingSnapshot;

/**
 * 灯光 lean 驱动器（UI 接入点，照 {@code DoorHost} 范式）。
 *
 * <p>负责「选源 + 轮询 + 主线程转发 + 生命周期」，把 {@link LightingSignalSource} 的摘要
 * 推入绑定的车辆卡片灯光行。本源不注册任何厂商回调，故无 release，只有停线程。
 *
 * <p>生命周期铁律（两步都不许漏）：
 * <ul>
 *   <li>{@code VehicleModeView.setActive(true)} → {@link #bind} + {@link #start()}</li>
 *   <li>{@code VehicleModeView.setActive(false)} → {@link #stop()} + {@link #unbind()}</li>
 * </ul>
 */
final class LightingHost {

    private static volatile LightingHost instance;

    /** 轮询间隔：灯光切换不频繁，5s 足够。 */
    private static final long POLL_INTERVAL_MS = 5_000L;

    private final Context appContext;
    private final Handler main = new Handler(Looper.getMainLooper());

    private LightingSignalSource source;
    private volatile VehicleCardView boundView;
    private volatile boolean running;
    private volatile Thread worker;

    private LightingHost(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** 进程内单例：一份灯光轮询链路，车辆模式多次进出共用。 */
    static LightingHost get(Context context) {
        if (instance == null) {
            synchronized (LightingHost.class) {
                if (instance == null) {
                    instance = new LightingHost(context);
                }
            }
        }
        return instance;
    }

    /** 绑定卡片（进车辆模式时调）。 */
    void bind(VehicleCardView view) {
        if (view != null) {
            this.boundView = view;
        }
    }

    /** 解绑卡片（离开车辆模式时必调，否则拖住视图）。 */
    void unbind() {
        this.boundView = null;
    }

    /** 启动轮询；{@link #isActive()} 守卫防重复建源。 */
    void start() {
        if (isActive()) {
            return;
        }
        // 惰性选源：820A 车控能力就绪才给源，非 820A 无此信号，卡片保占位符。
        // 选源规则与 data 实现全在 domain 层 VehicleSignalSources，本类不再 new data 类。
        source = VehicleSignalSources.getInstance(appContext).lighting();
        if (source == null) {
            return;
        }
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop();
            }
        }, "ecarx-lighting-source");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    /** 停止轮询（本源无厂商回调，无需 release），配合 {@link #unbind()} 两步都不能漏。 */
    void stop() {
        running = false;
        Thread t = worker;
        worker = null;
        if (t != null) {
            t.interrupt();
        }
        source = null;
    }

    /** 当前是否在轮询。 */
    boolean isActive() {
        return running;
    }

    /** 降级原因文案；没有源或正常时返回空串。 */
    String reason() {
        LightingSignalSource current = source;
        return current == null ? "" : current.reason();
    }

    private void pollLoop() {
        try {
            while (running) {
                pushSnapshot();
                if (!waitNext()) {
                    return;
                }
            }
        } finally {
            running = false;
        }
    }

    /** 读一次摘要并按主线程推入卡片；读失败（null）保持卡片占位符，不编造。 */
    private void pushSnapshot() {
        LightingSignalSource current = source;
        if (current == null) {
            return;
        }
        final LightingSnapshot snapshot = current.readSnapshot();
        if (snapshot == null) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                VehicleCardView v = boundView;
                if (v == null) {
                    return;             // 已被解绑，丢弃陈旧推送
                }
                v.setLighting(snapshot);
            }
        });
    }

    /** 等下一轮；返回 false 表示被要求停止。 */
    private boolean waitNext() {
        try {
            Thread.sleep(POLL_INTERVAL_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
        return running;
    }
}
