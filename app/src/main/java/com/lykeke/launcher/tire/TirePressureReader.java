package com.lykeke.launcher.tire;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 胎压读数编排（domain 层）：连接 → AT 初始化 → 读胎压 PID → 解析 → 更新状态机。
 *
 * <p>流程（对应验收标准的「功能」与「降级」两条）：
 * <pre>
 * 能力门放行 + 配过地址
 *   → ObdConnection.open(地址)
 *   → ATZ / ATE0 / ATSP0
 *   → 探针 01 05（确认适配器能跟车说话）
 *   → 循环读 02 22 / 02 23 / 02 24 / 02 25 → 解析 → TireModel.applyReadings
 * </pre>
 *
 * <p>任一步失败都不抛异常、不卡界面，一律走 {@link #degrade(String)}：
 * 状态落到 {@link #STATE_DEMO}，模型清空成「四轮离线」，界面照常渲染。
 * 连上之后如果连续 {@link #MAX_MISSED_CYCLES} 轮读不到数（本车不支持模式 22、
 * 或 PID 数值越界），同样降级演示态，并给出可读原因（{@link #reason()}）。
 *
 * <p>能力分档不走 {@code Build.VERSION.SDK_INT}：蓝牙 SPP 是 API 19 基线能力，
 * 由 {@link ICapabilityGate#FEATURE_BASE} 判定；运行时权限（API 23+）缺失时由
 * {@link ObdConnection} 把 SecurityException 翻成原因文案，本类只负责展示。
 * 需要现场申请权限时由 UI 走 {@link ICapabilityGate#FEATURE_RUNTIME_PERM} 的既有通道。
 *
 * <p>线程：{@link #start()} 把整段会话丢给 {@link Worker}（生产是单线程），
 * 会话内所有阻塞调用都在该线程；因此 {@link TireModel} 的监听回调也在该线程触发，
 * UI 接入方（{@code desktop/TireHost}）负责切主线程。{@link #stop()} 可在任意线程调用，
 * 它会关掉链路把阻塞中的读打断。
 */
public final class TirePressureReader {

    private static final String TAG = "TirePressureReader";

    /** 空闲（未启动或已停止）。 */
    public static final int STATE_IDLE = 0;
    /** 正在连接适配器。 */
    public static final int STATE_CONNECTING = 1;
    /** 已连上并在按周期读数。 */
    public static final int STATE_READING = 2;
    /** 降级演示态：无读数、四轮离线，界面照常渲染。未预期异常也落这里（原因见 {@link #reason()}）。 */
    public static final int STATE_DEMO = 3;

    /** 连接超时。ELM327 上电后一般几秒内可连，超过这个数就认为没戏。 */
    public static final long CONNECT_TIMEOUT_MS = 15_000L;

    /** 单条命令的读超时。 */
    public static final long COMMAND_TIMEOUT_MS = 2_000L;

    /** 默认轮询间隔：胎压变化慢，没必要高频读，省 CPU 也省车上的总线带宽。 */
    public static final long DEFAULT_POLL_INTERVAL_MS = 5_000L;

    /** 连续多少轮读不到数就降级演示态。 */
    public static final int MAX_MISSED_CYCLES = 3;

    public static final String REASON_NO_CAPABILITY = "本车机没有可用的蓝牙能力，无法连接 OBD";
    public static final String REASON_NO_ADDRESS = "未配置 OBD 蓝牙地址，请先配对适配器";
    public static final String REASON_CONNECT_FAILED = "OBD 适配器连接失败，请确认已配对且已通电";
    public static final String REASON_INIT_FAILED = "OBD 适配器初始化失败（AT 命令无响应）";
    public static final String REASON_NO_ADAPTER = "OBD 适配器无响应，请检查点火开关与适配器连接";
    public static final String REASON_NO_TPMS = "本车未开放胎压 PID（模式 22），已按离线显示";
    public static final String REASON_OUT_OF_RANGE = "胎压 PID 有响应但数值超出合理区间，已按离线显示";
    public static final String REASON_INTERNAL = "胎压轮询异常终止，已按离线显示";

    /** 会话执行入口。生产用单线程，单测用同步执行，避免靠 sleep 碰运气。 */
    public interface Worker {
        void execute(Runnable r);
    }

    /** 轮询间隔等待。单测注入假实现即可精确控制会话推进。 */
    public interface Clock {
        void sleep(long ms) throws InterruptedException;
    }

    private final ICapabilityGate gate;
    private final ObdLink link;
    private final Worker worker;
    private final Clock clock;
    private final TireModel model;
    private final String address;
    private final long pollIntervalMs;

    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile int state = STATE_IDLE;
    private volatile String reason;

    /**
     * 测试与注入用构造：链路、线程入口、时钟全部由调用方给，单测不碰真蓝牙。
     *
     * @param gate          能力门；null 视为不可用（宁可降级也不误连）
     * @param link          OBD 链路，见 {@link ObdLink}
     * @param worker        会话线程入口
     * @param clock         间隔等待
     * @param model         胎压状态机
     * @param address       OBD 蓝牙地址
     * @param pollIntervalMs 轮询间隔，&lt;= 0 时取 {@link #DEFAULT_POLL_INTERVAL_MS}
     */
    public TirePressureReader(ICapabilityGate gate, ObdLink link, Worker worker,
                              Clock clock, TireModel model, String address, long pollIntervalMs) {
        this.gate = gate;
        this.link = link;
        this.worker = worker;
        this.clock = clock;
        this.model = model;
        this.address = address;
        this.pollIntervalMs = pollIntervalMs > 0 ? pollIntervalMs : DEFAULT_POLL_INTERVAL_MS;
    }

    /** 生产装配：地址与阈值来自落盘配置，链路是本机蓝牙 SPP。 */
    public static TirePressureReader create(TireModel model, String address) {
        return new TirePressureReader(CapabilityGate.getInstance(), new ObdConnection(),
                newSessionThread(), newSleepClock(), model, address, DEFAULT_POLL_INTERVAL_MS);
    }

    // ---------------- 生命周期 ----------------

    /** 启动会话；已在跑则什么都不做。必须在用户主动查看胎压时才调，别放进启动路径。 */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        reason = null;
        state = STATE_CONNECTING;
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    session();
                }
            });
        } catch (RuntimeException e) {
            running.set(false);
            degrade(REASON_INTERNAL);
        }
    }

    /** 停止会话并关闭链路；可重复调用，可在任意线程调用。 */
    public void stop() {
        running.set(false);
        link.close();
        model.setConnected(false);
        if (state != STATE_DEMO) {
            state = STATE_IDLE;
        }
    }

    /** 当前状态，取值见 {@code STATE_*}。 */
    public int state() {
        return state;
    }

    /** 当前是否在跑（含正在读数）。 */
    public boolean isRunning() {
        return running.get();
    }

    /** 降级原因（可读文案）；正常读数时为 null。 */
    public String reason() {
        return reason;
    }

    // ---------------- 会话 ----------------

    private void session() {
        try {
            if (!prepare()) {
                return;
            }
            pollLoop();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "胎压轮询异常终止", e);
            degrade(REASON_INTERNAL);
        } finally {
            finishSession();
        }
    }

    /** 连接并初始化；返回 false 表示已降级，原因见 {@link #reason()}。 */
    private boolean prepare() {
        if (gate == null || !gate.can(ICapabilityGate.FEATURE_BASE)) {
            degrade(REASON_NO_CAPABILITY);
            return false;
        }
        if (address == null || address.trim().isEmpty()) {
            degrade(REASON_NO_ADDRESS);
            return false;
        }
        if (!link.open(address, CONNECT_TIMEOUT_MS)) {
            degrade(reasonOr(link.lastError(), REASON_CONNECT_FAILED));
            return false;
        }
        if (!initAdapter() || !probeLink()) {
            return false;
        }
        model.setConnected(true);
        state = STATE_READING;
        return true;
    }

    /** ATZ / ATE0 / ATSP0。ATZ 没回话就说明适配器根本没搭理我们。 */
    private boolean initAdapter() {
        String[] commands = ObdCommand.initSequence();
        for (int i = 0; i < commands.length; i++) {
            String response = link.request(commands[i], COMMAND_TIMEOUT_MS);
            if (!running.get()) {
                return false;
            }
            if (i == 0 && !ObdCommand.isAlive(response)) {
                degrade(REASON_INIT_FAILED);
                return false;
            }
        }
        return true;
    }

    /** 探针 01 05：确认适配器能跟车说话（本工程不显示冷却液温度等基础 PID 的值）。 */
    private boolean probeLink() {
        String response = link.request(ObdCommand.PID_LINK_PROBE, COMMAND_TIMEOUT_MS);
        if (!running.get()) {
            return false;
        }
        if (ObdCommand.isAlive(response)) {
            return true;
        }
        degrade(REASON_NO_ADAPTER);
        return false;
    }

    /** 按周期读四轮；连续读不到就降级。 */
    private void pollLoop() {
        int missed = 0;
        while (running.get()) {
            Cycle cycle = readWheels();
            if (!running.get()) {
                return;
            }
            if (hasAnyReading(cycle.readings)) {
                missed = 0;
                publish(cycle.readings);
            } else {
                missed++;
                if (missed >= MAX_MISSED_CYCLES) {
                    degrade(cycle.anyReply ? REASON_OUT_OF_RANGE : REASON_NO_TPMS);
                    return;
                }
            }
            if (!waitNext()) {
                return;
            }
        }
    }

    /** 顺序读四个轮位的胎压 PID。 */
    private Cycle readWheels() {
        String[] pids = ObdCommand.tirePids();
        float[] readings = new float[TireModel.WHEEL_COUNT];
        boolean anyReply = false;
        for (int i = 0; i < readings.length; i++) {
            String response = link.request(pids[i], COMMAND_TIMEOUT_MS);
            Float bar = running.get() ? ObdCommand.parseTirePressureBar(response, pids[i]) : null;
            readings[i] = bar == null ? Float.NaN : bar.floatValue();
            anyReply = anyReply || ObdCommand.matchesPid(response, pids[i]);
        }
        return new Cycle(readings, anyReply);
    }

    private void publish(float[] readings) {
        model.applyReadings(readings, System.currentTimeMillis());
    }

    /** 收尾：无论正常停止还是降级，都要把线程标志与链路归零，不留悬挂连接。 */
    private void finishSession() {
        running.set(false);
        link.close();
        model.setConnected(false);
        if (state == STATE_CONNECTING || state == STATE_READING) {
            state = STATE_IDLE;
        }
    }

    /** 降级演示态：清读数、全离线、记原因，不抛异常。 */
    private void degrade(String why) {
        reason = why;
        state = STATE_DEMO;
        model.enterDemoState();
    }

    /** 等下一轮；返回 false 表示会话已被要求停止。 */
    private boolean waitNext() {
        try {
            clock.sleep(pollIntervalMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running.set(false);
        }
        return running.get();
    }

    private static boolean hasAnyReading(float[] readings) {
        for (int i = 0; i < readings.length; i++) {
            if (!Float.isNaN(readings[i])) {
                return true;
            }
        }
        return false;
    }

    private static String reasonOr(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private static Worker newSessionThread() {
        return new Worker() {
            @Override
            public void execute(Runnable r) {
                Thread t = new Thread(r, "obd-tire-session");
                t.setDaemon(true);
                t.start();
            }
        };
    }

    private static Clock newSleepClock() {
        return new Clock() {
            @Override
            public void sleep(long ms) throws InterruptedException {
                Thread.sleep(ms);
            }
        };
    }

    /** 一轮四轮读数 + 「车到底认不认这些 PID」的标志，用来区分两种降级原因。 */
    private static final class Cycle {
        private final float[] readings;
        private final boolean anyReply;

        Cycle(float[] readings, boolean anyReply) {
            this.readings = readings;
            this.anyReply = anyReply;
        }
    }
}
