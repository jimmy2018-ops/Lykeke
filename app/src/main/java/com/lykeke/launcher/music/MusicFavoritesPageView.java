package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>信息结构</b>：曲名 / 歌手–专辑 / 时长 + 行尾「取消收藏」动作。
 * 空态是「还没有收藏」+ 一句人话原因。
 *
 * <p><b>数据一律来自 {@link FavoriteStore}</b>：收藏状态、收藏清单都是那份真相。
 * 本页<b>不自己解析 JSON、不自己算收藏状态</b>（派单 §3.2 的硬要求）——
 * 清单问 {@code favorites()}，取消收藏问 {@code setFavorite(path, false)}。
 *
 * <p><b>元数据从曲库来</b>：收藏只存路径，曲名 / 歌手 / 专辑 / 时长要按路径
 * 去曲库快照里查（查不到就退化成只显示文件名）——与队列页同一口径。
 *
 * <p><b>五态</b>：正常 / 空（还没收藏）/ 错误（读不了或写不进）/ 加载（正在读）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicFavoritesPageView extends MusicCollectionPageView {

    /** 收藏的真相。 */
    private final FavoriteStore favorites;
    /** 曲库快照（按 path 查元数据用）。 */
    private List<LocalSong> library = Collections.emptyList();
    /** 当前收藏清单（按加入顺序）。 */
    private List<String> paths = Collections.emptyList();

    /**
     * @param context   宿主上下文
     * @param favorites 收藏的真相；为 null 时本页显示错误态（不崩）
     */
    public MusicFavoritesPageView(Context context, FavoriteStore favorites) {
        super(context);
        this.favorites = favorites;
        LayoutInflater.from(context).inflate(R.layout.page_music_collection, this, true);
        setTitle(R.string.music_library_tab_favorite);
        onPageReady();
        reload();
    }

    /** 曲库快照更新：按路径查元数据用。 */
    public void setLibrary(List<LocalSong> songs) {
        library = emptyIfNull(songs);
        reload();
    }

    /** 重读收藏并重画。 */
    public void reload() {
        boolean broken = favorites == null;
        paths = broken ? Collections.<String>emptyList() : favorites.favorites();
        markFailed(broken);
        markLoading(false);
        markEmpty(!broken && paths.isEmpty());
        refresh();
    }

    /** 收藏页没有动作条：唯一的动作（取消收藏）在每一行的行尾。 */
    @Override
    protected void renderActions() {
        if (actions() != null) {
            actions().removeAllViews();
        }
    }

    /**
     * 这一页有**几行数据**（收藏条数）。
     *
     * <p>为什么要按数据数而不是行容器：空态 / 错误态 / 加载态下行容器是空的，
     * 但那是「没有行」——「记忆行」的兜底不应当把它当成「有行」
     *
     * @return 收藏条数
     */
    @Override
    protected int dataRowCount() {
        return paths.size();
    }

    /** 铺行：收藏里的每一首一行，行尾一枚「取消收藏」。 */
    @Override
    protected void renderContent() {
        for (String path : paths) {
            final LocalSong song = findByPath(path);
            rows().addView(MusicCollectionRows.trackRow(getContext(), song, false,
                    rowBackgroundRes(), night,
                    getContext().getString(R.string.music_action_favorite_remove),
                    new MusicCollectionRows.OnSongAction() {
                        @Override
                        public void run(LocalSong picked) {
                            play(picked);
                        }
                    },
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            removeFavorite(path);
                        }
                    }));
        }
    }

    /** 取消收藏这一首：问 {@link FavoriteStore}，然后重画。 */
    private void removeFavorite(String path) {
        if (favorites == null) {
            return;
        }
        favorites.setFavorite(path, false);
        reload();
    }

    /** 起播一首（走宿主注入的出口，页面不认识控制器）。 */
    private void play(LocalSong song) {
        if (song == null || playRequest == null) {
            return;
        }
        playRequest.onPlayRequested(song);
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

    /** 收藏清单（副本，宿主偶尔要读）。 */
    public List<String> favoritePaths() {
        return new ArrayList<String>(paths);
    }
}
