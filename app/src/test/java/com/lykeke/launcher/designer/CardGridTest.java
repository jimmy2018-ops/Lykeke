package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>{@link CardGrid} 是「每张卡实际摆在哪一格」的<b>唯一实现</b>——控制器按方向键移格用它，
 * 卡片带排布也用它。两处各推一遍必然会有一天算出两个答案，用户就会看到
 * 「按方向键卡片没动，或者跳了两格」。本类把三条规则钉死。
 */
public class CardGridTest {

    private static final int AUTO = IDesignerController.COL_AUTO;

    // ---------------- 1. 自动排：紧挨着往右排 ----------------

    @Test
    public void autoColumnsPackFromTheLeft() {
        int[] resolved = CardGrid.resolveCols(null, new int[]{2, 4});

        assertEquals(0, resolved[0]);
        assertEquals("第二张紧接第一张右边", 2, resolved[1]);
    }

    @Test
    public void explicitColumnsAreKeptWhenThereIsRoom() {
        int[] resolved = CardGrid.resolveCols(new int[]{0, 3}, new int[]{2, 2});

        assertEquals(0, resolved[0]);
        assertEquals("第 4 格空着，用户指定的位置原样保留", 3, resolved[1]);
    }

    /** 第一张自动、第二张显式指到第 3 格（空位）：两张都留在原位。 */
    @Test
    public void mixedAutoAndExplicitKeepExplicitChoice() {
        int[] resolved = CardGrid.resolveCols(new int[]{AUTO, 2}, new int[]{2, 2});

        assertEquals(0, resolved[0]);
        assertEquals(2, resolved[1]);
    }

    // ---------------- 2. 碰撞：推到上一张右边，不叠卡 ----------------

    /**
     * 用户把第二张也拖到第 1 格：必须让到第一张右边。
     *
     * <p>这是验收项「碰撞不叠卡」的核心：两张卡叠在一起，用户看不出谁在上面。
     */
    @Test
    public void collisionPushesRightInsteadOfOverlapping() {
        int[] resolved = CardGrid.resolveCols(new int[]{0, 0}, new int[]{2, 2});

        assertEquals(0, resolved[0]);
        assertEquals("被推到上一张的右边（0 + 2）", 2, resolved[1]);
    }

    /** 用户拖到左边、但左边已被更宽的卡占住：同样让到右边。 */
    @Test
    public void draggingLeftOfAWideCardStillYields() {
        int[] resolved = CardGrid.resolveCols(new int[]{0, 1}, new int[]{4, 2});

        assertEquals(0, resolved[0]);
        assertEquals("第一张占 4 格，第二张想放第 2 格只能让到第 5 格", 4, resolved[1]);
    }

    /** 三张卡依次往前挤：结果必须严格递增且互不重叠。 */
    @Test
    public void threeCollidingCardsNeverOverlap() {
        int[] spans = {1, 1, 1};
        int[] resolved = CardGrid.resolveCols(new int[]{0, 0, 0}, spans);

        for (int i = 1; i < resolved.length; i++) {
            assertTrue("第 " + i + " 张必须在前一张右边",
                    resolved[i] >= resolved[i - 1] + spans[i - 1]);
        }
    }

    // ---------------- 3. 分格基准（压缩分母） ----------------

    @Test
    public void basisIsTheBandWidthWhenCardsFit() {
        assertEquals(CardGrid.CELLS,
                CardGrid.basisOf(new int[]{0, 4}, new int[]{2, 2}));
    }

    /** 六张卡都占 6 格（合计 36）：基准必须跟着涨，否则宽度算出来是 0。 */
    @Test
    public void basisGrowsWhenCardsOverflow() {
        int[] resolved = new int[6];
        int[] spans = new int[6];
        for (int i = 0; i < 6; i++) {
            resolved[i] = i * 6;
            spans[i] = 6;
        }

        assertEquals("最右边界是 36，基准必须不小于它", 36, CardGrid.basisOf(resolved, spans));
    }

    @Test
    public void basisIsZeroSafeWhenEmpty() {
        assertEquals("空清单按一条带算，不做除零",
                CardGrid.CELLS, CardGrid.basisOf(new int[0], new int[0]));
    }

    // ---------------- 4. 格号钳制 ----------------

    /**
     * 按卡宽钳：占 4 格的卡最右只能到第 3 格（第 3+4 = 第 7 格就是末格之后一格）。
     *
     * <p>这条是本轮真机验出来的坑：不按卡宽钳的话，一张占 4 格的卡被拖到第 4 格，
     * 右边缘到第 7 格，后面自动排的卡被顶到第 8 格，整条带会被判成「超出网格」
     * 而整体等比压缩——用户只是拖了一张卡，所有卡却一起缩水了。
     */
    @Test
    public void clampForSpanKeepsWholeCardInsideTheGrid() {
        assertEquals("占 1 格最右到第 6 格", 5, CardGrid.clampColForSpan(9, 1));
        assertEquals("占 4 格最右到第 3 格", 2, CardGrid.clampColForSpan(4, 4));
        assertEquals("占 6 格（整行）只能在第 1 格", 0, CardGrid.clampColForSpan(5, 6));
        assertEquals("本来就在范围内的不动", 1, CardGrid.clampColForSpan(1, 4));
        assertEquals("负数按 0", 0, CardGrid.clampColForSpan(-3, 2));
    }

    /** 显式的脏列（超网格）在解析时就被钳住，不会把整条带撑出网格。 */
    @Test
    public void explicitOutOfGridColumnIsBoundedDuringResolve() {
        int[] resolved = CardGrid.resolveCols(new int[]{4}, new int[]{4});

        assertEquals("占 4 格的卡写第 5 格是脏数据，只能退到第 3 格", 2, resolved[0]);
        assertEquals("结果必须落在网格内", CardGrid.CELLS,
                CardGrid.basisOf(resolved, new int[]{4}));
    }

    /** 非正数的格数按 1 格算：脏配置不能把卡片算成 0 宽。 */
    @Test
    public void nonPositiveSpanCountsAsOneCell() {
        int[] resolved = CardGrid.resolveCols(null, new int[]{0, 0});

        assertEquals(1, resolved[1]);
    }

    /** {@code null} 入参不抛异常，按空清单处理。 */
    @Test
    public void nullInputsAreTolerated() {
        assertEquals(0, CardGrid.resolveCols(null, null).length);
    }
}
