package com.lykeke.launcher.cluster.skin;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;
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
 *   <tr><td>挡位</td><td>{@link ParkingState#lastGear()}（原车档位广播到达时由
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
    private final ClusterSkinSignals signals = new ClusterSkinSignals();
    private final ClusterSkinThrottle throttle = new ClusterSkinThrottle();

    private ClusterLyricSource lyricSource;
    private AmapBridge amapBridge;
    private boolean started;

    /** 上一次派发出去时看到的挡位，用于判「挡位真变了才重画」。 */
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
        }, new MainPoster());
    }

    ClusterSkinDataBinder(Context context, Sink sink, Clock clock, Poster poster) {
        this.appContext = context == null ? null : context.getApplicationContext();
        this.sink = sink;
        this.clock = clock;
        this.poster = poster;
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
        attachAmap();
        attachLyric();
        pollGear();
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
        poster.cancel();
        throttle.reset();
        signals.reset();
    }

    /** 当前是否在跟随（供宿主与单测核对）。 */
    public boolean isStarted() {
        return started;
    }

    /**
     * 拉一次档位（{@link ParkingState} 是只读静态桥，没有注册回调的入口）。
     *
     * <p>由宿主在每次屏幕刷新前叫一遍；只在真的变了时才重画，所以它很便宜。
     * 没变化时返回 false，调用方什么也不做。
     *
     * @return true 表示档位变了（已写入台账，调用方自己决定要不要马上画）
     */
    public boolean pollGear() {
        if (!started) {
            return false;
        }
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
        sink.render(signals.build());
    }

    // ---------------- 小工具 ----------------

    /** 日夜档起手值：先问 amap 桥的缓存，再问调度器当前档，都没有按日间。 */
    private boolean dayNightModeOf() {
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
