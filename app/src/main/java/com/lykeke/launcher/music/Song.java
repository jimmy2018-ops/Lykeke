package com.lykeke.launcher.music;

/** 一首歌曲的搜索结果。 */
public class Song {
    public Source provider;
    public String title = "";
    public String artist = "";
    public String album = "";
    /** 时长，秒。未知时为 0。 */
    public int durationSec;
    /** 各源内部的歌曲标识（mid / id / hash）。 */
    public String id = "";
    public String coverUrl = "";
    public String quality = "";

    public Song() {
    }

    public Song(Source provider) {
        this.provider = provider;
    }

    /** 形如 "5m24s" 的时长文本。 */
    public String durationText() {
        if (durationSec <= 0) {
            return "--:--";
        }
        int m = durationSec / 60;
        int s = durationSec % 60;
        return m + "m" + (s < 10 ? "0" + s : String.valueOf(s)) + "s";
    }

    @Override
    public String toString() {
        return "[" + (provider == null ? "?" : provider.id()) + "] " + title
                + " - " + artist + "  <" + durationText() + ">";
    }
}
