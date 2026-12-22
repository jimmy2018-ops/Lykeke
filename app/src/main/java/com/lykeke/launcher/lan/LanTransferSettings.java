package com.lykeke.launcher.lan;

import android.content.Context;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * 局域网传输设置（domain 层）：开关 + 端口。
 *
 * <p>车机熄火即断电，所以每次改动都走 {@link StorageRepository} 的同步
 * {@code commit()} 落盘——不能等 onPause，闪存写完才算数。
 *
 * <p>默认关闭：局域网服务器会占端口、持续耗电，必须用户手动开。
 * 默认端口 18080 与封面服务 18700 错开，互不干扰。
 */
public final class LanTransferSettings {

    /** 默认端口；与封面服务 18700、常见 Web 端口错开。 */
    public static final int DEFAULT_PORT = 18080;

    /** 端口下限：1024 以下需要 root，老车机上不可用。 */
    public static final int MIN_PORT = 1024;

    /** 端口上限。 */
    public static final int MAX_PORT = 65535;

    private static final String KEY_ENABLED = "lan_transfer_enabled";
    private static final String KEY_PORT = "lan_transfer_port";

    private static volatile LanTransferSettings instance;

    private final StorageRepository repo;

    /** 便于单测注入内存存储。 */
    public LanTransferSettings(StorageRepository repo) {
        this.repo = repo;
    }

    /** 进程内单例。 */
    public static LanTransferSettings getInstance(Context context) {
        if (instance == null) {
            synchronized (LanTransferSettings.class) {
                if (instance == null) {
                    instance = new LanTransferSettings(StorageRepository.getInstance(context));
                }
            }
        }
        return instance;
    }

    /** 是否已开启；默认关闭。 */
    public boolean isEnabled() {
        return repo.getBoolean(KEY_ENABLED, false);
    }

    /** 写入开关状态并同步落盘。 */
    public boolean setEnabled(boolean enabled) {
        return repo.putBoolean(KEY_ENABLED, enabled);
    }

    /** 监听端口；越界或未设置时回落默认值。 */
    public int getPort() {
        return clampPort(repo.getInt(KEY_PORT, DEFAULT_PORT));
    }

    /** 写入端口并同步落盘。 */
    public boolean setPort(int port) {
        return repo.putInt(KEY_PORT, clampPort(port));
    }

    /** 端口钳制到 [1024, 65535]。 */
    public static int clampPort(int port) {
        if (port < MIN_PORT) {
            return MIN_PORT;
        }
        if (port > MAX_PORT) {
            return MAX_PORT;
        }
        return port;
    }
}
