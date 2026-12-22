package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertFalse;

import com.lykeke.launcher.data.EcarxSystemSettingWriter;

import org.junit.Test;

/**
 *
 * <p>真实反射链（ServiceManager → ECarXCarSystemsettingManager.CB_DayNightMode）
 * 需 820A 真机。本测试只覆盖 JVM 可跑的降级路径：
 * <ul>
 *   <li>null context → load 失败，write() 返回 false，绝不崩；</li>
 *   <li>非法模式（-1/2）返回 false，绝不崩。</li>
 * </ul>
 */
public class EcarxSystemSettingWriterTest {

    /** null context：load 阶段不崩，write 返回 false。 */
    @Test
    public void nullContextReturnsFalseAndDoesNotCrash() {
        EcarxSystemSettingWriter writer = new EcarxSystemSettingWriter(null);
        try {
            assertFalse("null context 应返回 false", writer.write(0));
            assertFalse("null context 应返回 false", writer.write(1));
        } catch (Throwable t) {
            throw new AssertionError("write() 不应抛异常", t);
        }
    }

    /** 非法模式一律不写，返回 false。 */
    @Test
    public void invalidModeReturnsFalse() {
        EcarxSystemSettingWriter writer = new EcarxSystemSettingWriter(null);
        assertFalse(writer.write(-1));
        assertFalse(writer.write(2));
        assertFalse(writer.write(100));
    }

    /** 多次调用幂等（load 失败缓存在 loadFailed，不重试）。 */
    @Test
    public void writeIsIdempotentWhenUnavailable() {
        EcarxSystemSettingWriter writer = new EcarxSystemSettingWriter(null);
        for (int i = 0; i < 5; i++) {
            assertFalse(writer.write(0));
        }
    }
}
