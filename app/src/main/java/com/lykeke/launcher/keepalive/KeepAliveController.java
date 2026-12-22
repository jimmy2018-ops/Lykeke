package com.lykeke.launcher.keepalive;

import android.content.Context;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 系统保活统一编排实现（domain 层，见 {@link IKeepAliveController}）。
 *
 * <p>本类是保活的<b>唯一决策点</b>：什么时候启常驻服务、要不要进前台、什么时候挂
 * 周期自检闹钟、被划掉后怎么补偿，全在这里编排；具体怎么调 Service / AlarmManager
 * 由 {@link Platform} 出口实现。这样 domain 层不 import 任何 Service，可在 JVM 单测里跑通。
 *
 * <p><b>只用正规手段</b>：{@code START_STICKY}、前台服务、开机自启、
 * {@code onTaskRemoved} 重启、{@code AlarmManager} 周期自检。
 * 1 像素 Activity / 双进程互拉 / 无声音乐等违规手段一律不做。
 *
 * <p><b>分档</b>：是否让常驻服务进前台只问
 * {@link ICapabilityGate#FEATURE_FOREGROUND_SERVICE}（API 26+），不判 SDK_INT。
 *
 * <p><b>熄火断电</b>：开关与「上次状态」都经 {@link StorageRepository} 同步落盘；
 * 进程重启后由 {@link IntegrityGuard} 判定上次是否被杀并恢复。
 */
public final class KeepAliveController implements IKeepAliveController {

    private static final String TAG = "KeepAlive";

    /** 周期自检间隔：15 分钟。非精确闹钟随系统批量唤醒，够轻量。 */
    public static final long CHECK_INTERVAL_MILLIS = 15L * 60L * 1000L;

    /** 被划掉后重启的延迟：留 1 秒给系统完成收尾，避免刚拉起又被回收。 */
    public static final long RESTART_DELAY_MILLIS = 1000L;

    /**
     * 平台出口：把 Service 启停、AlarmManager、包管理挡在 domain 层外面。
     * 单测注入假实现即可验证全部编排分支，不需要真车机。
     */
    public interface Platform {

        /** 常驻服务当前是否在运行。 */
        boolean isResidentRunning();

        /**
         * 启动常驻服务。
         *
         * @param foreground true 表示能力门支持前台服务，进去时挂常驻通知
         */
        void startResident(boolean foreground);

        void stopResident();

        /** 调度一次性重启闹钟（{@code now + delayMillis}）。 */
        void scheduleRestart(long delayMillis);

        void cancelRestart();

        /** 调度周期性自检闹钟。 */
        void schedulePeriodicCheck(long intervalMillis);

        void cancelPeriodicCheck();

        /** 开机自启是否可用（本应用是否为默认桌面，系统开机才会自动拉起）。 */
        boolean isBootAutostartAvailable();
    }

    private static volatile KeepAliveController instance;

    private final Platform platform;
    private final KeepAliveSettings settings;
    private final IntegrityGuard guard;
    private final ICapabilityGate gate;
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    private volatile boolean running;
    private volatile boolean bootAutostartAvailable;

    /**
     * @param platform 平台出口；不允许为 null
     * @param settings 保活开关存储；为 null 时退化为纯内存
     * @param guard    完整性守卫；为 null 时退化为纯内存
     * @param gate     能力门；为 null 时取进程单例
     */
    public KeepAliveController(Platform platform, KeepAliveSettings settings,
                               IntegrityGuard guard, ICapabilityGate gate) {
        this.platform = platform;
        this.settings = settings != null ? settings : new KeepAliveSettings(null);
        this.guard = guard != null ? guard : new IntegrityGuard(null);
        this.gate = gate != null ? gate : CapabilityGate.getInstance();
    }

    /** 生产装配：存储与平台出口全部走本机默认实现。 */
    public static KeepAliveController create(Context context) {
        StorageRepository storage = context != null
                ? StorageRepository.getInstance(context) : null;
        return new KeepAliveController(new AndroidKeepAlivePlatform(context),
                new KeepAliveSettings(storage), new IntegrityGuard(storage),
                CapabilityGate.getInstance());
    }

    /** 进程内单例（与 DayNightController / TaskScheduler 同一模式）。 */
    public static KeepAliveController getInstance(Context context) {
        if (instance == null) {
            synchronized (KeepAliveController.class) {
                if (instance == null) {
                    instance = create(context);
                }
            }
        }
        return instance;
    }

    /** 已存在的单例；没有就返回 null（供 Service 广播入口使用，不主动拉起进程）。 */
    public static KeepAliveController peekInstance() {
        return instance;
    }

    // ---------------- 监听 ----------------

    /** 注册状态回调；重复注册同一实例只保留一份。 */
    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    // ---------------- 生命周期 ----------------

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        // 首次启动把默认值落盘，保证开机能读到「上次是开着还是关着」
        settings.setEnabled(isEnabled());
        IntegrityGuard.Report report = guard.restore(now());
        if (report.interrupted()) {
            AppLog.w(TAG, "上次非正常退出，已恢复关键状态，累计 " + report.restartCount() + " 次");
            notifyIntegrityRestored();
        }
        bootAutostartAvailable = platform.isBootAutostartAvailable();
        if (!isEnabled()) {
            return;
        }
        if (!InputServiceHealth.shouldKeepAlive(bootAutostartAvailable, true)) {
            // 差距表 #155：不是默认桌面时系统根本不会在开机时拉起本应用，
            // 「等系统拉我」这一套常驻编排此时只能换来一颗天天亮着、却什么也没保住的
            // 常驻通知。改成只做用户明确要的那一件——把已开的常驻补起来——
            // 不再排周期自检闹钟（没有开机自启，闹钟也是白响）。
            AppLog.w(TAG, "本应用不是默认桌面：跳过开机自启编排，仅按用户开关维持常驻");
            if (InputServiceHealth.shouldStartResident(isEnabled())) {
                ensureResident();
            }
            return;
        }
        arm();
    }

    @Override
    public synchronized void stop() {
        running = false;
        disarm();
        guard.markCleanExit(now());
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void onTaskRemoved() {
        if (!running || !isEnabled()) {
            return;
        }
        platform.scheduleRestart(RESTART_DELAY_MILLIS);
        notifyRestartScheduled();
    }

    @Override
    public synchronized void setEnabled(boolean enabled) {
        if (!settings.setEnabled(enabled)) {
            // 落盘失败就保持原状，宁可不改也不能让闪存与内存不一致
            return;
        }
        if (!running) {
            return;
        }
        if (enabled) {
            arm();
        } else {
            disarm();
        }
    }

    @Override
    public boolean isEnabled() {
        return settings.isEnabled();
    }

    // ---------------- 系统入口（供 KeepAliveReceiver 调用） ----------------

    /**
     * 自检 / 重启闹钟到点：进程若已死则整体拉起，否则把掉线的常驻服务补起来，
     * 并重排下一次自检。
     */
    public synchronized void onAlarmFired() {
        if (!isEnabled()) {
            return;
        }
        if (!running) {
            start();
            return;
        }
        guard.touch(now());
        ensureResident();
        platform.schedulePeriodicCheck(CHECK_INTERVAL_MILLIS);
    }

    /** 开机广播：按落盘开关决定是否恢复保活编排，并重排断电期间被清掉的闹钟。 */
    public void onBootCompleted() {
        if (!isEnabled()) {
            return;
        }
        start();
    }

    /** 开机自启是否可用（供界面提示用户把本应用设为默认桌面）。 */
    public boolean isBootAutostartAvailable() {
        return bootAutostartAvailable;
    }

    // ---------------- 编排细节 ----------------

    /** 挂上全部保活手段：常驻服务 + 周期自检闹钟（重启闹钟只在被划掉时临时挂）。 */
    private void arm() {
        ensureResident();
        platform.cancelRestart();
        platform.schedulePeriodicCheck(CHECK_INTERVAL_MILLIS);
    }

    /** 摘掉全部保活手段。 */
    private void disarm() {
        platform.cancelRestart();
        platform.cancelPeriodicCheck();
        platform.stopResident();
    }

    /** 常驻服务掉线就补起来；前台与否交给能力门判定。 */
    private void ensureResident() {
        if (platform.isResidentRunning()) {
            return;
        }
        platform.startResident(gate.can(ICapabilityGate.FEATURE_FOREGROUND_SERVICE));
    }

    private void notifyRestartScheduled() {
        for (Listener listener : listeners) {
            safeRestartScheduled(listener);
        }
    }

    private void notifyIntegrityRestored() {
        for (Listener listener : listeners) {
            safeIntegrityRestored(listener);
        }
    }

    /** 单个回调出异常不能拖垮编排本身。 */
    private void safeRestartScheduled(Listener listener) {
        try {
            listener.onRestartScheduled();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "保活回调异常: " + e.getClass().getSimpleName());
        }
    }

    private void safeIntegrityRestored(Listener listener) {
        try {
            listener.onIntegrityRestored();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "保活回调异常: " + e.getClass().getSimpleName());
        }
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
