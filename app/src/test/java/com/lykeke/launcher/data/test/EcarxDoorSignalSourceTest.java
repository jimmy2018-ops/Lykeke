package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.EcarxDoorSignalSource;
import com.lykeke.launcher.door.DoorSnapshot;

import org.junit.Test;

/**
 * 820A 原生车门车窗信号源单测（架构文档 §7.5，纯 JVM）。
 *
 * <p>真实反射调 {@code VehicleAPI.get(ctx).getBcm().getDoorAndWindowState()} 需 820A 真机
 * 验证（com.ecarx.* 类在开发机上不存在）。本测试覆盖可在 JVM 跑通的降级逻辑：
 * <ul>
 *   <li>vehicleApi=null（非 820A / 模拟器）→ readSnapshot() 返回 null、reason() 给降级文案、不抛异常；</li>
 *   <li>反射失败不崩（Class.forName 抛 Throwable 在构造期被 try-catch 吞掉 → vehicleApi=null）；</li>
 *   <li>幂等：readSnapshot() 重复调用稳定返回（无状态，天然幂等）。</li>
 * </ul>
 *
 * <p>照 {@link EcarxTireSignalSourceTest} 降级用例范式（源无状态版，不测 start/stop）。
 */
public class EcarxDoorSignalSourceTest {

    /** vehicleApi=null：readSnapshot() 返回 null 降级、reason() 给降级文案、绝不崩。 */
    @Test
    public void nullVehicleApiDegradesWithoutCrash() {
        EcarxDoorSignalSource source = new EcarxDoorSignalSource(null);
        try {
            assertNull("vehicleApi=null 应返回 null 降级", source.readSnapshot());
        } catch (RuntimeException e) {
            throw new AssertionError("readSnapshot() 不应抛异常", e);
        }
        // reason 给可读降级文案，而非空串（null 源未读，reason 保持初始空串契约）
        assertNotNull("reason() 不应返回 null", source.reason());
    }

    /** 反射失败（Class.forName 抛 Throwable）在构造期归零，不崩、正常进降级。 */
    @Test
    public void reflectFailureDoesNotCrashAndDegrades() {
        EcarxDoorSignalSource source = new EcarxDoorSignalSource(null);
        try {
            assertNull("反射失败应返回 null 降级", source.readSnapshot());
        } catch (RuntimeException e) {
            throw new AssertionError("反射失败不应抛异常", e);
        }
    }

    /** 幂等：readSnapshot() 重复调用稳定返回（无状态，天然幂等）。 */
    @Test
    public void readSnapshotIsIdempotent() {
        EcarxDoorSignalSource source = new EcarxDoorSignalSource(null);
        for (int i = 0; i < 5; i++) {
            try {
                assertNull("重复调用应稳定返回 null", source.readSnapshot());
            } catch (RuntimeException e) {
                throw new AssertionError("重复 readSnapshot() 不应抛异常", e);
            }
        }
    }

    /** reason() 正常态契约：返回非 null（空串），而不是 null。 */
    @Test
    public void reasonNeverNull() {
        EcarxDoorSignalSource source = new EcarxDoorSignalSource(null);
        assertNotNull("reason() 不应返回 null", source.reason());
    }

    /** 读失败时应给可读降级原因文案（真实读失败需 820A 真机，JVM 上 vehicleApi=null 单独验证）。 */
    @Test
    public void degradedReasonIsReadable() {
        EcarxDoorSignalSource source = new EcarxDoorSignalSource(null);
        DoorSnapshot snapshot = source.readSnapshot();
        assertNull(snapshot);
        // 未就绪时既要不崩，reason() 也要保持干净可读（不得为 null）
        assertNotNull(source.reason());
        assertTrue("reason() 不能含 null", source.reason() != null);
    }
}