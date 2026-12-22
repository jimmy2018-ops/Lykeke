package com.lykeke.launcher;

import android.os.Handler;
import android.widget.EditText;
import android.widget.TextView;

import com.lykeke.launcher.music.MusicSessionTracker;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

/**
 *
 * <p><b>为什么单独成类</b>：这段是「订阅通知监听 → 切主线程 → 刷状态行 → 带出歌名去搜歌词」
 * 一条独立的链路，自带一个回调对象、一个主线程切点、三个文案分支，跟页面的其余装配没有
 * 共享状态。抽出来之后 {@code MainActivity} 回到 500 行门槛以内，这段也能单独读。
 *
 * <p><b>行为一字未改</b>：回调仍然只在 {@link #attach()} 时注册一次、
 * {@link #detach()} 时精确注销；{@link PlayingListener.Callback#onPlaying} 仍然先
 * {@code main.post} 再动 UI（通知监听在服务的 binder 线程触发，直接改 UI 会抛
 * CalledFromWrongThreadException）。
 */
final class PlayingStatusBinder {

    /** 歌名带出来之后要触发的那次搜索；由宿主注入，本类不碰搜索逻辑。 */
    interface SearchTrigger {
        /** 用当前搜索框里的关键字搜一次。 */
        void search();
    }

    private final TextView tvStatus;
    private final EditText etKeyword;
    private final Handler main;
    private final SearchTrigger search;

    private final PlayingListener.Callback callback = new PlayingListener.Callback() {
        @Override
        public void onPlaying(final NowPlaying now) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    apply(now);
                }
            });
        }
    };

    /**
     * @param tvStatus  状态行
     * @param etKeyword 搜索框：识别到新歌时把歌名带进去
     * @param main      主线程 Handler
     * @param search    带完歌名后触发的搜索
     */
    PlayingStatusBinder(TextView tvStatus, EditText etKeyword, Handler main,
                        SearchTrigger search) {
        this.tvStatus = tvStatus;
        this.etKeyword = etKeyword;
        this.main = main;
        this.search = search;
    }

    /** 注册回调并立刻对一次当前状态（进页面时不该是空白）。 */
    void attach() {
        PlayingListener.addCallback(callback);
        refresh();
    }

    /** 精确注销：只摘自己那一个回调，不动别人。 */
    void detach() {
        PlayingListener.removeCallback(callback);
    }

    /**
     * 按当前通知监听状态重刷一次状态行；未开启时就如实说未开启。
     *
     * 让本应用不必是通知监听器也能读到播放会话，这时再说「请打开通知使用权」是假话，
     * 用户会去找一个用不上的开关。判据只问
     * {@link MusicSessionTracker#usesPlatformSignature()} 一处，本类不自己查权限。
     */
    void refresh() {
        if (!PlayingListener.enabled(tvStatus.getContext())
                && !MusicSessionTracker.usesPlatformSignature()) {
            tvStatus.setText(R.string.playing_disabled);
            return;
        }
        NowPlaying now = PlayingListener.current();
        tvStatus.setText(now.isValid()
                ? tvStatus.getContext().getString(R.string.playing_detected, now.toString())
                : tvStatus.getContext().getString(R.string.playing_listening));
    }

    /** 收到一次播放状态：无效只改文案，有效则带出歌名并触发搜索。 */
    private void apply(NowPlaying now) {
        if (!now.isValid()) {
            tvStatus.setText(R.string.playing_stopped);
            return;
        }
        tvStatus.setText(tvStatus.getContext().getString(R.string.playing_detected,
                now.toString()));
        etKeyword.setText(now.title == null ? "" : now.title);
        search.search();
    }
}
