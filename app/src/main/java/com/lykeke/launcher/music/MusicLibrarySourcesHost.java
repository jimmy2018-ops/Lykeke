package com.lykeke.launcher.music;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.source.MergedSong;
import com.lykeke.launcher.music.source.SourceLibrary;
import com.lykeke.launcher.music.source.SourceSync;

import java.util.List;

/**
 *
 * <p><b>它管三件事</b>：
 * <ul>
 *   <li>顶部那枚「音乐服务器」入口（点了开「添加来源」页）；</li>
 *   <li>进页拉一次远端 + 同步中 / 失败 / 成功的状态行；</li>
 *   <li>点远端行放不了时的那句人话。</li>
 * </ul>
 *
 * <p><b>为什么单独一个类</b>：{@code MusicLibraryPageView} 卡在 500 行纯代码门槛，
 * 而这三件事与「曲库现在显示什么分类」是两条互不相干的话。
 *
 * <p><b>状态行为什么常驻</b>：Toast 在 600dp 车机上 2 秒就没了、不获焦、行驶中读不到；
 * 而「正在连服务器…」到「没连上：客厅：连接超时」这一段，用户必须能慢慢读完。
 * 状态行<b>不获焦、不可点</b>（纯说明），因此焦点链不受影响。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibrarySourcesHost {

    /** 远端来源那座桥（合流 + 点远端行出声）。 */
    private final MusicRemoteBridge remote;

    /** 同步运行时（没配来源时为 null）。 */
    private final MusicSources sources;

    /** 远端状态行。 */
    private TextView status;

    /** 「音乐服务器」入口。 */
    private MusicLibrarySourcesEntry entry;

    /** 同步有结果了要往哪儿去（页面重算合流表并重铺列表）。 */
    private final Runnable onRefreshed;

    /**
     *
     * <p><b>为什么记成字段而不是每次现问</b>：同步失败的那一刻
     * {@code SourceLibrary#showingIndexOnly()} 可能已经翻回假（因为
     * {@code lastResult} 被写上了），但列表上摆的<b>仍然是缓存的那几首</b>。
     * 判据必须是「进页时摆的是什么」，不是「此刻门面说什么」。
     */
    private boolean cachedOnly;

    /**
     * @param remote     远端来源那座桥
     * @param sources    同步运行时；可为 {@code null}
     * @param onRefreshed 同步有结果了要做什么（页面重算并重铺）
     */
    MusicLibrarySourcesHost(MusicRemoteBridge remote, MusicSources sources,
                            Runnable onRefreshed) {
        this.remote = remote;
        this.sources = sources;
        this.onRefreshed = onRefreshed;
    }

    /**
     * 造那枚入口并接上「开配置页」的动作。
     *
     * @param page    曲库页（找槽位与状态行）
     * @param onOpen  用户按了入口（宿主去开「添加来源」页）
     * @return 入口控件；槽位不存在时返回 {@code null}
     */
    View build(View page, final Runnable onOpen) {
        FrameLayout slot = page.findViewById(R.id.fl_music_library_sources);
        status = page.findViewById(R.id.tv_music_library_sources_status);
        if (slot == null) {
            return null;
        }
        entry = new MusicLibrarySourcesEntry(page.getContext(), onOpen);
        slot.addView(entry, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return entry;
    }

    /** 那枚入口（配色用）。 */
    MusicLibrarySourcesEntry entry() {
        return entry;
    }

    /** 状态行（配色用）。 */
    View statusView() {
        return status;
    }

    /**
     * 进页拉一次远端。
     *
     * <p><b>没配来源就不发请求</b>：绝大多数车机上用户根本没接 NAS，
     * 每次进曲库页都发一轮请求既没意义、又会让「连不上」天天出现。
     *
     * {@code SourceLibrary} 已经从落盘索引里读出了远端曲目，但<b>还没真正连过服务器</b>
     * （{@code showingIndexOnly()} 为真）。这时列表上那几首远端歌是「上次缓存的」，
     * 状态行必须先说清这一点——等同步结果回来再改口，用户才看得出「它动了」。
     */
    void startSync() {
        if (sources == null || remote == null || !remote.hasConfiguredSource()) {
            return;
        }
        showIndexState();
        sources.addListener(LISTENER);
        sources.refresh();
    }

    /**
     * 状态行摆出「缓存的 / 刚拉到的」那一档。
     *
     * <p><b>什么时候不摆</b>：一条远端歌都没有时（{@code remoteTracks()} 为空）——
     * 没什么可说明的，状态行保持空（整条隐藏，不占版面）。
     */
    private void showIndexState() {
        if (sources == null) {
            return;
        }
        SourceLibrary library = sources.library();
        if (library == null) {
            return;
        }
        int count = library.remoteTracks().size();
        if (count == 0) {
            return;
        }
        cachedOnly = library.showingIndexOnly();
        if (cachedOnly) {
            show(sourcesStatusText(R.string.music_library_sources_index_cached, count));
            return;
        }
        show(sourcesStatusText(R.string.music_library_sources_index_live, count));
    }

    /**
     * 远端同步的回调（主线程）。
     *
     * <p><b>同步中 / 失败 / 成功各有状态行</b>（§8.14.3）。
     *
     * （{@code SourceLibrary#showingIndexOnly()}），这时列表上那几首远端歌
     * <b>不是刚拉到的</b>，是上次缓存的。用户必须能分清这两件事，
     * 否则「点下去没声音」会被理解成「这歌坏了」。
     *
     * <p><b>同步失败时也摆「缓存的」那一档</b>（而不是只报失败）：列表上那几首
     * <b>仍然是缓存的那几首</b>——只说「没连上」会让用户以为列表是空的。
     * 一句话把两件事都说了：「显示的是上次缓存的 3 首（没连上）」。
     */
    private final MusicSources.Listener LISTENER = new MusicSources.Listener() {
        @Override
        public void onSourcesSyncStarted() {
            show(sources == null ? "" : sourcesStatusText(
                    com.lykeke.launcher.R.string.music_library_sources_syncing));
        }

        @Override
        public void onSourcesRefreshed(List<MergedSong> songs, SourceSync.Result result) {
            if (onRefreshed != null) {
                onRefreshed.run();
            }
            int count = result == null ? 0 : result.size();
            if (result != null && result.hasErrors()) {
                if (cachedOnly) {
                    // 列表上摆的还是缓存的那几首：说清「没连上」+ 说清「这是缓存」
                    show(sourcesStatusText(R.string.music_library_sources_index_cached,
                            cachedCount()));
                    return;
                }
                show(sourcesStatusText(R.string.music_library_sources_sync_failed,
                        result.firstError()));
                return;
            }
            cachedOnly = false;
            show(sourcesStatusText(R.string.music_library_sources_index_live, count));
        }
    };

    /** 缓存那一档里要报的条数（同步失败时仍用「缓存时那几首」的数）。 */
    private int cachedCount() {
        if (sources == null || sources.library() == null) {
            return 0;
        }
        return sources.library().remoteTracks().size();
    }

    /** 页面卸载：摘掉同步监听。 */
    void detach() {
        if (sources != null) {
            sources.removeListener(LISTENER);
        }
    }

    /** 一句带参数的状态行文案。 */
    private String sourcesStatusText(int res, Object arg) {
        View page = status;
        return page == null ? "" : page.getContext().getString(res, arg);
    }

    /** 一句不带参数的状态行文案。 */
    private String sourcesStatusText(int res) {
        View page = status;
        return page == null ? "" : page.getContext().getString(res);
    }

    /**
     * 状态行写一句人话（空串时整条隐藏）。
     *
     * @param text 那句话
     */
    void show(String text) {
        if (status == null) {
            return;
        }
        if (text == null || text.trim().isEmpty()) {
            status.setVisibility(View.GONE);
            status.setText("");
            return;
        }
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }
}
