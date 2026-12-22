package com.lykeke.launcher.music;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 封面磁盘缓存（domain 层，{@link CoverLoader} 的落盘部分）。
 *
 * <p>只做三件事：按 key 读写文件、超上限淘汰、断电安全写入。
 * 目录固定 {@code getCacheDir()/cover/}，与歌词缓存（{@code lyrics/}）分开放，
 * 两边各有自己的上限，谁也挤不掉谁。
 *
 * <p>断电安全：先写 {@code .img.tmp} 再改名，熄火断电不会在缓存目录留下半截图；
 * 半截图即使残留，读取时解码失败也会被删掉重下。
 *
 * <p>淘汰规则：按最后修改时间从旧到新删，直到总量回到 {@link #LIMIT_BYTES} 以内。
 * 规则抽成纯函数 {@link #planEviction}，可在 JVM 上直接单测，不必真造 20MB 文件。
 */
final class CoverDiskCache {

    /** 缓存子目录，位于 {@code getCacheDir()} 下。 */
    static final String DIR_NAME = "cover";

    /** 磁盘缓存上限：20MB。 */
    static final long LIMIT_BYTES = 20L * 1024L * 1024L;

    /** 单张封面文件上限：正常封面几十 KB，超过 4MB 说明文件已损坏。 */
    static final int MAX_FILE_BYTES = 4 * 1024 * 1024;

    /** 缓存文件后缀。 */
    private static final String SUFFIX = ".img";

    /** 磁盘缓存条目，供纯函数 {@link #planEviction} 计算淘汰名单。 */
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

    private CoverDiskCache(File dir) {
        this.dir = dir;
    }

    /**
     * @param context 任意 Context；为 null 时返回不落盘的实例（读恒为空、写恒失败）
     */
    static CoverDiskCache create(Context context) {
        if (context == null) {
            return new CoverDiskCache(null);
        }
        Context app = context.getApplicationContext();
        Context base = app != null ? app : context;
        return new CoverDiskCache(new File(base.getCacheDir(), DIR_NAME));
    }

    /** 指定目录构造，供单测指向临时目录。 */
    static CoverDiskCache forDir(File dir) {
        return new CoverDiskCache(dir);
    }

    /** 读缓存；文件缺失、为空、超限或读失败都返回 null。 */
    byte[] read(String key) {
        File file = fileOf(key);
        if (file == null || !file.isFile()) {
            return null;
        }
        long length = file.length();
        if (length <= 0L || length > MAX_FILE_BYTES) {
            return null;
        }
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) length);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    /** 写缓存：先写临时文件再改名；写完顺手做一次淘汰。 */
    void write(String key, byte[] raw) {
        File target = fileOf(key);
        if (target == null || raw == null || raw.length == 0) {
            return;
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            return;
        }
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        if (!writeFile(tmp, raw)) {
            deleteQuietly(tmp);
            return;
        }
        if (!tmp.renameTo(target)) {
            // 部分车机 FAT32 分区不支持覆盖式改名
            deleteQuietly(target);
            if (!tmp.renameTo(target)) {
                deleteQuietly(tmp);
                return;
            }
        }
        trim();
    }

    /** 删掉一个条目；读坏时调用，下次重新下载。 */
    void remove(String key) {
        deleteQuietly(fileOf(key));
    }

    /** 超过上限就按最后修改时间删最旧的。 */
    void trim() {
        if (dir == null) {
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
        for (String name : planEviction(entries, LIMIT_BYTES)) {
            deleteQuietly(new File(dir, name));
        }
    }

    /**
     * 淘汰名单：按最后修改时间从旧到新删，直到总量回到上限内。
     *
     * <p>纯函数，输入是目录快照，不碰文件系统。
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

    /** 缓存文件路径；目录不可用或 key 为空时返回 null。 */
    private File fileOf(String key) {
        if (dir == null || key == null || key.isEmpty()) {
            return null;
        }
        return new File(dir, key + SUFFIX);
    }

    private static boolean writeFile(File file, byte[] raw) {
        OutputStream out = null;
        try {
            out = new FileOutputStream(file);
            out.write(raw);
            out.flush();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            closeQuietly(out);
        }
    }

    private static void deleteQuietly(File file) {
        if (file == null) {
            return;
        }
        try {
            file.delete();
        } catch (Exception ignored) {
            // 删不掉只会多占一点空间，下次淘汰还会再试
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception ignored) {
            // 关闭失败不影响已读写的内容
        }
    }
}
