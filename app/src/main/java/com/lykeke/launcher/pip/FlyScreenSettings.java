package com.lykeke.launcher.pip;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 * 飞屏（副屏 Presentation）的落盘配置（业务领域层，零 android import）。
 *
 * <p><b>两个键</b>：
 * <ul>
 *   <li>{@link #KEY_ENABLED}：用户是否要在副屏上显示导航信息（默认关）。</li>
 *   <li>{@link #KEY_DISPLAY_ID}：上次连上的副屏 Display ID，用于跨进程恢复（-1 表示无记录）。</li>
 * </ul>
 *
 * <p><b>默认关</b>：这是会向副屏投内容的新功能，用户没开过就不该自己出现——
 * 与悬浮 Dock（同一套逻辑）一致。
 */
public final class FlyScreenSettings {

    /** 落盘键：用户是否开启飞屏（副屏导航显示）。 */
    public static final String KEY_ENABLED = "fly_screen_enabled";

    /** 落盘键：上次连接的副屏 Display ID；-1 表示无记录。 */
    public static final String KEY_DISPLAY_ID = "fly_screen_display_id";

    /** 出厂值：默认关。 */
    public static final boolean DEFAULT_ENABLED = false;

    /** 无副屏记录时的 ID 占位符。 */
    public static final int NO_DISPLAY = -1;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；为 null 时退化为纯内存默认值（单测 / 无 Context 场景）
     */
    public FlyScreenSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 用户是否开启了飞屏。 */
    public boolean isEnabled() {
        return storage == null ? DEFAULT_ENABLED
                : storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下用户的选择并同步落盘。
     *
     * @param enabled true 表示要在副屏上显示导航信息
     */
    public void setEnabled(boolean enabled) {
        if (storage != null) {
            storage.putBoolean(KEY_ENABLED, enabled);
        }
    }

    /** 上次连接的副屏 Display ID，无记录时返回 {@link #NO_DISPLAY}。 */
    public int displayId() {
        return storage == null ? NO_DISPLAY
                : storage.getInt(KEY_DISPLAY_ID, NO_DISPLAY);
    }

    /**
     * 记下副屏 ID 供跨进程恢复。
     *
     * @param id 副屏 Display ID，或 {@link #NO_DISPLAY} 表示清除记录
     */
    public void setDisplayId(int id) {
        if (storage != null) {
            storage.putInt(KEY_DISPLAY_ID, id);
        }
    }
}
