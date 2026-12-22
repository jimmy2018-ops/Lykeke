package com.lykeke.launcher.domain;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>方案 A 的核心取舍</b>：不读系统最近任务，也就<b>不申请任何权限</b>——
 * 只记「从本桌面打开过的应用」。代价是列表里不会出现用户从别处打开的应用，
 * 换来的是全版本可用、不需要车主去系统设置里授权。全仓不出现系统最近任务的
 * 那两个 API 名（连注释里也不写，好让「零命中」这条约束能被一条 grep 直接验），
 * 这条靠 {@code RecentAppHistoryTest} 锁住。
 *
 * <p><b>落盘格式是契约</b>：{@code 包名=毫秒时间戳}，多条以 {@code \n} 分隔，新在前。
 * 包名含 {@code =} / 换行、或时间戳不是数字的条目一律丢弃；坏行跳过，一条脏数据
 * 不许毁掉整张表。写入与恢复走同一套清洗，脏数据进不了表。
 *
 * <p><b>读回不重排</b>：顺序只认落盘串里的顺序。若按时间戳重新排序，系统时钟被
 * GPS 校时往回拨一次，整个列表顺序就会翻面——用户看到的是「刚打开的应用跑到最底下」。
 * 顺序是写的时候定下的，读的人不重新解释它。
 *
 * <p><b>为什么只依赖 StorageRepository</b>：{@code domain/} 不许 import
 * {@code android.content.*}。传 null 退化为纯内存表：进程内改得动看得见，
 * 重启即失效，但一个方法都不会崩。
 */
public final class RecentAppHistory {

    /** 落盘键。 */
    public static final String KEY_RECENT_APPS = "recent_apps";

    /** 最多记几条，超出截掉最旧的。12 条足够覆盖车机上「刚才那几个」的查找半径。 */
    public static final int MAX_RECENT = 12;

    /** 时间源抽象：单测注入固定时钟，生产用系统时钟。 */
    public interface Clock {
        /** 当前时刻（毫秒）。 */
        long nowMs();
    }

    /** 落盘串的两个保留字符：键值分隔符与条目分隔符。 */
    private static final char SEPARATOR = '=';
    private static final char LINE_BREAK = '\n';

    private final StorageRepository storage;
    private final Clock clock;
    /** 新在前：{@code index 0} 永远是最近打开的那个。 */
    private final List<RecentTaskEntry> entries = new ArrayList<RecentTaskEntry>();

    /** @param storage 存储源；允许为 null（纯内存模式），此时不落盘也不崩 */
    public RecentAppHistory(StorageRepository storage) {
        this(storage, null);
    }

    /**
     * @param storage 存储源；允许为 null
     * @param clock   时间源；为 null 时用系统时钟
     */
    public RecentAppHistory(StorageRepository storage, Clock clock) {
        this.storage = storage;
        this.clock = clock != null ? clock : new SystemClock();
        reload(storage == null ? null : storage.getString(KEY_RECENT_APPS, null));
    }

    /**
     * 记一次「打开了某个应用」：置顶 + 去重 + 截断 + 立即落盘。
     *
     * @param packageName 包名；null / 空白 / 含保留字符时返回 false 且不落盘
     * @return 是否记下并成功落盘（没有存储源时视为成功）
     */
    public boolean record(String packageName) {
        String key = cleanPackage(packageName);
        if (key == null) {
            return false;
        }
        entries.remove(new RecentTaskEntry(key, RecentTaskEntry.UNKNOWN_TIME));
        entries.add(0, new RecentTaskEntry(key, clock.nowMs()));
        truncate();
        return persist();
    }

    /** 全部条目，新在前；永不返回 null，返回的是副本（调用方改不动内部顺序）。 */
    public List<RecentTaskEntry> list() {
        return Collections.unmodifiableList(new ArrayList<RecentTaskEntry>(entries));
    }

    /** 删一条（应用被卸载时用）；没有该条也返回 true（幂等）。 */
    public boolean remove(String packageName) {
        String key = cleanPackage(packageName);
        if (key == null || !entries.remove(new RecentTaskEntry(key, RecentTaskEntry.UNKNOWN_TIME))) {
            return true;
        }
        return persist();
    }

    /** 清空并落盘；本来就是空的也返回 true。 */
    public boolean clear() {
        if (entries.isEmpty()) {
            return true;
        }
        entries.clear();
        return persist();
    }

    /** 是否一条都没有。 */
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** 序列化成落盘串；表空返回空串。 */
    public String serialize() {
        StringBuilder text = new StringBuilder();
        for (RecentTaskEntry entry : entries) {
            if (text.length() > 0) {
                text.append(LINE_BREAK);
            }
            text.append(entry.packageName).append(SEPARATOR).append(entry.lastActiveMs);
        }
        return text.toString();
    }

    /** 用落盘串重建整张表：null / 空串 → 空表；坏行跳过，顺序照串里原样，不重排。 */
    public void reload(String raw) {
        entries.clear();
        if (raw == null || raw.isEmpty()) {
            return;
        }
        for (String line : raw.split(String.valueOf(LINE_BREAK))) {
            addLine(line);
        }
    }

    // ---------------- 内部 ----------------

    /** 单行解析：包名或时间戳不合法就整行跳过。 */
    private void addLine(String line) {
        String text = line == null ? "" : line.trim();
        int split = text.indexOf(SEPARATOR);
        if (split <= 0 || split == text.length() - 1) {
            return;
        }
        String key = cleanPackage(text.substring(0, split));
        long time = parseTime(text.substring(split + 1));
        if (key == null || time == Long.MIN_VALUE) {
            return;
        }
        RecentTaskEntry entry = new RecentTaskEntry(key, time);
        // 串里理论上不该有重复（record 已去重）；真碰上就留先出现的那条（它在前面＝更新）
        if (!entries.contains(entry) && entries.size() < MAX_RECENT) {
            entries.add(entry);
        }
    }

    /** 时间戳解析：非法返回 {@link Long#MIN_VALUE} 作哨兵（0 是合法值，不能拿它当失败）。 */
    private static long parseTime(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return Long.MIN_VALUE;
        }
    }

    /** 包名规范化：null / 空白 / 含保留字符都不是合法条目。 */
    private static String cleanPackage(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        return value.isEmpty() || value.indexOf(SEPARATOR) >= 0
                || value.indexOf(LINE_BREAK) >= 0 ? null : value;
    }

    /** 超出上限就砍尾巴（最旧的）。 */
    private void truncate() {
        while (entries.size() > MAX_RECENT) {
            entries.remove(entries.size() - 1);
        }
    }

    /** 整表即时写闪存；没有存储源时只留在内存里并返回 true。 */
    private boolean persist() {
        if (storage == null) {
            return true;
        }
        if (entries.isEmpty()) {
            return storage.remove(KEY_RECENT_APPS);
        }
        return storage.putString(KEY_RECENT_APPS, serialize());
    }

    /** 默认时钟：{@code System.currentTimeMillis}，与全工程其他时间源同口径。 */
    private static final class SystemClock implements Clock {
        @Override
        public long nowMs() {
            return System.currentTimeMillis();
        }
    }
}
