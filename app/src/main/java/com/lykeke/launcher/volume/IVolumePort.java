package com.lykeke.launcher.volume;

/**
 *
 * <p><b>为什么要有接口</b>：{@code android.media.AudioManager} 在 JVM 单测里只有桩实现，
 * 直接调它测不出「参数对不对」。把「读上限 / 读当前值 / 写当前值」抽成三个方法之后，
 * 音量面板的<b>全部</b>判定（分路、调量、静音记忆、方向键、焦点回归）都能用假实现逐格钉死，
 * {@code data/AudioVolumePort} 只负责把这三句翻译成 {@code AudioManager} 的一次调用。
 *
 * <p><b>为什么没有 {@code setStreamMute}</b>：{@code setStreamMute} 自 API 23 起已废弃，
 * 且部分车机 ROM 直接限制它；用「音量档位 = 0」表达静音是 API 1 起就稳定的口径，
 * 也与既有的底栏静音开关（{@code desktop/NavBarHost#toggleMute}）保持一致。
 */
public interface IVolumePort {

    /**
     * 这一路音量的最大档位。
     *
     * @param stream {@link VolumeStreams} 里的某一档
     * @return 最大档位；系统服务不可用时返回 0（调用方据此把这一路标成不可用）
     */
    int maxVolume(int stream);

    /**
     * 这一路音量的当前档位。
     *
     * @param stream 音频流
     * @return 当前档位；读不到返回 0
     */
    int currentVolume(int stream);

    /**
     * 写这一路音量。
     *
     * @param stream 音频流
     * @param level  目标档位（调用方已钳制到 0 ~ 最大值）
     * @param flags  {@code AudioManager.FLAG_*}；本工程一律传 0（不弹系统 UI、不震铃）
     * @return true 表示系统接受了这次写入
     */
    boolean setVolume(int stream, int level, int flags);
}
