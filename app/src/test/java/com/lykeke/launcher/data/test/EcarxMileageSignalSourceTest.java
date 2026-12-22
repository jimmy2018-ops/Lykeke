package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.lykeke.launcher.data.EcarxMileageSignalSource;

import org.junit.Test;

/**
 * 820A 仪表里程信号源单测（纯 JVM）。
 *
 * <p>真实反射调 {@code VehicleAPI.get(ctx).getDashboard().geMileageInfo()} 需 820A 真机验证。
 * 本测试覆盖可在 JVM 跑通的降级逻辑：SDK 不可达时返回 null、不抛异常、reason 不为 null。
 */
public class EcarxMileageSignalSourceTest {

    /** vehicleApi=null：读快照返回 null 降级、绝不崩。 */
    @Test
    public void nullVehicleApiDegradesWithoutCrash() {
        EcarxMileageSignalSource source = new EcarxMileageSignalSource(null);
        try {
            assertNull("vehicleApi=null 应返回 null 降级", source.readSnapshot());
        } catch (RuntimeException e) {
            throw new AssertionError("readSnapshot() 不应抛异常", e);
        }
    }

    /** 幂等：重复读稳定返回 null（源无状态）。 */
    @Test
    public void readSnapshotIsIdempotent() {
        EcarxMileageSignalSource source = new EcarxMileageSignalSource(null);
        for (int i = 0; i < 5; i++) {
            try {
                assertNull("重复调用应稳定返回 null", source.readSnapshot());
            } catch (RuntimeException e) {
                throw new AssertionError("重复 readSnapshot() 不应抛异常", e);
            }
        }
    }

    /** reason() 契约：返回非 null（空串），而不是 null。 */
    @Test
    public void reasonNeverNull() {
        EcarxMileageSignalSource source = new EcarxMileageSignalSource(null);
        assertNotNull("reason() 不应返回 null", source.reason());
    }
}
