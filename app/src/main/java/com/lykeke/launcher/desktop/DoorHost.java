package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.data.GearDrivingState;
import com.lykeke.launcher.door.DoorSignalSource;
import com.lykeke.launcher.door.DoorSnapshot;
import com.lykeke.launcher.drive.DriveWarnSettings;
import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.VehicleSignalSources;

/**
 * 车门车窗 lean 驱动器（UI 接入点，照 {@code TireHost} 范式）。
 *
 * <p>{@code VehicleCardView} 是被动推送接收器（无 Model、无 setSignalSource 注入点、不轮询），
 * 不能像 climate 那样注入信号源，因此本类负责「选源 + 轮询 + 主线程转发摘要 + 生命周期」，
 * 把 {@link DoorSignalSource} 的门/窗摘要推入绑定的 {@code VehicleCardView} 车门行。
 *
 * <p><b>不是 model 栈</b>：只做 push 驱动器，不做 model 状态机、不落盘、不做独立显示宿主，
 * 满足「轻量信号源」意图。用 {@link #isActive()} 守卫防重复建源（不是 isReading()）。
 *
 * <p>生命周期铁律（照 TireHost 三行齐做）：
 * <ul>
 *   <li>{@code VehicleModeView.setActive(true)} → {@link #bind} + {@link #start()}</li>
 *   <li>{@code VehicleModeView.setActive(false)} → {@link #stop()} + {@link #unbind()}（都不许漏，
 *       不 unbind 会拖住 VehicleCardView 造成内存泄漏）</li>
 * </ul>
 *
 * <p>线程：{@link #start()} 启一个 daemon 工作线程，约 5s 轮询
 * {@code source.readSnapshot()}，再 {@code post} 到主线程 {@code setDoorSummary} 推进卡片。
 * 熄火断电场景 stop() 打断阻塞轮询，不留残留线程。
 */
final class DoorHost {

    private static volatile DoorHost instance;

    /** 轮询间隔：车门/车窗变化慢，没必要高频读。 */
    private static final long POLL_INTERVAL_MS = 5_000L;

    private final Context appContext;
    private final Handler main = new Handler(Looper.getMainLooper());

    private DoorSignalSource source;
    private VehicleCardView boundView;

    /**
     *
     * <p>开关关着（默认）时它是空壳，{@link DriveAlertWiring#refresh(long)} 第一次判断就返回，
     * 不登记来源、不采样、不改任何状态。
     */
    private DriveAlertWiring alertWiring;

    /**
     *
     * <p>告警采样读这一份，而不是自己再去读一次厂商接口——同一轮只读一次，
     * 卡片与告警带看到的一定是同一个数（见 {@link SnapshotRelay}）。
     */
    private final SnapshotRelay.Door alertRelay = new SnapshotRelay.Door();
    private volatile boolean running;
    private volatile Thread worker;

    DoorHost(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** 进程内单例：一份车门/车窗轮询链路，车辆模式多次进出共用（照 TireHost.get）。 */
    static DoorHost get(Context context) {
        if (instance == null) {
            synchronized (DoorHost.class) {
                if (instance == null) {
                    instance = new DoorHost(context);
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

    /** 解绑卡片（离开车辆模式时必调，否则拖住 view，照 TireHost.unbind）。 */
    void unbind() {
        this.boundView = null;
    }

    /**
     * 启动轮询（setActive(true) 时调）。
     *
     * <p>用 {@link #isActive()} 守卫防重复建源（不是 isReading()，因连接中 isReading()=false
     * 会导致重复建源，照 TireHost 第105-108行范式）。
     */
    void start() {
        if (isActive()) {
            return;
        }
        // 惰性选源：820A 车控能力就绪才给源，非 820A 无此信号，卡片保占位符。
        // 选源规则与 data 实现全在 domain 层 VehicleSignalSources，本类不再 new data 类。
        source = VehicleSignalSources.getInstance(appContext).door();
        if (source == null) {
            return;
        }
        // 告警源读的是转交口 alertRelay，不是原源——保证一轮只读一次厂商接口。
        alertWiring = DriveAlertWiring.attach(AlertAggregator.shared(), alertRelay, null,
                DriveWarnSettings.getInstance(appContext), new GearDrivingState(), cardTexts());
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop();
            }
        }, "ecarx-door-source");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    /** 停止轮询（setActive(false) 时调，配合 unbind，两步都不能漏）。 */
    void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        // 停轮询 = 这一路不再有新读数：转交口必须跟着置空，并把聚合器收一轮。
        // 否则车门告警源会一直读到最后一份快照，用户离开车辆模式后那条带还挂着，
        // 而且再也更新不了（§4A.10「读数中途丢失 → 带收起」）。
        alertRelay.set(null);
        DriveAlertWiring wiring = alertWiring;
        if (wiring != null) {
            wiring.refresh(System.currentTimeMillis());
        }
    }

    /** 当前是否在轮询（true=已启动在跑）。 */
    boolean isActive() {
        return running;
    }

    /** 降级原因文案；没有源或正常时返回空串。 */
    String reason() {
        return source == null ? "" : source.reason();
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
        if (source == null) {
            return;
        }
        // 一轮只读一次厂商接口：读到的这一份同时交给卡片与告警采样。
        final DoorSnapshot snapshot = source.readSnapshot();
        alertRelay.set(snapshot);
        // 先让聚合器按这一份采一轮样，再推卡片。放在 snapshot 判空之前：
        // 读数不可用时告警也要能按降级口径收起，不能因为卡片不更新就冻结。
        DriveAlertWiring wiring = alertWiring;
        if (wiring != null) {
            wiring.refresh(System.currentTimeMillis());
        }
        if (snapshot == null) {
            return;
        }
        final VehicleCardView view = boundView;
        if (view == null) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                VehicleCardView v = boundView;
                if (v == null) {
                    return; // 已被解绑，丢弃陈旧推送
                }
                v.setDoorSummary(CardStateMapper.doorSummaryText(CardTextSource.of(v.getResources()), 
                        snapshot.openedDoorCount, snapshot.openedWindowCount));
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

    /** 告警文案取值口；没有应用上下文（单测）时返回 null，接线按「不出文案」处理。 */
    private CardTextSource cardTexts() {
        return appContext == null ? null : CardTextSource.of(appContext.getResources());
    }
}