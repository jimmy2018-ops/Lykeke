package com.lykeke.launcher.music.source;

import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.music.LocalSong;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 远端来源对曲库的唯一出口（业务层）。
 *
 * <p><b>它解决什么</b>：曲库页此刻只认一份 {@code List<LocalSong>}。远端来源要「合进去」，
 * 就得有人记住「上次拉到哪些远端曲目」「现在正在拉吗」「失败了该显示哪句话」。
 * 这三件事各自属于不同对象（{@link SourceStore} / {@link SourceSync} / 缓存），
 * 让界面自己拼会出现「页面重进一次就丢结果」「两个页面各拉一遍」这类问题。
 * 收在一个门面里，界面只需要 {@link #merged(List)} 一个方法。
 *
 * <p><b>冷启动先读落盘索引</b>：此前远端列表只活在内存里，冷启动后必须重拉；
 * 车机熄火即断电、地库常没网，于是「没网时远端歌直接消失」。现在构造时先读一次
 * {@link SourceIndexStore}，<b>立即可见</b>；后台 {@link #refresh} 成功后再落盘覆盖。
 * 界面仍然只调 {@link #merged(List)}，无感。
 *
 * <p><b>为什么不直接返回 {@code List<LocalSong>}</b>：远端曲目没有本机文件，
 * 伪装成 {@code LocalSong} 会让播放入口拿着一个假路径去 {@code new File(path)} 然后失败。
 * 所以出口是 {@link MergedSong}：本机行带 {@code LocalSong}、远端行带 {@link RemoteTrack}，
 * 两者对界面暴露同一套「曲名 / 歌手 / 时长」方法，行渲染因此不用改。
 * <b>两种行都能播</b>：本机行走 {@code new File(path)}，远端行走
 * {@link #sourceOf(MergedSong)} 现拼的流地址。
 *
 * <p><b>线程</b>：{@link #refresh} 在调用方给的执行器上跑，回调也在那条线程上；
 * {@link #merged} 可在任意线程读（远端列表是 volatile 引用的不可变表）。
 */
public final class SourceLibrary {

    private final SourceStore store;
    private final SourceSync sync;
    /** 离线索引；{@code null} 表示这台机器上没有落盘介质（门面照常工作，只是不落盘）。 */
    private final SourceIndexStore index;

    /** 上次拉到的远端曲目（不可变表，整体替换而不是原地改）。 */
    private volatile List<RemoteTrack> remote = Collections.emptyList();
    /** 上次拉取的结果（含错误）；从没拉过时为 {@code null}。 */
    private volatile SourceSync.Result lastResult;

    /**
     * 不带离线索引的门面。
     *
     * @param store 来源配置
     * @param sync  同步器；不可为 {@code null}
     */
    public SourceLibrary(SourceStore store, SourceSync sync) {
        this(store, sync, null);
    }

    /**
     * @param store 来源配置
     * @param sync  同步器；不可为 {@code null}
     * @param index 离线索引；{@code null} 表示不落盘（冷启动就只有实时结果）
     */
    public SourceLibrary(SourceStore store, SourceSync sync, SourceIndexStore index) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        if (sync == null) {
            throw new IllegalArgumentException("sync 不能为 null");
        }
        this.store = store;
        this.sync = sync;
        this.index = index;
        // 冷启动第一件事：把上次的索引读出来，让「曲库页一打开就有远端歌」成立。
        // 放在构造里而不是 merged() 里：merged 会被界面高频调用，每次读盘会卡住列表滚动。
        this.remote = index == null ? Collections.<RemoteTrack>emptyList() : index.load();
    }

    /** 来源配置（界面「添加来源」页直接用）。 */
    public SourceStore store() {
        return store;
    }

    /** 离线索引；没接介质时为 {@code null}。 */
    public SourceIndexStore index() {
        return index;
    }

    /** 取消在途同步。 */
    public void cancel() {
        sync.cancel();
    }

    /** 上次拉到的远端曲目（只读）。冷启动时是索引里的内容。 */
    public List<RemoteTrack> remoteTracks() {
        return remote;
    }

    /** 上次拉取的结果；从没拉过返回 {@code null}。 */
    public SourceSync.Result lastResult() {
        return lastResult;
    }

    /** 当前这份远端列表是不是从索引恢复的（还没真正连过服务器）。 */
    public boolean showingIndexOnly() {
        return lastResult == null && !remote.isEmpty();
    }

    /**
     * 有没有配好的来源（没配就不该发任何请求）。
     *
     * @return {@code true} 表示至少有一条填了地址
     */
    public boolean hasConfiguredSource() {
        for (SourceConfig config : store.all()) {
            if (config.configured()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 后台拉一次全部来源，完成后回调。
     *
     * <p><b>没配来源时直接回调空结果、不发请求</b>：绝大多数车机上用户根本没配 NAS，
     * 每次进曲库页都发一轮请求既没意义、又会让「连不上」的提示天天出现。
     *
     * <p><b>成功才落盘</b>：失败时保留旧索引——一次超时不该把离线歌单清空。
     * 只有「确实拉到了曲目」才覆盖；拉到空表也不覆盖，因为「服务器回了个空库」与
     * 「服务器刚才出错了」在结果里长得一样，宁可留旧数据到下一次成功。
     *
     * @param executor 执行器
     * @param callback 回调（可为 {@code null}）
     */
    public void refresh(final SourceSync.Executor executor, final Callback callback) {
        if (!hasConfiguredSource()) {
            lastResult = new SourceSync.Result();
            if (callback != null) {
                callback.onRefreshed(merged(null), lastResult);
            }
            return;
        }
        final List<SourceConfig> configs = store.all();
        sync.syncAsync(configs, executor, new SourceSync.Callback() {
            @Override
            public void onResult(SourceSync.Result result) {
                lastResult = result;
                applyResult(result);
                if (callback != null) {
                    callback.onRefreshed(merged(null), result);
                }
            }
        });
    }

    /**
     * 把一次同步结果落到内存与索引。
     *
     * <p>被取消的结果不落盘：用户中途切走了页面，那份表可能只拉到一半（前两台服务器
     * 有歌、后两台还没问），写进去会把「上次完整的歌单」换成一份残缺的。
     */
    private void applyResult(SourceSync.Result result) {
        if (result == null) {
            return;
        }
        if (result.cancelled || !result.hasTracks()) {
            return;
        }
        remote = RemoteTrack.copyOf(result.tracks);
        if (index != null) {
            index.save(remote);
        }
    }

    /**
     * 把本机曲库与上次拉到的远端曲目合起来。
     *
     * @param localSongs 本机曲库（可为 {@code null}）
     * @return 合流后的列表（不可变，本机在前）
     */
    public List<MergedSong> merged(List<LocalSong> localSongs) {
        return LibraryMerge.merge(localSongs, remote);
    }

    /**
     * 合流后的本机曲目（队列 / 收藏 / 最近播放只该看这些——它们按路径存）。
     *
     * @param localSongs 本机曲库
     * @return 本机曲目，保持原顺序
     */
    public List<LocalSong> playable(List<LocalSong> localSongs) {
        List<LocalSong> out = new ArrayList<LocalSong>();
        if (localSongs != null) {
            out.addAll(localSongs);
        }
        return out;
    }

    /**
     * 一行该用什么播。
     *
     * <p>三种情形：
     * <ul>
     *   <li>本机行 → {@code ExoPlayback.Source.local(new File(path), 曲名)}；</li>
     *   <li>远端行 → {@link SourcePlayable#playable} 现拼流地址；</li>
     *   <li>拼不出来 → {@code null}，原因见 {@link #explain(MergedSong)}。</li>
     * </ul>
     *
     * <p><b>为什么每次调用都重算</b>：远端地址里带一次性凭据（Subsonic 的盐、
     * Emby 的 {@code PlaySessionId}），缓存一份 URL 反复播放会被服务端判成重放。
     * 本机行也重算：{@code new File} 是轻对象，且文件可能刚被 U 盘拔出。
     *
     * <p>调用方拿到 {@code null} 时应当查 {@link #explain} 并显示那句话，
     * 而不是沉默——「点了没反应」是本工程明确要消灭的那个现象。
     *
     * <p><b>为什么不叫 {@code playable}</b>：本类已有
     * {@link #playable(List)}（只取本机曲目，按路径存的那批），两个 {@code playable}
     * 重载会让 {@code playable(null)} 在编译期歧义。名字分开，调用处也更好读：
     * 「这一行该用什么播」= {@code sourceOf}。
     *
     * @param song 合流后的一行
     * @return 播放来源；{@code null} 表示此刻放不了
     */
    public ExoPlayback.Source sourceOf(MergedSong song) {
        if (song == null) {
            return null;
        }
        if (song.isLocal()) {
            return ExoPlayback.Source.local(new File(song.local.path), song.title());
        }
        return SourcePlayable.playable(configOf(song.remote), song.remote);
    }

    /**
     * 这一行为什么放不了（能放时返回空串）。
     *
     * @param song 合流后的一行
     * @return 一句话；能播时为空串
     */
    public String explain(MergedSong song) {
        if (song == null) {
            return "没有选中曲目";
        }
        if (song.isLocal()) {
            return new File(song.local.path).isFile() ? "" : "本机文件不在了，可能被拔掉了";
        }
        SourceConfig config = configOf(song.remote);
        if (config == null) {
            return "找不到这条曲目所属的来源";
        }
        return SourcePlayable.explain(config, song.remote);
    }

    /**
     * 找一条远端曲目所属的来源配置。
     *
     * <p>按<b>显示名</b>匹配而不是地址：{@link RemoteTrack#sourceLabel} 里存的正是
     * {@link SourceConfig#name()}（同步时从配置传进解析器）。改了地址就是另一台服务器，
     * 但那时列表里的曲目本身也已经作废（下次同步会全换一批），不会走到这里。
     *
     * @param track 远端曲目
     * @return 配置；找不到返回 {@code null}
     */
    private SourceConfig configOf(RemoteTrack track) {
        if (track == null) {
            return null;
        }
        for (SourceConfig config : store.all()) {
            if (config.name().equals(track.sourceLabel)) {
                return config;
            }
        }
        return null;
    }

    /** 拉取完成后的回调（在同步线程上触发，切主线程是调用方的事）。 */
    public interface Callback {
        /**
         * @param songs  合流后的列表
         * @param result 本次结果（含错误）
         */
        void onRefreshed(List<MergedSong> songs, SourceSync.Result result);
    }
}

