package com.lykeke.launcher.volume;

import android.content.Context;
import android.media.AudioManager;

import com.lykeke.launcher.log.AppLog;

/**
 * 音量出口的真实现（data 层）：把 {@link IVolumePort} 的三句话翻译成 {@code AudioManager} 调用。
 *
 * <p><b>只用公开 API</b>：{@code getStreamMaxVolume} / {@code getStreamVolume} /
 * {@code setStreamVolume} 三个方法从 API 1 起就在，任何车机 ROM 都认。
 * 刻意<b>不碰</b> {@code setStreamMute}（API 23 起废弃，部分车机 ROM 直接限制）、
 * 不碰 {@code isStreamMute}（API 23 新增，本工程下限 API 19）、也不碰任何
 * SystemUI / 厂商音量服务——那些是 C 类私有能力，做了也没法保证各车机通用。
 *
 * <p><b>为什么把异常吞成人话</b>：部分车机 ROM 对某些音频流的写入直接抛
 * {@code SecurityException} / {@code IllegalArgumentException}。音频面板不该因此崩，
 * 也不该静默——返回 false 让界面把这一路标成「本机不支持」。
 *
 * <p><b>日志脱敏</b>：只写音频流代号与是否成功，不写任何设备标识。
 */
public final class AudioVolumePort implements IVolumePort {

    private static final String TAG = "VolumePort";

    /** {@code AudioManager}；系统服务缺失时为 null（整块面板置灰，不崩）。 */
    private final AudioManager audio;

    /**
     * @param context 任意 Context；内部只留 application context
     */
    public AudioVolumePort(Context context) {
        this.audio = context == null ? null
                : (AudioManager) context.getApplicationContext()
                        .getSystemService(Context.AUDIO_SERVICE);
    }

    /**
     * 便于单测注入：直接给一个 {@code AudioManager}（生产侧不传）。
     *
     * @param audio 系统音量服务；null 时全部读写退化
     */
    AudioVolumePort(AudioManager audio) {
        this.audio = audio;
    }

    @Override
    public int maxVolume(int stream) {
        if (audio == null) {
            return 0;
        }
        try {
            return mathMax(audio.getStreamMaxVolume(stream));
        } catch (RuntimeException e) {
            AppLog.w(TAG, "读最大音量失败 流=" + VolumeStreams.tagOf(stream));
            return 0;
        }
    }

    @Override
    public int currentVolume(int stream) {
        if (audio == null) {
            return 0;
        }
        try {
            return mathMax(audio.getStreamVolume(stream));
        } catch (RuntimeException e) {
            AppLog.w(TAG, "读当前音量失败 流=" + VolumeStreams.tagOf(stream));
            return 0;
        }
    }

    /**
     * 写一路音量。
     *
     * <p>{@code flags} 一律用调用方给的 0：带 {@code FLAG_SHOW_UI} 会让系统再弹一层音量条，
     * 与本面板叠成两个；带 {@code FLAG_PLAY_SOUND} 会在调量时响一下，车机上很吵。
     */
    @Override
    public boolean setVolume(int stream, int level, int flags) {
        if (audio == null) {
            return false;
        }
        try {
            audio.setStreamVolume(stream, mathMax(level), flags);
            return true;
        } catch (RuntimeException e) {
            // 部分 ROM 限制某几路音频的写入：只记一行，界面据 false 置灰
            AppLog.w(TAG, "写音量失败 流=" + VolumeStreams.tagOf(stream)
                    + " 原因=" + e.getClass().getSimpleName());
            return false;
        }
    }

    /** 把负数读数折成 0：个别 ROM 在流不存在时返回 -1，直接当档位会画出一条负长度的滑条。 */
    private static int mathMax(int value) {
        return value < 0 ? 0 : value;
    }
}
