package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 本地曲库最近一次扫描结果的全进程缓存（数据层，零 {@code android.*}）。
 *
 * （{@code LauncherPages.openMusicLibrary()} → {@code rescanLocalLibrary()}）。
 * 于是「模拟器里 MediaStore 明明有 6 首歌，用户却只看到空曲库」——
 * 不是扫不出来，是<b>还没扫</b>。修法是把扫描提到启动后延迟触发一次，
 * 而启动时扫出来的结果必须有个跟页面生命周期无关的落脚点，否则用户打开曲库那一刻
 * 又从零开始。本类就是那个落脚点。
 *
 * <p><b>为什么不让启动扫描顺手建一个播放内核</b>：预热只需要「查一遍 MediaStore」，
 * 不该建播放器、不该起进度节拍、不该读队列落盘。{@link LocalMusicWarmup} 因此
 * 直接驱动 {@link LocalMusicScanner}，结果写进本类。
 *
 * <p><b>三态</b>：
 * <ul>
 *   <li>{@link #scanning()}：有一路扫描正在跑（启动预热或曲库页自己发起的）；</li>
 *   <li>{@link #settled()}：最近一次扫描已经收尾（结果可能为空，那也是事实）；</li>
 *   <li>{@link #snapshot()}：最近一次发布的曲目快照。</li>
 * </ul>
 * 三者合起来足够回答「要不要现在扫一次」（见 {@link #needsWarmup}）与
 * 「要不要等一等」（{@link #addListener}）。
 *
 * <p><b>并发</b>：写入方在后台扫描线程，读取方在任意线程。三个字段 {@code volatile}，
 * 快照列表每次发布都换成一份新的 {@code unmodifiableList}，读者永远看不到半张表。
 * 监听表用 {@link CopyOnWriteArrayList}：订阅只在曲库页打开时发生一次，读多写少。
 *
 * <p><b>回调线程</b>：本类不切线程——{@link Listener} 在<b>发布者所在的线程</b>上被调用。
 * 生产上发布者是主线程（{@code LocalLibrary} 的批次回调已用 {@code main.post} 切过；
 * 预热那一路由 {@link LocalMusicWarmup} 自己切），订阅方因此可以直接碰视图。
 */
public final class LocalScanCache {

    /** 曲库变化的订阅方（曲库页打开时挂上，关了摘掉）。 */
    public interface Listener {
        /** 曲目快照变了。 */
        void onSongs(List<LocalSong> songs);

        /** 扫描收尾了。 */
        void onFinished(int total);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<Listener>();

    /** 最近一次发布的曲目快照（不可变；未扫过时是空表）。 */
    private static volatile List<LocalSong> songs = Collections.emptyList();

    /** 是否有一路扫描正在跑。 */
    private static volatile boolean scanning;

    /** 最近一次扫描是否已收尾。 */
    private static volatile boolean settled;

    private LocalScanCache() {
    }

    /** 曲目快照（不可变）；从没扫过时是空表，永不为 {@code null}。 */
    public static List<LocalSong> snapshot() {
        return songs;
    }

    /** 快照条数。 */
    public static int size() {
        return songs.size();
    }

    /** 有没有曲目（判断「曲库已就绪」只看这一条）。 */
    public static boolean hasSongs() {
        return !songs.isEmpty();
    }

    /** 是否有一路扫描正在跑。 */
    public static boolean scanning() {
        return scanning;
    }

    /** 最近一次扫描是否已收尾。 */
    public static boolean settled() {
        return settled;
    }

    /**
     * 订阅曲库变化。
     *
     * @param listener 订阅方；{@code null} 与重复订阅都忽略
     */
    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    /**
     * 退订。<b>页面关掉时必须调</b>，否则静态表会一直引用已销毁的视图。
     *
     * @param listener 订阅方；{@code null} 忽略
     */
    public static void removeListener(Listener listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    /** 宣布一路扫描开始（重复调用无副作用）。 */
    public static void beginScan() {
        scanning = true;
        settled = false;
    }

    /**
     * 发布一批结果（覆盖式：调用方给的是「当前已扫到的全部」，不是增量）。
     *
     * @param all 全部曲目；{@code null} 视作空表
     */
    public static void publish(List<LocalSong> all) {
        List<LocalSong> copy = new ArrayList<LocalSong>();
        if (all != null) {
            copy.addAll(all);
        }
        songs = Collections.unmodifiableList(copy);
        notifySongs(songs);
    }

    /**
     * 宣布扫描收尾（本次结果已是最终态）。
     *
     * @param all 最终曲目；{@code null} 表示不改内容、只改状态
     */
    public static void settle(List<LocalSong> all) {
        if (all != null) {
            publish(all);
        }
        scanning = false;
        settled = true;
        int total = songs.size();
        for (Listener listener : LISTENERS) {
            listener.onFinished(total);
        }
    }

    /**
     * 要不要现在做一次启动预热扫描。
     *
     * <p><b>纯函数</b>（判据都以入参给出）：单测能把「已有结果不重扫」、
     * 「有人在扫就不叠一路」、「扫完了是空也不再自动扫」逐条钉死，不必真起线程。
     * 生产调用方 {@link LocalMusicWarmup} 把三个字段读出来传进来。
     *
     * <p><b>为什么「扫完了且为空」不再自动扫</b>：车机上「曲库为空」是真实现状
     * （没拷歌进来）。每次启动都重扫一遍只是在白烧 IO；用户拷完歌走手动重扫入口。
     *
     * @param scanning  是否已有扫描在跑
     * @param settled   最近一次是否已收尾
     * @param songCount 缓存里的曲目数
     * @return true 表示该起一次预热扫描
     */
    public static boolean needsWarmup(boolean scanning, boolean settled, int songCount) {
        if (scanning) {
            return false;               // 已经有人在扫，再叠一路只会让两份结果互相覆盖
        }
        if (songCount > 0) {
            return false;               // 已有结果，直接用，不重扫
        }
        return !settled;                // 扫完了还是空：那是事实，不自动重试
    }

    /**
     * 打开曲库时该不该用缓存：有结果就直接显示，不必再扫一遍。
     *
     * @param settled   最近一次是否已收尾
     * @param songCount 缓存里的曲目数
     * @return true 表示缓存里有可直接显示的曲目
     */
    public static boolean hasReusableResult(boolean settled, int songCount) {
        return settled && songCount > 0;
    }

    /** 清空缓存与订阅（恢复出厂设置 / 单测复位）。 */
    public static void clear() {
        songs = Collections.emptyList();
        scanning = false;
        settled = false;
        LISTENERS.clear();
    }

    /** 派发曲目快照；单个订阅方抛异常不影响其余订阅方。 */
    private static void notifySongs(List<LocalSong> current) {
        for (Listener listener : LISTENERS) {
            try {
                listener.onSongs(current);
            } catch (RuntimeException ignored) {
                // 某个页面的渲染炸了不该连带别人的曲库一起停更
            }
        }
    }
}
