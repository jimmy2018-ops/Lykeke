package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.cover.CoverService;
import com.lykeke.launcher.domain.HexDigest;
import com.lykeke.launcher.net.Http;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 封面加载器（domain 层，P0-1）。
 *
 * <p>把「这首歌的封面长什么样」收成一条链路，界面只管把结果贴到 ImageView 上：
 * <ol>
 *   <li><b>在线源</b>：{@link Song#coverUrl}（QQ / 网易云 / 酷狗三源都已填值）
 *       → 磁盘缓存 → 未命中才联网；</li>
 *   <li><b>本地文件源</b>：音频内嵌图 {@link MediaMetadataRetriever#getEmbeddedPicture()}
 *       （API 10 起可用，minSdk 19 无兼容问题）；本地文件不占磁盘缓存。</li>
 * </ol>
 *
 * <p>四级闸门，任何一级不通过都回落占位图，绝不让界面白屏：
 * 下载失败 / 字节不是图 / 解码返回 null / 尺寸超限被钳制。
 *
 * <p>体积与内存：解码长边钳到 {@link #MAX_EDGE_PX}，内存 LRU 上限
 * {@link #MEMORY_LIMIT_BYTES}，磁盘上限见 {@link CoverDiskCache#LIMIT_BYTES}。
 * 全程一条低优先级 IO 线程，车机上不与其他后台任务抢 CPU。
 *
 * <p>顺带：加载到的 JPEG 会喂给 {@link CoverService#updateCover(byte[])}，
 * 外部组件经本机 18700 端口取图时拿到的就是当前这首歌的封面。
 *
 * <p>可测性：纯逻辑（缓存键 / 采样率 / 尺寸钳制 / JPEG 判定）全是静态纯函数，
 * 下载桩从构造注入，不依赖外网与真机。
 */
public final class CoverLoader {

    /** 解码长边上限（px）：车机卡片与全屏页都用不到更大，再大只是白占内存。 */
    public static final int MAX_EDGE_PX = 512;

    /** 内存缓存上限：8MB，约 15 张 512px 封面。 */
    public static final long MEMORY_LIMIT_BYTES = 8L * 1024L * 1024L;

    /** 单张封面下载上限：正常封面几十 KB，超过 4MB 说明拿到的不是图。 */
    private static final int MAX_FETCH_BYTES = 4 * 1024 * 1024;

    /** 下载桩：生产走 {@link Http}，单测注入固定字节或抛异常。 */
    public interface Fetcher {
        /**
         * @param url 封面地址
         * @return 原始字节；拿不到返回 null 或抛异常，两种都按失败处理
         * @throws Exception 网络 / IO 异常
         */
        byte[] fetch(String url) throws Exception;
    }

    /** 封面变化回调，一律在主线程触发；{@code cover} 为 null 表示回落占位图。 */
    public interface Observer {
        void onCoverChanged(Bitmap cover);
    }

    private static volatile CoverLoader shared;

    private final CoverDiskCache disk;
    private final Fetcher fetcher;
    private final List<Observer> observers = new CopyOnWriteArrayList<Observer>();
    private final CoverMemoryCache memory = new CoverMemoryCache(MEMORY_LIMIT_BYTES);

    private int sequence;
    private volatile Bitmap current;
    private ExecutorService io;
    private Handler main;

    /** 进程内单例：桌面卡片与音乐全屏页共用同一份缓存与当前封面。 */
    public static CoverLoader get(Context context) {
        if (shared == null) {
            synchronized (CoverLoader.class) {
                if (shared == null) {
                    shared = new CoverLoader(CoverDiskCache.create(context), new HttpFetcher());
                }
            }
        }
        return shared;
    }

    /**
     * 可注入构造。
     *
     * @param disk    磁盘缓存；null 表示不落盘
     * @param fetcher 下载桩；null 表示只认本地文件内嵌封面
     */
    CoverLoader(CoverDiskCache disk, Fetcher fetcher) {
        this.disk = disk;
        this.fetcher = fetcher;
    }

    // ---------------- 对外 ----------------

    /** 当前封面；null 表示还没加载到或已清空，调用方应显示占位图。 */
    public Bitmap currentCover() {
        return current;
    }

    /** 注册观察者；注册时若已有封面会立刻回调一次，避免开页后停在占位图。 */
    public void addObserver(Observer observer) {
        if (observer == null || observers.contains(observer)) {
            return;
        }
        observers.add(observer);
        Bitmap cover = current;
        if (cover != null) {
            observer.onCoverChanged(cover);
        }
    }

    /** 注销观察者；视图销毁时必须调，否则静态单例会一直引用着它。 */
    public void removeObserver(Observer observer) {
        observers.remove(observer);
    }

    /**
     * 按在线源地址异步加载封面。
     *
     * @param url {@link Song#coverUrl}；空串表示这首没有封面，直接清空
     */
    public void load(final String url) {
        String key = cacheKey(url);
        if (key.isEmpty()) {
            clear();
            return;
        }
        Bitmap cached = memory.get(key);
        if (cached != null) {
            applyCover(++sequence, cached);
            return;
        }
        final int request = ++sequence;
        executor().execute(new Runnable() {
            @Override
            public void run() {
                deliver(request, loadNow(url));
            }
        });
    }

    /**
     * 按本地音频路径异步取内嵌封面。
     *
     * @param audioPath 音频绝对路径；空串表示没有曲目，直接清空
     */
    public void loadEmbedded(final String audioPath) {
        String key = fileCacheKey(audioPath);
        if (key.isEmpty()) {
            clear();
            return;
        }
        Bitmap cached = memory.get(key);
        if (cached != null) {
            applyCover(++sequence, cached);
            return;
        }
        final int request = ++sequence;
        executor().execute(new Runnable() {
            @Override
            public void run() {
                Bitmap cover = decode(readEmbedded(audioPath));
                memory.put(key, cover);
                deliver(request, cover);
            }
        });
    }

    /** 清空当前封面并通知界面回落占位图（没有在播的歌时调用）。 */
    public void clear() {
        applyCover(++sequence, null);
    }

    // ---------------- 同步加载（单测直接调） ----------------

    /**
     * 同步加载一张在线封面：磁盘缓存 → 网络 → 解码 → 落盘。
     *
     * <p>必须在后台线程调用；返回 null 表示回落占位图（调用方不需要知道原因）。
     *
     * @param url 封面地址
     */
    Bitmap loadNow(String url) {
        String key = cacheKey(url);
        if (key.isEmpty()) {
            return null;
        }
        byte[] raw = disk == null ? null : disk.read(key);
        if (raw == null) {
            raw = fetch(url);
            if (raw != null && disk != null) {
                disk.write(key, raw);
            }
        }
        Bitmap cover = decode(raw);
        if (cover == null) {
            // 断电写坏的半截文件 / 拿到的不是图：删掉，下次重下
            if (raw != null && disk != null) {
                disk.remove(key);
            }
            return null;
        }
        feedCoverService(raw);
        memory.put(key, cover);
        return cover;
    }

    /** 落地一次封面；请求序号过期（切歌 / 清空）直接丢弃。包级可见，供单测验证回落路径。 */
    void applyCover(int request, Bitmap cover) {
        if (request != sequence) {
            return;
        }
        current = cover;
        for (Observer observer : observers) {
            observer.onCoverChanged(cover);
        }
    }

    // ---------------- 纯逻辑（可单测） ----------------

    /**
     * 在线封面地址 → 磁盘 / 内存缓存键。
     *
     * <p>用哈希而不是原文做文件名：避开 FAT32 非法字符，也不在缓存目录里暴露歌名。
     *
     * @param url 封面地址
     * @return 32 位小写十六进制；空地址返回空串
     */
    public static String cacheKey(String url) {
        String trimmed = url == null ? "" : url.trim();
        return trimmed.isEmpty() ? "" : HexDigest.md5("url|" + trimmed);
    }

    /** 本地音频路径 → 内存缓存键（本地文件不落磁盘缓存，音频本身就在本地）。 */
    public static String fileCacheKey(String audioPath) {
        String trimmed = audioPath == null ? "" : audioPath.trim();
        return trimmed.isEmpty() ? "" : HexDigest.md5("file|" + trimmed);
    }

    /**
     * 采样率：让解码后的长边尽量接近 {@code maxEdge} 而不超过它一倍。
     *
     * <p>{@code inSampleSize} 只认 2 的幂，所以先按 2 的幂粗降，剩下的零头交给
     * {@link #fitWithin} 精确钳制。
     *
     * @param width   原图宽，解码失败时 BitmapFactory 给 -1
     * @param height  原图高
     * @param maxEdge 目标长边
     * @return 恒 ≥ 1
     */
    public static int sampleSizeFor(int width, int height, int maxEdge) {
        int longEdge = Math.max(width, height);
        if (maxEdge <= 0 || longEdge <= maxEdge) {
            return 1;
        }
        int size = 1;
        while (longEdge / (size * 2) >= maxEdge) {
            size *= 2;
        }
        return size;
    }

    /**
     * 按长边上限等比缩放尺寸。
     *
     * @return {宽, 高}；入参非法时返回 {0, 0}，本来就没超限时原样返回
     */
    public static int[] fitWithin(int width, int height, int maxEdge) {
        if (width <= 0 || height <= 0) {
            return new int[]{0, 0};
        }
        int longEdge = Math.max(width, height);
        if (maxEdge <= 0 || longEdge <= maxEdge) {
            return new int[]{width, height};
        }
        double ratio = (double) maxEdge / longEdge;
        return new int[]{
                Math.max(1, (int) Math.round(width * ratio)),
                Math.max(1, (int) Math.round(height * ratio))};
    }

    /** 字节是否以 JPEG 的 SOI 标记开头；只认这个才喂封面服务，避免把 PNG 当 jpg 发出去。 */
    public static boolean isJpeg(byte[] raw) {
        return raw != null && raw.length >= 3
                && (raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xD8 && (raw[2] & 0xFF) == 0xFF;
    }

    // ---------------- 下载与解码 ----------------

    private byte[] fetch(String url) {
        if (fetcher == null) {
            return null;
        }
        try {
            byte[] raw = fetcher.fetch(url);
            if (raw == null || raw.length == 0 || raw.length > MAX_FETCH_BYTES) {
                return null;
            }
            return raw;
        } catch (Exception e) {
            // 断网 / 404 / 超时一律回落占位图，绝不把异常抛给界面
            return null;
        }
    }

    private static Bitmap decode(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSizeOf(raw);
        return fit(BitmapFactory.decodeByteArray(raw, 0, raw.length, options));
    }

    /** 先量一遍原图尺寸再定采样率，避免整张大图先解进堆。 */
    private static int sampleSizeOf(byte[] raw) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
        return sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX);
    }

    /** 2 的幂采样只能保证「不超过一倍」，这里精确钳到长边 ≤ {@link #MAX_EDGE_PX}。 */
    private static Bitmap fit(Bitmap cover) {
        if (cover == null) {
            return null;
        }
        int[] size = fitWithin(cover.getWidth(), cover.getHeight(), MAX_EDGE_PX);
        if (size[0] == cover.getWidth() && size[1] == cover.getHeight()) {
            return cover;
        }
        Bitmap scaled = Bitmap.createScaledBitmap(cover, size[0], size[1], true);
        if (scaled != cover) {
            cover.recycle();
        }
        return scaled;
    }

    /** 读音频内嵌封面；没有内嵌图、文件损坏、格式不支持都返回 null。 */
    private static byte[] readEmbedded(String audioPath) {
        if (audioPath == null || audioPath.isEmpty()) {
            return null;
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(audioPath);
            return retriever.getEmbeddedPicture();
        } catch (Exception e) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
                // 释放失败不影响已取到的字节
            }
        }
    }

    /** 把 JPEG 原样喂给封面服务；服务没起就静默跳过，不为一张封面拉起服务。 */
    private static void feedCoverService(byte[] raw) {
        if (!isJpeg(raw)) {
            return;
        }
        CoverService service = CoverService.running();
        if (service != null) {
            service.updateCover(raw);
        }
    }

    // ---------------- 线程 ----------------

    private void deliver(final int request, final Bitmap cover) {
        Handler handler = mainHandler();
        if (handler == null) {
            applyCover(request, cover);
            return;
        }
        handler.post(new Runnable() {
            @Override
            public void run() {
                applyCover(request, cover);
            }
        });
    }

    private Handler mainHandler() {
        if (main == null) {
            Looper looper = Looper.getMainLooper();
            if (looper == null) {
                return null;
            }
            main = new Handler(looper);
        }
        return main;
    }

    private ExecutorService executor() {
        if (io == null) {
            synchronized (this) {
                if (io == null) {
                    io = Executors.newSingleThreadExecutor(new ThreadFactory() {
                        @Override
                        public Thread newThread(Runnable r) {
                            Thread thread = new Thread(r, "lykeke-cover");
                            thread.setPriority(Thread.MIN_PRIORITY + 2);
                            return thread;
                        }
                    });
                }
            }
        }
        return io;
    }

    /** 生产下载桩：统一走 {@link Http}，API 19 的 TLS 1.2 适配在那一层已经处理。 */
    private static final class HttpFetcher implements Fetcher {
        @Override
        public byte[] fetch(String url) throws Exception {
            return Http.getBytes(url);
        }
    }
}
