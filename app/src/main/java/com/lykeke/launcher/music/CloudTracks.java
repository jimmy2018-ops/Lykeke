package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudError;
import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.log.AppLog;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 云盘态的曲库与播放编排（业务领域层，{@code music} 包内 {@link MusicPageController} 的专用副手）。
 *
 * {@link MusicPageController} 之后，那个类涨到 888 行，撞 {@code 项目约定.md} §2 的
 * 500 行门槛。被拆出来的恰好是一块完整职责：**云盘态的目录浏览、取文件、切歌**——
 * 它有自己的状态（当前目录 / 条目快照 / 当前条目 / 加载中标志），自己的回调，
 * 与本地曲库那条路没有一行共享。
 *
 * <p><b>边界</b>：本类只依赖 {@code cloud} 包的公开 API 与 {@link ExoPlayback}，
 * <b>不碰 UI</b>、<b>不碰 MediaStore</b>、<b>不弹提示</b>——所有结果经 {@link Sink}
 * 交回 {@link MusicPageController}，由它决定怎么通知页面。
 *
 * <p><b>三级防错</b>：
 * <ol>
 *   <li>一次只允许一个在途请求：后到的请求让先到的<b>失效</b>（{@code requestId} 递增），
 *       避免快速连点把两份目录结果交错刷到界面上；</li>
 *   <li>取文件回来先核对「当前还是不是这一条」，切走了就丢掉；</li>
 *   <li>所有异常路径都退化成 {@link CloudError}，不向 UI 抛。</li>
 * </ol>
 */
final class CloudTracks {

    private static final String TAG = "CloudTracks";

    /** 结果出口（由 {@link MusicPageController} 实现，全部在主线程回调）。 */
    interface Sink {
        /**
         * 目录内容变了。
         *
         * @param dir     当前目录
         * @param entries 条目（目录在前）；失败时为空表
         * @param loading 是否仍在加载
         * @param message 失败时的人话；正常为空串
         */
        void onEntries(String dir, List<CloudEntry> entries, boolean loading, String message);

        /**
         * 当前云端曲目与播放态变化。
         *
         * @param entry   当前条目；无则 null
         * @param playing 是否正在出声
         */
        void onTrack(CloudEntry entry, boolean playing);

        /** 取文件 / 起播失败（人话原因由控制器拼）。 */
        void onFailed(CloudEntry entry);
    }

    /** 云盘客户端（{@code cloud/CloudBrowser}）；配置不全时为 null。 */
    private final com.lykeke.launcher.cloud.CloudBrowser browser;
    private final ExoPlayback playback;
    private final Sink sink;

    private final List<CloudEntry> entries = new ArrayList<CloudEntry>();
    private String dir;
    private CloudEntry current;
    private boolean loading;
    private boolean closed;
    /** 目录请求序号：切目录 / 关页后递增，晚到的旧目录结果直接丢弃。 */
    private int dirRequest;

    /**
     * @param browser  云盘客户端，不可为 null
     * @param playback 播放内核，不可为 null
     * @param sink     结果出口，不可为 null
     * @param startDir 起始目录（用户配的根）
     */
    CloudTracks(com.lykeke.launcher.cloud.CloudBrowser browser, ExoPlayback playback,
                Sink sink, String startDir) {
        this.browser = browser;
        this.playback = playback;
        this.sink = sink;
        this.dir = startDir == null ? "/" : startDir;
    }

    /** 当前目录。 */
    String dir() {
        return dir;
    }

    /** 条目快照（只读）。 */
    List<CloudEntry> entries() {
        return Collections.unmodifiableList(entries);
    }

    /** 当前云端条目（没在播云盘时为 null）。 */
    CloudEntry current() {
        return current;
    }

    /** 是否还在加载目录。 */
    boolean isLoading() {
        return loading;
    }

    // ---------------- 目录浏览 ----------------

    /**
     * 列一个目录并刷新快照。
     *
     * <p>进目录前不校验「在不在根里」——那是 {@code CloudBrowser#list} 的职责，
     * 它对越界路径返回 {@code NOT_FOUND}，这里如实转成一句人话即可，不重复判一次。
     *
     * @param target 目标目录
     */
    void open(final String target) {
        if (closed || target == null) {
            return;
        }
        dir = target;
        loading = true;
        final int request = ++dirRequest;
        sink.onEntries(dir, entries(), true, "");
        browser.list(target, new com.lykeke.launcher.cloud.CloudBrowser.ListCallback() {
            @Override
            public void onList(String listedDir, List<CloudEntry> listed, CloudError error) {
                if (closed || request != dirRequest) {
                    return;                  // 已经切走 / 又发了新请求
                }
                loading = false;
                entries.clear();
                if (error.ok() && listed != null) {
                    entries.addAll(listed);
                    sink.onEntries(dir, entries(), false, "");
                    return;
                }
                if (error.code == CloudError.CANCELLED) {
                    return;
                }
                sink.onEntries(dir, entries(), false, error.message());
                AppLog.w(TAG, "列目录失败 " + error);
            }
        });
    }

    /**
     * 返回上一级。
     *
     * @return 是否真的上去了（已在根目录返回 false，由界面决定收不收页面）
     */
    boolean up() {
        if (closed) {
            return false;
        }
        String parent = browser.parentOf(dir);
        if (parent == null || parent.equals(dir)) {
            return false;
        }
        open(parent);
        return true;
    }

    // ---------------- 播放 ----------------

    /**
     * 播一个条目（缓存优先；未命中先下载到本地再播）。
     *
     * <p>下载期间界面显示"缓冲中"，<b>不显示假进度</b>：{@code onTrack(entry,false)}
     * 之后再没有进度回调，进度条自己会隐藏。
     *
     * @param entry 音频条目；非音频条目一律忽略
     */
    void play(final CloudEntry entry) {
        if (closed || entry == null || !entry.isAudio()) {
            return;
        }
        current = entry;
        playback.release();
        sink.onTrack(entry, false);
        browser.fetch(entry, new com.lykeke.launcher.cloud.CloudBrowser.FileCallback() {
            @Override
            public void onFile(CloudEntry requested, File local, CloudError error) {
                if (closed || current != requested) {
                    return;                  // 已经切走 / 换了一首
                }
                if (!error.ok() || local == null) {
                    AppLog.w(TAG, "取文件失败 " + error);
                    fail(requested);
                    return;
                }
                if (!playback.play(local.getAbsolutePath(), requested.name)) {
                    fail(requested);
                    return;
                }
                sink.onTrack(requested, true);
            }
        });
    }

    /**
     * 环形切歌（首次播放时传 {@code null} 走第一首）。
     *
     * @param step {@code +1} 下一首 / {@code -1} 上一首
     */
    void step(int step) {
        List<CloudEntry> audios = audios();
        if (audios.isEmpty()) {
            sink.onTrack(null, false);
            return;
        }
        int from = audios.indexOf(current);
        int target = SongIndex.wrap(audios.size(), from, step);
        play(audios.get(target < 0 ? 0 : target));
    }

    /** 界面在空列表上点了播放：从第一首开始。 */
    void playFirstIfIdle() {
        if (current != null) {
            play(current);
            return;
        }
        if (!entries.isEmpty()) {
            step(1);
        }
    }

    /** 释放：停播放、作废在途请求。可重复调用。 */
    void close() {
        closed = true;
        dirRequest++;
        entries.clear();
        current = null;
        loading = false;
    }

    // ---------------- 内部 ----------------

    private void fail(CloudEntry entry) {
        sink.onTrack(entry, false);
        sink.onFailed(entry);
    }

    /** 当前目录里的音频条目（目录与其它文件不算）。 */
    private List<CloudEntry> audios() {
        List<CloudEntry> out = new ArrayList<CloudEntry>();
        for (CloudEntry entry : entries) {
            if (entry.isAudio()) {
                out.add(entry);
            }
        }
        return out;
    }
}
