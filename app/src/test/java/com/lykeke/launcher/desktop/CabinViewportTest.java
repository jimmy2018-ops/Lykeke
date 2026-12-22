package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么值得单独测</b>：用户实报「车厢气流穿模」。真因是几何——
 * 这块视图在车辆模式里是 1240×120 px（宽高比 10.3:1），而车厢侧视剖面约 2~3:1。
 * 按视图宽高铺满就把车压成一条横杠（座椅成小短横、座位标注被底边切掉、粒子流糊成一团）。
 * 修法是先算一个「保持比例的内容框」，绘制与命中判定都用它。
 *
 * <p>这段是纯算术、零 Android 依赖，因此每个数都能在 JVM 里钉死——不用真机看截图猜。
 */
public class CabinViewportTest {

    /** 真实车辆模式里实测的视图尺寸（1280×768@320dpi，气流块 weight 92/200）。 */
    private static final int REAL_W = 1240;

    /** 同上：扣掉标题与状态行之后的高度。 */
    private static final int REAL_H = 220;

    /** 取内容框的某个分量，带越界提示。 */
    private static float part(float[] box, int index) {
        assertEquals("内容框必须是长度 4 的数组", 4, box.length);
        return box[index];
    }

    // ---------------- 核心：保持比例 ----------------

    /**
     * 被拉伸的视图（真实 10.3:1）：内容框必须收窄到上限比例，并<b>水平居中</b>。
     *
     * <p>这是这一轮修的那个 bug 的核心断言。改动前框就是整个视图（宽高比 5.6），
     * 车厢因此被压成一条横杠。
     */
    @Test
    public void stretchedViewGetsAProportionalBox() {
        float[] box = CabinViewport.contentBox(REAL_W, REAL_H);
        float w = part(box, CabinViewport.WIDTH);
        float h = part(box, CabinViewport.HEIGHT);
        float left = part(box, CabinViewport.LEFT);

        assertEquals("高度用满", REAL_H, h, 0.01f);
        assertEquals("宽度收到上限比例", REAL_H * CabinViewport.MAX_ASPECT, w, 0.01f);
        assertTrue("内容框必须比视图窄（否则还是被拉伸）", w < REAL_W);
        assertEquals("两侧留白相等（水平居中）", (REAL_W - w) / 2f, left, 0.01f);
        assertTrue("框要留在视图内", left >= 0f && left + w <= REAL_W + 0.01f);
    }

    /** 宽高比没超上限时不动：框就是整个视图（不与改动前的绘制产生任何差别）。 */
    @Test
    public void proportionalViewKeepsTheWholeBox() {
        float[] box = CabinViewport.contentBox(800, 400);      // 2.0:1，在上限内
        assertEquals(0f, part(box, CabinViewport.LEFT), 0.01f);
        assertEquals(0f, part(box, CabinViewport.TOP), 0.01f);
        assertEquals(800f, part(box, CabinViewport.WIDTH), 0.01f);
        assertEquals(400f, part(box, CabinViewport.HEIGHT), 0.01f);
    }

    /** 恰好等于上限时也不收（边界条件不许抖）。 */
    @Test
    public void exactlyAtTheLimitIsNotSqueezed() {
        int h = 400;
        int w = Math.round(h * CabinViewport.MAX_ASPECT);
        float[] box = CabinViewport.contentBox(w, h);
        assertEquals(0f, part(box, CabinViewport.LEFT), 0.01f);
        assertEquals(w, part(box, CabinViewport.WIDTH), 0.01f);
    }

    /** 三档目标屏（1024×600 / 1080×600 / 1280×720 的气流块）都不许算出负宽或越界。 */
    @Test
    public void allTargetScreensStayInsideTheView() {
        int[][] sizes = {{1000, 180}, {1060, 180}, {1240, 220}, {1024, 600}, {1080, 600}, {1280, 720}};
        for (int[] size : sizes) {
            float[] box = CabinViewport.contentBox(size[0], size[1]);
            float w = part(box, CabinViewport.WIDTH);
            float h = part(box, CabinViewport.HEIGHT);
            float left = part(box, CabinViewport.LEFT);
            assertTrue(size[0] + "x" + size[1] + " 宽算成了 " + w, w > 0f);
            assertTrue(size[0] + "x" + size[1] + " 高算成了 " + h, h > 0f);
            assertTrue(size[0] + "x" + size[1] + " 左边距算成了 " + left, left >= 0f);
            assertTrue(size[0] + "x" + size[1] + " 右边越界",
                    left + w <= size[0] + 0.01f);
            assertTrue(size[0] + "x" + size[1] + " 高越界", h <= size[1] + 0.01f);
        }
    }

    /** 宽高比恒定：框的宽高比永远不超过上限。 */
    @Test
    public void boxNeverExceedsTheAspectLimit() {
        for (int w = 100; w <= 2000; w += 137) {
            for (int h = 40; h <= 600; h += 71) {
                float[] box = CabinViewport.contentBox(w, h);
                float ratio = part(box, CabinViewport.WIDTH) / part(box, CabinViewport.HEIGHT);
                assertTrue(w + "x" + h + " 的框宽高比 " + ratio + " 超限",
                        ratio <= CabinViewport.MAX_ASPECT + 0.001f);
            }
        }
    }

    // ---------------- 退化输入 ----------------

    /** 零 / 负尺寸返回全 0，不抛异常也不算出负宽。 */
    @Test
    public void degenerateSizesReturnAnEmptyBox() {
        for (float[] box : new float[][]{
                CabinViewport.contentBox(0, 0),
                CabinViewport.contentBox(-10, 100),
                CabinViewport.contentBox(100, 0),
                CabinViewport.contentBox(0, -5)}) {
            assertEquals(0f, part(box, CabinViewport.LEFT), 0f);
            assertEquals(0f, part(box, CabinViewport.TOP), 0f);
            assertEquals(0f, part(box, CabinViewport.WIDTH), 0f);
            assertEquals(0f, part(box, CabinViewport.HEIGHT), 0f);
        }
    }

    // ---------------- 点击命中 ----------------

    /** 框中央算在框内，框两侧的留白不算（那两块是空的，点它不该被当成点车厢）。 */
    @Test
    public void containsSeparatesTheBoxFromTheSideBands() {
        float[] box = CabinViewport.contentBox(REAL_W, REAL_H);
        float left = part(box, CabinViewport.LEFT);
        float w = part(box, CabinViewport.WIDTH);

        assertTrue("框中央必须在框内", CabinViewport.contains(left + w / 2f, REAL_H / 2f, box));
        assertFalse("左侧留白不该算框内",
                CabinViewport.contains(left / 2f, REAL_H / 2f, box));
        assertFalse("右侧留白不该算框内",
                CabinViewport.contains(left + w + (REAL_W - left - w) / 2f, REAL_H / 2f, box));
    }

    /** 边界值：左 / 上沿算在内，超出 1px 算在外。 */
    @Test
    public void containsIsInclusiveOnTheEdges() {
        float[] box = CabinViewport.contentBox(300, 100);        // 3:1，正好等于上限
        assertTrue(CabinViewport.contains(0f, 0f, box));
        assertTrue(CabinViewport.contains(300f, 100f, box));
        assertFalse(CabinViewport.contains(-1f, 50f, box));
        assertFalse(CabinViewport.contains(50f, 101f, box));
    }

    /** 空框 / null 框一律不命中（视图还没量过时的正常情况）。 */
    @Test
    public void containsRejectsEmptyOrNullBoxes() {
        assertFalse(CabinViewport.contains(10f, 10f, null));
        assertFalse(CabinViewport.contains(10f, 10f, new float[]{0f, 0f, 0f, 0f}));
        assertFalse(CabinViewport.contains(10f, 10f, new float[]{0f, 0f}));
    }

    /**
     * 上限比例的取值守卫生效：2.6 太小（车厢占不到半屏），5.6 太大（等于不修）。
     *
     * <p>把「为什么是 3.0」这个裁决钉住，避免后续有人随手改成 1.78 或 10。
     */
    @Test
    public void aspectLimitStaysInTheUsableBand() {
        assertTrue("上限不该小到让车厢只占半边", CabinViewport.MAX_ASPECT >= 2.2f);
        assertTrue("上限不该大到让车厢又被压成横杠", CabinViewport.MAX_ASPECT <= 4.0f);
    }
}
