package com.lykeke.launcher.cluster.skin;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;
import com.lykeke.launcher.cluster.ClusterLyricOverlay;
import com.lykeke.launcher.cluster.ClusterLyricSource;
import com.lykeke.launcher.data.ParkingState;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.log.AppLog;

/**
 * 三带式仪表皮肤的数据接线（宿主层胶水）：只在「皮肤显示期间」活着。
 *
 * <p><b>它接哪几路、各走哪个公开口</b>（逐条可核）：
 * <table border="1">
 *   <caption>信号源接入清单</caption>
 *   <tr><th>信号</th><th>公开口</th><th>缺失时</th></tr>
 *   <tr><td>车速</td><td><b>没有</b>：本工程无车速信号源</td>
 *       <td>恒 0（中环停在零位，刻度与底弧照画）</td></tr>
 *   <tr><td>挡位</td><td>{@link ParkingState#peekGear()}（原车档位广播到达时由
 *       {@code camera360/CarSignalReceiver} 写入）</td><td>null（顶部开口留空）</td></tr>
 *   <tr><td>电量百分比</td><td><b>没有</b>：{@code energy/EnergySnapshot} 只有电池提醒状态码</td>
 *       <td>-1（顶部开口有挡位显挡位、否则留空）</td></tr>
 *   <tr><td>导航引导</td><td>{@link IAmapBridge.GuideListener#onGuideUpdate}</td>
 *       <td>导航卡与车道卡整块不挂</td></tr>
 *   <tr><td>车道</td><td>{@link IAmapBridge.GuideListener#onDriveWayUpdate}</td>
 *       <td>画兜底大箭头</td></tr>
 *   <tr><td>日夜</td><td>{@link AmapBridge#getCurrentDayNightMode()} 起手 +
 *       {@link IAmapBridge.GuideListener#onDayNightModeChanged}</td>
 *       <td>按 {@link DayNightController#currentMode()} 判，再不行按日间</td></tr>
 *   <tr><td>歌词</td><td>{@link ClusterLyricSource}（与副屏歌词条同一份实现）</td>
 *       <td>歌词卡整块隐藏</td></tr>
 *   <tr><td>胎压</td><td>{@link com.lykeke.launcher.desktop.TireHost#get(Context)} 的
 *       只读订阅口</td><td>四轮 {@code -1f} → 画 {@code --}、胎块离线色</td></tr>
 *   <tr><td>油量</td><td>{@link com.lykeke.launcher.domain.VehicleSignalSources#mileage()}
 *       的 {@code readSnapshot().fuelLevel}（后台低频轮询）</td>
 *       <td>-1（画 {@code --%}，轨道空着）</td></tr>
 *   <tr><td>功率</td><td><b>没有</b>：本工程无功率通道</td>
 *       <td>{@link ClusterSkinState#POWER_UNKNOWN}（画 {@code -- kW}，蓝条不画）</td></tr>
 *   <tr><td>时间</td><td>系统时钟 {@code HH:mm}（分钟对齐刷新）</td>
 *       <td>空串</td></tr>
 *   <tr><td>投屏让位</td><td>{@link ClusterLyricOverlay#naviCasting()} /
 *       {@link ClusterLyricOverlay#isShowing()}</td><td>常态：中央车与胎压区都显示</td></tr>
 * </table>
 *
 * <p><b>为什么「没有」也能算接好了</b>：皮肤上那几个位置本来就有未知档
 * （0 / null / -1），编一个数出来比空着更糟——车主会把「猜的 0%」当真。
 * 详见 {@link ClusterSkinSignals} 类头的降级真值表。
 *
 * <p><b>生命周期</b>：{@link #start()} 到 {@link #stop()} 之间才注册回调、才持有取词线程。
 * {@link #stop()} 必须把 {@code AmapBridge} 的监听、{@link ClusterLyricSource} 的跟随、
 * 排着的补发任务<b>全部摘干净</b>，否则副屏撤窗后广播还在往已销毁的视图推。
 * 两处 stop 都幂等，重复调不重复摘。
 *
 * <p><b>节流</b>：车速与歌词进度走 {@link ClusterSkinThrottle}（≤10Hz），
 * 其余低频事件（导航、车道、日夜、挡位、电量）变化即渲染——它们本来就是事件级的，
 * 再节流只会让「导航开始了」慢半拍出现。
 *
 * <p><b>挡位为何在每个上屏出口都重取</b>：档位来自 {@link ParkingState} 这个只读静态桥，
 * 它没有注册回调的入口，而档位广播不会通知本类。因此每个真正发快照的出口
 * （立即、节流放行与末帧补发，出口统一走 {@code emitImmediately} 与节流两档）
 * 都同步一次 {@code peekGear()}（纯字段读取，成本极低），
 * 保证每次上屏的档位都是当前值，而不是「只在 start 时拉过一次」。
 */
public final class ClusterSkinDataBinder {

    private static final String TAG = "ClusterSkinData";

    /** 皮肤只依赖「把一帧画出来」这一件事；生产是实现它的视图，单测是记账假实现。 */
    public interface Sink {

        /**
         * 画一帧。
         *
         * @param state 当前全部信号合成的快照，永不为 null
         */
        void render(ClusterSkinState state);
    }

    /** 走时来源：生产是主线程时钟，单测直接给数。 */
    interface Clock {
        long nowMs();
    }

    /** 把任务排到主线程：生产是 {@link Handler}，单测同步执行。 */
    interface Poster {
        void postDelayed(Runnable task, long delayMs);

        void cancel();
    }

    private final Context appContext;
    private final Sink sink;
    private final Clock clock;
    private final Poster poster;
    private final Looper mainLooper;
    private final ClusterSkinSignals signals = new ClusterSkinSignals();
    private final ClusterSkinThrottle throttle = new ClusterSkinThrottle();

    private ClusterLyricSource lyricSource;
    private AmapBridge amapBridge;
    private ClusterSkinVehicleSignals vehicle;
    private boolean started;

    /** 上一次派发出去时看到的挡位，用于判「挡位真变了才重画」。视同步只走 {@link #syncGear()}。 */
    private String lastGear = ParkingState.GEAR_UNKNOWN;

    /** 被节流丢弃的那一帧等着补发；到点由本任务画出来（末帧必到）。 */
    private final Runnable flushPending = new Runnable() {
        @Override
        public void run() {
            flushPendingNow();
        }
    };

    public ClusterSkinDataBinder(Context context, Sink sink) {
        this(context, sink, new Clock() {
            @Override
            public long nowMs() {
                return SystemClock.uptimeMillis();
            }
        }, new MainPoster(), null);
    }

    ClusterSkinDataBinder(Context context, Sink sink, Clock clock, Poster poster) {
        this(context, sink, clock, poster, null);
    }

    /**
     * @param mainLooper 车况读数回主线程用的 Looper；null 表示取 {@link Looper#getMainLooper()}
     *                   （单测传 null Context 时整块车况被跳过，不会真去建 Handler）
     */
    ClusterSkinDataBinder(Context context, Sink sink, Clock clock, Poster poster,
                          Looper mainLooper) {
        this.appContext = context == null ? null : context.getApplicationContext();
        this.sink = sink;
        this.clock = clock;
        this.poster = poster;
        this.mainLooper = mainLooper;
    }

    /**
     * 开始跟随全部公开信号源。
     *
     * <p>重复调用无副作用（已开始就直接返回），因此宿主可以在每次 show 时无脑叫一遍。
     */
    public void start() {
        if (started || sink == null) {
            return;
        }
        started = true;
        throttle.reset();
        lastGear = ParkingState.GEAR_UNKNOWN;
        signals.setDayMode(dayNightModeOf());
        signals.setPowerKw(ClusterSkinState.POWER_UNKNOWN);
        attachAmap();
        attachLyric();
        pollGear();
        attachVehicle();
        emitImmediately();
    }

    /**
     * 停止跟随并摘掉全部回调与待发任务。可重复调用。
     *
     * <p>{@link #sink} 在 stop 之后不会再收到任何一帧——这是「hide 彻底注销」的判据。
     */
    public void stop() {
        if (!started) {
            return;
        }
        started = false;
        detachAmap();
        detachLyric();
        detachVehicle();
        poster.cancel();
        throttle.reset();
        signals.reset();
    }

    /** 当前是否在跟随（供宿主与单测核对）。 */
    public boolean isStarted() {
        return started;
    }

    /**
     * 重读当前日夜档并立即出一帧（供宿主的 {@code refreshTheme()} 用）。
     *
     * <p><b>为何叫 emitImmediately 而不是 render</b>：它走 {@link #emitImmediately()}，
     * 也就是「低频事件出口」那一档——重读档位、写回台账、取消排着的补帧、
     * 同步一次挡位，最后交一帧。因此宿主只需调这一个方法，<b>不要再 render 一次</b>
     * （否则同一帧画两遍）。
     *
     * <p><b>为什么不重建跟随</b>：stop + start 会把歌词取词线程拆一遍、节流计时清掉、
     * amap 监听摘再挂。日夜档已经由 {@code onDayNightModeChanged} 实时跟上，
     * 这里只是「重读一次当前档 + 立即渲染」两个动作，幂等且不碰任何回调注册。
     */
    public void refreshDayNight() {
        if (!started) {
            return;
        }
        signals.setDayMode(dayNightModeOf());
        emitImmediately();
    }

    /**
     * 立刻按现有信号重出一帧（供投屏让位 / 歌词窗起停这类「没有数据 emit」的状态变化用）。
     *
     * <p><b>为什么需要它</b>：{@link #emitImmediately()} 只在数据真的来了时被触发。
     * 而 {@code naviCasting} 与 {@code musicCasting} 两项读的是歌词层状态——
     * 投屏起止、歌词窗出现 / 消失都不产生任何数据事件。没有这个入口，
     * 车主看到的是「导航投屏了，中央车还杵在那儿」直到下一次车速或胎压变化。
     *
     * <p>走的就是既有的立即出口（含 {@link #syncCasting()} 与 {@code syncGear()}），
     * 不复制渲染逻辑；没在跟随（{@link #started} 为 false）时是空操作。
     */
    public void refreshNow() {
        emitImmediately();
    }

    /**
     * 拉一次档位（{@link ParkingState} 是只读静态桥，没有注册回调的入口）。
     *
     * <p><b>它不再是唯一入口</b>：每次上屏快照都会同步一次档位（{@link #syncGear()}，
     * 在节流放行与末帧补发的出口上），因为档位广播到达时本类收不到通知。
     * 本方法保留给「想立即知道有没有变化」的调用方（单测与宿主），也只是转调同一个同步。
     *
     * @return true 表示档位变了（已写入台账，调用方自己决定要不要马上画）
     */
    public boolean pollGear() {
        if (!started) {
            return false;
        }
        return syncGear();
    }

    /**
     * 把 {@link ParkingState#peekGear()} 当前值写进台账，变了才返回 true。
     *
     * <p><b>为何在每个上屏出口都调</b>：档位来自静态桥的字段（纯读取，不取系统服务、
     * 不开线程），而档位广播不会通知本类。只在 start 时拉一次的话，
     * 挂皮肤期间换挡（P→D）就永远不上屏，顶部开口一直停在旧档。
     *
     * @return true 表示档位相对上次快照变了
     */
    private boolean syncGear() {
        String gear = ParkingState.peekGear();
        if (gear == null ? lastGear == null : gear.equals(lastGear)) {
            return false;
        }
        lastGear = gear;
        signals.setGear(gear);
        return true;
    }

    // ---------------- 导航 / 车道 / 日夜（复用 amap 公开桥） ----------------

    private final IAmapBridge.GuideListener guideListener = new IAmapBridge.GuideListener() {
        @Override
        public void onGuideUpdate(String curRoad, String nextRoad, int iconType,
                                  int remainDist, int remainTime) {
            // remainDist 是「到下一引导点」的座标，导航卡显示的就是它；没有引导点时按 -1 未知
            signals.setGuide(remainDist >= 0, curRoad, remainDist);
            emitImmediately();
        }

        @Override
        public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
            signals.setLanes(laneCount, laneStatus);
            emitImmediately();
        }

        @Override
        public void onDayNightModeChanged(int dayNightMode) {
            if (dayNightMode != 0 && dayNightMode != 1) {
                return;                 // 脏值不改现状（与 DayNightHelper 同一判据）
            }
            signals.setDayMode(dayNightMode == 0);
            emitImmediately();
        }
    };

    /**
     * 接 amap 广播。
     *
     * <p>调 {@link AmapBridge#startListening()} 而不是只登记监听者：只登记不等于广播能进来
     * （这条坑 {@code daynight/AmapThemeBridge} 的类头已经写过一次——冷启动时进程里
     * 一个运行时接收器都没有，回调注册得再对也永远收不到通知）。
     * 该方法是幂等的，桌面已拉起接收器时它直接返回。
     */
    private void attachAmap() {
        if (appContext == null) {
            return;
        }
        try {
            amapBridge = AmapBridge.getInstance(appContext);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "amap 桥接不可用，导航与车道保持未知档", e);
            amapBridge = null;
            return;
        }
        if (amapBridge == null) {
            return;
        }
        amapBridge.registerGuideListener(guideListener);
        amapBridge.startListening();
        restoreAmapSnapshot();
    }

    /**
     * 起手补一次 {@link AmapBridge} 的既有缓存。
     *
     * <p>桥只把「注册之后发生的广播」派给新监听者，注册那一刻已经在导航的车主
     * 会看到空卡直到下一次广播（导航时车速/路名广播间隔并不短）。
     * 桥上有三个公开 getter 可以补这一帧。
     */
    private void restoreAmapSnapshot() {
        int mode = amapBridge.getCurrentDayNightMode();
        if (mode == 0 || mode == 1) {
            signals.setDayMode(mode == 0);
        }
        int seg = amapBridge.segRemainDist();
        int route = amapBridge.routeRemainDist();
        int dist = route > 0 ? route : seg;
        if (dist > 0) {
            signals.setGuide(true, "", dist);
        }
    }

    /** 摘 amap 监听。不反向 `stopListening()`：接收器是进程级的，摘掉会让整个进程又聋了。 */
    private void detachAmap() {
        if (amapBridge != null) {
            amapBridge.unregisterGuideListener(guideListener);
            amapBridge = null;
        }
    }

    // ---------------- 歌词（与副屏歌词条同一份实现） ----------------

    private void attachLyric() {
        if (appContext == null) {
            return;
        }
        lyricSource = new ClusterLyricSource(appContext);
        lyricSource.setListener(new ClusterLyricSource.Listener() {
            @Override
            public void onLine(String text, float progress, boolean hasLyric) {
                signals.setLyric(hasLyric ? text : "", hasLyric ? progress : 0f);
                emitThrottled(ClusterSkinThrottle.Channel.LYRIC);
            }
        });
        lyricSource.start();
    }

    private void detachLyric() {
        if (lyricSource != null) {
            lyricSource.setListener(null);
            lyricSource.stop();
            lyricSource = null;
        }
    }

    // ---------------- 渲染节流与派发 ----------------

    /** 低频事件：立即渲染（导航起止、车道、日夜、挡位这类「事件」不该慢半拍）。 */
    private void emitImmediately() {
        if (!started || sink == null) {
            return;
        }
        long now = clock.nowMs();
        throttle.emitted(ClusterSkinThrottle.Channel.SPEED, now);
        throttle.emitted(ClusterSkinThrottle.Channel.LYRIC, now);
        poster.cancel();
        syncGear();
        syncCasting();
        sink.render(signals.build());
    }

    /**
     * 高频事件：按 {@link ClusterSkinThrottle#MIN_INTERVAL_MS} 节流，被丢的那一帧记账后补发。
     *
     * <p>「末帧必到」在这里落地：节流器说 DROP 时排一个「窗口到期再画一次」的延时任务，
     * 于是车速从 62 掉到 0 的那一帧不会因为落在窗口内而永远画不出来。
     */
    private void emitThrottled(ClusterSkinThrottle.Channel channel) {
        if (!started || sink == null) {
            return;
        }
        long now = clock.nowMs();
        if (throttle.admit(channel, now) == ClusterSkinThrottle.Verdict.EMIT) {
            syncGear();
            syncCasting();
            sink.render(signals.build());
            return;
        }
        if (!throttle.hasPending(channel)) {
            return;
        }
        poster.cancel();
        poster.postDelayed(flushPending, throttle.intervalMs());
    }

    /**
     * 补发被节流丢掉的那一帧。
     *
     * <p>不经过 {@link ClusterSkinThrottle#admit}：补发本身就是「窗口已到期」的结果，
     * 再裁决一次只会被同一个窗口再挡回去，那一帧就永远发不出去。
     */
    private void flushPendingNow() {
        if (!started || sink == null) {
            return;
        }
        if (!throttle.hasPending(ClusterSkinThrottle.Channel.SPEED)
                && !throttle.hasPending(ClusterSkinThrottle.Channel.LYRIC)) {
            return;
        }
        long now = clock.nowMs();
        throttle.emitted(ClusterSkinThrottle.Channel.SPEED, now);
        throttle.emitted(ClusterSkinThrottle.Channel.LYRIC, now);
        syncGear();
        syncCasting();
        sink.render(signals.build());
    }

    // ---------------- 投屏让位（纯函数可测） ----------------

    /**
     * 音乐 / 歌词是否要占中央：歌词窗在屏上，或当前真有歌词文本。
     *
     * <p>纯函数，方便单测钉住判据本身，不依赖 {@link ClusterLyricOverlay} 的静态状态。
     *
     * @param lyricShowing 副屏歌词窗此刻在不在（{@link ClusterLyricOverlay#isShowing()}）
     * @param lyricText    当前歌词行，空串表示没有歌词
     * @return true 表示右侧胎压区要让位
     */
    static boolean musicCasting(boolean lyricShowing, String lyricText) {
        return lyricShowing || (lyricText != null && !lyricText.isEmpty());
    }

    /**
     * 地图投屏时中央车整套是否隐退。
     *
     * <p>写成函数而不是内联 {@code !x}：本章定稿的口径是「地图投屏优先于一切」，
     * 将来若加第三种让位源（如倒车影像）只需改这一处，界面的调用点不动。
     *
     * @param naviCasting 地图是否在投屏
     * @return true 表示中央车（车图 + 光晕 + 柔影 + 能量波浪）不画
     */
    static boolean centerCarHidden(boolean naviCasting) {
        return naviCasting;
    }

    /** 每个上屏出口都把投屏让位两项同步一次（纯字段读取，成本极低）。 */
    private void syncCasting() {
        boolean navi = centerCarHidden(ClusterLyricOverlay.naviCasting());
        boolean music = musicCasting(ClusterLyricOverlay.isShowing(),
                signals.peekLyricText());
        signals.setNaviCasting(navi);
        signals.setMusicCasting(music);
    }

    // ---------------- 车况（胎压 / 油量 / 时间） ----------------

    /**
     * 接上胎压、油量、时间三路。
     *
     * <p>数据面收在 {@link ClusterSkinVehicleSignals}：它管监听注册与油量轮询线程的生死，
     * 本类只管「它说有变化了，就按低频事件出一帧」。Context 为 null（单测）时整块跳过，
     * 于是纯逻辑测试不必碰任何 Android 类。
     */
    private void attachVehicle() {
        if (appContext == null) {
            return;
        }
        vehicle = new ClusterSkinVehicleSignals(appContext,
                new ClusterSkinVehicleSignals.Listener() {
                    @Override
                    public void onSignalsChanged() {
                        applyVehicleReadings();
                        emitImmediately();
                    }
                }, new ClusterSkinVehicleSignals.SystemClockText(),
                new ClusterSkinVehicleSignals.HandlerMainTask(), mainLooper);
        vehicle.start();
        applyVehicleReadings();
    }

    /** 摘掉三路：停轮询线程、注销胎压订阅、清掉分钟任务，并把台账里的读数退回未知档。 */
    private void detachVehicle() {
        if (vehicle != null) {
            vehicle.stop();
            vehicle = null;
        }
        signals.setTires(null, null);
        signals.setFuelPercent(ClusterSkinState.FUEL_UNKNOWN);
        signals.setClockText("");
    }

    /** 把当前读数抄进台账（每次上屏前调，保证快照里的是最新一版）。 */
    private void applyVehicleReadings() {
        ClusterSkinVehicleSignals source = vehicle;
        if (source == null) {
            return;
        }
        signals.setTires(
                new float[]{source.tireBar(0), source.tireBar(1),
                        source.tireBar(2), source.tireBar(3)},
                new int[]{source.tireLevel(0), source.tireLevel(1),
                        source.tireLevel(2), source.tireLevel(3)});
        signals.setFuelPercent(source.fuelPercent());
        signals.setClockText(source.clockText());
    }

    // ---------------- 小工具 ----------------

    /**
     * 日夜档起手值，与 {@link #restoreAmapSnapshot()} 同一口径：
     * ①先问 amap 桥的缓存（{@link AmapBridge#getCurrentDayNightMode()}，
     * 桥未接上时跳过）；②再问调度器当前档（{@link DayNightController#currentMode()}）；
     * ③都没有按日间。
     *
     * <p><b>为何把 amap 桥排在前面</b>：{@code start()} 里它本就是第一道取数口
     * （{@link #restoreAmapSnapshot()}），先问调度器会与那一份漂——
     * 导航开了夜档而调度器还没跟上时，首帧就会画成日间。
     */
    private boolean dayNightModeOf() {
        AmapBridge bridge = amapBridge;
        if (bridge != null) {
            int mode = bridge.getCurrentDayNightMode();
            if (mode == 0 || mode == 1) {
                return mode == 0;
            }
        }
        DayNightController controller = DayNightController.peekInstance();
        if (controller != null) {
            int mode = controller.currentMode();
            if (mode == 0 || mode == 1) {
                return mode == 0;
            }
        }
        return true;
    }

    /** 主线程定时器：生产实现。 */
    private static final class MainPoster implements Poster {

        private final Handler handler = new Handler(Looper.getMainLooper());
        private Runnable pending;

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            cancel();
            pending = task;
            handler.postDelayed(task, Math.max(1L, delayMs));
        }

        @Override
        public void cancel() {
            if (pending != null) {
                handler.removeCallbacks(pending);
                pending = null;
            }
        }
    }
}
