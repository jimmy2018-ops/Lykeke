package com.lykeke.launcher.lighting;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 灯光快照构造单测（纯 JVM，零 Android 依赖）。
 */
public class LightingSnapshotTest {

    /** 六字段原样保留，顺序是近光 / 远光 / 前雾 / 后雾 / 日行 / 双闪。 */
    @Test
    public void constructorKeepsEveryField() {
        LightingSnapshot snapshot = new LightingSnapshot(true, false, true, false, true, false);
        assertTrue(snapshot.dippedBeamOn);
        assertFalse(snapshot.mainBeamOn);
        assertTrue(snapshot.frontFogOn);
        assertFalse(snapshot.rearFogOn);
        assertTrue(snapshot.daytimeRunningOn);
        assertFalse(snapshot.hazardFlasherOn);
        assertFalse("有灯亮着就不是全关", snapshot.allOff());
    }

    /** 六灯全灭时 allOff 为真。 */
    @Test
    public void allOffDetectsEveryLampDark() {
        LightingSnapshot snapshot = new LightingSnapshot(false, false, false, false, false, false);
        assertTrue(snapshot.allOff());
    }

    /** 任一灯亮即非全关（逐位验证，防止某一位漏判）。 */
    @Test
    public void anySingleLampDefeatsAllOff() {
        assertFalse(new LightingSnapshot(true, false, false, false, false, false).allOff());
        assertFalse(new LightingSnapshot(false, true, false, false, false, false).allOff());
        assertFalse(new LightingSnapshot(false, false, true, false, false, false).allOff());
        assertFalse(new LightingSnapshot(false, false, false, true, false, false).allOff());
        assertFalse(new LightingSnapshot(false, false, false, false, true, false).allOff());
        assertFalse(new LightingSnapshot(false, false, false, false, false, true).allOff());
    }
}
