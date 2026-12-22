package com.lykeke.launcher.altitude;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>验的是派单 §1.2 第 2 条与 §4 第 4 条：公式必须对得上国际标准大气，
 * 且三条锚点（1013.25 → 0 m、850 → 1457 m、700 → 3013 m）逐个钉死。
 * 容差取 ±2 m：公式常数本身是 ISA 的近似值（5.255 是 R·L/g 的取整），
 * 用 0.01 m 的容差只会把「常数对不对」变成「常数后面还有几位」的游戏。
 *
 * <p>另一半验的是「量程校验」：领克车上那一类气压传感器是胎压（约 2500 hPa）
 * 与冷媒（10000~25000 hPa），不是大气压计（约 1000 hPa）。
 * 把 2500 hPa 硬代进公式会算出 −8312 米——所以这类读数必须在进公式之前被挡住。
 */
public class BarometricAltitudeTest {

    /** 锚点容差，米。ISA 常数的取整误差在这个量级以内。 */
    private static final double TOLERANCE_M = 2.0;

    // ---------------- 1. 三条锚点（派单点名） ----------------

    @Test
    public void standardSeaLevelPressureIsZeroMeters() {
        assertEquals("派单锚点一：1013.25 hPa 必须正好是 0 米",
                0.0, BarometricAltitude.altitudeMeters(1013.25), 0.01);
    }

    @Test
    public void eightHundredFiftyHpaIsAbout1457Meters() {
        assertEquals("派单锚点二：850 hPa ≈ 1457 米（约 1500 m 高空）",
                1457.0, BarometricAltitude.altitudeMeters(850.0), TOLERANCE_M);
    }

    @Test
    public void sevenHundredHpaIsAbout3013Meters() {
        assertEquals("派单锚点三：700 hPa ≈ 3013 米（约 3000 m 高原）",
                3013.0, BarometricAltitude.altitudeMeters(700.0), TOLERANCE_M);
    }

    // ---------------- 2. 单调性与方向 ----------------

    @Test
    public void lowerPressureAlwaysMeansHigherAltitude() {
        double previous = Double.NEGATIVE_INFINITY;
        for (double hpa = 1050.0; hpa >= 300.0; hpa -= 50.0) {
            double meters = BarometricAltitude.altitudeMeters(hpa);
            assertFalse("量程内每一点都该算出数：" + hpa, Double.isNaN(meters));
            assertTrue("气压越低海拔越高：" + hpa + " → " + meters, meters > previous);
            previous = meters;
        }
    }

    @Test
    public void aThousandHpaIsSlightlyAboveSeaLevel() {
        double meters = BarometricAltitude.altitudeMeters(1000.0);
        assertTrue("1000 hPa 比标准海平面低一点点的气压，应在 100~130 米："
                + meters, meters > 100.0 && meters < 130.0);
    }

    @Test
    public void seaLevelIsNeverReportedAsZeroForAnUnmeasuredPressure() {
        // 反向守：NaN 不许被当成「海平面」算出 0 米
        assertTrue("NaN 气压必须返回 NaN，不许变成 0 米",
                Double.isNaN(BarometricAltitude.altitudeMeters(Double.NaN)));
    }

    // ---------------- 3. 量程校验：挡住胎压 / 冷媒 ----------------

    @Test
    public void tirePressureRangeIsRejected() {
        assertFalse("胎压约 2500 hPa，不是大气压", BarometricAltitude.isPlausible(2500.0));
        assertTrue("2500 hPa 必须算不出海拔，而不是算出 -8312 米",
                Double.isNaN(BarometricAltitude.altitudeMeters(2500.0)));
    }

    @Test
    public void acRefrigerantPressureRangeIsRejected() {
        assertFalse("空调冷媒 10~25 bar = 10000~25000 hPa，更不可能是大气压",
                BarometricAltitude.isPlausible(15000.0));
        assertTrue(Double.isNaN(BarometricAltitude.altitudeMeters(15000.0)));
    }

    @Test
    public void plausibleWindowCoversTheRealAtmosphere() {
        assertTrue("珠峰顶约 340 hPa，必须算得出", BarometricAltitude.isPlausible(340.0));
        assertTrue("死海沿岸约 1060 hPa，必须算得出", BarometricAltitude.isPlausible(1060.0));
        assertFalse("300 hPa 以下不是地面大气压", BarometricAltitude.isPlausible(299.9));
        assertFalse("1100 hPa 以上必然不是大气压", BarometricAltitude.isPlausible(1100.1));
        assertTrue("边界值本身算在量程内（闭区间）", BarometricAltitude.isPlausible(300.0));
        assertTrue("边界值本身算在量程内（闭区间）", BarometricAltitude.isPlausible(1100.0));
    }

    @Test
    public void zeroAndNegativePressureAreNotAltitude() {
        assertTrue("0 hPa 是真空，不是海平面", Double.isNaN(BarometricAltitude.altitudeMeters(0.0)));
        assertTrue("负压读数同样不可信", Double.isNaN(BarometricAltitude.altitudeMeters(-5.0)));
    }

    // ---------------- 4. 校准：反解当天海平面气压 ----------------

    @Test
    public void calibrationRoundTripsThroughTheFormula() {
        // 真实高度 500 m 处测得 950 hPa，反解出的海平面气压代回去必须还得到 500 m
        double seaLevel = BarometricAltitude.seaLevelPressureFor(950.0, 500.0);
        assertFalse("正常样本必须能反解出校准值", Double.isNaN(seaLevel));
        assertEquals("反解值代回公式必须复现原始高度",
                500.0, BarometricAltitude.altitudeMeters(950.0, seaLevel), 0.5);
    }

    @Test
    public void calibrationAtSeaLevelStaysAtTheMeasuredPressure() {
        double seaLevel = BarometricAltitude.seaLevelPressureFor(1013.25, 0.0);
        assertEquals("在海平面校准，反解值就该等于读数本身",
                1013.25, seaLevel, 0.01);
    }

    @Test
    public void absurdCalibrationSampleIsRejected() {
        // GPS 跳了一下说在 3000 m，而气压计读的是 2500 hPa（胎压）——必须拒绝
        assertTrue("胎压 + 高海拔这种样本反解出的 p0 会离谱到天际，必须拒绝",
                Double.isNaN(BarometricAltitude.seaLevelPressureFor(2500.0, 3000.0)));
        assertTrue("反解值超出 900~1100 hPa 窗口的一律不可信",
                Double.isNaN(BarometricAltitude.seaLevelPressureFor(1013.25, 20000.0)));
        assertTrue("NaN 海拔样本不可信",
                Double.isNaN(BarometricAltitude.seaLevelPressureFor(1013.25, Double.NaN)));
    }

    @Test
    public void customSeaLevelPressureShiftsTheWholeCurve() {
        double standard = BarometricAltitude.altitudeMeters(900.0);
        double highPressureDay = BarometricAltitude.altitudeMeters(900.0, 1030.0);
        assertTrue("海平面气压报得更高时，同一个 900 hPa 读数说明我们爬得更高："
                + standard + " vs " + highPressureDay, highPressureDay > standard);
    }

    @Test
    public void customSeaLevelPressureIsAlsoRangeChecked() {
        assertTrue("海平面气压本身也得在量程内",
                Double.isNaN(BarometricAltitude.altitudeMeters(900.0, 2500.0)));
        assertTrue("NaN 海平面气压不可信",
                Double.isNaN(BarometricAltitude.altitudeMeters(900.0, Double.NaN)));
    }

    @Test
    public void constantsAreTheTextbookOnes() {
        assertEquals("标准海平面气压", 1013.25, BarometricAltitude.SEA_LEVEL_HPA, 0.001);
        assertEquals("ISA 高度尺度常数", 44330.0, BarometricAltitude.SCALE_METERS, 0.001);
        assertEquals("ISA 指数分母", 5.255, BarometricAltitude.INVERSE_EXPONENT, 0.0005);
    }
}
