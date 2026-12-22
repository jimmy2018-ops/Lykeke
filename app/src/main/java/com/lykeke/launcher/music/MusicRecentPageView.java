package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>信息结构</b>：按<b>最近播放倒序</b>排的曲目列表（曲名 / 歌手–专辑 / 时长），
 * 点一行直接起播。页签在曲库页那一行（第 7 片「最近」）。
 *
 * <p><b>数据只从 {@link RecentStore} 读</b>：清单问 {@code recent()}（最近在前），
 * 写盘与顺序全由那个 Store 管。本页<b>不自己解析 JSON、不自己排序</b>
 * ——界面按下标从上往下画，第一条就是刚听过的那首（派单 §2.1 的硬要求）。
 *
 * <p><b>元数据从曲库来</b>：最近播放只存路径，曲名 / 歌手 / 专辑 / 时长要按路径
 * 去曲库快照里查（查不到就退化成只显示文件名）——与收藏页 / 队列页同一口径。
 *
 * <p><b>五态</b>：正常 / 空（还没播过）/ 错误（读不了）/ 加载（正在读）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicRecentPageView extends MusicCollectionPageView {

    /** 最近播放的真相。 */
    private final RecentStore recent;
    /** 曲库快照（按 path 查元数据用）。 */
    private List<LocalSong> library = Collections.emptyList();
    /** 当前最近播放清单（最近在前）。 */
    private List<String> paths = Collections.emptyList();
    /** 副标题（说明这一页的排序口径与上限）。 */
    private TextView subtitle;

    /**
     * @param context 宿主上下文
     * @param recent  最近播放的真相；为 null 时本页显示错误态（不崩）
     */
    public MusicRecentPageView(Context context, RecentStore recent) {
        super(context);
        this.recent = recent;
        LayoutInflater.from(context).inflate(R.layout.page_music_detail, this, true);
        setTitle(R.string.music_recent_title);
        // **顺序要紧**：先捡起副标题再 onPageReady()——onPageReady() 里会按当前档
        // 刷一次配色，那一次副标题还没捡起来就刷不到（首帧留着布局里写死的日间那一支）。
        subtitle = asText(findViewById(R.id.tv_music_detail_subtitle));
        onPageReady();
        if (subtitle != null) {
            subtitle.setText(getContext().getString(R.string.music_recent_subtitle,
                    RecentStore.MAX));
        }
        reload();
    }

    /**
     * 副标题按档刷色。
     *
     * <p>与详情页同一口径：布局里写的是日间那一支，不刷的话夜间档下压黑底读不出来。
     */
    @Override
    protected void applyAccentPalette(int mode) {
        if (subtitle != null) {
            subtitle.setTextColor(com.lykeke.launcher.ui.SoftGlassScheme.color(
                    getResources(), com.lykeke.launcher.ui.SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /** View 取成 TextView；不是 TextView 时返回 null（不崩）。 */
    private static TextView asText(View view) {
        return view instanceof TextView ? (TextView) view : null;
    }

    /** 曲库快照更新：按路径查元数据用。 */
    public void setLibrary(List<LocalSong> songs) {
        library = emptyIfNull(songs);
        reload();
    }

    // ---------------- 五态文案：这一页有自己的一套 ----------------
    //
    // 基类默认给的是收藏页的那三组文案。覆写的话，空的时候屏幕上
    // 写着「还没有收藏」——用户根本不知道自己在看最近播放还是在看收藏。

    @Override
    protected int emptyTitleRes() {
        return R.string.music_recent_empty_title;
    }

    @Override
    protected int emptyHintRes() {
        return R.string.music_recent_empty_hint;
    }

    @Override
    protected int errorTitleRes() {
        return R.string.music_recent_error_title;
    }

    @Override
    protected int errorHintRes() {
        return R.string.music_recent_error_hint;
    }

    @Override
    protected int loadingTitleRes() {
        return R.string.music_recent_loading_title;
    }

    @Override
    protected int loadingHintRes() {
        return R.string.music_recent_loading_hint;
    }

    /** 重读最近播放并重画。 */
    public void reload() {
        boolean broken = recent == null;
        paths = broken ? Collections.<String>emptyList() : recent.recent();
        markFailed(broken);
        markLoading(false);
        markEmpty(!broken && paths.isEmpty());
        refresh();
    }

    /**
     *
     * <p><b>位置为什么是底部动作条，而不是标题行右侧</b>：
     * 本页复用的是 {@code page_music_detail.xml}（标题 + 副标题 + 列表 + 底部动作条），
     * 那份额面由三种详情页共用，往标题行里加一个槽位等于动它们共同的版面；
     * 而底部动作条**本来就在**、基类的焦点链也早就接好了一圈
     * （「最后一行 → 动作条 → 最后一行」）。用它等于零新增版面风险。
     *
     * <p><b>为什么只在有记录时才画</b>：没有记录时按它等于清空一个空表，
     * 那是「画出来按了没反应」（本工程反复禁止的坑）。
     */
    @Override
    protected void renderActions() {
        if (actions() != null) {
            actions().removeAllViews();
        }
        if (paths.isEmpty()) {
            return;
        }
        TextView clear = MusicCollectionRows.actionChip(getContext(),
                getContext().getString(R.string.music_recent_clear),
                rowBackgroundRes(), night ? 1 : 0,
                MusicCollectionRows.BAR_ACTION_HEIGHT_DP,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        askClear();
                    }
                });
        actions().addView(clear);
    }

    /**
     * 动作条在列表**下方**（本页复用详情页那份额面）。
     *
     * <p>不覆写的话基类按「动作条在上」接链：从「清除记录」按 DOWN 会跳到**上面**的第一行，
     * 方向是反的。覆写成 false 之后链条是「最后一行 ⇄ 动作条」一圈。
     */
    @Override
    protected boolean actionBarAboveRows() {
        return false;
    }

    /**
     * 进页面时焦点落在**第一行**（本页主体是最近播放列表，不是那枚清除）。
     *
     * <p>落在「清除」上是危险的默认：进页面按一下确认就弹「清除全部」。
     */
    @Override
    protected boolean focusOnActionBar() {
        return false;
    }

    /**
     * 内容区最上面那个焦点站 = **第一行**（不是底部那枚「清除记录」）。
     *
     * <p>基类默认返回动作条第一枚；本页动作条在底部，若照默认，
     * 曲库页的顶部锚点按 DOWN 会直接落到屏幕最下面的「清除记录」上——
     * 中间那一整片列表被跳过（实测「按 DOWN 焦点凭空跳到最下面」就是这么来的）。
     */
    @Override
    protected View topFocusStation() {
        View first = firstRowBody();
        return first != null ? first : super.topFocusStation();
    }

    /** 第一行的正文站（行是整行一个焦点站，见 {@link MusicCollectionRows}）。 */
    private View firstRowBody() {
        if (rows() == null || rows().getChildCount() == 0) {
            return null;
        }
        View row = rows().getChildAt(0);
        if (row.isFocusable() && row.getVisibility() == View.VISIBLE) {
            return row;
        }
        if (!(row instanceof android.view.ViewGroup)) {
            return null;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) row;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.isFocusable() && child.getVisibility() == View.VISIBLE) {
                return child;
            }
        }
        return null;
    }

    /**
     * 弹二次确认并清空（{@link RecentStore#clear()} 不可撤销）。
     *
     * <p>清完之后 {@link #reload()} 立刻把这一页推成空态——
     * 「按了没反应」和「按了但列表还挂着旧的」是同一类问题。
     */
    private void askClear() {
        RecentClearAction.confirmAndClear(getContext(), recent, paths.size(),
                new RecentClearAction.Sink() {
                    @Override
                    public void onCleared() {
                        reload();
                    }

                    @Override
                    public void onFailed() {
                        reload();
                    }
                });
    }

    /** 铺行：最近播放的每一首一行，点一行直接起播。 */
    @Override
    protected void renderContent() {
        for (String path : paths) {
            final LocalSong song = findByPath(path);
            rows().addView(MusicCollectionRows.trackRow(getContext(), song, false,
                    rowBackgroundRes(), night, null, new MusicCollectionRows.OnSongAction() {
                        @Override
                        public void run(LocalSong picked) {
                            play(picked);
                        }
                    }, null));
        }
    }

    /** 这一页有几行数据（最近播放的条数）。 */
    @Override
    protected int dataRowCount() {
        return paths.size();
    }

    /** 起播一首（走宿主注入的出口，页面不认识控制器）。 */
    private void play(LocalSong song) {
        if (song == null || playRequest == null) {
            return;
        }
        playRequest.onPlayRequested(song);
    }

    /** 按路径在曲库快照里找曲目；找不到返回 null。 */
    private LocalSong findByPath(String path) {
        if (path == null) {
            return null;
        }
        for (LocalSong song : library) {
            if (song != null && path.equals(song.path)) {
                return song;
            }
        }
        return null;
    }

    /** 起播出口（由宿主注入：页面不认识控制器）。 */
    public interface PlayRequest {
        /** 用户点了这一首。 */
        void onPlayRequested(LocalSong song);
    }

    private PlayRequest playRequest;

    /** 装上起播出口。 */
    public void setPlayRequest(PlayRequest request) {
        playRequest = request;
    }

    /** 返回：交给宿主（回到曲库页的其它 tab）。 */
    @Override
    protected void onBackPressed() {
        if (closeRequest != null) {
            closeRequest.run();
        }
    }

    /** 关闭出口（由宿主注入）。 */
    public interface CloseRequest {
        /** 用户按了返回。 */
        void run();
    }

    private CloseRequest closeRequest;

    /** 装上关闭出口。 */
    public void setCloseRequest(CloseRequest request) {
        closeRequest = request;
    }

    /** 最近播放清单（副本，宿主偶尔要读）。 */
    public List<String> recentPaths() {
        return new ArrayList<String>(paths);
    }
}
