package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>只测纯函数与状态机</b>：{@link SlotEdgeAutoScroll} 不碰 View、不读资源，
 * 判据（阈值 / 方向 / 拖出后停止）全部可以在 JVM 上直验。
 * 真正的节拍投递与逐格换位依赖 {@code View.postDelayed} 与真实 View 树，
 *
 * <p>派单点名的四条要求逐条落在下面：
 * <ol>
 *   <li>距边缘 &lt; 阈值 → 触发；</li>
 *   <li>距边缘 &gt; 阈值 → 不触发；</li>
 *   <li>滚动方向正确（左边缘 → 朝前，右边缘 → 朝后）；</li>
 *   <li>拖出（抬手 / 取消）后停止。</li>
 * </ol>
 */
public class SlotEdgeAutoScrollTest {

    /** 1080×600 车机、逻辑密度 160dpi（1dp = 1px，见项目约定 §4 实拍密度纪律）。 */
    private static final float DENSITY_160 = 1f;

    /** 1280×720 车机若跑在 320dpi 上：1dp = 2px，阈值跟着翻倍。 */
    private static final float DENSITY_320 = 2f;

    /** 一排 4 格的底栏宽度（px），足够宽，两侧触发区互不重叠。 */
    private static final int WIDE_ROW = 600;

    private static int threshold() {
        return SlotEdgeAutoScroll.thresholdPx(DENSITY_160);
    }

    // ---------------- 1. 阈值口径 ----------------

    /**
     * 阈值按 48dp 折算，密度变了 px 跟着变。
     *
     * <p>密度非法（≤0）时按 1 处理 → 阈值仍是 48px：宁可触发区偏窄（比 2x 屏的 96px 窄一半），
     * 也不能因为除零把判定算成 0 或负数（那会让触发区消失 / 恒真两种坏结局里的一种）。
     */
    @Test
    public void thresholdFollowsDensity() {
        assertEquals("160dpi 下 48dp = 48px", 48, SlotEdgeAutoScroll.thresholdPx(DENSITY_160));
        assertEquals("320dpi 下 48dp = 96px", 96, SlotEdgeAutoScroll.thresholdPx(DENSITY_320));
        assertEquals("密度 0 按 1 折算，阈值不许变成 0",
                48, SlotEdgeAutoScroll.thresholdPx(0f));
        assertEquals("负密度同样按 1 折算", 48, SlotEdgeAutoScroll.thresholdPx(-3f));
        assertEquals("常量本身就是 48", 48, SlotEdgeAutoScroll.THRESHOLD_DP);
        assertEquals("任何密度下阈值至少 1px", true,
                SlotEdgeAutoScroll.thresholdPx(0.001f) >= 1);
    }

    // ---------------- 2. 距边缘 < 阈值 → 触发 ----------------

    @Test
    public void insideLeftEdgeTriggers() {
        int limit = threshold();
        assertEquals("手指正好在左边缘", SlotEdgeAutoScroll.LEFT,
                SlotEdgeAutoScroll.directionOf(0, WIDE_ROW, limit));
        assertEquals("距左边缘 1px（< 阈值）", SlotEdgeAutoScroll.LEFT,
                SlotEdgeAutoScroll.directionOf(1, WIDE_ROW, limit));
        assertEquals("距左边缘正好等于阈值（≤ 阈值算触发）", SlotEdgeAutoScroll.LEFT,
                SlotEdgeAutoScroll.directionOf(limit, WIDE_ROW, limit));
    }

    @Test
    public void insideRightEdgeTriggers() {
        int limit = threshold();
        assertEquals("手指正好在右边缘", SlotEdgeAutoScroll.RIGHT,
                SlotEdgeAutoScroll.directionOf(WIDE_ROW, WIDE_ROW, limit));
        assertEquals("距右边缘 1px", SlotEdgeAutoScroll.RIGHT,
                SlotEdgeAutoScroll.directionOf(WIDE_ROW - 1, WIDE_ROW, limit));
        assertEquals("距右边缘正好等于阈值", SlotEdgeAutoScroll.RIGHT,
                SlotEdgeAutoScroll.directionOf(WIDE_ROW - limit, WIDE_ROW, limit));
    }

    // ---------------- 3. 距边缘 > 阈值 → 不触发 ----------------

    @Test
    public void outsideThresholdsDoNotTrigger() {
        int limit = threshold();
        assertEquals("刚出左触发区 1px", SlotEdgeAutoScroll.NONE,
                SlotEdgeAutoScroll.directionOf(limit + 1, WIDE_ROW, limit));
        assertEquals("刚出右触发区 1px", SlotEdgeAutoScroll.NONE,
                SlotEdgeAutoScroll.directionOf(WIDE_ROW - limit - 1, WIDE_ROW, limit));
        assertEquals("容器正中", SlotEdgeAutoScroll.NONE,
                SlotEdgeAutoScroll.directionOf(WIDE_ROW / 2f, WIDE_ROW, limit));
    }

    /** 容器宽度非法（未布局 / 0 宽）时一律不触发：这时没有「边缘」可言。 */
    @Test
    public void zeroWidthNeverTriggers() {
        assertEquals(SlotEdgeAutoScroll.NONE,
                SlotEdgeAutoScroll.directionOf(0, 0, threshold()));
        assertEquals(SlotEdgeAutoScroll.NONE,
                SlotEdgeAutoScroll.directionOf(-10, -5, threshold()));
    }

    /**
     * 两侧都进触发区（窄容器）时取更近的一侧；等距时固定取左。
     *
     * <p>这一条防的是「明明按在左边却往右滚」——粗看没问题，上车一按就觉得是坏的。
     */
    @Test
    public void narrowRowPicksTheNearerEdge() {
        // 容器 100px、阈值 48px：两侧触发区在 [0,48] 与 [52,100] 各占一段，中间留 4px 缝
        assertEquals("靠左一点点 → 左", SlotEdgeAutoScroll.LEFT,
                SlotEdgeAutoScroll.directionOf(40, 100, 48));
        assertEquals("靠右一点点 → 右", SlotEdgeAutoScroll.RIGHT,
                SlotEdgeAutoScroll.directionOf(60, 100, 48));
        // 阈值大于容器半径时两段必然重叠，此处靠「取更近」分开
        assertEquals("等距（50/100）→ 固定取左", SlotEdgeAutoScroll.LEFT,
                SlotEdgeAutoScroll.directionOf(50, 100, 80));
        assertEquals("略偏右 → 右", SlotEdgeAutoScroll.RIGHT,
                SlotEdgeAutoScroll.directionOf(51, 100, 80));
    }

    // ---------------- 4. 滚动方向正确 ----------------

    /**
     * 方向常量的符号即「朝哪边挪」：左 = -1、右 = +1、无 = 0。
     *
     * <p>{@code SlotDragReorder#stepToward} 直接拿它做下标加减，
     * 符号写反会让「按住右边缘」一路往左走，而界面上完全看不出是哪条规则错。
     */
    @Test
    public void directionSignsMatchTheIndexMath() {
        assertTrue("朝左必须是负向", SlotEdgeAutoScroll.LEFT < 0);
        assertTrue("朝右必须是正向", SlotEdgeAutoScroll.RIGHT > 0);
        assertEquals("无方向必须是零", 0, SlotEdgeAutoScroll.NONE);
        assertEquals(-1, SlotEdgeAutoScroll.LEFT);
        assertEquals(1, SlotEdgeAutoScroll.RIGHT);
    }

    // ---------------- 5. 拖出后停止 ----------------

    /** 抬手 / 取消（{@code dragging=false}）之后，方向必须立刻回落 NONE。 */
    @Test
    public void releaseStopsScrolling() {
        SlotEdgeAutoScroll edge = new SlotEdgeAutoScroll();
        int limit = threshold();
        assertEquals(SlotEdgeAutoScroll.LEFT, edge.update(2, WIDE_ROW, limit, true));
        assertTrue(edge.active());

        assertEquals("抬手后方向必须清掉", SlotEdgeAutoScroll.NONE,
                edge.update(2, WIDE_ROW, limit, false));
        assertFalse("抬手后不许还认为自己该滚", edge.active());
        assertEquals(SlotEdgeAutoScroll.NONE, edge.direction());
    }

    /** 手指从边缘拉回中间：方向变成 NONE，节拍因此不再续期。 */
    @Test
    public void leavingTheEdgeStopsScrolling() {
        SlotEdgeAutoScroll edge = new SlotEdgeAutoScroll();
        int limit = threshold();
        edge.update(WIDE_ROW - 2, WIDE_ROW, limit, true);
        assertTrue(edge.active());

        assertEquals(SlotEdgeAutoScroll.NONE, edge.update(WIDE_ROW / 2f, WIDE_ROW, limit, true));
        assertFalse("离开触发区就不该再滚", edge.active());
    }

    /** 显式 reset 与「再拖一次」都必须从干净状态开始。 */
    @Test
    public void resetAndRestartAreClean() {
        SlotEdgeAutoScroll edge = new SlotEdgeAutoScroll();
        int limit = threshold();
        edge.update(0, WIDE_ROW, limit, true);
        edge.reset();
        assertEquals(SlotEdgeAutoScroll.NONE, edge.direction());

        // 从「还没拖过」到「拖起来」：一次 update 就要得到正确方向，不依赖历史状态
        assertEquals(SlotEdgeAutoScroll.RIGHT,
                edge.update(WIDE_ROW, WIDE_ROW, limit, true));
        assertEquals(SlotEdgeAutoScroll.RIGHT, edge.direction());

        // 新建实例的初值也必须是 NONE（默认构造不许带方向）
        assertEquals(SlotEdgeAutoScroll.NONE, new SlotEdgeAutoScroll().direction());
    }

    /** 节拍间隔是正数：0 或负数会让 postDelayed 变成死循环或立即重排。 */
    @Test
    public void tickIntervalIsPositive() {
        assertTrue("匀速节拍必须是正毫秒", SlotEdgeAutoScroll.TICK_MS > 0);
    }
}
