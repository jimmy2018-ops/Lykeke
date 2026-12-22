package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudPlaySource;
import com.lykeke.launcher.domain.AudioFocusPolicy;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.cloud.ExoPlayback;

/**
 * {@link MusicPageController} 抽出）。
 *
 * <p><b>为什么抽出来</b>：控制器守着 500 行纯代码门槛（{@code check_thresholds.py}），
 * 而「切成功 / 切失败 / 中途取消」这三段各带一层 {@code main.post} 的匿名类，
 * 合计五十多行，与「播放编排」不是同一件事。
 *
 * <p><b>本类只做四件事</b>：暂停播放器、释放播放器、占住音乐声道、通知界面。
 * 它<b>不认识界面</b>——通知全走 {@link MusicPageNotifier}；
 * 它也<b>不认识来源那一格</b>——来源的读写由宿主（控制器）用两个小口接进来。
 *
 * <p><b>为什么切成功才释放播放器</b>：收音机的声音由车机自己放，
 * 本工程的播放器若还在出声就是两路同时在响；而切失败时用户的歌必须接着播，
 * 所以失败路径只<b>暂停</b>（可逆），不释放（不可逆——释放之后要接着播就得知道播到哪了）。
 */
final class RadioSinkHost implements com.lykeke.launcher.music.RadioSourceSwitch.Host {

    private static final String TAG = "MusicPageController";

    /** 播放内核（暂停 / 释放 / 占焦点）。 */
    private final ExoPlayback playback;

    /** 页面回调的出海口。 */
    private final MusicPageNotifier notifier;

    /** 读当前来源（切成功前要拿它算焦点要不要重新要）。 */
    private final Source current;

    /** 写当前来源（切成功后改成收音机）。 */
    private final Sink sink;

    /**
     * 来源的读写口（宿主实现；本类不直接持有控制器）。
     */
    interface Source {
        /** 当前来源态。 */
        CloudPlaySource current();
    }

    /**
     * 来源的写口（宿主实现）。
     */
    interface Sink {
        /**
         * 切到某一档来源。
         *
         * @param source 新的来源态
         */
        void switchTo(CloudPlaySource source);
    }

    /**
     * @param playback 播放内核
     * @param notifier 页面回调出海口
     * @param current 读当前来源
     * @param sink    写当前来源
     */
    RadioSinkHost(ExoPlayback playback, MusicPageNotifier notifier, Source current, Sink sink) {
        this.playback = playback;
        this.notifier = notifier;
        this.current = current;
        this.sink = sink;
    }

    /**
     * 发起连接：把本工程播放器<b>暂停</b>而不是释放。
     *
     * <p><b>暂停是可逆的</b>：连不上就 {@code resume()}，用户听的那首歌接着播。
     * 释放之后再续播需要另一份「播到哪了」的状态，那正是本轮要避免的新债。
     *
     * @return 暂停之前它是不是在播——失败时要按这个值还原
     */
    @Override
    public boolean onConnecting() {
        boolean wasPlaying = playback.isPlaying();
        if (wasPlaying) {
            playback.pause();
        }
        notifier.connecting(true);
        return wasPlaying;
    }

    /** 切成功：放掉播放器、占住音乐声道、把来源改成收音机。 */
    @Override
    public void onSwitched(int level) {
        CloudPlaySource previous = current.current();
        playback.release();
        sink.switchTo(CloudPlaySource.RADIO);
        // 不申请就是「我们的收音机」与「别人的导航」抢同一条声道。
        if (AudioFocusPolicy.afterSwitch(previous, CloudPlaySource.RADIO)
                == AudioFocusPolicy.REACQUIRE) {
            playback.holdFocus();
        }
        notifier.connecting(false);
        notifier.track(null, false);
        notifier.sourceChanged(CloudPlaySource.RADIO);
        AppLog.w(TAG, "已切到收音机 等级=" + level);
    }

    /**
     * 连接失败：<b>来源一个字都不动</b>，把暂停的歌接着播。
     *
     * <p>这里绝不释放播放器——那是切成功之后才做的事。失败路径上播放器已经被释放的���，
     * 用户点一下收音机，歌没了、来源没换、提示还说「已留在当前来源」。
     */
    @Override
    public void onFailed(int result, boolean wasPlaying) {
        notifier.connecting(false);
        if (wasPlaying) {
            playback.resume();
        }
        AppLog.w(TAG, "切收音机失败，原来源保持不变");
        notifier.radioFailed(result);
    }

    /** 中途取消：只把暂停的歌接回去，不报失败。 */
    @Override
    public void onCancelled(boolean wasPlaying) {
        notifier.connecting(false);
        if (wasPlaying) {
            playback.resume();
        }
    }
}
