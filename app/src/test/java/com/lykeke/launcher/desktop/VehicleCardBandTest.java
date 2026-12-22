package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.designer.IDesignerController;

import org.junit.Test;

/**
 *
 * 不能只改覆盖层上那个小标签。这里用纯算术把「格数不同 → 宽度确实不同」钉死，
 * 真机截图另行佐证。
 *
 * 算术层面就在这里钉死（真机再并排比一次）。
 *
 * <p>只验 {@link VehicleCardBand#widthsPx(int[], int, int)} /
 * {@link VehicleCardBand#widthsPx(int[], int[], int, int)} /
 * {@link VehicleCardBand#leftsPx(int[], int[], int, int)}，不碰 View。
 */
public class VehicleCardBandTest {

    /** 1024 宽车机扣掉左右各 14dp 内边距。 */
    private static final int BAND_WIDTH = 1024 - 28;
    /** 卡间距 10dp（密度 1 时 = 10px）。 */
    private static final int GAP = 10;

    private static int[] one(int span) {
        return VehicleCardBand.widthsPx(new int[]{span}, BAND_WIDTH, GAP);
    }

    // ---------------- 1. 旧三档在新网格里的换算 ----------------

    /**
     * 旧三档 → 新格数：1×1 → 2 格、2×1 → 4 格、2×2 → 6 格。
     *
     * <p>比例是 2 倍（旧带 3 格、新带 6 格），所以 1/3 屏与 2/6 屏是同一段像素。
     */
    @Test
    public void legacySizesMapToTwoFourSixCells() {
        assertEquals("1×1 占 2 格", 2,
                com.lykeke.launcher.designer.TileConfig.spanOfSize(IDesignerController.SIZE_SMALL));
        assertEquals("2×1 占 4 格", 4,
                com.lykeke.launcher.designer.TileConfig.spanOfSize(IDesignerController.SIZE_WIDE));
        assertEquals("2×2 占 6 格（整行）", 6,
                com.lykeke.launcher.designer.TileConfig.spanOfSize(IDesignerController.SIZE_LARGE));
    }

    @Test
    public void illegalSizeFallsBackToWholeRow() {
        assertEquals("非法档回落整行，与读坏配置时「宁大不小」一致",
                VehicleCardBand.BAND_CELLS,
                com.lykeke.launcher.designer.TileConfig.spanOfSize(0));
        assertEquals(VehicleCardBand.BAND_CELLS,
                com.lykeke.launcher.designer.TileConfig.spanOfSize(99));
    }

    // ---------------- 2. 旧档视觉零变化（本轮第一验收项） ----------------

    /**
     *
     * 2×2 是整行。新算法按 6 格均分、旧档占 2/4/6 格，算出来必须一模一样。
     * 这条断了，老用户升级就会看到卡片变宽或变窄。
     */
    @Test
    public void legacyWidthsArePixelIdenticalToThreeCellBand() {
        assertEquals("1×1 = 整行 1/3，与早期迭代相同", BAND_WIDTH / 3, one(2)[0], 1);
        assertEquals("2×1 = 整行 2/3，与早期迭代相同", BAND_WIDTH * 2 / 3, one(4)[0], 1);
        assertEquals("2×2 = 整行，与早期迭代相同", BAND_WIDTH, one(6)[0], 1);
    }

    /**
     *
     * 「带内可用宽度 996、间距 10」，算出来的相对坐标必须是 0 与 503、宽 493。
     */
    @Test
    public void twoLargeCardsStillCompressToHalfEach() {
        int[] spans = {6, 6};
        int[] widths = VehicleCardBand.widthsPx(spans, BAND_WIDTH, GAP);
        int[] lefts = VehicleCardBand.leftsPx(new int[]{0, 6}, spans, BAND_WIDTH, GAP);

        assertEquals("各占一半（早期迭代就是 50% / 50%）", widths[0], widths[1], 1);
        assertTrue("总宽不得溢出", widths[0] + widths[1] + GAP <= BAND_WIDTH);
        assertEquals("第一张从带首开始", 0, lefts[0]);
        assertEquals("第二张紧跟第一张 + 一个间距（不能因为取整误差叠上去）",
                widths[0] + GAP, lefts[1]);
    }

    /**
     * 相邻两张卡的间距必须<b>永远正好</b>是 {@code gapPx}。
     *
     * <p>这条是本轮真机验出来的坑：左边缘若按「格号 × 一格宽」直接乘，格宽的取整误差会
     * 随格号放大，实测第 3 格差 1 像素，两张卡就叠在一起了。逐张累加才对。
     */
    @Test
    public void adjacentCardsAlwaysKeepExactlyOneGap() {
        int[][] cases = {
                {0, 6}, {0, 4, 4}, {0, 2, 4}, {0, 1, 5}, {0, 3},
        };
        for (int[] starts : cases) {
            int[] widths = VehicleCardBand.widthsPx(starts, sameSpans(starts), BAND_WIDTH, GAP);
            int[] lefts = VehicleCardBand.leftsPx(starts, sameSpans(starts), BAND_WIDTH, GAP);
            for (int i = 1; i < lefts.length; i++) {
                assertEquals("相邻两张之间必须正好一个间距，起点 " + java.util.Arrays.toString(starts)
                                + " 第 " + i + " 张",
                        widths[i - 1] + GAP, lefts[i] - lefts[i - 1]);
            }
        }
    }

    /** 每张卡占的格数（按相邻起点差算，用于上面那条间距测试）。 */
    private static int[] sameSpans(int[] starts) {
        int[] spans = new int[starts.length];
        for (int i = 0; i < starts.length; i++) {
            spans[i] = i + 1 < starts.length ? starts[i + 1] - starts[i] : 2;
        }
        return spans;
    }

    // ---------------- 3. 6 档宽度必须分得开 ----------------

    /** 只有一张卡时，1~6 格给出 6 个严格递增的宽度。 */
    @Test
    public void sixSpansProduceSixIncreasingWidths() {
        int previous = -1;
        for (int span = 1; span <= 6; span++) {
            int width = one(span)[0];
            assertTrue("占 " + span + " 格的宽度必须比上一档更宽", width > previous);
            previous = width;
        }
        assertEquals("占 1 格 = 整行 1/6", BAND_WIDTH / 6, one(1)[0], 1);
        assertTrue("1 格与 6 格的差必须肉眼明显", one(6)[0] - one(1)[0] > 700);
    }

    /** 占 1 格时右边必须留出大片空白，否则用户看不出格数变了。 */
    @Test
    public void singleNarrowCardLeavesTheRightSideEmpty() {
        int narrow = one(1)[0];

        assertTrue("1 格右侧必须留出大片空白", BAND_WIDTH - narrow >= BAND_WIDTH * 2 / 3);
    }

    // ---------------- 4. 位置：格号 → 左边缘 ----------------

    /**
     * 同一张卡放在第 1 / 3 / 5 格，左边缘必须单调右移，且差值约等于 2 格宽。
     *
     * <p>这条对应验收项「位置真的能拖到任意格」。
     */
    @Test
    public void startsFollowTheColumnNumber() {
        int[] spans = {2};
        int[] first = VehicleCardBand.leftsPx(new int[]{0}, spans, BAND_WIDTH, GAP);
        int[] third = VehicleCardBand.leftsPx(new int[]{2}, spans, BAND_WIDTH, GAP);
        int[] fifth = VehicleCardBand.leftsPx(new int[]{4}, spans, BAND_WIDTH, GAP);

        assertEquals("第 1 格起步就是 0", 0, first[0]);
        assertTrue("第 3 格必须比第 1 格更右", third[0] > first[0]);
        assertTrue("第 5 格必须比第 3 格更右", fifth[0] > third[0]);
        int cell = BAND_WIDTH / 6;
        assertEquals("第 1 → 第 3 格差 2 格宽", cell * 2, third[0] - first[0], 2);
        assertEquals("第 3 → 第 5 格差 2 格宽", cell * 2, fifth[0] - third[0], 2);
    }

    // ---------------- 5. 碰撞：不叠卡 ----------------

    /**
     * 第二张拖到第一张的格子上：必须被让到第一张右边，不能叠住。
     *
     * <p>这是验收项「碰撞不叠卡」的算术依据。
     */
    @Test
    public void collidingCardIsPushedRightInsteadOfOverlapping() {
        int[] cols = {0, 0};                 // 两张都想要第 1 格
        int[] spans = {2, 2};
        int[] resolved = com.lykeke.launcher.designer.CardGrid.resolveCols(cols, spans);
        int[] lefts = VehicleCardBand.leftsPx(resolved, spans, BAND_WIDTH, GAP);
        int[] widths = VehicleCardBand.widthsPx(resolved, spans, BAND_WIDTH, GAP);

        assertEquals("第一张留在第 1 格", 0, resolved[0]);
        assertEquals("第二张被推到第一张右边（0 + 2 格）", 2, resolved[1]);
        assertTrue("第二张的左边缘必须在第一张右边缘之后",
                lefts[1] >= lefts[0] + widths[0]);
    }

    @Test
    public void autoColumnsPackTightly() {
        int[] cols = {-1, -1};
        int[] spans = {4, 2};
        int[] resolved = com.lykeke.launcher.designer.CardGrid.resolveCols(cols, spans);

        assertEquals(0, resolved[0]);
        assertEquals("第二张紧接第一张右边", 4, resolved[1]);
    }

    // ---------------- 6. 边界 ----------------

    @Test
    public void unknownWidthYieldsZeros() {
        assertEquals(0, VehicleCardBand.widthsPx(new int[]{6}, 0, GAP)[0]);
        assertEquals(0, VehicleCardBand.widthsPx(new int[]{6}, -100, GAP)[0]);
    }

    @Test
    public void emptyInputYieldsEmptyArray() {
        assertEquals(0, VehicleCardBand.widthsPx(new int[0], BAND_WIDTH, GAP).length);
        assertEquals(0, VehicleCardBand.widthsPx(null, BAND_WIDTH, GAP).length);
    }

    @Test
    public void tooNarrowNeverProducesNegativeWidths() {
        int[] widths = VehicleCardBand.widthsPx(new int[]{1, 2, 3}, 20, GAP);

        assertEquals(3, widths.length);
        for (int width : widths) {
            assertTrue("窄到放不下也不能给负宽度", width >= 0);
        }
    }

    /** 三张卡各自设成 1/2/3 格时，宽度严格递增（混排仍分得开）。 */
    @Test
    public void mixedSpansKeepTheirRatios() {
        int[] widths = VehicleCardBand.widthsPx(new int[]{1, 2, 3}, BAND_WIDTH, GAP);

        assertTrue("1 格 < 2 格", widths[0] < widths[1]);
        assertTrue("2 格 < 3 格", widths[1] < widths[2]);
    }
}
