package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.mileage.MileageSignalSource;
import com.lykeke.launcher.mileage.MileageSnapshot;

/**
 * 仪表里程 lean 驱动器（UI 接入点，照 {@code DoorHost} 范式）。
 *
 * <p>负责「选源 + 轮询 + 主线程转发」，把 {@link MileageSignalSource} 的摘要推入三份订阅：
 * 车辆卡片里程行、壁纸模式里程小磁贴、壁纸模式组合卡的里程段（同一份快照，一条线程）。
 *
 * 说了算——车辆模式要的是「进模式才有读数」，壁纸模式要的是「那块卡真显示了才该花电」。
 * 因此本类只记两个布尔（{@code vehicleDemand} / {@code wallpaperDemand}），
 * 由 {@link #sync()} 取或决定这条线程的生死：<b>只要还有一方要，线程就不停；两边都不要，立刻停</b>。
 *
 * <p>这就是「车辆模式进出后、壁纸组合卡仍可见 → 轮询不停」的根据：车辆模式 {@link #stop()}
 * 只把 {@code vehicleDemand} 归零，壁纸那一路的账没销，{@link #sync()} 算出来仍然是 want。
 *
 * <p><b>为什么不是壁纸模式一律 start()</b>（裁决 §7.3）：那样冷启动就起 5 秒轮询，
 * 撞项目约定 §3.2「首屏只加载核心视图」；而出厂两块里程磁贴都隐藏，
 * 没有消费者的轮询是纯耗电。按可见性收费才对应真实成本。
 *
 * <p><b>没有源就不起线程</b>：{@code VehicleSignalSources.mileage()} 在非 820A 车机上返回 null，
 * 此时 {@link #sync()} 什么都不做，等下一次需求变化再试——降级语义（卡片保占位符、不编造）
 * 与改前一致。
 */
final class MileageHost {

    private static volatile MileageHost instance;

    /** 轮询间隔：里程变化慢，没必要高频读。 */
    private static final long POLL_INTERVAL_MS = 5_000L;

    /**
     * 选源出口：生产走 {@link VehicleSignalSources}，单测注入假实现。
     *
     * <p>抽成一个接口只为把「非 820A 给 null」这条降级路径在 JVM 里测到——
     * 否则 {@code source == null} 时不起线程这条规则只能靠读代码相信。
     */
    interface SourcePicker {

        /** @return 里程信号源；本机读不到该信号时返回 null */
        MileageSignalSource pick();
    }

    /**
     * 主线程转发出口：生产走 {@link Handler}，单测注入直接执行的假实现。
     *
     * <p>与 {@code DashboardCastHost.Scheduler} 同一套注入范式：真 {@code Handler}
     * 在 JVM 单测里没有 Looper，把转发抽成接口，线程行为才能在单测里被验。
     */
    interface Poster {

        void post(Runnable task);
    }

    /**
     * 交付探针（单测专用）：快照在主线程递给三份订阅之后额外通知一次。
     *
     * <p>生产路径永不注册（{@code null} 时零开销）。有它才能断言「组合卡里程段真的收到了快照」，
     * 而不是只断言「线程起来了」——后者在「起了线程却推空」的错法下也会绿。
     * 与 {@code HudHost#setSink} 同一种「交付出口」形态。
     */
    interface DeliveryProbe {

        void onDelivered(MileageSnapshot snapshot);
    }

    private final Context appContext;
    private final SourcePicker picker;
    private final Poster poster;

    /** 轮询间隔：生产固定 {@link #POLL_INTERVAL_MS}；单测注入短间隔，不必真的等 5 秒。 */
    private final long pollIntervalMs;

    private MileageSignalSource source;
    private volatile VehicleCardView boundView;
    private volatile MileageTileView boundTile;
    private volatile CombinedCardView boundCombined;
    private volatile DeliveryProbe probe;

    /** 车辆模式要不要读数（由 {@link #start()} / {@link #stop()} 记账）。 */
    private volatile boolean vehicleDemand;

    /** 壁纸模式要不要读数（由 {@link #setWallpaperDemand} 记账）。 */
    private volatile boolean wallpaperDemand;

    private volatile boolean running;
    private volatile Thread worker;

    private MileageHost(Context context) {
        this.appContext = context.getApplicationContext();
        this.picker = new SourcePicker() {
            @Override
            public MileageSignalSource pick() {
                // 惰性选源：820A 车控能力就绪才给源，非 820A 无此信号，卡片保占位符。
                // 选源规则与 data 实现全在 domain 层 VehicleSignalSources，本类不再 new data 类。
                return VehicleSignalSources.getInstance(appContext).mileage();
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
    MileageHost(SourcePicker picker, Poster poster, long intervalMs) {
        this.appContext = null;
        this.picker = picker;
        this.poster = poster;
        this.pollIntervalMs = intervalMs;
    }

    /** 进程内单例：一份里程轮询链路，车辆模式与壁纸模式共用。 */
    static MileageHost get(Context context) {
        if (instance == null) {
            synchronized (MileageHost.class) {
                if (instance == null) {
                    instance = new MileageHost(context);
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
     * 本方法不建线程、不改既有推送节奏。
     *
     * @param view 里程小磁贴；为 null 时忽略
     */
    void bind(MileageTileView view) {
        if (view != null) {
            this.boundTile = view;
        }
    }

    /** 解绑里程小磁贴（壁纸模式视图摘下时调，否则单例拖住已销毁的视图）。 */
    void unbind(MileageTileView view) {
        if (boundTile == view) {
            this.boundTile = null;
        }
    }

    /**
     *
     * <p>与 {@link #bind(MileageTileView)} 并存、互不覆盖：组合卡出厂隐藏，
     * 但<b>一旦可见</b>它的里程段就该有数——见 {@link #setWallpaperDemand(boolean)}。
     *
     * @param view 组合卡；为 null 时忽略
     */
    void bind(CombinedCardView view) {
        if (view != null) {
            this.boundCombined = view;
        }
    }

    /** 解绑组合卡（壁纸模式视图摘下时调，否则单例拖住已销毁的视图）。 */
    void unbind(CombinedCardView view) {
        if (boundCombined == view) {
            this.boundCombined = null;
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
     * <p><b>不等于停线程</b>：壁纸模式的组合卡还可见时，线程必须继续跑
     * （裁决 §7.4 第 11 条）。配合 {@link #unbind()} 两步仍然都要做——绑的是视图，账的是线程。
     */
    void stop() {
        vehicleDemand = false;
        sync();
    }

    /**
     *
     * <p>由 {@code WallpaperModeView} 在两块里程消费方（里程小磁贴 / 组合卡）的真显隐变化时调用：
     * 任一块可见 → true，两块都不可见 → false。出厂两块都隐藏，因此冷启动一次都不会调到这里。
     *
     * @param demand true 表示壁纸模式有可见的里程消费方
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
     *   <li>要，已经在跑 → 什么都不做（不重建线程、不重选源）；</li>
     *   <li>不要，且在跑 → 停线程并放掉源；</li>
     *   <li>不要，也没在跑 → 什么都不做。</li>
     * </ul>
     *
     * <p>{@code synchronized}：三处调用都在主线程，但测试与将来的调用方可能不同线程，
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
        MileageSignalSource current = source;
        if (current == null) {
            current = picker.pick();
            source = current;
        }
        if (current == null) {
            return;
        }
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop();
            }
        }, "ecarx-mileage-source");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    /** 停线程并放掉源（本源无厂商回调，无需 release）。 */
    private void stopPolling() {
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
        MileageSignalSource current = source;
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

    /** 读一次摘要并按主线程转发；读失败（null）保持三处占位符，不编造。 */
    private void pushSnapshot() {
        MileageSignalSource current = source;
        if (current == null) {
            return;
        }
        final MileageSnapshot snapshot = current.readSnapshot();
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

    /** 同一份快照分发给三份订阅（车辆卡 / 壁纸里程小磁贴 / 组合卡里程段）。 */
    private void deliver(MileageSnapshot snapshot) {
        VehicleCardView card = boundView;
        if (card != null) {
            card.setMileage(snapshot);
        }
        MileageTileView tile = boundTile;
        if (tile != null) {
            tile.updateMileage(snapshot);
        }
        CombinedCardView combined = boundCombined;
        if (combined != null) {
            combined.updateMileage(snapshot);   // 组合卡的里程段（早期迭代 #35）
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
     * <p>改前在构造期就 {@code new Handler(Looper.getMainLooper())}，而单例可能在
     * 冷启动前的任何一次 {@code get()} 里被造出来；推迟到第一次转发，冷启动路径少碰一次 Looper。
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
