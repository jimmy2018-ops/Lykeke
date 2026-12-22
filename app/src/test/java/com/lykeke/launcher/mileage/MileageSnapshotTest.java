package com.lykeke.launcher.mileage;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 仪表里程快照构造单测（纯 JVM，零 Android 依赖）。
 */
public class MileageSnapshotTest {

    /** 五字段原样保留，里程是 long（不会在 10 万公里级溢出）。 */
    @Test
    public void constructorKeepsEveryField() {
        MileageSnapshot snapshot = new MileageSnapshot(123456L, 67L, 2097921, 80, 4);
        assertEquals(123456L, snapshot.totalMileage);
        assertEquals(67L, snapshot.tripMileage);
        assertEquals(2097921, snapshot.handBrakeStatus);
        assertEquals(80, snapshot.fuelLevel);
        assertEquals(4, snapshot.accStatus);
    }

    /** 不可用时全填 -1：文案层据此显示占位符，不显示「0km」。 */
    @Test
    public void unavailableFieldsUseNegativeOne() {
        long unknown = MileageSnapshot.UNKNOWN;
        MileageSnapshot snapshot = new MileageSnapshot(unknown, unknown,
                (int) unknown, (int) unknown, (int) unknown);
        assertEquals(-1L, snapshot.totalMileage);
        assertEquals(-1L, snapshot.tripMileage);
        assertEquals(-1, snapshot.handBrakeStatus);
        assertEquals(-1, snapshot.fuelLevel);
        assertEquals(-1, snapshot.accStatus);
    }

    /** 零里程是合法读数（新车），不能被当成不可用。 */
    @Test
    public void zeroMileageIsValidReading() {
        MileageSnapshot snapshot = new MileageSnapshot(0L, 0L, 2097922, 0, 1);
        assertEquals(0L, snapshot.totalMileage);
        assertEquals(0L, snapshot.tripMileage);
        assertEquals(0, snapshot.fuelLevel);
    }
}
