package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 可编辑播放队列（纯 Java，零 {@code android.*}）：曲目路径表 + 每行的批 + 一个当前下标。
 *
 * <p><b>为什么单独一个类</b>：队列的「上移下移 / 移除 / 环形步进」是一套纯算术，
 * 但要跟播放器状态绑在一起写就只能在真机上点。抽成不碰 Android 的值对象后，
 * 「移掉当前曲之后下标该指哪儿」这类最容易错的边界能在 JVM 里一条条钉死。
 *
 * <p><b>只存路径 + 下标 + 批</b>：队列不持有 {@link LocalSong} 对象——曲目元数据可能因重扫而变，
 * 队列里的身份只有路径。要用元数据时由持有方按路径去曲库里查（查不到就跳过该行）。
 *
 * <p><b>批（{@link QueueGroup}）与下标同序</b>：{@code groups[i]} 永远是
 * {@code paths[i]} 那一首「从哪一批来的」。两条表长度恒等由本类自己保证——
 * 分开放两张表最容易出的错就是某次 {@code remove} 只删了一边，之后整条队列的组头
 * 全部错位一格，而界面上看不出错。
 *
 * <p><b>为什么「跨组不许挪」写在数据层</b>：分组语义是「同一批的歌必须连续」。
 * 若允许把一首歌挪进别的组，那个组的组头（「叶惠美 · 3 首」）当场就是假的。
 * 这条规则与其让界面记得判、不如让 {@link #move} 直接拒绝——界面拿到 {@code false}
 * 时的表现就是已有的「到头了就停」，不算新交互。
 *
 * <p><b>下标修正口径</b>（三条，全部有单测）：
 * <ul>
 *   <li>移除当前曲：下标<b>不动</b>，于是自动指到「原来的下一首」；
 *       若移除的是最后一首，则回退到新的最后一首；队列清空后为 {@code -1}；</li>
 *   <li>移除当前曲<b>之前</b>的曲：下标 {@code -1}，当前曲不变；</li>
 *   <li>移动当前曲：下标跟着它走；移动别的曲：若跨越了当前曲，下标 {@code ±1} 修正，
 *       保证 {@link #current()} 仍然指向同一首歌。</li>
 * </ul>
 *
 * <p><b>环形步进</b>：{@link #next(int)} 直接复用 {@link SongIndex#wrap}，
 * 与本地曲库 / 云盘目录同一个口径（到头回第一首，往前越界到最后一首）。
 *
 * <p><b>线程</b>：非线程安全，只应由持有播放状态的那一侧（播放页控制器）单线程访问；
 * 需要跨线程读就用 {@link #tracks()} 拿副本。
 */
public final class PlayQueue {

    /** 队列曲目路径。 */
    private final List<String> paths = new ArrayList<String>();
    /** 每一首属于哪一批；长度恒等于 {@link #paths}。 */
    private final List<QueueGroup> groups = new ArrayList<QueueGroup>();
    /** 当前曲目下标；{@code -1} 表示队列空或还没有选定。 */
    private int cursor = -1;

    /**
     * 整体换一批曲目，全部归「本地曲库整库」。
     *
     * <p>这是老口径（没有组信息的调用方）：{@code null} 会静默变成「整库」，
     * 界面顶多画一个「本地曲库」的组头——比画一个「未分组」更接近这些调用方的真实语义
     * （它们都在「按曲库顺序重建队列」那条路上）。
     *
     * @param tracks     曲目路径
     * @param startIndex 起始下标，越界时钳到 {@code [0, size)}（{@link SongIndex#clamp} 口径）
     */
    public void setTracks(List<String> tracks, int startIndex) {
        setTracks(tracks, null, startIndex);
    }

    /**
     * 整体换一批曲目，并逐行给出「从哪一批来」。
     *
     * <p>{@code null} / 空表 → 清空队列，下标 {@code -1}；元素里的 {@code null} 与空白项跳过；
     * 重复路径<b>保留</b>（同一首歌在一张歌单里出现两次是合法的，队列按位置区分）。
     *
     * <p>{@code groups} 与 {@code tracks} <b>按下标对齐</b>，但两者会在过滤掉空路径时
     * 一起丢同一行；{@code groups} 为 {@code null}、或比 {@code tracks} 短、
     * 或某一行是 {@code null} 时，那一行归 {@link QueueGroup#library()}。
     *
     * @param tracks     曲目路径
     * @param groups     每一行的批；允许 {@code null}
     * @param startIndex 起始下标，越界时钳到 {@code [0, size)}
     */
    public void setTracks(List<String> tracks, List<QueueGroup> groups, int startIndex) {
        paths.clear();
        this.groups.clear();
        if (tracks != null) {
            for (int i = 0; i < tracks.size(); i++) {
                String path = tracks.get(i);
                if (path == null || path.trim().isEmpty()) {
                    continue;
                }
                paths.add(path.trim());
                this.groups.add(groupAtOrLibrary(groups, i));
            }
        }
        cursor = SongIndex.clamp(startIndex, paths.size());
    }

    /** 取第 i 行的批；缺项 / {@code null} 一律当「本地曲库整库」。 */
    private static QueueGroup groupAtOrLibrary(List<QueueGroup> groups, int index) {
        if (groups == null || index < 0 || index >= groups.size()) {
            return QueueGroup.library();
        }
        QueueGroup group = groups.get(index);
        return group == null ? QueueGroup.library() : group;
    }

    /**
     * 队列曲目<b>副本</b>，顺序即播放顺序。
     *
     * <p>返回新列表：界面会拿它渲染列表，直接交出内部表就会让「界面删了一项」变成
     * 「队列被改了但没人知道」。
     */
    public List<String> tracks() {
        return new ArrayList<String>(paths);
    }

    /** 每一行的批<b>副本</b>，与 {@link #tracks()} 同序同长。 */
    public List<QueueGroup> groups() {
        return new ArrayList<QueueGroup>(groups);
    }

    /**
     * 第 index 行属于哪一批。
     *
     * @param index 行下标
     * @return 那一行的批；越界返回 {@link QueueGroup#ungrouped()}（不抛）
     */
    public QueueGroup groupOf(int index) {
        if (index < 0 || index >= groups.size()) {
            return QueueGroup.ungrouped();
        }
        QueueGroup group = groups.get(index);
        return group == null ? QueueGroup.ungrouped() : group;
    }

    /** 队列长度（曲目数，与批的数量恒等）。 */
    public int size() {
        return paths.size();
    }

    /** 当前曲目下标；队列空或未选定时为 {@code -1}。 */
    public int index() {
        return cursor;
    }

    /**
     * 只挪当前下标，<b>不动曲目与批</b>（队列页点某一首用）。
     *
     * <p>为什么不复用 {@link #setTracks}：那条路会重建两张表，
     * 点一首歌不该把「每一首属于哪一批」再猜一遍。
     *
     * @param index 目标下标，越界时钳到 {@code [0, size)}
     * @return 挪完之后的下标
     */
    public int setIndex(int index) {
        cursor = SongIndex.clamp(index, paths.size());
        return cursor;
    }

    /** 当前曲目路径；队列空或下标失效时返回 {@code null}。 */
    public String current() {
        return cursor >= 0 && cursor < paths.size() ? paths.get(cursor) : null;
    }

    /**
     * 把 {@code from} 位置的曲目挪到 {@code to} 位置（上移 = {@code to = from - 1}）。
     *
     * <p>当前曲目<b>跟着走</b>：移动的就是当前曲目时下标变为 {@code to}；移动别的曲目时，
     * 若它与当前曲目交换了相对次序，下标 {@code ±1} 修正——{@link #current()} 前后必须是同一首。
     *
     * <p><b>跨批一律拒绝</b>（见类注释）：{@code from} 与 {@code to} 两行的批不同就返回
     * {@code false}，队列一个字都不动。
     *
     * @return {@code true} 表示队列真的变了；下标越界 / {@code from == to} / 跨批返回 {@code false}
     */
    public boolean move(int from, int to) {
        int size = paths.size();
        if (size == 0 || from < 0 || from >= size || to < 0 || to >= size || from == to) {
            return false;
        }
        if (!groupOf(from).sameAs(groupOf(to))) {
            return false;
        }
        String moved = paths.remove(from);
        QueueGroup movedGroup = groups.remove(from);
        paths.add(to, moved);
        groups.add(to, movedGroup);
        cursor = movedCursor(from, to);
        return true;
    }

    /** {@link #move} 的游标推算：先把「被移动项跨过的位置」折算掉，再看插入点。 */
    private int movedCursor(int from, int to) {
        if (cursor < 0) {
            return -1;
        }
        if (cursor == from) {
            return to;
        }
        int adjusted = cursor > from ? cursor - 1 : cursor;
        return adjusted >= to ? adjusted + 1 : adjusted;
    }

    /**
     * 移除 {@code index} 位置的曲目。
     *
     * <p>下标修正见类注释：移除当前曲后<b>指向原来的下一首</b>；移除的是最后一首时回退一首；
     * 移除当前曲之前的曲目则下标 {@code -1}。
     *
     * @return {@code true} 表示真的移掉了；下标越界返回 {@code false}
     */
    public boolean remove(int index) {
        int size = paths.size();
        if (index < 0 || index >= size) {
            return false;
        }
        paths.remove(index);
        groups.remove(index);
        if (paths.isEmpty()) {
            cursor = -1;
        } else if (index < cursor) {
            cursor--;
        } else if (index == cursor) {
            cursor = Math.min(cursor, paths.size() - 1);
        }
        return true;
    }

    /** 清空队列（下标回到 {@code -1}）。重复调用结果一致。 */
    public void clear() {
        paths.clear();
        groups.clear();
        cursor = -1;
    }

    /**
     * 环形步进并<b>把当前下标移过去</b>（{@code +1} 下一首 / {@code -1} 上一首）。
     *
     * <p>这一步同时是「取值」与「落位」：播放页拿到返回值直接播，再回读 {@link #index()}
     * 就是新的当前曲。做成只算不改的话，队列类就退化成一个转发
     * {@link SongIndex#wrap} 的空壳。
     *
     * @param step {@code +1} / {@code -1}，其它整数同样按环形折算
     * @return 新的当前下标；队列空返回 {@code -1}（下标不变）
     */
    public int next(int step) {
        int target = SongIndex.wrap(paths.size(), cursor, step);
        cursor = target;
        return target;
    }

    @Override
    public String toString() {
        return "PlayQueue(" + paths.size() + " tracks, " + groups.size()
                + " groups, current=" + cursor + ")";
    }
}
