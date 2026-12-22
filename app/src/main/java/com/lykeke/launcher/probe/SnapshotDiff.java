package com.lykeke.launcher.probe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 两次快照的差异计算（纯函数，零 Android 依赖）。
 *
 * <p>拨一次转向灯、前后各采一份快照、只列变化的那几条——这是下一轮真车拨灯对照的核心算法。
 * 三分类：{@link Kind#ADDED} 后一份新出现、{@link Kind#REMOVED} 后一份里消失、{@link Kind#CHANGED}
 * 两边都有但值不同（含一边为空串）。值相同的属性不进结果，只列变化不做全量对照，也不判断
 * 它是不是转向灯。任一侧为 null 按空快照处理。
 */
public final class SnapshotDiff {

    /** 一条差异的类型。 */
    public enum Kind {
        ADDED,
        REMOVED,
        CHANGED
    }

    /** 一条差异：类型 + 键 + 前值 + 后值（键不在那一侧时值为 null）。 */
    public static final class Change {

        public final Kind kind;
        public final String key;
        public final String before;
        public final String after;

        Change(Kind kind, String key, String before, String after) {
            this.kind = kind;
            this.key = key;
            this.before = before;
            this.after = after;
        }

        /** 一行可读文本：{@code + key = value} / {@code - key} / {@code ~ key: 旧 -> 新}。 */
        public String describe() {
            if (kind == Kind.ADDED) {
                return "+ " + key + " = " + after;
            }
            if (kind == Kind.REMOVED) {
                return "- " + key;
            }
            return "~ " + key + ": " + before + " -> " + after;
        }

        @Override
        public String toString() {
            return describe();
        }
    }

    private SnapshotDiff() {
    }

    /**
     * 计算差异：先新增 → 再删除 → 最后变更，同类型内按键名升序（顺序固定才可断言可复现）。
     *
     * @param before 前一份快照；null 视为空表
     * @param after  后一份快照；null 视为空表
     * @return 不可变差异清单，永不返回 null
     */
    public static List<Change> between(IProbeSnapshot before, IProbeSnapshot after) {
        Map<String, String> oldMap = mapOf(before);
        Map<String, String> newMap = mapOf(after);
        List<Change> out = new ArrayList<Change>();
        List<Change> changed = new ArrayList<Change>();
        for (String key : new TreeSet<String>(newMap.keySet())) {
            if (!oldMap.containsKey(key)) {
                out.add(new Change(Kind.ADDED, key, null, newMap.get(key)));
            } else if (!safe(oldMap.get(key)).equals(safe(newMap.get(key)))) {
                changed.add(new Change(Kind.CHANGED, key, oldMap.get(key), newMap.get(key)));
            }
        }
        for (String key : new TreeSet<String>(oldMap.keySet())) {
            if (!newMap.containsKey(key)) {
                out.add(new Change(Kind.REMOVED, key, oldMap.get(key), null));
            }
        }
        out.addAll(changed);
        return Collections.unmodifiableList(out);
    }

    /** 关键字过滤：键或任一侧的值包含关键字即保留（忽略大小写）；关键字空表示不过滤。 */
    public static List<Change> filter(List<Change> changes, String keyword) {
        List<Change> out = new ArrayList<Change>();
        if (changes == null) {
            return out;
        }
        if (keyword == null || keyword.isEmpty()) {
            out.addAll(changes);
            return out;
        }
        String needle = keyword.toLowerCase();
        for (Change change : changes) {
            if (safe(change.key).toLowerCase().contains(needle)
                    || safe(change.before).toLowerCase().contains(needle)
                    || safe(change.after).toLowerCase().contains(needle)) {
                out.add(change);
            }
        }
        return out;
    }

    private static Map<String, String> mapOf(IProbeSnapshot snapshot) {
        return snapshot == null ? Collections.<String, String>emptyMap() : snapshot.properties();
    }

    /** null 与空串按同一个值看待：属性「没有值」只有一种写法。 */
    private static String safe(String text) {
        return text == null ? "" : text;
    }
}