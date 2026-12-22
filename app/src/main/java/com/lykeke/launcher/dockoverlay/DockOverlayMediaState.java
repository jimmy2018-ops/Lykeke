package com.lykeke.launcher.dockoverlay;

import com.lykeke.launcher.music.NowPlaying;

/**
 * 悬浮 Dock 展开态「当前播放」该显示什么、播放键画哪个图标（业务领域层，纯 Java）。
 *
 * <p><b>本类零 {@code android.*} import</b>（连 {@code R} 都不引），只依赖既有
 * {@code music/NowPlaying} 那个不可变值对象，因此能在 JVM 单测里逐条钉死规则，
 * 不需要模拟器、不需要真实媒体会话。
 *
 * <p><b>红线一：没有真实媒体信息就整组不出现</b>。{@link NowPlaying#isValid()} 为 false
 * （无歌名无歌手）时 {@link #hasTrack()} 为 false，界面把三个控制键连同文字一起收起来，
 * 只剩既有占位「暂无媒体信息」。<b>不许</b>显示灰色假按钮——点了没反应的键比没有更糟。
 *
 * <p><b>红线二：播放态未知不许编</b>。{@code NowPlaying#playing} 是个 {@link Boolean}，
 * 通知里没带这一项时是 {@code null}——它不表示「暂停」，只表示「不知道」。
 * 这种情况画「播放 / 暂停合一」的形态，绝不声称正在播或已暂停。
 *
 * {@code DockOverlayService#mediaLine} 一字不差（歌名 + {@code " - "} + 歌手，缺哪项不拼哪项），
 * 迁移到这里是为了让「要不要显示控制键」和「文字显示什么」由同一个对象一次性给出，
 * 免得界面上出现「有歌名但没键」这种半截状态。
 */
public final class DockOverlayMediaState {

    /** 播放键的三种形态：已知在播 → 画暂停；已知暂停 → 画播放；不知道 → 合一。 */
    public static final int ICON_PLAY = 0;
    public static final int ICON_PAUSE = 1;
    public static final int ICON_UNKNOWN = 2;

    /** 没有任何媒体信息：占位文字、不显示控制键。唯一的一份「空」实例。 */
    private static final DockOverlayMediaState NONE =
            new DockOverlayMediaState("", null, false);

    /** 已拼好的一行字（歌名 - 歌手）；空串表示没有曲目。 */
    private final String line;

    /** 播放态；null 表示系统没给，不等于暂停。 */
    private final Boolean playing;

    /** 有没有真实曲目：决定三个控制键出不出现。 */
    private final boolean hasTrack;

    private DockOverlayMediaState(String line, Boolean playing, boolean hasTrack) {
        this.line = line;
        this.playing = playing;
        this.hasTrack = hasTrack;
    }

    /**
     * 从一条播放信息组装状态。
     *
     * @param now 当前播放信息；null 与「无效信息」等价
     * @return 永不为 null；没有曲目时返回 {@link #none()}
     */
    public static DockOverlayMediaState of(NowPlaying now) {
        if (now == null || !now.isValid()) {
            return NONE;
        }
        return new DockOverlayMediaState(lineOf(now), now.playing, true);
    }

    /** 没有媒体信息的状态：占位文字、无控制键、播放态未知。 */
    public static DockOverlayMediaState none() {
        return NONE;
    }

    /**
     * 有没有真实曲目。
     *
     * @return true 才允许显示三个控制键
     */
    public boolean hasTrack() {
        return hasTrack;
    }

    /**
     * 「当前播放」那一行字。
     *
     * @return 歌名 - 歌手；没有曲目时是空串（界面此时显示占位）
     */
    public String line() {
        return line;
    }

    /**
     * 播放态。
     *
     * @return {@code TRUE} 在播 / {@code FALSE} 暂停 / {@code null} 系统没给
     */
    public Boolean playing() {
        return playing;
    }

    /**
     * 播放 / 暂停键该画哪种形态。
     *
     * <p>入参是 {@link Boolean} 而不是 boolean，就是为了让「不知道」能如实表达出来：
     * 把 null 当 false 处理，界面会在音乐明明放着的时侯显示一个「播放」键。
     *
     * @param playing 播放态；null 表示未知
     * @return {@link #ICON_PAUSE}（在播，键的动作是暂停）／{@link #ICON_PLAY}（暂停中）／
     *         {@link #ICON_UNKNOWN}（未知，画合一形态）
     */
    public static int playPauseIcon(Boolean playing) {
        if (playing == null) {
            return ICON_UNKNOWN;
        }
        return playing ? ICON_PAUSE : ICON_PLAY;
    }

    /**
     * 本状态的播放键形态，等价于 {@code playPauseIcon(playing())}。
     *
     * @return 三态之一
     */
    public int playPauseIcon() {
        return playPauseIcon(playing);
    }

    /**
     * 三个控制键是否可用：等于 {@link #hasTrack()}。
     *
     * <p>单列一个方法而不是让调用方自己判 {@code hasTrack()}，是因为界面里
     * 「要不要显示」与「点了有没有意义」必须同一个判断，否则迟早出现
     * 「键还在但点了没反应」的中间态。
     *
     * @return true 表示可以显示并响应点击
     */
    public boolean controlsAvailable() {
        return hasTrack;
    }

    @Override
    public String toString() {
        return "DockOverlayMediaState{" + (hasTrack ? line : "<none>")
                + ", playing=" + playing + '}';
    }

    /**
     * 拼「歌名 - 歌手」：缺哪项不拼哪项，中间那个分隔符只出现一次。
     *
     * 是调用点从服务挪到本类，界面上看到的字没有任何一处改动。
     */
    private static String lineOf(NowPlaying now) {
        StringBuilder sb = new StringBuilder();
        if (now.title != null && !now.title.isEmpty()) {
            sb.append(now.title);
        }
        if (now.artist != null && !now.artist.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" - ");
            }
            sb.append(now.artist);
        }
        return sb.toString();
    }
}
