package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 整分钟对齐的刷新延迟单测。
 *
 * <p>背景：壁纸大字时间与 Dock 时间槽必须「到分钟一致」。壁纸侧原来用固定 30 秒 tick，
 * 整分钟跳变后会有一段最长 30 秒的窗口仍显示上一分钟，实测到过两处差一分钟。
 * 现在两侧都用「到下一个整分钟还剩多少毫秒」来排下一次刷新，本类锁住这条算式。
 *
 * <p>算式只依赖入参，不碰 System.currentTimeMillis()，因此可纯 JVM 单测。
 */
public class MinuteAlignTest {

    private static final long MINUTE_MS = 60_000L;

    /** 与 DockClockSlot / WallpaperModeView 里同一份算式：给定「当前毫秒在分钟内的偏移」，返回还需等多久。 */
    private static long delayToNextMinute(long nowMs) {
        long remainder = nowMs % MINUTE_MS;
        return remainder == 0 ? MINUTE_MS : MINUTE_MS - remainder;
    }

    @Test
    public void 整分钟整点时应等满一分钟() {
        assertEquals(MINUTE_MS, delayToNextMinute(0L));
        assertEquals(MINUTE_MS, delayToNextMinute(MINUTE_MS));
        assertEquals(MINUTE_MS, delayToNextMinute(60L * MINUTE_MS));
    }

    @Test
    public void 分钟中段应等到下一个整分钟() {
        assertEquals(30_000L, delayToNextMinute(30_000L));
        assertEquals(1L, delayToNextMinute(59_999L));
        assertEquals(59_999L, delayToNextMinute(1L));
    }

    @Test
    public void 加上偏移后一定落在整分钟边界() {
        for (long offset = 0; offset < MINUTE_MS; offset += 997L) {
            long fireAt = offset + delayToNextMinute(offset);
            assertEquals("偏移 " + offset + " 应正好落到整分钟", 0L, fireAt % MINUTE_MS);
        }
    }

    @Test
    public void 延迟恒为正数不会退化成零延迟自旋() {
        for (long offset = 0; offset < MINUTE_MS; offset += 1_009L) {
            assertTrue("偏移 " + offset + " 的延迟必须 > 0", delayToNextMinute(offset) > 0);
        }
    }
}
