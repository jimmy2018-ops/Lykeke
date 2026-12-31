package com.lykeke.launcher;

import android.content.Context;
import android.os.Handler;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.music.LyricLine;
import com.lykeke.launcher.music.Music;
import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.ThemedSpinner;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 音乐检索与列表/歌词视图渲染辅助类。
 * 将音乐列表填充、逐行歌词排版与多源异步搜索从 {@link MainActivity} 抽离。
 */
class MusicSearchHelper {

    /** 歌词区四档色：全部复用既有色板令牌，不另造颜色。 */
    private static final int COLOR_RES_MUTED = R.color.muted_fg;
    private static final int COLOR_RES_FG = R.color.fg;
    private static final int COLOR_RES_FG_ALT = R.color.fg_secondary;
    private static final int COLOR_RES_WARN = R.color.warn;

    private final Context context;
    private final ExecutorService io;
    private final Handler main;

    private final LinearLayout songBox;
    private final LinearLayout lyricBox;
    private final TextView tvLyricTitle;
    private final View divider;
    private final TextView tvStatus;
    private final Button btnSearch;

    private boolean busy;

    MusicSearchHelper(Context context, ExecutorService io, Handler main,
                      LinearLayout songBox, LinearLayout lyricBox,
                      TextView tvLyricTitle, View divider,
                      TextView tvStatus, Button btnSearch) {
        this.context = context;
        this.io = io;
        this.main = main;
        this.songBox = songBox;
        this.lyricBox = lyricBox;
        this.tvLyricTitle = tvLyricTitle;
        this.divider = divider;
        this.tvStatus = tvStatus;
        this.btnSearch = btnSearch;
    }

    /**
     *
     * <p>本类原先不认识来源下拉——它在 {@code MainActivity.initSpinners()} 里，
     * 与本类的搜索逻辑分居两处。表单搬进音乐搜索页之后，两者都在同一份视图上，
     * 由本类一起装更符合「一块只干一件事」：搜索表单的四个控件（输入 / 来源 / 搜索 / 状态）
     * 从此只有一个装配点。
     */
    interface SourcePick {
        /**
         * @param source 选中的来源；{@code null} 表示「全部」
         */
        void onPicked(Source source);
    }

    /** 点搜索结果行时请求起播；取流解析放到宿主侧 IO 线程做，本类不碰网络与播放器。 */
    interface PlayCallback {
        void onPlay(Song song);
    }

    private PlayCallback playCallback;

    void setPlayCallback(PlayCallback callback) {
        this.playCallback = callback;
    }

    /**
     * 装上来源下拉：适配器、选中回调都在这一处。
     *
     * @param spinner 来源下拉；null 时什么都不做（布局缺件不崩）
     * @param pick    选中结果出口
     */
    void bindSourcePicker(Spinner spinner, final SourcePick pick) {
        if (spinner == null) {
            return;
        }
        List<String> names = new ArrayList<String>();
        names.add(context.getString(R.string.music_search_source_all));
        for (Source s : Source.values()) {
            names.add(s.label());
        }
        final ThemedSpinner.Adapter adapter = ThemedSpinner.adapter(context,
                ThemedSpinner.ofLabels(names), PageNightMode.mode());
        spinner.setAdapter(adapter);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
                pick.onPicked(pos == 0 ? null : Source.values()[pos - 1]);
                // 行视图由按档自绘的 adapter 建；这里只补一次换档（日夜切换后再进页时用）
                adapter.applyMode(PageNightMode.mode());
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                pick.onPicked(null);
            }
        });
    }

    void search(String kw, Source src) {
        if (kw.isEmpty()) {
            Toast.makeText(context, R.string.search_hint, Toast.LENGTH_SHORT).show();
            return;
        }
        if (busy) {
            return;
        }
        prepareSearchUi();
        executeSearch(kw, src);
    }

    private void prepareSearchUi() {
        busy = true;
        btnSearch.setEnabled(false);
        tvStatus.setText(R.string.searching);
        songBox.removeAllViews();
        lyricBox.removeAllViews();
        tvLyricTitle.setVisibility(View.GONE);
        divider.setVisibility(View.GONE);
    }

    private void executeSearch(final String kw, final Source src) {
        io.execute(() -> {
            try {
                final List<Song> songs = src == null
                        ? Music.searchBest(kw, "", 5)
                        : Music.search(src, kw, 10);
                main.post(() -> onSearchResult(kw, songs));
            } catch (final Exception e) {
                postSearchError(e);
            }
        });
    }

    private void onSearchResult(String kw, List<Song> songs) {
        busy = false;
        btnSearch.setEnabled(true);
        if (songs.isEmpty()) {
            tvStatus.setText(context.getString(R.string.search_failed) + "：" + kw);
            return;
        }
        tvStatus.setText(songs.size() + " 条结果");
        showSongs(songs);
    }

    private void postSearchError(final Exception e) {
        main.post(() -> {
            busy = false;
            btnSearch.setEnabled(true);
            tvStatus.setText(context.getString(R.string.search_failed) + "：" + e.getMessage());
        });
    }

    void showSongs(List<Song> songs) {
        songBox.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(context);
        for (int i = 0; i < songs.size(); i++) {
            final Song song = songs.get(i);
            View row = inf.inflate(R.layout.item_song, songBox, false);
            bindSongRow(row, song, i + 1);
            songBox.addView(row);
        }
    }

    private void bindSongRow(View row, final Song song, int rank) {
        ((TextView) row.findViewById(R.id.tvRank)).setText(String.valueOf(rank));
        ((TextView) row.findViewById(R.id.tvTitle)).setText(song.title);
        ((TextView) row.findViewById(R.id.tvArtist))
                .setText(song.artist.isEmpty() ? song.album : song.artist);
        ((TextView) row.findViewById(R.id.tvDuration)).setText(song.durationText());
        ((TextView) row.findViewById(R.id.tvSource))
                .setText(song.provider == null ? "" : song.provider.label());
        row.setOnClickListener(v -> {
            loadLyric(song);
            if (playCallback != null) {
                playCallback.onPlay(song);
            }
        });
    }

    void loadLyric(final Song song) {
        tvLyricTitle.setVisibility(View.VISIBLE);
        tvLyricTitle.setText(song.title + (song.artist.isEmpty() ? "" : " — " + song.artist));
        divider.setVisibility(View.VISIBLE);
        lyricBox.removeAllViews();
        addLyricView(context.getString(R.string.lyric_loading), color(COLOR_RES_MUTED));

        io.execute(() -> {
            try {
                final List<LyricLine> lines = Music.lyric(song.provider, song.id);
                main.post(() -> renderLyrics(lines));
            } catch (final Exception e) {
                postLyricError();
            }
        });
    }

    private void renderLyrics(List<LyricLine> lines) {
        lyricBox.removeAllViews();
        if (lines.isEmpty()) {
            addLyricView(context.getString(R.string.lyric_empty), color(COLOR_RES_MUTED));
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            addLyricView(lines.get(i).text, color(i % 2 == 0 ? COLOR_RES_FG : COLOR_RES_FG_ALT));
        }
    }

    private void postLyricError() {
        main.post(() -> {
            lyricBox.removeAllViews();
            addLyricView(context.getString(R.string.no_lyric), color(COLOR_RES_WARN));
        });
    }

    private void addLyricView(String text, int color) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(16f);
        lyricBox.addView(t);
    }

    /** 资源 id → ARGB：歌词区上色不再出现裸色值字面量。 */
    private int color(int colorRes) {
        return context.getResources().getColor(colorRes);
    }
}
