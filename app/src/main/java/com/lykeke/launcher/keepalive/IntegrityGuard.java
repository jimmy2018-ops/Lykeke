package com.lykeke.launcher.keepalive;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.HashMap;
import java.util.Map;

/**
 * 完整性守卫（domain 层）：进程被系统杀掉后，靠落盘的「在途标记」判断
 * 上一次不是正常退出，恢复关键状态并计数，避免下次启动落到黑屏空态。
 *
 * <p><b>原理</b>：正常退出会走 {@link #markCleanExit(long)} 把在途标记置 false；
 * 被 kill / 熄火断电时来不及执行，在途标记仍是 true。下次进程启动调
 * {@link #restore(long)}，读到 true 即判定「上次非正常结束」——这就是要恢复的现场。
 *
 * <p><b>恢复什么</b>：本类只负责判定与刷新落盘状态（在途标记、最近存活时刻、
 * 累计非正常重启次数）。真正的「重新挂上保活手段」由
 * {@link KeepAliveController#start()} 在收到恢复结果后完成，
 * 避免把编排逻辑塞进守卫里。
 *
 * <p>只碰 {@link StorageRepository}（{@code commit()} 同步落盘），
 * 不碰 View / Widget，也不判 {@code android.os.Build}。
 * 没有存储源时退化为纯内存，读写不抛异常。
 */
public final class IntegrityGuard {

    /** 落盘 key：在途标记（true = 进程正在运行且尚未正常退出）。 */
    public static final String KEY_IN_FLIGHT = "keepalive_in_flight";

    /** 落盘 key：累计非正常重启次数。 */
    public static final String KEY_RESTART_COUNT = "keepalive_restart_count";

    /** 落盘 key：最近一次存活时刻（墙钟毫秒）。 */
    public static final String KEY_LAST_SEEN = "keepalive_last_seen";

    /** 恢复结果快照，构造后不可变。 */
    public static final class Report {

        private final boolean interrupted;
        private final int restartCount;
        private final long lastSeenBeforeRestart;

        Report(boolean interrupted, int restartCount, long lastSeenBeforeRestart) {
            this.interrupted = interrupted;
            this.restartCount = restartCount;
            this.lastSeenBeforeRestart = lastSeenBeforeRestart;
        }

        /** 上次进程是否非正常结束（被系统杀掉 / 断电）。 */
        public boolean interrupted() {
            return interrupted;
        }

        /** 含本次在内的累计非正常重启次数。 */
        public int restartCount() {
            return restartCount;
        }

        /** 上次被杀之前最后一次记录到的存活时刻；从未记录过为 0。 */
        public long lastSeenBeforeRestart() {
            return lastSeenBeforeRestart;
        }
    }

    private final StorageRepository storage;
    private final Map<String, Object> memory = new HashMap<String, Object>();

    /**
     * @param storage 存储源；为 null 时退化为纯内存（不落盘，用于单测与演示态）
     */
    public IntegrityGuard(StorageRepository storage) {
        this.storage = storage;
    }

    /**
     * 进程启动时调用：读上次在途标记 → 判定是否非正常结束 → 累计计数 →
     * 重新置位在途标记并刷新存活时刻。
     *
     * @param nowMillis 当前墙钟毫秒
     * @return 本次恢复结果快照，永不为 null
     */
    public Report restore(long nowMillis) {
        boolean interrupted = readBoolean(KEY_IN_FLIGHT, false);
        long lastSeen = readLong(KEY_LAST_SEEN, 0L);
        int count = readInt(KEY_RESTART_COUNT, 0);
        if (interrupted) {
            count++;
            writeInt(KEY_RESTART_COUNT, count);
        }
        writeBoolean(KEY_IN_FLIGHT, true);
        writeLong(KEY_LAST_SEEN, nowMillis);
        return new Report(interrupted, count, lastSeen);
    }

    /**
     * 只读检查，不改任何落盘状态（供界面展示「上次是否异常退出」）。
     */
    public Report inspect() {
        return new Report(readBoolean(KEY_IN_FLIGHT, false),
                readInt(KEY_RESTART_COUNT, 0), readLong(KEY_LAST_SEEN, 0L));
    }

    /** 心跳：把最近存活时刻刷到闪存，供下次判定给出「上次活到什么时候」。 */
    public void touch(long nowMillis) {
        writeLong(KEY_LAST_SEEN, nowMillis);
    }

    /**
     * 正常退出：清在途标记，下次启动不会被误判为「上次被杀」。
     *
     * @param nowMillis 当前墙钟毫秒
     */
    public void markCleanExit(long nowMillis) {
        writeBoolean(KEY_IN_FLIGHT, false);
        writeLong(KEY_LAST_SEEN, nowMillis);
    }

    /** 累计非正常重启次数（只读）。 */
    public int restartCount() {
        return readInt(KEY_RESTART_COUNT, 0);
    }

    // ---------------- 读写（唯一碰存储的地方） ----------------

    private boolean readBoolean(String key, boolean defValue) {
        if (storage == null) {
            Object value = memory.get(key);
            return value instanceof Boolean ? ((Boolean) value).booleanValue() : defValue;
        }
        return storage.getBoolean(key, defValue);
    }

    private int readInt(String key, int defValue) {
        if (storage == null) {
            Object value = memory.get(key);
            return value instanceof Integer ? ((Integer) value).intValue() : defValue;
        }
        return storage.getInt(key, defValue);
    }

    private long readLong(String key, long defValue) {
        if (storage == null) {
            Object value = memory.get(key);
            return value instanceof Long ? ((Long) value).longValue() : defValue;
        }
        return storage.getLong(key, defValue);
    }

    private void writeBoolean(String key, boolean value) {
        if (storage == null) {
            memory.put(key, Boolean.valueOf(value));
            return;
        }
        storage.putBoolean(key, value);
    }

    private void writeInt(String key, int value) {
        if (storage == null) {
            memory.put(key, Integer.valueOf(value));
            return;
        }
        storage.putInt(key, value);
    }

    private void writeLong(String key, long value) {
        if (storage == null) {
            memory.put(key, Long.valueOf(value));
            return;
        }
        storage.putLong(key, value);
    }
}
