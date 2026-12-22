package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link SlotDragReorder} 的两个纯函数：落点判定 {@code indexAtCenter} 与就地换位 {@code moveInPlace}。
 *
 * <p>只测纯函数：拖拽的触摸时序与视图重排需要真实 View 树（工程无 Robolectric），
 */
public class SlotDragReorderTest {

    /** 四格等宽（每格 100，间隔 10）：左边界 0/110/220/330，右边界 100/210/320/430。 */
    private static final int[] EQUAL_LEFT = {0, 110, 220, 330};
    private static final int[] EQUAL_RIGHT = {100, 210, 320, 430};

    /** 用例 1：中心 x 落在第一格内 → 0。 */
    @Test
    public void indexAtCenter_firstSlot() {
        assertEquals(0, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 0));
        assertEquals(0, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 50));
        assertEquals(0, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 99));
    }

    /** 用例 2：中间格 → 对应下标（含右边界开区间）。 */
    @Test
    public void indexAtCenter_middleSlot() {
        assertEquals(1, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 110));
        assertEquals(1, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 200));
        assertEquals(2, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 220));
        assertEquals(2, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 300));
    }

    /** 用例 3：最后一格 → count - 1。 */
    @Test
    public void indexAtCenter_lastSlot() {
        assertEquals(3, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 330));
        assertEquals(3, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 429));
    }

    /** 用例 4：中心 x 小于全部左边界 → 左端夹取 0。 */
    @Test
    public void indexAtCenter_clampLeft() {
        assertEquals(0, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, -500));
        assertEquals(0, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, -1));
    }

    /** 用例 5：中心 x 大于全部右边界 → 右端夹取 count - 1。 */
    @Test
    public void indexAtCenter_clampRight() {
        assertEquals(3, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 430));
        assertEquals(3, SlotDragReorder.indexAtCenter(4, EQUAL_LEFT, EQUAL_RIGHT, 99999));
    }

    /** 用例 6：子视图宽度不等（等权 1f 的快捷段）时仍按中心包含法判。 */
    @Test
    public void indexAtCenter_unequalWidths() {
        // 快捷段四格等权，但左右留白与「更多」按钮让最后一格更宽
        int[] left = {0, 60, 120, 180};
        int[] right = {60, 120, 180, 400};
        assertEquals(0, SlotDragReorder.indexAtCenter(4, left, right, 30));
        assertEquals(1, SlotDragReorder.indexAtCenter(4, left, right, 90));
        assertEquals(2, SlotDragReorder.indexAtCenter(4, left, right, 179));
        assertEquals(3, SlotDragReorder.indexAtCenter(4, left, right, 181));
        assertEquals(3, SlotDragReorder.indexAtCenter(4, left, right, 399));
    }

    /** 用例 6 追加：宽度呈 3:1 的两格——按「位移 ÷ 平均格宽」会算错，中心包含法必须正确。 */
    @Test
    public void indexAtCenter_wideAndNarrow() {
        int[] left = {0, 300};
        int[] right = {300, 400};
        assertEquals(0, SlotDragReorder.indexAtCenter(2, left, right, 150));
        assertEquals(1, SlotDragReorder.indexAtCenter(2, left, right, 350));
        // 落在格间空隙 → 取中心最近的一格，不跨格乱跳
        assertEquals(0, SlotDragReorder.indexAtCenter(2, left, right, 149));
    }

    /** 用例 7：count 边界——0 返回 -1，1 恒返回 0。 */
    @Test
    public void indexAtCenter_countBoundaries() {
        assertEquals(-1, SlotDragReorder.indexAtCenter(0, new int[0], new int[0], 42));
        assertEquals(-1, SlotDragReorder.indexAtCenter(-3, EQUAL_LEFT, EQUAL_RIGHT, 42));
        assertEquals(0, SlotDragReorder.indexAtCenter(1, new int[]{10}, new int[]{90}, 50));
        assertEquals(0, SlotDragReorder.indexAtCenter(1, new int[]{10}, new int[]{90}, -100));
    }

    /** 用例 8a：moveInPlace 中间左移 / 右移。 */
    @Test
    public void moveInPlace_leftAndRight() {
        List<String> list = new ArrayList<String>(Arrays.asList("a", "b", "c", "d"));
        assertTrue(SlotDragReorder.moveInPlace(list, 2, 1));
        assertEquals(Arrays.asList("a", "c", "b", "d"), list);
        assertTrue(SlotDragReorder.moveInPlace(list, 1, 2));
        assertEquals(Arrays.asList("a", "b", "c", "d"), list);
        assertTrue(SlotDragReorder.moveInPlace(list, 0, 3));
        assertEquals(Arrays.asList("b", "c", "d", "a"), list);
    }

    /** 用例 8b：from == to 返回 false 且列表不变；越界同样。 */
    @Test
    public void moveInPlace_invalidArgs() {
        List<String> list = new ArrayList<String>(Arrays.asList("a", "b", "c"));
        assertFalse(SlotDragReorder.moveInPlace(list, 1, 1));
        assertEquals(Arrays.asList("a", "b", "c"), list);
        assertFalse(SlotDragReorder.moveInPlace(list, -1, 0));
        assertFalse(SlotDragReorder.moveInPlace(list, 0, -1));
        assertFalse(SlotDragReorder.moveInPlace(list, 3, 0));
        assertFalse(SlotDragReorder.moveInPlace(list, 0, 3));
        assertFalse(SlotDragReorder.moveInPlace(null, 0, 1));
        assertEquals(Arrays.asList("a", "b", "c"), list);
    }

    /** 用例 8c：列表长度 1 时任何换位都返回 false。 */
    @Test
    public void moveInPlace_singleElement() {
        List<String> list = new ArrayList<String>(Arrays.asList("only"));
        assertFalse(SlotDragReorder.moveInPlace(list, 0, 0));
        assertFalse(SlotDragReorder.moveInPlace(list, 0, 1));
        assertFalse(SlotDragReorder.moveInPlace(list, 1, 0));
        assertEquals(Arrays.asList("only"), list);
    }

    /**
     * 用例 9：落点即终态，与「走过几个中间格」无关。
     *
     * <p>拖拽器逐格相邻换位（每步 from/to 恒差 1），从 from 走到 to 的<b>净效果</b>必须等于
     * 一次方向换位，于是来回翻的净结果由 MOVE 事件数奇偶决定，落位系统性偏移一格。
     */
    @Test
    public void swapChain_landsOnTargetRegardlessOfStepCount() {
        for (int from = 0; from < 4; from++) {
            for (int to = 0; to < 4; to++) {
                if (from == to) {
                    continue;
                }
                List<String> chained = new ArrayList<String>(Arrays.asList("a", "b", "c", "d"));
                int step = from;
                while (step != to) {
                    int next = to > step ? step + 1 : step - 1;
                    assertTrue(SlotDragReorder.moveInPlace(chained, step, next));
                    step = next;
                }
                List<String> direct = new ArrayList<String>(Arrays.asList("a", "b", "c", "d"));
                SlotDragReorder.moveInPlace(direct, from, to);
                assertEquals("from=" + from + " to=" + to, direct, chained);
            }
        }
    }
}
