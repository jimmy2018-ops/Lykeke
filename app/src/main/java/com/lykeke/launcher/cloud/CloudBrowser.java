package com.lykeke.launcher.cloud;

import com.lykeke.launcher.log.AppLog;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 云盘文件浏览与取用的业务编排（业务领域层）。
 *
 * <p><b>它只做编排，不做网络、不解 XML、不碰播放器</b>：
 * <ul>
 *   <li>调 {@link WebDavClient} 列目录 / 下文件；</li>
 *   <li>调 {@link CloudFileCache} 命中缓存；</li>
 *   <li>把回调切回主线程；</li>
 *   <li>把 {@link CloudError} 原样透传给 UI（人话在 {@link CloudError#message()}）。</li>
 * </ul>
 *
 * <p><b>线程模型</b>：<b>一条</b> IO 线程（与 {@code music/MusicPageController} 同一口径）——
 * 老车机上多线程只会让 Wi-Fi 驱动与 SD 卡控制器抢得更凶。所有回调都
 * {@code main.post(...)} 回主线程，UI 不必自己转线程。
 *
 * <p><b>只读</b>：本类没有、也不会有「删除 / 上传 / 改名」入口。本工程对云盘只读。
 *
 * <p><b>取消语义</b>：{@link #close()} 之后所有在途请求的结果都被丢弃（按请求序号判定），
 * 晚到的响应不会打到已销毁的界面上。
 */
public class CloudBrowser {

    private static final String TAG = "CloudBrowser";

    /** 目录列表回调（主线程）。 */
    public interface ListCallback {
        /**
         * @param dir     实际列出的目录（规范化后）
         * @param entries 条目（目录在前、同类按名字排序）；失败时为 null
         * @param error   失败原因；成功时 {@code error.ok()} 为 true
         */
        void onList(String dir, List<CloudEntry> entries, CloudError error);
    }

    /** 取文件回调（主线程）。 */
    public interface FileCallback {
        /**
         * @param entry 请求的条目
         * @param local 本地文件（缓存命中或刚下载完成）；失败时为 null
         * @param error 失败原因
         */
        void onFile(CloudEntry entry, File local, CloudError error);
    }

    private final CloudConfig config;
    private final CloudFileCache cache;
    private final android.os.Handler main;
    private final ExecutorService io;
    /** 请求序号：close / 切目录后递增，晚到的旧结果直接丢弃。 */
    private final AtomicInteger requestSeq = new AtomicInteger();
    private volatile boolean closed;
    /** 当前握着的密码副本；换配置时重建。 */
    private volatile char[] password;
    private volatile WebDavClient client;

    /**
     * @param context    任意 Context（取缓存目录）
     * @param config     配置快照
     * @param password   密码明文（可为 null = 匿名）；<b>本类会复制一份</b>，
     *                   调用方仍需自行 {@link CloudCredentialCodec#wipe(char[])} 自己的那份
     */
    public CloudBrowser(android.content.Context context, CloudConfig config, char[] password) {
        this.config = config == null ? CloudConfig.EMPTY : config;
        this.cache = CloudFileCache.create(cacheRootOf(context));
        this.main = new android.os.Handler(android.os.Looper.getMainLooper());
        this.io = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "lykeke-cloud");
                t.setPriority(Thread.MIN_PRIORITY + 2);
                return t;
            }
        });
        this.password = copyOf(password);
        this.client = new WebDavClient(this.config, this.password);
    }

    /** 当前配置。 */
    public CloudConfig config() {
        return config;
    }

    /** 缓存目录（设置页显示占用与「清缓存」用）。 */
    public File cacheDir() {
        return cache.dir();
    }

    /** 当前缓存占用字节数。 */
    public long cacheBytes() {
        return cache.totalBytes();
    }

    /** 清空音频缓存。 */
    public void clearCache() {
        cache.clear();
        AppLog.w(TAG, "已清空音频缓存");
    }

    /** 是否可用（已配置且未关闭）。 */
    public boolean isUsable() {
        return !closed && client != null && client.isUsable();
    }

    /**
     * 列目录（异步）。
     *
     * @param dir 目录路径；null 用配置里的根目录
     */
    public void list(final String dir, final ListCallback callback) {
        final String target = dir == null || dir.isEmpty() ? config.rootPath : dir;
        final int seq = requestSeq.incrementAndGet();
        if (!isUsable()) {
            deliverList(seq, target, null, new CloudError(
                    config.isConfigured() ? CloudError.BAD_URL : CloudError.NOT_CONFIGURED, ""),
                    callback);
            return;
        }
        try {
            io.execute(new Runnable() {
                @Override
                public void run() {
                    WebDavClient.Result<List<CloudEntry>> result = client.list(target);
                    deliverList(seq, target, result.value, result.error, callback);
                }
            });
        } catch (RuntimeException closedExecutor) {
            deliverList(seq, target, null, new CloudError(CloudError.CANCELLED, ""), callback);
        }
    }

    /**
     * 取一个音频文件（缓存优先，未命中则下载）。
     *
     * <p><b>为什么不直接流播</b>：见 {@code docs/云盘音乐接入方案.md} §3.3——
     * 低版本车机的网络抖动会让边下边播变成反复卡顿。先落盘再播，断网也能接着放。
     * 但 {@link #mediaUrl(CloudEntry)} 仍然保留，供带宽充裕时直连。
     *
     * @param entry    条目
     * @param callback 回调（主线程）
     */
    public void fetch(final CloudEntry entry, final FileCallback callback) {
        final int seq = requestSeq.incrementAndGet();
        if (entry == null) {
            deliverFile(seq, null, null, new CloudError(CloudError.NOT_FOUND, ""), callback);
            return;
        }
        if (!isUsable()) {
            deliverFile(seq, entry, null, new CloudError(
                    config.isConfigured() ? CloudError.BAD_URL : CloudError.NOT_CONFIGURED, ""),
                    callback);
            return;
        }
        File cached = cache.find(entry.path);
        if (cached != null) {
            deliverFile(seq, entry, cached, CloudError.none(), callback);
            return;
        }
        try {
            io.execute(new Runnable() {
                @Override
                public void run() {
                    File target = cache.reserve(entry.path);
                    if (target == null) {
                        deliverFile(seq, entry, null,
                                new CloudError(CloudError.STORAGE, "reserve"), callback);
                        return;
                    }
                    CloudError error = client.download(entry.path, target);
                    if (!error.ok()) {
                        deliverFile(seq, entry, null, error, callback);
                        return;
                    }
                    if (config.cacheLimitBytes() > 0L) {
                        cache.trim(config.cacheLimitBytes());
                    }
                    deliverFile(seq, entry, target, CloudError.none(), callback);
                }
            });
        } catch (RuntimeException closedExecutor) {
            deliverFile(seq, entry, null, new CloudError(CloudError.CANCELLED, ""), callback);
        }
    }

    /**
     * 直连流播地址（不下载）。
     *
     * <p>返回的 URL 与认证头只应交给同进程的播放内核，**不许打印、不许落盘**。
     *
     * @param entry 条目
     * @return 播放来源；不可用时返回 null
     */
    public ExoPlayback.Source streamSource(CloudEntry entry) {
        if (entry == null || !isUsable() || !entry.isAudio()) {
            return null;
        }
        String url = client.mediaUrl(entry.path);
        if (url == null) {
            return null;
        }
        java.util.Map<String, String> headers = null;
        String authorization = client.authorizationHeader();
        if (authorization != null) {
            headers = new java.util.HashMap<String, String>(1);
            headers.put("Authorization", authorization);
        }
        return ExoPlayback.Source.remote(url, headers, entry.name);
    }

    /** 上层目录（根目录仍是根）。 */
    public String parentOf(String dir) {
        String parent = WebDavPath.parent(dir);
        if (parent == null || !WebDavPath.isInside(config.rootPath, parent)) {
            return config.rootPath;
        }
        return parent;
    }

    /** 关闭：作废在途请求、清密码副本、收线程。可重复调用。 */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        requestSeq.incrementAndGet();
        WebDavClient current = client;
        client = null;
        if (current != null) {
            current.close();
        }
        if (password != null) {
            CloudCredentialCodec.wipe(password);
            password = null;
        }
        io.shutdown();
    }

    // ---------------- 内部 ----------------

    private void deliverList(final int seq, final String dir, final List<CloudEntry> entries,
                             final CloudError error, final ListCallback callback) {
        if (callback == null) {
            return;
        }
        final List<CloudEntry> safe = entries == null
                ? null : java.util.Collections.unmodifiableList(entries);
        final CloudError safeError = error == null ? new CloudError(CloudError.UNKNOWN, "") : error;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (closed || seq != requestSeq.get()) {
                    return;              // 页面已关 / 已切目录：晚到的结果丢弃
                }
                callback.onList(dir, safe, safeError);
            }
        });
    }

    private void deliverFile(final int seq, final CloudEntry entry, final File local,
                             final CloudError error, final FileCallback callback) {
        if (callback == null) {
            return;
        }
        final CloudError safeError = error == null ? new CloudError(CloudError.UNKNOWN, "") : error;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (closed || seq != requestSeq.get()) {
                    return;
                }
                callback.onFile(entry, local, safeError);
            }
        });
    }

    private static char[] copyOf(char[] source) {
        return source == null ? null : java.util.Arrays.copyOf(source, source.length);
    }

    private static File cacheRootOf(android.content.Context context) {
        if (context == null) {
            return null;
        }
        android.content.Context app = context.getApplicationContext();
        return (app != null ? app : context).getCacheDir();
    }
}
