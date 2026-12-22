package com.lykeke.launcher.hud;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.ICapabilityGate;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * HUD 连接调度（domain 层）。
 *
 * <p>职责只有三件：<b>选路</b>、<b>连接状态机</b>、<b>把字节转成消息</b>。
 * 具体走经典蓝牙 SPP 还是 BLE 由能力门决定 —— SPP 在 API 19 上全档可用，
 * BLE 要 {@link ICapabilityGate#FEATURE_HUD_BLE}（API 21+）。低版本车机自动降级到 SPP，
 * 而不是把 HUD 功能整个藏掉。
 *
 * <p>分层：本类在 domain 层，只依赖 {@link IHudController}、{@link HudChannel}、
 * {@link ICapabilityGate}，不碰任何 View、不读 SharedPreferences、不注册广播。
 * 真正碰蓝牙的是 data 层的 {@link SppHudChannel} / {@link BleHudChannel}，
 * 通过 {@link ChannelFactory} 注入，因此单测里可以换成假通道，不需要真硬件。
 *
 * <p>线程：{@link Listener} 的回调统一经 {@link MainDispatcher} 派发到主线程；
 * {@link #feedInbound} 由通道读取线程调用，必须单线程串行喂入。
 */
public final class HudController implements IHudController {

    /** 未选到任何可用通道。 */
    private static final int KIND_NONE = 0;
    /** 经典蓝牙 SPP。 */
    private static final int KIND_SPP = 1;
    /** 低功耗蓝牙 BLE。 */
    private static final int KIND_BLE = 2;

    private static final String REASON_NO_DEVICE = "未选择 HUD 设备，请先在工具箱里配对并选中";

    /** 通道构造入口，把 data 层的蓝牙实现挡在本类之外。 */
    public interface ChannelFactory {
        /** 构造 SPP 通道。 */
        HudChannel createSpp();

        /** 构造 BLE 通道。 */
        HudChannel createBle();
    }

    /** 主线程派发入口，单测里换成同步执行。 */
    public interface MainDispatcher {
        void post(Runnable r);
    }

    /**
     * 下发线程入口。
     *
     * <p>蓝牙写是阻塞调用，必须离开主线程。单测里换成同步执行，
     * 才能确定地断言「写进去了」或「错误报出来了」，而不是靠 sleep 碰运气。
     */
    public interface Worker {
        void execute(Runnable r);
    }

    private final ICapabilityGate gate;
    private final ChannelFactory factory;
    private final MainDispatcher dispatcher;
    private final String sppAddress;
    private final String bleAddress;
    /** 下发线程入口，生产用单线程池，单测用同步执行。 */
    private final Worker worker;

    private final HudInboundParser parser = new HudInboundParser();

    private volatile int state = STATE_DISCONNECTED;
    private volatile int generation;
    private volatile int kind = KIND_NONE;
    private HudChannel channel;
    private Listener listener;

    /**
     * 生产用构造：自己建蓝牙通道与主线程派发器。
     *
     * @param ctx        上下文，只用来构造 BLE 通道
     * @param gate       能力门；传 null 时只放行全档通用的 SPP
     * @param sppAddress 已配对的 HUD 地址，走 SPP
     * @param bleAddress HUD 的 BLE 地址，高档车机优先走这条
     */
    public HudController(Context ctx, ICapabilityGate gate, String sppAddress, String bleAddress) {
        this(gate, androidFactory(ctx), androidDispatcher(), newIoWorker(), sppAddress, bleAddress);
    }

    /**
     * 测试与注入用构造：通道工厂、派发器、下发线程都由调用方给，单测不需要真蓝牙。
     */
    public HudController(ICapabilityGate gate, ChannelFactory factory, MainDispatcher dispatcher,
                         Worker worker, String sppAddress, String bleAddress) {
        this.gate = gate;
        this.factory = factory;
        this.dispatcher = dispatcher;
        this.worker = worker;
        this.sppAddress = sppAddress;
        this.bleAddress = bleAddress;
    }

    // ---------------- 生命周期 ----------------

    @Override
    public synchronized void start(Listener l) {
        this.listener = l;
        if (state == STATE_CONNECTING || state == STATE_CONNECTED) {
            // 已经连上了：只换监听者，不重连，免得界面一切回来就把链路掐断
            replayState(l);
            return;
        }
        open();
    }

    @Override
    public synchronized void stop() {
        generation++;
        closeChannel();
        parser.reset();
        state = STATE_DISCONNECTED;
        kind = KIND_NONE;
        Listener l = listener;
        listener = null;
        if (l != null) {
            dispatcher.post(new StateTask(l, STATE_DISCONNECTED));
        }
    }

    @Override
    public boolean isConnected() {
        HudChannel ch = channel;
        return state == STATE_CONNECTED && ch != null && ch.state() == HudChannel.State.READY;
    }

    @Override
    public int connectionState() {
        return state;
    }

    // ---------------- 下发 ----------------

    @Override
    public void send(final byte[] frame) {
        if (frame == null || frame.length == 0) {
            notifyError("待下发的数据为空");
            return;
        }
        if (!isConnected()) {
            notifyError("HUD 未连接，无法下发");
            return;
        }
        final HudChannel ch = channel;
        final int gen = generation;
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    writeOnWorker(ch, gen, frame);
                }
            });
        } catch (RejectedExecutionException e) {
            notifyError("HUD 已停止，下发被取消");
        }
    }

    /** 蓝牙写是阻塞调用，只能在 io 线程上跑。 */
    private void writeOnWorker(HudChannel ch, int gen, byte[] frame) {
        try {
            ch.send(frame);
        } catch (Exception e) {
            if (gen == generation) {
                notifyError("HUD 下发失败：" + describe(e));
            }
        }
    }

    // ---------------- 入站 ----------------

    /**
     * 通道读取线程收到原始字节后调这里。
     *
     * <p>半帧会留在内部缓冲区等下一次，所以调用方按任意粒度切分输入都可以，
     * 但必须单线程串行调用 —— 解析器不做并发保护。
     *
     * @param data   收到的字节
     * @param offset 起始偏移
     * @param length 长度
     */
    public void feedInbound(byte[] data, int offset, int length) {
        List<HudMessage> messages = parser.feed(data, offset, length);
        for (HudMessage msg : messages) {
            notifyInbound(msg);
        }
    }

    /** 便捷重载。 */
    public void feedInbound(byte[] data) {
        if (data != null) {
            feedInbound(data, 0, data.length);
        }
    }

    /** 当前使用的通道名，给界面显示用。 */
    public String channelName() {
        if (kind == KIND_BLE) {
            return "BLE";
        }
        return kind == KIND_SPP ? "SPP" : "—";
    }

    /** 解析统计，日志与排查用。 */
    public HudInboundParser parser() {
        return parser;
    }

    // ---------------- 选路 ----------------

    /** 按能力门挑一条通道；没有可用通道时返回 KIND_NONE。 */
    private int resolveKind() {
        if (gate != null && gate.can(ICapabilityGate.FEATURE_HUD_BLE) && hasText(bleAddress)) {
            return KIND_BLE;
        }
        if (hasText(sppAddress)) {
            return KIND_SPP;
        }
        return KIND_NONE;
    }

    private void open() {
        closeChannel();
        parser.reset();
        int next = resolveKind();
        if (next == KIND_NONE) {
            fail(configReason());
            return;
        }
        HudChannel ch = next == KIND_BLE ? factory.createBle() : factory.createSpp();
        String address = next == KIND_BLE ? bleAddress : sppAddress;
        channel = ch;
        kind = next;
        int gen = ++generation;
        setState(STATE_CONNECTING);
        ch.connect(address, newChannelListener(gen));
    }

    /** 选不到通道时给用户看的原因：没配设备，还是系统版本不够。 */
    private String configReason() {
        if (!hasText(sppAddress) && !hasText(bleAddress)) {
            return REASON_NO_DEVICE;
        }
        return gate != null ? gate.reasonOf(ICapabilityGate.FEATURE_HUD_BLE) : "本机不支持 HUD 蓝牙推送";
    }

    // ---------------- 状态机 ----------------

    private HudChannel.Listener newChannelListener(final int gen) {
        return new HudChannel.Listener() {
            @Override
            public void onState(HudChannel.State s, String detail) {
                onChannelState(gen, s, detail);
            }
        };
    }

    /** 通道状态 → 控制器状态。过期回调（stop 之后才到）直接丢掉。 */
    private void onChannelState(int gen, HudChannel.State s, String detail) {
        if (gen != generation) {
            return;
        }
        switch (s) {
            case CONNECTING:
                setState(STATE_CONNECTING);
                break;
            case READY:
                setState(STATE_CONNECTED);
                break;
            case IDLE:
                setState(STATE_DISCONNECTED);
                break;
            case FAILED:
            case UNAVAILABLE:
                fail(detail);
                break;
            default:
                break;
        }
    }

    private void fail(String reason) {
        closeChannel();
        setState(STATE_ERROR);
        notifyError(reason != null ? reason : "HUD 连接失败");
    }

    private synchronized void setState(int next) {
        if (state == next) {
            return;
        }
        state = next;
        replayState(listener);
    }

    private void replayState(Listener l) {
        if (l != null) {
            dispatcher.post(new StateTask(l, state));
        }
    }

    private void notifyError(String reason) {
        Listener l = listener;
        if (l != null) {
            dispatcher.post(new ErrorTask(l, reason));
        }
    }

    private void notifyInbound(final HudMessage msg) {
        final Listener l = listener;
        if (l != null) {
            dispatcher.post(new Runnable() {
                @Override
                public void run() {
                    l.onInbound(msg);
                }
            });
        }
    }

    private void closeChannel() {
        HudChannel ch = channel;
        channel = null;
        if (ch != null) {
            ch.close();
        }
    }

    // ---------------- 工具 ----------------

    private static boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String describe(Exception e) {
        Throwable t = e.getCause() != null ? e.getCause() : e;
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    /** 生产用下发线程：单线程串行，蓝牙写的先后顺序必须跟调用顺序一致。 */
    private static Worker newIoWorker() {
        final ExecutorService pool = Executors.newSingleThreadExecutor();
        return new Worker() {
            @Override
            public void execute(Runnable r) {
                pool.execute(r);
            }
        };
    }

    private static MainDispatcher androidDispatcher() {
        final Handler handler = new Handler(Looper.getMainLooper());
        return new MainDispatcher() {
            @Override
            public void post(Runnable r) {
                handler.post(r);
            }
        };
    }

    private static ChannelFactory androidFactory(final Context ctx) {
        final Context app = ctx.getApplicationContext();
        return new ChannelFactory() {
            @Override
            public HudChannel createSpp() {
                return new SppHudChannel();
            }

            @Override
            public HudChannel createBle() {
                return new BleHudChannel(app);
            }
        };
    }

    /** 状态回调任务。抽成类而不是匿名类，是为了让 replay 与变更走同一条路径。 */
    private static final class StateTask implements Runnable {
        private final Listener target;
        private final int value;

        StateTask(Listener target, int value) {
            this.target = target;
            this.value = value;
        }

        @Override
        public void run() {
            target.onStateChanged(value);
        }
    }

    /** 错误回调任务。 */
    private static final class ErrorTask implements Runnable {
        private final Listener target;
        private final String reason;

        ErrorTask(Listener target, String reason) {
            this.target = target;
            this.reason = reason;
        }

        @Override
        public void run() {
            target.onError(reason);
        }
    }
}
