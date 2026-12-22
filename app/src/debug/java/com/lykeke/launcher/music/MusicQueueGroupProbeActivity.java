package com.lykeke.launcher.music;

import android.app.Activity;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
/**
 * 播放队列页「多来源分组」的**取证页**（<b>仅 debug 源集</b>，不进 release，。
 *
 * <p><b>干什么</b>：把真的 {@link MusicQueuePageView} 摆出来，队列里塞三批不同来源的歌，
 * 让项目经理在模拟器上真机截图（日 / 夜各一张），并量左右内边距、走焦点链。
 *
 * <p><b>为什么需要这个页</b>：队列只有在「真的播过东西」之后才有内容，而
 * <b>三批混在一起</b>的队列要用户真的走一遍「点曲库某一行 → 进专辑详情 → 加入队列」
 * 才做得出来。模拟器上曲库扫不出来，
 * 这条路径根本走不通——没有这张页，「队列分组长什么样」就永远验不实。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>页面是**真的** {@link MusicQueuePageView}（自己算段、自己铺组头、自己接焦点链、
 *       自己按档上色）；</li>
 *   <li>队列是**真的** {@link PlayQueue}，三批用 {@code setTracks(paths, groups, index)}
 *       灌进去——与生产路径 {@code MusicDetailPageView#playGroup} 调的是同一个方法；</li>
 *   <li>段序列、组头文字、组内条数全部由 {@link QueueGrouping} 与页面自己算出来；</li>
 *   <li>曲库快照是**真的** {@link LocalSong}，走页面自己的 {@code setLibrary} 进去。</li>
 * </ul>
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件，也不带任何权限。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicQueueGroupProbeActivity --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.MusicQueueGroupProbeActivity --es mode night
 * </pre>
 */
public class MusicQueueGroupProbeActivity extends Activity {

    /** 档位选择：day / night。 */
    private static final String EXTRA_MODE = "mode";

    /**
     * 三批曲目的路径。
     *
     * <p>三批的名字分别是「本地曲库」「专辑 · 夜曲」「文件夹 · Roadtrip」——
     * 覆盖了本轮支持的四种批里的三种（整库 / 专辑 / 文件夹），
     * 足够验「组头 + 组内条数 + 边界」。
     */
    private static final String[] LIBRARY_PATHS = {
            "/storage/sdcard/Music/晴天.mp3",
            "/storage/sdcard/Music/稻香.mp3",
    };
    private static final String[] ALBUM_PATHS = {
            "/storage/sdcard/Music/夜曲.mp3",
            "/storage/sdcard/Music/发如雪.mp3",
            "/storage/sdcard/Music/黑色毛衣.mp3",
    };
    private static final String[] FOLDER_PATHS = {
            "/storage/sdcard/Music/Roadtrip/海岸线.mp3",
            "/storage/sdcard/Music/Roadtrip/光辉岁月.mp3",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyProbeNight("night".equals(getStringExtra(EXTRA_MODE, "day")));

        MusicQueuePageView page = new MusicQueuePageView(this, sampleQueue());
        page.setLibrary(sampleLibrary());
        // 取证页不接动作与返回：这一屏只验「组头 + 组内行 + 焦点链」，
        // 上移 / 移除走的是既有的 Command 出口。
        page.setFocusableInTouchMode(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getResources().getColor(
                com.lykeke.launcher.ui.PageNightMode.isNight()
                        ? com.lykeke.launcher.R.color.sg_page_bg_night
                        : com.lykeke.launcher.R.color.sg_page_bg_day));
        page.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(page);
        setContentView(root);
        // 焦点链要能走完：把焦点交给本页入口（动作条第一枚），
        // 之后 DOWN 逐首走、RIGHT 走到行尾动作片 —— 与生产路径同一个入口。
        page.takeFocus();
    }

    /**
     * 造一个三批的队列：整库 2 首 → 专辑《十一月的萧邦》3 首 → 文件夹 Roadtrip 2 首。
     *
     * <p>三段**互不相邻**（同一批不相邻本来就是三段），所以队列页应当画三条组头。
     *
     * @return 带组信息的队列，当前曲指向第 3 首（专辑那批的第一首）
     */
    private PlayQueue sampleQueue() {
        List<String> paths = new ArrayList<String>();
        List<QueueGroup> groups = new ArrayList<QueueGroup>();
        addBatch(paths, groups, LIBRARY_PATHS, QueueGroup.library());
        addBatch(paths, groups, ALBUM_PATHS, QueueGroup.album("十一月的萧邦"));
        addBatch(paths, groups, FOLDER_PATHS, QueueGroup.folder("Roadtrip"));
        PlayQueue queue = new PlayQueue();
        queue.setTracks(paths, groups, LIBRARY_PATHS.length);
        return queue;
    }

    /** 把一批曲目接进队列，每一行归同一个组。 */
    private static void addBatch(List<String> paths, List<QueueGroup> groups,
                                 String[] batch, QueueGroup group) {
        for (String path : batch) {
            paths.add(path);
            groups.add(group);
        }
    }

    /**
     * 造一份曲库快照：与队列里的路径一一对应（否则那一行只剩文件名）。
     *
     * @return 曲库快照
     */
    private List<LocalSong> sampleLibrary() {
        List<LocalSong> songs = new ArrayList<LocalSong>();
        long id = 1L;
        id = addSongs(songs, id, LIBRARY_PATHS, "周杰伦 / 叶惠美");
        id = addSongs(songs, id, ALBUM_PATHS, "周杰伦 / 十一月的萧邦");
        addSongs(songs, id, FOLDER_PATHS, "Beyond / 海阔天空");
        return songs;
    }

    /** 造一批曲目元数据：曲名取文件名去掉扩展名，歌手 / 专辑按批给。 */
    private static long addSongs(List<LocalSong> songs, long startId, String[] paths, String meta) {
        long id = startId;
        for (String path : paths) {
            songs.add(new LocalSong(id++, titleOf(path), meta, "", 240_000L, path, 4_000_000L));
        }
        return id;
    }

    /** 从路径取曲名（最后一段去掉扩展名）。 */
    private static String titleOf(String path) {
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 && slash + 1 < path.length() ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * 把档位喂给 {@link com.lykeke.launcher.theme.ThemeApplier}（全站唯一判档入口）。
     *
     * <p><b>为什么必须走它而不是本页自己选颜色</b>：每一页的配色都问
     * {@code PageNightMode.mode()} → {@code ThemeApplier.isNight()}。
     * 本页若自己按 mode 参数选颜色，拍出来的「夜间」只是本页的样子。
     *
     * @param night true 表示夜间档
     */
    private void applyProbeNight(boolean night) {
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier != null) {
            applier.onDayNightChanged(night ? 1 : 0);
        }
    }

    /** 取一个字符串参数（没有就用兜底值）。 */
    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
}
