package com.lykeke.launcher.music;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudPlaySource;

import java.util.List;

/**
 *
 * （门槛 500）——顶在上限上，下一轮任何一行改动都会超标。它是一个大 View，
 * 身上挂着四套监听：控制器（{@link MusicPageController.Listener}）、封面观察者
 * （{@link CoverLoader.Observer}）、进度拖动（{@link SeekProgressBar.OnSeekListener}）、
 * 主题（{@code IThemeApplier.Listener}）。本类接走其中三套纯转发的：
 * 控制器回调、封面回调、拖动回调。<b>渲染与布局仍留在页面</b>（那是 View 的本职）。
 *
 * <p><b>一个字节的行为都不许变</b>：下列回调的<b>方法体逐行原样搬过来</b>（连注释一起），
 * 判断顺序、null 判据、Toast 文案与参数用的都是同一份资源：
 * {@code onSongs} / {@code onSourceChanged} / {@code onRadioConnecting} / {@code onRadioFailed} /
 * {@code onCloudEntries} / {@code onTrack} / {@code onLyric} / {@code onProgress} /
 * {@code onSeekStart} / {@code onSeekPreview} / {@code onSeekCommit} / {@code onSeekCancel} /
 * {@code onSeekRejected} / {@code onPlayFailed} / {@code onCoverChanged}。
 *
 * <p><b>为什么进度位置存在本类</b>：{@code durationMs} / {@code lastPositionMs} 这两个字段
 * 只有拖动与进度这两套回调在读写在（页面的环形进度也读，但走的是
 * {@link #durationMs()} / {@link #lastPositionMs()} 两个只读口）。留在页面会让
 * 「拖动回弹读到哪个位置」这件事分散在两处；收进本类之后「谁改这个位置」只有这里。
 *
 * <p><b>为什么页面还要留几个转发的同名方法</b>：{@link MusicPageController#setListener}
 * 接的是页面本身（页面同时是主题监听，主题回调要整页重刷），而
 * {@code SeekProgressBar.setOnSeekListener} 接的也必须是页面这个 {@code View}。
 * 因此页面保留接口实现、把每一句转给本类——那几行转发本身就是这份拆分的代价，
 * 逻辑一行都不在页面里。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code R} 与本包 / {@code cloud} 的既有类型。
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicPageEvents implements MusicPageController.Listener,
        CoverLoader.Observer, SeekProgressBar.OnSeekListener {

    private final MusicPageView page;

    /** 当前曲目总长（毫秒）；0 表示拿不到真实时长。 */
    private int durationMs;
    /** 当前播放位置（毫秒）；拖动提交成功时才改写。 */
    private int lastPositionMs;

    /**
     * @param page 音乐页（视图、控制器与各呈现器都在那儿）
     */
    MusicPageEvents(MusicPageView page) {
        this.page = page;
    }

    // ---------------- MusicPageController.Listener ----------------

    @Override
    public void onSongs(List<LocalSong> songs) {
        page.sourceBar.rebuild(page.controller.source(), page.sourceChipActions);
        if (page.controller.source() == CloudPlaySource.LOCAL
                && page.controller.current() == null && songs != null) {
            page.cover.showArtistRes(R.string.music_pick_hint);
        }
        if (page.emptyHint != null) {
            page.emptyHint.sync(page.controller.source(), page.controller.songCount());
        }
    }

    /**
     * 来源变了：重铺三片来源 chip，并把云盘列表 / 收音机面板按当前态显隐。
     *
     * <p>三种态各自该显示什么，全在 {@link MusicSourceBar#syncListVisibility} 与
     * {@link MusicPageView#syncRadioPanel} 两处决定——本类只做转发。
     */
    @Override
    public void onSourceChanged(CloudPlaySource newSource) {
        page.sourceBar.rebuild(newSource, page.sourceChipActions);
        page.sourceBar.syncListVisibility(newSource);
        page.syncLyricsVisibility(newSource);
        page.syncRadioPanel(newSource);
        page.syncCloudSetupBlock(false);
        if (page.emptyHint != null) {
            page.emptyHint.sync(newSource, page.controller.songCount());
        }
        if (newSource == CloudPlaySource.LOCAL) {
            LocalSong song = page.controller.current();
            if (song != null) {
                page.cover.loadEmbeddedCover(song.path);
            } else {
                page.cover.showCover(null);
            }
        }
    }

    /**
     *
     * <p><b>只在连接期显示</b>：{@code connecting=true} 时把收音机块提前亮出来并显示
     * 「正在连接…」，用户因此看得到「按下去了、正在等」；收口（成功或失败）后交回
     * 正常的显隐逻辑。不做 Toast 提示的理由是——5 秒的超时窗口里弹一个不会自动消失的
     * 提示，反而挡住用户看读数。
     *
     * @param connecting true 表示正在连接车机收音机
     */
    @Override
    public void onRadioConnecting(boolean connecting) {
        RadioSection radioSection = page.radioSection;
        if (radioSection == null) {
            return;
        }
        radioSection.showConnecting(connecting);
        if (connecting) {
            // 连接期把它亮出来：用户等了这么久，得看见「在等的是什么」
            radioSection.setVisibility(View.VISIBLE);
        } else {
            radioSection.apply(page.controller.isRadioSource(), true);
        }
    }

    /**
     *
     * <p>两句分开说：「本机没有这个服务」是永久事实（别再试），
     * 「没连上 / 没响应」是这一刻的事（可以再试）。把两者合成一句会让用户
     * 在本来就没收音机的车上反复点。
     */
    @Override
    public void onRadioFailed(int result) {
        page.toast(result == MusicSourceHost.RADIO_UNSUPPORTED
                ? R.string.music_radio_no_service : R.string.music_radio_unavailable);
    }

    @Override
    public void onCloudEntries(String dir, List<CloudEntry> entries, boolean loading,
                               String message) {
        page.sourceBar.renderCloud(dir, entries, loading, message);
    }

    @Override
    public void onTrack(LocalSong song, boolean isPlaying) {
        page.playing = isPlaying;
        // 记在**真的出声**那一刻（playing 为真），点了但文件打不开的不记——
        // 「最近播过」必须是事实。
        page.recentRecorder.onTrack(song, isPlaying);
        page.updatePlayButton();
        page.syncUpNext();
        if (song == null) {
            page.cover.showTitleRes(R.string.music_title);
            page.cover.showArtistRes(page.controller.source() == CloudPlaySource.CLOUD
                    ? R.string.music_cloud_list_hint : R.string.music_pick_hint);
            page.cover.showCover(null);
            return;
        }
        page.cover.showTitle(song.title == null || song.title.isEmpty() ? song.path : song.title,
                R.string.music_unknown_track);
        page.cover.showArtist(page.artistOf(song));
        if (CloudSongAdapter.isCloudPath(song.path)) {
            // 云盘条目没有内嵌封面可取（要取就得把整首拉下来），回落矢量占位
            page.cover.showCloudPlaceholder();
        } else {
            page.cover.loadEmbeddedCover(song.path);
        }
    }

    @Override
    public void onLyric(List<LyricLine> lyricLines) {
        page.lines = lyricLines == null
                ? java.util.Collections.<LyricLine>emptyList() : lyricLines;
        page.renderLyric(0);
        page.invalidate();
    }

    @Override
    public void onProgress(int positionMs, int durationMs) {
        this.durationMs = durationMs;
        this.lastPositionMs = positionMs;
        // 有真实时长才显示进度条：拿不到时长（API19 外部源 / 播放器没报）就整条隐藏，
        // 绝不显示一条永远停在 0 的假进度（派单 A1 第 1 条）
        boolean seekable = SeekMath.canSeek(durationMs);
        page.progress.setVisibility(seekable ? View.VISIBLE : View.GONE);
        page.progress.setSeekable(seekable);
        if (seekable) {
            page.progress.syncProgress(positionMs, durationMs);
        }
        // 拿不到真实时长时整行收起——与进度条同一条口径，绝不显示 00:00 冒充真实时长。
        if (page.timeLabels != null) {
            page.timeLabels.sync(positionMs, durationMs);
        }
        page.focusGate.takeOnce(seekable);
        page.renderLyric(positionMs);
        page.advanceWave(positionMs);
        page.invalidate();                   // 环进度跟着播放位置走
    }

    // ---------------- SeekProgressBar.OnSeekListener ----------------

    /** 拖动开始：只记位置，不改任何播放状态。 */
    @Override
    public void onSeekStart(int positionMs) {
        lastPositionMs = positionMs;
    }

    /** 拖动预览：歌词跟着预览位置走（拖动时歌词该跟着动，否则像卡住）。 */
    @Override
    public void onSeekPreview(int positionMs) {
        lastPositionMs = positionMs;
        page.renderLyric(positionMs);
        page.invalidate();
    }

    /**
     * 提交：交给控制器真的 seek。
     *
     * <p>失败由 {@link #onSeekRejected()} 统一处置（回弹 + 提示），这里不自己兜第二份。
     */
    @Override
    public void onSeekCommit(int positionMs) {
        if (page.controller.seekTo(positionMs)) {
            lastPositionMs = positionMs;
        }
    }

    /** 拖动取消：不 seek，下一次 tick 自动回到播放器真实位置。 */
    @Override
    public void onSeekCancel() {
        page.progress.syncProgress(lastPositionMs, durationMs);
    }

    /**
     * seek 没做成：<b>必须回弹</b>并给一次人话提示。
     *
     * <p>回弹的做法是把进度条拨回此刻的真实位置（{@code lastPositionMs} 只在提交成功时
     * 才被改写），而不是留在用户拖到的位置——那是假装成功。
     */
    @Override
    public void onSeekRejected() {
        page.progress.syncProgress(lastPositionMs, durationMs);
        page.toast(R.string.music_seek_failed);
    }

    /**
     * 播放失败：本地文件与云盘条目各说一句人话。
     *
     * <p>区别是有意义的：本地失败通常是「文件损坏 / U 盘被拔」，云盘失败通常是
     * 「网断了 / 密码过期 / 目录被删了」——用户该做的事完全不同。
     */
    @Override
    public void onPlayFailed(LocalSong song) {
        if (page.controller.source() == CloudPlaySource.CLOUD) {
            page.toast(R.string.music_cloud_fetch_failed,
                    page.getContext().getString(R.string.music_cloud_unavailable));
            return;
        }
        page.toast(R.string.music_play_failed,
                song == null ? page.getContext().getString(R.string.music_unknown_track)
                        : song.title);
    }

    // ---------------- CoverLoader.Observer ----------------

    /** 观察者回调：加载成功贴图，失败 / 清空回落矢量占位。 */
    @Override
    public void onCoverChanged(Bitmap bitmap) {
        page.glowPainter.onCoverChanged(bitmap);
        page.cover.showCover(bitmap);
        page.invalidate();                   // 辉光跟着封面主色换
    }

    // ---------------- 只读口（页面画环进度要用） ----------------

    /** @return 当前曲目总长（毫秒）；0 表示拿不到真实时长 */
    int durationMs() {
        return durationMs;
    }

    /** @return 当前播放位置（毫秒） */
    int lastPositionMs() {
        return lastPositionMs;
    }
}
