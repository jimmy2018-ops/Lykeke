package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudPlaySource;

import java.util.List;

/**
 * 音乐页的页面回调契约（UI 层与业务层之间唯一的缝）。
 *
 * <p>由 {@link MusicPageController.Listener} 继承，界面实现它。单独一个文件是为了让
 * 接口连同注释有地方放，而不必挤在控制器里——控制器的 500 行门槛是给「编排逻辑」的，
 * 不该被一段接口声明吃掉 40 行。
 *
 *
 * <p><b>为什么</b>：曲库页（{@link MusicLibraryPageView}）只关心「曲库变了」与「哪首在播」，
 * 其余九条对它毫无意义，却要写九段 {@code @Override} 空方法——那是 30 行纯噪声，
 * 而曲库页正卡在 500 行门槛上（{@code check_thresholds.py} 报 506 行）。
 * 空实现写在接口里之后，每个页面只实现它**真的要用**的那几条；
 * 音乐页（{@code MusicPageView}）仍然是全实现的，行为一个字节都没变。
 *
 * <p><b>为什么只有 {@code onSongs} / {@code onTrack} 保留为抽象</b>：
 * 这两条是「页面此刻该显示什么」的来源，漏实现就是一张永远空着的页面——
 * 编译器应当拦住这种漏。其余九条都有「不关心」这个合理语义，
 * 保留抽象只会逼调用方写空方法。
 *
 * <p><b>线程</b>：全部在主线程回调。界面实现里可以直接碰 View，不必自己 {@code post}。
 */
public interface MusicPageListener {

    /** 曲库发生变化（扫描中会多次回调）。 */
    void onSongs(List<LocalSong> songs);

    /** 当前曲目与播放态变化；song 为 null 表示没有可播的曲目。 */
    void onTrack(LocalSong song, boolean playing);

    /** 歌词行变化（不显示歌词的页面不用实现）。 */
    default void onLyric(List<LyricLine> lines) {
    }

    /** 进度刷新（不显示进度的页面不用实现）。 */
    default void onProgress(int positionMs, int durationMs) {
    }

    /** 本地 / 云端文件打不开（损坏 / U 盘被拔 / 网络断了）。 */
    default void onPlayFailed(LocalSong song) {
    }

    /** 进度条 seek 没做成：收到必须<b>回弹</b>并给一次人话提示（没有进度条的页面不用实现）。 */
    default void onSeekRejected() {
    }

    /**
     *
     * @param source 新的来源态
     */
    default void onSourceChanged(CloudPlaySource source) {
    }

    /**
     *
     * @param dir      当前目录（规范化）；根目录为 {@code "/"}
     * @param entries  条目（目录在前）；加载失败时为空表
     * @param loading  是否仍在加载
     * @param message  失败时的人话说明；正常为空串
     */
    default void onCloudEntries(String dir, List<CloudEntry> entries, boolean loading,
                                String message) {
    }

    /**
     *
     * <p><b>为什么单独一条回调</b>：切到收音机是异步的，从点击到结论之间有几百毫秒到
     * 5 秒的空档。这段空档必须有明确反馈——否则用户按一下什么都没发生，会再按好几下。
     * 本回调只报「在连 / 连完了」两态，成败由 {@link #onSourceChanged} 与
     * {@link #onRadioFailed} 分别表达。
     *
     * @param connecting true 表示正在连接车机收音机；false 表示已收口（成功或失败）
     */
    default void onRadioConnecting(boolean connecting) {
    }

    /**
     *
     * <p>与 {@link #onPlayFailed} 分开：那条是「这一首歌播不了」，本条是「这一档来源换不过去」。
     * 混用会让用户在切源失败时看到「这首歌播不了」，与实际发生在两件不同的事。
     *
     * @param result {@link MusicSourceHost#RADIO_UNAVAILABLE} 等失败码
     */
    default void onRadioFailed(int result) {
    }
}
