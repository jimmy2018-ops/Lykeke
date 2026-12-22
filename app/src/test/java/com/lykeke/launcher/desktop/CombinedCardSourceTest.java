package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.mileage.MileageSnapshot;
import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>为什么这段值得单测</b>：它是「三份异构数据 → 分段清单」的唯一翻译点，
 * 而它的失败形态全是<b>肉眼看不出</b>的——某段多画一个 {@code --} 占位、
 * 某段明明有数据却没进来、总里程读不到时仍拼出「总 --km」。
 * 本类是零 Android 依赖的纯函数，逐条钉得死。
 */
public class CombinedCardSourceTest {

    private static Weather weather(String sky, Double tempC) {
        Weather w = new Weather();
        w.sky = sky;
        w.tempC = tempC;
        return w;
    }

    private static MileageSnapshot mileage(long total, long trip) {
        return new MileageSnapshot(total, trip, -1, -1, -1);
    }

    // ---------------- 1. 三段齐全 ----------------

    @Test
    public void allThreeSegmentsAreCollectedInFactoryOrder() {
        List<CombinedCardSegments.Segment> out = CombinedCardSource.of(
                "08:24", weather("多云", Double.valueOf(22)), mileage(12345, 67), null);

        assertEquals("三段都在", 3, out.size());
        assertEquals("出厂顺序：时间 → 天气 → 里程",
                CombinedCardSegments.SEGMENT_CLOCK, out.get(0).kind());
        assertEquals(CombinedCardSegments.SEGMENT_WEATHER, out.get(1).kind());
        assertEquals(CombinedCardSegments.SEGMENT_MILEAGE, out.get(2).kind());
        assertEquals("时间段主读数是时间本身", "08:24", out.get(0).value());
        assertEquals("天气段主读数是温度", "22°", out.get(1).value());
        assertEquals("天气段副读数是天空", "多云", out.get(1).caption());
        assertTrue("够两段就是组合卡", CombinedCardSegments.isCombined(out));
    }

    // ---------------- 2. 缺段让位，不画占位符 ----------------

    @Test
    public void missingTimeDropsTheSegment() {
        assertEquals(2, CombinedCardSource.of(null, weather("晴", Double.valueOf(20)),
                mileage(1, 2), null).size());
        assertEquals(2, CombinedCardSource.of("   ", weather("晴", Double.valueOf(20)),
                mileage(1, 2), null).size());
    }

    @Test
    public void missingTemperatureDropsTheWeatherSegment() {
        List<CombinedCardSegments.Segment> out = CombinedCardSource.of(
                "08:24", weather("多云", null), mileage(1, 2), null);

        assertEquals("温度为空 → 天气段整段不进卡（不画「--°」）", 2, out.size());
        assertEquals(CombinedCardSegments.SEGMENT_CLOCK, out.get(0).kind());
        assertEquals(CombinedCardSegments.SEGMENT_MILEAGE, out.get(1).kind());
    }

    @Test
    public void unavailableMileageDropsTheSegment() {
        List<CombinedCardSegments.Segment> out = CombinedCardSource.of(
                "08:24", weather("多云", Double.valueOf(22)),
                mileage(MileageSnapshot.UNKNOWN, 0), null);

        assertEquals("总里程 UNKNOWN → 里程段不进卡", 2, out.size());
    }

    @Test
    public void nullDataYieldsEmptyListNotCrash() {
        assertEquals(0, CombinedCardSource.of(null, null, null, null).size());
        assertFalse("一段都没有就不该显示组合卡",
                CombinedCardSegments.isCombined(CombinedCardSource.of(null, null, null, null)));
    }

    // ---------------- 3. 只有一段时整卡隐藏 ----------------

    @Test
    public void singleSegmentIsNotACombinedCard() {
        // 时间永远有（时钟一刷就有），所以「只有一段」是这个类最常产生的退化形态
        List<CombinedCardSegments.Segment> out =
                CombinedCardSource.of("08:24", null, null, null);

        assertEquals(1, out.size());
        assertFalse("只有一段时不是组合卡，宿主该整卡隐藏",
                CombinedCardSegments.isCombined(out));
    }

    // ---------------- 4. 文案不在这里重写 ----------------

    @Test
    public void mileageTextComesFromTheExistingMapper() {
        List<CombinedCardSegments.Segment> out = CombinedCardSource.of(
                null, null, mileage(12345, 67), null);

        assertEquals(1, out.size());
        // 无文案来源（纯 JVM）时 CardRowMapper 退回 ASCII 占位符——本类不自己拼字符串
        assertEquals("文案必须由 CardRowMapper 拼，不在本类重写",
                CardRowMapper.mileageText(null, 12345, 67, -1, -1, -1),
                out.get(0).value());
        assertTrue("里程段不带副读数", out.get(0).caption().isEmpty());
    }

    @Test
    public void mileageSegmentOnlyCarriesTotalAndTrip() {
        List<CombinedCardSegments.Segment> out = CombinedCardSource.of(
                null, null, new MileageSnapshot(12345, 67,
                        CardRowMapper.HANDBRAKE_LOCK, 80, CardRowMapper.ACC_RUN), null);

        String text = out.get(0).value();
        assertEquals("手刹 / 油量 / 点火三样不进组合卡（一眼扫过的卡放不下五行）",
                CardRowMapper.mileageText(null, 12345, 67, -1, -1, -1), text);
    }
}
