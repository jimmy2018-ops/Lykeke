package com.lykeke.launcher.domain.ambient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Zone 键前缀常量单元测试。
 * 验证各功能键的生成格式（ARCHITECTURE.md §2.24.5A）。
 */
public class AmbientLightPrefsKeyTest {

    @Test
    public void colorKeyFormat() {
        AmbientZoneId zone1 = AmbientZoneId.of("zone1");
        String key = AmbientLightPrefsKey.colorKey(zone1);
        // zone1 → "0x007a006f006e00650031" (first char 'z' = 0x007a)
        assertEquals("color_0x007a", key);
    }

    @Test
    public void colorKeyForChineseZone() {
        AmbientZoneId zone中 = AmbientZoneId.of("中");
        String key = AmbientLightPrefsKey.colorKey(zone中);
        assertEquals("color_0x4e2d", key);
    }

    @Test
    public void brightnessKeyFormat() {
        AmbientZoneId zone1 = AmbientZoneId.of("zone1");
        String key = AmbientLightPrefsKey.brightnessKey(zone1);
        assertEquals("brightness_0x007a", key);
    }

    @Test
    public void zonePowerKeyFormat() {
        AmbientZoneId zone1 = AmbientZoneId.of("zone1");
        String key = AmbientLightPrefsKey.zonePowerKey(zone1);
        assertEquals("zonePower_0x007a", key);
    }

    @Test
    public void masterPowerKeyNoZone() {
        String key = AmbientLightPrefsKey.masterPowerKey(null);
        assertEquals("masterPower", key);
    }

    @Test
    public void masterPowerKeyWithZoneThrows() {
        AmbientZoneId zone1 = AmbientZoneId.of("zone1");
        try {
            AmbientLightPrefsKey.masterPowerKey(zone1);
            assertEquals("expected exception", "threw");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("zoneId must be null"));
        }
    }

    @Test
    public void musicSyncKeyNoZone() {
        String key = AmbientLightPrefsKey.musicSyncKey(null);
        assertEquals("musicSync", key);
    }

    @Test
    public void musicSyncKeyWithZoneThrows() {
        AmbientZoneId zone1 = AmbientZoneId.of("zone1");
        try {
            AmbientLightPrefsKey.musicSyncKey(zone1);
            assertEquals("expected exception", "threw");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("zoneId must be null"));
        }
    }
}
