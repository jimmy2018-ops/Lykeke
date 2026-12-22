package com.lykeke.launcher.domain;

/**
 *
 * <p>不可变值对象：{@link #packageName} 是唯一身份，{@link #lastActiveMs} 只是它最近一次
 * 被打开的时刻。因此 {@link #equals} / {@link #hashCode} <b>只按包名</b>——同一个应用
 * 在不同时间被打开，是「同一条」而不是两条。
 *
 * <p><b>为什么时间戳不参与相等</b>：列表的去重口径是「同一应用只保留一条」。
 * 若把时间戳算进 {@code equals}，同一个包名配两个时间戳就是两个不相等的对象，
 * {@code List.remove} / {@code Set.add} 之类都失效，去重要另写一套。身份与时间分离，
 * 去重与排序各用各的字段，语义不会互相污染。
 *
 * <p><b>零 android 依赖</b>：{@code domain/} 不得 import {@code android.view.*} /
 * {@code android.content.*}，本类纯 JVM 可单测。
 */
public final class RecentTaskEntry {

    /** 未知时刻：老配置缺时间戳、或调用方也不知道时用它，不编造一个「现在」。 */
    public static final long UNKNOWN_TIME = 0L;

    /** 包名；构造后不可变，永不为 null 也不为空串。 */
    public final String packageName;

    /** 最近一次被打开的时刻（毫秒）；{@link #UNKNOWN_TIME} 表示未知。 */
    public final long lastActiveMs;

    /**
     * @param packageName 包名；null / 空白一律拒绝（{@link IllegalArgumentException}）
     * @param lastActiveMs 最近打开时刻（毫秒），未知传 {@link #UNKNOWN_TIME}
     * @throws IllegalArgumentException 包名为 null 或空白时抛出——空包名在列表里既显示不出
     *         名字也打不开，属于调用方的编程错误，不该悄悄存进历史再让人猜
     */
    public RecentTaskEntry(String packageName, long lastActiveMs) {
        String key = packageName == null ? null : packageName.trim();
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("packageName 不能为 null 或空白");
        }
        this.packageName = key;
        this.lastActiveMs = lastActiveMs;
    }

    public String getPackageName() {
        return packageName;
    }

    public long getLastActiveMs() {
        return lastActiveMs;
    }

    /** 时刻是否已知：{@link #UNKNOWN_TIME} 之外都算已知。 */
    public boolean hasTime() {
        return lastActiveMs != UNKNOWN_TIME;
    }

    /**
     * 只比包名：同一应用的两次打开是同一个条目。
     *
     * <p>有意声明 {@code @Override} 且不做「同类 + 全字段」比较——那正是本类的契约。
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RecentTaskEntry)) {
            return false;
        }
        return packageName.equals(((RecentTaskEntry) other).packageName);
    }

    /** 与 {@link #equals} 同口径：只用包名，同一应用恒得同一个哈希。 */
    @Override
    public int hashCode() {
        return packageName.hashCode();
    }

    @Override
    public String toString() {
        return packageName + "@" + lastActiveMs;
    }
}
