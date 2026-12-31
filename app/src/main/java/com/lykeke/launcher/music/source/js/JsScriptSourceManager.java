package com.lykeke.launcher.music.source.js;

import android.util.Log;

import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * JS 音源脚本的生命周期与调用编排。
 *
 * <p><b>冷启动绝不碰引擎</b>：本类构造时不加载 {@code .so}、不建 QuickJS Context、
 * 不跑脚本。真正装引擎发生在第一次取流（{@link #resolveStreamUrl}）里，
 * 而且是「用户点了 JS 源歌曲」那一刻。桌面首屏因此完全没有 JNI 加载成本。
 *
 * <p><b>同一时刻只有一份运行时</b>：QuickJS 的 Context 不是线程安全的，
 * 所有调用一律排到一条专线上（{@link #engineThread}）。取流超时后那条调用线程可能还在跑，
 * 所以超时不是「直接关引擎」——那样会在另一个线程正在用它时把内存释放掉。
 * 正确做法是记账（{@link #wedged}）：超时之后先把状态标脏，下次取流前重建，
 * 由重建负责关旧运行时；这条路径保证 native 不会被跨线程释放。
 *
 * <p><b>URL 变了就重建</b>：同一份脚本地址复用运行时（脚本里的缓存、健康度都还有效）；
 * 地址一变，旧脚本的逻辑和旧地址的凭据都不再适用，关掉重建是最省心的正确做法。
 *
 * <p><b>失败可重试</b>：装载失败或取流异常都会把 {@link #engine} 清空，
 * 于是下一次点击会重新装一遍，而不是把一个坏状态永久缓存下去。
 *
 * <p><b>分层</b>：本类只依赖 {@link JsEngineHost} 与 {@link JsSourceProtocol}，
 * 不知道 QuickJS、不知道 HTTP，也不知道界面。引擎真身由 {@link JsScriptSourceManager.Factory}
 * 注入，单测用内存假实现替换。
 */
public final class JsScriptSourceManager {

    private static final String TAG = "LykekeJsSource";

    /** 单次取流的等待上限：脚本自身总超时 8 s，这里留出装载与调度的余量。 */
    static final long RESOLVE_TIMEOUT_MS = 20000L;

    /** 造引擎真身的工厂；生产用 QuickJS，测试用假实现。 */
    public interface Factory {
        /**
         * @param scriptUrl 脚本地址
         * @return 尚未装载的引擎实现
         */
        JsEngineHost create(String scriptUrl);
    }

    private static volatile JsScriptSourceManager instance;

    /**
     * 取进程内唯一实例。
     *
     * @param factory 首次调用时注入的引擎工厂；已建过实例后忽略
     * @return 管理器
     */
    public static JsScriptSourceManager shared(Factory factory) {
        JsScriptSourceManager local = instance;
        if (local == null) {
            synchronized (JsScriptSourceManager.class) {
                local = instance;
                if (local == null) {
                    local = new JsScriptSourceManager(factory);
                    instance = local;
                }
            }
        }
        return local;
    }

    private final Factory factory;
    private final ThreadPoolExecutor engineThread;

    /** 当前已装载的引擎；{@code null} 表示「还没装」或「上次装失败了」。 */
    private JsEngineHost engine;
    /** {@link #engine} 对应哪份脚本地址。 */
    private String engineUrl = "";
    /** 上一条调用超时了，引擎状态不可信，下次调用前必须重建。 */
    private boolean wedged;

    /**
     * 造一个独立实例。
     *
     * <p><b>生产代码请用 {@link #shared}</b>：进程内只应该有一份运行时，
     * 两份会各建一个引擎、各自持有一份脚本缓存。这个构造器公开是为了让
     * 取证页与单测能造一个与全局无关的实例，用完即 {@link #release}。
     *
     * @param factory 引擎工厂；{@code null} 时所有取流都返回空串
     */
    public JsScriptSourceManager(Factory factory) {
        this.factory = factory;
        // 队列必须是**有缓冲**的。
        //
        // 最初用的是 SynchronousQueue：它没有缓冲，submit 的一瞬间必须有空闲线程
        // 在等着接，否则直接拒绝——而下面又开了 allowCoreThreadTimeOut，
        // 空闲 30 秒后唯一的线程会被回收。于是「隔一会儿再点一次下一首」就成了
        // RejectedExecutionException（实测，见 .gbtmp/js-e2e/）。
        // 换成 LinkedBlockingQueue 后，任务先排队，线程不在就现开一个；
        // 线程数固定为 1，串行性一分不少——QuickJS 的 Context 不能多线程同时碰。
        this.engineThread = new ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<Runnable>(), new EngineThreadFactory());
        this.engineThread.allowCoreThreadTimeOut(true);
    }

    /**
     * 给一首歌解析播放地址（阻塞，须在 IO 线程调）。
     *
     * @param scriptUrl 脚本地址（用户填的那个 URL）
     * @param song      搜索结果的歌
     * @param quality   期望音质，可为 {@code null}
     * @return 播放地址；解析不出时返回空串（原因记日志，不抛）
     */
    public String resolveStreamUrl(String scriptUrl, Song song, String quality) {
        String url = scriptUrl == null ? "" : scriptUrl.trim();
        String platform = JsSourceProtocol.platformOf(song == null ? null : song.provider);
        if (url.isEmpty() || platform == null) {
            Log.w(TAG, "取流前置条件不足：" + (url.isEmpty() ? "脚本地址为空" : "平台不支持"));
            return "";
        }
        String musicInfo = JsSourceProtocol.musicInfoOf(song, platform);
        final String eventJson = JsSourceProtocol.requestEventOf(platform, quality, musicInfo);
        final String targetUrl = url;        String reply;
        try {
            reply = runOnEngineThread(new Callable<String>() {
                @Override
                public String call() {
                    return ensureLoaded(targetUrl) ? engine.requestStream(eventJson) : "";
                }
            });
        } catch (TimeoutException e) {
            wedged = true;
            Log.w(TAG, "脚本取流超时（" + (RESOLVE_TIMEOUT_MS / 1000) + " 秒），下次点击将重建运行时");
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } catch (ExecutionException e) {
            dropEngine();
            Log.w(TAG, "脚本取流异常，已复位运行时", e.getCause());
            return "";
        }
        return acceptReply(reply);
    }

    /** 脚本回话 → 播放地址；失败时记一句人话并清掉坏状态。 */
    private String acceptReply(String reply) {
        String streamUrl = JsSourceProtocol.parseStreamUrl(reply);
        if (!streamUrl.isEmpty()) {
            Log.i(TAG, "脚本给出可播地址（" + hostOf(streamUrl) + "）");
            return streamUrl;
        }
        Log.w(TAG, "脚本未给出可播地址：" + JsSourceProtocol.errorTextOf(reply));
        return "";
    }

    /** 在引擎专线上跑一次调用，带硬超时。 */
    private String runOnEngineThread(Callable<String> task)
            throws TimeoutException, InterruptedException, ExecutionException {
        Future<String> future = engineThread.submit(task);
        try {
            return future.get(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        }
    }

    /**
     * 确保引擎处于「已装载且地址匹配」的状态。
     *
     * <p>三条分支：地址变了 → 重建；引擎是空的 → 新建；上次超时过 → 重建。
     * 三条都只在引擎专线上执行，因此绝不与正在跑的调用并发碰 native。
     *
     * @param scriptUrl 本次要用的脚本地址
     * @return {@code true} 表示引擎可用
     */
    private boolean ensureLoaded(String scriptUrl) {
        if (engine != null && (wedged || !scriptUrl.equals(engineUrl))) {
            closeQuietly(engine);
            engine = null;
            wedged = false;
        }
        if (engine != null) {
            return true;
        }
        if (factory == null) {
            Log.w(TAG, "没有可用的脚本引擎工厂");
            return false;
        }
        JsEngineHost created = factory.create(scriptUrl);
        if (created == null) {
            return false;
        }
        try {
            created.load();
        } catch (Throwable t) {
            closeQuietly(created);
            Log.w(TAG, "脚本装载失败，下次点击会重试", t);
            return false;
        }
        engine = created;
        engineUrl = scriptUrl;
        Log.i(TAG, "脚本装载完成（" + hostOf(scriptUrl) + "）");
        return true;
    }

    /** 关掉当前引擎并复位状态（异常路径用）。 */
    private void dropEngine() {
        if (engine != null) {
            closeQuietly(engine);
            engine = null;
            engineUrl = "";
        }
        wedged = false;
    }

    /** 关闭运行时（换源、退出时调）。 */
    public void release() {
        try {
            engineThread.submit(new Runnable() {
                @Override
                public void run() {
                    dropEngine();
                }
            }).get(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // 关不掉不影响正确性：进程退出时由系统回收
            Log.w(TAG, "关闭脚本运行时失败", e);
        }
    }

    private static void closeQuietly(JsEngineHost host) {
        try {
            host.close();
        } catch (Throwable t) {
            Log.w(TAG, "关闭脚本引擎失败", t);
        }
    }

    /** 日志只留 host，丢了 path 与 query：query 里可能有 apikey / token / 签名。 */
    static String hostOf(String url) {
        if (url == null) {
            return "";
        }
        int schemeEnd = url.indexOf("://");
        if (schemeEnd < 0) {
            return "";
        }
        int start = schemeEnd + 3;
        int slash = url.indexOf('/', start);
        return slash < 0 ? url.substring(start) : url.substring(start, slash);
    }

    /** 引擎专线：低优先级，名字固定，便于在 logcat 里认出是谁在跑。 */
    private static final class EngineThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "js-source-engine");
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        }
    }
}
