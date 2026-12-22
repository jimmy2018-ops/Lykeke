package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.LocalSong;

/**
 *
 * <p><b>为什么不是「把远端曲目直接转成 {@link LocalSong}」</b>：
 * {@code LocalSong.path} 的契约是「本机文件绝对路径」，队列 / 收藏 / 最近播放 / 播放内核
 * 全都拿它当身份，播放内核还会 {@code new File(path)} 判断存在性。
 * 给远端曲目编一个假路径塞进去，列表上画得出来、点下去必然失败——
 * 那正是本工程反复禁止的「画出来按了没反应」。
 *
 * <p>所以合流产物保持两态：本机曲目仍是一个 {@link LocalSong}（{@code new File} 就能播），
 * {@link SourcePlayable#playable} 现拼流地址交给播放内核，见
 * {@link SourceLibrary#sourceOf(MergedSong)}）。两种行的渲染仍是同一套版式
 * （曲名 / 歌手–专辑 / 时长），所以「行渲染不变」照旧成立。
 *
 * <p><b>本类不缓存播放来源</b>：远端地址里带一次性凭据（Subsonic 的盐、Emby 的
 * {@code PlaySessionId}），每次点播都要现拼。缓存一份 URL 反复用会被服务端判成重放。
 *
 * <p>纯数据，零 {@code android.*}，也<b>不 import {@code cloud}</b>——
 * 「怎么变成可播来源」放在 {@link SourcePlayable} 与 {@link SourceLibrary}。
 */
public final class MergedSong {

    /** 本机曲目；远端行时为 {@code null}。 */
    public final LocalSong local;
    /** 远端曲目；本机行时为 {@code null}。 */
    public final RemoteTrack remote;

    private MergedSong(LocalSong local, RemoteTrack remote) {
        this.local = local;
        this.remote = remote;
    }

    /** 造一行本机曲目。 */
    public static MergedSong ofLocal(LocalSong song) {
        return song == null ? null : new MergedSong(song, null);
    }

    /** 造一行远端曲目。 */
    public static MergedSong ofRemote(RemoteTrack track) {
        return track == null ? null : new MergedSong(null, track);
    }

    /** 是否本机曲目（决定这一行此刻能不能播）。 */
    public boolean isLocal() {
        return local != null;
    }

    /** 曲名。 */
    public String title() {
        return local != null ? local.title : remote.title;
    }

    /** 歌手。 */
    public String artist() {
        return local != null ? local.artist : remote.artist;
    }

    /** 专辑。 */
    public String album() {
        return local != null ? local.album : remote.album;
    }

    /** 时长毫秒。 */
    public long durationMs() {
        return local != null ? local.durationMs : remote.durationMs;
    }

    /** 形如 {@code 3:05} 的时长文本（与 {@code LocalSong.durationText} 同一口径）。 */
    public String durationText() {
        if (local != null) {
            return local.durationText();
        }
        return remote.durationText();
    }

    /**
     * 来源显示名：本机曲目返回空串（界面对本地行不加来源标记），远端曲目返回服务器名。
     */
    public String sourceLabel() {
        return remote == null ? "" : remote.sourceLabel;
    }

    /**
     * 行身份键：本机用路径，远端用「来源 + 服务器 id」。
     *
     * <p>两者前缀不同（本机是绝对路径，远端以 {@code label|} 起头），因此不可能撞。
     */
    public String key() {
        return local != null ? local.path : "\u0000" + remote.key();
    }

    @Override
    public String toString() {
        return title() + " - " + artist() + "  <" + durationText() + ">";
    }
}
