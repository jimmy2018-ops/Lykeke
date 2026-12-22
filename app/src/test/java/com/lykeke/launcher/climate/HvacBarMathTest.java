package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 空调横向快控条的「操作 → 目标值」换算单测（纯 JVM，不碰 Android）。
 *
 * <p>逐条钉住派单的三条口径：点一下 = 循环；方向键 = 步进且越界钳制不循环；
 * 温度有方向、不循环，两侧各留 0.5℃ 步进。另外把格子总数与图标映射钉住——
 * 「六格排布」和「五种吹风格各有一套箭头」是这轮新加的两个不变量，
 * 漏掉一种模式会让用户看到错的方向图标。
 */
public class HvacBarMathTest {

    // ---------------- 排布 ----------------

    @Test
    public void barHasSixCells() {
        assertEquals("座椅 / 左温 / AC / 右温 / 风量 / 吹风方向", 6, HvacBarMath.COUNT);
    }

    // ---------------- 温度：有方向，不循环 ----------------

    @Test
    public void tapLeftHalfLowersByHalfDegree() {
        assertEquals(220, HvacBarMath.tempTarget(HvacBarMath.OP_LEFT, 225));
    }

    @Test
    public void tapRightHalfRaisesByHalfDegree() {
        assertEquals(230, HvacBarMath.tempTarget(HvacBarMath.OP_RIGHT, 225));
    }

    @Test
    public void tapRaisesByHalfDegree() {
        assertEquals(230, HvacBarMath.tempTarget(HvacBarMath.OP_TAP, 225));
    }

    @Test
    public void directionKeysStepByHalfDegree() {
        assertEquals(230, HvacBarMath.tempTarget(HvacBarMath.OP_UP, 225));
        assertEquals(220, HvacBarMath.tempTarget(HvacBarMath.OP_DOWN, 225));
    }

    @Test
    public void temperatureClampsToTheContractRange() {
        assertEquals(IHvacController.TEMP_TENTHS_MIN,
                HvacBarMath.tempTarget(HvacBarMath.OP_LEFT, IHvacController.TEMP_TENTHS_MIN + 5));
        assertEquals(IHvacController.TEMP_TENTHS_MAX,
                HvacBarMath.tempTarget(HvacBarMath.OP_RIGHT, IHvacController.TEMP_TENTHS_MAX - 5));
    }

    @Test
    public void temperatureNeverWrapsAround() {
        assertEquals(IHvacController.TEMP_TENTHS_MIN,
                HvacBarMath.tempTarget(HvacBarMath.OP_LEFT, IHvacController.TEMP_TENTHS_MIN));
        assertEquals(IHvacController.TEMP_TENTHS_MAX,
                HvacBarMath.tempTarget(HvacBarMath.OP_RIGHT, IHvacController.TEMP_TENTHS_MAX));
    }

    // ---------------- 风量：点一下循环，方向键步进 ----------------

    @Test
    public void fanTapCyclesThroughEveryLevel() {
        assertEquals(4, HvacBarMath.fanTarget(HvacBarMath.OP_TAP, 3));
        assertEquals(0, HvacBarMath.fanTarget(HvacBarMath.OP_TAP, ClimateState.FAN_MAX));
    }

    @Test
    public void fanStepClampsWithoutWrapping() {
        assertEquals(2, HvacBarMath.fanTarget(HvacBarMath.OP_DOWN, 3));
        assertEquals(4, HvacBarMath.fanTarget(HvacBarMath.OP_UP, 3));
        assertEquals(ClimateState.FAN_MIN,
                HvacBarMath.fanTarget(HvacBarMath.OP_DOWN, ClimateState.FAN_MIN));
        assertEquals(ClimateState.FAN_MAX,
                HvacBarMath.fanTarget(HvacBarMath.OP_UP, ClimateState.FAN_MAX));
    }

    // ---------------- 座椅：点一下循环，方向键步进 ----------------

    @Test
    public void seatTapCyclesThroughEveryLevel() {
        assertEquals(1, HvacBarMath.seatTarget(HvacBarMath.OP_TAP, 0));
        assertEquals(0, HvacBarMath.seatTarget(HvacBarMath.OP_TAP, ClimateState.SEAT_LEVEL_MAX));
    }

    @Test
    public void seatStepClampsWithoutWrapping() {
        assertEquals(0, HvacBarMath.seatTarget(HvacBarMath.OP_DOWN, 0));
        assertEquals(2, HvacBarMath.seatTarget(HvacBarMath.OP_UP, 1));
        assertEquals(ClimateState.SEAT_LEVEL_MIN,
                HvacBarMath.seatTarget(HvacBarMath.OP_DOWN, ClimateState.SEAT_LEVEL_MIN));
        assertEquals(ClimateState.SEAT_LEVEL_MAX,
                HvacBarMath.seatTarget(HvacBarMath.OP_UP, ClimateState.SEAT_LEVEL_MAX));
    }

    // ---------------- 吹风方向：点一下循环，方向键步进 ----------------

    @Test
    public void blowTapCyclesThroughEveryMode() {
        assertEquals(ClimateState.BLOW_FACE_FEET,
                HvacBarMath.blowTarget(HvacBarMath.OP_TAP, ClimateState.BLOW_FACE));
        assertEquals(ClimateState.BLOW_MIN,
                HvacBarMath.blowTarget(HvacBarMath.OP_TAP, ClimateState.BLOW_MAX));
    }

    @Test
    public void blowStepClampsWithoutWrapping() {
        assertEquals(ClimateState.BLOW_FACE,
                HvacBarMath.blowTarget(HvacBarMath.OP_DOWN, ClimateState.BLOW_FACE));
        assertEquals(ClimateState.BLOW_FEET_DEFROST,
                HvacBarMath.blowTarget(HvacBarMath.OP_UP, ClimateState.BLOW_FEET));
        assertEquals(ClimateState.BLOW_MIN,
                HvacBarMath.blowTarget(HvacBarMath.OP_DOWN, ClimateState.BLOW_MIN));
        assertEquals(ClimateState.BLOW_MAX,
                HvacBarMath.blowTarget(HvacBarMath.OP_UP, ClimateState.BLOW_MAX));
    }

    // ---------------- 操作语义 ----------------

    @Test
    public void onlyTapIsACycleOperation() {
        assertTrue(HvacBarMath.isCycleOp(HvacBarMath.OP_TAP));
        assertFalse(HvacBarMath.isCycleOp(HvacBarMath.OP_UP));
        assertFalse(HvacBarMath.isCycleOp(HvacBarMath.OP_DOWN));
        assertFalse(HvacBarMath.isCycleOp(HvacBarMath.OP_LEFT));
        assertFalse(HvacBarMath.isCycleOp(HvacBarMath.OP_RIGHT));
    }

    @Test
    public void upwardOperationsAreRightUpAndTap() {
        assertTrue(HvacBarMath.isUpwardOp(HvacBarMath.OP_RIGHT));
        assertTrue(HvacBarMath.isUpwardOp(HvacBarMath.OP_UP));
        assertTrue(HvacBarMath.isUpwardOp(HvacBarMath.OP_TAP));
        assertFalse(HvacBarMath.isUpwardOp(HvacBarMath.OP_LEFT));
        assertFalse(HvacBarMath.isUpwardOp(HvacBarMath.OP_DOWN));
    }

    @Test
    public void touchSplitsExactlyAtCellCenter() {
        assertEquals(HvacBarMath.OP_LEFT, HvacBarMath.halfOf(0, 100));
        assertEquals(HvacBarMath.OP_LEFT, HvacBarMath.halfOf(49, 100));
        assertEquals(HvacBarMath.OP_RIGHT, HvacBarMath.halfOf(50, 100));
        assertEquals(HvacBarMath.OP_RIGHT, HvacBarMath.halfOf(99, 100));
    }

    // ---------------- 图标映射 ----------------

    @Test
    public void iconOfMapsEveryCellKind() {
        assertEquals(HvacBarMath.ICON_SEAT, HvacBarMath.iconOf(HvacBarMath.KIND_SEAT));
        assertEquals(HvacBarMath.ICON_THERMOMETER, HvacBarMath.iconOf(HvacBarMath.KIND_TEMP_LEFT));
        assertEquals(HvacBarMath.ICON_THERMOMETER, HvacBarMath.iconOf(HvacBarMath.KIND_TEMP_RIGHT));
        assertEquals(HvacBarMath.ICON_AC, HvacBarMath.iconOf(HvacBarMath.KIND_AC));
        assertEquals(HvacBarMath.ICON_FAN, HvacBarMath.iconOf(HvacBarMath.KIND_FAN));
    }

    @Test
    public void blowIconMapsAllFiveModesToDistinctArrows() {
        assertEquals(HvacBarMath.ICON_BLOW_FACE, HvacBarMath.blowIcon(ClimateState.BLOW_FACE));
        assertEquals(HvacBarMath.ICON_BLOW_FACE_FEET,
                HvacBarMath.blowIcon(ClimateState.BLOW_FACE_FEET));
        assertEquals(HvacBarMath.ICON_BLOW_FEET, HvacBarMath.blowIcon(ClimateState.BLOW_FEET));
        assertEquals(HvacBarMath.ICON_BLOW_FEET_DEFROST,
                HvacBarMath.blowIcon(ClimateState.BLOW_FEET_DEFROST));
        assertEquals(HvacBarMath.ICON_BLOW_DEFROST, HvacBarMath.blowIcon(ClimateState.BLOW_DEFROST));
    }

    @Test
    public void unknownBlowModeFallsBackToFace() {
        assertEquals(HvacBarMath.ICON_BLOW_FACE, HvacBarMath.blowIcon(99));
    }
}
