package com.lykeke.launcher.keepalive;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.HashMap;
import java.util.Map;

/**
 * 保活开关持久化（domain 层）。
 *
 * <p>只干一件事：读写「保活总开关」。所有写入都走 {@link StorageRepository}
 * （内部 {@code commit()} 同步写闪存），车机熄火瞬间断电也不会丢配置。
 *
 * <p>为什么默认开启：本应用是默认桌面，被系统回收后用户回到车机就是黑屏，
 * 代价最高，所以默认保活；用户可以显式关掉。
 *
 * <p>没有注入存储源时（单测 / 演示态）退化为纯内存，行为一致但不持久，
 * 任何路径都不会因为拿不到 SharedPreferences 而抛异常。
 */
public final class KeepAliveSettings {

    /** 落盘 key：保活总开关。 */
    public static final String KEY_ENABLED = "keepalive_enabled";

    /** 默认值：开启。 */
    public static final boolean DEFAULT_ENABLED = true;

    /** 存储源；为 null 时全部读写走 {@link #memory}。 */
    private final StorageRepository storage;

    /** 无存储源时的内存副本，保证读写不抛异常。 */
    private final Map<String, Boolean> memory = new HashMap<String, Boolean>();

    /**
     * @param storage 存储源；为 null 时退化为纯内存（不落盘，用于单测与演示态）
     */
    public KeepAliveSettings(StorageRepository storage) {
        this.storage = storage;
    }

    /** 保活总开关，从未设置过时返回 {@link #DEFAULT_ENABLED}。 */
    public boolean isEnabled() {
        if (storage == null) {
            Boolean value = memory.get(KEY_ENABLED);
            return value != null ? value : DEFAULT_ENABLED;
        }
        return storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 落盘保活总开关。
     *
     * @return true 表示写入成功；写失败时调用方不得改动内存态，避免闪存与内存不一致
     */
    public boolean setEnabled(boolean enabled) {
        if (storage == null) {
            memory.put(KEY_ENABLED, Boolean.valueOf(enabled));
            return true;
        }
        return storage.putBoolean(KEY_ENABLED, enabled);
    }
}
