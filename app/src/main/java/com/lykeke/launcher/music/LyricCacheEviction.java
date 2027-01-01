package com.lykeke.launcher.music;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 歌词缓存淘汰规则（纯函数，不碰文件系统，可在 JVM 上直接单测）。
 *
 * <p>{@link LyricFetcher} 落盘后调用 {@link #trim}：总量超过上限时，按最后修改时间
 * 从旧到新删，直到回到上限内。刚写入的文件受保护，永远不会是这一轮的被删对象——
 * 否则车机在缓存接近上限时会「写完立刻删掉」，下次打开又得重新取词。
 *
 * <p>只处理 {@code .lrc} 文件：目录里若混进 {@code .tmp} 或其他残留，不在这里动。
 */
final class LyricCacheEviction {

    /** 缓存文件后缀，与 {@link LocalLyric#LRC_EXT} 一致。 */
    static final String SUFFIX = ".lrc";

    /** 缓存目录里的一个条目，供 {@link #planEviction} 计算淘汰名单。 */
    static final class Entry {
        final String name;
        final long size;
        final long modified;

        Entry(String name, long size, long modified) {
            this.name = name;
            this.size = size;
            this.modified = modified;
        }
    }

    private LyricCacheEviction() {
    }

    /** 是否是缓存中的歌词文件。 */
    static boolean isLyricFile(File file) {
        return file != null && file.isFile() && file.getName().endsWith(SUFFIX);
    }

    /**
     * 淘汰名单：按最后修改时间从旧到新删，直到总量回到上限内。
     *
     * @param entries 目录条目（只应包含歌词文件）
     * @param limit   字节上限，≤0 时视为只有被保护文件可以留下
     * @return 需要删除的文件名，可能为空
     */
    static List<String> planEviction(List<Entry> entries, long limit) {
        return planEviction(entries, limit, null);
    }

    /**
     * 带保护的淘汰名单。
     *
     * @param keep 刚写入的文件名，可为 null；该名字即使最旧也不会进名单
     */
    static List<String> planEviction(List<Entry> entries, long limit, String keep) {
        List<String> victims = new ArrayList<String>();
        if (entries == null || entries.isEmpty()) {
            return victims;
        }
        List<Entry> sorted = new ArrayList<Entry>(entries.size());
        for (Entry entry : entries) {
            if (entry != null) {
                sorted.add(entry);
            }
        }
        Collections.sort(sorted, oldestFirst());
        long total = 0L;
        for (Entry entry : sorted) {
            total += entry.size;
        }
        for (Entry entry : sorted) {
            if (total <= limit) {
                break;
            }
            if (entry.name != null && entry.name.equals(keep)) {
                continue;
            }
            victims.add(entry.name);
            total -= entry.size;
        }
        return victims;
    }

    /**
     * 实际淘汰：读目录、算名单、删文件。删除失败静默忽略，下次淘汰再试。
     *
     * @param dir  缓存目录，可为 null
     * @param limit 字节上限
     * @param keep 刚写入的文件名，可为 null
     */
    static void trim(File dir, long limit, String keep) {
        if (dir == null) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return;
        }
        List<Entry> entries = new ArrayList<Entry>(files.length);
        for (File file : files) {
            if (isLyricFile(file)) {
                entries.add(new Entry(file.getName(), file.length(), file.lastModified()));
            }
        }
        for (String name : planEviction(entries, limit, keep)) {
            deleteQuietly(new File(dir, name));
        }
    }

    /** 目录里歌词文件的总字节数；目录不可读时返回 0。 */
    static long totalBytes(File dir) {
        if (dir == null) {
            return 0L;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return 0L;
        }
        long total = 0L;
        for (File file : files) {
            if (isLyricFile(file)) {
                total += file.length();
            }
        }
        return total;
    }

    /** 按最后修改时间升序；同时间按文件名定序，保证结果可复现。 */
    private static Comparator<Entry> oldestFirst() {
        return new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (a.modified != b.modified) {
                    return a.modified < b.modified ? -1 : 1;
                }
                String na = a.name == null ? "" : a.name;
                String nb = b.name == null ? "" : b.name;
                return na.compareTo(nb);
            }
        };
    }

    private static void deleteQuietly(File file) {
        try {
            file.delete();
        } catch (Exception ignored) {
            // 删不掉只会多占一点空间，下次淘汰还会再试
        }
    }
}
