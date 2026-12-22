package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.data.EcarxHardKeyManagerSource;
import com.lykeke.launcher.data.EcarxKeyCaptureSource;
import com.lykeke.launcher.data.KeyCaptureAccessibilitySource;

/**
 * 方控码值来源选优（业务领域层）。
 *
 * <p>四条通道按优先级排队：
 * <b>HardKeyManager（ECarXCar 车控层） &gt; XUI Input（AdaptAPI 层） &gt; 无障碍后台 &gt; 前台 Dialog 键转发</b>。
 * 同一时刻<b>只启一个</b>来源——两个通道都开着会把同一个键记两遍。
 *
 * <p>为什么选优在 domain 而不是页面里：写在页面会让 UI 同时知道多个 data 实现，
 * 违反 {@code ARCHITECTURE.md} §1.2 的跨层通道约定。页面只持有本类，
 * 加减通道只需在这里改一行，页面零改动。
 *
 * <p><b>不做的事</b>：不 {@code Class.forName}、不读 {@code Settings}、不 new View。
 * 平台细节全在 data 层，本类只做「问 available、调 start、失败就换下一个」。
 *
 * <p><b>降级语义</b>：所有后台来源都不可用时 {@link #getCurrentSource()} 返回
 * {@link SourceType#FOREGROUND}，页面沿用 F13 既有的 Dialog 键转发，功能不退化。
 *
 * <p><b>线程</b>：只在主线程调用（页面 {@code onAttachedToWindow} / {@code onDetachedFromWindow}），
 * 内部不另起线程、不加锁。
 */
public final class KeyCaptureSourceRegistry {

    /**
     * ECarXCar 车控层 HardKeyManager 通道（最高优先）：
     * 通过 ServiceManager 直接获取 Binder，接管 ECARX_HARDKEY_MAP 中所有键，
     * cookie=1000（COOKIE_3rdAPP），仅次于系统 UI（0）和 HiCar（1）。
     */
    public static final int PRIORITY_HARDKEY_MGR = 40;

    /** 820A XUI AdaptAPI 通道：唯一能拿到「系统已先消费」的键与厂商自定义码的通道。 */
    public static final int PRIORITY_VENDOR = 30;

    /** 无障碍后台：全系统可见，但要用户手动授权。 */
    public static final int PRIORITY_ACCESSIBILITY = 20;

    /** 前台 Dialog 键转发：兜底，永远可用（F13 既有路径，不在本类里启停）。 */
    public static final int PRIORITY_FOREGROUND = 10;

    /** 当前生效的来源类型。{@link #FOREGROUND} 表示所有后台通道都不可用。 */
    public enum SourceType {
        HARDKEY_MANAGER,
        VENDOR,
        ACCESSIBILITY,
        FOREGROUND
    }

    /**
     * 可选扩展：来源 {@code start()} 之后是否<b>真的</b>在收码。
     *
     * <p>只有厂商通道需要：{@code requestKeysInterception} 可能返回空数组（一个键都没接管到），
     * 此时 {@code available()} 仍为 true（类与方法都在），但实际收不到键。
     * Registry 据此继续降级到下一档，而不是把「820A 厂商通道」写在状态行上骗用户。
     */
    public interface Health {
        boolean capturing();
    }

    /** 无障碍授权探测：由 data 层注入，domain 不碰 {@code Settings}。 */
    public interface GrantProbe {
        boolean granted();
    }

    private static volatile KeyCaptureSourceRegistry instance;

    /**
     * 一条候选通道：来源 + 类型 + 优先级。
     *
     * <p>优先级直接取 {@code PRIORITY_*} 常量，选优时按它从高到低遍历——
     * 改常量就改行为，不再出现「常量写 30/20/10、实际顺序另由 if 链硬编码」的两套说法。
     */
    private static final class Channel {
        /** 该通道的来源；null 表示不归本类启停的兜底档（前台）。 */
        final IKeyCaptureSource source;
        final SourceType type;
        final int priority;

        Channel(IKeyCaptureSource source, SourceType type, int priority) {
            this.source = source;
            this.type = type;
            this.priority = priority;
        }
    }

    private final Channel[] channels;
    private final GrantProbe probe;

    private IKeyCaptureSource active;
    private IKeyCaptureSource.Listener activeListener;
    private SourceType current = SourceType.FOREGROUND;

    /**
     * 生产构造：四通道按常量优先级装配。
     *
     * @param hardKeyManager ECarXCar 车控层通道；null 视为不可用
     * @param vendor         820A XUI AdaptAPI 通道；null 视为不可用
     * @param accessibility  无障碍通道；null 视为不可用
     * @param probe          授权探测；null 视为未授权
     */
    public KeyCaptureSourceRegistry(IKeyCaptureSource hardKeyManager, IKeyCaptureSource vendor,
                                    IKeyCaptureSource accessibility, GrantProbe probe) {
        this(hardKeyManager, vendor, accessibility, probe,
                PRIORITY_HARDKEY_MGR, PRIORITY_VENDOR, PRIORITY_ACCESSIBILITY);
    }

    /**
     * 优先级可注入的同构构造：<b>只给单测用</b>，用来证明顺序真的由优先级决定，
     * 而不是另一处写死的 if 链。生产构造固定传 {@code PRIORITY_*} 常量。
     */
    KeyCaptureSourceRegistry(IKeyCaptureSource hardKeyManager, IKeyCaptureSource vendor,
                             IKeyCaptureSource accessibility, GrantProbe probe,
                             int hardKeyPriority, int vendorPriority, int accessibilityPriority) {
        this.probe = probe;
        this.channels = orderedByPriority(new Channel[]{
                new Channel(hardKeyManager, SourceType.HARDKEY_MANAGER, hardKeyPriority),
                new Channel(vendor, SourceType.VENDOR, vendorPriority),
                new Channel(accessibility, SourceType.ACCESSIBILITY, accessibilityPriority),
                // 前台兜底不在本类里启停，只占最低一格，表明「一路降到底就是它」
                new Channel(null, SourceType.FOREGROUND, PRIORITY_FOREGROUND),
        });
    }

    /** 按 {@code priority} 降序排一次；候选只有三条，插入排序足够且无分配。 */
    private static Channel[] orderedByPriority(Channel[] table) {
        for (int i = 1; i < table.length; i++) {
            Channel key = table[i];
            int j = i - 1;
            while (j >= 0 && table[j].priority < key.priority) {
                table[j + 1] = table[j];
                j--;
            }
            table[j + 1] = key;
        }
        return table;
    }

    /**
     * 生产入口：进程内单例，首屏零开销（构造来源只建对象，不探测、不读系统）。
     *
     * @param context 任意 Context；null 时仍返回可用的空壳实例
     */
    public static KeyCaptureSourceRegistry getInstance(Context context) {
        KeyCaptureSourceRegistry local = instance;
        if (local != null) {
            return local;
        }
        synchronized (KeyCaptureSourceRegistry.class) {
            if (instance == null) {
                final Context app = appContext(context);
                instance = new KeyCaptureSourceRegistry(
                        new EcarxHardKeyManagerSource(app),
                        new EcarxKeyCaptureSource(app),
                        new KeyCaptureAccessibilitySource(app),
                        new GrantProbe() {
                            @Override
                            public boolean granted() {
                                return KeyCaptureAccessibilitySource.isEnabled(app);
                            }
                        });
            }
            return instance;
        }
    }

    private static Context appContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    /**
     * 选优并启动唯一来源。
     *
     * <p><b>幂等</b>：来源与 listener 都没变时直接返回，不重登记接管——厂商通道重登记会闪断。
     * <b>降级</b>：最高优先级来源启动失败（厂商接管到 0 个键）时自动试下一档，
     * 一路降到底就是前台兜底。
     *
     * @param listener 码值回调；为 null 时等价于 {@link #stop()}
     * @return 本次生效的来源类型，全部不可用时为 {@link SourceType#FOREGROUND}
     */
    public SourceType startBest(IKeyCaptureSource.Listener listener) {
        if (listener == null) {
            stop();
            return current;
        }
        if (active != null && available(active) && activeListener == listener) {
            return current;                       // 同一来源 + 同一 listener：什么都不用做
        }
        stop();
        for (int i = 0; i < channels.length; i++) {
            Channel channel = channels[i];
            if (channel.source != null && tryStart(channel.source, channel.type, listener)) {
                return current;
            }
        }
        return current;                           // 一路降到底：前台兜底，页面沿用 F13 路径
    }

    /** 停当前来源；未启动过时调用不抛，可重复调用。 */
    public void stop() {
        IKeyCaptureSource previous = active;
        active = null;
        activeListener = null;
        current = SourceType.FOREGROUND;
        if (previous != null) {
            stopQuietly(previous);
        }
    }

    /** 当前生效的来源类型，供界面显示「码值从哪来」。 */
    public SourceType getCurrentSource() {
        return current;
    }

    /** 无障碍是否已授权；未授权时页面显示「去开启」引导。 */
    public boolean accessibilityGranted() {
        if (probe == null) {
            return false;
        }
        try {
            return probe.granted();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------------- 内部 ----------------

    /**
     * 试启一个来源。
     *
     * @return true 表示这个来源真的在收码了，Registry 状态已切到它
     */
    private boolean tryStart(IKeyCaptureSource source, SourceType type,
                             IKeyCaptureSource.Listener listener) {
        if (source == null || !available(source)) {
            return false;
        }
        try {
            source.start(listener);
        } catch (RuntimeException e) {
            stopQuietly(source);
            return false;
        }
        if (!capturing(source)) {
            stopQuietly(source);          // 启动即失败（厂商一个键都没接管到）：撤掉再试下一档
            return false;
        }
        active = source;
        activeListener = listener;
        current = type;
        return true;
    }

    private static boolean available(IKeyCaptureSource source) {
        try {
            return source.available();
        } catch (RuntimeException e) {
            return false;                 // 探测异常一律当不可用，绝不把诊断页弄崩
        }
    }

    private static boolean capturing(IKeyCaptureSource source) {
        return !(source instanceof Health) || ((Health) source).capturing();
    }

    private static void stopQuietly(IKeyCaptureSource source) {
        try {
            source.stop();
        } catch (RuntimeException ignored) {
            // 撤销失败不影响选优：来源本身已不可用，下一个来源照常接管
        }
    }
}
