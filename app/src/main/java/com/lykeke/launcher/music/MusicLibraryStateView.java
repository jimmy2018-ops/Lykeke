package com.lykeke.launcher.music;

import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>它管的是「这一块该显示哪一句」</b>，与「怎么拼行、怎么走焦点」无关：
 * <ul>
 *   <li><b>加载</b>：正在扫盘 → 状态块显示「正在扫描…」；</li>
 *   <li><b>空</b>：扫完了但一首都没有 → 「曲库是空的」+ 人话原因 + 重扫出口；</li>
 *   <li><b>错误</b>：扫描失败 → 「读不到曲库」+ 人话原因 + 重扫出口；</li>
 *   <li><b>正常</b>：有歌 → 列表。</li>
 * </ul>
 *
 * <p><b>「N 首」的口径</b>（§8.14.5）：「全部播放」只排本机，所以接了远端来源时
 * 标签写「N 首可播」，而计数仍是本机曲数——把远端混进来，用户会以为每一首都能响。
 *
 * <p><b>收藏 / 歌单 / 最近三项各有自己的五态</b>：停在那一块时曲库自己的状态块与列表
 * 必须藏起来——「曲库是空的」那句话在收藏页上是错的。
 */
final class MusicLibraryStateView {

    private final MusicLibraryScene scene;
    private final MusicRemoteBridge remote;

    MusicLibraryStateView(MusicLibraryScene scene, MusicRemoteBridge remote) {
        this.scene = scene;
        this.remote = remote;
    }

    /**
     * 按当前所在块摆显隐。
     *
     * @param songs   本机曲库快照（计数用它）
     * @param failed  扫描失败（错误态）
     * @param scanning 扫描中（加载态）
     */
    void render(java.util.List<LocalSong> songs, boolean failed, boolean scanning) {
        // 收藏 / 歌单 / 最近三项各有自己的五态（那三页判好了）。
        if (scene.shell != null && !scene.shell.isLibrary()) {
            hideLibraryState();
            updateCount(songs);
            return;
        }
        updateCount(songs);
        if (scene.statePanel != null) {
            scene.statePanel.applyLibraryView(scene.listBox, songs.isEmpty(), failed, scanning);
        }
    }

    /** 「全部播放」行右边的「N 首」。 */
    private void updateCount(java.util.List<LocalSong> songs) {
        if (scene.shell == null) {
            return;
        }
        boolean hasRemote = remote.remoteCount() > 0;
        scene.shell.setCountLabel(hasRemote
                ? R.string.music_library_playable_count : R.string.music_library_group_count);
        scene.shell.setCount(songs.size());
    }

    /** 把曲库自己的状态块与列表全藏起来（停在收藏 / 歌单 / 最近三项上时）。 */
    private void hideLibraryState() {
        if (scene.statePanel != null) {
            scene.statePanel.hide();
        }
        if (scene.listBox != null) {
            scene.listBox.setVisibility(View.GONE);
        }
    }

    /** 内容区行容器（造行 / 焦点链 / 索引栏都要它）。 */
    ViewGroup rowHost() {
        return scene.rowHost;
    }
}