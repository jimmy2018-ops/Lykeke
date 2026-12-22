package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>修的是什么</b>：用户实报「车载天气文字显示不完整」。真因有三层，全部是
 * 「固定单位撞上高密度矮卡片」的算术，因此都能在 JVM 里逐值钉死：
 * <ol>
 *   <li>字号是固定 sp——480dpi 上换算成 42px，而卡片只有 110px 高；</li>
 *   <li>图标是固定 dp——64dp = 192px，<b>比整张卡还高</b>，把布局撑破；</li>
 *   <li>徽章胶囊的 4dp 上下内边距 = 24px，徽章段只有 32px 时吃掉四分之三。</li>
 * </ol>
 *
 * <p>实测取证（API 19 模拟器，{@code wm density 480}）：{@code uiautomator dump} 里
 * 「车载天气」的 bounds 是 {@code [78,307][246,308]}——高 <b>1 px</b>，
 * 而天气图的 ImageView 是 {@code [292,169][484,361]}，整块越出卡片 100+px。
 */
public class WeatherCardFitTest {

    /** 项目硬下限 10sp 在 480dpi 下的像素值（sp 与 dp 同屏同密度，10dp = 30px）。 */
    private static final float FLOOR_480 = 30f;

    /** 14sp 在 480dpi 下的像素值（14dp = 42px）。 */
    private static final float BASE_480 = 42f;

    // ---------------- 字号 ----------------

    /**
     * 空间够用时原样返回基准：正常屏（160~320dpi）上一行字放得下，结果与改动前逐像素一致。
     */
    @Test
    public void textKeepsTheBaseSizeWhenItFits() {
        // 320dpi：徽章段约 100px，一行 14sp = 37px，上限 100*0.56 = 56 > 37
        assertEquals("放得下就该用设计字号", 37f,
                WeatherCardFit.textPx(100, 37f, 10f), 0.01f);
        // 160dpi：段高 80px，基准 14px
        assertEquals(14f, WeatherCardFit.textPx(80, 14f, 10f), 0.01f);
    }

    /** 段高一变小就按预算收缩，收缩后「一行字」确实放得下。 */
    @Test
    public void textShrinksWhenTheSectionIsShort() {
        int section = 55;
        float px = WeatherCardFit.textPx(section, BASE_480, FLOOR_480);
        assertTrue("必须比基准小（否则又会被裁）", px < BASE_480);
        assertTrue("收缩后一行字必须放得进这一段",
                WeatherCardFit.lineHeightPx(px) <= section + 0.01f);
    }

    /** 收缩有底线：不许低于传入的绝对下限（项目口径 10sp）。 */
    @Test
    public void textNeverGoesBelowTheReadableFloor() {
        float px = WeatherCardFit.textPx(5, BASE_480, FLOOR_480);
        assertEquals("再挤也不许低于可读下限", FLOOR_480, px, 0.01f);
    }

    /** 下限比「基准的 40%」更高时取更严格的那个（两条兜底同时生效）。 */
    @Test
    public void theStricterOfTwoFloorsWins() {
        // 基准 42 的 40% = 16.8，下限 30 → 取 30
        assertEquals(30f, WeatherCardFit.textPx(1, BASE_480, FLOOR_480), 0.01f);
        // 基准 100 的 40% = 40，下限 10 → 取 40
        assertEquals(40f, WeatherCardFit.textPx(1, 100f, 10f), 0.01f);
    }

    /** 还没量过（段高 ≤ 0）时按基准，不提前缩小。 */
    @Test
    public void unmeasuredSectionsKeepTheBaseSize() {
        assertEquals(BASE_480, WeatherCardFit.textPx(0, BASE_480, FLOOR_480), 0.01f);
        assertEquals(BASE_480, WeatherCardFit.textPx(-5, BASE_480, FLOOR_480), 0.01f);
    }

    /** 非法基准不许算出 NaN / 负数。 */
    @Test
    public void degenerateBasesAreTolerated() {
        assertEquals(30f, WeatherCardFit.textPx(100, 0f, 30f), 0.01f);
        assertEquals(30f, WeatherCardFit.textPx(100, Float.NaN, 30f), 0.01f);
    }

    // ---------------- 段高 ----------------

    /** 三段权重按 1 : 1.4 : 1 分，三段之和不超过内容区高度。 */
    @Test
    public void sectionHeightsFollowTheLayoutWeights() {
        int content = 340;
        int clock = WeatherCardFit.sectionHeight(content, WeatherCardFit.WEIGHT_CLOCK);
        int value = WeatherCardFit.sectionHeight(content, WeatherCardFit.WEIGHT_VALUE);
        int badge = WeatherCardFit.sectionHeight(content, WeatherCardFit.WEIGHT_BADGE);

        assertTrue("数值段该比另两段高", value > clock);
        assertEquals("时钟段与徽章段同权重", clock, badge);
        assertTrue("三段之和不超过内容区",
                clock + value + badge <= content + 2);      // ±1 的取整误差
    }

    /** 权重之和与三段定义自洽（防止有人改了权重却忘了改总量）。 */
    @Test
    public void totalWeightMatchesTheThreeSections() {
        assertEquals(WeatherCardFit.WEIGHT_CLOCK + WeatherCardFit.WEIGHT_VALUE
                        + WeatherCardFit.WEIGHT_BADGE,
                WeatherCardFit.TOTAL_WEIGHT, 0.0001f);
    }

    /** 退化输入：非正内容高 / 非正权重都返回 0，不抛异常。 */
    @Test
    public void degenerateSectionInputsReturnZero() {
        assertEquals(0, WeatherCardFit.sectionHeight(0, 1f));
        assertEquals(0, WeatherCardFit.sectionHeight(-10, 1f));
        assertEquals(0, WeatherCardFit.sectionHeight(100, 0f));
        assertEquals(0, WeatherCardFit.sectionHeight(100, -1f));
    }

    // ---------------- 行高换算 ----------------

    /** 行高系数要留够：一行字实际吃掉的比字号本身高（中文字形 + font padding）。 */
    @Test
    public void lineHeightIsTallerThanTheFontSize() {
        assertTrue("一行必须比字号本身高", WeatherCardFit.LINE_HEIGHT_FACTOR > 1f);
        assertTrue("也不该夸张到两倍", WeatherCardFit.LINE_HEIGHT_FACTOR < 2f);
        assertEquals(27f, WeatherCardFit.lineHeightPx(20f), 0.01f);
    }

    /** 非正字号返回 0。 */
    @Test
    public void degenerateLineHeightReturnsZero() {
        assertEquals(0f, WeatherCardFit.lineHeightPx(0f), 0f);
        assertEquals(0f, WeatherCardFit.lineHeightPx(-3f), 0f);
    }

    // ---------------- 徽章胶囊内边距 ----------------

    /** 空间够时保留设计内边距（正常屏观感不变）。 */
    @Test
    public void capsulePaddingKeepsTheDesignedValueWhenThereIsRoom() {
        // 徽章段 100px、一行 37px，余量 63 → 一半 31.5 > 设计值 10
        assertEquals(10, WeatherCardFit.verticalPaddingPx(100, 10f, 28f));
    }

    /**
     * 空间不够时按余量压薄——这是「车载天气只剩 1px」那一条的直接修法。
     */
    @Test
    public void capsulePaddingShrinksWhenTheSectionIsTight() {
        // 480dpi：徽章段 55px、一行 42px、设计内边距 24px
        int vertical = WeatherCardFit.verticalPaddingPx(55, 24f, 31f);
        assertTrue("必须比设计值小", vertical < 24);
        assertTrue("必须还给文字留出位置",
                vertical * 2 + WeatherCardFit.lineHeightPx(31f) <= 55 + 1);
    }

    /** 连一行字都放不下时内边距清零（全部让给文字，或交给上层的让位逻辑）。 */
    @Test
    public void capsulePaddingGoesToZeroWhenEvenOneLineDoesNotFit() {
        assertEquals(0, WeatherCardFit.verticalPaddingPx(10, 24f, 31f));
    }

    /** 退化输入不抛异常。 */
    @Test
    public void degeneratePaddingInputsReturnZero() {
        assertEquals(0, WeatherCardFit.verticalPaddingPx(0, 10f, 20f));
        assertEquals(0, WeatherCardFit.verticalPaddingPx(100, 0f, 20f));
        assertEquals(0, WeatherCardFit.verticalPaddingPx(100, -1f, 20f));
    }

    // ---------------- 徽章行让位 ----------------

    /** 徽章行放得下时保留「详情」按钮。 */
    @Test
    public void badgeRowKeepsTheDetailButtonWhenItFits() {
        // 段高 100，一行 37 → 37 + 2*2 = 41 ≤ 100
        assertTrue(WeatherCardFit.badgeRowFits(100, 28f));
    }

    /** 徽章行挤到放不下一行字 + 最小内边距时，按钮让位。 */
    @Test
    public void badgeRowDropsTheDetailButtonWhenItIsTooTight() {
        // 段高 20，一行 37 → 37 + 4 > 20
        assertFalse(WeatherCardFit.badgeRowFits(20, 28f));
    }

    /** 还没量过（≤0）时按放得下处理，不提前摘掉按钮。 */
    @Test
    public void badgeRowAssumesItFitsBeforeMeasuring() {
        assertTrue(WeatherCardFit.badgeRowFits(0, 28f));
        assertTrue(WeatherCardFit.badgeRowFits(-3, 28f));
    }

    /** 最小内边距是个合理的正数（不许是 0，否则胶囊会贴住字）。 */
    @Test
    public void minimumCapsulePaddingIsSensible() {
        assertTrue(WeatherCardFit.MIN_CAPSULE_PADDING_PX > 0);
        assertTrue(WeatherCardFit.MIN_CAPSULE_PADDING_PX <= 4);
    }

    /** 预算比例的取值守卫：大于 0 且小于 1（不能整段占满，得给别的留位置）。 */
    @Test
    public void lineBudgetStaysInTheUnitRange() {
        assertTrue(WeatherCardFit.LINE_BUDGET > 0.2f);
        assertTrue(WeatherCardFit.LINE_BUDGET < 1f);
    }
}
