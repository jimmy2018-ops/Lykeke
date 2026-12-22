package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 *
 * <p><b>为什么要单测</b>：用户实报「日期时间不能同步车机时间」。真因不是没读系统时钟，
 * 而是 {@link SimpleDateFormat} 在构造时把默认时区抄了一份进自己的 {@code Calendar}——
 * 系统改时区之后它不会跟上。这条性质正是「JVM 里能逐条钉死」的那种：
 * 构造好格式器、改默认时区、再格式化，看输出变不变。
 *
 * <p>实测取证（API 19 模拟器）：把时区从 {@code GMT} 改成 {@code Asia/Shanghai}（+8）后，
 * {@code adb shell date} 立刻变成 {@code 22:26 CST}，而桌面大字时钟仍显示 {@code 14:26}。
 */
public class ClockFormatTest {

    /** 一个固定的时刻：2026-11-16 06:00:00 UTC。 */
    private static final long EPOCH_MS = 1794895200000L;

    private final TimeZone original = TimeZone.getDefault();

    @After
    public void restoreZone() {
        TimeZone.setDefault(original);
    }

    /**
     * 核心回归：改默认时区后，同一个格式器必须跟着变。
     *
     * <p>这就是那个 bug 的完整复现：格式器先建好（模拟"页面已打开"），再改时区
     * （模拟"用户在系统设置里改时区 / 车机联网对时"），然后格式化。
     * 不加 {@link ClockFormat#syncZone} 时输出<b>不变</b>——屏幕上的时间就永远停在旧时区。
     */
    @Test
    public void formatFollowsTheDeviceTimezoneEvenWhenTheFormatterWasBuiltEarlier() {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.CHINA);

        assertEquals("GMT 下 06:00 UTC 就该是 06:00", "06:00",
                ClockFormat.format(format, EPOCH_MS));

        // 用户在系统里改成东八区
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        assertEquals("改时区后必须立刻跟上，而不是等下一次重启", "14:00",
                ClockFormat.format(format, EPOCH_MS));
    }

    /** 对照：不经过本类、直接 format 的旧写法确实会停在旧时区（证明这条修的是真事）。 */
    @Test
    public void aBareFormatterDoesNotFollowTimezoneChanges() {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        SimpleDateFormat bare = new SimpleDateFormat("HH:mm", Locale.CHINA);
        String before = bare.format(new Date(EPOCH_MS));

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        String after = bare.format(new Date(EPOCH_MS));

        assertEquals("这是 Java 格式器的既有行为，也是本 bug 的根因", before, after);
    }

    /** 时区同步是原地改，返回同一个实例（要求同步的话就不该新建对象）。 */
    @Test
    public void syncZoneReturnsTheSameFormatter() {
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.CHINA);
        assertSame(format, ClockFormat.syncZone(format));
    }

    /** 同步之后格式器内部时区就是设备当前时区。 */
    @Test
    public void syncZoneWritesTheDeviceZoneIntoTheFormatter() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.CHINA);
        ClockFormat.syncZone(format);
        assertEquals(TimeZone.getTimeZone("Asia/Shanghai"), format.getTimeZone());
    }

    /** null 格式器不许炸：返回 null / 空串，调用方据此留空。 */
    @Test
    public void nullFormatterIsTolerated() {
        assertEquals(null, ClockFormat.syncZone(null));
        assertEquals("", ClockFormat.format(null, EPOCH_MS));
    }

    /** 时间真的变了，显示也要变（不只是时区）。 */
    @Test
    public void formatReflectsThePassedInstant() {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.CHINA);
        assertEquals("06:00", ClockFormat.format(format, EPOCH_MS));
        assertEquals("07:30", ClockFormat.format(format, EPOCH_MS + 90L * 60L * 1000L));
    }

    // ---------------- 对齐整分钟 ----------------

    /** 整分钟那一刻返回一整个间隔，不会返回 0（返 0 会空转一帧）。 */
    @Test
    public void delayNeverReturnsZeroAtAnExactMinute() {
        assertEquals(ClockFormat.MINUTE_MS, ClockFormat.delayToNextMinute(0L));
        assertEquals(ClockFormat.MINUTE_MS, ClockFormat.delayToNextMinute(ClockFormat.MINUTE_MS));
        assertEquals(ClockFormat.MINUTE_MS,
                ClockFormat.delayToNextMinute(60L * ClockFormat.MINUTE_MS));
    }

    /** 任意偏移都落在 (0, 60000]。 */
    @Test
    public void delayIsAlwaysInsideOneMinute() {
        for (long offset = 0; offset < ClockFormat.MINUTE_MS; offset += 137L) {
            long delay = ClockFormat.delayToNextMinute(offset);
            assertTrue("偏移 " + offset + " 的延迟越界：" + delay,
                    delay > 0L && delay <= ClockFormat.MINUTE_MS);
        }
    }

    /** 偏移 + 延迟必须落在整分钟上（这就是「对齐」的定义）。 */
    @Test
    public void addingTheDelayLandsOnAMinuteBoundary() {
        for (long offset = 0; offset < ClockFormat.MINUTE_MS; offset += 997L) {
            long fireAt = offset + ClockFormat.delayToNextMinute(offset);
            assertEquals("偏移 " + offset + " 没有落在整分钟上",
                    0L, fireAt % ClockFormat.MINUTE_MS);
        }
    }

    /** 分钟中点的特例：正好 30000ms → 再等 30000ms。 */
    @Test
    public void halfMinuteWaitsHalfAMinute() {
        assertEquals(30_000L, ClockFormat.delayToNextMinute(30_000L));
        assertEquals(1L, ClockFormat.delayToNextMinute(59_999L));
    }

    /** 便利重载不许返回 0 / 负数。 */
    @Test
    public void convenienceOverloadIsPositive() {
        assertTrue(ClockFormat.delayToNextMinute() > 0L);
    }

    /** 一分钟常量与旧类里那个公开常量同值（三处时钟共用一份）。 */
    @Test
    public void minuteConstantMatchesTheLegacyOne() {
        assertEquals(60_000L, ClockFormat.MINUTE_MS);
        assertEquals(ClockFormat.MINUTE_MS, WallpaperClock.MINUTE_MS);
    }

    /** 常量本身有意义（防止有人把它改成 0 让整段除零）。 */
    @Test
    public void formatterIsUsableRightAfterSync() {
        SimpleDateFormat format = ClockFormat.syncZone(new SimpleDateFormat("yyyy", Locale.CHINA));
        assertNotNull(format.format(new Date(EPOCH_MS)));
    }

    // ---------------- 时区来源（属性优先，其次平台默认） ----------------

    /**
     * 属性里有值时以属性为准——这是改时区后唯一可靠的最新值。
     *
     * <p>{@code TimeZone.getDefault()} 在 Android 上是进程级静态缓存，改时区不会刷新它；
     * 属性 {@code persist.sys.timezone} 才是框架写入的那一份。
     */
    @Test
    public void propertyZoneWinsOverThePlatformDefault() {
        TimeZone fallback = TimeZone.getTimeZone("GMT");
        TimeZone resolved = ClockFormat.zoneOf("Europe/London", fallback);
        assertEquals("必须用属性里的时区", TimeZone.getTimeZone("Europe/London"), resolved);
    }

    /** 属性为空 / null 时退回调用方给的平台默认时区。 */
    @Test
    public void emptyPropertyFallsBackToTheGivenZone() {
        TimeZone fallback = TimeZone.getTimeZone("Asia/Shanghai");
        assertEquals(fallback, ClockFormat.zoneOf(null, fallback));
        assertEquals(fallback, ClockFormat.zoneOf("", fallback));
        assertEquals(fallback, ClockFormat.zoneOf("   ", fallback));
    }

    /** 连兜底都没有时退 GMT，绝不返回 null。 */
    @Test
    public void noPropertyAndNoFallbackDegradesToGmt() {
        assertNotNull(ClockFormat.zoneOf(null, null));
        assertEquals("GMT", ClockFormat.zoneOf(null, null).getID());
    }

    /** 属性值两侧有空白也要能认（属性里偶尔会带换行 / 空格）。 */
    @Test
    public void propertyZoneIsTrimmed() {
        assertEquals(TimeZone.getTimeZone("Europe/London"),
                ClockFormat.zoneOf("  Europe/London\n", TimeZone.getTimeZone("GMT")));
    }

    /**
     * 端到端：属性变了，格式化结果就跟着变（这正是用户看到的那条）。
     *
     * <p>用两枚不同的时区 id 走同一个 {@link ClockFormat#zoneOf}，再看同一时刻的两种写法
     * ——06:00 UTC 在 GMT 是 06:00、在 Asia/Shanghai 是 14:00。
     */
    @Test
    public void endToEndFollowsThePropertyZone() {
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.CHINA);
        format.setTimeZone(ClockFormat.zoneOf("GMT", null));
        assertEquals("GMT", "06:00", format.format(new Date(EPOCH_MS)));

        format.setTimeZone(ClockFormat.zoneOf("Asia/Shanghai", null));
        assertEquals("东八区", "14:00", format.format(new Date(EPOCH_MS)));
    }
}
