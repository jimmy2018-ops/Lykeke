package com.lykeke.launcher.cluster;

import android.content.Context;

import com.lykeke.launcher.music.DesktopLyricController;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

/**
 * 仪表盘歌词来源（domain 层胶水）。
 *
 * <p>只干一件事：跟随系统报来的曲目，把「当前该显示哪一句、擦到哪了」交给监听方。
 * 取词与计时全部复用桌面的 {@link DesktopLyricController}（三级取词顺序、真实进度优先、
 * 暂停冻结都在那边），这里不重复实现任何一条规则。
 *
 * <p><b>为什么单独一个类</b>：{@link ClusterLyricOverlay} 管窗口生命周期，
 * 本类管歌词生命周期，两者互不掺和；副屏没点亮时歌词也不必开始跟。
 *
 * <p><b>老车机</b>：只在 {@link #start()} 到 {@link #stop()} 之间注册播放回调并持有取词线程，
 * 停止后不留静态引用，也不留空转的定时器。
 */
public final class ClusterLyricSource {

    /** 歌词回调，全部在主线程。 */
    public interface Listener {
        /**
         * 当前歌词行。
         *
         * @param text     当前行文本；没有歌词时为空串
         * @param progress 本行擦除进度 0~1
         * @param hasLyric 是否取到了歌词
         */
        void onLine(String text, float progress, boolean hasLyric);
    }

    /** 未知曲目 / 歌手时的占位文案，与桌面磁贴一致。 */
    private static final String UNKNOWN_TITLE = "未知曲目";
    private static final String UNKNOWN_ARTIST = "未知歌手";

    private final DesktopLyricController controller;
    private final PlayingListener.Callback playingCallback;
    private Listener listener;
    private boolean started;

    public ClusterLyricSource(Context context) {
        this.controller = new DesktopLyricController(context);
        this.playingCallback = new PlayingListener.Callback() {
            @Override
            public void onPlaying(NowPlaying now) {
                follow(now);
            }
        };
        this.controller.setListener(new DesktopLyricController.Listener() {
            @Override
            public void onLyricLine(String text, float progress, boolean hasLyric) {
                Listener target = listener;
                if (target != null) {
                    target.onLine(hasLyric ? text : "", hasLyric ? progress : 0f, hasLyric);
                }
            }
        });
    }

    /** 注册回调；传 null 等价于停止上报。 */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 开始跟随当前曲目。重复调用无副作用。 */
    public void start() {
        if (started) {
            return;
        }
        started = true;
        PlayingListener.addCallback(playingCallback);
        follow(PlayingListener.current());
    }

    /** 停止跟随并释放取词线程。可重复调用。 */
    public void stop() {
        if (!started) {
            return;
        }
        started = false;
        PlayingListener.removeCallback(playingCallback);
        controller.clear();
        controller.close();
    }

    /** 切到当前曲目；没有有效曲目就清空歌词，不编造内容。 */
    private void follow(NowPlaying now) {
        if (!started) {
            return;
        }
        if (now == null || !now.isValid()) {
            controller.clear();
            Listener target = listener;
            if (target != null) {
                target.onLine("", 0f, false);
            }
            return;
        }
        String title = emptyTo(now.title, UNKNOWN_TITLE);
        String artist = emptyTo(now.artist, UNKNOWN_ARTIST);
        boolean playing = now.playing != null && now.playing.booleanValue();
        controller.track(title, artist, playing);
    }

    private static String emptyTo(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }
}
