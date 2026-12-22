package com.lykeke.launcher.volume;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * 静音前的音量记忆（domain 层，纯逻辑 + 注入落盘）。
 *
 * <p><b>要解决的问题</b>：静音键如果把当前档位直接写成 0，用户取消静音时就没有「上一档」
 * 可回——只能拍一个中档，而用户在高速上精心调的第 17 档就这么没了。本类把
 * 「静音前的档位」按音频流记住，取消静音时按它恢复。
 *
 * <p><b>为什么按键落盘（每路一个 key）</b>：车机熄火即断电。若只记在内存里，
 * 用户静音 → 下车 → 上车 → 取消静音，恢复出来的会是拍的默认中档。
 * 键名带前缀 {@value #KEY_PREFIX}，与工程里「空调吹风模式」「音量弹窗」等既有
 * 键值落盘口径一致（{@code StorageRepository} 的同步 commit，见 {@code storage/}）。
 *
 * <p><b>为什么上限变了就不恢复</b>：见 {@link VolumeStreams#restorable(int, int)}。
 * 越界值写回系统会被钳掉，用户看到的是「恢复后比原来小」，不如明确按中档起。
 *
 * <p><b>线程</b>：{@link StorageRepository} 自身 {@code synchronized}，本类不再加锁。
 */
public final class VolumeMemory {

    /** 落盘 key 前缀；完整 key 形如 {@code volume_before_mute_music}。 */
    public static final String KEY_PREFIX = "volume_before_mute_";

    private final StorageRepository storage;

    /**
     * @param storage 落盘；null 时退化为纯内存（演示态，熄火即丢）
     */
    public VolumeMemory(StorageRepository storage) {
        this.storage = storage;
    }

    /**
     * 记下「静音前的档位」。
     *
     * @param stream 音频流
     * @param level  静音前档位；≤0 视为「没有可记的」，直接忽略
     *             （静音状态下再按一次静音不该把记忆改写成 0）
     */
    public void remember(int stream, int level) {
        if (level <= 0) {
            return;
        }
        if (storage != null) {
            storage.putInt(keyOf(stream), level);
        }
    }

    /**
     * 取「上一次静音前的档位」。
     *
     * @param stream 音频流
     * @param max    当前最大档位
     * @return 可恢复的档位；没记过 / 记的值越界时返回 -1（调用方据此拍默认值）
     */
    public int recall(int stream, int max) {
        if (storage == null) {
            return -1;
        }
        int remembered = storage.getInt(keyOf(stream), -1);
        return VolumeStreams.restorable(remembered, max) ? remembered : -1;
    }

    /** 清掉某一路的记忆（该路被识别成「本来就没声音」时调）。 */
    public void forget(int stream) {
        if (storage != null) {
            storage.remove(keyOf(stream));
        }
    }

    /** 音频流 → 落盘 key；键名的唯一换算点。 */
    static String keyOf(int stream) {
        return KEY_PREFIX + VolumeStreams.tagOf(stream);
    }
}
