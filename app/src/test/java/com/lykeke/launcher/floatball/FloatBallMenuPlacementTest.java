package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 菜单展开方位单测（纯 JVM）。
 *
 * <p><b>锁住三件事</b>：
 * <ol>
 *       气泡与菜单贴窗口同一侧，于是菜单整块盖住气泡——实拍（API 19 / 1280×768）：
 *       窗口 {@code [1046,0][1266,396]}，气泡 {@code [1230,360][1266,396]}，
 *       球正压在「新开浮动窗口」那一行上，用户看到「一点球球就没了」。
 *       现在窗口 = 菜单宽 + 气泡宽，两块各占一列，本测试逐格验证重叠面积为 0；</li>
 *   <li><b>气泡不跳</b>：展开前后气泡的屏幕坐标必须逐像素相同（用户亲手拖的位置不能被否掉）；</li>
 *   <li><b>窗口不出屏</b>：四个角、两块屏、越界输入都要把整块窗口夹回屏幕内。</li>
 * </ol>
 */
public class FloatBallMenuPlacementTest {

    private static final int SCREEN_W = 1024;
    private static final int SCREEN_H = 600;
    private static final int BALL = 48;
    private static final int MENU_W = 220;
    private static final int MENU_H = 268;

    /** 气泡展开后的屏幕 x：窗口原点 + 气泡在窗口内的左偏移。 */
    private static int bubbleScreenX(FloatBallMenuPlacement p) {
        return p.windowX() + p.ballRect(BALL, BALL)[0];
    }

    /** 气泡展开后的屏幕 y：窗口原点 + 气泡在窗口内的上偏移。 */
    private static int bubbleScreenY(FloatBallMenuPlacement p) {
        return p.windowY() + p.ballRect(BALL, BALL)[1];
    }

    private static boolean overlaps(int[] a, int[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    @Test
    public void windowIsWideEnoughForBothColumns() {
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                SCREEN_W - BALL, 0, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
        assertEquals("窗口宽必须是「菜单 + 气泡」两列", MENU_W + BALL, placement.windowWidth());
        assertEquals("窗口高取菜单与气泡的高者", MENU_H, placement.windowHeight());
    }

    @Test
    public void topRightKeepsMenuOnTheLeftAndBallStaysPut() {
        int anchorX = SCREEN_W - BALL;
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                anchorX, 0, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
        assertTrue("右上角时菜单该在气泡左侧", placement.bubbleAtRight());
        assertFalse(placement.bubbleAtBottom());
        assertEquals("气泡屏幕 x 必须与展开前相同", anchorX, bubbleScreenX(placement));
        assertEquals(0, bubbleScreenY(placement));
        assertFalse("菜单与气泡不许相交",
                overlaps(placement.menuRect(MENU_W, MENU_H), placement.ballRect(BALL, BALL)));
    }

    @Test
    public void topLeftFlipsMenuToTheRightAndBallStaysPut() {
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                0, 0, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
        assertFalse("左边放不下菜单，应翻到气泡右侧", placement.bubbleAtRight());
        assertEquals(0, placement.windowX());
        assertEquals("气泡屏幕 x 仍是 0", 0, bubbleScreenX(placement));
        assertFalse(overlaps(placement.menuRect(MENU_W, MENU_H), placement.ballRect(BALL, BALL)));
    }

    @Test
    public void bottomLeftFlipsBothAxes() {
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                0, SCREEN_H - BALL, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
        assertFalse(placement.bubbleAtRight());
        assertTrue("下方放不下菜单，应改成下沿对齐", placement.bubbleAtBottom());
        assertEquals(SCREEN_H - BALL, bubbleScreenY(placement));
        assertFalse(overlaps(placement.menuRect(MENU_W, MENU_H), placement.ballRect(BALL, BALL)));
    }

    @Test
    public void bottomRightFlipsVerticallyOnly() {
        int anchorX = SCREEN_W - BALL;
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                anchorX, SCREEN_H - BALL, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
        assertTrue(placement.bubbleAtRight());
        assertTrue(placement.bubbleAtBottom());
        assertEquals(anchorX, bubbleScreenX(placement));
        assertEquals(SCREEN_H - BALL, bubbleScreenY(placement));
        assertFalse(overlaps(placement.menuRect(MENU_W, MENU_H), placement.ballRect(BALL, BALL)));
    }

    @Test
    public void windowNeverEscapesScreen() {
        int width = MENU_W + BALL;
        int height = MENU_H;
        for (int x = -200; x <= SCREEN_W + 200; x += 40) {
            for (int y = -200; y <= SCREEN_H + 200; y += 40) {
                FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                        x, y, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
                String where = "x=" + x + " y=" + y;
                assertTrue(where, placement.windowX() >= 0);
                assertTrue(where, placement.windowY() >= 0);
                assertTrue(where, placement.windowX() + width <= SCREEN_W);
                assertTrue(where, placement.windowY() + height <= SCREEN_H);
            }
        }
    }

    /**
     * 全屏幕扫描：<b>菜单与气泡在任何落点都不许重叠</b>。
     *
     * 两者也完全重合（气泡整个落在菜单矩形里）。
     */
    @Test
    public void menuNeverCoversTheBallAnywhereOnScreen() {
        for (int x = 0; x <= SCREEN_W - BALL; x += 8) {
            for (int y = 0; y <= SCREEN_H - BALL; y += 8) {
                FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                        x, y, BALL, BALL, MENU_W, MENU_H, SCREEN_W, SCREEN_H);
                String where = "x=" + x + " y=" + y;
                assertFalse(where + " 菜单盖住了气泡", overlaps(
                        placement.menuRect(MENU_W, MENU_H), placement.ballRect(BALL, BALL)));
            }
        }
    }

    @Test
    public void oversizedMenuPinsToOriginInsteadOfNegative() {
        FloatBallMenuPlacement placement = FloatBallMenuPlacement.of(
                0, 0, BALL, BALL, SCREEN_W + 100, SCREEN_H + 100, SCREEN_W, SCREEN_H);
        assertEquals(0, placement.windowX());
        assertEquals(0, placement.windowY());
    }
}
