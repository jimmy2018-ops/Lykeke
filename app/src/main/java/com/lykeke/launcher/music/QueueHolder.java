package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 可编辑队列的宿主（业务层，零 {@code android.*}）：队列本体 + 落盘，外加「路径 ↔ 曲库下标」的换算。
 *
 * <p><b>为什么单独一个类而不是塞进 {@link MusicPageController}</b>：控制器已经守住 500 行门槛，
 * 而队列有自己的一套语义（改一次就落一次盘、步进后要把下标指回曲库里的那一首）。
 * 抽出来之后控制器只剩几条转发与两处调用点，队列规则也都能在 JVM 上单独验。
 *
 * <p><b>「路径 ↔ 下标」为什么放在这里</b>：曲库里存的是 {@link LocalSong}（带元数据），
 * 队列里只存路径。两边换算本来属于队列的用法而不是播放器的编排——播放器只想知道
 * 「下一首该播第几个」。
 *
 * <p><b>没有落盘介质时退化成纯内存队列</b>：{@code store} 为 {@code null} 时队列照常可用，
 * 只是冷启动恢复不了。这样「取不到 Context」不会让整页起不来，也便于单测。
 *
 * 是本类<b>三个「确定了当前曲」的地方</b>，每一个都在改完队列之后调一次 {@link #remember()}，
 * 由它把 {@code queue.current()} 交给 {@link RecentStore#add}——最近播放只有这一处写入点，
 * 界面不必自己再记一遍（界面那侧的起播回调也会记，但 {@link RecentStore#add} 幂等，
 * 写两次的结果与写一次相同）。顺序、置顶去重、上限淘汰全部由那个 Store 负责，本类不自己算。
 *
 * <p><b>{@code recent} 允许为 {@code null}</b>：单测与「取不到落盘源」的现场都走这条路，
 * 行为是<b>不记录、照常放歌</b>——最近播放是便利功能，缺了它队列一样能用。
 *
 * 交给 {@link PlayQueue}，落盘时 {@link QueueStore} 一并写出去。{@link #syncTo} 是
 * 「按曲库顺序整条重建」，所以它<b>恒</b>把整条归到 {@link QueueGroup#library()}——
 * 那是这条路径的真实语义（用户点的是曲库里的某一首，队列真的是整库）。
 *
 * <p><b>线程</b>：与 {@link PlayQueue} 一致，只由持有播放状态的那一侧单线程访问。
 */
final class QueueHolder {

    private final PlayQueue queue;
    private final QueueStore store;
    /** 最近播放；{@code null} 表示不记录（见类注释）。 */
    private final RecentStore recent;

    /**
     * 不记最近播放的队列（纯队列语义，单测与「取不到落盘源」用）。
     *
     * @param store 落盘；允许为 {@code null}（纯内存队列，冷启动不恢复）
     */
    QueueHolder(QueueStore store) {
        this(store, null);
    }

    /**
     * @param store  落盘；允许为 {@code null}（纯内存队列，冷启动不恢复）
     * @param recent 最近播放；允许为 {@code null}（不记录，队列照常工作）
     */
    QueueHolder(QueueStore store, RecentStore recent) {
        this.store = store;
        this.recent = recent;
        this.queue = store == null ? new PlayQueue() : store.load();
    }

    /** 队列本体（界面只读 {@code tracks()} / {@code groups()} / {@code index()} / {@code current()}）。 */
    PlayQueue queue() {
        return queue;
    }

    /** 整体换一批曲目并落盘；每一行归「本地曲库整库」（没有组信息的调用方走这条）。 */
    void setTracks(List<String> paths, int startIndex) {
        setTracks(paths, null, startIndex);
    }

    /**
     * 整体换一批曲目、逐行给出批，并落盘。
     *
     * @param paths      曲目路径
     * @param groups     每一行的批；允许 {@code null}（全部归整库）
     * @param startIndex 起始下标
     */
    void setTracks(List<String> paths, List<QueueGroup> groups, int startIndex) {
        queue.setTracks(paths, groups, startIndex);
        save();
    }

    /**
     * 挪一条并落盘。
     *
     * <p>跨批的移动由 {@link PlayQueue#move} 直接拒绝（返回 {@code false}），
     * 本类不重复判一次——判两遍就有两处会走样。
     *
     * @return {@code false} 表示下标越界 / 原地不动 / 跨批，队列与盘都没变
     */
    boolean move(int from, int to) {
        if (!queue.move(from, to)) {
            return false;
        }
        save();
        return true;
    }

    /**
     * 移除一条并落盘。
     *
     * @return {@code false} 表示下标越界，队列与盘都没变
     */
    boolean remove(int index) {
        if (!queue.remove(index)) {
            return false;
        }
        save();
        return true;
    }

    /** 清空并落盘。 */
    void clear() {
        queue.clear();
        save();
    }

    /**
     * 把当前下标移到这个路径那一首并落盘，顺带换算成曲库下标（队列页点某一行）。
     *
     * <p>路径不在队列里就什么都不做：队列的顺序是用户排的，点一个不在表里的路径
     * 不该顺手把它插进去。
     *
     * <p>只挪游标、不重建两条表：点一首歌不该把「每一首属于哪一批」再猜一遍。
     *
     * @param path  曲目路径；{@code null} 或不在队列里时下标不变
     * @param songs 曲库快照
     * @return 当前曲在曲库里的下标；没变化或这一首已不在曲库返回 {@code -1}
     */
    int select(String path, List<LocalSong> songs) {
        if (path == null) {
            return -1;
        }
        int at = queue.tracks().indexOf(path);
        if (at < 0) {
            return -1;
        }
        if (at != queue.index()) {
            queue.setIndex(at);
            save();
        }
        remember();
        return indexOfPath(songs, queue.current());
    }

    /**
     * 环形步进并落盘（下一首 / 上一首），顺带把新当前曲换算成曲库下标。
     *
     * <p>队列顺序是权威的：即使新当前曲在曲库里已经找不到（歌被删 / U 盘被拔），
     * 游标照样停在队列的这一项上——把游标退回去会让「下一首」在拔盘后反复回到同一首，
     * 用户连按几下都不动。找不到就返回 {@code -1}，由调用方报「这首播不了」。
     *
     * @param songs     曲库快照
     * @param direction {@code +1} / {@code -1}
     * @return 新当前曲在曲库里的下标；队列空或该曲已不在曲库返回 {@code -1}
     */
    int step(int direction, List<LocalSong> songs) {
        queue.next(direction);
        save();
        remember();
        return indexOfPath(songs, queue.current());
    }

    /** 写盘（幂等：内容没变就不真写，见 {@link QueueStore#save}）。 */
    private void save() {
        if (store != null) {
            store.save(queue);
        }
    }

    /**
     * 把队列对齐到曲库：完整路径顺序 + 当前曲下标，并落盘。
     *
     * <p>找不到这一首（扫盘刚清空、曲库还没回来）就什么都不做——不能拿一个 {@code -1}
     * 把用户刚建好的队列清掉。
     *
     * <p><b>整条归「本地曲库」</b>：这条路径的语义就是「按曲库顺序放，从这一首开始」，
     * 队列里装的确实是整份曲库，不是某个专辑。收藏页 / 歌单页 / 最近播放点歌也走这里，
     * 它们产出的队列同样是整库——组头照实写「本地曲库」，不骗用户。
     *
     * @param songs       曲库快照；{@code null} 当空表（此时一定找不到，等于什么都不做）
     * @param currentPath 当前曲目路径
     */
    void syncTo(List<LocalSong> songs, String currentPath) {
        int start = indexOfPath(songs, currentPath);
        if (start < 0) {
            return;
        }
        List<String> paths = pathsOf(songs);
        List<QueueGroup> groups = new ArrayList<QueueGroup>(paths.size());
        for (int i = 0; i < paths.size(); i++) {
            groups.add(QueueGroup.library());
        }
        setTracks(paths, groups, start);
        remember();
    }

    /**
     * 把队列的当前曲记进最近播放（未配 {@link #recent} 时什么都不做）。
     *
     * <p><b>只有这一个写入点</b>：{@link #select} / {@link #step} / {@link #syncTo}
     * 这三处「确定了当前曲」的地方各调一次，谁漏调都会在
     * {@code QueueHolderRecentTest} 的静态守卫里当场红——而这正是最容易发生的回归
     * （编译照过、界面照跑，只有「最近播放」悄悄少了一类歌）。
     *
     * <p>取的是 {@code queue.current()} 而不是调用方传进来的路径：三处入口拿到的路径
     * 各不相同（点的那一行 / 步进后的那一项 / 曲库快照里的那首），而「当前曲」的真相
     * 只有队列游标一处。队列空时 {@code current()} 为 {@code null}，{@link RecentStore#add}
     * 对 {@code null} 是空操作，不必在这里再判一次。
     *
     * <p>写盘失败<b>不影响</b>播放：最近播放记不上是遗憾，不是故障，队列已经先落好盘了。
     */
    private void remember() {
        if (recent != null) {
            recent.add(queue.current());
        }
    }

    /**
     * 曲库的完整路径顺序（写进队列用）。
     *
     * <p>只取非空路径：曲库里若混进一条没有路径的记录，它会变成队列里一个点不开的坑。
     */
    private static List<String> pathsOf(List<LocalSong> songs) {
        List<String> paths = new ArrayList<String>();
        if (songs == null) {
            return paths;
        }
        for (LocalSong song : songs) {
            if (song != null && song.path != null && !song.path.trim().isEmpty()) {
                paths.add(song.path);
            }
        }
        return paths;
    }

    /** 在曲库里找这个路径的下标；找不到（歌被删 / U 盘被拔）返回 {@code -1}。 */
    static int indexOfPath(List<LocalSong> songs, String path) {
        if (songs == null || path == null) {
            return -1;
        }
        for (int i = 0; i < songs.size(); i++) {
            LocalSong song = songs.get(i);
            if (song != null && path.equals(song.path)) {
                return i;
            }
        }
        return -1;
    }
}
