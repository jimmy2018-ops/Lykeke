package com.lykeke.launcher.pet;

import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

/**
 * 桌宠的输入事实来源（UI 表现层与宿主之间的唯一接缝）。
 *
 * <p><b>它解决什么</b>：{@link PetView.Host} 要回答三件事——有没有在播、多久没操作、
 * 有没有事件。这三件事的取法各不相同：播放态要问 {@link PlayingListener#current()}
 * （框架实例化的通知监听，静态桥，见 {@code 项目约定.md} §4 的豁免），空闲时长要记一个
 * 时间戳。<b>全部收口在这一个类里</b>，宿主服务就只剩「new 一次、喂给 PetView」两句话，
 * 也不会在服务里再写第二套判定。
 *
 * <p><b>为什么空闲计时不用定时器</b>：{@link #idleMs()} 是「现在 − 上次操作时间戳」的减法，
 * 读的时候才算。车机内存小，多一个轮询线程就多一份常驻开销；而这条信息本来就只在
 * 「要画下一帧」的那一刻被问一次。
 *
 * <p><b>时钟可注入</b>：{@link Clock} 抽出来只为一件事——单测能把时间推着走，
 * 断言「久不操作 → 休眠」「刚操作过 → 唤醒」。生产实现是 {@link #SYSTEM}。
 *
 * <p><b>行驶态为什么不在这里编</b>：本工程<b>没有任何车速信号源</b>
 * （{@code data/EcarxMileageSignalSource} 明确不取车速，{@code domain/VehicleSignalSources}
 * 里也没有车速）。唯一的档位事实来自 {@code camera360/CarSignalReceiver} 的广播，
 * 而那是 data 层的实现细节，UI 侧拿不到、也不该反过来依赖它。所以
 * {@link #isDriving()} 恒返回 false——<b>本工程不做行驶降级，如实登记，
 * 不硬编一个假判断</b>。详见 {@code docs/桌宠设计说明.md} §4。
 */
public final class PetInputs implements PetView.Host {

    /** 时刻来源（可注入，便于单测推进时间）。 */
    public interface Clock {

        /** 当前时刻（毫秒）。只需要单调不减，不要求是墙上时间。 */
        long nowMs();
    }

    /** 生产时钟：{@code SystemClock.uptimeMillis} 等价语义（进程启动起算）。 */
    public static final Clock SYSTEM = new Clock() {
        @Override
        public long nowMs() {
            return android.os.SystemClock.uptimeMillis();
        }
    };

    /** 一条提醒事件的有效期：只决定「这条事件还算不算数」，四态判定归状态机。 */
    static final long EVENT_FLASH_MS = 1_500L;

    private final Clock clock;
    private final long sleepAfterMs;

    /** 上次用户操作时刻。 */
    private long lastUserActionMs;

    /** 最近一次标记事件的时刻；{@code Long.MIN_VALUE} 表示从没标记过。 */
    private long eventAtMs = Long.MIN_VALUE;

    /** 播放态快照：由宿主在播放回调里推，避免每帧都问一次静态桥。 */
    private boolean playing;

    /**
     * @param clock        时刻来源
     * @param sleepAfterMs 多久无操作算休眠，见 {@link PetStateMachine#SLEEP_AFTER_MS}
     */
    public PetInputs(Clock clock, long sleepAfterMs) {
        this.clock = clock == null ? SYSTEM : clock;
        this.sleepAfterMs = sleepAfterMs;
        this.lastUserActionMs = this.clock.nowMs();
    }

    /**
     * 用户刚操作了一下（触摸 / 方向键 / 弹菜单）。
     */
    public void markUserAction() {
        lastUserActionMs = clock.nowMs();
    }

    /** 标记一次要提醒的事件（连接中 / 新通知）。 */
    public void markEvent() {
        eventAtMs = clock.nowMs();
    }

    /**
     * 推一次播放态快照（宿主在 {@link PlayingListener.Callback} 里调）。
     *
     * @param nowPlaying 当前播放信息；null 或无效按「没在播」处理
     */
    public void onPlayingChanged(NowPlaying nowPlaying) {
        this.playing = nowPlaying != null && nowPlaying.isValid()
                && Boolean.TRUE.equals(nowPlaying.playing);
    }

    @Override
    public boolean isPlaying() {
        return playing;
    }

    @Override
    public long idleMs() {
        // 读的时候才算：不落盘、不起定时器
        return Math.max(0L, clock.nowMs() - lastUserActionMs);
    }

    @Override
    public boolean hasEvent() {
        if (eventAtMs == Long.MIN_VALUE) {
            return false;
        }
        return clock.nowMs() - eventAtMs < EVENT_FLASH_MS;
    }

    /**
     * 是否确证在行驶档。
     *
     * <p><b>恒为 false，且这是如实的</b>：本工程没有车速信号源，档位广播在 data 层、
     * UI 侧取不到也不该取。与其编一个猜出来的行驶判断去误伤用户，不如不做。
     * 派单对这条的要求原话是「判断不了就如实说做不到」。
     */
    @Override
    public boolean isDriving() {
        return false;
    }

    /** 空闲休眠门槛（毫秒），供单测与宿主对齐。 */
    long sleepAfterMs() {
        return sleepAfterMs;
    }
}
