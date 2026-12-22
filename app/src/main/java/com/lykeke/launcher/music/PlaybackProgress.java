package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.ExoPlayback;

/**
 * 播放进度与 seek 的取值出口（业务领域层）。
 *
 * <p><b>为什么单独一个类</b>：进度与 seek 的取值规则如果写在控制器里，
 * 「拿不到真实值就给 0」这条降级规则会被抄成两份（一份给进度、一份给 seek）——
 *
 * 剩下的两种来源都由本工程自己的播放内核出声，蓝牙那条路再也走不到。
 * 删掉分支后本类的取值口径反而更强：<b>进度只有一个真值来源，就是播放内核</b>。
 * 系统媒体会话报来的位置与时长仍由 {@link NowPlaying} 维护，但它们服务的是
 * 桌面歌词时钟（{@link LyricClock}）与 Dock 媒体格，不是本页进度条。
 *
 * <p>本类<b>无状态</b>：只依赖注入的播放内核。
 */
final class PlaybackProgress {

    private final ExoPlayback playback;

    PlaybackProgress(ExoPlayback playback) {
        this.playback = playback;
    }

    /**
     * 取当前进度。
     *
     * <p><b>没有真实值一律给 0</b>：界面据此隐藏进度条，绝不显示一条永远停在 0 的假进度
     *
     * @return 二元组 {@code [positionMs, durationMs]}；时长 0 表示未知
     */
    int[] sample() {
        return new int[]{playback.positionMs(), playback.durationMs()};
    }

    /**
     * 跳到指定位置。
     *
     * @param positionMs 目标毫秒
     * @return true 表示已交给播放内核
     */
    boolean seekTo(int positionMs) {
        return playback.seekTo(positionMs);
    }
}
