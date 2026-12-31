package com.lykeke.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.desktop.DesktopMusicHost;
import com.lykeke.launcher.music.KeyValueStore;
import com.lykeke.launcher.music.LocalSong;
import com.lykeke.launcher.music.MusicPageController;
import com.lykeke.launcher.music.SharedPrefsKeyValueStore;
import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.source.ThirdPartyMusicSource;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 第三方音源起播器：IO 线程解析地址，主线程交给常驻播放内核 {@code playRemote}。
 *
 * <p><b>进程内只此一份</b>：与「全桌只有一个音乐控制器」的口径一致，避免两个 Activity
 * 各建一个播放器同时出声。只持 ApplicationContext，关搜索页不会把正在放的歌掐断。
 *
 * <p><b>提示策略</b>：开始解析时提示一次；解析不到流或播放器拒收时给出人话，绝不静默。
 */
final class ThirdPartyPlayRunner implements MusicSearchHelper.PlayCallback {

    private static ThirdPartyPlayRunner instance;

    private final Context app;
    private final DesktopMusicHost musicHost;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    static synchronized MusicSearchHelper.PlayCallback shared(Context context) {
        if (instance == null) {
            Context app = context.getApplicationContext();
            instance = new ThirdPartyPlayRunner(app != null ? app : context);
        }
        return instance;
    }

    private ThirdPartyPlayRunner(Context app) {
        this.app = app;
        this.musicHost = new DesktopMusicHost(app);
    }

    @Override
    public void onPlay(Song song) {
        if (song == null) {
            return;
        }
        Toast.makeText(app, R.string.music_third_party_resolving, Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            ExoPlayback.Source source = null;
            try {
                KeyValueStore store = new SharedPrefsKeyValueStore(
                        StorageRepository.getInstance(app));
                source = ThirdPartyMusicSource.resolveStream(store, song, null);
            } catch (Exception ignored) {
                // 网络/解析异常统一落到下方「取不到流」提示
            }
            final ExoPlayback.Source resolved = source;
            main.post(() -> start(song, resolved));
        });
    }

    private void start(Song song, ExoPlayback.Source source) {
        if (source == null) {
            toastNoStream();
            return;
        }
        MusicPageController controller = musicHost.controller();
        LocalSong row = new LocalSong(0L, song.title, song.artist, song.album,
                song.durationSec * 1000L, "thirdparty://" + song.id, 0L);
        if (controller == null || !controller.playRemote(source, row)) {
            toastNoStream();
        }
    }

    private void toastNoStream() {
        Toast.makeText(app, R.string.music_third_party_no_stream, Toast.LENGTH_SHORT).show();
    }
}
