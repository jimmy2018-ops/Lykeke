package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯五项功能。
 *
 * <p>每项功能与 {@link AmbientOperation} 组合，分别描述可用性。
 * 参见 ARCHITECTURE.md §2.24.3。
 */
public enum AmbientFeature {
    /** 分区颜色。 */
    COLOR,
    /** 分区亮度。 */
    BRIGHTNESS,
    /** 分区开关（注意：分区控制涵盖颜色/亮度/开关，不限于开关）。 */
    ZONE_POWER,
    /** 总开关。 */
    MASTER_POWER,
    /** 音乐同步（有效模式值未核实，待真车验证后才可暴露 WRITE 能力）。 */
    MUSIC_SYNC
}
