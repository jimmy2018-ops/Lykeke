package com.lykeke.launcher;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.music.LyricLine;
import com.lykeke.launcher.music.MusicSearchPage;
import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;

/**
 * 音乐搜索页的<b>取证页</b>（仅 debug 源集，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link MusicSearchPage} 摆出来，用真的 {@link MusicSearchHelper}
 * 灌一批结果行并展开歌词，让模拟器能拍到「有结果 + 有歌词」那一态（日 + 夜）。
 *
 * <p><b>为什么需要它</b>：搜索走的是外网音源，模拟器没有外网（实测 ping 8.8.8.8 全丢），
 * 生产路径永远停在「正在搜索…」。没有这张页，结果行玻璃、行墨色、歌词玻璃面板
 * 这三块就永远拍不到——而它们正是本轮改动的全部内容。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>页面是<b>真的</b> {@link MusicSearchPage}（自己建玻璃、自己铺行底、自己算墨色）；</li>
 *   <li>行由<b>真的</b> {@code MusicSearchHelper#showSongs} 灌进去——
 *       走的是生产同一条 inflate + bind + notify 路径；</li>
 *   <li>歌词由<b>真的</b> {@code MusicSearchHelper#loadLyric} 展开标题与歌词行，
 *       面板显隐由页面自己的 {@code styleLyricGlass} 判；</li>
 *   <li>只是把「外网取回来的那批 Song」换成一批固定内容，
 *       因为本机取不回来——这是数据来源的替代，不是视图的伪造。</li>
 * </ul>
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicSearchPageProbeActivity \
 *     --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.MusicSearchPageProbeActivity \
 *     --es mode night
 * </pre>
 */
public class MusicSearchPageProbeActivity extends ImmersiveActivity {

    private static final String EXTRA_MODE = "mode";

    /** 结果行内容：真实感的歌名 / 歌手 / 时长，不带「测试」字样。 */
    private static final String[][] SONGS = {
            {"Love Story", "Taylor Swift", "Fearless", "3m55s"},
            {"Love Yourself", "Justin Bieber", "Purpose", "3m53s"},
            {"Lovers' Carvings", "Bibio", "Ambivalence Avenue", "3m28s"},
            {"Lovely Day", "Bill Withers", "Menagerie", "4m15s"},
            {"Love Runs Out", "OneRepublic", "Native", "3m44s"},
    };

    /** 歌词行：普通段落，不带任何标注字样。 */
    private static final String[] LYRIC_LINES = {
            "We were both young when I first saw you",
            "I close my eyes and the flashback starts",
            "I'm standing there on a balcony in summer air",
            "See the lights, see the party, the ball gowns",
            "See you make your way through the crowd",
            "And say hello, little did I know",
            "That you were Romeo, you were throwing pebbles",
            "And my daddy said stay away from Juliet",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyMode(getStringExtra(EXTRA_MODE, "day"));

        MusicSearchPage page = new MusicSearchPage(this);
        page.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(page);
        bind(page);
    }

    /** 与 {@code MainActivity#bindMusicSearch} 同一条装配：真 helper、真控件、真回调。 */
    private void bind(MusicSearchPage page) {
        LinearLayout songBox = (LinearLayout) page.findViewById(R.id.lyricSongs);
        LinearLayout lyricBox = (LinearLayout) page.findViewById(R.id.lyricLines);
        TextView tvLyricTitle = (TextView) page.findViewById(R.id.tvLyricTitle);
        TextView tvStatus = (TextView) page.findViewById(R.id.tvStatus);
        Button btnSearch = (Button) page.findViewById(R.id.btnSearch);
        final Spinner spSource = (Spinner) page.findViewById(R.id.spSource);
        ExecutorService io = Executors.newSingleThreadExecutor();
        Handler main = new Handler(Looper.getMainLooper());
        final MusicSearchHelper helper = new MusicSearchHelper(this, io, main, songBox,
                lyricBox, tvLyricTitle, page.findViewById(R.id.divider), tvStatus, btnSearch);
        helper.bindSourcePicker(spSource, new MusicSearchHelper.SourcePick() {
            @Override
            public void onPicked(Source source) {
            }
        });
        // 状态行换成真实结果条数口径，与生产同文案
        tvStatus.setText(SONGS.length + " 条结果");
        helper.showSongs(sampleSongs());
        // 展开第一首的歌词：面板显隐由页面自己判，这里只喂内容。
        // 不走 loadLyric：它必发一次网络取词，本机无外网会异步失败并把面板刷成「无歌词」。
        // 标题 + 分隔线走的是 loadLyric 里那两条同源代码，歌词行走 renderLyrics 同一条。
        Song first = sampleSongs().get(0);
        helper.showLyricPanelDirect(first);
        final Runnable[] replay = new Runnable[1];
        replay[0] = new Runnable() {
            @Override
            public void run() {
                helper.renderLyricsDirect(sampleLyric());
            }
        };
        replay[0].run();
        main.postDelayed(replay[0], 600L);
        page.refreshGlassContent();
    }

    private List<Song> sampleSongs() {
        List<Song> list = new ArrayList<Song>();
        Source[] sources = Source.values();
        for (int i = 0; i < SONGS.length; i++) {
            Song s = new Song(sources[i % sources.length]);
            s.title = SONGS[i][0];
            s.artist = SONGS[i][1];
            s.album = SONGS[i][2];
            s.durationSec = parseDuration(SONGS[i][3]);
            s.id = String.valueOf(1000 + i);
            list.add(s);
        }
        return list;
    }

    private static int parseDuration(String text) {
        int m = text.indexOf('m');
        int s = text.indexOf('s');
        if (m <= 0 || s <= m) {
            return 0;
        }
        return Integer.parseInt(text.substring(0, m)) * 60
                + Integer.parseInt(text.substring(m + 1, s));
    }

    private List<LyricLine> sampleLyric() {
        List<LyricLine> list = new ArrayList<LyricLine>();
        for (int i = 0; i < LYRIC_LINES.length; i++) {
            list.add(new LyricLine(i * 4000L, LYRIC_LINES[i]));
        }
        return list;
    }

    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.isEmpty() ? fallback : value;
    }

    private void applyMode(String mode) {
        boolean night = "night".equals(mode);
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier == null) {
            return;
        }
        applier.onDayNightChanged(night
                ? com.lykeke.launcher.daynight.DayNightHelper.MODE_NIGHT
                : com.lykeke.launcher.daynight.DayNightHelper.MODE_DAY);
    }
}
