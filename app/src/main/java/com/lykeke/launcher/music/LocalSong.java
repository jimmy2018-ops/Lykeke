package com.lykeke.launcher.music;

/**
 * 一首本地音频文件（扫盘结果）。
 *
 * <p>与在线源的 {@link Song} 分开：本地文件以「文件路径」为唯一标识，
 * 时长来自 MediaStore 元数据，没有 mid / coverUrl 这类在线字段。
 */
public class LocalSong {

    /** MediaStore 的 _id，用于后续更新或删除。 */
    public final long id;
    /** 曲名，缺失时为 "未知曲目"。 */
    public final String title;
    /** 歌手，缺失时为 "未知歌手"。 */
    public final String artist;
    /** 专辑，可能为空串。 */
    public final String album;
    /** 时长，毫秒。 */
    public final long durationMs;
    /** 文件绝对路径。 */
    public final String path;
    /** 文件大小，字节。 */
    public final long size;

    public LocalSong(long id, String title, String artist, String album,
                     long durationMs, String path, long size) {
        this.id = id;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.durationMs = durationMs;
        this.path = path;
        this.size = size;
    }

    /** 时长秒数，取整到秒（向下）。 */
    public int durationSec() {
        if (durationMs <= 0) {
            return 0;
        }
        return (int) (durationMs / 1000);
    }

    /** 形如 "3:05" 的时长文本，时长未知时返回 "--:--"。 */
    public String durationText() {
        int sec = durationSec();
        if (sec <= 0) {
            return "--:--";
        }
        int m = sec / 60;
        int s = sec % 60;
        StringBuilder sb = new StringBuilder(8);
        sb.append(m).append(':');
        if (s < 10) {
            sb.append('0');
        }
        sb.append(s);
        return sb.toString();
    }

    @Override
    public String toString() {
        return title + " - " + artist + "  <" + durationText() + ">  " + path;
    }
}
