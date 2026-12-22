package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯偏好存储键常量。
 *
 * <p>固定键（registry/schema/version）由架构固定，本类不定义；
 * 本类只定义 feature-prefixed zone 键的前缀，zone 部分由
 * {@link ZoneKeyEncoder} 动态生成。
 *
 * <p>键格式：{featurePrefix}_{zoneKeyEncoded}
 * <ul>
 *   <li>zoneKeyEncoded = "0x" + 4位小写十六进制（Java UTF-16 code unit）</li>
 *   <li>例如 zone="a" → code unit=97 → "0x0061"</li>
 *   <li>最终键如："color_0x0061"、"brightness_0x0061"</li>
 * </ul>
 *
 * <p>参见 ARCHITECTURE.md §2.24.5A。
 */
public final class AmbientLightPrefsKey {

    /** 不可实例化。 */
    private AmbientLightPrefsKey() {
    }

    // ---- 固定键（由架构定义，不在本类） ----
    /** registry 键。 */
    public static final String KEY_REGISTRY = "ambient_registry";
    /** schema 键。 */
    public static final String KEY_SCHEMA = "ambient_schema";
    /** version 键。 */
    public static final String KEY_VERSION = "ambient_version";

    // ---- 固定值 ----
    /** registry 固定值。 */
    public static final String VALUE_REGISTRY = "ambient_light";

    // ---- Feature prefix（用于构建 zone 键） ----
    /** COLOR 功能前缀。 */
    public static final String PREFIX_COLOR = "color_";

    /** BRIGHTNESS 功能前缀。 */
    public static final String PREFIX_BRIGHTNESS = "brightness_";

    /** ZONE_POWER 功能前缀。 */
    public static final String PREFIX_ZONE_POWER = "zonePower_";

    /** MASTER_POWER 功能前缀。 */
    public static final String PREFIX_MASTER_POWER = "masterPower_";

    /** MUSIC_SYNC 功能前缀。 */
    public static final String PREFIX_MUSIC_SYNC = "musicSync_";

    // ---- Schema keys（每项功能 × 每个分区一个键） ----

    /**
     * 生成 COLOR 功能的 zone 键。
     *
     * @param zoneId 分区身份（key 由适配器给出）
     * @return 例如 "color_0x0061"（zone="a"）
     */
    public static String colorKey(AmbientZoneId zoneId) {
        return PREFIX_COLOR + ZoneKeyEncoder.encode(zoneId.key);
    }

    /**
     * 生成 BRIGHTNESS 功能的 zone 键。
     *
     * @param zoneId 分区身份
     * @return 例如 "brightness_0x0061"
     */
    public static String brightnessKey(AmbientZoneId zoneId) {
        return PREFIX_BRIGHTNESS + ZoneKeyEncoder.encode(zoneId.key);
    }

    /**
     * 生成 ZONE_POWER 功能的 zone 键。
     *
     * @param zoneId 分区身份
     * @return 例如 "zonePower_0x0061"
     */
    public static String zonePowerKey(AmbientZoneId zoneId) {
        return PREFIX_ZONE_POWER + ZoneKeyEncoder.encode(zoneId.key);
    }

    /**
     * 生成 MASTER_POWER 功能的键（无分区，zoneId 必须为 null）。
     *
     * @param zoneId 必须为 null（总开关无分区）
     * @return "masterPower"
     */
    public static String masterPowerKey(AmbientZoneId zoneId) {
        if (zoneId != null) {
            throw new IllegalArgumentException("MASTER_POWER has no zone, zoneId must be null");
        }
        return PREFIX_MASTER_POWER.substring(0, PREFIX_MASTER_POWER.length() - 1);
        // return "masterPower" (without trailing underscore)
    }

    /**
     * 生成 MUSIC_SYNC 功能的键（无分区，zoneId 必须为 null）。
     *
     * @param zoneId 必须为 null（音乐同步无分区）
     * @return "musicSync"
     */
    public static String musicSyncKey(AmbientZoneId zoneId) {
        if (zoneId != null) {
            throw new IllegalArgumentException("MUSIC_SYNC has no zone, zoneId must be null");
        }
        return PREFIX_MUSIC_SYNC.substring(0, PREFIX_MUSIC_SYNC.length() - 1);
        // return "musicSync" (without trailing underscore)
    }
}
