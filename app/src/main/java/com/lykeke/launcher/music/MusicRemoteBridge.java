package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.music.source.MergedSong;
import com.lykeke.launcher.music.source.SourceLibrary;

import java.util.List;

/**
 *
 * <p><b>它收的是哪几件事</b>：
 * <ul>
 *   <li>本机曲库 + 上次拉到的远端曲目 → <b>一份合流列表</b>（本机在前、远端在后）；</li>
 *   <li>点一行远端曲目 → <b>拼出播放来源</b>并交给播放内核；</li>
 *   <li>拼不出来时 → <b>一句人话</b>（界面显示它，不静默）。</li>
 * </ul>
 *
 * <p><b>为什么单独一个类</b>：{@code MusicLibraryPageView} 卡在 500 行纯代码门槛，
 * 而这三件事与「曲库现在显示什么分类」是两条互不相干的话。
 *
 * <p><b>「点了真的出声」的完整链路</b>：
 * <pre>
 *   点远端行
 *     → MusicLibraryRemoteRow.OnPick
 *     → 本类 play(mergedSong)
 *     → SourceLibrary.sourceOf(row)          ← 拼流地址（带一次性凭据）
 *     → ExoPlayback.Source
 *     → MusicPageController.playRemote(source, song)   ← 既有播放内核
 *     → ExoPlayback.play(source) → ExoPlayer 出声
 * </pre>
 *
 * <p><b>为什么每次点播都重算</b>：远端地址里带一次性凭据
 * （Subsonic 的盐、Emby 的 {@code PlaySessionId}），缓存一份 URL 反复用会被服务端判成重放。
 * 这一层不缓存任何 URL（{@code SourceLibrary} 那一侧也是这么设计的）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code cloud.ExoPlayback}
 * 与 {@code music.source} 的公开类型，不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicRemoteBridge {

    /** 远端来源门面（配置与合流都走它）。 */
    private final SourceLibrary library;

    /** 播放编排（把播放来源交给既有播放内核）。 */
    private final MusicPageController controller;

    /**
     * 上一次合流的表（本机在前、远端在后）。
     *
     * <p><b>为什么存在桥上而不是页面上</b>：合流表有三处要用它
     * （铺列表、算「N 首可播」的远端条数、点远端行找播放来源），
     * 放在页面上就成了页面自己的一份状态——那正是本工程反复要消除的东西。
     */
    private List<MergedSong> merged = java.util.Collections.emptyList();

    /**
     * @param library   远端来源门面；{@code null} 时全部退回「只有本机」
     * @param controller 播放编排；{@code null} 时点了不发声
     */
    MusicRemoteBridge(SourceLibrary library, MusicPageController controller) {
        this.library = library;
        this.controller = controller;
    }

    /** 远端来源门面（页面取配置用）。 */
    SourceLibrary library() {
        return library;
    }

    /** 有没有配过来源（没配就不发任何同步请求）。 */
    boolean hasConfiguredSource() {
        return library != null && library.hasConfiguredSource();
    }

    /**
     * 把本机曲库与远端曲目合起来，并**记住这一份**。
     *
     * @param locals 本机曲库快照（已按曲名排好序）
     * @return 合流后的列表（本机在前、远端在后）；没有门面时原样返回本机
     */
    List<MergedSong> merge(List<LocalSong> locals) {
        List<MergedSong> next = library == null
                ? localOnly(locals) : library.merged(locals);
        merged = next == null ? java.util.Collections.<MergedSong>emptyList() : next;
        return merged;
    }

    /** 上一次合流的表。 */
    List<MergedSong> merged() {
        return merged;
    }

    /** 合流表里的远端曲目条数（「N 首可播」那条计数要它）。 */
    int remoteCount() {
        int count = 0;
        for (MergedSong song : merged) {
            if (song != null && !song.isLocal()) {
                count++;
            }
        }
        return count;
    }

    /** 没有门面时把本机曲库包成合流表（本机在前、远端在后）。 */
    private static List<MergedSong> localOnly(List<LocalSong> locals) {
        List<MergedSong> out = new java.util.ArrayList<MergedSong>();
        if (locals != null) {
            for (LocalSong song : locals) {
                if (song != null) {
                    out.add(MergedSong.ofLocal(song));
                }
            }
        }
        return out;
    }

    /**
     * 播一行（远端或本机）。
     *
     * <p><b>本机行走既有那条路</b>（{@code playAt}），远端行走
     * {@link MusicPageController#playRemote}——**两条路共用同一个播放内核**，
     * 不新造第二条播放路径。
     *
     * @param song  合流后的一行
     * @param local 本机行在曲库里的下标（本机行走它；远端行传 {@code -1}）
     */
    void play(MergedSong song, int local) {
        if (song == null) {
            return;
        }
        if (song.isLocal()) {
            if (controller != null && local >= 0) {
                controller.playAt(local);
            }
            return;
        }
        playRemote(song);
    }

    /**
     * 播一行远端曲目（**真的出声**）。
     *
     * <p>拼不出地址时返回 {@code false}，界面据此显示 {@link #explain} 那句话——
     * 绝不静默（那正是本工程反复禁止的「点了没反应」）。
     *
     * @param song 那一行
     * @return true 表示已交给播放内核
     */
    boolean playRemote(MergedSong song) {
        if (library == null || controller == null || song == null) {
            return false;
        }
        ExoPlayback.Source source = library.sourceOf(song);
        if (source == null) {
            return false;
        }
        return controller.playRemote(source, RemoteSongAdapter.toSong(song));
    }

    /**
     * 这一行为什么放不了（能放时返回空串）。
     *
     * @param song 那一行
     * @return 一句话；能放时为空串
     */
    String explain(MergedSong song) {
        if (library == null) {
            return "还没有配置音乐服务器";
        }
        return library.explain(song);
    }
}
