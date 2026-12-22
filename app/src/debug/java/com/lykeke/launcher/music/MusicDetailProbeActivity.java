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
 * 分组详情页（专辑 / 艺人 / 文件夹）与最近播放页的**取证页**（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link MusicDetailPageView} 的三个子类与真 {@link MusicRecentPageView}
 * 摆出来，让项目经理在模拟器上真机截图。
 *
 * <p><b>为什么需要这个页</b>：模拟器上 {@code LocalMusicScanner} 扫不出曲库
 *，于是曲库页的
 * 「专辑 / 艺人 / 文件夹」三片在模拟器上永远是空的，
 * 详情页与最近页**根本进不去**——没有这张取证页，这四屏就永远验不实。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>分组走**真的** {@link LocalGrouping}（{@code byAlbum / byArtist / byFolder}）——
 *       组的归并与排序是那份纯逻辑算的，本页不自己归并；</li>
 *   <li>曲目是**真的** {@link LocalSong}（标题 / 歌手 / 专辑 / 时长）；</li>
 *   <li>最近播放走**真的** {@link RecentStore}（介质是内存里那份，不碰任何落盘），
 *       并**真的** {@code add} 过三首——顺序与去重都是那个 Store 算的；</li>
 *   <li>页面是**真的** {@link MusicDetailPageView} / {@link MusicRecentPageView}，
 *       自己判显隐、自己挑文案、自己铺行。</li>
 * </ul>
 * 画出来的是**真的行**（曲名 / 歌手–专辑 / 时长 / 底部三枚动作片），
 * 不是拼出来的假行。
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件（sourceSets 已按 debug/main 分开），也不带任何权限。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicDetailProbeActivity --es page album
 * adb shell am start -n com.lykeke.launcher/.music.MusicDetailProbeActivity --es page artist
 * adb shell am start -n com.lykeke.launcher/.music.MusicDetailProbeActivity --es page folder
 * adb shell am start -n com.lykeke.launcher/.music.MusicDetailProbeActivity --es page recent
 * </pre>
 */
public class MusicDetailProbeActivity extends Activity {

    /** 页面选择：album / artist / folder / recent。 */
    private static final String EXTRA_PAGE = "page";

    /** 造曲库快照用的假路径（真机上的曲库路径长这样，取最后一段当曲名）。 */
    private static final String[] SAMPLE_PATHS = {
            "/storage/sdcard/Music/晴天.mp3",
            "/storage/sdcard/Music/夜曲.mp3",
            "/storage/sdcard/Music/海岸线.mp3",
            "/storage/sdcard/Music/七里香.mp3",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String page = getIntent().getStringExtra(EXTRA_PAGE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getResources().getColor(R.color.sg_page_bg_day));
        int pad = Math.round(getResources().getDisplayMetrics().density * 8f);
        root.setPadding(pad, pad, pad, pad);

        View content = build(page);
        if (content != null) {
            root.addView(content, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        setContentView(root);
    }

    /**
     * 造一屏。
     *
     * @param which album / artist / folder / recent
     * @return 摆好的那一屏
     */
    private View build(String which) {
        List<LocalSong> library = sampleLibrary();
        if ("recent".equals(which)) {
            return recentPage(library);
        }
        int kind = kindOf(which);
        if (kind == 0) {
            return null;
        }
        MusicDetailPageView page = MusicDetailPageView.create(kind, this, null, null);
        if (page == null) {
            return null;
        }
        page.setGroup(groupOf(kind, library));
        return page;
    }

    /**
     * 最近播放页：真的 {@link RecentStore} + 真的 {@code add} 三首。
     *
     * @param library 曲库快照
     * @return 摆好的那一屏
     */
    private View recentPage(List<LocalSong> library) {
        RecentStore store = new RecentStore(new MemoryStore());
        store.add(SAMPLE_PATHS[1]);
        store.add(SAMPLE_PATHS[0]);
        store.add(SAMPLE_PATHS[3]);
        MusicRecentPageView page = new MusicRecentPageView(this, store);
        page.setLibrary(library);
        return page;
    }

    /** 页面名 → 详情页种类。 */
    private static int kindOf(String which) {
        if ("artist".equals(which)) {
            return MusicDetailPageView.KIND_ARTIST;
        }
        if ("folder".equals(which)) {
            return MusicDetailPageView.KIND_FOLDER;
        }
        return MusicDetailPageView.KIND_ALBUM;
    }

    /** 那一组（走**真的** {@link LocalGrouping}，本页不自己归并）。 */
    private static LocalGrouping.Group groupOf(int kind, List<LocalSong> library) {
        List<LocalGrouping.Group> groups;
        if (kind == MusicDetailPageView.KIND_ARTIST) {
            groups = LocalGrouping.byArtist(library);
        } else if (kind == MusicDetailPageView.KIND_FOLDER) {
            groups = LocalGrouping.byFolder(library);
        } else {
            groups = LocalGrouping.byAlbum(library);
        }
        return largest(groups);
    }

    /**
     * 取曲目最多的那一组。
     *
     * <p><b>为什么取最多的那一组</b>：取证页是为了验「一屏能放几行、
     * 标题与副标题怎么写、动作条长什么样」——只放一首的组看不出列表区的样子。
     * 分组与排序仍然是 {@link LocalGrouping} 算的，本页只是挑一个来显示。
     *
     * @param groups 分组表
     * @return 曲目最多的那一组；空表返回 null
     */
    private static LocalGrouping.Group largest(List<LocalGrouping.Group> groups) {
        LocalGrouping.Group best = null;
        for (LocalGrouping.Group group : groups) {
            if (best == null || group.size() > best.size()) {
                best = group;
            }
        }
        return best;
    }

    /**
     * 造一份曲库快照：四首，各有标题 / 歌手 / 专辑 / 时长。
     *
     * @return 曲库快照
     */
    private static List<LocalSong> sampleLibrary() {
        List<LocalSong> songs = new ArrayList<LocalSong>();
        songs.add(new LocalSong(1L, "晴天", "周杰伦", "叶惠美", 269000L,
                SAMPLE_PATHS[0], 1441226L));
        songs.add(new LocalSong(2L, "夜曲", "周杰伦", "十一月的萧邦", 275000L,
                SAMPLE_PATHS[1], 1441235L));
        songs.add(new LocalSong(3L, "海岸线", "Beyond", "海", 261000L,
                SAMPLE_PATHS[2], 1441220L));
        songs.add(new LocalSong(4L, "七里香", "周杰伦", "叶惠美", 275000L,
                SAMPLE_PATHS[3], 1441230L));
        return songs;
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
