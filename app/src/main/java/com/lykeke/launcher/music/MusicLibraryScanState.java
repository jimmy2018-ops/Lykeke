package com.lykeke.launcher.music;

import java.util.List;

/**
 *
 * <p><b>问题</b>：`MusicPageController.Listener` 这条契约上
 * **只有** {@code onSongs(List)}，**没有**「扫完了」这一个口。
 * 而曲库页要判四态（正常 / 空 / 错误 / 加载），
 * 「加载」与「空」的区分**全靠**「扫完了没有」——
 * 扫完了还是空的才是「空态」，没扫完是「加载态」。
 *
 * <p><b>为什么判据是「这一批与上一批逐条相同」</b>：
 * {@code LocalLibrary} 在扫描收尾时会**再发一次同样的清单**
 * （{@code onFinished} 里那句 {@code sink.onSongs(songs)}），
 * 而扫描途中是**一批一批**发（每批内容都不同）。
 * 于是「内容与上一批完全一样」这一事实就等价于「这是收尾那次回放」。
 *
 * <p><b>空盘时也一样**：连续两次都是空表，第二次就收口——
 * 否则空态永远显示不出来，用户看到的会是「正在扫描曲库…」停在那儿。
 *
 * <p><b>为什么不动跨层契约</b>：给 {@code MusicPageController.Listener}
 * 加一个「扫完了」回调要过架构裁决（派单明写「不改架构三件套的接口契约」）。
 * 本类从「内容相同」这一已有事实推断，不改任何契约。
 *
 * <p><b>分层</b>：本类只 import {@code java.util.List} 与本包的类，
 * 零 {@code android.*}（可以纯 JVM 单测）。
 */
final class MusicLibraryScanState {

    /** 上一批收到的曲库。 */
    private List<LocalSong> lastBatch;

    /**
     * 收下这一批，判断「扫盘是不是已经收尾」。
     *
     * @param next 这一批收到的曲库
     * @return true 表示**扫完了**（这一批与上一批逐条相同）
     */
    boolean settle(List<LocalSong> next) {
        if (lastBatch == null || lastBatch.size() != next.size()) {
            lastBatch = next;
            return false;
        }
        for (int i = 0; i < next.size(); i++) {
            if (!samePath(lastBatch.get(i), next.get(i))) {
                lastBatch = next;
                return false;
            }
        }
        lastBatch = next;
        return true;
    }

    /** 两首歌的路径是不是同一个（null 与 null 视作同一个）。 */
    private static boolean samePath(LocalSong a, LocalSong b) {
        String pa = a == null ? null : a.path;
        String pb = b == null ? null : b.path;
        return pa == null ? pb == null : pa.equals(pb);
    }
}
