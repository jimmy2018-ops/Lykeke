package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.lykeke.launcher.data.EcarxEnergySignalSource;

import org.junit.Test;

/**
 * 820A 能量信号源单测（纯 JVM）。
 *
 * <p>真实反射调 {@code VehicleAPI.get(ctx).getNewEnergy()} 需 820A 真机验证
 * （com.ecarx.* 类在开发机上不存在）。本测试覆盖可在 JVM 跑通的降级与生命周期：
 * <ul>
 *   <li>vehicleApi=null（非 820A / 模拟器）→ readSnapshot() 返回 null、不抛异常；</li>
 *   <li>release() 幂等，重复调用不抛异常（Host.stop() 可能被多路径触发）；</li>
 *   <li>reason() 绝不返回 null。</li>
 * </ul>
 */
public class EcarxEnergySignalSourceTest {

    /** vehicleApi=null：读快照返回 null 降级、绝不崩。 */
    @Test
    public void nullVehicleApiDegradesWithoutCrash() {
        EcarxEnergySignalSource source = new EcarxEnergySignalSource(null);
        try {
            assertNull("vehicleApi=null 应返回 null 降级", source.readSnapshot());
        } catch (RuntimeException e) {
            throw new AssertionError("readSnapshot() 不应抛异常", e);
        }
    }

    /** 未注册过回调时 release() 也要安全返回（幂等）。 */
    @Test
    public void releaseIsIdempotentWithoutRegistration() {
        EcarxEnergySignalSource source = new EcarxEnergySignalSource(null);
        try {
            source.release();
            source.release();
            source.release();
        } catch (RuntimeException e) {
            throw new AssertionError("release() 不应抛异常", e);
        }
    }

    /** 释放后仍可读（返回 null 降级），不会因状态被置位而崩溃。 */
    @Test
    public void readAfterReleaseDegradesWithoutCrash() {
        EcarxEnergySignalSource source = new EcarxEnergySignalSource(null);
        source.release();
        try {
            assertNull("释放后应继续返回 null 降级", source.readSnapshot());
        } catch (RuntimeException e) {
            throw new AssertionError("释放后 readSnapshot() 不应抛异常", e);
        }
    }

    /** reason() 契约：返回非 null（空串），而不是 null。 */
    @Test
    public void reasonNeverNull() {
        EcarxEnergySignalSource source = new EcarxEnergySignalSource(null);
        assertNotNull("reason() 不应返回 null", source.reason());
        source.release();
        assertNotNull("释放后 reason() 仍不应返回 null", source.reason());
    }
}
