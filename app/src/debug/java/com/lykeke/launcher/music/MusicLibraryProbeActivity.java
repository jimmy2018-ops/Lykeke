package com.lykeke.launcher.music;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ImmersiveActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * 曲库页的**取证页**（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link MusicLibraryPageView} 摆出来，
 * 让项目经理在模拟器上真机截「曲库 / 收藏 / 歌单 / 最近」四屏（日 + 夜）。
 *
 * <p><b>为什么需要这个页</b>：模拟器上 {@code LocalMusicScanner} 扫不出曲库
 *，
 * 于是曲库页在模拟器上永远是**空态**——
 * 空态能验，**列表态验不了**（左侧导航 + 4 页签 + 全部播放行 + 行渲染全都看不见）。
 * 没有这张取证页，四屏的列表态就永远验不实。
 *
 * <p><b>为什么继承 {@link ImmersiveActivity}</b>：
 * 生产路径是 {@code LauncherActivity extends ImmersiveActivity}，由基类把系统栏收起。
 * 取证页若自己 {@code extends Activity}，拍到的图就带状态栏与上下黑边——
 * 那不是界面本身的样子，却会被当成验收依据。所以取证页跟生产页走同一条基类，
 * <b>不改生产代码的全屏逻辑</b>，只让取证页也继承它。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>页面是**真的** {@link MusicLibraryPageView}
 *       （自己判五态、自己铺行、自己接焦点链、自己按档上色）；</li>
 *   <li>曲库快照是**真的** {@link LocalSong}（标题 / 歌手 / 专辑 / 时长），
 *       走页面自己的 {@code onSongs} 回调进去；</li>
 *   <li>分组与排序仍由**真的** {@link LocalGrouping} 算；</li>
 *   <li>收藏 / 歌单 / 最近三页仍走**真的** {@link FavoriteStore} /
 *       {@link PlaylistStore} / {@link RecentStore}
 *       （介质是内存里那份，不碰任何落盘）。</li>
 * </ul>
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件（sourceSets 已按 debug/main 分开），也不带任何权限。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicLibraryProbeActivity \
 *     --es page library --es state list
 * adb shell am start -n com.lykeke.launcher/.music.MusicLibraryProbeActivity \
 *     --es page favorite --es state list
 * adb shell am start -n com.lykeke.launcher/.music.MusicLibraryProbeActivity \
 *     --es page playlist --es state list
 * adb shell am start -n com.lykeke.launcher/.music.MusicLibraryProbeActivity \
 *     --es page recent --es state list
 * adb shell am start -n com.lykeke.launcher/.music.MusicLibraryProbeActivity \
 *     --es page library --es state empty
 * </pre>
 */
public class MusicLibraryProbeActivity extends ImmersiveActivity {

    /** 页面选择：library / favorite / playlist / recent。 */
    private static final String EXTRA_PAGE = "page";
    /** 状态选择：list（列表态）/ empty（空态）/ remote（远端行）。 */
    private static final String EXTRA_STATE = "state";
    /** 档位选择：day / night。 */
    private static final String EXTRA_MODE = "mode";

    /** 当前是不是夜间档（取证页自己那一层底要用）。 */
    private boolean nightMode;

    /** 造曲库快照用的假路径（真机上的曲库路径长这样，取最后一段当曲名）。 */
    private static final String[] SAMPLE_PATHS = {
            "/storage/sdcard/Music/晴天.mp3",
            "/storage/sdcard/Music/夜曲.mp3",
            "/storage/sdcard/Music/海岸线.mp3",
            "/storage/sdcard/Music/七里香.mp3",
            "/storage/sdcard/Music/稻香.mp3",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String page = getStringExtra(EXTRA_PAGE, "library");
        String state = getStringExtra(EXTRA_STATE, "list");
        applyMode(getStringExtra(EXTRA_MODE, "day"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // **底按档换**：曲库页本体走玻璃（近透明 10%），底下是页根底色。
        root.setBackgroundColor(getResources().getColor(nightMode
                ? R.color.sg_page_bg_night : R.color.sg_page_bg_day));

        // **先写远端来源再造页**：页面构造里就会拉一次远端，
        // 顺序反了的话那一次拉的是**上一轮留下的旧配置**（会连到别的地址上去），
        // 而「正在拉」标志又会让第二次拉被跳过——远端行永远出不来。
        if ("remote".equals(state)) {
            seedRemoteSources();
        }

        MusicLibraryPageView view = new MusicLibraryPageView(this, null, noopHost());
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(view);

        List<LocalSong> library = sampleLibrary();
        if ("empty".equals(state)) {
            view.injectLibrary(new ArrayList<LocalSong>());
            // **发两次**：真实的扫盘收尾时 {@code LocalLibrary} 会再发一次同样的清单，
            // 页面靠「内容与上一批相同」判出「扫完了」。
            // 取证页只发一次的话，页面会一直停在「正在扫描曲库…」，拍不出空态。
            view.injectLibrary(new ArrayList<LocalSong>());
        } else {
            view.injectLibrary(library);
            view.injectLibrary(library);
        }
        seedStores();

        view.selectNavItem(navItemOf(page));
        setContentView(root);
    }

    /**
     * 塞一条远端来源。
     *
     * <p><b>地址指向宿主机的假 Subsonic 服务</b>：模拟器里 {@code 10.0.2.2} 就是宿主机，
     * 那边跑着 {@code .gbtmp/fake_subsonic.py}（返回带内联 {@code song[]} 的
     * 专辑列表，形态与 Subsonic 1.16.1 一致）。于是曲库页走的是**真的那条路**：
     * 真的发请求、真的解析、真的合流——拍到的是真界面，不是拼出来的假行。
     *
     * <p><b>为什么用 {@code 10.0.2.2} 而不是 {@code 127.0.0.1}</b>：后者是模拟器自己。
     */
    private void seedRemoteSources() {
        com.lykeke.launcher.music.source.SourceLibrary library = MusicStores.sources(this);
        if (library == null) {
            return;
        }
        // 逐条删（SourceStore 没有 clear()——它是已交付的数据层，本轮不许改）
        for (com.lykeke.launcher.music.source.SourceConfig old
                : new java.util.ArrayList<com.lykeke.launcher.music.source.SourceConfig>(
                        library.store().all())) {
            library.store().remove(old);
        }
        library.store().add(new com.lykeke.launcher.music.source.SourceConfig(
                com.lykeke.launcher.music.source.SourceKind.SUBSONIC,
                "客厅", "10.0.2.2", 4040, "me", "secret"));
    }

    /** 空的出口（取证页不接返回与重扫）。 */
    private static MusicLibraryPageView.Host noopHost() {
        return new MusicLibraryPageView.Host() {
            @Override
            public void onLibraryClosed() {
            }

            @Override
            public void onRescanRequested() {
            }

            /**。 */
            @Override
            public void onMusicSourcesRequested() {
            }

            /**
             *。
             */
            @Override
            public void onTagEditRequested(LocalSong song) {
            }
        };
    }

    /**
     * 收藏 / 歌单 / 最近三页要**真的**有数据。
     *
     * <p>走真的 Store（**进程单例**，与曲库页读的是同一份），不是画上去的假行。
     *
     * <p><b>为什么用真 Store 而不是内存介质</b>：曲库页内部问的是
     * {@code MusicStores.favorites(context)} 那个进程单例，
     * 取证页要是自己造一份内存 Store，页面根本读不到——
     * 那样拍出来的收藏页会是空的，等于没拍。
     * 落盘代价：debug 取证页会往偏好文件里写三条收藏 / 一条歌单，
     * 那是 debug 源集的行为，release 包里没有这张页。
     */
    private void seedStores() {
        FavoriteStore favorites = MusicStores.favorites(this);
        if (favorites != null) {
            favorites.setFavorite(SAMPLE_PATHS[0], true);
            favorites.setFavorite(SAMPLE_PATHS[1], true);
        }
        PlaylistStore playlists = MusicStores.playlists(this);
        if (playlists != null) {
            // **复用已有的那条**，不要每次都新建：
            // 每次新建一条「通勤」，拍出来的歌单页会攒出好几条同名歌单
            // （实测拍到过三条「通勤」），与真机首次使用的样子对不上。
            String id = null;
            for (Playlist playlist : playlists.playlists()) {
                if ("通勤".equals(playlist.name)) {
                    id = playlist.id;
                    break;
                }
            }
            if (id == null) {
                id = playlists.create("通勤");
            }
            if (id != null) {
                playlists.addTrack(id, SAMPLE_PATHS[2]);
                playlists.addTrack(id, SAMPLE_PATHS[3]);
            }
        }
        RecentStore recent = MusicStores.recents(this);
        if (recent != null) {
            recent.add(SAMPLE_PATHS[1]);
            recent.add(SAMPLE_PATHS[0]);
            recent.add(SAMPLE_PATHS[4]);
        }
    }

    /**
     * 切到日间档 / 夜间档（实拍要两套）。
     *
     * <p>走 {@code ThemeApplier#onDayNightChanged}——那是全站切档的**唯一**入口，
     * 页面都是它的监听者，于是一句就把整页刷成另一档。
     *
     * @param mode {@code day} / {@code night}
     */
    private void applyMode(String mode) {
        nightMode = "night".equals(mode);
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier == null) {
            return;
        }
        applier.onDayNightChanged(nightMode
                ? com.lykeke.launcher.daynight.DayNightHelper.MODE_NIGHT
                : com.lykeke.launcher.daynight.DayNightHelper.MODE_DAY);
    }

    /** 页面名 → 左侧导航项下标。 */
    private static int navItemOf(String page) {        if ("favorite".equals(page)) {
            return MusicLibraryNavRail.ITEM_FAVORITE;
        }
        if ("playlist".equals(page)) {
            return MusicLibraryNavRail.ITEM_PLAYLIST;
        }
        if ("recent".equals(page)) {
            return MusicLibraryNavRail.ITEM_RECENT;
        }
        return MusicLibraryNavRail.ITEM_LIBRARY;
    }

    /** 取一个字符串参数（没有就用兜底值）。 */
    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    /**
     * 造一份曲库快照：五首，各有标题 / 歌手 / 专辑 / 时长。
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
        songs.add(new LocalSong(4L, "七里香", "周杰伦", "叶惠美", 275000L,
                SAMPLE_PATHS[3], 1441230L));
        songs.add(new LocalSong(5L, "稻香", "周杰伦", "魔杰座", 223000L,
                SAMPLE_PATHS[4], 1441240L));
        return songs;
    }
}
