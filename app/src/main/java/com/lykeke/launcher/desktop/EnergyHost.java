package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.energy.EnergySnapshot;

/**
 * 能量 lean 驱动器（UI 接入点，照 {@code DoorHost} 范式）。
 *
 * <p>车辆卡片是被动推送接收器，不能注入信号源，因此本类负责「选源 + 轮询 + 主线程转发 +
 * 生命周期」，把 {@link EnergySignalSource} 的摘要推入绑定的卡片电池行与续航行，
 * 以及壁纸模式的能量小磁贴。
 *
 * <p><b>与 DoorHost 的唯一差别</b>：能量源注册了厂商 PHEV 行驶信息回调，
 * 停线程时必须调 {@link EnergySignalSource#release()} 解注册，
 * 否则回调句柄留在车机系统层，整机运行期间泄漏。
 *
 * 轮询该不该活着不再由某一个调用点说了算——车辆模式要的是「进模式才有读数」，
 * 壁纸模式要的是「那块卡真显示了才该花电」。改前 {@code start()} 是全工程唯一的起线程入口，
 * 只在 {@code VehicleModeView} 被调，而壁纸模式只 {@code bind} 从不 {@code start}，
 * 冷启动停在壁纸模式的用户因此<b>永远看不到能量小卡有数</b>。
 * 现在本类只记两个布尔（{@code vehicleDemand} / {@code wallpaperDemand}），
 * 由 {@link #sync()} 取或裁决这条线程的生死：<b>只要还有一方要，线程就不停；两边都不要，立刻停</b>。
 *
 * <p><b>为什么不是壁纸模式一律 start()</b>（裁决 §7.3）：那样冷启动就起 5 秒轮询，
 * 撞项目约定 §3.2「首屏只加载核心视图」；而出厂能量小磁贴隐藏，
 * 没有消费者的轮询是纯耗电。按可见性收费才对应真实成本。
 *
 * 漏调 = 厂商回调泄漏整机，多调 = 对一个已释放的源重复解注册。
 * 所以它挂在「线程真停」那条唯一路径上，由 {@link #sync()} 保证只在 want 由真转假时走到一次。
 *
 * <p>生命周期铁律（两步都不许漏）：
 * <ul>
 *   <li>{@code VehicleModeView.setActive(true)} → {@link #bind} + {@link #start()}</li>
 *   <li>{@code VehicleModeView.setActive(false)} → {@link #stop()} + {@link #unbind()}</li>
 * </ul>
 */
final class EnergyHost {

    private static volatile EnergyHost instance;

    /** 轮询间隔：能量变化慢，没必要高频读。 */
    private static final long POLL_INTERVAL_MS = 5_000L;

    /**
     * 选源出口：生产走 {@link VehicleSignalSources}，单测注入假实现。
     *
     * <p>抽成接口只为把「非 820A 给 null」这条降级路径在 JVM 里测到——
     * 否则 {@code source == null} 时不起线程这条规则只能靠读代码相信。
     */
    interface SourcePicker {

        /** @return 能量信号源；本机读不到该信号时返回 null */
        EnergySignalSource pick();
    }

    /**
     * 主线程转发出口：生产走 {@link Handler}，单测注入直接执行的假实现。
     *
     * <p>与 {@code MileageHost.Poster} 同一套注入范式：真 {@code Handler}
     * 在 JVM 单测里没有 Looper，把转发抽成接口，线程行为才能在单测里被验。
     */
    interface Poster {

        void post(Runnable task);
    }

    /**
     * 交付探针（单测专用）：快照在主线程递给各订阅之后额外通知一次。
     *
     * <p>生产路径永不注册（{@code null} 时零开销）。有它才能断言「能量小卡真的收到了快照」，
     * 而不是只断言「线程起来了」——后者在「起了线程却推空」的错法下也会绿。
     */
    interface DeliveryProbe {

        void onDelivered(EnergySnapshot snapshot);
    }

    private final Context appContext;
    private final SourcePicker picker;
    private final Poster poster;

    /** 轮询间隔：生产固定 {@link #POLL_INTERVAL_MS}；单测注入短间隔，不必真的等 5 秒。 */
    private final long pollIntervalMs;

    private EnergySignalSource source;
    private volatile VehicleCardView boundView;
    private volatile DeliveryProbe probe;

    /**
     *
     * <p>开关（告警机制）关着时它是空壳，{@link DriveAlertWiring#refresh(long)} 第一次判断就返回。
     */
    private DriveAlertWiring alertWiring;

    /**
     *
     * <p>电池告警采样读这一份，而不是自己再去读一次厂商接口——同一轮只读一次，
     * 卡片电池行与告警带看到的一定是同一个状态码（见 {@link SnapshotRelay}）。
     */
    private final SnapshotRelay.Energy alertRelay = new SnapshotRelay.Energy();

    /**
     * 因此不新增线程池——两份订阅都在 {@link #pushSnapshot()} 里一起转发。
     */
    private volatile EnergyTileView boundTile;

    /** 车辆模式要不要读数（由 {@link #start()} / {@link #stop()} 记账）。 */
    private volatile boolean vehicleDemand;

    /** 壁纸模式要不要读数（由 {@link #setWallpaperDemand} 记账）。 */
    private volatile boolean wallpaperDemand;

    private volatile boolean running;
    private volatile Thread worker;

    private EnergyHost(Context context) {
        this.appContext = context.getApplicationContext();
        this.picker = new SourcePicker() {
            @Override
            public EnergySignalSource pick() {
                // 惰性选源：820A 车控能力就绪才给源，非 820A 无此信号，卡片保占位符。
                // 选源规则与 data 实现全在 domain 层 VehicleSignalSources，本类不再 new data 类。
                return VehicleSignalSources.getInstance(appContext).energy();
            }
        };
        this.poster = new MainHandlerPoster();
        this.pollIntervalMs = POLL_INTERVAL_MS;
    }

    /**
     * 单测构造：注入选源、主线程转发与轮询间隔，跳过系统单例与 {@code Looper}。
     *
     * @param picker     选源出口（可返回 null，验「没有源就不起线程」）
     * @param poster     主线程转发出口（可同步执行，让首份快照立刻可见）
     * @param intervalMs 轮询间隔；生产为 {@value #POLL_INTERVAL_MS}
     */
    EnergyHost(SourcePicker picker, Poster poster, long intervalMs) {
        this.appContext = null;
        this.picker = picker;
        this.poster = poster;
        this.pollIntervalMs = intervalMs;
    }

    /** 进程内单例：一份能量轮询链路，车辆模式与壁纸模式共用。 */
    static EnergyHost get(Context context) {
        if (instance == null) {
            synchronized (EnergyHost.class) {
                if (instance == null) {
                    instance = new EnergyHost(context);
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

    /**
     *
     * <p>与 {@link #bind(VehicleCardView)} 并存、互不覆盖：壁纸模式与车辆模式各自
     * 挂自己的接收者，同一份快照按绑定关系分别推送。轮询线程仍是同一条，
     * 本方法不建线程、不改既有推送节奏；要不要花电由 {@link #setWallpaperDemand(boolean)} 记账。
     *
     * @param view 能量小磁贴；为 null 时忽略
     */
    void bind(EnergyTileView view) {
        if (view != null) {
            this.boundTile = view;
        }
    }

    /** 解绑能量小磁贴（壁纸模式视图摘下时调，否则单例拖住已销毁的视图）。 */
    void unbind(EnergyTileView view) {
        if (boundTile == view) {
            this.boundTile = null;
        }
    }

    /**
     * 车辆模式要读数：记下这份需求再决定线程起停。
     *
     * <p>名字与调用点保持原样（{@code VehicleModeView} 两条生命周期语句一字未改），
     * 但语义从「起线程」变成「记需求」——线程归 {@link #sync()} 统一裁决。
     */
    void start() {
        vehicleDemand = true;
        sync();
    }

    /**
     * 车辆模式不要读数：只销这一路的需求。
     *
     * <p><b>不等于停线程</b>：壁纸模式的能量小磁贴还可见时，线程必须继续跑。
     * 配合 {@link #unbind()} 两步仍然都要做——绑的是视图，账的是线程。
     */
    void stop() {
        vehicleDemand = false;
        sync();
    }

    /**
     *
     * <p>由 {@code WallpaperModeView} 在能量小磁贴的真显隐变化时调用：
     * 可见 → true，不可见 → false。出厂这块小卡隐藏，因此冷启动一次都不会调到这里。
     *
     * @param demand true 表示壁纸模式有可见的能量消费方
     */
    void setWallpaperDemand(boolean demand) {
        wallpaperDemand = demand;
        sync();
    }

    /**
     * 需求记账的唯一裁决点：两路取或，决定线程起停。
     *
     * <p>四条分支的语义（改任何一条都要同时改裁决书 §7.2）：
     * <ul>
     *   <li>要，且没在跑 → 选源 + 起线程；</li>
     *   <li>要，已经在跑 → 什么都不做（不重建线程、不重选源、不重复 release）；</li>
     *   <li>不要，且在跑 → 停线程并放掉源（含 release）；</li>
     *   <li>不要，也没在跑 → 什么都不做。</li>
     * </ul>
     *
     * <p>{@code synchronized}：调用都在主线程，但测试与将来的调用方可能不同线程，
     * 不加锁就可能起出两条线程（{@code running} 的读改写不是原子的）。
     */
    private synchronized void sync() {
        boolean want = vehicleDemand || wallpaperDemand;
        if (want && !running) {
            startPolling();
        } else if (!want && running) {
            stopPolling();
        }
    }

    /** 起线程；选不到源就直接返回，等下一次需求变化再试。 */
    private void startPolling() {
        EnergySignalSource current = source;
        if (current == null) {
            current = picker.pick();
            source = current;
        }
        if (current == null) {
            return;
        }
        // 告警源读的是转交口 alertRelay，不是原源——保证一轮只读一次厂商接口。
        alertWiring = DriveAlertWiring.attach(AlertAggregator.shared(), null, alertRelay, null, null,
                appContext == null ? null : CardTextSource.of(appContext.getResources()));
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop();
            }
        }, "ecarx-energy-source");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    /**
     * 停线程并放掉源。
     *
     * <p><b>release() 只在这一条路径上做</b>：本方法只被 {@link #sync()} 在
     * 「两路需求都归零且在跑」时调用，因此一次需求周期里最多解注册一次厂商回调。
     * 线程归零期间若需求又回来，会走 {@link #startPolling()} 重新选源，不复用已释放的源。
     */
    private void stopPolling() {
        running = false;
        Thread t = worker;
        worker = null;
        if (t != null) {
            t.interrupt();
        }
        EnergySignalSource current = source;
        source = null;
        // 停轮询 = 这一路不再有新读数：转交口必须跟着置空，并把聚合器收一轮。
        // 否则告警源会一直读到最后一份快照——用户退出车辆模式之后，那条带仍然挂着，
        // 而且再也不会更新（§4A.10「读数中途丢失 → 带收起」）。
        alertRelay.set(null);
        DriveAlertWiring wiring = alertWiring;
        if (wiring != null) {
            wiring.refresh(System.currentTimeMillis());
        }
        if (current != null) {
            current.release();          // 解注册 PHEV 回调，防整机泄漏
        }
    }

    /** 当前是否在轮询。 */
    boolean isActive() {
        return running;
    }

    /** 降级原因文案；没有源或正常时返回空串。 */
    String reason() {
        EnergySignalSource current = source;
        return current == null ? "" : current.reason();
    }

    /** 单测出口：注册交付探针（生产路径永不调用）。 */
    void setDeliveryProbe(DeliveryProbe deliveryProbe) {
        this.probe = deliveryProbe;
    }

    private void pollLoop() {
        Thread self = Thread.currentThread();
        try {
            while (isMyTurn(self)) {
                pushSnapshot();
                if (!waitNext(self)) {
                    return;
                }
            }
        } finally {
            // 只有「当前这条」线程退出时才归零：需求记账可能在旧线程收尾期间就起了新线程，
            // 旧线程不能把新的 running 抹掉（否则新线程会以为自己该退出）。
            if (worker == self) {
                running = false;
            }
        }
    }

    /** 本条线程是否仍是当前合法的工作线程（需求反复起停时，旧线程让位给新线程）。 */
    private boolean isMyTurn(Thread self) {
        return running && worker == self;
    }

    /** 读一次摘要并按主线程转发；读失败（null）保持两处占位符，不编造。 */
    private void pushSnapshot() {
        EnergySignalSource current = source;
        if (current == null) {
            return;
        }
        final EnergySnapshot snapshot = current.readSnapshot();
        // 同一份快照交给告警采样：一轮只读一次厂商接口，两处看到的是同一个数。
        alertRelay.set(snapshot);
        // 按这一份采一轮样。放在 null 判断之前：读数不可用时告警也要能按降级口径收起，
        // 不能因为卡片不更新就把带冻在上一份读数上。
        DriveAlertWiring wiring = alertWiring;
        if (wiring != null) {
            wiring.refresh(System.currentTimeMillis());
        }
        if (snapshot == null) {
            return;
        }
        poster.post(new Runnable() {
            @Override
            public void run() {
                deliver(snapshot);
            }
        });
    }

    /** 同一份快照分发给两份订阅（车辆卡电池行 / 壁纸模式能量小磁贴）。 */
    private void deliver(EnergySnapshot snapshot) {
        VehicleCardView card = boundView;
        if (card != null) {
            card.setEnergy(snapshot);
        }
        EnergyTileView tile = boundTile;
        if (tile != null) {
            tile.updateEnergy(snapshot);    // 壁纸模式小磁贴，同一份快照
        }
        DeliveryProbe listener = probe;
        if (listener != null) {
            listener.onDelivered(snapshot);
        }
    }

    /** 等下一轮；返回 false 表示被要求停止。 */
    private boolean waitNext(Thread self) {
        try {
            Thread.sleep(pollIntervalMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return isMyTurn(self);
    }

    /**
     * 生产转发：{@link Handler} 首次真正用到才建。
     *
     * <p>与 {@code MileageHost.MainHandlerPoster} 同一口径：单例可能在冷启动前的
     * 任何一次 {@code get()} 里被造出来，没必要在构造期碰 Looper。
     */
    private static final class MainHandlerPoster implements Poster {

        private Handler main;

        @Override
        public void post(Runnable task) {
            if (main == null) {
                main = new Handler(Looper.getMainLooper());
            }
            main.post(task);
        }
    }
}
