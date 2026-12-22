package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * 车主不点「高级：自定义颜色」，就永远见不到一个可能读不清的界面。
 *
 * <p><b>三个键</b>：
 * <ul>
 *   <li>{@link #KEY_ENABLED}——总开关，出厂 false；</li>
 *   <li>{@link #KEY_COLOR}——用户挑的那支强调色（ARGB），出厂 0 表示「没挑过」；</li>
 *   <li>{@link #KEY_ORIGINAL}——打开取色器<b>之前</b>那一支色（「改回去」的落点）。</li>
 * </ul>
 * 第三个键单独存的理由：用户可能连续试了三支才想反悔，「改回去」要回到的是<b>他进来之前</b>
 * 那一支，不是上一支。只有一处记账，界面不做猜测。
 *
 * <p><b>写一律同步落盘</b>：底层是 {@code commit()}，车机熄火即断电，不攒。
 *
 * <p>零 Android import，可在 JVM 单测里用内存实现直验。
 */
public final class ColorPickerSettings {

    /** 落盘键：自定义颜色总开关。 */
    public static final String KEY_ENABLED = "advanced_color_enabled";

    /** 落盘键：用户挑的强调色（ARGB；0 = 没挑过）。 */
    public static final String KEY_COLOR = "advanced_color_value";

    /** 落盘键：进取色器之前那一支色（「改回去」的落点）。 */
    public static final String KEY_ORIGINAL = "advanced_color_original";

    /** 出厂档：<b>关</b>。派单硬要求，别改。 */
    public static final boolean DEFAULT_ENABLED = false;

    /** 「没挑过」的哨兵值。 */
    public static final int NO_COLOR = 0;

    private final ISettingsStore storage;

    /**
     * @param storage 落盘出口；null 时读返回出厂默认、写静默失败（单测 / 无 Context 场景）
     */
    public ColorPickerSettings(ISettingsStore storage) {
        this.storage = storage;
    }

    /** 自定义颜色是否开着。出厂 false。 */
    public boolean isEnabled() {
        return storage != null && storage.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    /**
     * 记下开关并同步落盘。
     *
     * @param enabled true 表示启用自定义颜色
     * @return 是否写入成功
     */
    public boolean setEnabled(boolean enabled) {
        return storage != null && storage.putBoolean(KEY_ENABLED, enabled);
    }

    /**
     * 用户挑的那支色。
     *
     * @return ARGB；没挑过返回 {@link #NO_COLOR}
     */
    public int color() {
        return storage == null ? NO_COLOR : storage.getInt(KEY_COLOR, NO_COLOR);
    }

    /**
     * 记下用户挑的色。
     *
     * @param argb ARGB；传 {@link #NO_COLOR} 表示清掉
     * @return 是否写入成功
     */
    public boolean setColor(int argb) {
        return storage != null && storage.putInt(KEY_COLOR, argb);
    }

    /**
     * 打开取色器之前那一支色（「改回去」的落点）。
     *
     * @return ARGB；没记过返回 {@link #NO_COLOR}
     */
    public int original() {
        return storage == null ? NO_COLOR : storage.getInt(KEY_ORIGINAL, NO_COLOR);
    }

    /**
     * 记下「改回去」的落点。
     *
     * @param argb 原色
     * @return 是否写入成功
     */
    public boolean setOriginal(int argb) {
        return storage != null && storage.putInt(KEY_ORIGINAL, argb);
    }

    /**
     * 「改回去」时该还回去的那一支色。
     *
     * <p>三条优先序，判据全部在 {@link ColorPickerGuard#restoreOf(int, int)} 一处：
     * 记过的原色 → 用户挑过的色 → 调用方给的兜底（当前主题强调色）。
     *
     * @param fallback 兜底色（当前主题的强调色）
     * @return 要还回去的颜色，永不为 {@link #NO_COLOR}
     */
    public int colorToRestore(int fallback) {
        int original = original();
        if (original != NO_COLOR) {
            return original;
        }
        return ColorPickerGuard.restoreOf(color(), fallback);
    }
}
