package com.lykeke.launcher.cluster.skin;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.data.ParkingState;
import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.desktop.TireHost;
import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.mileage.MileageSignalSource;
import com.lykeke.launcher.mileage.MileageSnapshot;

import java.util.Locale;

/**
 * 仪表皮肤的两个车况读数：胎压四轮 + 油量百分比（宿主层胶水，只在皮肤显示期间活着）。
 *
 * <p><b>为什么单独一个类</b>：{@link ClusterSkinDataBinder} 已经扛着导航 / 车道 / 歌词 /
 * 日夜 / 挡位五路，再把「胎压监听 + 油量后台轮询线程 + 分钟对齐任务」塞进去就撞 500 行门槛。
 * 本类只做这两件事，收口 {@link #start()} / {@link #stop()}，binder 只读结果。
 *
 * <p><b>胎压走哪条路</b>：{@link TireHost#get(Context)} 是进程内单例（壁纸胎贴与车辆模式共用
 * 同一份读数），本类向它登记 {@link ITireListener} 并把每次推送记成一份四轮快照。
 * <b>皮肤上屏期间胎压链路保持活跃</b>：{@link #start()} 向宿主报「皮肤需要读数」
 * （{@link TireHost#setClusterSkinDemand(boolean)}），宿主据此拉起并保持链路；
 * {@link #stop()} 撤掉这份需求。因此用户进出一趟车辆模式不会把副屏胎压断掉——
 * 链路唯一的起停裁决点在 {@code TireHost}，本类只报需求，不自己选源、不起蓝牙。
 *
 * <p><b>轮位序</b>：压力数组 0=左前 FL、1=右前 FR、2=左后 RL、3=右后 RR
 * （{@code tire/ITireModel} 与 {@code desktop/TireTopView} 的 {@code WHEEL_LF/RF/LR/RR}
 * 同一顺序），与 {@link ClusterSkinState#getTirePressureBar(int)} 的索引一一对应，不做重排。
 *
 * <p><b>油量走哪条路</b>：{@link VehicleSignalSources#mileage()} 的
 * {@link MileageSignalSource#readSnapshot()}，字段级降级已在源内完成（读不到填 -1）。
 * 该接口是「单次无参读口」——不注册回调、不管线程，所以本类自带一条守护线程按
 * {@link #FUEL_POLL_MS} 低频轮询（与 {@code desktop/MileageHost} 同为 5s 量级），
 * 读数回主线程记下；非 820A 车机上 {@code mileage()} 返回 null，本类就不起线程。
 *
 * <p><b>线程与生命周期</b>：{@link #start()} 之后才会注册监听、才会起线程、才会排分钟任务；
 * {@link #stop()} 幂等，把监听、线程、两个待发任务全部摘干净——副屏撤窗后不许还有一条线程在读车控。
 *
 * <p><b>分钟对齐</b>：{@link #start()} 排一个「到下一个整分钟」的延时任务，触发后写一次时间、
 * 通知监听者、再排下一分钟。这样写进去的 {@code HH:mm} 永远与系统时钟同一分钟，
 * 不会出现「每分钟慢几秒、攒够一分钟跳两次」。
 */
final class ClusterSkinVehicleSignals {

    private static final String TAG = "ClusterSkinVehicle";

    /** 油量轮询间隔：与 {@code MileageHost} 同一量级，低频到不会抢车控 SDK。 */
    static final long FUEL_POLL_MS = 5_000L;

    /** 一分钟的毫秒数（分钟对齐任务的下一跳到点间隔）。 */
    static final long MINUTE_MS = 60_000L;

    /** 读数变化（胎压 / 油量 / 时间）时通知，由 binder 决定怎么上屏。 */
    interface Listener {
        void onSignalsChanged();
    }

    /** 时间文本来源：生产读系统时钟，单测直接给串。 */
    interface ClockText {
        /** @return 当前时间，{@code HH:mm}，24 小时制 */
        String now();
    }

    /** 往主线程排任务：生产是 {@link Handler}，单测同步记账。 */
    interface MainTask {
        void post(Runnable task, long delayMs);

        void cancel(Runnable task);
    }

    private Handler mainHandler;
    private final Looper mainLooper;
    private final Listener listener;
    private final ClockText clockText;
    private final MainTask task;
    private final String[] clockBox = new String[1];

    private volatile float[] tireBars = unknownBars();
    private volatile int[] tireLevels = offlineLevels();
    private volatile int fuelPercent = ClusterSkinState.FUEL_UNKNOWN;
    private volatile String clock = "";

    private Context appContext;
    private MileageSignalSource fuelSource;
    private Thread fuelWorker;
    private volatile boolean running;

    private Runnable minuteTick;
    private Runnable fuelPush;

    ClusterSkinVehicleSignals(Context context, Listener listener) {
        this(context, listener, new SystemClockText(), new HandlerMainTask(), null);
    }

    /**
     * @param mainLooper 回主线程用的 Looper；null 表示取 {@link Looper#getMainLooper()}
     *                   （排线程队列用 {@code Listener} 传 null 即可）
     */
    ClusterSkinVehicleSignals(Context context, Listener listener, ClockText clockText,
                              MainTask task, Looper mainLooper) {
        this.appContext = context == null ? null : context.getApplicationContext();
        this.listener = listener;
        this.clockText = clockText;
        this.task = task;
        this.mainLooper = mainLooper;
    }

    // ---------------- 生命周期 ----------------

    /** 开始读：起手取一次时间与油量、挂上胎压订阅、报皮肤需求、排分钟对齐任务。重复调用无副作用。 */
    void start() {
        if (running) {
            return;
        }
        running = true;
        refreshClock();
        scheduleMinuteTick();
        startFuelPolling();
        demandTires(true);
    }

    /** 停止并摘干净全部回调、线程与待发任务。可重复调用。 */
    void stop() {
        running = false;
        stopFuelPolling();
        if (minuteTick != null) {
            task.cancel(minuteTick);
            minuteTick = null;
        }
        if (fuelPush != null) {
            task.cancel(fuelPush);
            fuelPush = null;
        }
        clockBox[0] = null;
        demandTires(false);
    }

    boolean isRunning() {
        return running;
    }

    // ---------------- 读数（供 binder 在每次发快照时取） ----------------

    float tireBar(int index) {
        float[] bars = tireBars;
        return index >= 0 && index < bars.length ? bars[index] : ClusterSkinState.TIRE_UNKNOWN;
    }

    int tireLevel(int index) {
        int[] levels = tireLevels;
        return index >= 0 && index < levels.length ? levels[index] : CardStateMapper.TIRE_OFFLINE;
    }

    int fuelPercent() {
        return fuelPercent;
    }

    String clockText() {
        return clock;
    }

    // ---------------- 胎压 ----------------

    private final TireHost.ITireListener tireListener = new TireHost.ITireListener() {
        @Override
        public void onTires(float[] pressures, int[] levels) {
            applyTires(pressures, levels);
            notifyChanged();
        }
    };

    /**
     * 订阅 {@link TireHost} 并先补一次它的既有快照。
     *
     * <p>模型约定「注册后不会回灌当前值」（见 {@code ITireModel#addListener}），
     * 所以注册前先读一次，否则皮肤会一直空到下一轮 OBD 回读（5s 起）。
     */
    private void attachTires() {
        if (appContext == null) {
            return;
        }
        TireHost host;
        try {
            host = TireHost.get(appContext);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "胎压宿主不可用，四轮保持离线", e);
            return;
        }
        applyTires(host.pressures(), host.levels());
        host.addTireListener(tireListener);
    }

    private void detachTires() {
        if (appContext == null) {
            return;
        }
        TireHost host = TireHost.peek();
        if (host != null) {
            host.removeTireListener(tireListener);
        }
    }

    /**
     * 报「皮肤需要胎压读数」或撤掉这份需求。
     *
     * <p>调用的是 {@link TireHost#setClusterSkinDemand(boolean)} 而不是
     * {@code startReading()}：皮肤只报「我要这份读数」，链路起停、选源、幂等的裁决全在宿主一处。
     * 置 true 时宿主会在同一次调用里确认链路在跑；置 false 时它只撤保护，不主动断链
     * （车辆模式可能正开着用同一份读数）。
     *
     * <p>不切线程：宿主那边两路需求可能来自不同线程，它自己用锁把「读需求 + 起链」做成一步，
     * 两个内置信号源的 {@code start()} 都不碰 UI。
     */
    private void demandTires(boolean on) {
        if (appContext == null) {
            return;
        }
        TireHost host = TireHost.peek();
        if (host == null) {
            return;
        }
        try {
            host.setClusterSkinDemand(on);
        } catch (RuntimeException e) {
            AppLog.w(TAG, on ? "胎压链路起不来，四轮保持离线" : "胎压需求撤销失败", e);
        }
    }

    /** 记下一份四轮快照：坏读数交给 {@link ClusterSkinState} 构造期统一归未知档。 */
    private void applyTires(float[] pressures, int[] levels) {
        float[] bars = unknownBars();
        int[] grades = offlineLevels();
        if (pressures != null) {
            for (int i = 0; i < bars.length && i < pressures.length; i++) {
                bars[i] = pressures[i];
            }
        }
        if (levels != null) {
            for (int i = 0; i < grades.length && i < levels.length; i++) {
                grades[i] = levels[i];
            }
        }
        tireBars = bars;
        tireLevels = grades;
    }

    // ---------------- 油量 ----------------

    private void startFuelPolling() {
        attachTires();
        if (appContext == null) {
            return;
        }
        try {
            fuelSource = VehicleSignalSources.getInstance(appContext).mileage();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "油量信号源不可用，油量保持未知", e);
            fuelSource = null;
        }
        if (fuelSource == null) {
            return;
        }
        final Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                fuelLoop();
            }
        }, "ecarx-cluster-skin-fuel");
        worker.setDaemon(true);
        fuelWorker = worker;
        worker.start();
    }

    /**
     * 读线程：在本线程上读（车控 SDK 调用不许压主线程），读数回主线程记下并通知。
     *
     * <p>退出条件只有 {@link #running}：{@code stop()} 置 false 后 {@code interrupt()} 打断睡眠，
     * 下一轮判断即退出。线程是守护线程，进程收尾时不会拖住。
     */
    private void fuelLoop() {
        Thread self = Thread.currentThread();
        while (running && fuelWorker == self) {
            MileageSignalSource source = fuelSource;
            if (source == null) {
                return;
            }
            MileageSnapshot snapshot = readSafely(source);
            deliverFuel(snapshot == null ? ClusterSkinState.FUEL_UNKNOWN : snapshot.fuelLevel);
            try {
                Thread.sleep(FUEL_POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** 读一次摘要；源内部已吞掉异常，这里再兜一层，读挂了就把油量记未知而不是让线程炸掉。 */
    private static MileageSnapshot readSafely(MileageSignalSource source) {
        try {
            return source.readSnapshot();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "油量读数异常，本轮记未知", e);
            return null;
        }
    }

    /** 把读数交给主线程记账：车控回调线程不许直接碰 UI 侧状态。 */
    private void deliverFuel(final int percent) {
        final Runnable push = new Runnable() {
            @Override
            public void run() {
                fuelPush = null;
                if (!running) {
                    return;
                }
                fuelPercent = percent < 0 ? ClusterSkinState.FUEL_UNKNOWN : Math.min(percent, 100);
                notifyChanged();
            }
        };
        fuelPush = push;
        mainHandler().post(push);
    }

    /** 主线程 {@link Handler}：首次真正用到才建（构造期不碰 Looper，单测可直接 new 本类）。 */
    private Handler mainHandler() {
        if (mainHandler == null) {
            Looper looper = mainLooper == null ? Looper.getMainLooper() : mainLooper;
            mainHandler = new Handler(looper);
        }
        return mainHandler;
    }

    private void stopFuelPolling() {
        Thread worker = fuelWorker;
        fuelWorker = null;
        fuelSource = null;
        if (worker != null) {
            worker.interrupt();
        }
        detachTires();
        tireBars = unknownBars();
        tireLevels = offlineLevels();
        fuelPercent = ClusterSkinState.FUEL_UNKNOWN;
    }

    // ---------------- 时间 ----------------

    private void refreshClock() {
        String now = clockText.now();
        clock = now == null ? "" : now;
    }

    /** 排一个「到下一个整分钟」的任务；触发时写时间、通知、再排下一跳。 */
    private void scheduleMinuteTick() {
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!running || minuteTick != this) {
                    return;
                }
                refreshClock();
                task.post(this, MINUTE_MS);
                notifyChanged();
            }
        };
        minuteTick = tick;
        task.post(tick, delayToNextMinute(System.currentTimeMillis()));
    }

    /**
     * 到下一个整分钟的毫秒数，纯函数可单测。
     *
     * @param nowMs 当前系统时间（毫秒）
     * @return 1..60000；刚好落在整分钟上时返回整一分钟，避免 0 延时空转
     */
    static long delayToNextMinute(long nowMs) {
        long remainder = nowMs % MINUTE_MS;
        if (remainder < 0) {
            remainder += MINUTE_MS;
        }
        long delay = MINUTE_MS - remainder;
        return delay <= 0 ? MINUTE_MS : delay;
    }

    private void notifyChanged() {
        listener.onSignalsChanged();
    }

    private static float[] unknownBars() {
        float[] bars = new float[ClusterSkinState.TIRE_COUNT];
        for (int i = 0; i < bars.length; i++) {
            bars[i] = ClusterSkinState.TIRE_UNKNOWN;
        }
        return bars;
    }

    private static int[] offlineLevels() {
        int[] levels = new int[ClusterSkinState.TIRE_COUNT];
        for (int i = 0; i < levels.length; i++) {
            levels[i] = CardStateMapper.TIRE_OFFLINE;
        }
        return levels;
    }

    /** 生产时间来源：固定 {@link Locale#US} 取数字，阿拉伯语等区域也出 0-9。 */
    static final class SystemClockText implements ClockText {
        @Override
        public String now() {
            return format(System.currentTimeMillis());
        }

        static String format(long nowMs) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(nowMs);
            return String.format(Locale.US, "%02d:%02d",
                    c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
        }
    }

    /** 生产定时器：主线程 {@link Handler}，首次真正用到才建。 */
    static final class HandlerMainTask implements MainTask {

        private Handler handler;

        private Handler handler() {
            if (handler == null) {
                handler = new Handler(Looper.getMainLooper());
            }
            return handler;
        }

        @Override
        public void post(Runnable task, long delayMs) {
            handler().postDelayed(task, Math.max(1L, delayMs));
        }

        @Override
        public void cancel(Runnable task) {
            handler().removeCallbacks(task);
        }
    }
}
