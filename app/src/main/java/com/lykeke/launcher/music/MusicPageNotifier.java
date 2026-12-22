package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudPlaySource;

import java.util.List;

/**
 * 页面回调的出海口（业务领域层）：所有 {@link MusicPageController.Listener} 调用只有这一处。
 *
 * <p><b>为什么单独一个类</b>：控制器里原本散着七个 {@code if (listener != null) …}，
 * 每个都补一次空判断。这类"到处补一下"的代码有两个后果：一是行数虚高，
 * 二是将来换回调签名时要改七处，漏一处就是空指针——而车机上的空指针直接是崩溃。
 * 收成一处之后，判空只写一次，控制器里只剩「要说什么」。
 *
 * <p><b>线程</b>：本类不做线程切换。调用方（控制器）已保证所有回调都在主线程。
 *
 * <p><b>关页后静默</b>：监听者被置空后，所有方法退化成空操作，不会打到已销毁的视图上。
 */
final class MusicPageNotifier {

    private MusicPageController.Listener listener;

    /** 换监听者（页面进出）。传 null 表示页面已走。 */
    void attach(MusicPageController.Listener newListener) {
        this.listener = newListener;
    }

    /**
     *
     * <p><b>为什么不能直接 {@code attach(null)}</b>：曲库页与音乐页共用同一份控制器，
     * 而 {@code LauncherPages.openMusicLibrary()} 是「先构造曲库页（构造期就把自己挂成
     * 监听者）、再把音乐页从 overlay 摘掉」。音乐页 {@code onDetachedFromWindow} 里
     * 那句无条件的 {@code restoreListener(null)} 于是把<b>刚挂上去的曲库页监听者</b>
     * 摘成了 null——曲库扫完一轮（实测 MediaStore 查回 2 行、认出 1 首），
     * {@code notifier.songs} 却因为没有监听者而静默丢弃，界面永远停在「曲库是空的 / 0 首」。
     *
     * <p>判「是不是我」用引用相等即可：监听者是页面实例本身，同一时刻只有一份。
     *
     * @param who 要摘掉的监听者；不是当前监听者时本方法无副作用
     */
    void detachIf(MusicPageController.Listener who) {
        if (listener == who) {
            listener = null;
        }
    }

    /** 当前是否有人听（关页后为 false）。 */
    boolean listening() {
        return listener != null;
    }

    /** 曲库变了。 */
    void songs(List<LocalSong> songs) {
        if (listener != null) {
            listener.onSongs(songs);
        }
    }

    /** 当前曲目与播放态变了。 */
    void track(LocalSong song, boolean playing) {
        if (listener != null) {
            listener.onTrack(song, playing);
        }
    }

    /** 歌词变了。 */
    void lyric(List<LyricLine> lines) {
        if (listener != null) {
            listener.onLyric(lines);
        }
    }

    /** 进度刷新。 */
    void progress(int positionMs, int durationMs) {
        if (listener != null) {
            listener.onProgress(positionMs, durationMs);
        }
    }

    /** 曲目播不了。 */
    void playFailed(LocalSong song) {
        if (listener != null) {
            listener.onPlayFailed(song);
        }
    }

    /** seek 被拒（界面必须回弹）。 */
    void seekRejected() {
        if (listener != null) {
            listener.onSeekRejected();
        }
    }

    /** 来源切换了。 */
    void sourceChanged(CloudPlaySource source) {
        if (listener != null) {
            listener.onSourceChanged(source);
        }
    }

    /** 云盘目录内容变了。 */
    void cloudEntries(String dir, List<CloudEntry> entries, boolean loading, String message) {
        if (listener != null) {
            listener.onCloudEntries(dir, entries, loading, message);
        }
    }

    void connecting(boolean connecting) {
        if (listener != null) {
            listener.onRadioConnecting(connecting);
        }
    }

    void radioFailed(int result) {
        if (listener != null) {
            listener.onRadioFailed(result);
        }
    }
}
