package com.lykeke.launcher.music;

import android.content.Context;

/**
 *
 * <p><b>为什么单独一个类</b>：记一次播放这件事有<b>两个触发点</b>——
 * 音乐页起播（{@link MusicPageView#onTrack}）与曲库页起播
 * （{@link MusicLibraryPageView#onTrack}，它同时管着最近 / 详情两页）。
 * 两处各写一遍「取 Store → add(path)」就是两份会走样的代码，
 * 而且将来再加一个触发点（比如队列页起播）就要再抄一遍。
 *
 * <p><b>只做一件事：把一首记进 {@link RecentStore}</b>。
 * <b>顺序、上限、去重、落盘</b>全由那个 Store 管——
 * UI 不自己解析 JSON、不自己排序、不自己截断（派单 §2.1 的硬要求）。
 *
 * <p><b>为什么只在「真的开始播」时记</b>：{@code onTrack(song, true)} 是播放器
 * 真的出声那一刻；点了但文件打不开（U 盘被拔）时回调的是 {@code onPlayFailed}，
 * 那一首**不进**最近播放——「最近播过」必须是事实。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicRecentRecorder {

    /** 最近播放的真相（可能为 null：拿不到落盘源时不记）。 */
    private final RecentStore store;

    /**
     * @param context 任意 Context；内部经 {@link MusicStores} 取那个进程单例
     */
    MusicRecentRecorder(Context context) {
        this.store = MusicStores.recents(context);
    }

    /**
     * 记一次播放。
     *
     * @param song    正在播的那首；null 时什么都不做
     * @param playing 是否真在播
     */
    void onTrack(LocalSong song, boolean playing) {
        if (!playing || song == null || song.path == null) {
            return;
        }
        if (store == null) {
            return;
        }
        store.add(song.path);
    }
}
