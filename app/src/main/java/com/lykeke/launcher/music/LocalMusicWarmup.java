package com.lykeke.launcher.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.log.AppLog;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>修的缺陷</b>：扫描此前只在<b>打开曲库页</b>时才触发
 * （{@code LauncherPages.openMusicLibrary()} → {@code rescanLocalLibrary()}）。
 * 结果是「MediaStore 里明明有 6 首歌，曲库页却一直是空的」——
 * 曲库不是扫不出来，是<b>还没人让它扫</b>。用户必须先点一次重扫才看得见歌，
 * 而他并不知道要这么做。
 *
 * <p><b>怎么修</b>：进程启动时排一个<b>延迟</b>任务，到点在后台线程扫一次，
 * 结果落进 {@link LocalScanCache}；曲库页后到时直接领走（见 {@code LocalLibrary}）。
 *
 * <p><b>为什么必须延迟、且不建播放内核</b>（硬约束：冷启动不得变慢）：
 * <ol>
 *   <li>{@link #schedule} 只排一个 {@code postDelayed}，主线程上是「往消息队列塞一条」，
 *       不到 1 微秒；</li>
 *   <li>到点时首帧早已画完（实测 {@code Displayed} 约 0.7~0.8 秒，
 *       本类默认延迟 {@link #DELAY_MS}=1500ms），扫盘不占首帧；</li>
 *   <li>本类<b>不</b> new {@code MusicPageController}：那会建播放器、起两条线程、
 *       读一遍队列落盘。预热只需要「查一遍 MediaStore」这一件事，就直接用
 *       {@link LocalMusicScanner}；</li>
 *   <li>扫描自己起一条 {@code MIN_PRIORITY} 线程，跑完即退，不留常驻线程。</li>
 * </ol>
 *
 * <p><b>只扫一次</b>：判据在 {@link LocalScanCache#needsWarmup}（已有结果 / 正在扫 /
 * 扫完了是空，三种都不再起）。因此「每次启动都重扫」不会发生——
 * 车机上每次启动扫一遍全盘是白烧 IO。
 *
 * <p><b>日志脱敏</b>：只记条数与耗时，不记任何文件名、路径、账号。
 */
public final class LocalMusicWarmup {

    /** 日志标签（验证脚本按它 grep）。 */
    public static final String TAG = "LocalMusic";

    /**
     * 首帧之后多久开始扫。
     *
     * <p>1500ms：实测冷启动 {@code Displayed} 在 0.7~0.8 秒，留出近一倍余量，
     * 慢车（首帧 1.2~1.4 秒）也不至于在首帧前抢主线程。再短就没余量了。
     */
    public static final long DELAY_MS = 1500L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 只排一次（重复调用是空操作）：冷启动可能因配置变更再来一遍 {onCreate}。 */
    private static boolean scheduled;

    private LocalMusicWarmup() {
    }

    /**
     * 排一次启动预热（默认延迟）。
     *
     * @param context 任意 Context；{@code null} 时忽略
     */
    public static void schedule(Context context) {
        schedule(context, DELAY_MS);
    }

    /**
     * 排一次启动预热。
     *
     * @param context 任意 Context；{@code null} 时忽略（不崩，只是不预热）
     * @param delayMs 延迟毫秒；<b>强制</b>不小于 {@link #DELAY_MS}，见类注释的冷启动约束
     */
    public static void schedule(final Context context, long delayMs) {
        if (context == null) {
            return;
        }
        synchronized (LocalMusicWarmup.class) {
            if (scheduled) {
                return;                 // 进程内只排一次
            }
            scheduled = true;
        }
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final long delay = Math.max(DELAY_MS, delayMs);
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                runNow(app);
            }
        }, delay);
    }

    /**
     * 立刻跑一次预热（延迟到期时调；{@code schedule(null, …)} 之外不经公开入口）。
     *
     * <p>判据不成立时只记一行日志就返回——「已有结果」是常态，不是异常。
     *
     * @param app 应用上下文；{@code null} 时忽略
     */
    static void runNow(final Context app) {
        if (app == null) {
            return;
        }
        int cached = LocalScanCache.size();
        boolean scanning = LocalScanCache.scanning();
        boolean settled = LocalScanCache.settled();
        if (!LocalScanCache.needsWarmup(scanning, settled, cached)) {
            AppLog.w(TAG, "启动预热跳过：已有 " + cached + " 首 / 正在扫=" + scanning
                    + " / 已收尾=" + settled);
            return;
        }
        LocalScanCache.beginScan();
        AppLog.w(TAG, "启动预热开始：延迟 " + DELAY_MS + "ms 后后台扫一次本地曲库");
        Thread worker;
        try {
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    scan(app);
                }
            }, "lykeke-warmup-scan");
            worker.setPriority(Thread.MIN_PRIORITY);   // 不跟首屏抢 CPU
            worker.start();
        } catch (RuntimeException e) {
            // 起不了线程只是这次没预热，下次打开曲库页仍会扫（别把启动拖垮）
            LocalScanCache.settle(null);
            AppLog.w(TAG, "启动预热线程创建失败：" + e.getClass().getSimpleName());
        }
    }

    /**
     * 后台扫描本体：一次查完、分批发布、最后收尾。
     *
     * <p><b>发布切回主线程</b>：{@link LocalScanCache} 不切线程，订阅方（曲库页）
     * 在回调里直接刷视图。后台线程发布等于在后台线程碰 View。
     *
     * <p>所有异常都收口成「本次预热失败」：预热是<b>附加</b>能力，
     * 失败时曲库页自己那条扫描路径仍然完好，绝不能因为预热抛异常把进程带走。
     *
     * @param app 应用上下文
     */
    private static void scan(Context app) {
        final long beginMs = System.currentTimeMillis();
        final List<LocalSong> collected = new ArrayList<LocalSong>();
        try {
            LocalMusicScanner scanner = new LocalMusicScanner(
                    app, CapabilityGate.getInstance().sdkInt());
            scanner.scan(new ILocalMusicScanner.ScanCallback() {
                @Override
                public void onBatch(List<LocalSong> batch) {
                    if (batch != null) {
                        collected.addAll(batch);
                    }
                    postPublish(new ArrayList<LocalSong>(collected));
                }

                @Override
                public void onFinished(final int total) {
                    // settle 里会再 publish 一次（收尾那一份才是最终态）
                    final List<LocalSong> last = new ArrayList<LocalSong>(collected);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            LocalScanCache.settle(last);
                        }
                    });
                    // 脱敏：只记条数与耗时，不记文件名与路径
                    AppLog.w(TAG, "启动预热扫完：" + total + " 首，耗时 "
                            + (System.currentTimeMillis() - beginMs) + "ms");
                }
            });
        } catch (RuntimeException e) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    LocalScanCache.settle(null);
                }
            });
            AppLog.w(TAG, "启动预热失败：" + e.getClass().getSimpleName());
        }
    }

    /** 把一份快照切回主线程发布（预热是后台线程扫的）。 */
    private static void postPublish(final List<LocalSong> snapshot) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                LocalScanCache.publish(snapshot);
            }
        });
    }

    /** 单测复位（生产不用）：让下一次 {@link #schedule} 真的排一次。 */
    static void resetForTest() {
        synchronized (LocalMusicWarmup.class) {
            scheduled = false;
        }
        LocalScanCache.clear();
    }
}
