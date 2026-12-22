package com.lykeke.launcher.desktop;

import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudPlaySource;
import com.lykeke.launcher.music.LocalSong;
import com.lykeke.launcher.music.MusicPageController;
import com.lykeke.launcher.music.MusicSourceHost;

import java.util.List;

/**
 *
 * <p><b>为什么桌面需要一个「一直在」的音乐编排对象</b>：桌面音乐卡片要能切源，而切源必须
 * 真的影响播放——「切到本地」这一档得有对象替它起播。全屏页那个
 * {@link MusicPageController} 是「打开页才建、关页即销毁」的生命周期，卡片拿不到它，
 * 于是卡片只能切 UI。本类就是那个常驻的一份。
 *
 * <p><b>全桌只有一份控制器</b>：本类持有的控制器同时交给全屏页复用
 * （{@code LauncherPages} 把 {@link #controller()} 传给 {@link com.lykeke.launcher.music.MusicPageView}），
 * 全屏页打开时<b>不再自己建第二个</b>。两个控制器意味着两个播放器，
 * 卡片切了本地而起播的是另一个实例——那正是「界面变了、声音没变」的典型成因。
 *
 * <p><b>为什么必须先挂一个空监听</b>：{@link MusicPageController#setListener} 除了收回调，
 * 还是「启动」的唯一入口（首次设置非空监听时才起进度节拍并开始扫盘）。桌面若不挂，
 * 卡片切到本地时曲库是空的、{@code playAt} 直接返回，看起来就是「切了却没反应」。
 * 本类的监听只是让控制器保持启动态，不往任何视图写字。
 *
 * <p><b>分层</b>：本类是 UI 侧的装配对象，只把桌面上的「卡片要切源」翻译成领域层调用，
 * 不碰 {@code storage}、不碰 {@code SharedPreferences}、不判系统版本。
 */
public class DesktopMusicHost implements MusicSourceHost {

    /** 宿主上下文：只在这个类内部用，取的是应用上下文（控制器自己也会再取一次）。 */
    private final android.content.Context context;
    /** 桌面常驻的唯一控制器；{@link #release()} 之后为 null。 */
    private MusicPageController controller;

    /**
     * @param context 任意 Context；内部只留应用上下文，不持有 Activity
     */
    public DesktopMusicHost(android.content.Context context) {
        android.content.Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
    }

    /**
     * 惰性取控制器（首次用到才建，冷启动路径上不建播放内核）。
     *
     * @return 控制器；Context 为空或已 {@link #release()} 时返回 null
     */
    public MusicPageController controller() {
        if (controller == null && context != null) {
            controller = new MusicPageController(context);
            controller.setListener(IDLE_LISTENER);
        }
        return controller;
    }

    /**
     * 卡片用的切源出口。
     *
     * <p><b>返回本类自己，不是控制器</b>：控制器是惰性建的，装配期就把它挖出来
     * 等于在冷启动路径上建一份播放内核（门槛 1500 ms）。本类已实现
     * {@link MusicSourceHost}，每次调用时才去找控制器——用户真点了一下切源才付这份开销。
     *
     * @return 切源出口，永不为 null（控制器不可用时各方法按 {@link #controller()} 的 null 收口）
     */
    public MusicSourceHost sourceHost() {
        return this;
    }

    /** 释放控制器（页面销毁时调）；可重复调用。 */
    public void release() {
        MusicPageController current = controller;
        controller = null;
        if (current != null) {
            current.close();
        }
    }

    // ---------------- MusicSourceHost ----------------

    /**
     * 当前来源态；控制器还没建时按本地算（与用户的第一个来源一致）。
     *
     * <p>这里<b>不</b>建控制器：卡片装配时会问一次当前来源来刷片上文字，
     * 为了一句文字就把播放内核拉起来是本末倒置。
     */
    @Override
    public CloudPlaySource source() {
        MusicPageController current = controller;
        return current == null ? CloudPlaySource.LOCAL : current.source();
    }

    @Override
    public void useLocalSource() {
        MusicPageController current = controller();
        if (current != null) {
            current.useLocalSource();
        }
    }

    @Override
    public int useCloudSource() {
        MusicPageController current = controller();
        return current == null
                ? MusicPageController.CLOUD_NOT_CONFIGURED : current.useCloudSource();
    }

    /**
     * 绝不为了让界面亮一下而去建一份播放内核。
     */
    @Override
    public int useRadioSource() {
        MusicPageController current = controller();
        return current == null ? RADIO_UNSUPPORTED : current.useRadioSource();
    }

    /**
     * 桌面常驻监听：只让控制器保持启动态，收到的回调一律丢弃。
     *
     * <p>刻意<b>不</b>做任何界面同步——桌面卡片与全屏页各有自己的渲染路径，
     * 在这里再刷一遍等于第三份真相。它存在的唯一理由是「没有监听者控制器不启动」。
     *
     * <p>类型是 {@code MusicPageController.Listener} 而不是父接口
     * {@link MusicPageListener}：{@code setListener} 收的是子接口（早期为绕开
     * 文件行数把接口体搬去了 {@code MusicPageListener}，签名并未跟着放宽）。
     */
    private static final MusicPageController.Listener IDLE_LISTENER =
            new MusicPageController.Listener() {
        @Override
        public void onSongs(List<LocalSong> songs) {
        }

        @Override
        public void onTrack(LocalSong song, boolean playing) {
        }

        @Override
        public void onLyric(List<com.lykeke.launcher.music.LyricLine> lines) {
        }

        @Override
        public void onProgress(int positionMs, int durationMs) {
        }

        @Override
        public void onPlayFailed(LocalSong song) {
        }

        @Override
        public void onSeekRejected() {
        }

        @Override
        public void onSourceChanged(CloudPlaySource source) {
        }

        @Override
        public void onCloudEntries(String dir, List<CloudEntry> entries, boolean loading,
                                   String message) {
        }

        @Override
        public void onRadioConnecting(boolean connecting) {
        }

        @Override
        public void onRadioFailed(int result) {
        }
    };
}
