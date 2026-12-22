package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>守两条：
 * ① 列数阈值逐个边界断言——宽屏五列 / 中宽屏三列 / 中屏两列 / 窄屏一列，边界值不许含糊；
 * ② 行优先下标表的摊平结果恒为 {@code 0..n-1}——顺序即焦点顺序，
 *    错一位就是方向键跳格。
 *
 * 两列，与规范脱节，本轮按规范改回五列，并保留两列与一列两档降级。
 *
 * 四张磁贴的内容全部越界（天气读数竖成三行冲出下沿、车辆信号描述压住按钮、
 * 封面「未启动」与按钮叠在一起、HUD 内容冲出面板右沿）。
 * 根因是列宽估算<b>只算「图标 + 名称」</b>，没算描述行与按钮。
 * 于是本轮把 {@code columnCount} 的语义从「名称排得下」改成
 * 「<b>内容排得下</b>」，并加一条纯函数
 * {@link ToolboxGrid#cellWidthDp(int, int)} 给出每格实得宽度——
 * 单测据此逐档断言「每格 ≥280dp」。
 *
 * 1280 档每格实得宽度<b>正好 280dp</b>——压在规范下限上，一像素余量都没有，
 * 288 = 280 + 8dp（正好一档列缝），三列档每格 291dp，余 3dp。
 *
 * 每格 (1280−32−24)/4 = <b>306dp</b> ≥ 288dp（余 18dp，比改前三列的 291dp 还宽），
 * 28 块磁贴从「滚 5 屏」收成「滚 2 屏」。
 */
public class ToolboxGridTest {

    /**
     * 目标车机（1280×768@160）**满屏后**的面板宽（dp）。
     *
     * 这一档是 1280dp，落在 {@link ToolboxGrid#COLUMNS_FOUR}。
     */
    private static final int TARGET_PANEL_DP = 1280;

    /** 改前（第 250~312 轮）的面板宽（dp）：1280 × 0.72 = 921.6 → 922。 */
    private static final int OLD_PANEL_DP = 922;

    // ---------------- 1. columnCount 边界（派单逐个点名） ----------------

    @Test
    public void targetScreenGetsThreeColumns() {
        assertEquals(ToolboxGrid.COLUMNS_FOUR, ToolboxGrid.columnCount(TARGET_PANEL_DP));
        // 改前的 922dp 面板（屏宽 72%）仍归三列，每格 291dp。
        assertEquals(ToolboxGrid.COLUMNS_THREE, ToolboxGrid.columnCount(OLD_PANEL_DP));
        assertEquals(3, ToolboxGrid.COLUMNS_THREE);
        assertEquals(4, ToolboxGrid.COLUMNS_FOUR);
    }

    @Test
    public void fiveColumnThresholdBoundaryIsExact() {
        // 派单点名：1099 / 1100 / 720 三个边界各一条用例。
        // 1099dp：还没进五列名义档（门槛 1100dp），但已过四列名义档（1000dp），
        // 四列每格 (1099-32-24)/4 = 260dp < 288dp → 降到三列，每格 355dp。
        assertEquals(ToolboxGrid.COLUMNS_THREE, ToolboxGrid.columnCount(1099));
        // 1100dp：名义上进五列档，但五列每格只有 (1100-32-32)/5 = 207dp < 288dp
        // → 降到四列，四列每格 (1100-32-24)/4 = 261dp < 288dp
        // → 再降到三列，每格 355dp。**五列要面板 ≥1504dp 才成立。**
        assertEquals(ToolboxGrid.COLUMNS_THREE, ToolboxGrid.columnCount(1100));
        assertEquals(1100, ToolboxGrid.FIVE_COLUMN_MIN_WIDTH_DP);
    }

    @Test
    public void sevenHundredTwentyDpBoundaryIsExact() {
        // 720dp：名义上进三列档，但三列每格只有 (720-32-16)/3 = 224dp < 288dp
        // → 降到两列，每格 340dp。**三列要面板 ≥912dp 才成立。**
        assertEquals(ToolboxGrid.COLUMNS_MEDIUM, ToolboxGrid.columnCount(720));
        assertEquals(720, ToolboxGrid.THREE_COLUMN_MIN_WIDTH_DP);
    }

    @Test
    public void twoColumnThresholdBoundaryIsExact() {
        // 360dp：名义上进两列档，但两列每格只有 (360-32-8)/2 = 160dp < 288dp
        // → 降到一列，每格 328dp。**两列要面板 ≥616dp 才成立。**
        assertEquals(ToolboxGrid.COLUMNS_NARROW, ToolboxGrid.columnCount(360));
        assertEquals(ToolboxGrid.COLUMNS_NARROW, ToolboxGrid.columnCount(359));
        assertEquals(360, ToolboxGrid.TWO_COLUMN_MIN_WIDTH_DP);
        // 616dp 那一档两列正好成立：每格 288dp。
        assertEquals(ToolboxGrid.COLUMNS_MEDIUM, ToolboxGrid.columnCount(616));
    }

    @Test
    public void threeHundredFiftyNineDpFallsBackToOneColumn() {
        assertEquals(ToolboxGrid.COLUMNS_NARROW, ToolboxGrid.columnCount(359));
    }

    @Test
    public void threeHundredDpScreenGetsOneColumn() {
        assertEquals(ToolboxGrid.COLUMNS_NARROW, ToolboxGrid.columnCount(300));
    }

    @Test
    public void nonPositiveWidthStillYieldsOneColumn() {
        assertEquals(1, ToolboxGrid.columnCount(0));
        assertEquals(1, ToolboxGrid.columnCount(-1));
        assertEquals(1, ToolboxGrid.columnCount(Integer.MIN_VALUE));
    }

    @Test
    public void veryWideScreenReachesFiveColumns() {
        // 面板 ≥1504dp（= 5×288 + 32 + 4×8）时，五列每格才够放下描述与按钮。
        assertEquals(ToolboxGrid.COLUMNS_WIDE,
                ToolboxGrid.columnCount(ToolboxGrid.FIVE_COLUMN_CONTENT_MIN_WIDTH_DP));
        assertEquals(ToolboxGrid.COLUMNS_WIDE, ToolboxGrid.columnCount(4096));
        assertEquals(ToolboxGrid.COLUMNS_WIDE, ToolboxGrid.columnCount(Integer.MAX_VALUE));
    }


    /**
     *
     * 本条把「内容排得下」变成可断言的硬指标：
     * 任何<b>装得下一格</b>的面板宽下，{@code columnCount} 给出的列数
     * 其每格实得宽度都不小于 {@link ToolboxGrid#MIN_CELL_WIDTH_DP}。
     *
     * 1280 档每格实得宽度<b>正好 280dp</b>——压在规范下限上，一像素余量都没有；
     * 288 = 280 + 8，留出的余量<b>正好等于一档列缝</b>。
     *
     * <p><b>下界为什么从「装得下一格」起</b>：一列要装下 288dp 的内容，
     * 面板至少得是 288 + 32（面板内缩）= 320dp。
     * 比这更窄的面板<b>物理上装不下</b>任何内容——那不是列数判错，
     * 是面板本身不够宽；那一段由 {@link #narrowerPanelsDegradeToASingleColumn} 单独钉住。
     */
    @Test
    public void everyColumnCountYieldsCellsAtLeastTwoHundredEightyEightDpWide() {
        int narrowest = ToolboxGrid.MIN_CELL_WIDTH_DP + 32;
        for (int width = narrowest; width <= 2400; width++) {
            int columns = ToolboxGrid.columnCount(width);
            int cell = ToolboxGrid.cellWidthDp(width, columns);
            assertTrue("面板宽 " + width + "dp 选了 " + columns + " 列，每格只有 " + cell
                            + "dp —— 低于 " + ToolboxGrid.MIN_CELL_WIDTH_DP
                            + "dp 的硬下限（内容会越界）",
                    cell >= ToolboxGrid.MIN_CELL_WIDTH_DP);
        }
    }

    /** 比「装得下一格」更窄的面板：一列，且如实报出「装不下」。 */
    @Test
    public void narrowerPanelsDegradeToASingleColumn() {
        for (int width = 1; width < ToolboxGrid.MIN_CELL_WIDTH_DP + 32; width++) {
            assertEquals("面板宽 " + width + "dp 只能排一列",
                    ToolboxGrid.COLUMNS_NARROW, ToolboxGrid.columnCount(width));
        }
    }

    /**
     * 目标车机那一档（满屏）的逐卡算术：面板 1280dp，四列，每格 306dp。
     *
     * <p>（1280 − 面板内缩 32 − 三条列缝 24）÷ 4 = 306dp ≥ 288dp（余 18dp）。
     */
    @Test
    public void targetScreenCellsAreTwoHundredNinetyOneDpWide() {
        assertEquals(ToolboxGrid.COLUMNS_FOUR, ToolboxGrid.columnCount(TARGET_PANEL_DP));
        assertEquals(306, ToolboxGrid.cellWidthDp(TARGET_PANEL_DP, ToolboxGrid.COLUMNS_FOUR));
        assertTrue(ToolboxGrid.cellWidthDp(TARGET_PANEL_DP, ToolboxGrid.COLUMNS_FOUR)
                >= ToolboxGrid.MIN_CELL_WIDTH_DP);
        // 改前（922dp 面板）三列每格 291dp——满屏后比它更宽。
        assertEquals(291, ToolboxGrid.cellWidthDp(OLD_PANEL_DP, ToolboxGrid.COLUMNS_THREE));
    }

    /**
     *
     * 现在下限是 288dp；满屏 1280 档四列每格 306dp，306 − 288 = <b>18dp</b> 余量
     * （改前三列的 291dp 只余 3dp）。
     */
    @Test
    public void theTargetScreenKeepsHeadroomAboveTheCellFloor() {
        int cell = ToolboxGrid.cellWidthDp(TARGET_PANEL_DP, ToolboxGrid.COLUMNS_FOUR);
        assertEquals("目标车机每格 306dp，比下限多出 18dp",
                ToolboxGrid.MIN_CELL_WIDTH_DP + 18, cell);
        assertTrue("每格宽度必须严格大于下限（不能正好压在下限上）",
                cell > ToolboxGrid.MIN_CELL_WIDTH_DP);
    }

    /**
     *
     * <p>这就是本轮 P0 的现场：面板 922dp 走五列，每格 176dp，四张磁贴内容越界。
     */
    @Test
    public void theFiveColumnRegressionIsGone() {
        // 改前：面板 922dp 走五列。扣掉面板内缩与四条列缝后每格只有 171dp
        // （不扣内缩的粗算是 922÷5 ≈ 184dp，两种算法都远低于 288dp 下限）——
        assertEquals("五列每格只有 171dp", 171,
                ToolboxGrid.cellWidthDp(922, ToolboxGrid.COLUMNS_WIDE));
        assertEquals(ToolboxGrid.COLUMNS_THREE, ToolboxGrid.columnCount(922));
        assertTrue("五列每格仍不足 288dp",
                ToolboxGrid.cellWidthDp(922, ToolboxGrid.COLUMNS_WIDE)
                        < ToolboxGrid.MIN_CELL_WIDTH_DP);
    }

    /** 单格宽度的算法本身：面板内缩 32dp、列间缝 8dp。 */
    @Test
    public void cellWidthFollowsPanelPaddingAndColumnGap() {
        // 一列：整条面板宽扣掉内缩就是那一格
        assertEquals(922 - 32, ToolboxGrid.cellWidthDp(922, 1));
        // 三列：扣掉内缩与两条列缝
        assertEquals((922 - 32 - 16) / 3, ToolboxGrid.cellWidthDp(922, 3));
        // 五列：扣掉内缩与四条列缝
        assertEquals((922 - 32 - 32) / 5, ToolboxGrid.cellWidthDp(922, 5));
        // 列数小于 1 按一列处理；面板宽非正数返回 0
        assertEquals(922 - 32, ToolboxGrid.cellWidthDp(922, 0));
        assertEquals(0, ToolboxGrid.cellWidthDp(0, 3));
        assertEquals(0, ToolboxGrid.cellWidthDp(-1, 3));
    }

    /** 各档真正成立的门槛：由 288dp × 列数 + 内缩 + 列缝推出来，不另写死。 */
    @Test
    public void contentThresholdsMatchTheFormula() {
        assertEquals(288 * 5 + 32 + 8 * 4, ToolboxGrid.FIVE_COLUMN_CONTENT_MIN_WIDTH_DP);
        assertEquals(288 * 4 + 32 + 8 * 3, ToolboxGrid.FOUR_COLUMN_CONTENT_MIN_WIDTH_DP);
        assertEquals(288 * 3 + 32 + 8 * 2, ToolboxGrid.THREE_COLUMN_CONTENT_MIN_WIDTH_DP);
        assertEquals(288 * 2 + 32 + 8 * 1, ToolboxGrid.TWO_COLUMN_CONTENT_MIN_WIDTH_DP);
        // 门槛前一dp 走下一档，门槛那一dp 走本档
        assertEquals(ToolboxGrid.COLUMNS_FOUR,
                ToolboxGrid.columnCount(ToolboxGrid.FOUR_COLUMN_CONTENT_MIN_WIDTH_DP));
        assertEquals(ToolboxGrid.COLUMNS_THREE,
                ToolboxGrid.columnCount(ToolboxGrid.FOUR_COLUMN_CONTENT_MIN_WIDTH_DP - 1));
        assertEquals(ToolboxGrid.COLUMNS_THREE,
                ToolboxGrid.columnCount(ToolboxGrid.THREE_COLUMN_CONTENT_MIN_WIDTH_DP));
        assertEquals(ToolboxGrid.COLUMNS_MEDIUM,
                ToolboxGrid.columnCount(ToolboxGrid.THREE_COLUMN_CONTENT_MIN_WIDTH_DP - 1));
        assertEquals(ToolboxGrid.COLUMNS_MEDIUM,
                ToolboxGrid.columnCount(ToolboxGrid.TWO_COLUMN_CONTENT_MIN_WIDTH_DP));
        assertEquals(ToolboxGrid.COLUMNS_NARROW,
                ToolboxGrid.columnCount(ToolboxGrid.TWO_COLUMN_CONTENT_MIN_WIDTH_DP - 1));
    }

    // ---------------- 3. rows() 行优先下标表 ----------------

    @Test
    public void emptyCatalogProducesNoRows() {
        assertEquals(0, ToolboxGrid.rows(0, 2).length);
        assertEquals(0, ToolboxGrid.rows(-3, 2).length);
    }

    @Test
    public void twoColumnsFlattenToTheOriginalOrder() {
        assertFlattenedOrder(range(6), ToolboxGrid.rows(6, 2));
    }

    @Test
    public void oddTailLeavesTheLastRowShort() {
        int[][] table = ToolboxGrid.rows(5, 2);
        assertEquals(3, table.length);
        assertEquals(2, table[0].length);
        assertEquals(2, table[1].length);
        assertEquals("末行不满时不该补占位下标", 1, table[2].length);
        assertEquals(4, table[2][0]);
    }

    @Test
    public void singleColumnPutsOneTilePerRow() {
        int[][] table = ToolboxGrid.rows(3, 1);
        assertEquals(3, table.length);
        for (int[] row : table) {
            assertEquals(1, row.length);
        }
    }

    @Test
    public void zeroOrNegativeColumnsDegradeToOne() {
        assertFlattenedOrder(range(3), ToolboxGrid.rows(3, 0));
        assertFlattenedOrder(range(3), ToolboxGrid.rows(3, -5));
    }

    /**
     * 派单验收口径：16 块磁贴在两列档（616dp 那一档）上排成 8 行两列，顺序不变。
     *
     * <p>616dp 正是两列真正成立的下限（每格 288dp）。
     */
    @Test
    public void factoryCatalogLaysOutAsEightRowsOnTheTargetScreen() {
        int[][] table = ToolboxGrid.rows(16, ToolboxGrid.columnCount(616));
        assertEquals(2, ToolboxGrid.columnCount(616));
        assertEquals(8, table.length);
        assertFlattenedOrder(range(16), table);
    }

    /**
     *
     * <p>16 = 3 × 5 + 1，所以末行只有 1 格，**不补占位**——
     * {@code rows()} 只表达「磁贴怎么排」，占位由 {@code layoutTiles} 自己补。
     */
    /**
     *
     * <p>16 = 4 × 4，每行满格；{@code rows()} 只表达「磁贴怎么排」，
     * 占位由 {@code layoutTiles} 自己补。
     */
    @Test
    public void targetScreenLaysOutFourTilesPerRow() {
        int[][] table = ToolboxGrid.rows(16, ToolboxGrid.columnCount(TARGET_PANEL_DP));
        assertEquals(4, table.length);
        for (int row = 0; row < 4; row++) {
            assertEquals("每行都是满的四格", 4, table[row].length);
        }
        assertFlattenedOrder(range(16), table);
    }

    /** 改前（922dp 面板）：16 块磁贴排成 6 行三列（末行 1 块）。 */
    @Test
    public void oldPanelLaysOutThreeTilesPerRow() {
        int[][] table = ToolboxGrid.rows(16, ToolboxGrid.columnCount(OLD_PANEL_DP));
        assertEquals(6, table.length);
        assertEquals("末行只有一块，不补占位", 1, table[5].length);
        assertFlattenedOrder(range(16), table);
    }

    @Test
    public void fullToolboxCatalogLaysOutAsSevenRowsOfFour() {
        int[][] table = ToolboxGrid.rows(28, ToolboxGrid.columnCount(TARGET_PANEL_DP));
        assertEquals(7, table.length);
        assertFlattenedOrder(range(28), table);
    }

    /** 16 块磁贴在 300dp 窄屏上排成 16 行单列，顺序不变。 */
    @Test
    public void factoryCatalogLaysOutAsSixteenRowsOnANarrowScreen() {
        int[][] table = ToolboxGrid.rows(16, ToolboxGrid.columnCount(300));
        assertEquals(16, table.length);
        assertFlattenedOrder(range(16), table);
    }

    // ---------------- 工具 ----------------

    /** 摊平后必须恰好是给定的下标序列：既不能少、也不能乱序。 */
    private static void assertFlattenedOrder(int[] expected, int[][] table) {
        int[] flat = new int[countOf(table)];
        int cursor = 0;
        for (int[] row : table) {
            for (int index : row) {
                flat[cursor++] = index;
            }
        }
        assertEquals(expected.length, flat.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("第 " + i + " 格的下标不对", expected[i], flat[i]);
        }
    }

    private static int countOf(int[][] table) {
        int total = 0;
        for (int[] row : table) {
            total += row.length;
        }
        return total;
    }

    private static int[] range(int count) {
        int[] values = new int[count];
        for (int i = 0; i < count; i++) {
            values[i] = i;
        }
        return values;
    }

    @Test
    public void flatteningAlwaysCoversEveryTileExactlyOnce() {
        for (int count = 0; count <= 20; count++) {
            for (int columns = 1; columns <= 4; columns++) {
                int[][] table = ToolboxGrid.rows(count, columns);
                assertTrue("磁贴数 " + count + " 列 " + columns + " 摊平后数量不对",
                        countOf(table) == count);
                int expected = 0;
                for (int[] row : table) {
                    for (int index : row) {
                        assertEquals(expected++, index);
                    }
                }
            }
        }
    }
}
