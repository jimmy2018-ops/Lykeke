package com.lykeke.launcher.music.source;

import java.util.ArrayList;
import java.util.List;

/**
 * Subsonic / Navidrome 协议里的「曲目」条目（纯数据，零 {@code android.*}）。
 *
 * <p>字段来自 Subsonic API 1.16.1 的 {@code Child} 对象：
 * {@code id} / {@code title} / {@code artist} / {@code album} / {@code duration}（秒）/
 * {@code size}（字节）/ {@code path} / {@code suffix}。
 *
 * <p><b>为什么另立一个类而不是直接产出 {@code LocalSong}</b>：
 * {@code LocalSong} 的 {@code path} 契约是「本机文件绝对路径」，队列 / 收藏 / 最近播放
 * 全都按它做身份。远端曲目此刻还没有本机文件，硬塞一个伪路径进去，播放入口会去
 * {@code new File(path)} 上做存在性检查然后失败。所以链路上分两段：
 * 解析层产出 {@link RemoteTrack}，{@link SourceSync} 再按「本机有没有对应缓存文件」
 * 决定怎么交给播放层。这条边界让「解析」能在 JVM 上单测，也让将来的流式播放
 * 只需改 {@link SourceSync} 一处。
 */
public final class RemoteTrack {

    /** Subsonic 的曲目 id（字符串；Navidrome 用 UUID）。 */
    public final String id;
    /** 曲名；缺失时为「未知曲目」。 */
    public final String title;
    /** 歌手；缺失时为空串。 */
    public final String artist;
    /** 专辑；缺失时为空串。 */
    public final String album;
    /** 时长，毫秒；未知为 0。 */
    public final long durationMs;
    /** 文件大小，字节；未知为 0。 */
    public final long size;
    /** 服务器上的相对路径（Subsonic 的 {@code path}）；可能为空。 */
    public final String remotePath;
    /** 容器后缀（{@code mp3} / {@code flac}）；可能为空。 */
    public final String suffix;
    /** 所属来源的显示名（合流时用来区分「本地」与「家里NAS」）。 */
    public final String sourceLabel;
    /**
     *
     * <p><b>为什么挂在曲目上而不是只在配置里</b>：{@code /emby/Items} 的每条曲目都不含
     * {@code UserId}（官方 OpenAPI 的 {@code BaseItemDto} 只有 {@code UserData}，没有用户 id），
     * 用户 id 是同步时另外取一次（{@code /emby/Users} 或 {@code /emby/Users/Public}）再回填的。
     * 回填到曲目上，播放时就不必再访问一次网络——点下去那一刻要的是零延迟出声。
     */
    public final String userId;

    /**
     * @param id          曲目 id，不可为 {@code null}
     * @param title       曲名
     * @param artist      歌手
     * @param album       专辑
     * @param durationMs  时长（毫秒）
     * @param size        大小（字节）
     * @param remotePath  服务器上的路径
     * @param suffix      容器后缀
     * @param sourceLabel 来源显示名
     */
    public RemoteTrack(String id, String title, String artist, String album, long durationMs,
                       long size, String remotePath, String suffix, String sourceLabel) {
        this(id, title, artist, album, durationMs, size, remotePath, suffix, sourceLabel, null);
    }

    /**
     * @param id          曲目 id，不可为 {@code null}
     * @param title       曲名
     * @param artist      歌手
     * @param album       专辑
     * @param durationMs  时长（毫秒）
     * @param size        大小（字节）
     * @param remotePath  服务器上的路径
     * @param suffix      容器后缀
     * @param sourceLabel 来源显示名
     * @param userId      Emby 用户 id；{@code null} 表示未知（Subsonic 恒为 {@code null}）
     */
    public RemoteTrack(String id, String title, String artist, String album, long durationMs,
                       long size, String remotePath, String suffix, String sourceLabel,
                       String userId) {
        this.id = id == null ? "" : id;
        this.title = blankTo(title, "未知曲目");
        this.artist = artist == null ? "" : artist;
        this.album = album == null ? "" : album;
        this.durationMs = Math.max(durationMs, 0);
        this.size = Math.max(size, 0);
        this.remotePath = remotePath == null ? "" : remotePath;
        this.suffix = suffix == null ? "" : suffix;
        this.sourceLabel = sourceLabel == null ? "" : sourceLabel;
        this.userId = userId == null || userId.trim().isEmpty() ? null : userId.trim();
    }

    /**
     * 回填 Emby 用户 id（同步阶段取到用户后调用）。
     *
     * <p>返回新对象而不是原地改：{@link #userId} 是 final，且已发出去的曲目对象可能正被
     * 界面线程遍历——就地改会读到半新半旧的状态。
     *
     * @param embyUserId 用户 id；空白时原样返回 {@code this}（不做无意义的复制）
     * @return 带用户 id 的曲目
     */
    public RemoteTrack withUserId(String embyUserId) {
        if (embyUserId == null || embyUserId.trim().isEmpty()) {
            return this;
        }
        return new RemoteTrack(id, title, artist, album, durationMs, size, remotePath, suffix,
                sourceLabel, embyUserId);
    }

    /** 时长秒数（向下取整）。 */
    public int durationSec() {
        return (int) (durationMs / 1000);
    }

    /** 形如 {@code 3:05} 的时长文本；未知时 {@code --:--}。 */
    public String durationText() {
        int sec = durationSec();
        if (sec <= 0) {
            return "--:--";
        }
        StringBuilder sb = new StringBuilder(8);
        sb.append(sec / 60).append(':');
        int rest = sec % 60;
        if (rest < 10) {
            sb.append('0');
        }
        return sb.append(rest).toString();
    }

    /** 身份键：来源 + 服务器上的 id。同一台 NAS 上不会撞，不同 NAS 之间也不会撞。 */
    public String key() {
        return sourceLabel + "|" + id;
    }

    @Override
    public String toString() {
        return title + " - " + artist + "  <" + durationText() + ">  " + sourceLabel;
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    /**
     * 把一批 {@link RemoteTrack} 压成只读表。
     *
     * @param tracks 原始表（可为 {@code null}）
     * @return 不可变副本
     */
    public static List<RemoteTrack> copyOf(List<RemoteTrack> tracks) {
        List<RemoteTrack> out = new ArrayList<RemoteTrack>();
        if (tracks != null) {
            for (RemoteTrack track : tracks) {
                if (track != null) {
                    out.add(track);
                }
            }
        }
        return java.util.Collections.unmodifiableList(out);
    }
}
