package com.lykeke.launcher.cloud;

import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 云盘音频的磁盘缓存（数据与平台层）。
 *
 * <p><b>结构与 {@code music/CoverDiskCache} 保持一致</b>（同一套落盘规矩，不另发明）：
 * 先写 {@code .tmp} 再改名（熄火断电不残留半截文件）、超上限按最后修改时间淘汰、
 * 淘汰规则抽成纯函数 {@link #planEviction} 以便 JVM 单测。
 *
 * <p><b>与封面缓存的差别只有两处</b>：
 * <ol>
 *   <li>缓存键是「服务器路径」的 SHA-256，不是 URL——URL 里含主机名，换主机名（但同一台
 *       NAS）就不该让整份缓存作废；</li>
 *   <li>上限是用户可配的（默认 200 MB），不是固定的 20 MB。</li>
 * </ol>
 *
 * <p><b>为什么保留原扩展名</b>：ExoPlayer 的 extractor 靠嗅探容器头而不靠扩展名，
 * 但 {@code getMimeTypeFromExtension} 在某些 ROM 上仍会被用到，且调试时能一眼看出
 * 缓存里是什么。扩展名从服务器路径取，取不到就给 {@code .audio}。
 */
public final class CloudFileCache {

    /** 缓存子目录名，位于 {@code getCacheDir()} 下。 */
    public static final String DIR_NAME = "cloud";

    /** 单个文件上限：一个音频文件超过 200 MB 就不缓存（车机闪存撑不住）。 */
    static final long MAX_FILE_BYTES = 200L * 1024L * 1024L;

    /** 缓存目录里的一个条目，供纯函数 {@link #planEviction} 计算淘汰名单。 */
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

    private final File dir;

    private CloudFileCache(File dir) {
        this.dir = dir;
    }

    /** 按应用缓存目录构造；{@code cacheRoot} 为 null 时退化成不落盘实例。 */
    public static CloudFileCache create(File cacheRoot) {
        return new CloudFileCache(cacheRoot == null ? null : new File(cacheRoot, DIR_NAME));
    }

    /** 指定目录构造（单测指向临时目录）。 */
    static CloudFileCache forDir(File dir) {
        return new CloudFileCache(dir);
    }

    /** 缓存目录（可能尚不存在）。 */
    public File dir() {
        return dir;
    }

    /**
     * 命中缓存时返回本地文件。
     *
     * @param remotePath 服务器路径
     * @return 本地缓存文件；没有或不可用时返回 null
     */
    public File find(String remotePath) {
        File file = fileOf(remotePath);
        if (file == null || !file.isFile()) {
            return null;
        }
        long length = file.length();
        if (length <= 0L || length > MAX_FILE_BYTES) {
            return null;
        }
        return file;
    }

    /**
     * 为一个远端路径预留本地落点（父目录已建好）。
     *
     * @param remotePath 服务器路径
     * @return 目标文件；目录不可建时返回 null
     */
    public File reserve(String remotePath) {
        File file = fileOf(remotePath);
        if (file == null) {
            return null;
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            return null;
        }
        return file;
    }

    /** 缓存上限以外的旧条目按最后修改时间删除。 */
    public void trim(long limitBytes) {
        if (dir == null || limitBytes <= 0L) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return;
        }
        List<Entry> entries = new ArrayList<Entry>(files.length);
        for (File file : files) {
            if (file.isFile()) {
                entries.add(new Entry(file.getName(), file.length(), file.lastModified()));
            }
        }
        for (String name : planEviction(entries, limitBytes)) {
            File victim = new File(dir, name);
            try {
                victim.delete();
            } catch (RuntimeException ignored) {
                // 删不掉只会多占空间，下次淘汰还会再试
            }
        }
    }

    /** 当前缓存总量（字节）。 */
    public long totalBytes() {
        if (dir == null) {
            return 0L;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return 0L;
        }
        long total = 0L;
        for (File file : files) {
            if (file.isFile()) {
                total += file.length();
            }
        }
        return total;
    }

    /** 清空缓存目录里的全部音频（不动目录本身）。 */
    public void clear() {
        if (dir == null) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile()) {
                try {
                    file.delete();
                } catch (RuntimeException ignored) {
                    // 同上
                }
            }
        }
    }

    /**
     * 淘汰名单：按最后修改时间从旧到新删，直到总量回到上限内。
     *
     * <p>纯函数，输入是目录快照，不碰文件系统——因此可在 JVM 上直接单测，
     * 不必真造 200 MB 文件。
     *
     * @param entries 目录条目
     * @param limit   字节上限
     * @return 需要删除的文件名，可能为空
     */
    static List<String> planEviction(List<Entry> entries, long limit) {
        List<String> victims = new ArrayList<String>();
        if (entries == null || entries.isEmpty()) {
            return victims;
        }
        List<Entry> sorted = new ArrayList<Entry>(entries);
        Collections.sort(sorted, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (a.modified != b.modified) {
                    return a.modified < b.modified ? -1 : 1;
                }
                return a.name.compareTo(b.name);
            }
        });
        long total = 0L;
        for (Entry entry : sorted) {
            total += entry.size;
        }
        for (Entry entry : sorted) {
            if (total <= limit) {
                break;
            }
            victims.add(entry.name);
            total -= entry.size;
        }
        return victims;
    }

    /**
     * 缓存文件名：远端路径的 SHA-256 前 32 个十六进制字符 + 原扩展名。
     *
     * <p>为什么加扩展名：见类注释。为什么截断到 32 字符：128 bit 已经没有任何
     * 实际碰撞风险，而完整 64 字符会让文件名在部分 FAT32 分区上更难读。
     *
     * @param remotePath 服务器路径
     * @return 文件名；路径为空返回 null
     */
    static String fileNameOf(String remotePath) {
        if (remotePath == null || remotePath.isEmpty()) {
            return null;
        }
        String hash = sha256Hex(remotePath);
        if (hash == null) {
            return null;
        }
        String ext = CloudMediaKind.extensionOf(remotePath);
        String suffix = ext.isEmpty() ? "audio" : ext;
        return hash.substring(0, 32) + "." + suffix;
    }

    private File fileOf(String remotePath) {
        String name = fileNameOf(remotePath);
        return dir == null || name == null ? null : new File(dir, name);
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(java.nio.charset.Charset.forName("UTF-8")));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xFF;
                if (v < 16) {
                    sb.append('0');
                }
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
