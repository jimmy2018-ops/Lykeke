package com.lykeke.launcher.energy;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 能量快照构造单测（纯 JVM，零 Android 依赖）。
 *
 * <p>覆盖两个构造：非插混两参构造（续航三项固定不可用）与插混五参构造。
 */
public class EnergySnapshotTest {

    /** 两参构造：续航三项统一为不可用，不是 0（0 会被误读成「续航 0km」）。 */
    @Test
    public void nonPhevConstructorMarksEnduranceUnavailable() {
        EnergySnapshot snapshot = new EnergySnapshot(3, 2);
        assertEquals(3, snapshot.batteryStatus);
        assertEquals(2, snapshot.driveMode);
        assertEquals(EnergySnapshot.UNKNOWN, snapshot.enduranceByEle);
        assertEquals(EnergySnapshot.UNKNOWN, snapshot.enduranceByFuel);
        assertEquals(EnergySnapshot.UNKNOWN, snapshot.enduranceElePct, 0f);
    }

    /** 五参构造：全字段原样保留，不钳制不改写。 */
    @Test
    public void fullConstructorKeepsEveryField() {
        EnergySnapshot snapshot = new EnergySnapshot(4, 2, 45, 320, 0.35f);
        assertEquals(4, snapshot.batteryStatus);
        assertEquals(2, snapshot.driveMode);
        assertEquals(45, snapshot.enduranceByEle);
        assertEquals(320, snapshot.enduranceByFuel);
        assertEquals(0.35f, snapshot.enduranceElePct, 0.0001f);
    }

    /** 不可用常量固定为 -1：文案层靠它区分「读不到」与「读到 0」。 */
    @Test
    public void unknownConstantIsNegativeOne() {
        assertEquals(-1, EnergySnapshot.UNKNOWN);
        assertEquals(-1f, EnergySnapshot.UNKNOWN, 0f);
    }
}
