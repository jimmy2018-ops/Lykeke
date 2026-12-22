package com.lykeke.launcher.wallpaper;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 * 夜间壁纸变暗设置（domain 层）：遮罩开关 + 不透明度落盘。
 *
 * <p>只管两个数值与落盘口径，不碰 View、不判日夜、不认 SDK 版本——
 * 什么时候压暗由 UI 层按当前壁纸态与日夜档决定，本类只回答「开没开」与「压多暗」。
 *
 * <p>老车机防护：每次修改立即 {@code commit()} 同步落盘（走数据层
 * {@link ISettingsStore}），熄火瞬间断电也不丢用户的选择。
 */
public class WallpaperDimSettings {

    /** 落盘 key：遮罩开关。 */
    static final String KEY_ENABLED = "wallpaper_dim_enabled";

    /** 落盘 key：不透明度百分比。 */
    static final String KEY_ALPHA_PERCENT = "wallpaper_dim_alpha";

    /** 下限：再低就看不出来在压暗。 */
    public static final int MIN_PERCENT = 20;

    /** 上限：再高车机屏在弱光下细节全丢。 */
    public static final int MAX_PERCENT = 60;

    /** 出厂值：真机夜间目视再调（架构文档 §8 U1）。 */
    public static final int DEFAULT_PERCENT = 40;

    private final ISettingsStore storage;

    public WallpaperDimSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 遮罩是否启用；全新安装默认开启，用户不必先找开关。 */
    public boolean isEnabled() {
        return storage == null || storage.getBoolean(KEY_ENABLED, true);
    }

    /** 开关落盘。 */
    public void setEnabled(boolean enabled) {
        if (storage != null) {
            storage.putBoolean(KEY_ENABLED, enabled);
        }
    }

    /** 不透明度百分比，读回时同样钳制，防止脏配置把画面压成纯黑。 */
    public int alphaPercent() {
        int saved = storage == null ? DEFAULT_PERCENT : storage.getInt(KEY_ALPHA_PERCENT, DEFAULT_PERCENT);
        return clamp(saved);
    }

    /** 设置不透明度百分比（越界钳制到 {@link #MIN_PERCENT}~{@link #MAX_PERCENT}）并立即落盘。 */
    public void setAlphaPercent(int percent) {
        if (storage != null) {
            storage.putInt(KEY_ALPHA_PERCENT, clamp(percent));
        }
    }

    /** 给遮罩 View 用的 0~1 不透明度。 */
    public float alphaFraction() {
        return alphaPercent() / 100f;
    }

    /**
     * 该不该压暗，判定只写这一处。
     *
     * <p>三条件缺一不压：遮罩开着、本块壁纸底座是 active（另一块没在播）、当前是夜间、
     * 当前壁纸是视频。静态壁纸自带夜间图、动态壁纸配色已跟日夜档走，都不该再压一层。
     *
     * @param active      本块壁纸底座是否处于激活态
     * @param nightMode   当前是否夜间
     * @param videoActive 当前壁纸是否为视频态
     */
    public boolean shouldDim(boolean active, boolean nightMode, boolean videoActive) {
        return isEnabled() && active && nightMode && videoActive;
    }

    /** 唯一钳制点：落盘前与读回后都走这里。 */
    static int clamp(int percent) {
        if (percent < MIN_PERCENT) {
            return MIN_PERCENT;
        }
        return percent > MAX_PERCENT ? MAX_PERCENT : percent;
    }
}
