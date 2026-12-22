package com.lykeke.launcher.altitude;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>两条硬要求在这里落地：
 * <ol>
 *   <li><b>无数据必须显示 {@code —}，不许显示 {@code 0 米}</b>——0 米是「海平面」
 *       这一个具体事实，「没定到位」是另一件事，把后者显示成前者就是报错数；</li>
 *   <li><b>不可用值在类型层面就带不出一个数</b>：{@link AltitudeReading#meter()}
 *       给的是 {@code NaN}，{@link AltitudeReading#hasAltitude()} 是唯一判据。
 *       界面就算忘了判断，格式化出来的也是 {@code —} 而不是 0。</li>
 * </ol>
 */
public class AltitudeFormatterTest {

    // ---------------- 1. 无数据（派单点名） ----------------

    @Test
    public void noDataShowsADashNotZeroMeters() {
        assertEquals("无数据必须显示长破折号", "—", AltitudeFormatter.format(null));
        assertEquals("不可用读数同样显示破折号",
                "—", AltitudeFormatter.format(AltitudeReading.UNAVAILABLE));
        assertNotEquals("绝不许显示 0 米",
                "0 米", AltitudeFormatter.format(AltitudeReading.UNAVAILABLE));
    }

    @Test
    public void nanMetersFormatAsDash() {
        assertEquals("NaN 米数按无数据处理", "—", AltitudeFormatter.formatMeters(Double.NaN));
        assertEquals("正无穷按无数据处理", "—",
                AltitudeFormatter.formatMeters(Double.POSITIVE_INFINITY));
        assertEquals("负无穷按无数据处理", "—",
                AltitudeFormatter.formatMeters(Double.NEGATIVE_INFINITY));
    }

    @Test
    public void noDataSourceSuffixIsNotAppended() {
        assertEquals("没有数值就别补「· GPS」这种来源注", "—",
                AltitudeFormatter.formatWithSource(AltitudeReading.UNAVAILABLE));
        assertEquals("null 同样不补", "—", AltitudeFormatter.formatWithSource(null));
    }

    // ---------------- 2. 整数米（GPS 精度不值得给小数） ----------------

    @Test
    public void wholeNumbersGetTheUnitSuffix() {
        assertEquals("1234 米", AltitudeFormatter.formatMeters(1234.0));
        assertEquals("1 米", AltitudeFormatter.formatMeters(1.0));
    }

    @Test
    public void decimalsAreRoundedToWholeMeters() {
        assertEquals("GPS 垂直误差几十米，小数是虚假精度", "1234 米",
                AltitudeFormatter.formatMeters(1234.4));
        assertEquals("四舍五入到整米", "1235 米", AltitudeFormatter.formatMeters(1234.5));
        assertEquals("进位跨位也要对", "1000 米", AltitudeFormatter.formatMeters(999.6));
    }

    @Test
    public void zeroIsShownAsZeroOnlyWhenItIsRealData() {
        // 真·海平面（气压 1013.25 时的海平面读数）当然可以显示 0 米；
        // 本用例守的是「有数据才配显示 0」，与「无数据不许显示 0」是两条不同的线
        assertEquals("真读数是 0 米时照实显示", "0 米", AltitudeFormatter.formatMeters(0.0));
        AltitudeReading reading = AltitudeReading.fromGps(0.0, 1000L);
        assertTrue("0 米是有效读数", reading.hasAltitude());
        assertEquals("0 米", AltitudeFormatter.format(reading));
    }

    @Test
    public void negativeAltitudesKeepTheirSign() {
        assertEquals("吐鲁番盆地 / 死海沿岸真是负海拔，符号不许丢",
                "-154 米", AltitudeFormatter.formatMeters(-154.0));
        assertEquals("-1 米", AltitudeFormatter.formatMeters(-0.6));
    }

    // ---------------- 3. 来源后缀 ----------------

    @Test
    public void gpsReadingIsLabelledAsGps() {
        assertEquals("1234 米 · GPS",
                AltitudeFormatter.formatWithSource(AltitudeReading.fromGps(1234.0, 7L)));
    }

    @Test
    public void barometerReadingIsLabelledAsBarometer() {
        assertEquals("1234 米 · 气压计",
                AltitudeFormatter.formatWithSource(AltitudeReading.fromBarometer(1234.0, 7L)));
    }

    @Test
    public void roundedMetersHasAnExplicitNoDataSentinel() {
        assertEquals(1234, AltitudeFormatter.roundedMeters(1234.4));
        assertEquals("无数据用哨兵值而不是 0", Integer.MIN_VALUE,
                AltitudeFormatter.roundedMeters(Double.NaN));
        assertTrue("调用方必须先问这个", AltitudeFormatter.isNoData(Integer.MIN_VALUE));
        assertFalse("真实 0 米不是无数据", AltitudeFormatter.isNoData(0));
        assertFalse(AltitudeFormatter.isNoData(1234));
    }

    // ---------------- 4. 值对象本体 ----------------

    @Test
    public void unavailableReadingCarriesNoNumberAtAll() {
        assertFalse(AltitudeReading.UNAVAILABLE.hasAltitude());
        assertTrue("不可用时米数是 NaN，不是 0", Double.isNaN(AltitudeReading.UNAVAILABLE.meter()));
        assertEquals(AltitudeReading.SOURCE_NONE, AltitudeReading.UNAVAILABLE.source());
        assertEquals(0L, AltitudeReading.UNAVAILABLE.timestampMillis());
        assertSame("无数据是单例，别每次 new 一个", AltitudeReading.UNAVAILABLE,
                AltitudeReading.meterAltitude(Double.NaN, AltitudeReading.SOURCE_GPS, 1L));
    }

    @Test
    public void sourceNamesAreChinesAndEmptyWhenUnavailable() {
        assertEquals("GPS", AltitudeReading.fromGps(100.0, 1L).sourceName());
        assertEquals("气压计", AltitudeReading.fromBarometer(100.0, 1L).sourceName());
        assertEquals("不可用时不编一个来源出来", "", AltitudeReading.UNAVAILABLE.sourceName());
    }

    @Test
    public void infiniteAltitudeIsTreatedAsUnavailable() {
        assertFalse("无穷大海拔是坏数据，不是有效读数",
                AltitudeReading.meterAltitude(Double.POSITIVE_INFINITY,
                        AltitudeReading.SOURCE_GPS, 1L).hasAltitude());
    }

    @Test
    public void unknownSourceCodeIsNormalisedToNone() {
        AltitudeReading reading = AltitudeReading.meterAltitude(100.0, 99, 1L);
        assertTrue("米数有效就是有效读数", reading.hasAltitude());
        assertEquals("来历不明的来源码归为 NONE，不冒充 GPS",
                AltitudeReading.SOURCE_NONE, reading.source());
    }

    @Test
    public void equalityComparesValueSourceAndTimestamp() {
        AltitudeReading gpsA = AltitudeReading.fromGps(100.0, 5L);
        AltitudeReading gpsB = AltitudeReading.fromGps(100.0, 5L);
        assertEquals("同值同源同时刻必须相等", gpsA, gpsB);
        assertEquals("hashCode 必须跟着走", gpsA.hashCode(), gpsB.hashCode());

        assertNotEquals("数值不同不相等", gpsA, AltitudeReading.fromGps(101.0, 5L));
        assertNotEquals("时刻不同不相等", gpsA, AltitudeReading.fromGps(100.0, 6L));
        assertNotEquals("来源不同不相等", gpsA,
                AltitudeReading.fromBarometer(100.0, 5L));
        assertNotEquals("有数据不等于无数据", gpsA, AltitudeReading.UNAVAILABLE);
        assertEquals("两个无数据永远相等", AltitudeReading.UNAVAILABLE,
                AltitudeReading.meterAltitude(Double.NaN, 0, 0L));
        assertFalse("不许等于 null 或别的类型", gpsA.equals(null));
        assertTrue("自己等于自己", gpsA.equals(gpsA));
    }

    @Test
    public void toStringSaysWhatItIs() {
        assertTrue(AltitudeReading.UNAVAILABLE.toString().contains("unavailable"));
        String text = AltitudeReading.fromGps(1234.0, 9L).toString();
        assertTrue("toString 要带数值，实际 " + text, text.contains("1234.0"));
        assertTrue("toString 要带来源，实际 " + text, text.contains("GPS"));
    }
}
