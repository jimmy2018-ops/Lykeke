package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>钉的是什么</b>：用户实报「风量跟空调温度不是按照触摸屏设计的，这没办法触摸点击正确参数」。
 * 三块自绘控件原先都只判「点左半减一档 / 点右半加一档」，点第三段只到当前档 +1。
 * 现在按触点位置直接算档位，换算全部收在 {@link ClimateHitMath} 一处。
 *
 * <p>纯算术，不碰 View、不需要 Context，JVM 上直接验。
 */
public class ClimateHitMathTest {

    /** 风量：0 ~ 7 档、7 根竖条。 */
    private static final int FAN_MIN = ClimateState.FAN_MIN;
    private static final int FAN_MAX = ClimateState.FAN_MAX;
    /** 座椅：0 ~ 3 档、3 段。 */
    private static final int SEAT_MIN = ClimateState.SEAT_LEVEL_MIN;
    private static final int SEAT_MAX = ClimateState.SEAT_LEVEL_MAX;

    // ---------------- 1. 等分格子：点第几格就是第几档 ----------------

    /**
     * <b>本条是修用户那句话的关键</b>：点在第三格上，档位直接到第三档——
     * 不是「当前档 +1」。用 7 段、每段 100px 的布局算，第三格是 x∈[200,300)。
     */
    @Test
    public void tappingTheThirdSegmentJumpsStraightToTheThirdLevel() {
        assertEquals("第三格中间（x=250）→ 第 3 档（0 基下标 2 + 起档 0）",
                2, ClimateHitMath.levelAt(250f, 700, 7, FAN_MIN, FAN_MAX));
        assertEquals("第五格（x=450）→ 第 5 档", 4,
                ClimateHitMath.levelAt(450f, 700, 7, FAN_MIN, FAN_MAX));
        assertEquals("第一格（x=50）→ 第 1 档", 0,
                ClimateHitMath.levelAt(50f, 700, 7, FAN_MIN, FAN_MAX));
    }

    /** 最后一段的最右边仍算最后一档，不掉回 0、也不越界。 */
    @Test
    public void theRightEdgeStaysOnTheLastLevel() {
        assertEquals("x 正好等于总宽 → 最后一档", FAN_MAX,
                ClimateHitMath.levelAt(700f, 700, 8, FAN_MIN, FAN_MAX));
        assertEquals("x 超出总宽 → 夹到最后一档", FAN_MAX,
                ClimateHitMath.levelAt(9999f, 700, 8, FAN_MIN, FAN_MAX));
    }

    /** 左侧出界夹到第一档：点偏出去一点不该整次丢掉。 */
    @Test
    public void theLeftOverflowClampsToTheFirstLevel() {
        assertEquals(FAN_MIN, ClimateHitMath.levelAt(-500f, 700, 8, FAN_MIN, FAN_MAX));
    }

    /** 控件还没量到尺寸（extent 为 0）时给最小档，不崩、不返回负数。 */
    @Test
    public void zeroExtentFallsBackToTheMinimumLevel() {
        assertEquals(FAN_MIN, ClimateHitMath.levelAt(100f, 0, 8, FAN_MIN, FAN_MAX));
        assertEquals(FAN_MIN, ClimateHitMath.levelAt(100f, 700, 0, FAN_MIN, FAN_MAX));
    }

    /**
     * 座椅三段：点第三段直接到 3 档。
     *
     * <p>300px 分 3 段，每段 100px：x∈[200,300) 是第三段。
     *
     * <p><b>档位与段的对应</b>：座椅档位域是 0~3 共 4 个值，视觉只有 3 段
     * （0 档全灰、1/2/3 段依次点亮）。所以「点第 i 段」= 档位 {@code i+1}：
     * 调用方传 {@code minLevel = 1}，{@link ClimateHitMath#levelAt} 的通用公式
     * {@code minLevel + index} 正好给出 1/2/3。0 档（关闭）仍由方向键左键回到。
     */
    @Test
    public void tappingTheLastSeatSegmentReachesLevelThree() {
        assertEquals("点第三段 → 3 档", 3,
                ClimateHitMath.levelAt(250f, 300, 3, 1, SEAT_MAX));
        assertEquals("点第一段 → 1 档（关掉走方向键左键）", 1,
                ClimateHitMath.levelAt(50f, 300, 3, 1, SEAT_MAX));
        assertEquals("点第二段 → 2 档", 2,
                ClimateHitMath.levelAt(150f, 300, 3, 1, SEAT_MAX));
    }

    // ---------------- 2. 温度环：点 26° 就是 26° ----------------

    /** 环的几何：起始角 135°、扫 270°（与 {@code TempDialView} 同一组常量）。 */
    private static final float START_DEG = 135f;
    private static final float SWEEP_DEG = 270f;
    /** 圆心与半径（取 100 便于算坐标）。 */
    private static final float CX = 100f;
    private static final float CY = 100f;
    private static final float RADIUS = 80f;

    /** 环上某个温度对应的触点坐标（角度口径与 {@code drawArc} 一致）。 */
    private static float[] pointAt(float temp, float minTemp, float maxTemp) {
        float ratio = (temp - minTemp) / (maxTemp - minTemp);
        double deg = Math.toRadians(START_DEG + ratio * SWEEP_DEG);
        // drawArc 的 0° 在 3 点方向、顺时针为正：x = cx + r·cos，y = cy + r·sin
        float x = (float) (CX + RADIUS * Math.cos(deg));
        float y = (float) (CY + RADIUS * Math.sin(deg));
        return new float[]{x, y};
    }

    private static float tempAtPoint(float temp) {
        float[] p = pointAt(temp, ClimateState.TEMP_MIN, ClimateState.TEMP_MAX);
        return ClimateHitMath.tempAt(p[0], p[1], CX, CY, START_DEG, SWEEP_DEG,
                ClimateState.TEMP_MIN, ClimateState.TEMP_MAX, ClimateState.TEMP_STEP);
    }

    /**
     * <b>本条是用户那句话的正解</b>：点在环上 26° 的位置，温度直接变成 26°，
     * 而不是「当前温度 ±0.5」。逐个刻度都验一遍，避免只在中间段对。
     */
    @Test
    public void tappingADialTickJumpsStraightToThatTemperature() {
        for (float t = ClimateState.TEMP_MIN; t <= ClimateState.TEMP_MAX; t += 1f) {
            assertEquals("点 " + t + "° 的刻度就该到 " + t + "°", t, tempAtPoint(t), 0.001f);
        }
    }

    /** 端点在弧的两头：16° 与 30° 都必须点得到（它们正好落在弧的起点与终点）。 */
    @Test
    public void bothEndsOfTheArcAreReachable() {
        assertEquals(ClimateState.TEMP_MIN, tempAtPoint(ClimateState.TEMP_MIN), 0.001f);
        assertEquals(ClimateState.TEMP_MAX, tempAtPoint(ClimateState.TEMP_MAX), 0.001f);
    }

    /** 点得比刻度密一点时吸附到最近的一档：22.2 → 22.0、22.3 → 22.5。 */
    @Test
    public void betweenTicksSnapsToTheNearestStep() {
        assertEquals(22.0f, ClimateHitMath.snap(22.2f, 16f, 30f, 0.5f), 0.001f);
        assertEquals(22.5f, ClimateHitMath.snap(22.3f, 16f, 30f, 0.5f), 0.001f);
    }

    /**
     * 环上的缺口（弧没有画到的那一段）夹到两端之一：那是「再多也没有了」，
     * 不是「什么都不做」。
     *
     * <p><b>缺口在哪</b>：弧从 135° 起顺时针扫 270°，到 405°(=45°) 收口，
     * 缺的是 45°~135° 那 90°——屏幕坐标 y 向下，这一段正好是<b>正下方</b>。
     * （12 点方向是 270°，落在弧的中点，不是缺口；本条一开始就把它写反了，
     * 由单测自己抓出来。）
     */
    @Test
    public void theGapOfTheArcClampsToAnEnd() {
        // 指向正下方（6 点）：落在缺口里 → 必须给出两端之一，而不是中间值
        float x = CX;
        float y = CY + RADIUS;
        float temp = ClimateHitMath.tempAt(x, y, CX, CY, START_DEG, SWEEP_DEG,
                ClimateState.TEMP_MIN, ClimateState.TEMP_MAX, ClimateState.TEMP_STEP);
        assertTrue("缺口里必须夹到 16° 或 30° 之一，实际 " + temp,
                temp == ClimateState.TEMP_MIN || temp == ClimateState.TEMP_MAX);
    }

    /** 弧的中点（12 点方向，270°）确实是中间温度，不是缺口——与上一条互为对照。 */
    @Test
    public void theTwelveOClockDirectionIsTheMiddleOfTheArc() {
        float temp = ClimateHitMath.tempAt(CX, CY - RADIUS, CX, CY, START_DEG, SWEEP_DEG,
                ClimateState.TEMP_MIN, ClimateState.TEMP_MAX, ClimateState.TEMP_STEP);
        assertEquals("12 点是弧的中点：(16 + 30) / 2 = 23",
                23f, temp, 0.001f);
    }

    /** 正中心（没有方向）给最低温，不崩、不返回 NaN。 */
    @Test
    public void theExactCenterGivesTheLowestTemperature() {
        assertEquals(ClimateState.TEMP_MIN, ClimateHitMath.tempAt(CX, CY, CX, CY,
                START_DEG, SWEEP_DEG, ClimateState.TEMP_MIN, ClimateState.TEMP_MAX,
                ClimateState.TEMP_STEP), 0.001f);
    }

    /** 半径不影响结果：靠近圆心与贴着外圈点同一条角度，温度一致。 */
    @Test
    public void radiusDoesNotChangeTheTemperature() {
        float[] near = pointAt(24f, 16f, 30f);
        float[] far = pointAt(24f, 16f, 30f);
        float shrink = 0.2f;
        float nearX = CX + (near[0] - CX) * shrink;
        float nearY = CY + (near[1] - CY) * shrink;
        assertEquals(ClimateHitMath.tempAt(far[0], far[1], CX, CY, START_DEG, SWEEP_DEG,
                        16f, 30f, 0.5f),
                ClimateHitMath.tempAt(nearX, nearY, CX, CY, START_DEG, SWEEP_DEG,
                        16f, 30f, 0.5f), 0.001f);
    }

    /** 吸附结果永远落在上下限内（浮点乘除不能把 16.0 变成 15.9）。 */
    @Test
    public void snappingNeverEscapesTheRange() {
        assertEquals(16f, ClimateHitMath.snap(15.2f, 16f, 30f, 0.5f), 0.001f);
        assertEquals(30f, ClimateHitMath.snap(30.8f, 16f, 30f, 0.5f), 0.001f);
    }

    // ---------------- 3. 热区下限 ----------------

    /**
     * 窄控件也要够 48dp：车机触摸精度低，小于 48dp 的点按不准。
     * 这里验「至少该有多大」这条纯算术（真正的触摸范围在控件里用本方法的结果）。
     */
    @Test
    public void touchAreaNeverSinksBelow48Dp() {
        assertEquals("320dpi 上 48dp = 144px", 144,
                ClimateHitMath.atLeastMinTouch(60, 3f));
        assertEquals("已经够大就原样", 200, ClimateHitMath.atLeastMinTouch(200, 3f));
        assertTrue("风量条在 320dpi 上的热区必然 ≥ 144px",
                ClimateHitMath.atLeastMinTouch(140, 3f) >= 144);
    }
}
