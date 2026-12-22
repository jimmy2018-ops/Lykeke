package com.lykeke.launcher.daynight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 *
 * <p>真实反射链 {@code ServiceManager → ECarXCarSystemsettingManager.CB_DayNightMode}
 * 需 820A 真机（com.ecarx.* 类在开发机上不存在）。本测试覆盖 JVM 可跑通的接线与降级：
 * <ul>
 *   <li>注入伪写入器：apply() 真正换挡时把模式写出去，同挡重放不重复写；</li>
 *   <li>注入 null 写入器（非 820A / 能力门关）：apply() 照常换挡派发，绝不崩；</li>
 *   <li>非法模式（-1/2）不写、不派发；</li>
 *   <li>写入器抛异常被吞掉，界面已完成的状态不被回滚。</li>
 * </ul>
 */
public class DayNightApplierSystemWriterTest {

    /** 记录每次 write(mode) 的伪写入器。 */
    private static final class RecordingWriter implements IDayNightSystemWriter {
        final List<Integer> writes = new ArrayList<Integer>();

        @Override
        public boolean write(int mode) {
            writes.add(Integer.valueOf(mode));
            return true;
        }
    }

    /** 永远抛异常的写入器：验证 apply() 不被它带崩。 */
    private static final class ThrowingWriter implements IDayNightSystemWriter {
        @Override
        public boolean write(int mode) {
            throw new IllegalStateException("反射链在真机上可能抛的任何 Throwable");
        }
    }

    /** 同挡重放只派发一次监听、也只写一次系统设置。 */
    @Test
    public void applyChangedModeWritesSystemOnce() {
        RecordingWriter writer = new RecordingWriter();
        DayNightApplier applier = new DayNightApplier(null, writer);
        final List<Integer> seen = new ArrayList<Integer>();
        applier.addListener(new IDayNightController.Listener() {
            @Override
            public void onModeChanged(int newMode) {
                seen.add(Integer.valueOf(newMode));
            }

            @Override
            public void onError(String reason) {
            }
        });

        assertTrue(applier.apply(DayNightHelper.MODE_NIGHT));
        assertTrue("换挡后应写系统设置", writer.writes.size() == 1);
        assertEquals(Integer.valueOf(DayNightHelper.MODE_NIGHT), writer.writes.get(0));
        assertEquals(1, seen.size());

        // 同挡重放：changed=false，不重复写系统
        assertFalse(applier.apply(DayNightHelper.MODE_NIGHT));
        assertEquals("同挡重放不得重复写系统", 1, writer.writes.size());

        // 再换回日间：又写一次
        assertTrue(applier.apply(DayNightHelper.MODE_DAY));
        assertEquals("换挡应再写一次系统", 2, writer.writes.size());
        assertEquals(Integer.valueOf(DayNightHelper.MODE_DAY), writer.writes.get(1));
    }

    /** null 写入器（非 820A）：apply() 完全照旧，不崩、换挡派发正常。 */
    @Test
    public void nullWriterKeepsApplyWorking() {
        DayNightApplier applier = new DayNightApplier(null, null);
        final List<Integer> seen = new ArrayList<Integer>();
        applier.addListener(new IDayNightController.Listener() {
            @Override
            public void onModeChanged(int newMode) {
                seen.add(Integer.valueOf(newMode));
            }

            @Override
            public void onError(String reason) {
            }
        });

        assertTrue(applier.apply(DayNightHelper.MODE_DAY));
        assertTrue(applier.apply(DayNightHelper.MODE_NIGHT));
        assertEquals(2, seen.size());
    }

    /** 写入器抛异常：apply() 仍然返回 true（界面已切换），不把异常抛给调用方。 */
    @Test
    public void throwingWriterDoesNotBreakApply() {
        DayNightApplier applier = new DayNightApplier(null, new ThrowingWriter());
        try {
            assertTrue(applier.apply(DayNightHelper.MODE_NIGHT));
            assertTrue(applier.apply(DayNightHelper.MODE_DAY));
        } catch (Throwable t) {
            throw new AssertionError("写入器异常不应穿透 apply()", t);
        }
    }

    /** 非法模式：不写系统、不派发监听、返回 false。 */
    @Test
    public void invalidModeIsIgnored() {
        RecordingWriter writer = new RecordingWriter();
        DayNightApplier applier = new DayNightApplier(null, writer);

        assertFalse(applier.apply(-1));
        assertFalse(applier.apply(2));
        assertEquals("非法模式不得触发系统写", 0, writer.writes.size());
        assertEquals(DayNightHelper.MODE_UNSET, applier.appliedMode());
    }

    /** 兼容旧构造（public 单参）：无写入器路径与本轮接线一致。 */
    @Test
    public void legacyConstructorBehavesLikeNullWriter() {
        DayNightApplier applier = new DayNightApplier(null);
        assertTrue(applier.apply(DayNightHelper.MODE_NIGHT));
        assertFalse(applier.apply(DayNightHelper.MODE_NIGHT));
    }
}
