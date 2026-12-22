package com.lykeke.launcher.dashboard;

/**
 * 一次仪表多媒体卡摘要（不可变值对象，domain 层）。
 *
 * <p><b>与 {@link NaviCastInfo} 的关系</b>：两条独立的线。导航投屏走
 * {@link IDashboardCast}，多媒体卡走 {@link IDashboardMediaCast}，互不替代、互不推导。
 * 仪表上导航画面和多媒体画面本来就是两个插槽，把它们并进一个契约会让
 * 「本机能推导航但推不了媒体」这种真实组合无法表达。
 *
 * <p><b>封面不是 Bitmap</b>：本类只承载<b>已压好的字节</b>（{@link #cover}）与
 * <b>它的字节数</b>（{@link #coverBytes}）。为什么不在值对象里放 {@code Bitmap}：
 * <ol>
 *   <li>domain 层不许 import {@code android.graphics}（与 {@link NaviCastInfo} 同一口径，
 *       值对象要能在纯 JVM 上单测）；</li>
 *   <li>更重要的：<b>压缩必须发生在跨进程调用之前</b>。把 {@code Bitmap} 交给 data 层
 *       再压，等于默认「data 层也会记得压」——Binder 事务（约 1MB）一旦超限，
 *       抛的是 {@code TransactionTooLargeException}，catch 到时进程可能已经不可用了。
 *       所以本类要求<b>调用方给的就是压好的字节</b>，{@link #coverBytes} 是那份字节的
 *       真实长度，不是估算。</li>
 * </ol>
 *
 * <p><b>null 语义</b>：{@code title} / {@code artist} 归一为空串（不为 null）；
 * {@code cover == null} 或 {@code coverBytes == 0} 表示<b>没有封面</b>——
 * 二者必须同时成立才算一致。
 *
 * <p><b>未知数值用负数</b>：{@link #UNKNOWN} 表示「播放器没报」，不填 0 冒充「播到开头」。
 */
public final class MediaCastInfo {

    /** 未知数值：进度、时长统一用 -1，避免与合法的 0 混淆。 */
    public static final long UNKNOWN = -1L;

    /** 没有在播内容时的空摘要，见 {@link #idle()}。 */
    public static final int STATE_IDLE = 0;
    /** 暂停。 */
    public static final int STATE_PAUSED = 1;
    /** 播放中。 */
    public static final int STATE_PLAYING = 2;
    /** 停止 / 结束（与「暂停」区分：停止要清卡，暂停不必）。 */
    public static final int STATE_STOPPED = 3;

    /** 歌名；空串 = 无。 */
    public final String title;

    /** 歌手；空串 = 无。 */
    public final String artist;

    /** 播放态：{@link #STATE_IDLE} / {@link #STATE_PAUSED} / {@link #STATE_PLAYING} / {@link #STATE_STOPPED}。 */
    public final int state;

    /** 当前播放进度（毫秒）；{@link #UNKNOWN} = 播放器没报。 */
    public final long positionMs;

    /** 曲目总时长（毫秒）；{@link #UNKNOWN} = 播放器没报。 */
    public final long durationMs;

    /**
     * <b>已压好</b>的封面字节（JPEG / PNG）；null = 无封面。
     *
     * <p>此字段是包内可见的：外部拿封面只能经 {@link #coverBytes()} 判有无，
     * 不许自己再压一次或改尺寸——压缩策略只有一处（{@code dashboard/MediaCoverBudget}）。
     */
    public final byte[] cover;

    /** {@link #cover} 的真实字节数；0 = 无封面。 */
    public final int coverBytes;

    /**
     * @param title      歌名；null 归一为空串
     * @param artist     歌手；null 归一为空串
     * @param state      播放态常量
     * @param positionMs 进度毫秒；负数归一为 {@link #UNKNOWN}
     * @param durationMs 时长毫秒；负数归一为 {@link #UNKNOWN}
     * @param cover      <b>已压好</b>的封面字节；可 null
     */
    public MediaCastInfo(String title, String artist, int state,
                         long positionMs, long durationMs, byte[] cover) {
        this.title = title != null ? title : "";
        this.artist = artist != null ? artist : "";
        this.state = state;
        this.positionMs = positionMs >= 0L ? positionMs : UNKNOWN;
        this.durationMs = durationMs >= 0L ? durationMs : UNKNOWN;
        this.cover = cover;
        this.coverBytes = cover != null ? cover.length : 0;
    }

    /**
     * 空摘要：播放停止 / 无在播内容时推这一份，仪表上的卡片据此清空。
     *
     * <p>为什么要有一个显式空值而不是「推 null」：契约里的 null 语义留给
     * 「调用方说不上来」，清卡是<b>一个明确的动作</b>，两者不能混。
     */
    public static MediaCastInfo idle() {
        return new MediaCastInfo("", "", STATE_IDLE, UNKNOWN, UNKNOWN, null);
    }

    /** 有没有可展示的内容（歌名或歌手至少一个非空）。 */
    public boolean hasContent() {
        return !title.isEmpty() || !artist.isEmpty();
    }

    /** 有没有封面字节。 */
    public boolean hasCover() {
        return coverBytes > 0;
    }

    /**
     * 内容是否相同（不含进度）。用于「切歌 → 必须清封面」与「只是进度走字 → 不必重推封面」。
     *
     * <p>封面<b>刻意不参与</b>比较：同一首歌的封面可能稍后才到，那时内容没变但必须推封面。
     * 判断要不要推封面看 {@link #hasCover()}，不看本方法。
     */
    public boolean sameContent(MediaCastInfo other) {
        if (other == null) {
            return false;
        }
        return title.equals(other.title)
                && artist.equals(other.artist)
                && state == other.state;
    }
}
