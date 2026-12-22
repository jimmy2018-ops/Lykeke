package com.lykeke.launcher.music;

import android.content.Context;

import com.lykeke.launcher.cloud.CloudBrowser;
import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.log.AppLog;

import java.util.Collections;
import java.util.List;

/**
 * 云盘来源（业务领域层）：把「能不能连」「目录在哪」「云端在播哪一首」收成一个对象。
 *
 * <p><b>为什么再拆一层</b>：{@link MusicPageController} 同时要管本地曲库、云盘、蓝牙三条路。
 * 云盘这条路自己就有三件东西（凭据闸门、状态机、结果出口），加起来近两百行。
 * 全部塞回控制器，500 行门槛立刻失守；拆成 {@link CloudMusicSource} 之后，控制器里
 * 关于云盘只剩「转调」四五行。
 *
 * <p><b>依赖方向</b>：本类只往 {@code cloud} 包看，往上看只到 {@link Sink}；
 * 它<b>不认识</b> {@link MusicPageController.Listener}，也不知道界面长什么样。
 */
final class CloudMusicSource {

    private static final String TAG = "CloudSource";

    /** 切换结果。 */
    enum SwitchResult {
        /** 连上了。 */
        OK,
        /** 没配地址。 */
        NOT_CONFIGURED,
        /** 配过但密码解不开，需要重输。 */
        NEED_PASSWORD
    }

    /** 结果出口（主线程）。 */
    interface Sink {
        /** 目录内容变了。 */
        void onEntries(String dir, List<CloudEntry> entries, boolean loading, String message);

        /** 当前云端曲目与播放态变了。 */
        void onTrack(CloudEntry entry, boolean playing);

        /** 取文件 / 起播失败。 */
        void onFailed(CloudEntry entry);
    }

    private final Context app;
    private final CloudCredentialGate gate;
    private final ExoPlayback playback;
    private final Sink sink;
    private CloudTracks tracks;

    CloudMusicSource(Context context, ExoPlayback playback, Sink sink) {
        this.app = context.getApplicationContext();
        this.playback = playback;
        this.sink = sink;
        this.gate = new CloudCredentialGate(this.app);
    }

    /**
     * 打开云盘（已打开则直接可用）。
     *
     * @return 切换结果；{@link SwitchResult#OK} 时后续方法才有效
     */
    SwitchResult open() {
        CloudCredentialGate.Attempt attempt = gate.open();
        if (!attempt.ok()) {
            AppLog.w(TAG, "云盘不可用 " + attempt.outcome);
            return attempt.outcome == CloudCredentialGate.Outcome.NOT_CONFIGURED
                    ? SwitchResult.NOT_CONFIGURED : SwitchResult.NEED_PASSWORD;
        }
        if (tracks == null) {
            tracks = new CloudTracks(attempt.browser, playback, tracksSink,
                    gate.config().rootPath);
        }
        tracks.open(tracks.dir());
        return SwitchResult.OK;
    }

    /** 当前目录；未打开时为根目录。 */
    String dir() {
        return tracks == null ? "/" : tracks.dir();
    }

    /** 条目快照。 */
    List<CloudEntry> entries() {
        return tracks == null ? Collections.<CloudEntry>emptyList() : tracks.entries();
    }

    /** 当前云端条目。 */
    CloudEntry current() {
        return tracks == null ? null : tracks.current();
    }

    /** 进入目录。 */
    void openDir(String dir) {
        if (tracks != null && dir != null) {
            tracks.open(dir);
        }
    }

    /** 返回上一级；已在根返回 false。 */
    boolean up() {
        return tracks != null && tracks.up();
    }

    /** 播一个条目。 */
    void play(CloudEntry entry) {
        if (tracks != null && entry != null) {
            tracks.play(entry);
        }
    }

    /** 上一首 / 下一首。 */
    void step(int direction) {
        if (tracks != null) {
            tracks.step(direction);
        }
    }

    /** 界面点了播放但当前没指定条目：接着播或从第一首开始。 */
    void playOrFirst() {
        if (tracks != null) {
            tracks.playFirstIfIdle();
        }
    }

    /**
     * 配置改了：丢掉连接与状态机，下次 {@link #open()} 重新读盘。
     *
     * <p>只丢不建：重建要读盘解密，那是 IO，交给调用的 {@link #open()} 在需要时做。
     */
    void refresh() {
        CloudTracks active = tracks;
        tracks = null;
        if (active != null) {
            active.close();
        }
        gate.invalidate();
    }

    /** 释放。可重复调用。 */
    void close() {
        refresh();
        gate.close();
    }

    /** 云盘态的结果出口：只做「是否是主线程」这一层转发，不碰界面。 */
    private final CloudTracks.Sink tracksSink = new CloudTracks.Sink() {
        @Override
        public void onEntries(String dir, List<CloudEntry> entries, boolean loading, String message) {
            sink.onEntries(dir, entries, loading, message);
        }

        @Override
        public void onTrack(CloudEntry entry, boolean playing) {
            sink.onTrack(entry, playing);
        }

        @Override
        public void onFailed(CloudEntry entry) {
            sink.onFailed(entry);
        }
    };
}
