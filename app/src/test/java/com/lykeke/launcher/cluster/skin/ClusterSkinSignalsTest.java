package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinSignals} 的合并台账：五路信号互不覆盖、未知档如实、导航结束整块清空。
 *
 * <p>这一组是「状态合并」与「无数据降级」两条验收项的落点：
 * 降级值（车速 0 / 挡位 null / 电量 -1）不是随手写的 0，而是本工程真的没有那路信号的如实结果，
 * 逐条有据见 {@link ClusterSkinSignals} 类头的降级真值表。
 */
public class ClusterSkinSignalsTest {

    @Test
    public void freshLedgerIsTheHonestNoDataState() {
        ClusterSkinState s = new ClusterSkinSignals().build();
        assertEquals(0f, s.getSpeedKmh(), 0f);
        assertEquals(0f, s.getSpeedFraction(), 0f);
        assertNull(s.getGear());
        assertFalse(s.hasGear());
        assertEquals(-1, s.getBatteryPercent());
        assertFalse(s.hasBattery());
        assertEquals("", s.getTopSlotText());
        assertFalse("没有导航就不挂导航卡", s.isNavCardVisible());
        assertFalse("没有导航就不挂左车道卡", s.isLeftCardVisible());
        assertFalse(s.isLaneArrowFallback());
        assertEquals("--", s.getDistanceText());
        assertFalse("没有歌词就不挂歌词卡", s.isLyricCardVisible());
        assertTrue("日夜档默认日间", s.isDayMode());
        assertTrue("车速 0 视为停车", s.isParked());
    }

    @Test
    public void speedGearAndBatteryAreExactlyWhatWasWritten() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setSpeedKmh(100f);
        signals.setGear("d");
        signals.setBatteryPercent(63);
        ClusterSkinState s = signals.build();
        assertEquals(100f, s.getSpeedKmh(), 0f);
        assertEquals(0.5f, s.getSpeedFraction(), 1e-6f);
        assertEquals("D", s.getGear());
        assertEquals(63, s.getBatteryPercent());
        assertEquals("挡位优先于电量", "D", s.getTopSlotText());
        assertTrue(s.isGearInTopSlot());
        assertFalse(s.isBatteryInTopSlot());
        assertFalse("有车速、非 P 挡就不算停车", s.isParked());
    }

    @Test
    public void negativeBatteryFallsBackToUnknownInsteadOfZero() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setBatteryPercent(-1);
        assertEquals(-1, signals.build().getBatteryPercent());
        signals.setBatteryPercent(-99);
        assertEquals("任何负值都归 -1，不许变成 0%", -1, signals.build().getBatteryPercent());
    }

    @Test
    public void batteryShowsOnlyWhenGearIsUnknown() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setBatteryPercent(55);
        assertEquals("55%", signals.build().getTopSlotText());
        assertTrue(signals.build().isBatteryInTopSlot());
        signals.setGear("N");
        assertEquals("N", signals.build().getTopSlotText());
    }

    @Test
    public void guideUpdateNeverDisturbsSpeedOrLyric() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setSpeedKmh(42f);
        signals.setLyric("line", 0.3f);

        signals.setGuide(true, "G50 沪渝高速", 1200);
        ClusterSkinState s = signals.build();
        assertEquals(42f, s.getSpeedKmh(), 0f);
        assertEquals("line", s.getLyricText());
        assertEquals("G50 沪渝高速", s.getRoadName());
        assertEquals("1.2 km", s.getDistanceText());
        assertTrue(s.isNavCardVisible());
        assertTrue(s.isLeftCardVisible());
        assertTrue("没有车道数据时画兜底大箭头", s.isLaneArrowFallback());
    }

    @Test
    public void lyricUpdateNeverDisturbsNavigation() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setGuide(true, "滨江大道", 80);
        signals.setLyric("lala", 0.75f);
        ClusterSkinState s = signals.build();
        assertEquals("滨江大道", s.getRoadName());
        assertEquals("lala", s.getLyricText());
        assertEquals(0.75f, s.getLyricProgress(), 1e-6f);
        assertFalse(s.hasNav() && !s.isNavCardVisible());
    }

    @Test
    public void lanesMapRecommendedFlagsIntoTypedMask() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setGuide(true, "road", 300);
        signals.setLanes(3, new int[]{0, 1, 1});
        ClusterSkinState s = signals.build();
        assertEquals(3, s.getLaneCount());
        assertEquals(3, s.getVisibleLaneCount());
        assertFalse(s.isLaneRecommended(0));
        assertTrue(s.isLaneRecommended(1));
        assertTrue(s.isLaneRecommended(2));
        assertFalse(s.isLaneRecommended(3));
        assertFalse(s.isLaneArrowFallback());
        assertFalse(s.hasMoreLanesHint());
    }

    @Test
    public void moreThanThreeLanesCollapseToThreePlusHint() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setGuide(true, "road", 300);
        signals.setLanes(5, new int[]{1, 1, 1, 1, 1});
        ClusterSkinState s = signals.build();
        assertEquals(3, s.getVisibleLaneCount());
        assertTrue(s.hasMoreLanesHint());
    }

    @Test
    public void shortOrNullLaneStatusIsTreatedAsNotRecommended() {
        assertEquals(0, ClusterSkinSignals.maskOf(3, null));
        assertEquals(0, ClusterSkinSignals.maskOf(-1, new int[]{1}));
        assertEquals(0, ClusterSkinSignals.maskOf(3, new int[0]));
        assertEquals(0b001, ClusterSkinSignals.maskOf(3, new int[]{1}));
        assertEquals("元素多于 count 时只取前 count 位", 0b01, ClusterSkinSignals.maskOf(2, new int[]{1, 0, 1}));
        assertEquals(0, ClusterSkinSignals.maskOf(0, new int[]{1, 1}));
    }

    @Test
    public void navigationEndClearsEverythingItOwns() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setGuide(true, "road", 900);
        signals.setLanes(2, new int[]{1, 0});
        signals.setLaneHint("keep left");
        signals.setNavActionText("turn left");
        ClusterSkinState during = signals.build();
        assertTrue(during.isNavCardVisible());
        assertEquals("keep left", during.getLaneHintText());

        signals.setGuide(false, "road", 900);
        ClusterSkinState after = signals.build();
        assertFalse("导航结束导航卡整块不挂", after.isNavCardVisible());
        assertFalse(after.isLeftCardVisible());
        assertEquals("", after.getRoadName());
        assertEquals(-1, after.getDistanceMeters());
        assertEquals(0, after.getLaneCount());
        assertEquals(0, after.getRecommendedLaneMask());
        assertEquals("--", after.getDistanceText());
    }

    @Test
    public void navActionTextIsTheSecondFallbackForBothCards() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setGuide(true, "", 100);
        signals.setNavActionText("left");
        ClusterSkinState s = signals.build();
        assertEquals("路名为空时导航卡显动作文案", "left", s.getNavTitleText());
        assertEquals("车道提示为空时也退回动作文案", "left", s.getLaneHintText());
        signals.setLaneHint("straight");
        assertEquals("straight", signals.build().getLaneHintText());
    }

    @Test
    public void dayModeRoundTripsAndSurvivesOtherUpdates() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setDayMode(false);
        signals.setLyric("x", 0.1f);
        signals.setGuide(true, "r", 10);
        assertFalse(signals.build().isDayMode());
    }

    @Test
    public void resetReturnsToFactoryButKeepsTheCurrentDayMode() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setDayMode(false);
        signals.setSpeedKmh(88f);
        signals.setGear("P");
        signals.setGuide(true, "road", 500);
        signals.setLyric("line", 0.5f);

        signals.reset();
        ClusterSkinState s = signals.build();
        assertEquals(0f, s.getSpeedKmh(), 0f);
        assertNull(s.getGear());
        assertEquals(-1, s.getBatteryPercent());
        assertFalse(s.isNavCardVisible());
        assertFalse(s.isLyricCardVisible());
        assertFalse("日夜档由宿主重取，reset 不猜", s.isDayMode());
    }

    @Test
    public void nullInputsAreNormalizedNotPropagated() {
        ClusterSkinSignals signals = new ClusterSkinSignals();
        signals.setGuide(true, null, -5);
        signals.setLaneHint(null);
        signals.setNavActionText(null);
        signals.setLyric(null, Float.NaN);
        ClusterSkinState s = signals.build();
        assertEquals("", s.getRoadName());
        assertEquals("", s.getLaneHint());
        assertEquals("", s.getLyricText());
        assertEquals(0f, s.getLyricProgress(), 0f);
        assertEquals(-1, s.getDistanceMeters());
    }
}
