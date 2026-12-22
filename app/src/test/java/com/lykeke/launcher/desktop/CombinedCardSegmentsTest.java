package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>测的是「哪几段进卡、每段多宽」</b>：这两条错了，用户看到的分别是
 * 「一张卡上三个 --」与「最长那段被裁成省略号」。缺段让位、权重归一、
 * 未知种类兜底四条边界都在这里钉住。
 */
public class CombinedCardSegmentsTest {

    // ---------------- 1. 编排顺序 ----------------

    /** 出厂顺序：时间 → 天气 → 里程（与入参顺序无关）。 */
    @Test
    public void arrangeFollowsDefaultOrder() {
        List<CombinedCardSegments.Segment> input = Arrays.asList(
                seg(CombinedCardSegments.SEGMENT_MILEAGE, "12 345 km"),
                seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"),
                seg(CombinedCardSegments.SEGMENT_WEATHER, "晴 22℃"));
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(input);
        assertEquals(3, arranged.size());
        assertEquals(CombinedCardSegments.SEGMENT_CLOCK, arranged.get(0).kind());
        assertEquals(CombinedCardSegments.SEGMENT_WEATHER, arranged.get(1).kind());
        assertEquals(CombinedCardSegments.SEGMENT_MILEAGE, arranged.get(2).kind());
    }

    /** 没数据的段（主读数为空）不进清单，其余段顺序不变。 */
    @Test
    public void segmentsWithoutValueAreDropped() {
        List<CombinedCardSegments.Segment> input = Arrays.asList(
                seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"),
                seg(CombinedCardSegments.SEGMENT_WEATHER, ""),
                seg(CombinedCardSegments.SEGMENT_MILEAGE, "12 345 km"));
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(input);
        assertEquals(2, arranged.size());
        assertEquals(CombinedCardSegments.SEGMENT_CLOCK, arranged.get(0).kind());
        assertEquals(CombinedCardSegments.SEGMENT_MILEAGE, arranged.get(1).kind());
    }

    /** 未知种类不进清单（组合卡只认登记过的三种）。 */
    @Test
    public void unknownKindsAreIgnored() {
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(
                Arrays.asList(seg("battery", "80%"), seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24")));
        assertEquals(1, arranged.size());
        assertEquals(CombinedCardSegments.SEGMENT_CLOCK, arranged.get(0).kind());
    }

    /** 同种类重复时只取第一段（权重表按种类查，两段同种会得到两个一样的权重）。 */
    @Test
    public void duplicateKindsKeepTheFirst() {
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(Arrays.asList(
                seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"),
                seg(CombinedCardSegments.SEGMENT_CLOCK, "09:24")));
        assertEquals(1, arranged.size());
        assertEquals("08:24", arranged.get(0).value());
    }

    /** null / 空表返回空清单。 */
    @Test
    public void nullAndEmptyYieldEmptyList() {
        assertEquals(0, CombinedCardSegments.arrange(null).size());
        assertEquals(0, CombinedCardSegments.arrange(new ArrayList<CombinedCardSegments.Segment>()).size());
    }

    /** 清单里混着 null 项时不崩。 */
    @Test
    public void nullEntryIsSkipped() {
        List<CombinedCardSegments.Segment> input = new ArrayList<CombinedCardSegments.Segment>();
        input.add(null);
        input.add(seg(CombinedCardSegments.SEGMENT_WEATHER, "晴"));
        assertEquals(1, CombinedCardSegments.arrange(input).size());
    }

    // ---------------- 2. 权重 ----------------

    /** 权重与编排结果一一对应：时间 2 / 天气 2 / 里程 3。 */
    @Test
    public void weightsMatchEachSegment() {
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(Arrays.asList(
                seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"),
                seg(CombinedCardSegments.SEGMENT_WEATHER, "晴 22℃"),
                seg(CombinedCardSegments.SEGMENT_MILEAGE, "12 345 km")));
        int[] weights = CombinedCardSegments.weightsOf(arranged);
        assertEquals(3, weights.length);
        assertEquals(2, weights[0]);
        assertEquals(2, weights[1]);
        assertEquals(3, weights[2]);
    }

    /** 里程那一行最长，权重必须最大（否则最长的段被裁）。 */
    @Test
    public void mileageHasTheLargestWeight() {
        assertTrue(CombinedCardSegments.weightOf(CombinedCardSegments.SEGMENT_MILEAGE)
                > CombinedCardSegments.weightOf(CombinedCardSegments.SEGMENT_CLOCK));
        assertTrue(CombinedCardSegments.weightOf(CombinedCardSegments.SEGMENT_MILEAGE)
                > CombinedCardSegments.weightOf(CombinedCardSegments.SEGMENT_WEATHER));
    }

    /** 未知种类给 1（至少占一格，不返回 0 让它彻底消失）。 */
    @Test
    public void unknownKindHasUnitWeight() {
        assertEquals(1, CombinedCardSegments.weightOf("nope"));
        assertEquals(1, CombinedCardSegments.weightOf(null));
    }

    /** 空清单的重量表也是空的。 */
    @Test
    public void emptyWeightsForEmptyList() {
        assertEquals(0, CombinedCardSegments.weightsOf(null).length);
        assertEquals(0, CombinedCardSegments.weightsOf(new ArrayList<CombinedCardSegments.Segment>()).length);
    }

    // ---------------- 3. 够不够叫「组合」 ----------------

    /** 两段以上才叫组合卡（只有一段就是一张普通卡）。 */
    @Test
    public void combinedNeedsAtLeastTwoSegments() {
        assertFalse(CombinedCardSegments.isCombined(null));
        assertFalse(CombinedCardSegments.isCombined(
                Arrays.asList(seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"))));
        assertTrue(CombinedCardSegments.isCombined(Arrays.asList(
                seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"),
                seg(CombinedCardSegments.SEGMENT_WEATHER, "晴"))));
    }

    // ---------------- 4. 读数 ----------------

    /** 单段读数：有副读数时拼起来，没有时就是主读数。 */
    @Test
    public void segmentLineCombinesValueAndCaption() {
        assertEquals("晴 22℃ · 微风",
                new CombinedCardSegments.Segment(CombinedCardSegments.SEGMENT_WEATHER,
                        "晴 22℃", "微风").line());
        assertEquals("08:24",
                new CombinedCardSegments.Segment(CombinedCardSegments.SEGMENT_CLOCK,
                        "08:24", null).line());
    }

    /** null 主 / 副读数变成空串，不会把 "null" 念出来。 */
    @Test
    public void nullTextBecomesEmpty() {
        CombinedCardSegments.Segment segment = new CombinedCardSegments.Segment(
                CombinedCardSegments.SEGMENT_CLOCK, null, null);
        assertEquals("", segment.value());
        assertEquals("", segment.caption());
        assertFalse(segment.hasValue());
        assertEquals("", segment.line());
    }

    /** 整卡读数：各段用分隔符连起来。 */
    @Test
    public void cardLineJoinsAllSegments() {
        List<CombinedCardSegments.Segment> arranged = CombinedCardSegments.arrange(Arrays.asList(
                seg(CombinedCardSegments.SEGMENT_CLOCK, "08:24"),
                seg(CombinedCardSegments.SEGMENT_WEATHER, "晴 22℃")));
        String line = CombinedCardSegments.lineOf(arranged);
        assertTrue(line.contains("08:24"));
        assertTrue(line.contains("晴 22℃"));
        assertTrue("两段之间要有分隔符", line.contains("｜"));
    }

    /** 空清单的整卡读数是空串。 */
    @Test
    public void emptyCardLineIsEmpty() {
        assertEquals("", CombinedCardSegments.lineOf(null));
        assertEquals("", CombinedCardSegments.lineOf(new ArrayList<CombinedCardSegments.Segment>()));
    }

    /** 出厂顺序表覆盖三种登记过的种类。 */
    @Test
    public void defaultOrderCoversThreeKinds() {
        assertEquals(3, CombinedCardSegments.DEFAULT_ORDER.length);
        assertEquals(CombinedCardSegments.SEGMENT_CLOCK, CombinedCardSegments.DEFAULT_ORDER[0]);
    }

    private static CombinedCardSegments.Segment seg(String kind, String value) {
        return new CombinedCardSegments.Segment(kind, value, null);
    }
}
