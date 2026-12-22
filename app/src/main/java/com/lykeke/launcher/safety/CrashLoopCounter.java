package com.lykeke.launcher.safety;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * 连续崩溃计数（safety 层，纯逻辑 + 一个落盘键）。
 *
 * <p><b>要抓的是什么</b>：不是「崩过一次」，而是<b>撞上死循环</b>——起来就崩、被拉起、
 * 又崩。这种时候每次重启都更糟（日志刷屏、服务反复拉起），唯一有用的动作是先停下来
 * 看看现场，等车主自己按一下「继续启动」。
 *
 * <p><b>判据</b>：同一进程启动后 {@value #BOOT_WINDOW_MS} 毫秒内再崩一次算「一起崩」；
 * 连续 {@value #MAX_STREAK} 次进安全模式。
 * <ul>
 *   <li>相隔超过窗口的两次崩溃<b>不算</b>连续——车主开了半小时才崩一次，那是偶发，
 *       不是死循环，不能把人家锁进安全模式；</li>
 *   <li>稳定运行超过 {@value #STABLE_MS} 毫秒就把计数清零——已经证明这次启动是好的，
 *       留着旧账只会在下次偶发崩溃时提前触发安全模式。</li>
 * </ul>
 *
 * <p><b>扛断电</b>：计数与「本次进程启动时刻」都走 {@link StorageRepository} 的同步
 * {@code commit()}。熄火即断电的车机上 {@code apply()} 会丢最后几次写，而崩溃计数恰好是
 * 「最后一次写」最要紧的那类数据。
 *
 * <p><b>不碰既有实现</b>：{@code log/CrashHandler} 继续只做「落盘 + 交还原处理器」；
 * 本类只回答「该不该进安全模式、进去之后怎么出来」，两者由
 * {@link SafeModeGate} 串起来，互不知道对方内部。
 */
public final class CrashLoopCounter {

    /** 落盘键：当前连续次数。 */
    public static final String KEY_STREAK = "safety_crash_streak";

    /** 落盘键：最近一次崩溃的时刻（毫秒）。 */
    public static final String KEY_LAST_CRASH_AT = "safety_last_crash_at";

    /** 落盘键：本次进程启动的时刻（毫秒）。 */
    public static final String KEY_BOOT_AT = "safety_boot_at";

    /** 落盘键：安全模式标志。 */
    public static final String KEY_SAFE_MODE = "safety_safe_mode";

    /** 启动后多少毫秒内再崩算「一起崩」：30 秒。 */
    public static final long BOOT_WINDOW_MS = 30L * 1000L;

    /** 连续几次进安全模式。 */
    public static final int MAX_STREAK = 2;

    /** 稳定运行多久算这次启动没问题：5 分钟。 */
    public static final long STABLE_MS = 5L * 60L * 1000L;

    private final StorageRepository storage;

    /**
     * 本次进程是否已经记过启动时刻（<b>不落盘</b>）。
     *
     * <p>为什么必须有这个内存标志：{@code KEY_BOOT_AT} 是上一轮才写下的盘值，
     * 崩溃后进程重启，那条旧值仍然在盘上，此时若「盘上已有就不覆盖」，
     * 启动时刻会一直停在<b>这台车第一次装本应用的时刻</b>，
     * {@link #BOOT_WINDOW_MS} 就再也不会命中，安全模式永远进不去。
     * 启动时刻的语义是「本次进程启动」，所以每个进程只写一次、且必须覆盖上一进程的值。
     */
    private volatile boolean bootMarked;

    /**
     * @param storage 落盘通道；null 时一切读退化成空、写退化成空操作（单测与降级用）
     */
    public CrashLoopCounter(StorageRepository storage) {
        this.storage = storage;
    }

    /** 当前连续次数。 */
    public int streak() {
        return storage == null ? 0 : Math.max(0, storage.getInt(KEY_STREAK, 0));
    }

    /** 最近一次崩溃时刻；没崩过返回 0。 */
    public long lastCrashAt() {
        return storage == null ? 0L : storage.getLong(KEY_LAST_CRASH_AT, 0L);
    }

    /**
     * 记一次崩溃。
     *
     * <p>判据用「距本次启动多久」而不是「距上次崩溃多久」：后者会把
     * 「熄火前崩一次、下次上车又崩一次」也算成连续，而那其实是两次独立启动。
     *
     * @param nowMs 当前时刻
     * @return 记完之后的连续次数
     */
    public int recordCrash(long nowMs) {
        if (storage == null) {
            return 0;
        }
        long bootAt = storage.getLong(KEY_BOOT_AT, 0L);
        boolean insideWindow = bootAt > 0L && nowMs - bootAt >= 0L
                && nowMs - bootAt <= BOOT_WINDOW_MS;
        int next = insideWindow ? streak() + 1 : 1;
        storage.putInt(KEY_STREAK, next);
        storage.putLong(KEY_LAST_CRASH_AT, nowMs);
        return next;
    }

    /**
     * 标记「本次进程刚刚启动」。
     *
     * <p>判据是「距<b>本次进程</b>启动多久」，所以每个进程只写一次、且<b>必须覆盖</b>
     * 上一进程留下的旧值。已经在本进程里写过就不重复写：{@code LauncherActivity}
     * 每次回前台都会走一遍，若每次都刷新时刻，{@link #BOOT_WINDOW_MS} 就成了
     * 「距上次回前台 30 秒」，判据被悄悄放宽。
     *
     * @param nowMs 当前时刻
     */
    public void markBoot(long nowMs) {
        if (storage == null || bootMarked) {
            return;
        }
        bootMarked = true;
        storage.putLong(KEY_BOOT_AT, nowMs);
    }

    /** 本次进程启动时刻；未标记返回 0。 */
    public long bootAt() {
        return storage == null ? 0L : storage.getLong(KEY_BOOT_AT, 0L);
    }

    /**
     * 稳定运行到这个时刻，该不该把计数清零。
     *
     * @param nowMs 当前时刻
     * @return true 表示本次启动已过稳定阈值
     */
    public boolean isStable(long nowMs) {
        long bootAt = bootAt();
        return bootAt > 0L && nowMs - bootAt >= STABLE_MS;
    }

    /**
     * 稳定运行超过阈值就把计数清零（并把启动时刻重置，下一段稳定期从零开始算）。
     *
     * @param nowMs 当前时刻
     * @return true 表示这次真的清了
     */
    public boolean clearIfStable(long nowMs) {
        if (storage == null || !isStable(nowMs)) {
            return false;
        }
        reset(nowMs);
        return true;
    }

    /** 无条件清零（车主手动「继续启动」走这里）。 */
    public void reset(long nowMs) {
        if (storage == null) {
            return;
        }
        storage.putInt(KEY_STREAK, 0);
        storage.putLong(KEY_LAST_CRASH_AT, 0L);
        storage.putLong(KEY_BOOT_AT, nowMs);
        storage.putBoolean(KEY_SAFE_MODE, false);
    }

    /** 安全模式是否已进入（落盘值）。 */
    public boolean isSafeMode() {
        return storage != null && storage.getBoolean(KEY_SAFE_MODE, false);
    }

    /** 写安全模式标志；返回后立刻断电也仍然有效。 */
    public boolean setSafeMode(boolean safe) {
        return storage != null && storage.putBoolean(KEY_SAFE_MODE, safe);
    }
}
