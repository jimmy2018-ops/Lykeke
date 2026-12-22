package com.lykeke.launcher.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.music.source.MergedSong;
import com.lykeke.launcher.music.source.SourceLibrary;
import com.lykeke.launcher.music.source.SourceSync;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 *
 * <p><b>它收的是哪几件事</b>：曲库页要「进页就同步一次」、服务器页要「按刷新重新同步」，
 * 两处都要知道「现在同步到哪一步了」。这三件事若各写一遍，就会出现两条同步线程、
 * 两个 {@code SourceSync} 取消标志互相踩、两个页面各说各话——
 *
 * <p><b>为什么不是 UI 层的类</b>：它持有线程与 {@code Handler}，生命周期跟着进程走，
 * 不跟着某个页面走。曲库页关掉之后服务器页还能继续同步——那是「配置」的生命周期，
 * 不是「这一屏」的生命周期。
 *
 * <p><b>线程模型</b>：网络请求跑在一条低优先级 IO 线程上（{@code SourceLibrary#refresh}
 * 的回调就在那条线程上），**切回主线程由本类做**——界面回调一律在主线程，
 * 这是 {@code MusicPageController.Listener} 早就定下的口径。
 *
 * <p><b>没配来源时一个请求都不发</b>：{@code SourceLibrary#refresh} 自己判
 * {@code hasConfiguredSource()}，没配就直接回调空结果。绝大多数车机上用户根本没接 NAS，
 * 每次进曲库页都发一轮请求既没意义、又会让「连不上」天天出现。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与 {@code music.source} 的公开类型，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public final class MusicSources {

    /**
     * 同步过程的回调（<b>全部在主线程</b>）。
     *
     * <p>「开始了」与「有结果了」分两条：界面要能在同步期间显示「正在连服务器…」，
     * 而那段时间里什么结果都还没有。
     */
    public interface Listener {

        /** 同步开始了（一个请求已经发出）。 */
        void onSourcesSyncStarted();

        /**
         * 同步有结果了。
         *
         * @param songs  合流后的曲目（本机在前、远端在后）
         * @param result 本次结果（含错误）
         */
        void onSourcesRefreshed(List<MergedSong> songs, SourceSync.Result result);
    }

    /** 进程单例（volatile + 双检锁）。 */
    private static volatile MusicSources instance;

    private final SourceLibrary library;

    /** 切回主线程用。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 一条低优先级 IO 线程（同步跑在上面）。 */
    private final ExecutorService io;

    /** 听同步结果的页面（曲库页 / 服务器页）。 */
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /** 是否正在同步（在途时不再发第二轮）。 */
    private volatile boolean refreshing;

    /**
     * @param library 远端来源门面；不可为 {@code null}
     */
    private MusicSources(SourceLibrary library) {
        this.library = library;
        this.io = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "lykeke-music-source");
                thread.setPriority(Thread.MIN_PRIORITY + 2);
                return thread;
            }
        });
    }

    /**
     * 取进程单例。
     *
     * @param context 任意 Context；{@code null} 时返回 {@code null}（调用方显示错误态）
     * @return 运行时；拿不到落盘源时返回 {@code null}
     */
    public static MusicSources get(Context context) {
        if (context == null) {
            return null;
        }
        if (instance == null) {
            synchronized (MusicSources.class) {
                if (instance == null) {
                    SourceLibrary lib = MusicStores.sources(context);
                    if (lib == null) {
                        return null;
                    }
                    instance = new MusicSources(lib);
                }
            }
        }
        return instance;
    }

    /** 远端来源门面（页面取配置与合流列表用）。 */
    public SourceLibrary library() {
        return library;
    }

    /** 订阅同步结果。 */
    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /** 退订（页面关掉时必须调，否则静态单例会一直引用着它）。 */
    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /**
     * 拉一次全部来源。
     *
     * <p><b>已在途就什么都不做</b>：曲库页进页要拉一次、服务器页按刷新也要拉，
     * 两次撞在一起时发两轮请求只会让服务端更忙，且两轮结果会互相覆盖。
     *
     * <p><b>没配来源时不发请求</b>（由 {@code SourceLibrary#refresh} 自己判）。
     */
    public void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        for (Listener listener : listeners) {
            listener.onSourcesSyncStarted();
        }
        library.refresh(new SourceSync.Executor() {
            @Override
            public void execute(Runnable task) {
                io.execute(task);
            }
        }, new SourceLibrary.Callback() {
            @Override
            public void onRefreshed(final List<MergedSong> songs, final SourceSync.Result result) {
                postResult(songs, result);
            }
        });
    }

    /** 结果切回主线程再发给界面（界面回调一律在主线程）。 */
    private void postResult(final List<MergedSong> songs, final SourceSync.Result result) {
        main.post(new Runnable() {
            @Override
            public void run() {
                refreshing = false;
                for (Listener listener : listeners) {
                    listener.onSourcesRefreshed(songs, result);
                }
            }
        });
    }
}
