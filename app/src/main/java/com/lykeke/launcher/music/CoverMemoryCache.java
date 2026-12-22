package com.lykeke.launcher.music;

import android.graphics.Bitmap;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 封面内存缓存（domain 层，{@link CoverLoader} 的缓存部分）。
 *
 * <p>按访问序 LRU：命中即提到队尾，超限从队首（最久未用）淘汰。
 * 上限按解码后字节数计（{@link Bitmap#getByteCount()}），不是按张数——
 * 一张 512px 封面与一张 128px 封面的内存占用差四倍，按张数限不可控。
 *
 * <p>为什么不直接用 {@code LruCache}：那需要 androidx 或 API 12+ 的
 * {@code android.util.LruCache}（API 12 起有，minSdk 19 可用），但本项目其余缓存
 * （歌词、封面磁盘）都是手写一份固定口径，混用两套淘汰语义会让「上限到底多少」
 * 说不清。这里只留一份，8MB 上限见 {@link CoverLoader#MEMORY_LIMIT_BYTES}。
 *
 * <p>线程：所有方法都加锁，可从任意线程调用。
 */
final class CoverMemoryCache {

    private final long limitBytes;
    /** 访问序 LRU：构造参数 {@code accessOrder=true} 是「命中即提到队尾」的关键。 */
    private final LinkedHashMap<String, Bitmap> entries =
            new LinkedHashMap<String, Bitmap>(16, 0.75f, true);

    private long bytes;

    /**
     * @param limitBytes 上限字节数；≤0 表示不缓存（全部直落）
     */
    CoverMemoryCache(long limitBytes) {
        this.limitBytes = limitBytes;
    }

    /** 取一张；没有返回 null。 */
    Bitmap get(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        synchronized (entries) {
            return entries.get(key);
        }
    }

    /**
     * 放一张进去。
     *
     * <p>单张超过上限的不缓存：否则一张巨图会把整个缓存清空，反而更慢。
     *
     * @param cover 为 null 时什么都不做
     */
    void put(String key, Bitmap cover) {
        if (key == null || key.isEmpty() || cover == null) {
            return;
        }
        long size = sizeOf(cover);
        if (size <= 0L || size > limitBytes) {
            return;
        }
        synchronized (entries) {
            Bitmap previous = entries.put(key, cover);
            if (previous != null) {
                bytes -= sizeOf(previous);
            }
            bytes += size;
            trim();
        }
    }

    /** 当前占用字节数，供单测与日志核对上限。 */
    long bytes() {
        synchronized (entries) {
            return bytes;
        }
    }

    /** 当前缓存张数。 */
    int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    /** 清空；只放引用，不 recycle——界面可能还持有同一张 Bitmap。 */
    void clear() {
        synchronized (entries) {
            entries.clear();
            bytes = 0L;
        }
    }

    /** 超限从队首（最久未用）淘汰；调用方必须持有 entries 锁。 */
    private void trim() {
        Iterator<Map.Entry<String, Bitmap>> it = entries.entrySet().iterator();
        while (bytes > limitBytes && it.hasNext()) {
            Map.Entry<String, Bitmap> eldest = it.next();
            bytes -= sizeOf(eldest.getValue());
            it.remove();
        }
    }

    private static long sizeOf(Bitmap cover) {
        return cover == null ? 0L : cover.getByteCount();
    }
}
