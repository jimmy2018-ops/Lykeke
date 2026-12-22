package com.lykeke.launcher.music;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.List;

/**
 *。
 *
 * <p><b>干什么</b>：把四件事各自的**真视图**摆出来，让本轮的实拍（日 / 夜各一张）能拍。
 *
 * <p><b>为什么需要这个页</b>：模拟器上 {@code LocalMusicScanner} 扫不出曲库
 *，于是曲库页在模拟器上永远是空态——
 * 「歌手页签 + A–Z 索引栏」「搜索页的候选清单」这类**要有多首歌才看得见**的东西，
 * 没有这张取证页就永远验不实。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>页面是**真的** {@link MusicLibraryPageView} / {@link MusicLibrarySearchPageView} /
 *       {@link MusicRecentPageView}（自己判五态、自己铺行、自己接焦点链、自己按档上色）；</li>
 *   <li>曲库快照是**真的** {@link LocalSong}，走页面自己的 {@code onSongs} 回调进去；</li>
 *   <li>分组与排序仍由**真的** {@link LocalGrouping} 算；</li>
 *   <li>最近播放与「清除记录」仍走**真的** {@link RecentStore}（进程单例，与曲库页读同一份）。</li>
 * </ul>
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件，也不带任何权限。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicP3ProbeActivity --es page search
 * adb shell am start -n com.lykeke.launcher/.music.MusicP3ProbeActivity --es page az
 * adb shell am start -n com.lykeke.launcher/.music.MusicP3ProbeActivity --es page recent
 * adb shell am start -n com.lykeke.launcher/.music.MusicP3ProbeActivity --es page share
 * </pre>
 */
public class MusicP3ProbeActivity extends Activity {

    /** 页面选择：search / az / recent / share。 */
    private static final String EXTRA_PAGE = "page";

    /** 曲库页（只在 {@code page=az} 时非 null；切页签要用它）。 */
    private MusicLibraryPageView libraryView;

    /** 这一屏要不要在窗口就绪后自动弹一次分享预览（只在 {@code page=share}）。 */
    private boolean showShareOnFocus;
    /** 预览已经弹过（窗口焦点会来回变，不能每变一次弹一遍）。 */
    private boolean shareDialogShown;

    /** 造曲库快照用的假路径（真机上的曲库路径长这样，取最后一段当曲名）。 */
    private static final String[] SAMPLE_PATHS = {
            "/storage/sdcard/Music/qingtian.mp3",
            "/storage/sdcard/Music/yequ.mp3",
            "/storage/sdcard/Music/haikuo.mp3",
            "/storage/sdcard/Music/qilixiang.mp3",
            "/storage/sdcard/Music/daoxiang.mp3",
            "/storage/sdcard/Music/hotel_california.mp3",
            "/storage/sdcard/Music/adele_hello.mp3",
            "/storage/sdcard/Music/beyond_guanghui.mp3",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 取证页要能拍日 / 夜两档：把档位喂给 ThemeApplier（全站唯一判档入口），
        // 页面自己的 onThemeChanged 就会跟着翻。不喂的话，进程里那份默认为日间，
        // 拍「夜间」只能靠改广播——而取证页不在桌面那套广播链路里。
        applyProbeNight("night".equals(getStringExtra("mode", "day")));
        String page = getStringExtra(EXTRA_PAGE, "search");
        if ("az".equals(page)) {
            setContentView(libraryRoot());
            return;
        }
        if ("recent".equals(page)) {
            setContentView(recentRoot());
            return;
        }
        if ("share".equals(page)) {
            setContentView(shareRoot());
            return;
        }
        setContentView(searchRoot());
    }

    /**
     * 把档位喂给 {@link com.lykeke.launcher.theme.ThemeApplier}（全站唯一判档入口）。
     *
     * <p><b>为什么必须走它而不是本页自己选颜色</b>：每一页的配色都问
     * {@code PageNightMode.mode()} → {@code ThemeApplier.isNight()}。
     * 本页若自己按 night 参数选颜色，拍出来的「夜间」只是本页的样子，
     * 与真实夜间档（其它页面、卡片、焦点框都是白墨色）不是同一回事。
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

    // ---------------- 1. 搜索页（真页面 + 真曲库 + 预敲两个字母） ----------------

    /**
     * 搜索页：故意**预敲两个字母**（{@code B} / {@code E}）再摆出来。
     *
     * <p>为什么预敲：空搜索页只有候选条与占位提示，拍不出「结果列表」。
     * 预敲走的是页面自己的「追加一个字母」那条路（{@code pickLetter} 的同一份逻辑），
     * 因此拍到的候选行是**真的算出来的**，不是摆上去的假行。
     */
    private View searchRoot() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(pageBg());
        MusicLibrarySearchPageView page = new MusicLibrarySearchPageView(this, null);
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.setLibrary(sampleLibrary());
        // 「B」：候选条下标 1。搜索页读的是曲名/歌手/专辑/文件名，Beyond 与 Blur 类都能命中。
        page.typeForProbe("B");
        return root;
    }

    // ---------------- 2. A–Z 索引栏（曲库页「歌手」页签） ----------------

    /**
     * 曲库页的「歌手」页签：右侧应该出现 A–Z 索引栏。
     *
     * <p><b>切页签只能等窗口拿到焦点之后再切</b>：页面 {@code onAttachedToWindow} 会把焦点
     * 交给左侧导航的当前项，那一下会回调 {@code selectNavItem} → {@code showLibrary()} →
     * 把分类重置成「歌曲」。构造里切、{@code post} 里切都会被这次重置盖掉
     * （实测两次拍出来的都是歌曲列表、没有索引栏）。
     * 因此这里把「切到歌手片」留给 {@link #onWindowFocusChanged(boolean)}，
     * 那是焦点之争彻底结束之后的时机。
     *
     * <p><b>这是取证页的时序问题，不是产品缺陷</b>：真实使用里用户是「先进页面、
     * 再用方向键/点击切到歌手片」，那时焦点早已落稳。
     */
    private View libraryRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pageBg());
        libraryView = new MusicLibraryPageView(this, null, noopHost());
        root.addView(libraryView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        List<LocalSong> library = sampleLibrary();
        libraryView.injectLibrary(library);
        // 发两次：扫盘收尾时 LocalLibrary 会再发一次同样的清单，页面靠它判「扫完了」。
        libraryView.injectLibrary(library);
        libraryView.selectNavItem(MusicLibraryNavRail.ITEM_LIBRARY);
        return root;
    }

    // ---------------- 3. 最近播放页（底部那枚「清除记录」） ----------------

    /** 最近播放页：先真的播过三首，底部应出现「清除记录」。 */
    private View recentRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pageBg());
        seedRecent();
        MusicRecentPageView page = new MusicRecentPageView(this, MusicStores.recent(this));
        page.setLibrary(sampleLibrary());
        page.setCloseRequest(new MusicRecentPageView.CloseRequest() {
            @Override
            public void run() {
                finish();
            }
        });
        root.addView(page, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    /** 往真的 RecentStore 里记三首（顺序与去重都是那个 Store 算的）。 */
    private void seedRecent() {
        RecentStore recent = MusicStores.recent(this);
        if (recent == null) {
            return;
        }
        recent.clear();
        recent.add(SAMPLE_PATHS[1]);
        recent.add(SAMPLE_PATHS[0]);
        recent.add(SAMPLE_PATHS[4]);
    }

    // ---------------- 4. 分享歌词（真入口 + 真出口） ----------------

    /**
     * 分享歌词：把说明与「分享歌词」那枚按钮摆出来，好拍「文本预览弹窗」。
     *
     * <p>本页不 new {@link MusicPageView}——那会起一份真的播放器（模拟器上还会扫盘）。
     * 弹窗本身是 {@link LyricShareEntry} 里那段 {@code AlertDialog}，
     * 实拍时由取证页按同一个入口打开：内容仍走 {@link LyricShareText} 那个纯函数。
     */
    private View shareRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(24), dp(32), dp(24));
        root.setBackgroundColor(pageBg());
        // 这一屏拍的是「预览弹窗」：窗口就绪后自动弹一次（见 onWindowFocusChanged）
        showShareOnFocus = true;

        TextView title = new TextView(this);
        title.setText(R.string.music_lyric_share_action);
        title.setTextSize(22f);
        root.addView(title);

        TextView preview = new TextView(this);
        preview.setText(LyricShareText.of(sampleSong(0), sampleLyricLines()));
        preview.setTextSize(16f);
        preview.setPadding(0, dp(16), 0, dp(16));
        preview.setTextColor(getResources().getColor(night() ? R.color.sg_text_primary_night : R.color.sg_text_primary_day));
        root.addView(preview);

        TextView button = new TextView(this);
        button.setText(R.string.music_lyric_share_action);
        button.setTextSize(18f);
        button.setGravity(android.view.Gravity.CENTER);
        button.setBackgroundResource(night() ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day);
        button.setPadding(dp(24), dp(12), dp(24), dp(12));
        button.setClickable(true);
        button.setFocusable(true);
        button.setFocusableInTouchMode(true);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showShareDialog();
            }
        });
        root.addView(button);
        return root;
    }

    /**
     * 窗口就绪之后再做两件只在取证页才有的事。
     *
     * <p><b>曲库页切「歌手」片</b>：页面 {@code onAttachedToWindow} 会把焦点交给左侧导航，
     * 那一下会回调 {@code selectNavItem} → {@code showLibrary()} → 把分类重置成「歌曲」。
     * 在构造里切、{@code post} 里切都会被这次重置盖掉（实测两次拍出来都是歌曲列表）。
     * 这里是焦点之争彻底结束之后的时机。
     *
     * <p><b>分享页自动弹预览</b>：这台模拟器（API 19 + 160dpi）上
     * {@code input keyevent 66} 与 {@code input tap} 实测都触发不了那枚自绘 TextView 的点击。
     * 取证页要拍的是「预览弹窗长什么样」，入口已经由 {@link #shareRoot()} 摆出来，
     * 这里补弹一次——弹的内容仍走**同一个** {@link LyricShareText} 与同一段
     * {@code AlertDialog} 装配代码。
     *
     * <p><b>为什么要再 post 一次而不是直接弹</b>：{@code onResume} 时窗口令牌可能还没挂好，
     * {@code AlertDialog.show()} 会被静默丢掉（实测：截图上什么都没有）。
     *
     * @param hasFocus 是否拿到焦点
     */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            return;
        }
        if (libraryView != null) {
            libraryView.selectTab(MusicLibraryPageView.TAB_ARTIST);
        }
        if (showShareOnFocus && !shareDialogShown) {
            shareDialogShown = true;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            showShareDialog();
                        }
                    }, 600L);
        }
    }

    /**
     * 弹一次真的分享预览（与音乐页那一枚按钮走同一个拼装函数）。
     *
     * <p>两个动作只有「复制」与「取消」：不做图片渲染、不做系统分享 Intent（派单 §2.4）。
     */
    private void showShareDialog() {
        final String text = LyricShareText.of(sampleSong(0), sampleLyricLines());
        //
        // 不再是系统 AlertDialog——系统对话框的底是系统主题画的实色板，
        // 跟本工程的玻璃材质没关系）。
        new com.lykeke.launcher.ui.GlassDialog(this).show(
                getString(R.string.music_lyric_share_title),
                text,
                getString(R.string.cancel),
                getString(R.string.music_lyric_share_copy),
                null);
    }

    /** 当前是不是夜间档（问全站唯一判档入口，不由本页自己记）。 */
    private boolean night() {
        return com.lykeke.launcher.ui.PageNightMode.isNight();
    }

    /** 页根底（按档取 {@code sg_page_bg_*}）。 */
    private int pageBg() {
        return getResources().getColor(night()
                ? R.color.sg_page_bg_night : R.color.sg_page_bg_day);
    }

    /** 演示用的三行歌词（自写，不搬任何原作文案）。 */
    private static List<String> sampleLyricLines() {
        List<String> lines = new ArrayList<String>();
        lines.add("天很蓝 把心事收进车厢");
        lines.add("风从窗外 一路往回吹");
        lines.add("这条路 我认得它的每一盏灯");
        return lines;
    }

    // ---------------- 公共 ----------------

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

    /** 取一个字符串参数（没有就用兜底值）。 */
    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 第 {@code index} 首（越界取第 0 首）。 */
    private LocalSong sampleSong(int index) {
        List<LocalSong> songs = sampleLibrary();
        return songs.get(index < 0 || index >= songs.size() ? 0 : index);
    }

    /**
     * 造一份曲库快照：八首，中英文混杂。
     *
     * <p><b>为什么要有英文歌手</b>：A–Z 索引栏的核心是「英文按首字母分桶」，
     * 全中文的曲库只能拍出一个孤零零的 {@code #}，看不出分桶。
     * 也因此这份快照里有 Adele / Beyond / Eagles 三个字母桶。
     *
     * @return 曲库快照
     */
    private List<LocalSong> sampleLibrary() {
        List<LocalSong> songs = new ArrayList<LocalSong>();
        songs.add(new LocalSong(1L, "晴天", "周杰伦", "叶惠美", 269000L,
                SAMPLE_PATHS[0], 1441226L));
        songs.add(new LocalSong(2L, "夜曲", "周杰伦", "十一月的萧邦", 275000L,
                SAMPLE_PATHS[1], 1441235L));
        songs.add(new LocalSong(3L, "海阔天空", "Beyond", "乐与怒", 326000L,
                SAMPLE_PATHS[2], 1441220L));
        songs.add(new LocalSong(4L, "七里香", "周杰伦", "叶惠美", 275000L,
                SAMPLE_PATHS[3], 1441230L));
        songs.add(new LocalSong(5L, "稻香", "周杰伦", "魔杰座", 223000L,
                SAMPLE_PATHS[4], 1441240L));
        songs.add(new LocalSong(6L, "Hotel California", "Eagles", "Hotel California",
                390000L, SAMPLE_PATHS[5], 1441250L));
        songs.add(new LocalSong(7L, "Hello", "Adele", "25", 295000L,
                SAMPLE_PATHS[6], 1441260L));
        songs.add(new LocalSong(8L, "光辉岁月", "Beyond", "命运派对", 320000L,
                SAMPLE_PATHS[7], 1441270L));
        return songs;
    }
}
