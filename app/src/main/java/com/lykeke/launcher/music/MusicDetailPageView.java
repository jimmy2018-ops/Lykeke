package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>三页共用一份骨架</b>：专辑 / 艺人 / 文件夹详情页的版式完全一样——
 * 顶部标题 + 副标题 + 曲目列表 + 底部动作（播放 / 加入队列 / 收藏）。
 * 差别只在「标题写什么」「副标题写什么」「空态文案是哪一套」。
 * 写成三个平行的 View 类就是三份显隐逻辑、三份配色逻辑、三份五态判定——
 * 改一次行高要改三处，而三处迟早会走样。这里把<b>会走样的部分</b>
 * （配色 / 五态 / 焦点链 / 日夜档）收在 {@link MusicCollectionPageView}，
 * 三页只提供「数据」与「文案」。
 *
 * <p><b>数据从哪来</b>：曲库分组一律走 {@link LocalGrouping}（{@link LocalGrouping.Group}），
 * 本类<b>不自己归并、不自己排序</b>。播放与队列走 {@link MusicPageController}，
 * 收藏走 {@link FavoriteStore}——UI 不自己算收藏状态、不自己解析 JSON。
 *
 * <p><b>播放这一组的三种动作</b>（都是真的接控制器，不是只有按钮）：
 * <ul>
 *   <li><b>播放</b>：把这一组的曲目整条写进队列（按组内顺序），并起播第一首；</li>
 *   <li><b>加入队列</b>：把这一组的曲目<b>追加</b>到队列末尾，当前曲不动；</li>
 *   <li><b>收藏</b>：把这一组的每一首收藏起来（已收藏的整组时按一次是取消）。</li>
 * </ul>
 *
 * <p><b>为什么组内播放要把队列换成这一组</b>：在专辑详情里点第 3 首，
 * 用户的意图是「这张专辑接着放」——队列应当是这张专辑，而不是整份曲库。
 * 队列的落盘与「当前曲跟着走」都在控制器那一侧（{@code PlayQueue} + 控制器），
 * 本页只发意图。
 *
 * <p><b>五态</b>：正常 / 空（这一组没有歌）/ 错误（组读不到）/ 加载（正在读）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public abstract class MusicDetailPageView extends MusicCollectionPageView {

    /** 分组种类：专辑。 */
    public static final int KIND_ALBUM = 1;
    /** 分组种类：艺人。 */
    public static final int KIND_ARTIST = 2;
    /** 分组种类：文件夹。 */
    public static final int KIND_FOLDER = 3;

    /** 播放编排（起播 / 队列）。null 时那两个动作按了不动（不假装成功）。 */
    private final MusicPageController controller;
    /** 收藏的真相。null 时收藏动作按了不动。 */
    private final FavoriteStore favorites;
    /** 封面加载（只有专辑页用得上）。 */
    private final MusicDetailCover cover;

    /** 当前这一组。 */
    private LocalGrouping.Group group;
    /** 组已经交给页面了没有（没交之前是加载态，不是错误态）。 */
    private boolean loaded;

    private TextView titleView;
    private TextView subtitleView;
    /** 「收藏」那枚动作片（收藏完之后改文案，不重建动作条，免得焦点丢了）。 */
    private TextView favoriteChip;

    /**
     * @param context   宿主上下文
     * @param controller 播放编排；null 时播放 / 加入队列两个动作不生效
     * @param favorites 收藏的真相；null 时收藏动作不生效
     */
    protected MusicDetailPageView(Context context, MusicPageController controller,
                                  FavoriteStore favorites) {
        super(context);
        this.controller = controller;
        this.favorites = favorites;
        this.cover = new MusicDetailCover(context);
        LayoutInflater.from(context).inflate(R.layout.page_music_detail, this, true);
        // **顺序要紧**：先把副标题与封面位捡起来，再 onPageReady()——
        // onPageReady() 里会按当前档刷一次配色（applyAccentPalette），
        // 那时副标题还没捡起来的话，那一次刷是空的，
        // 首帧就留着布局里写死的那一支（日间深灰）——夜间档下等于看不见。
        titleView = asText(findViewById(R.id.tv_music_collection_title));
        subtitleView = asText(findViewById(R.id.tv_music_detail_subtitle));
        cover.bind(findViewById(R.id.iv_music_detail_cover));
        onPageReady();
        reload();
    }

    /**
     * 造某一类的详情页（宿主只认这一个口子，不必认识三个子类）。
     *
     * @param kind       {@link #KIND_ALBUM} / {@link #KIND_ARTIST} / {@link #KIND_FOLDER}
     * @param context    宿主上下文
     * @param controller 播放编排；null 时播放 / 加入队列两个动作不生效
     * @param favorites  收藏的真相；null 时收藏动作不生效
     * @return 详情页；种类不认识时返回 null
     */
    public static MusicDetailPageView create(int kind, Context context,
                                             MusicPageController controller,
                                             FavoriteStore favorites) {
        if (kind == KIND_ALBUM) {
            return new MusicAlbumDetailPageView(context, controller, favorites);
        }
        if (kind == KIND_ARTIST) {
            return new MusicArtistDetailPageView(context, controller, favorites);
        }
        if (kind == KIND_FOLDER) {
            return new MusicFolderDetailPageView(context, controller, favorites);
        }
        return null;
    }

    /** View 取成 TextView；不是 TextView 时返回 null（不崩）。 */
    private static TextView asText(View view) {
        return view instanceof TextView ? (TextView) view : null;
    }

    /**
     * 这一组（专辑 / 艺人 / 文件夹）。
     *
     * <p>宿主在把页面挂上窗口**之前**就要调它——先给组再挂页，
     * 用户看到的**第一帧**就是内容，不会先闪一下「正在读这一组」。
     *
     * @param value 这一组；null 表示读不到（错误态）
     */
    public void setGroup(LocalGrouping.Group value) {
        group = value;
        loaded = true;
        reload();
    }

    /** 重读这一组并重画。 */
    public void reload() {
        boolean broken = loaded && group == null;
        markFailed(broken);
        markLoading(!loaded);
        markEmpty(!broken && loaded && group.songs.isEmpty());
        applyHeader();
        refresh();
    }

    /** 顶部标题与副标题。 */
    private void applyHeader() {
        if (titleView != null) {
            titleView.setText(group == null ? "" : group.name);
        }
        if (subtitleView != null) {
            subtitleView.setText(buildSubtitle(group));
        }
        applyCoverLook();
    }

    /** 封面位：只有专辑页有，其余两类不画（画一块空框不如不画）。 */
    private void applyCoverLook() {
        boolean want = wantsCover() && group != null && !group.songs.isEmpty();
        cover.show(want, want ? group.songs.get(0).path : null);
    }

    /** 这一页要不要封面位（子类覆写：只有专辑页要）。 */
    protected boolean wantsCover() {
        return false;
    }

    /** 副标题文案（子类覆写：艺人名 / 路径 / 曲目数）。 */
    protected abstract CharSequence buildSubtitle(LocalGrouping.Group value);

    /**
     * 副标题按档刷色。
     *
     * <p><b>为什么必须刷</b>：布局里副标题写的是 {@code sg_text_secondary_day}
     * （日间那一支），而基类只认自己那几个角色（页根底 / 标题 / 状态两行 / 分隔线），
     * 副标题不在其中——不刷的话夜间档下它就是**深灰压黑底**（实测拍出来
     * 「周杰伦 · 2 首」几乎看不见）。
     */
    @Override
    protected void applyAccentPalette(int mode) {
        if (subtitleView != null) {
            subtitleView.setTextColor(com.lykeke.launcher.ui.SoftGlassScheme.color(
                    getResources(), com.lykeke.launcher.ui.SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /** 空态标题（子类覆写：三页各一套，不共用一句）。 */
    @Override
    protected abstract int emptyTitleRes();

    /** 空态的人话原因（子类覆写）。 */
    @Override
    protected abstract int emptyHintRes();

    // ---------------- 内容 ----------------

    /** 铺行：这一组的每一首一行（曲名 / 歌手–专辑 / 时长），没有行尾动作片。 */
    @Override
    protected void renderContent() {
        if (group == null) {
            return;
        }
        for (final LocalSong song : group.songs) {
            rows().addView(MusicCollectionRows.trackRow(getContext(), song, false,
                    rowBackgroundRes(), night, null, new MusicCollectionRows.OnSongAction() {
                        @Override
                        public void run(LocalSong picked) {
                            playOne(picked);
                        }
                    }, null));
        }
    }

    /** 这一页有几行数据（这一组的曲目数）。 */
    @Override
    protected int dataRowCount() {
        return group == null ? 0 : group.songs.size();
    }

    // ---------------- 动作 ----------------

    /**
     * 铺动作条：播放 / 加入队列 / 收藏。
     *
     * <p><b>没有歌时这三枚片都不画</b>：它们作用在这一组的曲目上，
     * 没有曲目就没有作用对象——画出来按了没反应是本工程反复禁止的坑。
     */
    @Override
    protected void renderActions() {
        favoriteChip = null;
        if (actions() == null) {
            return;
        }
        actions().removeAllViews();
        if (group == null || group.songs.isEmpty()) {
            return;
        }
        addAction(R.string.music_detail_action_play, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playGroup();
            }
        });
        addAction(R.string.music_detail_action_queue, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                queueGroup();
            }
        });
        favoriteChip = addAction(favoriteLabelRes(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFavoriteGroup();
            }
        });
    }

    /** 动作条里加一枚动作片；返回那枚片（收藏那枚要改文案）。 */
    private TextView addAction(int labelRes, View.OnClickListener listener) {
        TextView chip = MusicCollectionRows.actionChip(getContext(),
                getContext().getString(labelRes), rowBackgroundRes(), night ? 1 : 0,
                MusicCollectionRows.BAR_ACTION_HEIGHT_DP, listener);
        actions().addView(chip);
        return chip;
    }

    /** 播放这一组：队列换成这一组，起播第一首。 */
    private void playGroup() {
        List<String> paths = pathsOf(group);
        if (controller == null || paths.isEmpty()) {
            return;
        }
        controller.setQueueTracks(paths, batchOf(paths.size()), 0);
        controller.playQueuePath(paths.get(0));
    }

    /** 播这一组里的某一首：队列换成这一组，起播这一首。 */
    private void playOne(LocalSong song) {
        List<String> paths = pathsOf(group);
        if (controller == null || song == null || song.path == null || paths.isEmpty()) {
            return;
        }
        int at = paths.indexOf(song.path);
        controller.setQueueTracks(paths, batchOf(paths.size()), at < 0 ? 0 : at);
        controller.playQueuePath(song.path);
    }

    /**
     *
     * <p><b>为什么由页面给而不是控制器猜</b>：控制器只看见一串路径，
     * 它没有任何办法分辨这串路径来自「专辑《叶惠美》」还是「文件夹 Music」——
     * 猜出来的组名会把用户带偏。知道答案的只有当前这一页。
     *
     * @param size 这一批有几首（只用于校验，不参与组名）
     * @return 这一批的组（每行同一个组：组内必须连续，这是分组语义的前提）
     */
    private List<QueueGroup> batchOf(int size) {
        QueueGroup batch = batchOfGroup();
        List<QueueGroup> groups = new ArrayList<QueueGroup>(size);
        for (int i = 0; i < size; i++) {
            groups.add(batch);
        }
        return groups;
    }

    /** 这一页对应的组（种类由子类给，名字取当前这一组的组名）。 */
    private QueueGroup batchOfGroup() {
        String name = group == null ? "" : group.name;
        switch (detailKind()) {
            case KIND_ALBUM:
                return QueueGroup.album(name);
            case KIND_ARTIST:
                return QueueGroup.artist(name);
            case KIND_FOLDER:
                return QueueGroup.folder(name);
            default:
                return QueueGroup.library();
        }
    }

    /**
     *
     * <p>与 {@link #create} 的分派一一对应：谁在这里被 {@code create} 造出来，
     * 谁就在这里报自己的 {@link #KIND_ALBUM} 等。两个 switch 写在同一类里，
     * 加第四种详情页时能一眼看见「两处都要改」。
     *
     * @return {@link #KIND_ALBUM} / {@link #KIND_ARTIST} / {@link #KIND_FOLDER}
     */
    protected abstract int detailKind();

    /**
     * 把这一组<b>追加</b>到队列末尾（当前曲不动）。
     *
     * <p><b>为什么在页面里拼而不是让控制器多一个出口</b>：控制器已经守着 500 行门槛，
     * 而「追加」这件事的规则只有一条——<b>新曲目接在旧队列后面，当前曲仍是原来那一首</b>。
     * 队列的本体在控制器那边（{@code controller.queue()}），
     * 页面读一份副本、接上这一组、再整条交回去（{@code setQueueTracks}），
     * 落盘与「当前曲跟着走」仍然只有控制器那一处负责。
     *
     * <p><b>为什么去重</b>：同一首已经在队列里时不再加第二份——
     * 队列页里同一个路径出现两次时，用户看到的是「同一首歌排了两遍」。
     *
     * （读 {@code queue.groups()} 的副本），新追加的行统一归「这一页的那一批」——
     * 于是队列页上就出现【老的第一批】【第二批】【这一批】三段，边界一眼可见。
     */
    private void queueGroup() {
        if (controller == null || group == null) {
            return;
        }
        PlayQueue queue = controller.queue();
        List<String> merged = new ArrayList<String>();
        List<QueueGroup> groups = new ArrayList<QueueGroup>();
        if (queue != null) {
            merged.addAll(queue.tracks());
            groups.addAll(queue.groups());
        }
        List<QueueGroup> added = batchOf(0);
        for (String path : pathsOf(group)) {
            if (!merged.contains(path)) {
                merged.add(path);
                groups.add(added.isEmpty() ? QueueGroup.library() : added.get(0));
            }
        }
        if (merged.isEmpty()) {
            return;
        }
        // 当前曲的下标跟着走：老队列在前面，追加的排在后面，cursor 不变。
        int cursor = queue == null ? -1 : queue.index();
        controller.setQueueTracks(merged, groups, cursor < 0 ? 0 : cursor);
    }

    /** 收藏 / 取消收藏这一组（整组一起）。 */
    private void toggleFavoriteGroup() {
        if (favorites == null || group == null || group.songs.isEmpty()) {
            return;
        }
        boolean remove = allFavorited();
        for (LocalSong song : group.songs) {
            favorites.setFavorite(song.path, !remove);
        }
        // 只改那枚片的文案，不重建动作条——重建会把焦点丢掉。
        if (favoriteChip != null) {
            favoriteChip.setText(favoriteLabelRes());
        }
    }

    /** 收藏那枚片的文案：整组都收藏了就写「已收藏」。 */
    private int favoriteLabelRes() {
        return allFavorited() ? R.string.music_detail_favorite_done
                : R.string.music_detail_action_favorite;
    }

    /**
     * 这一组是不是整组都收藏了。
     *
     * <p><b>状态问 {@link FavoriteStore}</b>（{@code isFavorite}），本页自己不算——
     *
     * @return 整组都收藏时为 true
     */
    private boolean allFavorited() {
        if (favorites == null || group == null || group.songs.isEmpty()) {
            return false;
        }
        for (LocalSong song : group.songs) {
            if (song == null || !favorites.isFavorite(song.path)) {
                return false;
            }
        }
        return true;
    }

    /** 这一组的曲目路径（按组内顺序）。 */
    private static List<String> pathsOf(LocalGrouping.Group value) {
        List<String> paths = new ArrayList<String>();
        if (value == null || value.songs == null) {
            return paths;
        }
        for (LocalSong song : value.songs) {
            if (song != null && song.path != null && !song.path.trim().isEmpty()) {
                paths.add(song.path);
            }
        }
        return paths;
    }

    // ---------------- 方向键 ----------------

    /** 动作条在列表**下方**（详情页）：焦点链是「列表 → 动作条 → 列表」一圈。 */
    @Override
    protected boolean actionBarAboveRows() {
        return false;
    }

    /** 进页面时焦点落在列表第一行（这一页的主体是曲目列表）。 */
    @Override
    protected boolean focusOnActionBar() {
        return false;
    }

    /** 返回：交给宿主（回到曲库页的原处）。 */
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
}
