package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinGeometry} 纯函数单测：缩放留白变换、尺寸下限与测量、速度比例、
 * 区域掩码与淡入、区块矩形互不越界、胎压/挡位/功率固定锚点。
 */
public class ClusterSkinGeometryTest {

    @Test
    public void scaleOffsetsAndViewportTransformAreCenteredAndUnclipped() {
        assertEquals(1f, ClusterSkinGeometry.scaleFor(1920, 720), 0.0001f);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1920, 720), 0.0001f);
        assertEquals(0f, ClusterSkinGeometry.offsetYFor(1920, 720), 0.0001f);

        assertEquals(2f / 3f, ClusterSkinGeometry.scaleFor(1280, 720), 0.0001f);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1280, 720), 0.0001f);
        assertEquals(120f, ClusterSkinGeometry.offsetYFor(1280, 720), 0.0001f);

        assertEquals(5f / 6f, ClusterSkinGeometry.scaleFor(1600, 720), 0.0001f);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1600, 720), 0.0001f);
        assertEquals(60f, ClusterSkinGeometry.offsetYFor(1600, 720), 0.0001f);

        assertEquals(1024f / 1920f, ClusterSkinGeometry.scaleFor(1024, 600), 0.0001f);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1024, 600), 0.0001f);
        assertEquals(108f, ClusterSkinGeometry.offsetYFor(1024, 600), 0.0001f);

        assertEquals(0f, ClusterSkinGeometry.scaleFor(0, 600), 0f);
        assertEquals(0f, ClusterSkinGeometry.scaleFor(1000, -2), 0f);
        float[] out = new float[3];
        assertTrue(ClusterSkinGeometry.viewportTransform(1280, 720, out));
        assertEquals(2f / 3f, out[0], 0.0001f);
        assertEquals(0f, out[1], 0.0001f);
        assertEquals(120f, out[2], 0.0001f);
        assertFalse(ClusterSkinGeometry.viewportTransform(100, 100, new float[2]));
        assertFalse(ClusterSkinGeometry.viewportTransform(100, 100, null));
    }

    @Test
    public void displaySupportStableMeasureClampSpeedAndAlphaFactor() {
        assertFalse(ClusterSkinGeometry.isDisplaySupported(1023, 600));
        assertFalse(ClusterSkinGeometry.isDisplaySupported(1024, 599));
        assertTrue(ClusterSkinGeometry.isDisplaySupported(1024, 600));
        assertTrue(ClusterSkinGeometry.isDisplaySupported(1920, 720));

        assertEquals(500, ClusterSkinGeometry.stableMeasureSize(500, true, false, 720));
        assertEquals(500, ClusterSkinGeometry.stableMeasureSize(500, false, true, 720));
        assertEquals(720, ClusterSkinGeometry.stableMeasureSize(900, false, true, 720));
        assertEquals(720, ClusterSkinGeometry.stableMeasureSize(300, false, false, 720));

        assertEquals(0f, ClusterSkinGeometry.clamp01(-1f), 0f);
        assertEquals(0.5f, ClusterSkinGeometry.clamp01(0.5f), 0f);
        assertEquals(1f, ClusterSkinGeometry.clamp01(3f), 0f);
        assertEquals(0f, ClusterSkinGeometry.speedFraction(0f), 0f);
        assertEquals(0.44f, ClusterSkinGeometry.speedFraction(88f), 0.0001f);
        assertEquals(1f, ClusterSkinGeometry.speedFraction(260f), 0f);

        int color = (120 << 24) | 0x123456;
        assertEquals(color, ClusterSkinGeometry.applyAlphaFactor(color, 1f));
        assertEquals((60 << 24) | 0x123456, ClusterSkinGeometry.applyAlphaFactor(color, 0.5f));
    }

    @Test
    public void laneCompatibilityHelpersKeepExistingStateContract() {
        assertEquals(0, ClusterSkinGeometry.visibleLaneCount(-2));
        assertEquals(2, ClusterSkinGeometry.visibleLaneCount(2));
        assertEquals(3, ClusterSkinGeometry.visibleLaneCount(5));
        assertFalse(ClusterSkinGeometry.hasMoreLanesHint(3));
        assertTrue(ClusterSkinGeometry.hasMoreLanesHint(4));
        assertTrue(ClusterSkinGeometry.isLaneRecommended(0b10, 1));
        assertFalse(ClusterSkinGeometry.isLaneRecommended(0b10, 0));
        assertFalse(ClusterSkinGeometry.isLaneRecommended(0b10, -1));
    }

    @Test
    public void zoneMasksAndFadeFactorsFollowOptionalVisibilityBits() {
        ClusterSkinState hidden = ClusterSkinState.builder().navActive(true)
                .naviCasting(true).musicCasting(true).build();
        assertEquals(ClusterSkinGeometry.MASK_NAV, ClusterSkinGeometry.cardVisibilityMask(hidden));
        assertEquals(0.25f, ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_NAV,
                ClusterSkinGeometry.MASK_NAV, 0.25f), 0.0001f);
        assertEquals(1f, ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_NAV,
                0, 0.25f), 0.0001f);
        assertEquals(0.5f, ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_CENTER,
                ClusterSkinGeometry.MASK_CENTER | ClusterSkinGeometry.MASK_TPMS, 0.5f), 0.0001f);
        assertEquals(1f, ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_TPMS,
                ClusterSkinGeometry.MASK_TPMS, 5f), 0.0001f);
        assertEquals(0f, ClusterSkinGeometry.zoneFade(ClusterSkinGeometry.MASK_TPMS,
                ClusterSkinGeometry.MASK_TPMS, -1f), 0f);
    }

    @Test
    public void zoneContentRectsAndCarNavRectsStayInsideLogicalStage() {
        float[] car = new float[4];
        assertTrue(ClusterSkinGeometry.centerCarRect(car));
        assertRectEquals(624f, 170f, 1296f, 510f, car);
        float[] nav = new float[4];
        assertTrue(ClusterSkinGeometry.navBandRect(nav));
        assertRectEquals(430f, 0f, 1490f, 132f, nav);

        float leftCenterX = 0f;
        float tpmsCenterX = 0f;
        for (int z = 0; z < ClusterSkinGeometry.ZONE_COUNT; z++) {
            float[] r = new float[4];
            assertTrue(ClusterSkinGeometry.zoneContentRect(z, r));
            assertTrue(r[0] > 0f && r[1] > 0f);
            assertTrue(r[2] < ClusterSkinGeometry.BASE_WIDTH && r[3] < ClusterSkinGeometry.BASE_HEIGHT);
            assertTrue(r[0] < r[2] && r[1] < r[3]);
            if (z == ClusterSkinGeometry.ZONE_SPEED) {
                leftCenterX = (r[0] + r[2]) * 0.5f;
            } else if (z == ClusterSkinGeometry.ZONE_TPMS) {
                tpmsCenterX = (r[0] + r[2]) * 0.5f;
            }
        }
        assertFalse(ClusterSkinGeometry.zoneContentRect(-1, new float[4]));
        assertFalse(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_COUNT, new float[4]));
        assertFalse(ClusterSkinGeometry.centerCarRect(new float[3]));
        assertTrue(leftCenterX < ClusterSkinGeometry.CAR_CENTER_X);
        assertTrue(ClusterSkinGeometry.CAR_CENTER_X < tpmsCenterX);
        assertEquals(960f, ClusterSkinGeometry.CAR_CENTER_X, 0.001f);
    }

    @Test
    public void timeSpeedPowerDividerAndTpmsAnchorsMatchSpec() {
        assertEquals(90f, ClusterSkinGeometry.CLOCK_X, 0f);
        assertEquals(92f, ClusterSkinGeometry.CLOCK_BASELINE_Y, 0f);
        assertEquals(34f, ClusterSkinGeometry.CLOCK_SP, 0f);
        assertEquals(225f, ClusterSkinGeometry.SPEED_CENTER_X, 0f);
        assertEquals(352f, ClusterSkinGeometry.SPEED_BASELINE_Y, 0f);
        assertEquals(212f, ClusterSkinGeometry.SPEED_SP, 0f);
        assertEquals(225f, ClusterSkinGeometry.SPEED_UNIT_X, 0f);
        assertEquals(404f, ClusterSkinGeometry.SPEED_UNIT_BASELINE_Y, 0f);
        assertEquals(28f, ClusterSkinGeometry.SPEED_UNIT_SP, 0f);

        assertEquals(92f, ClusterSkinGeometry.POWER_TRACK_LEFT, 0f);
        assertEquals(358f, ClusterSkinGeometry.POWER_TRACK_RIGHT, 0f);
        assertEquals(470f, ClusterSkinGeometry.POWER_TRACK_Y, 0f);
        assertEquals(5f, ClusterSkinGeometry.POWER_TRACK_WIDTH, 0f);
        assertEquals(225f, ClusterSkinGeometry.POWER_ZERO_X, 0f);
        assertEquals(462f, ClusterSkinGeometry.POWER_ZERO_TOP, 0f);
        assertEquals(478f, ClusterSkinGeometry.POWER_ZERO_BOTTOM, 0f);
        assertEquals(358f, ClusterSkinGeometry.POWER_LABEL_X, 0f);
        assertEquals(452f, ClusterSkinGeometry.POWER_LABEL_BASELINE_Y, 0f);
        assertEquals(430f, ClusterSkinGeometry.DIVIDER_X, 0f);
        assertEquals(190f, ClusterSkinGeometry.DIVIDER_TOP, 0f);
        assertEquals(520f, ClusterSkinGeometry.DIVIDER_BOTTOM, 0f);

        assertEquals(1690f, ClusterSkinGeometry.TPMS_CENTER_X, 0f);
        assertEquals(330f, ClusterSkinGeometry.TPMS_CENTER_Y, 0f);
        assertEquals(90f, ClusterSkinGeometry.TPMS_ROTATION_DEG, 0f);
        assertEquals(162f, 2f * ClusterSkinGeometry.TPMS_CAR_HALF_W, 0f);
        assertEquals(1572f, ClusterSkinGeometry.TPMS_LEFT_VALUE_X, 0f);
        assertEquals(1808f, ClusterSkinGeometry.TPMS_RIGHT_VALUE_X, 0f);
        assertEquals(212f, ClusterSkinGeometry.TPMS_FL_VALUE_Y, 0f);
        assertEquals(236f, ClusterSkinGeometry.TPMS_FL_BAR_Y, 0f);
        assertEquals(437f, ClusterSkinGeometry.TPMS_RL_VALUE_Y, 0f);
        assertEquals(461f, ClusterSkinGeometry.TPMS_RL_BAR_Y, 0f);
        assertEquals(38f, ClusterSkinGeometry.TPMS_VALUE_SP, 0f);
        assertEquals(17f, ClusterSkinGeometry.TPMS_UNIT_SP, 0f);
    }

    @Test
    public void gearReadyBatteryFuelAndWaveAnchorsMatchSpec() {
        assertEquals(1652f, ClusterSkinGeometry.gearCenterX(0), 0f);
        assertEquals(1704f, ClusterSkinGeometry.gearCenterX(1), 0f);
        assertEquals(1756f, ClusterSkinGeometry.gearCenterX(2), 0f);
        assertEquals(1808f, ClusterSkinGeometry.gearCenterX(3), 0f);
        assertEquals(-1f, ClusterSkinGeometry.gearCenterX(-1), 0f);
        assertEquals(-1f, ClusterSkinGeometry.gearCenterX(4), 0f);
        assertEquals(660f, ClusterSkinGeometry.GEAR_BOX_TOP, 0f);
        assertEquals(698f, ClusterSkinGeometry.GEAR_BOX_BOTTOM, 0f);
        assertEquals(20f, ClusterSkinGeometry.GEAR_BOX_HALF_W, 0f);
        assertEquals(688f, ClusterSkinGeometry.GEAR_BASELINE_Y, 0f);
        assertEquals(1548f, ClusterSkinGeometry.READY_X, 0f);

        assertEquals(105f, ClusterSkinGeometry.BATT_CIRCLE_X, 0f);
        assertEquals(679f, ClusterSkinGeometry.BATT_CIRCLE_Y, 0f);
        assertEquals(17f, ClusterSkinGeometry.BATT_CIRCLE_R, 0f);
        assertEquals(192f, ClusterSkinGeometry.BATT_PCT_X, 0f);
        assertEquals(402f, ClusterSkinGeometry.FUEL_PCT_X, 0f);
        assertEquals(691f, ClusterSkinGeometry.ENERGY_TEXT_BASELINE_Y, 0f);
        assertEquals(624f, ClusterSkinGeometry.HAIRLINE_Y, 0f);

        assertEquals(960f, ClusterSkinGeometry.GLOW_CENTER_X, 0f);
        assertEquals(370f, ClusterSkinGeometry.GLOW_CENTER_Y, 0f);
        assertEquals(400f, ClusterSkinGeometry.GLOW_RX, 0f);
        assertEquals(210f, ClusterSkinGeometry.GLOW_RY, 0f);
        assertEquals(960f, ClusterSkinGeometry.SHADOW_CENTER_X, 0f);
        assertEquals(500f, ClusterSkinGeometry.SHADOW_CENTER_Y, 0f);
        assertEquals(255f, ClusterSkinGeometry.SHADOW_RX, 0f);
        assertEquals(16f, ClusterSkinGeometry.SHADOW_RY, 0f);
        assertEquals(500f, ClusterSkinGeometry.WAVE_START_X, 0f);
        assertEquals(1420f, ClusterSkinGeometry.WAVE_END_X, 0f);
        assertEquals(632f, ClusterSkinGeometry.WAVE_P2_Y, 0f);
        assertEquals(632f, ClusterSkinGeometry.WAVE_P3_Y, 0f);
    }

    private static void assertRectEquals(float l, float t, float r, float b, float[] actual) {
        assertEquals(l, actual[0], 0.0001f);
        assertEquals(t, actual[1], 0.0001f);
        assertEquals(r, actual[2], 0.0001f);
        assertEquals(b, actual[3], 0.0001f);
    }
}
