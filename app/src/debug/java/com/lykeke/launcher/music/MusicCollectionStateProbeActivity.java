package com.lykeke.launcher.music;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 收藏 / 歌单 / 队列三页的**错误态与加载态**取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link MusicCollectionPageView} 的三个子类摆出来，
 * 用真实的那几个口把状态推到「错误」与「加载」，让项目经理在模拟器上真机截图。
 *
 * <p><b>为什么需要这个页</b>：错误态与加载态在正常操作下**几乎遇不到**
 * ——收藏 / 歌单 / 队列都是本地偏好或本地值对象，读它们不会失败，
 * 除非 Store 拿不到（进程里没有偏好文件 / 卷读不出来）。
 * 没有这个页，那两态就只能靠「等一次偶发故障」才能验一次，
 * 等于这两态永远验不实。
 *
 * <p><b>怎么做到「不伪造」</b>：不 new 一个假状态再画上去，而是走页面自己的口——
 * {@code markFailed(true)} / {@code markLoading(true)} / {@code markEmpty(...)}，
 * 页面自己判显隐、自己挑文案。取证页只负责**把状态推过去**，
 * 挑哪句文案、画不画都是页面自己的决定（所以验到的就是真实的那一句）。
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件（sourceSets 已按 debug/main 分开），也不带任何权限。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicCollectionStateProbeActivity \
 *     --es page favorites --es state error
 * adb shell am start -n com.lykeke.launcher/.music.MusicCollectionStateProbeActivity \
 *     --es page playlist --es state loading
 * adb shell am start -n com.lykeke.launcher/.music.MusicCollectionStateProbeActivity \
 *     --es page queue --es state error
 * </pre>
 * 不带 {@code --es state} 就是**错误 + 加载同屏**。
 */
public class MusicCollectionStateProbeActivity extends Activity {

    /** 页面选择：收藏 / 歌单 / 队列。 */
    private static final String EXTRA_PAGE = "page";
    /** 状态选择：error / loading / normal。 */
    private static final String EXTRA_STATE = "state";

    /** 造曲库快照用的假路径（真机上的曲库路径长这样，取最后一段当曲名）。 */
    private static final String[] SAMPLE_PATHS = {
            "/storage/sdcard/Music/晴天.mp3",
            "/storage/sdcard/Music/夜曲.mp3",
            "/storage/sdcard/Music/海岸线.mp3",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String page = getIntent().getStringExtra(EXTRA_PAGE);
        String state = getIntent().getStringExtra(EXTRA_STATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getResources().getColor(R.color.sg_page_bg_day));
        int pad = Math.round(getResources().getDisplayMetrics().density * 8f);
        root.setPadding(pad, pad, pad, pad);

        if (state == null) {
            // 错误 + 加载同屏
            root.addView(page(page, true, false));
            root.addView(page(page, false, true));
        } else if ("normal".equals(state)) {
            root.addView(normalPage(page));
        } else {
            root.addView(page(page, "error".equals(state), "loading".equals(state)));
        }
        setContentView(root);
    }

    /**
     * 造一屏**正常列表态**：真页面 + 真 Store（内存介质）+ 真曲库快照。
     *
     * <p>画出来的是**真的行**（曲名 / 歌手–专辑 / 时长 / 行尾动作片），
     * 不是拼出来的假行 —— Store 是真的 {@link FavoriteStore} /
     * {@link PlaylistStore}，只是介质换成内存里的那份。
     *
     * @param which 哪个页面
     * @return 摆好的那一屏
     */
    private View normalPage(String which) {
        MemoryStore memory = new MemoryStore();
        List<LocalSong> library = sampleLibrary();
        MusicCollectionPageView view;
        if ("playlist".equals(which)) {
            // 真建一条歌单（内置「喜欢」由 Store 自带），再往里真加两首。
            PlaylistStore playlists = new PlaylistStore(memory, new FavoriteStore(memory));
            String id = playlists.create("通勤");
            if (id != null) {
                playlists.addTrack(id, SAMPLE_PATHS[0]);
                playlists.addTrack(id, SAMPLE_PATHS[1]);
            }
            MusicPlaylistsPageView page = new MusicPlaylistsPageView(this, playlists);
            page.setLibrary(library);
            page.setTitle(R.string.music_playlist_title);
            view = page;
        } else if ("queue".equals(which)) {
            MusicQueuePageView page = new MusicQueuePageView(this, sampleQueue());
            page.setLibrary(library);
            page.setTitle(R.string.music_queue_title);
            view = page;
        } else {
            // 收藏页：先真的收藏两首，再建页面 —— 走的是真的 FavoriteStore.setFavorite。
            FavoriteStore favorites = new FavoriteStore(memory);
            favorites.setFavorite(SAMPLE_PATHS[0], true);
            favorites.setFavorite(SAMPLE_PATHS[1], true);
            MusicFavoritesPageView page = new MusicFavoritesPageView(this, favorites);
            page.setLibrary(library);
            page.setTitle(R.string.music_favorites_title);
            view = page;
        }
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return view;
    }

    /**
     * 造一个队列：三首，当前在第二首。
     *
     * @return 队列
     */
    private PlayQueue sampleQueue() {
        PlayQueue queue = new PlayQueue();
        List<String> paths = new ArrayList<String>();
        for (String path : SAMPLE_PATHS) {
            paths.add(path);
        }
        queue.setTracks(paths, 1);
        return queue;
    }

    /**
     * 造一份曲库快照：三首，各有标题 / 歌手 / 专辑 / 时长。
     *
     * @return 曲库快照
     */
    private List<LocalSong> sampleLibrary() {
        List<LocalSong> songs = new ArrayList<LocalSong>();
        songs.add(new LocalSong(1L, "晴天", "周杰伦", "叶惠美", 269000L,
                SAMPLE_PATHS[0], 1441226L));
        songs.add(new LocalSong(2L, "夜曲", "周杰伦", "十一月的萧邦", 275000L,
                SAMPLE_PATHS[1], 1441235L));
        songs.add(new LocalSong(3L, "海岸线", "Beyond", "海", 261000L,
                SAMPLE_PATHS[2], 1441220L));
        return songs;
    }

    /**
     * 造一屏：真页面 + 推好的状态。
     *
     * @param which  哪个页面
     * @param failed 是否错误态
     * @param loading 是否加载态
     * @return 摆好的那一屏
     */
    private View page(String which, boolean failed, boolean loading) {
        MusicCollectionPageView view = createPage(which);
        if (view == null) {
            return new TextView(this);
        }
        // 推状态：走页面自己的口，页面自己判显隐、自己挑文案
        view.markFailed(failed);
        view.markLoading(loading);
        view.markEmpty(!failed && !loading);
        view.refresh();
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return view;
    }

    /**
     * 造三个页面中的一个。
     *
     * @param which favorites / playlist / queue
     * @return 页面；名字不认识时返回 null
     */
    private MusicCollectionPageView createPage(String which) {
        if ("playlist".equals(which)) {
            MusicPlaylistsPageView page = new MusicPlaylistsPageView(this, null);
            page.setTitle(R.string.music_playlist_title);
            return page;
        }
        if ("queue".equals(which)) {
            MusicQueuePageView page = new MusicQueuePageView(this, null);
            page.setTitle(R.string.music_queue_title);
            return page;
        }
        MusicFavoritesPageView page = new MusicFavoritesPageView(this, null);
        page.setTitle(R.string.music_favorites_title);
        return page;
    }

    /**
     * 内存里的键值介质（取证用：让 Store 有一条真数据可读）。
     *
     * <p>与生产那条 {@code SharedPrefsKeyValueStore} 同一份契约：
     * {@code get} 读不到就给默认值，{@code put} 同步写进去。
     * 页面画出来的是真的行，**不碰任何落盘**。
     */
    private static final class MemoryStore implements KeyValueStore {

        private final Map<String, String> map = new HashMap<String, String>();

        @Override
        public String get(String key, String defValue) {
            if (key == null || !map.containsKey(key)) {
                return defValue;
            }
            return map.get(key);
        }

        @Override
        public boolean put(String key, String value) {
            if (key == null) {
                return false;
            }
            map.put(key, value);
            return true;
        }
    }
}
