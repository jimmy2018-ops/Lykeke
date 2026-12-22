package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么必须单测</b>：屏保是本工程唯一「长时间停在屏上」的画面。位置算越界一次，
 * 时钟就跑到屏幕外面去了——用户看到的是黑屏。而这类错只在特定分钟 + 特定屏宽上才触发，
 * 实拍完全碰不到。这里逐条钉：
 * <ol>
 *   <li>偏移量恒落在可游走范围内（不越界，含负数步号与超大步号）；</li>
 *   <li>文字块左上角恒在屏幕内（含屏比极端的 1024×600 与 1280×720）；</li>
 *   <li>同一分钟算出的位置稳定（同输入同结果），相邻分钟确实换位（不是不动）；</li>
 *   <li>文字放不下时退化成居中（游走范围 0），而不是给出负坐标。</li>
 * </ol>
 */
public class ScreensaverDriftTest {

    /** 三档目标车机屏：1280×720 / 1080×600 / 1024×600。 */
    private static final int[][] SCREENS = {{1280, 720}, {1080, 600}, {1024, 600}};

    private static final int[] TEXT = {420, 180};

    // ---------------- 步号 ----------------

    @Test
    public void stepWrapsWithinThePeriod() {
        for (long minute = 0; minute < 24L * 60L * 3L; minute++) {
            int step = ScreensaverDrift.stepOf(minute);
            assertTrue("步号越界: minute=" + minute + " step=" + step,
                    step >= 0 && step < ScreensaverDrift.STEPS);
        }
    }

    @Test
    public void negativeMinuteStillGivesALegalStep() {
        assertEquals(ScreensaverDrift.STEPS - 1, ScreensaverDrift.stepOf(-1));
        assertTrue(ScreensaverDrift.stepOf(-100000) >= 0);
    }

    @Test
    public void sameMinuteGivesTheSameStep() {
        assertEquals(ScreensaverDrift.stepOf(123), ScreensaverDrift.stepOf(123));
        assertEquals("同一分钟在两个周期里是同一位置",
                ScreensaverDrift.stepOf(5),
                ScreensaverDrift.stepOf(5 + ScreensaverDrift.PERIOD_MINUTES));
    }

    // ---------------- 偏移量 ----------------

    @Test
    public void offsetsStayInsideTheTravelRange() {
        int travel = 500;
        for (int step = 0; step < ScreensaverDrift.STEPS; step++) {
            int x = ScreensaverDrift.offsetX(step, travel);
            int y = ScreensaverDrift.offsetY(step, travel);
            assertTrue("横向越界: step=" + step + " x=" + x, x >= 0 && x <= travel);
            assertTrue("纵向越界: step=" + step + " y=" + y, y >= 0 && y <= travel);
        }
    }

    @Test
    public void offsetsNeverGoNegativeForWeirdSteps() {
        for (int step : new int[]{-9999, -1, 0, 1, ScreensaverDrift.STEPS, 99999}) {
            assertTrue(ScreensaverDrift.offsetX(step, 300) >= 0);
            assertTrue(ScreensaverDrift.offsetY(step, 300) >= 0);
            assertTrue(ScreensaverDrift.offsetX(step, 300) <= 300);
            assertTrue(ScreensaverDrift.offsetY(step, 300) <= 300);
        }
    }

    @Test
    public void zeroTravelMeansNoMovement() {
        assertEquals(0, ScreensaverDrift.offsetX(7, 0));
        assertEquals(0, ScreensaverDrift.offsetY(7, 0));
        assertEquals(0, ScreensaverDrift.offsetX(7, -50));
    }

    /**
     * 相邻分钟确实换位：屏保的防烧屏作用全靠这一条。
     *
     * <p>只看「有一个方向动了」不算：横纵要各有一条会动的步，
     * 否则轨迹会塌成一条直线（屏幕中间那条线上的像素反而一直被点亮）。
     */
    @Test
    public void consecutiveMinutesDoMoveTheClock() {
        int travel = 400;
        int moved = 0;
        for (int step = 0; step < ScreensaverDrift.STEPS; step++) {
            int next = (step + 1) % ScreensaverDrift.STEPS;
            if (ScreensaverDrift.offsetX(step, travel) != ScreensaverDrift.offsetX(next, travel)) {
                moved++;
            }
        }
        assertTrue("横向几乎每分钟都在换位（一轮至少 50 步）", moved >= 50);

        int movedY = 0;
        for (int step = 0; step < ScreensaverDrift.STEPS; step++) {
            int next = (step + 1) % ScreensaverDrift.STEPS;
            if (ScreensaverDrift.offsetY(step, travel) != ScreensaverDrift.offsetY(next, travel)) {
                movedY++;
            }
        }
        assertTrue("纵向也在换位（一轮至少 50 步）", movedY >= 50);
    }

    // ---------------- 可游走范围 ----------------

    @Test
    public void travelLeavesRoomForSafetyInsets() {
        int travel = ScreensaverDrift.travelX(1000, 200);
        assertEquals(1000 - 200 - (int) (1000 * ScreensaverDrift.SAFE_INSET_RATIO) * 2, travel);
    }

    @Test
    public void textTooWideLeavesNoTravelInsteadOfNegative() {
        assertEquals(0, ScreensaverDrift.travelX(400, 400));
        assertEquals("文字比屏还宽也不给负数", 0, ScreensaverDrift.travelX(200, 900));
        assertEquals(0, ScreensaverDrift.travelY(0, 100));
    }

    // ---------------- 文字块左上角 ----------------

    @Test
    public void textBlockNeverLeavesTheScreen() {
        for (int[] screen : SCREENS) {
            for (int step = 0; step < ScreensaverDrift.STEPS; step++) {
                int[] position = ScreensaverDrift.positionOf(step, screen[0], screen[1],
                        TEXT[0], TEXT[1]);
                assertTrue("左侧跑出屏幕: " + screen[0] + "×" + screen[1] + " step=" + step, 
                        position[0] >= 0);
                assertTrue("上侧跑出屏幕: " + screen[0] + "×" + screen[1] + " step=" + step,
                        position[1] >= 0);
                assertTrue("右侧跑出屏幕: " + screen[0] + "×" + screen[1] + " step=" + step,
                        position[0] + TEXT[0] <= screen[0]);
                assertTrue("下侧跑出屏幕: " + screen[0] + "×" + screen[1] + " step=" + step,
                        position[1] + TEXT[1] <= screen[1]);
            }
        }
    }

    @Test
    public void oversizedTextIsPinnedToTheOrigin() {
        int[] position = ScreensaverDrift.positionOf(3, 300, 300, 900, 900);
        assertEquals("放不下时文字贴住左上角，不给负坐标", 0, position[0]);
        assertEquals(0, position[1]);
    }

    @Test
    public void positionIsStableForTheSameStep() {
        int[] first = ScreensaverDrift.positionOf(9, 1280, 720, TEXT[0], TEXT[1]);
        int[] second = ScreensaverDrift.positionOf(9, 1280, 720, TEXT[0], TEXT[1]);
        assertEquals(first[0], second[0]);
        assertEquals(first[1], second[1]);
    }

    @Test
    public void positionAlwaysReturnsTwoEntries() {
        assertEquals(2, ScreensaverDrift.positionOf(0, 0, 0, 0, 0).length);
        assertEquals(2, ScreensaverDrift.positionOf(-5, 1024, 600, TEXT[0], TEXT[1]).length);
    }

    // ---------------- 分钟换算 ----------------

    @Test
    public void minuteOfDayIsWithinOneDay() {
        assertEquals(0, ScreensaverView.minuteOfDay(0));
        assertEquals(1, ScreensaverView.minuteOfDay(ClockFormat.MINUTE_MS));
        assertEquals(1439, ScreensaverView.minuteOfDay(ClockFormat.DAY_MS - 1));
        assertEquals("跨天后归零", 0, ScreensaverView.minuteOfDay(ClockFormat.DAY_MS));
    }
}
