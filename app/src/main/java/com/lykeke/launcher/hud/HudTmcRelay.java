package com.lykeke.launcher.hud;

import android.util.Log;

import com.lykeke.launcher.amap.IAmapBridge;

import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 路况色带下行中继：把高德 TMC 段变成 HUD 能收的 JPEG。
 *
 * <p>链路只有一段：{@link IAmapBridge.TmcListener} → {@link Tmc} 渲染 → {@link IHudController#send(byte[])}。
 * 渲染与下发都在本类自建的渲染线程上（蓝牙写由控制器自己搬进它的 io 线程），
 * 广播线程上只做几次廉价判定。
 *
 * <p><b>为什么不无脑下发</b>：HUD 是低带宽链路，SPP 每帧有效载荷约 8 字节，
 * 一条宽屏色带 JPEG 要分几十帧；高德广播却是秒级的。因此「内容没变不发」
 * 与「距上次成功下发不足 {@link #DEFAULT_MIN_INTERVAL_MS} 不发」两道闸必须有。
 *
 * <p><b>未连接不憋</b>：HUD 没连上时直接跳过并<b>不</b>记下发时间戳 ——
 * 否则连上之后同一份路况还要再等一个节流窗口才发得出去。
 *
 * {@link HudResolution} 决定，而分辨率只能从 HUD 自报的 {@link HudProtocol#TYPE_HELLO}
 * 文本里学到（{@link #learnResolution(String)}）。学到之前 {@code resolution} 为 null，
 * 渲染直接返回 null、本轮不下发 —— 不拿一个假尺寸把 HUD 上那条带子画歪。
 *
 * <p>状态只有五件：{@code lastLevels}、{@code lastSentMs}、{@code resolution}、
 * {@code attached}、线程池。不做待发队列、不做时间窗统计：路况是「当前快照」，
 * 过期的那一帧没有补发价值。
 */
public final class HudTmcRelay implements IAmapBridge.TmcListener {

    /** HUD 是低带宽链路（SPP 每帧有效载荷约 8 字节），10s 下限避免把链路塞满。 */
    public static final long DEFAULT_MIN_INTERVAL_MS = 10_000L;

    private static final String TAG = "HudTmcRelay";
    /** 从未成功下发过的哨兵值；用它而不是 0，免得开机时刻为 0 时第一帧被节流吃掉。 */
    private static final long NEVER_SENT = Long.MIN_VALUE;

    /** 时间源，单测注入假时钟。 */
    public interface Clock {
        long nowMs();
    }

    private static final Clock SYSTEM_CLOCK = new Clock() {
        @Override
        public long nowMs() {
            return System.currentTimeMillis();
        }
    };

    private final IHudController controller;
    private final IAmapBridge bridge;
    /** 配色：生产路径由装配方从 {@code Context} 解出。注入了渲染器时为 null。 */
    private final HudPalette palette;
    /** 渲染出口；非 null 时优先（单测与 debug 探针注入假实现）。 */
    private final Tmc.Renderer renderer;
    private final Executor executor;
    private final Clock clock;
    private final long minIntervalMs;
    /** 自建线程池；注入了执行器时为 null，此时生命周期由注入方管。 */
    private final ExecutorService pool;

    private boolean attached;
    /** 广播线程读、渲染线程写，因此 volatile。 */
    private volatile int[] lastLevels;
    private volatile long lastSentMs = NEVER_SENT;
    /** HUD 自报的分辨率；探测到之前为 null，此时不渲染也不下发。 */
    private volatile HudResolution resolution;

    /**
     * 生产装配：自建 {@code hud-tmc} 渲染线程 + Canvas 渲染 + 10s 节流。
     *
     * @param palette 色带配色，由装配方从 {@code Context} 解出（见 {@link HudPalette#from}）
     */
    public HudTmcRelay(IHudController controller, IAmapBridge bridge, HudPalette palette) {
        this(controller, bridge, palette, null, null, SYSTEM_CLOCK, DEFAULT_MIN_INTERVAL_MS);
    }

    /** 兼容构造：显式注入渲染器（{@link Tmc#canvasRenderer} 或假实现）。 */
    HudTmcRelay(IHudController controller, IAmapBridge bridge, Tmc.Renderer renderer,
                Executor executor, Clock clock, long minIntervalMs) {
        this(controller, bridge, null, renderer, executor, clock, minIntervalMs);
    }

    /**
     * 包级全注入构造（单测与 debug 探针用）。executor 传 null 表示自建线程池；
     * palette 与 renderer 二选一，两个都给时以 renderer 为准。
     */
    HudTmcRelay(IHudController controller, IAmapBridge bridge, HudPalette palette,
                Tmc.Renderer renderer, Executor executor, Clock clock, long minIntervalMs) {
        this.controller = controller;
        this.bridge = bridge;
        this.palette = palette;
        this.renderer = renderer;
        this.clock = clock;
        this.minIntervalMs = minIntervalMs;
        ExecutorService created = executor == null ? newPool() : null;
        this.pool = created;
        this.executor = created != null ? created : executor;
    }

    /** 幂等：重复调用不会重复注册监听。{@link #close()} 之后不可再启动（线程池已关）。 */
    public void start() {
        if (attached || bridge == null || isPoolShutdown()) {
            return;
        }
        attached = true;
        bridge.registerTmcListener(this);
        Log.i(TAG, "TMC 中继已启动，节流 " + minIntervalMs + "ms");
    }

    /** 幂等：重复调用不会重复解绑。 */
    public void stop() {
        if (!attached || bridge == null) {
            return;
        }
        attached = false;
        bridge.unregisterTmcListener(this);
        Log.i(TAG, "TMC 中继已停止");
    }

    /** 停订阅 + 关闭自建渲染线程池；幂等。 */
    public void close() {
        stop();
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    /**
     * 从 HUD 自报的上线文本里学分辨率。
     *
     * <p>只在解出一个成立的分辨率时才覆盖旧值：一次噪声回传不该把已经认对的尺寸清掉。
     * 重复学到同一个尺寸不算变化，直接返回 false。
     *
     * @param helloText {@link HudProtocol#TYPE_HELLO} 的载荷文本，可为 null
     * @return true 表示本次解出了新分辨率
     */
    public boolean learnResolution(String helloText) {
        HudResolution parsed = HudResolution.parse(helloText);
        if (parsed == null || parsed.equals(resolution)) {
            return false;
        }
        resolution = parsed;
        // 只记尺寸，不含任何可识别信息
        Log.i(TAG, "HUD 分辨率 " + parsed + "，色带 " + parsed.barWidth() + "x" + parsed.barHeight());
        return true;
    }

    /** 当前已知的 HUD 分辨率；尚未探测到时为 null。 */
    public HudResolution resolution() {
        return resolution;
    }

    @Override
    public void onTmcUpdate(int segCount, int[] levels) {
        if (!attached) {
            // 已经 stop 掉的实例可能仍被直接回调（探针 / 单测），此时一律不下发
            return;
        }
        if (Tmc.isEmpty(levels)) {
            Log.i(TAG, "TMC 段数=" + segCount + " 但等级序列为空，忽略");
            return;
        }
        final int[] normalized = Tmc.normalize(levels);
        if (Arrays.equals(normalized, lastLevels)) {
            Log.i(TAG, "TMC 内容未变，跳过");
            return;
        }
        long now = clock.nowMs();
        if (lastSentMs != NEVER_SENT && now - lastSentMs < minIntervalMs) {
            Log.i(TAG, "TMC 距上次下发 " + (now - lastSentMs) + "ms < " + minIntervalMs + "ms，跳过");
            return;
        }
        if (controller == null || !controller.isConnected()) {
            Log.i(TAG, "HUD 未连接，TMC 本轮不下发");
            return;
        }
        if (!readyToRender()) {
            // 分辨率未知：这一帧没有正确的尺寸可画，跳过且不记时间戳（学到之后立刻能发）
            Log.i(TAG, "HUD 分辨率未知，TMC 本轮不画");
            return;
        }
        final int[] payload = levels;
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    sendOnRenderThread(normalized, payload);
                }
            });
        } catch (RuntimeException e) {
            // 线程池在 close() 之后会拒绝任务；车机熄火/退桌面这种时序下不能崩
            Log.w(TAG, "TMC 渲染线程已关闭，本轮跳过");
        }
    }

    /** 渲染线程：渲染 → 下发 → 只有真发出去了才记时间戳与内容。 */
    private void sendOnRenderThread(int[] normalized, int[] payload) {
        byte[] jpeg = render(payload);
        if (jpeg == null || jpeg.length == 0) {
            Log.w(TAG, "TMC 渲染结果为空，本轮不下发");
            return;
        }
        controller.send(jpeg);
        lastSentMs = clock.nowMs();
        lastLevels = normalized;
        Log.i(TAG, "TMC 已下发 段数=" + normalized.length + " 字节=" + jpeg.length);
    }

    /**
     * 现在有没有条件画出一帧。
     *
     * <p>两种条件任一成立：注入了渲染器（单测 / 探针），或配色与分辨率都齐了。
     * 单独开这个方法是为了让「探测不到就不画」这条判断能在 JVM 上被断言 ——
     * 真正的绘制要 {@code Bitmap}，那是 android.jar 的空实现桩，单测里画不出来，
     * 只能把「该不该画」与「怎么画」分开验。
     *
     * @return true 表示 {@link #render(int[])} 会给出内容
     */
    boolean readyToRender() {
        return renderer != null || (palette != null && resolution != null);
    }

    /** 渲染一帧：注入了渲染器就用它，否则按当前分辨率自绘（分辨率未知返回 null）。 */
    private byte[] render(int[] levels) {
        if (renderer != null) {
            return renderer.render(levels);
        }
        HudResolution size = resolution;
        if (palette == null || size == null) {
            // 探测不到就不画：假尺寸只会在 HUD 上画出一条比例不对的带子
            return null;
        }
        return Tmc.buildJpeg(levels, palette, size);
    }

    /** 自建线程池是否已关闭；注入执行器时永远为 false（生命周期归注入方）。 */
    private boolean isPoolShutdown() {
        return pool != null && pool.isShutdown();
    }

    /** 自建渲染线程：与 LyricFetcher / UpdateChecker 同范式，单线程、低优先级。 */
    private static ExecutorService newPool() {
        return Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "hud-tmc");
                t.setPriority(Thread.MIN_PRIORITY + 2);
                return t;
            }
        });
    }
}
