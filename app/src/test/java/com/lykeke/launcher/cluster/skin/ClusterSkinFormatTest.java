package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.TimeZone;

/**
 * {@link ClusterSkinFormat} 纯函数单测：导航文案拆分/箭头优先级、动态排布锚点、
 * 功率条与百分比、胎压数值与色槽、挡位红框下标、时钟与 alpha 预合成。
 */
public class ClusterSkinFormatTest {

    @Test
    public void turnKindPriorityUturnLeftRightStraightThenDefaultRight() {
        assertEquals(ClusterSkinFormat.TURN_UTURN,
                ClusterSkinFormat.turnKind("\u5411\u5de6\u6389\u5934"));
        assertEquals(ClusterSkinFormat.TURN_UTURN, ClusterSkinFormat.turnKind("\u524d\u65b9\u6389\u5934"));
        assertEquals(ClusterSkinFormat.TURN_LEFT, ClusterSkinFormat.turnKind("\u5411\u5de6\u8f6c"));
        assertEquals(ClusterSkinFormat.TURN_RIGHT, ClusterSkinFormat.turnKind("\u5411\u53f3\u524d\u65b9"));
        assertEquals(ClusterSkinFormat.TURN_STRAIGHT, ClusterSkinFormat.turnKind("\u8bf7\u76f4\u884c\u901a\u8fc7"));
        assertEquals(ClusterSkinFormat.TURN_RIGHT, ClusterSkinFormat.turnKind(""));
        assertEquals(ClusterSkinFormat.TURN_RIGHT, ClusterSkinFormat.turnKind(null));
        assertEquals(ClusterSkinFormat.TURN_RIGHT, ClusterSkinFormat.turnKind("\u7ee7\u7eed\u884c\u9a76"));
    }

    @Test
    public void distanceSplitAndDynamicAnchorsMatchAnchorsAndGaps() {
        assertEquals("300", ClusterSkinFormat.distanceNumber("300 m"));
        assertEquals("1.2", ClusterSkinFormat.distanceNumber("1.2 km"));
        assertEquals("--", ClusterSkinFormat.distanceNumber("--"));
        assertEquals("--", ClusterSkinFormat.distanceNumber(null));
        assertEquals("--", ClusterSkinFormat.distanceNumber(""));
        assertEquals("\u7c73", ClusterSkinFormat.distanceUnit("300 m"));
        assertEquals("km", ClusterSkinFormat.distanceUnit("1.2 km"));
        assertEquals("", ClusterSkinFormat.distanceUnit("--"));
        assertEquals("", ClusterSkinFormat.distanceUnit(null));

        assertEquals(922f, ClusterSkinFormat.navUnitX(0f), 0.001f);
        assertEquals(922f, ClusterSkinFormat.navUnitX(60f), 0.001f);
        assertEquals(1024f, ClusterSkinFormat.navUnitX(170f), 0.001f);
        assertEquals(966f, ClusterSkinFormat.navRoadX(922f, 24f, true), 0.001f);
        assertEquals(990f, ClusterSkinFormat.navRoadX(922f, 48f, true), 0.001f);
        assertEquals(0f, ClusterSkinFormat.navRoadMaxWidth(1446f), 0.001f);
        assertEquals(446f, ClusterSkinFormat.navRoadMaxWidth(1000f), 0.001f);
        assertEquals(480f, ClusterSkinFormat.navRoadMaxWidth(966f), 0.001f);
        assertEquals(0f, ClusterSkinFormat.navRoadMaxWidth(1600f), 0.001f);
    }

    @Test
    public void powerBarSignedFractionAndUnknownLabel() {
        assertFalse(ClusterSkinFormat.shouldDrawPowerBar(false, 80));
        assertFalse(ClusterSkinFormat.shouldDrawPowerBar(true, 0));
        assertTrue(ClusterSkinFormat.shouldDrawPowerBar(true, 1));
        assertTrue(ClusterSkinFormat.shouldDrawPowerBar(true, -50));

        assertEquals(0f, ClusterSkinFormat.powerFraction(false, 100), 0.0001f);
        assertEquals(0.5f, ClusterSkinFormat.powerFraction(true, 75), 0.0001f);
        assertEquals(-0.5f, ClusterSkinFormat.powerFraction(true, -75), 0.0001f);
        assertEquals(1f, ClusterSkinFormat.powerFraction(true, 500), 0.0001f);
        assertEquals(-1f, ClusterSkinFormat.powerFraction(true, -500), 0.0001f);

        assertEquals(291.5f, ClusterSkinFormat.powerBarEndX(0.5f), 0.001f);
        assertEquals(158.5f, ClusterSkinFormat.powerBarEndX(-0.5f), 0.001f);
        assertEquals(92f, ClusterSkinFormat.powerBarEndX(-3f), 0.001f);
        assertEquals(358f, ClusterSkinFormat.powerBarEndX(3f), 0.001f);
        assertEquals(225f, ClusterSkinFormat.powerBarEndX(Float.NaN), 0.001f);

        assertEquals("-- kW", ClusterSkinFormat.powerText(false, 0));
        assertEquals("+80 kW", ClusterSkinFormat.powerText(true, 80));
        assertEquals("-35 kW", ClusterSkinFormat.powerText(true, -35));
        assertEquals("0 kW", ClusterSkinFormat.powerText(true, 0));
    }

    @Test
    public void percentFractionTextAndFilledRight() {
        assertEquals(0f, ClusterSkinFormat.percentFraction(false, 80), 0.0001f);
        assertEquals(0.76f, ClusterSkinFormat.percentFraction(true, 76), 0.0001f);
        assertEquals(1f, ClusterSkinFormat.percentFraction(true, 120), 0.0001f);
        assertEquals(0f, ClusterSkinFormat.percentFraction(true, -5), 0.0001f);

        assertEquals("--%", ClusterSkinFormat.percentText(false, 50));
        assertEquals("84%", ClusterSkinFormat.percentText(true, 84));
        assertEquals(126f, ClusterSkinFormat.filledRight(126f, 44f, false, 80), 0.001f);
        assertEquals(159.44f, ClusterSkinFormat.filledRight(126f, 44f, true, 76), 0.001f);
    }

    @Test
    public void tireValidityTextAndColorSlotKeepOfflineInk() {
        assertTrue(ClusterSkinFormat.isValidTireBar(2.5f));
        assertTrue(ClusterSkinFormat.isValidTireBar(10f));
        assertFalse(ClusterSkinFormat.isValidTireBar(0f));
        assertFalse(ClusterSkinFormat.isValidTireBar(-1f));
        assertFalse(ClusterSkinFormat.isValidTireBar(10.1f));
        assertFalse(ClusterSkinFormat.isValidTireBar(Float.NaN));
        assertFalse(ClusterSkinFormat.isValidTireBar(Float.POSITIVE_INFINITY));

        assertEquals("2.5", ClusterSkinFormat.tireValueText(2.54f));
        assertEquals("2.0", ClusterSkinFormat.tireValueText(2.0f));
        assertEquals("--", ClusterSkinFormat.tireValueText(-1f));
        assertEquals("--", ClusterSkinFormat.tireValueText(Float.NaN));

        assertEquals(ClusterSkinFormat.COLOR_SLOT_INK, ClusterSkinFormat.tireColorSlot(0));
        assertEquals(ClusterSkinFormat.COLOR_SLOT_WARN, ClusterSkinFormat.tireColorSlot(1));
        assertEquals(ClusterSkinFormat.COLOR_SLOT_DANGER, ClusterSkinFormat.tireColorSlot(2));
        assertEquals(ClusterSkinFormat.COLOR_SLOT_INK, ClusterSkinFormat.tireColorSlot(3));
    }

    @Test
    public void selectedGearIndexOnlyPrndWhenPresent() {
        assertEquals(0, ClusterSkinFormat.selectedGearIndex(true, "P"));
        assertEquals(1, ClusterSkinFormat.selectedGearIndex(true, "r"));
        assertEquals(2, ClusterSkinFormat.selectedGearIndex(true, " N "));
        assertEquals(3, ClusterSkinFormat.selectedGearIndex(true, "D"));
        assertEquals(-1, ClusterSkinFormat.selectedGearIndex(false, "D"));
        assertEquals(-1, ClusterSkinFormat.selectedGearIndex(true, null));
        assertEquals(-1, ClusterSkinFormat.selectedGearIndex(true, ""));
        assertEquals(-1, ClusterSkinFormat.selectedGearIndex(true, "S"));
    }

    @Test
    public void clockFormatUsesRequestedTimeZoneAndMinuteBuckets() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        long midnightUtc = 1704067200000L;
        assertEquals("00:00", ClusterSkinFormat.formatClockHm(midnightUtc, utc));
        long t = midnightUtc + 34620000L;
        assertEquals("09:37", ClusterSkinFormat.formatClockHm(t, utc));
        assertEquals("17:37", ClusterSkinFormat.formatClockHm(t, TimeZone.getTimeZone("GMT+8")));

        assertEquals(0L, ClusterSkinFormat.clockMinuteBucket(0L));
        assertEquals(0L, ClusterSkinFormat.clockMinuteBucket(59999L));
        assertEquals(1L, ClusterSkinFormat.clockMinuteBucket(60000L));
        assertEquals(-1L, ClusterSkinFormat.clockMinuteBucket(-1L));
        assertEquals(-1L, ClusterSkinFormat.clockMinuteBucket(-60000L));
    }

    @Test
    public void scaledAlphaAndRadialGlowClampAndFadeEdgesToZero() {
        assertEquals(0, ClusterSkinFormat.scaledAlpha(200, 0f));
        assertEquals(100, ClusterSkinFormat.scaledAlpha(200, 0.5f));
        assertEquals(200, ClusterSkinFormat.scaledAlpha(200, 1f));
        assertEquals(200, ClusterSkinFormat.scaledAlpha(200, 3f));
        assertEquals(0, ClusterSkinFormat.scaledAlpha(200, -1f));

        assertEquals(71, ClusterSkinFormat.radialGlowAlpha(71, 0f, 0f));
        assertEquals(0, ClusterSkinFormat.radialGlowAlpha(71, 1f, 0f));
        assertEquals(0, ClusterSkinFormat.radialGlowAlpha(71, 0.8f, 0.8f));
        int mid = ClusterSkinFormat.radialGlowAlpha(71, 0.5f, 0f);
        assertTrue(mid > 0 && mid < 71);
    }
}
