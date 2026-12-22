package com.lykeke.launcher.camera360;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.storage.StorageRepository;

/**
 * 360 环视联动控制器。
 *
 * 外加一档触发延时（只作用于打开的触发，关闭立即生效）。判定收成两个纯函数
 * {@link #actionForGear} / {@link #actionForRadar}，JVM 单测可直验全真值表，
 * 不依赖任何 Android 类型。
 *
 * <p><b>既有行为不动</b>：R 档防抖默认值 {@code debounceMs = 300} 与「R 档自动开 +
 * 切出 R 档自动关」的语义一字未改——{@link #actionForGear} 对 R 档返回的仍是
 * {@link ICamera360Controller#ACTION_OPEN}，防抖管线也还是原来那一条。
 *
 * <p><b>不加第二套定时器</b>：延时复用既有 {@link DebounceScheduler}，只是投递的时长
 * 从固定的 {@code debounceMs} 换成「{@code debounceMs} 与配置延时取大」。
 *
 * 也不再「拉起失败就发广播、发完就报成功」——它调 {@link AvmEntryResolver#resolve}
 * 拿到一条确定的路径，然后只走那一条；探测侧（{@code data/KeyActionProbes}）调的是
 * <b>同一个方法</b>，所以「页面说能用」与「按下去真能用」不可能错位。
 */
public class Camera360Controller implements ICamera360Controller {

    private static final String TAG = "Camera360Controller";

    public static final String KEY_AUTO_TRIGGER = "camera360_auto_trigger_enabled";

    public static final String ACTION_OPEN_AVM = "com.ecarx.action.OPEN_AVM";
    public static final String ACTION_CLOSE_AVM = "com.ecarx.action.CLOSE_AVM";

    public static final String GEAR_R = "R";
    public static final String GEAR_D = "D";
    public static final String GEAR_P = "P";
    public static final String GEAR_N = "N";

    /**
     *
     * <p><b>主判据是协议</b>：有没有本应用以外的组件接收 {@link #ACTION_OPEN_AVM}。
     * 那一问不写死任何包名，任何厂商只要实现了这套协议就能被认出来。
     *
     * <p><b>本表降级为线索的理由</b>：有些固件不发也不接广播，只认「用启动 Intent 拉起某个包」，
     * 那时这张表就是唯一的路。但它只能是<b>附加线索</b>——包名是「猜谁会实现」，
     * 换一台车就得再加一个，永远追不上；而且写死包名的做法在真车上已经证明会漏。
     * 所以判据顺序固定为「先查协议，查不到再看本表」（见 {@link AvmEntryResolver#resolve}）。
     *
     * <p><b>不许改成模糊匹配</b>：{@code contains("avm")} 之类是另一种写死，
     * {@code com.foo.roundview} 也会命中，用户已明确否掉这条路。
     *
     * 「本机到底能不能打开环视」，判据必须与本类执行时<b>同一个来源</b>——
     * 现在两边都走 {@link AvmEntryResolver}，本表只能被它读一份。
     */
    public static final String[] AVM_PACKAGES = {
            "com.ecarx.avm",
            "com.ecarx.car.avm",
            "com.geely.avm"
    };

    public interface DebounceScheduler {
        void postDelayed(Runnable r, long delayMs);
        void cancel(Runnable r);
    }

    private static volatile Camera360Controller instance;
    private final Context context;
    private final ICamera360Settings settings;
    private DebounceScheduler scheduler;
    private long debounceMs = 300L;

    /**
     *
     * <p>做成可替换字段而不是构造参数：可用性属于<b>本机固件能力</b>，会随固件变化，
     * 构造时机（冷启动）未必是拿到信号的最佳时机。将来有实现时，
     * 调 {@link #setTurnSignalSource(TurnSignalSource)} 装上即可，
     * 界面读 {@link #turnSignalAvailable()} 自动从置灰变可配。
     */
    private volatile TurnSignalSource turnSignalSource = UnavailableTurnSignalSource.get();

    /** 最近一次上报的转向灯侧，用于「闪灯不重复拉起」。 */
    private int lastTurnSide = TurnSignalSource.SIDE_NONE;

    private String currentGear = GEAR_P;
    private String pendingGear = null;
    private Runnable pendingRunnable = null;
    private boolean autoLaunched = false;
    private boolean isCameraOpen = false;

    /**
     *
     * <p>既有 3 参构造 {@link #Camera360Controller(Context, StorageRepository, DebounceScheduler)}
     * 保持不动，两个重载最终都收敛到本构造。
     *
     * @param context  任意 Context
     * @param settings 配置源；null 时退化成「只在内存里跟随既有 KEY_AUTO_TRIGGER」
     */
    public Camera360Controller(Context context, ICamera360Settings settings) {
        this(context, settings, null);
    }

    /**
     * 既有构造（签名与语义一字不改）：存储源直接进配置源，单测用内存 SharedPreferences 走这条路。
     *
     * <p>落盘键仍是那 5 个，默认值与 {@link Camera360SettingsStore} 一致，因此
     * 「只配了 R 档开关」的老调用方行为不变。
     *
     * @param context   任意 Context
     * @param storage   数据层存储源；null 时退化成内存配置
     * @param scheduler 防抖调度器；null 时用主线程 Handler
     */
    public Camera360Controller(Context context, StorageRepository storage,
                               DebounceScheduler scheduler) {
        this(context, storage == null ? null
                : new Camera360SettingsStore(SettingsStores.adapt(storage)), scheduler);
    }

    /**
     * 两个公开构造的公共漏斗：装配 Context / 配置源 / 调度器。
     *
     * 而这条管线只在带调度器的构造里才存在。原来它是私有、只由另两个公开构造转发，
     * 单测因此只能用真主线程 Handler 等真实时间——那既慢又不稳。
     * 开放第三参不改变任何既有调用方的行为（另两个构造都转发到它，语义一字未动）。
     *
     * @param context   任意 Context；null 时不开环影
     * @param settings  配置源；null 时退化成内存配置
     * @param scheduler 防抖调度器；null 时用主线程 Handler
     */
    public Camera360Controller(Context context, ICamera360Settings settings,
                               DebounceScheduler scheduler) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.settings = settings != null ? settings : memorySettings();
        this.scheduler = scheduler != null ? scheduler : createDefaultScheduler();
    }

    public static Camera360Controller getInstance(Context context) {
        if (instance == null) {
            synchronized (Camera360Controller.class) {
                if (instance == null) {
                    instance = new Camera360Controller(context,
                            Camera360SettingsStore.create(context), null);
                }
            }
        }
        return instance;
    }

    private static ICamera360Settings memorySettings() {
        return new ICamera360Settings() {
            private Camera360Config config = new Camera360Config(true, false, false, false,
                    Camera360SettingsStore.DEFAULT_TRIGGER_DELAY_MS);

            @Override
            public Camera360Config load() {
                return config;
            }

            @Override
            public boolean save(Camera360Config config) {
                if (config == null) {
                    return false;
                }
                this.config = config;
                return true;
            }

            @Override
            public void clear() {
                config = new Camera360Config(true, false, false, false,
                        Camera360SettingsStore.DEFAULT_TRIGGER_DELAY_MS);
            }
        };
    }

    private DebounceScheduler createDefaultScheduler() {
        return new DebounceScheduler() {
            private Handler handler;

            private synchronized Handler getHandler() {
                if (handler == null) {
                    Looper looper = Looper.getMainLooper();
                    handler = looper != null ? new Handler(looper) : null;
                }
                return handler;
            }

            @Override
            public void postDelayed(Runnable r, long delayMs) {
                Handler h = getHandler();
                if (h != null) {
                    h.postDelayed(r, delayMs);
                } else {
                    r.run();
                }
            }

            @Override
            public void cancel(Runnable r) {
                Handler h = getHandler();
                if (h != null) {
                    h.removeCallbacks(r);
                }
            }
        };
    }

    public void setDebounceMs(long debounceMs) {
        this.debounceMs = debounceMs;
    }

    public String getCurrentGear() {
        return currentGear;
    }

    public boolean isCameraOpen() {
        return isCameraOpen;
    }

    // ---------------- 触发判定（纯函数，可单测） ----------------

    /**
     * 档位 + 配置 → 该动作（NONE / OPEN / CLOSE）。纯函数，可单测。
     *
     * <ul>
     *   <li>{@link #GEAR_R}：{@code autoTriggerEnabled} 为真 → OPEN（既有行为）；</li>
     *   <li>{@link #GEAR_D}：{@code openOnD} 为真 → OPEN；</li>
     *   <li>{@link #GEAR_N} / {@link #GEAR_P}：{@code closeOnNp} 为真 → CLOSE；</li>
     *   <li>其余档位、未知档位、null：NONE，不动作。</li>
     * </ul>
     *
     * @param gear   档位代码，大小写与空白都不敏感；null 返回 NONE
     * @param config 配置快照；null 返回 NONE
     * @return {@link ICamera360Controller#ACTION_NONE} / {@code ACTION_OPEN} / {@code ACTION_CLOSE}
     */
    public static int actionForGear(String gear, ICamera360Settings.Camera360Config config) {
        if (gear == null || config == null) {
            return ICamera360Controller.ACTION_NONE;
        }
        String normalized = normalizeGear(gear);
        if (GEAR_R.equals(normalized)) {
            return config.autoTriggerEnabled
                    ? ICamera360Controller.ACTION_OPEN : ICamera360Controller.ACTION_NONE;
        }
        if (GEAR_D.equals(normalized)) {
            return config.openOnD
                    ? ICamera360Controller.ACTION_OPEN : ICamera360Controller.ACTION_NONE;
        }
        if (GEAR_N.equals(normalized) || GEAR_P.equals(normalized)) {
            return config.closeOnNp
                    ? ICamera360Controller.ACTION_CLOSE : ICamera360Controller.ACTION_NONE;
        }
        return ICamera360Controller.ACTION_NONE;
    }

    /**
     * 雷达图形出现 → 该动作。纯函数，可单测。
     *
     * @param config 配置快照；null 返回 NONE
     * @return {@code ACTION_OPEN} 或 {@code ACTION_NONE}
     */
    public static int actionForRadar(ICamera360Settings.Camera360Config config) {
        if (config == null || !config.openOnRadar) {
            return ICamera360Controller.ACTION_NONE;
        }
        return ICamera360Controller.ACTION_OPEN;
    }

    /**
     *
     * <p><b>为什么「拨哪边」不影响判定</b>：环影是四路摄像头合成的一屏全景，
     * 拨左拨右要看的都是这一屏，没有「左转只开左侧摄像头」这回事。
     * 所以这里只区分「有没有打灯」，不区分左右——左右只被
     * {@link #onTurnSignalChanged(int)} 用来判断「状态有没有变化」。
     *
     * <p><b>只认 LEFT / RIGHT 两个值</b>：不写成 {@code side != SIDE_NONE}。
     * 后者会把任何来路不明的整数（-1、99、某个厂商顺手定义的「双闪」编码）
     * 都当成「灯亮着」，于是环影被一个没人认得的值反复拉起。
     * 认不出的值一律按「没打灯」——与「拿不到证据就不动作」同一条口径。
     *
     * @param side   当前转向灯侧，取值 {@link TurnSignalSource#SIDE_NONE} 等
     * @param config 配置快照；null 返回 NONE
     * @return 打灯且开关打开时为 {@code ACTION_OPEN}，否则 {@code ACTION_NONE}
     */
    public static int actionForTurnSignal(int side, ICamera360Settings.Camera360Config config) {
        if (config == null || !config.openOnTurnSignal) {
            return ICamera360Controller.ACTION_NONE;
        }
        boolean lit = side == TurnSignalSource.SIDE_LEFT || side == TurnSignalSource.SIDE_RIGHT;
        return lit ? ICamera360Controller.ACTION_OPEN : ICamera360Controller.ACTION_NONE;
    }

    /** 档位归一：去空白 + 大写；null 给空串（调用方已判过 null）。 */
    private static String normalizeGear(String gear) {
        return gear.trim().toUpperCase(java.util.Locale.US);
    }


    /**
     * 换装转向灯信号源。
     *
     * <p>传 null 视为「本机没有」——不允许出现「信号源缺位」这种第三态：
     * 缺位时界面必须能显示一句人话原因，而 null 给不出原因。
     *
     * @param source 新信号源；null 时回落到 {@link UnavailableTurnSignalSource}
     */
    public void setTurnSignalSource(TurnSignalSource source) {
        this.turnSignalSource = source != null ? source : UnavailableTurnSignalSource.get();
    }

    /** 当前装着的转向灯信号源，永不为 null（供界面读 reason / 自测用）。 */
    public TurnSignalSource turnSignalSource() {
        return turnSignalSource;
    }

    /**
     * 本机此刻能不能读转向灯。
     *
     * <p>界面据此决定「转向灯触发」那一行是可用还是置灰。信号源自己抛异常也兜住，
     * 一律按不可用——不能让一次读取失败把整页开关变成可点。
     *
     * @return true 表示可配
     */
    public boolean turnSignalAvailable() {
        try {
            return turnSignalSource.isAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 不可用原因；可用时为空串，永不为 null。 */
    public String turnSignalUnavailableReason() {
        if (turnSignalAvailable()) {
            return "";
        }
        String reason = turnSignalSource.reason();
        return reason == null ? UnavailableTurnSignalSource.REASON : reason;
    }

    /**
     * 转向灯状态变化（由装了信号源之后的轮询方 / 广播方调用）。
     *
     * <p><b>同一侧连续上报不重复拉起</b>：转向灯是闪的（约 1.5Hz），如果每闪一下都开一次环影，
     * 环影会不停被顶到前台。这里只在「灭 → 亮」或「左 ↔ 右」时才走一次防抖管线，
     * 与 {@link #onGearChanged} 的「同档位不动作」同一口径。
     *
     * <p>信号源不可用时直接返回：此时界面上那一项本来就是灰的，
     * 悄悄按用户存过的开关去开环影属于「假支持」。
     *
     * @param side {@link TurnSignalSource#SIDE_NONE} / {@code SIDE_LEFT} / {@code SIDE_RIGHT}
     */
    public synchronized void onTurnSignalChanged(final int side) {
        if (!turnSignalAvailable()) {
            return;
        }
        if (side == lastTurnSide) {
            return;
        }
        lastTurnSide = side;
        if (actionForTurnSignal(side, settings.load()) != ICamera360Controller.ACTION_OPEN) {
            return;
        }
        if (pendingRunnable != null && scheduler != null) {
            scheduler.cancel(pendingRunnable);
        }
        pendingRunnable = new Runnable() {
            @Override
            public void run() {
                pendingRunnable = null;
                launchIfAllowed();
            }
        };
        long delay = openDelayMs();
        if (delay <= 0 || scheduler == null) {
            pendingRunnable.run();
        } else {
            scheduler.postDelayed(pendingRunnable, delay);
        }
    }

    // ---------------- 信号入口 ----------------

    @Override
    public synchronized void onGearChanged(final String gear) {
        if (gear == null) {
            return;
        }
        final String normalized = normalizeGear(gear);
        if (normalized.equals(currentGear) && pendingRunnable == null) {
            return;
        }

        if (pendingRunnable != null && scheduler != null) {
            scheduler.cancel(pendingRunnable);
        }

        pendingGear = normalized;
        pendingRunnable = new Runnable() {
            @Override
            public void run() {
                applyGearChange(normalized);
            }
        };

        // 打开类触发走「防抖 + 配置延时」；关闭类立即生效（不许让关闭被拖慢）
        long delay = actionForGear(normalized, settings.load()) == ICamera360Controller.ACTION_OPEN
                ? openDelayMs() : debounceMs;
        if (delay <= 0 || scheduler == null) {
            pendingRunnable.run();
        } else {
            scheduler.postDelayed(pendingRunnable, delay);
        }
    }

    @Override
    public synchronized void onRadarAppeared() {
        if (actionForRadar(settings.load()) != ICamera360Controller.ACTION_OPEN) {
            return;
        }
        // 同一条防抖 / 延时管线：雷达图形会连续出现，不防抖会反复拉起
        if (pendingRunnable != null && scheduler != null) {
            scheduler.cancel(pendingRunnable);
        }
        pendingRunnable = new Runnable() {
            @Override
            public void run() {
                pendingRunnable = null;
                launchIfAllowed();
            }
        };
        long delay = openDelayMs();
        if (delay <= 0 || scheduler == null) {
            pendingRunnable.run();
        } else {
            scheduler.postDelayed(pendingRunnable, delay);
        }
    }

    /** 打开类触发的实际延时：既有防抖与用户配的延时取大，老的 300ms 防抖语义不丢。 */
    private long openDelayMs() {
        return Math.max(debounceMs, settings.load().triggerDelayMs);
    }

    private synchronized void applyGearChange(String targetGear) {
        pendingRunnable = null;
        pendingGear = null;
        String prevGear = currentGear;
        currentGear = targetGear;

        int action = actionForGear(targetGear, settings.load());
        if (action == ICamera360Controller.ACTION_OPEN) {
            launchIfAllowed();
            return;
        }
        if (action == ICamera360Controller.ACTION_CLOSE) {
            closeAvmCamera(context);
            autoLaunched = false;
            return;
        }
        // 既有的「切出 R 档自动关」保持原样：只在刚从 R 挡出来且是本控制器拉起的才关
        if (GEAR_R.equals(prevGear) && autoLaunched) {
            closeAvmCamera(context);
            autoLaunched = false;
        }
    }

    /** 拉起环影并记住「是我们拉起的」，供切出 R 档时对账。 */
    private void launchIfAllowed() {
        if (launchAvmCamera(context)) {
            autoLaunched = true;
        }
    }

    @Override
    public boolean launchAvmCamera(Context targetContext) {
        Context ctx = targetContext != null ? targetContext : this.context;
        if (ctx == null) {
            return false;
        }
        return openVia(ctx, AvmEntryResolver.resolveFor(ctx));
    }

    /**
     * 按判据给出的那一条路去执行。
     *
     * <ul>
     *   <li>{@link AvmEntry#KIND_LAUNCH}：{@code startActivity} 成功才 true，抛异常就是失败。
     *       <b>不再</b>退回「反正还能发广播」，那样会把「界面没拉起来」写成成功；</li>
     *   <li>{@link AvmEntry#KIND_BROADCAST}：判据已经确认有<b>外部</b>接收方，
     *       广播发出去才算做了事；没有外部接收方根本走不到这个分支（判据返回 NONE）；</li>
     *   <li>{@link AvmEntry#KIND_NONE}：一条路都走不通，返回 false 并记一条脱敏日志。
     *       <b>绝不允许</b>「试过了就算成功」。</li>
     * </ul>
     */
    private boolean openVia(Context ctx, AvmEntry entry) {
        if (entry.kind() == AvmEntry.KIND_LAUNCH) {
            return startLaunched(ctx, entry);
        }
        if (entry.kind() == AvmEntry.KIND_BROADCAST) {
            return sendOpenBroadcast(ctx);
        }
        AppLog.w(TAG, "360 环视打不开: 无外部接收方且候选包均无启动入口 action="
                + ACTION_OPEN_AVM);
        return false;
    }

    /** 走线索层：直接拉起候选包的主界面。失败就是失败，不退回广播。 */
    private boolean startLaunched(Context ctx, AvmEntry entry) {
        Intent intent = entry.launchIntent();
        if (intent == null) {
            return false;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(intent);
            isCameraOpen = true;
            return true;
        } catch (Exception e) {
            AppLog.w(TAG, "360 环视启动 Intent 被拒: pkg=" + entry.packageName());
            return false;
        }
    }

    /** 走协议层：判据已确认有外部接收方，发出去即是做了一件事。 */
    private boolean sendOpenBroadcast(Context ctx) {
        try {
            ctx.sendBroadcast(new Intent(ACTION_OPEN_AVM));
            isCameraOpen = true;
            return true;
        } catch (Exception e) {
            AppLog.w(TAG, "360 环视 OPEN_AVM 广播发送失败 action=" + ACTION_OPEN_AVM);
            return false;
        }
    }

    /**
     * 关闭环影：先发 {@code CLOSE_AVM} 广播，再退回桌面。
     *
     * 与 {@code launchAvmCamera} 的「无条件 return true」是同一类错误（返回成功不等于做成了事）。
     * 现在没有 Context 就发不出广播、起不了桌面，只能返回 false。
     *
     * <p><b>为什么要发 CLOSE_AVM 广播</b>：它没有接收方也不影响结果——真正的「关掉」
     * 是最后那一步 {@code startActivity(HOME)}，那才是每条 {@code return true} 对应的动作。
     * 广播是「顺带通知厂商应用」的尽力而为，所以它的失败被吞掉而不是让整个关闭失败。
     *
     * @param targetContext 上下文；null 时回落到构造时那份
     * @return 是否真的把桌面起了起来
     */
    @Override
    public boolean closeAvmCamera(Context targetContext) {
        Context ctx = targetContext != null ? targetContext : this.context;
        isCameraOpen = false;
        if (ctx == null) {
            return false;
        }
        try {
            Intent brIntent = new Intent(ACTION_CLOSE_AVM);
            ctx.sendBroadcast(brIntent);
        } catch (Exception ignored) {
            // 尽力而为：没有厂商应用接这条广播是正常情况，不影响下面的回桌面
        }
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(home);
            return true;
        } catch (Exception e) {
            AppLog.w(TAG, "关闭环影回桌面失败: 没有可用的 HOME 应用");
            return false;
        }
    }

    @Override
    public boolean isAutoTriggerEnabled() {
        return settings.load().autoTriggerEnabled;
    }

    @Override
    public void setAutoTriggerEnabled(boolean enabled) {
        ICamera360Settings.Camera360Config now = settings.load();
        settings.save(new ICamera360Settings.Camera360Config(enabled, now.openOnD,
                now.closeOnNp, now.openOnRadar, now.triggerDelayMs, now.openOnTurnSignal));
    }
}
