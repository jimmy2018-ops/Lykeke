package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.lykeke.launcher.desktop.CardStateMapper;

/**
 * {@link ClusterSkinState} 纯派生逻辑、不变量与降级真值矩阵（JVM 无 Android 依赖）。
 */
public class ClusterSkinStateTest {

    private static final float EPS = 1e-6f;

    @Test
    public void defaultEmptySnapshotKeepsNullSafetyAndInvariants() {
        ClusterSkinState s = ClusterSkinState.empty();
        assertEquals(0f, s.getSpeedKmh(), EPS);
        assertEquals("0", s.getSpeedText());
        assertNull(s.getGear());
        assertEquals(-1, s.getBatteryPercent());
        assertFalse(s.isNavActive());
        assertFalse(s.hasNav());
        assertEquals(-1, s.getDistanceMeters());
        assertEquals(0, s.getLaneCount());
        assertEquals("", s.getLyricText());
        assertTrue(s.isDayMode());
        assertTrue(s.isParked());
        assertNonNullDerivedTexts(s);
        assertFalse(s.isLeftCardVisible());
        assertFalse(s.isNavCardVisible());
        assertFalse(s.isLyricCardVisible());
        assertFalse(s.isLaneGridVisible());
        assertFalse(s.isLaneArrowFallback());
    }

    private static void assertNonNullDerivedTexts(ClusterSkinState s) {
        assertNotNull(s.getSpeedText());
        assertNotNull(s.getTopSlotText());
        assertNotNull(s.getNavActionText());
        assertNotNull(s.getRoadName());
        assertNotNull(s.getLaneHint());
        assertNotNull(s.getLyricText());
        assertNotNull(s.getDistanceText());
        assertNotNull(s.getNavTitleText());
        assertNotNull(s.getLaneHintText());
    }

    @Test
    public void degradationTruthTableMatchesDesignTable26() {
        ClusterSkinState navAndLyric = navBase().lyricText("Line A").build();
        assertTrue(navAndLyric.isLeftCardVisible());
        assertTrue(navAndLyric.isLaneGridVisible());
        assertTrue(navAndLyric.isNavCardVisible());
        assertTrue(navAndLyric.isLyricCardVisible());

        ClusterSkinState navOnly = navBase().lyricText("").build();
        assertTrue(navOnly.isLeftCardVisible());
        assertTrue(navOnly.isNavCardVisible());
        assertFalse(navOnly.isLyricCardVisible());

        ClusterSkinState lyricOnly = navBase().navActive(false).lyricText("Line A").build();
        assertFalse(lyricOnly.isLeftCardVisible());
        assertFalse(lyricOnly.isNavCardVisible());
        assertTrue(lyricOnly.isLyricCardVisible());

        ClusterSkinState neither = navBase().navActive(false).lyricText("  ").build();
        assertFalse(neither.isLeftCardVisible());
        assertFalse(neither.isNavCardVisible());
        assertFalse(neither.isLyricCardVisible());
    }

    @Test
    public void laneCountZeroVsNoNavDistinguishedCorrectly() {
        ClusterSkinState navNoLanes = navBase().laneCount(0).build();
        assertTrue(navNoLanes.isLaneArrowFallback());
        assertFalse(navNoLanes.isLaneGridVisible());
        assertEquals(0, navNoLanes.getVisibleLaneCount());

        ClusterSkinState noNavZeroLanes = navBase().navActive(false).laneCount(0).build();
        assertFalse(noNavZeroLanes.isLaneArrowFallback());
        assertFalse(noNavZeroLanes.isLeftCardVisible());

        assertEquals(1, navBase().laneCount(1).build().getVisibleLaneCount());
        assertEquals(3, navBase().laneCount(3).build().getVisibleLaneCount());
        assertFalse(navBase().laneCount(1).build().isLaneArrowFallback());
    }

    @Test
    public void fiveLanesCapAtThreeAndMoreLaneHintShown() {
        ClusterSkinState five = navBase().laneCount(5).recommendedLaneMask(0b10101).build();
        assertEquals(3, five.getVisibleLaneCount());
        assertTrue(five.hasMoreLanesHint());
        assertTrue(five.isLaneRecommended(0));
        assertFalse(five.isLaneRecommended(1));
        assertTrue(five.isLaneRecommended(2));
        assertFalse(five.isLaneRecommended(3));
        assertFalse(navBase().laneCount(3).build().hasMoreLanesHint());
        assertEquals(0, navBase().laneCount(-4).build().getLaneCount());
    }

    @Test
    public void gearAndBatteryAreMutuallyExclusiveInTopSlot() {
        ClusterSkinState gearWins = ClusterSkinState.builder()
                .gear("d").batteryPercent(85).build();
        assertEquals("D", gearWins.getGear());
        assertEquals("D", gearWins.getTopSlotText());
        assertTrue(gearWins.isGearInTopSlot());
        assertFalse(gearWins.isBatteryInTopSlot());

        ClusterSkinState batteryOnly = gearWins.toBuilder().gear("  ").build();
        assertNull(batteryOnly.getGear());
        assertEquals("85%", batteryOnly.getTopSlotText());
        assertFalse(batteryOnly.isGearInTopSlot());
        assertTrue(batteryOnly.isBatteryInTopSlot());
    }

    @Test
    public void topSlotFallsBackToEmptyWhenNeitherGearNorBatteryGiven() {
        ClusterSkinState none = ClusterSkinState.builder().gear(null).batteryPercent(-5).build();
        assertNull(none.getGear());
        assertEquals(-1, none.getBatteryPercent());
        assertEquals("", none.getTopSlotText());
        assertFalse(none.isBatteryInTopSlot());
        assertEquals("100%", none.toBuilder().batteryPercent(150).build().getTopSlotText());
    }

    @Test
    public void parkedRulesFollowZeroSpeedGearPOrExplicitFlag() {
        assertTrue(ClusterSkinState.builder().speedKmh(0f).gear("D").build().isParked());
        assertTrue(ClusterSkinState.builder().speedKmh(30f).gear("p").build().isParked());
        assertTrue(ClusterSkinState.builder().speedKmh(30f).gear("D").parked(true).build().isParked());
        assertFalse(ClusterSkinState.builder().speedKmh(30f).gear("D").build().isParked());
        assertTrue(ClusterSkinState.builder().speedKmh(-5f).build().isParked());
        ClusterSkinState pParked = ClusterSkinState.builder().speedKmh(0f).gear("P").batteryPercent(60).build();
        assertEquals("P", pParked.getTopSlotText());
    }

    @Test
    public void speedClampsAndArcFractionAreCappedAtTwoHundred() {
        assertEquals(0f, ClusterSkinState.builder().speedKmh(-12f).build().getSpeedKmh(), EPS);
        assertEquals(0f, ClusterSkinState.builder().speedKmh(Float.NaN).build().getSpeedKmh(), EPS);
        assertEquals(0f, ClusterSkinState.builder().speedKmh(Float.NEGATIVE_INFINITY).build().getSpeedKmh(), EPS);
        ClusterSkinState fast = ClusterSkinState.builder().speedKmh(250f).build();
        assertEquals(250f, fast.getSpeedKmh(), EPS);
        assertEquals("250", fast.getSpeedText());
        assertEquals(1f, fast.getSpeedFraction(), EPS);
        assertEquals(1f, ClusterSkinState.builder().speedKmh(200f).build().getSpeedFraction(), EPS);
        assertEquals(0.5f, ClusterSkinState.builder().speedKmh(100f).build().getSpeedFraction(), EPS);
        assertEquals(9999f, ClusterSkinState.builder().speedKmh(1e30f).build().getSpeedKmh(), EPS);
    }

    @Test
    public void lyricProgressClampsAndLyricWhitespaceNormalizedSingleLine() {
        assertEquals(0f, ClusterSkinState.builder().lyricProgress(-0.5f).build().getLyricProgress(), EPS);
        assertEquals(1f, ClusterSkinState.builder().lyricProgress(3.5f).build().getLyricProgress(), EPS);
        assertEquals(0f, ClusterSkinState.builder().lyricProgress(Float.NaN).build().getLyricProgress(), EPS);
        assertEquals(0.25f, ClusterSkinState.builder().lyricProgress(0.25f).build().getLyricProgress(), EPS);
        ClusterSkinState s = ClusterSkinState.builder()
                .lyricText("  first\nsecond\tthird \r\n ")
                .laneHint(" keep \n lane ")
                .roadName(null).navActionText("Turn  right\nnow")
                .build();
        assertEquals("first second third", s.getLyricText());
        assertEquals("keep lane", s.getLaneHint());
        assertEquals("Turn right now", s.getNavTitleText());
        assertEquals("keep lane", s.getLaneHintText());
        assertEquals("road priority", s.toBuilder().roadName("road priority").build().getNavTitleText());
    }

    @Test
    public void distanceFormattingCoversUnknownMetersAndKilometers() {
        assertEquals("--", ClusterSkinState.formatDistance(-1));
        assertEquals("0 m", ClusterSkinState.formatDistance(0));
        assertEquals("300 m", ClusterSkinState.formatDistance(300));
        assertEquals("999 m", ClusterSkinState.formatDistance(999));
        assertEquals("940 m", ClusterSkinState.formatDistance(940));
        assertEquals("1.0 km", ClusterSkinState.formatDistance(1000));
        assertEquals("1.2 km", ClusterSkinState.formatDistance(1234));
        assertEquals("1.2 km", ClusterSkinState.builder().distanceMeters(1234).build().getDistanceText());
        assertEquals("--", ClusterSkinState.builder().distanceMeters(-50).build().getDistanceText());
    }

    @Test
    public void builderAndToBuilderShareInvariantsAndEmptyIsSharedInstance() {
        assertSame(ClusterSkinState.empty(), ClusterSkinState.empty());
        ClusterSkinState built = ClusterSkinState.builder()
                .speedKmh(88f).gear("N").navActive(true).laneCount(2)
                .recommendedLaneMask(2).dayMode(false).build();
        ClusterSkinState copy = built.toBuilder().build();
        assertEquals(built.getSpeedKmh(), copy.getSpeedKmh(), EPS);
        assertEquals(built.getGear(), copy.getGear());
        assertEquals(built.getRecommendedLaneMask(), copy.getRecommendedLaneMask());
        assertEquals(built.isDayMode(), copy.isDayMode());
        assertEquals("88", built.getSpeedText());
        ClusterSkinState mutated = built.toBuilder().speedKmh(-10f).laneCount(-2).build();
        assertEquals(0f, mutated.getSpeedKmh(), EPS);
        assertEquals(0, mutated.getLaneCount());
        assertEquals(88f, built.getSpeedKmh(), EPS);
    }

    @Test
    public void tirePressureKeepsOnlyPositiveFiniteReadingsInsideTenBar() {
        ClusterSkinState s = ClusterSkinState.builder()
                .tirePressuresBar(2.4f, -1f, Float.NaN, 10f).build();
        assertEquals(2.4f, s.getTirePressureBar(0), EPS);
        assertEquals("负值是未知档", -1f, s.getTirePressureBar(1), EPS);
        assertEquals("NaN 不许当读数", -1f, s.getTirePressureBar(2), EPS);
        assertEquals("上界闭区间 10 bar 合法", 10f, s.getTirePressureBar(3), EPS);
    }

    @Test
    public void tirePressureRejectsZeroNegativeAndOutOfRangeAndBadIndexes() {
        ClusterSkinState s = ClusterSkinState.builder()
                .tirePressuresBar(0f, 10.5f, Float.POSITIVE_INFINITY, -3f).build();
        for (int i = 0; i < ClusterSkinState.TIRE_COUNT; i++) {
            assertEquals("第 " + i + " 轮不可信即 -1", -1f, s.getTirePressureBar(i), EPS);
        }
        assertEquals(-1f, s.getTirePressureBar(-1), EPS);
        assertEquals(-1f, s.getTirePressureBar(ClusterSkinState.TIRE_COUNT), EPS);
        assertEquals(-1f, ClusterSkinState.empty().getTirePressureBar(0), EPS);
    }

    @Test
    public void tireLevelDefaultsToOfflineAndIgnoresLevelsWithoutAReading() {
        ClusterSkinState off = ClusterSkinState.empty();
        for (int i = 0; i < ClusterSkinState.TIRE_COUNT; i++) {
            assertEquals(CardStateMapper.TIRE_OFFLINE, off.getTireLevel(i));
        }
        assertEquals(CardStateMapper.TIRE_OFFLINE, off.getTireLevel(-1));
        assertEquals(CardStateMapper.TIRE_OFFLINE, off.getTireLevel(ClusterSkinState.TIRE_COUNT));
        ClusterSkinState warned = ClusterSkinState.builder()
                .tirePressuresBar(2.4f, 1.9f, 2.2f, 2.6f)
                .tireLevels(CardStateMapper.TIRE_NORMAL, CardStateMapper.TIRE_DANGER,
                        CardStateMapper.TIRE_WARN, 99).build();
        assertEquals(CardStateMapper.TIRE_NORMAL, warned.getTireLevel(0));
        assertEquals(CardStateMapper.TIRE_DANGER, warned.getTireLevel(1));
        assertEquals(CardStateMapper.TIRE_WARN, warned.getTireLevel(2));
        assertEquals("非法档位退回离线", CardStateMapper.TIRE_OFFLINE, warned.getTireLevel(3));
        ClusterSkinState noReading = ClusterSkinState.builder()
                .tireLevels(CardStateMapper.TIRE_NORMAL, CardStateMapper.TIRE_NORMAL,
                        CardStateMapper.TIRE_NORMAL, CardStateMapper.TIRE_NORMAL).build();
        assertEquals("没读数就不许有在线档", CardStateMapper.TIRE_OFFLINE, noReading.getTireLevel(0));
    }

    @Test
    public void fuelPercentIsUnknownAtMinusOneClampedAtHundred() {
        assertEquals(-1, ClusterSkinState.empty().getFuelPercent());
        assertFalse(ClusterSkinState.empty().hasFuel());
        ClusterSkinState unknown = ClusterSkinState.builder().fuelPercent(-9).build();
        assertEquals(-1, unknown.getFuelPercent());
        assertFalse(unknown.hasFuel());
        ClusterSkinState full = ClusterSkinState.builder().fuelPercent(120).build();
        assertEquals(100, full.getFuelPercent());
        assertTrue(full.hasFuel());
        ClusterSkinState zero = ClusterSkinState.builder().fuelPercent(0).build();
        assertEquals(0, zero.getFuelPercent());
        assertTrue("0% 是真实读数，不是未知", zero.hasFuel());
        assertEquals(76, ClusterSkinState.builder().fuelPercent(76).build().getFuelPercent());
    }

    @Test
    public void powerKwIsUnknownByDefaultAndBoundedByItsSentinel() {
        assertEquals(ClusterSkinState.POWER_UNKNOWN, ClusterSkinState.empty().getPowerKw());
        assertFalse(ClusterSkinState.empty().hasPowerKw());
        assertFalse(ClusterSkinState.builder().powerKw(ClusterSkinState.POWER_UNKNOWN).build()
                .hasPowerKw());
        ClusterSkinState drive = ClusterSkinState.builder().powerKw(42).build();
        assertEquals(42, drive.getPowerKw());
        assertTrue(drive.hasPowerKw());
        ClusterSkinState regen = ClusterSkinState.builder().powerKw(-12).build();
        assertEquals("负功率（动能回收）是真实值", -12, regen.getPowerKw());
        assertTrue(regen.hasPowerKw());
        ClusterSkinState zero = ClusterSkinState.builder().powerKw(0).build();
        assertTrue("0 kW 也是真实值", zero.hasPowerKw());
    }

    @Test
    public void clockTextIsNormalizedSingleLineAndEmptyByDefault() {
        assertEquals("", ClusterSkinState.empty().getClockText());
        assertFalse(ClusterSkinState.empty().hasClock());
        assertEquals("08:05", ClusterSkinState.builder().clockText(" 08:05 ").build().getClockText());
        assertEquals("", ClusterSkinState.builder().clockText(null).build().getClockText());
        assertTrue(ClusterSkinState.builder().clockText("23:59").build().hasClock());
    }

    @Test
    public void centerCarAndTpmsConcedeIndependentlyOfEachOther() {
        ClusterSkinState normal = ClusterSkinState.empty();
        assertTrue(normal.isCenterCarVisible());
        assertTrue(normal.isTpmsVisible());
        assertFalse(normal.isNaviCasting());
        assertFalse(normal.isMusicCasting());

        ClusterSkinState navi = ClusterSkinState.builder().naviCasting(true).build();
        assertTrue(navi.isNaviCasting());
        assertFalse("地图投屏时中央车整套隐退", navi.isCenterCarVisible());
        assertTrue("地图投屏不影响胎压区", navi.isTpmsVisible());

        ClusterSkinState music = ClusterSkinState.builder().musicCasting(true).build();
        assertTrue(music.isMusicCasting());
        assertTrue(music.isCenterCarVisible());
        assertFalse("音乐投屏时胎压区让位", music.isTpmsVisible());

        ClusterSkinState both = ClusterSkinState.builder().naviCasting(true).musicCasting(true).build();
        assertFalse(both.isCenterCarVisible());
        assertFalse(both.isTpmsVisible());
    }

    @Test
    public void toBuilderCarriesEveryNewField() {
        ClusterSkinState built = ClusterSkinState.builder()
                .tirePressuresBar(2.4f, 2.5f, 2.3f, 2.6f)
                .tireLevels(CardStateMapper.TIRE_NORMAL, CardStateMapper.TIRE_WARN,
                        CardStateMapper.TIRE_DANGER, CardStateMapper.TIRE_OFFLINE)
                .fuelPercent(63).powerKw(37).clockText("21:07")
                .naviCasting(true).musicCasting(true).build();
        ClusterSkinState copy = built.toBuilder().build();
        for (int i = 0; i < ClusterSkinState.TIRE_COUNT; i++) {
            assertEquals(built.getTirePressureBar(i), copy.getTirePressureBar(i), EPS);
            assertEquals(built.getTireLevel(i), copy.getTireLevel(i));
        }
        assertEquals(63, copy.getFuelPercent());
        assertEquals(37, copy.getPowerKw());
        assertEquals("21:07", copy.getClockText());
        assertTrue(copy.isNaviCasting());
        assertTrue(copy.isMusicCasting());
    }

    private static ClusterSkinState.Builder navBase() {
        return ClusterSkinState.builder().speedKmh(64f).gear("D").navActive(true)
                .navActionText("Go straight").roadName("Main St")
                .distanceMeters(350).laneCount(3).recommendedLaneMask(2);
    }

    @Test
    public void fallbackTextsUseActionWhenLaneHintOrRoadMissing() {
        assertTrue(navBase().build().hasNav());
        assertEquals("Go straight", navBase().laneHint("").build().getLaneHintText());
        assertEquals("Go straight", navBase().roadName("").build().getNavTitleText());
        assertEquals("", ClusterSkinState.builder().navActionText(null).build().getNavTitleText());
    }
}
