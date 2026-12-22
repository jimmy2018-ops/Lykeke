package com.lykeke.launcher.music;

/**
 * 当前正在播放的歌曲信息 + 系统报来的真实播放进度。
 *
 * <p>曲目信息来自系统通知（{@link PlayingListener}）或系统媒体会话
 * （{@link MusicSessionTracker}），都是 Android 公开通道，不是任何私有 SDK。
 * 字段全部可能为空 —— 拿到什么就填什么，调用方按需处理。
 *
 * <p><b>真实进度</b>：API 21 起 {@link MusicSessionTracker} 能把播放器的
 * {@code PlaybackState.getPosition()} 写进来；API 19 车机上永远拿不到，此时
 * {@link #hasRealPosition()} 恒为 false，歌词退回 {@link LyricClock} 的时间估算。
 * 这两个静态字段是「进程内唯一的当前播放位置」，与曲目信息同寿命：
 * 切歌、会话销毁、停止跟踪都必须清掉，否则下一首会沿用上一首的位置。
 */
public final class NowPlaying {

    /** 没有可信位置时的哨兵值，与播放器的 {@code PLAYBACK_POSITION_UNKNOWN}（-1）同义。 */
    public static final long NO_POSITION = -1L;

    /** 系统报来的真实播放位置（毫秒）；{@link #NO_POSITION} 表示没有。 */
    private static volatile long realPositionMs = NO_POSITION;

    /**
     * 系统报来的曲目总时长（毫秒）；{@link #NO_POSITION} 表示没有。
     *
     * 与位置同一条寿命规则——切歌 / 会话销毁 / 停止跟踪必须一起清，否则下一首会沿用
     * 上一首的时长，进度条直接错位（而且看起来「能用」，比隐藏更难发现）。
     */
    private static volatile long realDurationMs = NO_POSITION;

    /** 系统报来的播放态；没有会话时按「不在播」处理。 */
    private static volatile boolean realPlaying;

    /** 来源包名，比如 QQ 音乐、网易云音乐。 */
    public final String pkg;
    /** 歌名。 */
    public final String title;
    /** 歌手。 */
    public final String artist;
    /** 专辑，很多 App 不填。 */
    public final String album;
    /** 播放状态；null 表示拿不到，不代表没在播。 */
    public final Boolean playing;
    /** 时间戳，用于去重和判断新旧。 */
    public final long whenMs;

    public NowPlaying(String pkg, String title, String artist, String album,
                      Boolean playing, long whenMs) {
        this.pkg = pkg;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.playing = playing;
        this.whenMs = whenMs;
    }

    public static NowPlaying empty() {
        return new NowPlaying(null, null, null, null, null, 0);
    }

    /** 歌名和歌手都没有，说明这条通知不是有效的媒体信息。 */
    public boolean isValid() {
        return (title != null && !title.isEmpty())
                || (artist != null && !artist.isEmpty());
    }

    /**
     * 与另一条记录的内容是否相同（不含时间戳）。
     *
     * <p>切歌时通知会重发，内容变了才算新歌，
     * 只靠时间戳会把同一首歌的进度更新误判成切歌。
     */
    public boolean sameAs(NowPlaying o) {
        if (o == null) {
            return false;
        }
        return eq(pkg, o.pkg) && eq(title, o.title)
                && eq(artist, o.artist) && eq(album, o.album);
    }

    // ---------------- 真实播放进度（数据层状态） ----------------

    /**
     * 记下播放器报来的真实位置。
     *
     * @param positionMs 毫秒；负数（{@code PLAYBACK_POSITION_UNKNOWN}）等价于
     *                   {@link #clearRealPosition()}
     */
    public static void setRealPosition(long positionMs) {
        realPositionMs = positionMs < 0L ? NO_POSITION : positionMs;
    }

    /** 位置不可信（切歌 / 会话销毁 / 停止跟踪）：回到估算，绝不沿用上一首的进度。 */
    public static void clearRealPosition() {
        realPositionMs = NO_POSITION;
    }

    /** 当前真实播放位置（毫秒）；没有时返回 {@link #NO_POSITION}。 */
    public static long realPositionMs() {
        return realPositionMs;
    }

    /** 有没有可信的真实位置。歌词时钟先问这个，再决定用真实值还是估算。 */
    public static boolean hasRealPosition() {
        return realPositionMs >= 0L;
    }

    /**
     *
     * @param durationMs 毫秒；负数或 0 等价于 {@link #clearRealDuration()}
     *                   （0 秒的歌不存在，报 0 就是「没有」）
     */
    public static void setRealDuration(long durationMs) {
        realDurationMs = durationMs <= 0L ? NO_POSITION : durationMs;
    }

    /** 时长不可信（切歌 / 会话销毁 / 停止跟踪）：进度条回到不可拖，绝不沿用上一首的时长。 */
    public static void clearRealDuration() {
        realDurationMs = NO_POSITION;
    }

    /** 当前真实总时长（毫秒）；没有时返回 {@link #NO_POSITION}。 */
    public static long realDurationMs() {
        return realDurationMs;
    }

    /** 有没有可信的真实时长。进度条能不能拖先问这一句（配合有没有真实位置）。 */
    public static boolean hasRealDuration() {
        return realDurationMs > 0L;
    }

    /** 记下播放器报来的播放态；只认播放中 / 暂停这类明确状态，由调用方判定后传入。 */
    public static void setRealPlaying(boolean playing) {
        realPlaying = playing;
    }

    /** 最近一次由系统会话报来的播放态；没有会话时为 false。 */
    public static boolean realPlaying() {
        return realPlaying;
    }

    private static boolean eq(String a, String b) {
        if (a == null || a.isEmpty()) {
            return b == null || b.isEmpty();
        }
        return a.equals(b);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(title != null ? title : "?");
        if (artist != null && !artist.isEmpty()) {
            sb.append(" - ").append(artist);
        }
        if (pkg != null) {
            sb.append("（").append(pkg).append("）");
        }
        return sb.toString();
    }
}
