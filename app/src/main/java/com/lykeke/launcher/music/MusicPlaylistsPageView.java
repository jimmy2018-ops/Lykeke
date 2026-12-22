package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import com.lykeke.launcher.R;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>信息结构</b>：歌单列表（名称 + 曲目数）+ 动作条（新建 / 重命名 / 删除）；
 * 进入某条歌单后是它的曲目列表 + 动作条（移出曲目 / 回到歌单）。
 *
 * <p><b>内置「喜欢」置顶且不可改名不可删</b>：它恒排第一（{@link PlaylistStore#playlists()}
 * 保证），且那一行不画「重命名」「删除」——不可改的动作**不画出来**，
 * 画出来再按了没反应是本工程反复禁止的那一类坑。
 *
 * <p><b>数据一律来自 {@link PlaylistStore}</b>：本页<b>不自己解析 JSON</b>
 * （派单 §3.2 的硬要求）。新建 / 改名 / 删 / 加曲 / 移曲全部问它。
 *
 * <p><b>方向键可用</b>：
 * <ul>
 *   <li>上下：列表内浏览；</li>
 *   <li>左右：在动作条上换动作片（动作条只有一枚时左右不动）；</li>
 *   <li>确定：选中当前项（歌单 → 进入；曲目 → 起播；动作片 → 执行）。</li>
 * </ul>
 *
 * <p><b>五态</b>：正常 / 空（还没有歌单）/ 错误（读不了或写不进）/ 加载（正在读）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicPlaylistsPageView extends MusicCollectionPageView {

    /** 三个预设名（车机没有中文输入法，自由输入这一轮不做）。 */
    private static final int NAME_PRESET_COUNT = 3;

    /** 歌单的真相。 */
    private final PlaylistStore playlists;
    /** 曲库快照（按 path 查元数据用）。 */
    private List<LocalSong> library = Collections.emptyList();
    /** 当前歌单列表（「喜欢」恒第一）。 */
    private List<Playlist> items = Collections.emptyList();
    /** 正在看的那条歌单（null = 在歌单列表上）。 */
    private Playlist opened;
    /** 预设名当前选中第几个（0 起）。 */
    private int namePreset;
    /**
     * 选单模式：正在为某一首挑歌单（null = 不在选单模式）。
     *
     * <p><b>为什么用「切到歌单页挑」而不是弹一个浮层</b>：车机上没有触摸屏，
     * 浮层要自己管焦点与返回；切到歌单页挑是「换一页」——焦点链、返回语义、
     * 五态全部沿用既有的，一行新代码都不用。
     */
    private String pickingFor;

    /**
     * @param context   宿主上下文
     * @param playlists 歌单的真相；为 null 时本页显示错误态（不崩）
     */
    public MusicPlaylistsPageView(Context context, PlaylistStore playlists) {
        super(context);
        this.playlists = playlists;
        LayoutInflater.from(context).inflate(R.layout.page_music_collection, this, true);
        setTitle(R.string.music_library_tab_playlist);
        onPageReady();
        reload();
    }

    /** 曲库快照更新：按路径查元数据用。 */
    public void setLibrary(List<LocalSong> songs) {
        library = emptyIfNull(songs);
        reload();
    }

    // ---------------- 五态文案：这一页有自己的一套 ----------------
    //
    // 基类默认给的是收藏页的那三组文案。不覆写的话，
    // 歌单读失败时屏幕上写着「收藏没能读出来」——看错页。

    @Override
    protected int emptyTitleRes() {
        return mode == MODE_DETAIL
                ? R.string.music_playlist_detail_empty_title : R.string.music_playlist_empty_title;
    }

    @Override
    protected int emptyHintRes() {
        return mode == MODE_DETAIL
                ? R.string.music_playlist_detail_empty_hint : R.string.music_playlist_empty_hint;
    }

    @Override
    protected int errorTitleRes() {
        return R.string.music_playlist_error_title;
    }

    @Override
    protected int errorHintRes() {
        return R.string.music_playlist_error_hint;
    }

    @Override
    protected int loadingTitleRes() {
        return R.string.music_playlist_loading_title;
    }

    @Override
    protected int loadingHintRes() {
        return R.string.music_playlist_loading_hint;
    }

    /** 重读歌单并重画。 */
    public void reload() {
        boolean broken = playlists == null;
        items = broken ? Collections.<Playlist>emptyList() : playlists.playlists();
        markFailed(broken);
        markLoading(false);
        markEmpty(!broken && mode == MODE_LIST && items.isEmpty());
        refresh();
    }

    /** 铺行：歌单列表或某条歌单的曲目。 */
    @Override
    protected void renderContent() {
        if (mode == MODE_DETAIL && opened != null) {
            renderTracks(opened);
            return;
        }
        for (Playlist playlist : items) {
            rows().addView(MusicCollectionRows.playlistRow(getContext(), playlist,
                    rowBackgroundRes(), night, new MusicCollectionRows.OnPlaylistAction() {
                        @Override
                        public void run(Playlist picked) {
                            openPlaylist(picked);
                        }
                    }));
        }
    }

    /** 铺某条歌单的曲目：曲名 / 歌手–专辑 / 时长 + 行尾「移出歌单」。 */
    private void renderTracks(Playlist playlist) {
        for (String path : playlist.trackPaths) {
            final LocalSong song = findByPath(path);
            rows().addView(MusicCollectionRows.trackRow(getContext(), song, false,
                    rowBackgroundRes(), night,
                    getContext().getString(R.string.music_action_playlist_remove_track),
                    new MusicCollectionRows.OnSongAction() {
                        @Override
                        public void run(LocalSong picked) {
                            play(picked);
                        }
                    },
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            removeTrack(path);
                        }
                    }));
        }
    }

    /** 铺动作条：当前形态该有的动作。 */
    @Override
    protected void renderActions() {
        if (actions() == null) {
            return;
        }
        actions().removeAllViews();
        if (mode == MODE_DETAIL) {
            addAction(R.string.music_action_playlist_back, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    backToList();
                }
            });
            return;
        }
        // 选单模式：动作条只剩「取消」（回到曲库页），不给「新建 / 重命名 / 删除」——
        // 挑歌单时误删一条歌单是用户最不能接受的一类误操作。
        if (pickingFor != null) {
            addAction(R.string.music_action_playlist_cancel_pick, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cancelPicking();
                }
            });
            return;
        }
        addAction(R.string.music_action_playlist_new, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                createPlaylist();
            }
        });
        // **内置「喜欢」不可改名不可删**（规范 §8.12.5）。
        //
        // 记忆行落在内置那条上时，这两枚片**不画**——
        // 画出来按了没反应是本工程反复禁止的坑（画出来再拦一道更糟：
        // 用户按下去看到的是「没反应」，分不清是规则还是坏了）。
        //
        // 空态 / 错误态 / 加载态下没有行，那两枚片作用不到任何一条歌单。
        Playlist target = focusedPlaylist();
        if (target == null || target.systemLiked) {
            return;
        }
        addRenameAction();
        addDeleteAction();
    }

    /** 动作条里的「重命名」。 */
    private void addRenameAction() {
        addAction(R.string.music_action_playlist_rename, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renamePlaylist();
            }
        });
    }

    /** 动作条里的「删除」。 */
    private void addDeleteAction() {
        addAction(R.string.music_action_playlist_delete, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deletePlaylist();
            }
        });
    }

    /** 退出选单模式（回到普通歌单列表）。 */
    private void cancelPicking() {
        pickingFor = null;
        reload();
    }

    /** 动作条里加一枚动作片。 */
    private void addAction(int labelRes, View.OnClickListener listener) {
        actions().addView(MusicCollectionRows.actionChip(getContext(),
                getContext().getString(labelRes), rowBackgroundRes(), night ? 1 : 0,
                MusicCollectionRows.BAR_ACTION_HEIGHT_DP, listener));
    }

    // ---------------- 动作 ----------------

    /**
     * 新建歌单：名字取当前选中的那个预设。
     *
     * <p><b>为什么是预设而不是自由输入</b>：车机上没有中文输入法，
     * 自由输入意味着用户在方向键上敲不出「通勤」两个字。三个预设覆盖绝大多数场景，
     * 重命名就是在三个之间换一个（左右键换名字、确定键用它）。
     */
    private void createPlaylist() {
        if (playlists == null) {
            return;
        }
        playlists.create(presetName(namePreset));
        reload();
    }

    /** 重命名当前选中的歌单（内置「喜欢」不可改名——那一行不画这个动作）。 */
    private void renamePlaylist() {
        if (playlists == null) {
            return;
        }
        Playlist target = focusedPlaylist();
        if (target == null || target.systemLiked) {
            return;
        }
        playlists.rename(target.id, presetName(namePreset));
        reload();
    }

    /** 删除当前选中的歌单（内置「喜欢」不可删——那一行不画这个动作）。 */
    private void deletePlaylist() {
        if (playlists == null) {
            return;
        }
        Playlist target = focusedPlaylist();
        if (target == null || target.systemLiked) {
            return;
        }
        playlists.delete(target.id);
        reload();
    }

    /** 移出这一首（在内置「喜欢」里移曲 = 取消收藏，Store 内部已分流）。 */
    private void removeTrack(String path) {
        if (playlists == null || opened == null) {
            return;
        }
        playlists.removeTrack(opened.id, path);
        opened = playlists.byId(opened.id);
        reload();
    }

    /** 进入某条歌单。 */
    private void openPlaylist(Playlist playlist) {
        if (playlist == null) {
            return;
        }
        // 选单模式下点一条歌单 = 「把这首加进这条歌单」，不进去。
        if (pickingFor != null) {
            pickInto(playlist);
            return;
        }
        opened = playlist;
        mode = MODE_DETAIL;
        markEmpty(playlist.trackPaths.isEmpty());
        refresh();
    }

    /** 把正在挑的这首加进选中的歌单。 */
    private void pickInto(Playlist playlist) {
        String path = pickingFor;
        pickingFor = null;
        if (pickRequest != null && playlist != null) {
            pickRequest.onPlaylistPicked(playlist, path);
        }
        reload();
    }

    /**
     * 进入选单模式：为某一首挑一条歌单。
     *
     * @param path 要加入的曲目路径
     */
    public void startPicking(String path) {
        pickingFor = path;
        opened = null;
        mode = MODE_LIST;
        markEmpty(items.isEmpty());
        refresh();
    }

    /** 当前是否在选单模式。 */
    public boolean isPicking() {
        return pickingFor != null;
    }

    /** 选单出口（由宿主注入：真正加曲走 {@code PlaylistStore#addTrack}）。 */
    public interface PickRequest {
        /**
         * 用户为某一首选中了一条歌单。
         *
         * @param playlist 选中的歌单
         * @param path     要加进去的曲目路径
         */
        void onPlaylistPicked(Playlist playlist, String path);
    }

    private PickRequest pickRequest;

    /** 装上选单出口。 */
    public void setPickRequest(PickRequest request) {
        pickRequest = request;
    }

    /** 回到歌单列表。 */
    private void backToList() {
        opened = null;
        mode = MODE_LIST;
        markEmpty(items.isEmpty());
        refresh();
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

    /**
 * 当前选中的歌单：**记忆行**那一条。
 *
 * 按「重命名」「删除」那两枚动作片时，焦点必然在动作片自己身上，
 * 不在任何一行里 → 找不到作用对象 → 键是死的。
 * 焦点模型里没有一条键路径能同时满足「某行持焦」与「触发动作条」。
 *
 * <p>记忆行由焦点落进某一行的正文或动作片时登记（{@code MusicCollectionPageView}），
 * 离开列表时不清除——用户上移到动作条按确定，作用的就是刚才走过的那一行。
 *
 * <p>车机上没有光标，焦点框本身就是「我在哪一行」的标记；
 * 记忆行是「我刚才选的是哪一行」，两者不是一回事，不打架。
 */
    private Playlist focusedPlaylist() {
        int index = rememberedRowIndex();
        if (index < 0 || index >= items.size()) {
            return null;
        }
        return items.get(index);
    }

    /**
 * 这一页有**几行数据**（不是行容器里几个子视图）。
 *
 * <p>列表态 = 歌单条数；详情态 = 该歌单的曲目数。
 *
 * <p>为什么要按数据数而不是行容器：空态 / 错误态 / 加载态下行容器是空的，
 *
 * @return 数据行数
 */
    @Override
    protected int dataRowCount() {
        if (mode == MODE_DETAIL) {
            return opened == null ? 0 : opened.trackPaths.size();
        }
        return items.size();
    }

    /** 第 index 个预设名。 */
    private String presetName(int index) {
        switch (Math.abs(index) % NAME_PRESET_COUNT) {
            case 0:
                return getContext().getString(R.string.music_playlist_name_1);
            case 1:
                return getContext().getString(R.string.music_playlist_name_2);
            default:
                return getContext().getString(R.string.music_playlist_name_3);
        }
    }

    // ---------------- 方向键 ----------------

    /**
     * 左右键：在动作条上换动作片；在列表里则换预设名。
     *
     * <p><b>为什么左右在列表里换预设名</b>：新建 / 重命名都要一个名字，
     * 而自由输入这一轮不做。左右键在三个预设之间换，确定键执行——
     * 全程不需要键盘。
     */
    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
            int delta = keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            namePreset = (namePreset + delta + NAME_PRESET_COUNT) % NAME_PRESET_COUNT;
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * BACK：歌单详情里先退回列表、选单模式里先退出选单；不在内部层里返回 false（交宿主管）。
     *
     * {@code closeMusicLibrary()}，本页自己的 {@code onKeyDown} 收不到这个键——
     * 于是歌单详情 / 选单模式按 BACK 会把整个曲库页关掉。宿主从曲库页那一级问下来，
     * 问到的就是本方法。
     */
    boolean closeInnerLayer() {
        if (mode != MODE_DETAIL && pickingFor == null) {
            return false;
        }
        onBackPressed();
        return true;
    }

    /** 返回：在歌单详情里先退回列表，在选单模式里先退出选单，在列表上则交给宿主。 */
    @Override
    protected void onBackPressed() {
        if (mode == MODE_DETAIL) {
            backToList();
            return;
        }
        if (pickingFor != null) {
            cancelPicking();
            return;
        }
        if (closeRequest != null) {
            closeRequest.run();
        }
    }

    // ---------------- 出口 ----------------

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
}
