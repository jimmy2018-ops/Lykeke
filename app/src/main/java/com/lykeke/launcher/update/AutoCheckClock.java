package com.lykeke.launcher.update;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 *
 * <p><b>为什么是一个独立类而不是 {@code if} 写在 {@link UpdateManager} 里</b>：
 * 这段判定有四条边界（同日 / 跨天 / 时钟回拨 / 从没查过），每一条的正确答案都不一样，
 * 而它一旦出错，用户看到的后果是「每天被弹好几次更新提示」或者「永远不再检查」。
 * 写成纯函数才能用 JVM 单测把这四条钉死；埋在管理器里就只能靠真机试。
 *
 * <p><b>口径：按「本地日历日」，不按「距今 24 小时」</b>。派单要求是「同一天只查一次、
 * 跨天会查」——用 24 小时滑动窗口的话，晚上 11 点查过、第二天早上 8 点上车就不会查，
 * 与「跨天就查」不符。<b>落盘存毫秒时间戳</b>而不是日期字符串：字符串要靠格式化器切，
 * 改时区后会切出与昨天相同的值；时间戳每次现算日序号，任何时区下都自洽。
 *
 * <p><b>四条边界</b>：
 * <ol>
 *   <li><b>同日</b>：日序号相同 → 不查；</li>
 *   <li><b>跨天</b>：日序号变大 → 查；</li>
 *   <li><b>时钟回拨</b>：{@code now < last} → <b>不查</b>。这是「回拨不许变成每天查多次」
 *       的那道闸：回拨一小时、回拨一年，都只是让本次跳过（少查，不会多查）；</li>
 *   <li><b>从没查过</b>：上次时间戳 ≤ 0 → 查。坏值（负数）也走这条，宁可多查一次，
 *       也不让一个坏值把自动检查永久关掉。</li>
 * </ol>
 *
 * <p><b>时区变化</b>：日序号按调用时刻的默认时区现算，因此跨时区开车时最多出现
 * 「到了新时区按新日历日算」的结果——要么当天不查、要么第二天查，<b>不会一天内查多次</b>，
 * 因为回拨闸（{@code now < last}）与「日序号变小也不查」两道理单独兜着。
 */
public final class AutoCheckClock {

    /** 一天的毫秒数，仅用于 {@link #nextEligibleMs} 的粗估。 */
    public static final long DAY_MS = 24L * 60L * 60L * 1000L;

    /**
     * 未知 / 非法时间戳的哨兵：0 表示「从没记录过」，负数按坏值处理。
     *
     * <p>两者都按「没查过」处理——宁可多查一次，也不要让一个坏值把自动检查永久关掉。
     */
    public static final long NEVER = 0L;

    private AutoCheckClock() {
    }

    /**
     * 现在该不该自动检查。
     *
     * @param lastAutoCheckMs 上次<b>自动</b>检查的毫秒时间戳；{@link #NEVER} 表示没查过
     * @param nowMs           当前毫秒时间戳，取自 {@code System.currentTimeMillis()}
     * @return true 表示本次可以自动检查
     */
    public static boolean shouldCheck(long lastAutoCheckMs, long nowMs) {
        return shouldCheck(lastAutoCheckMs, nowMs, TimeZone.getDefault());
    }

    /**
     * 指定时区的判定：单测用它把「跨时区」这条边界也钉住。
     *
     * @param lastAutoCheckMs 上次自动检查时间戳
     * @param nowMs           当前时间戳
     * @param zone            用哪个时区切日历日；null 按系统默认时区
     */
    public static boolean shouldCheck(long lastAutoCheckMs, long nowMs, TimeZone zone) {
        if (nowMs <= 0L) {
            return false;               // 系统时钟都没读到：不自动查，别拿 0 去比
        }
        if (lastAutoCheckMs <= NEVER) {
            return true;                // 从没查过 / 上次值是坏值
        }
        if (nowMs < lastAutoCheckMs) {
            return false;               // 时钟回拨：一次都不许再查
        }
        int today = dayIndex(nowMs, zone);
        int lastDay = dayIndex(lastAutoCheckMs, zone);
        if (today == lastDay) {
            return false;               // 同日去重
        }
        return today > lastDay;         // 日序号变小（时区把本地日期推回去了）也不查
    }

    /**
     * 下次自动检查最早要等到什么时候（毫秒时间戳）。
     *
     * <p>给界面显示「明天再自动检查」这类提示用；没查过时返回 {@code nowMs}（就是现在）。
     * 时钟回拨时返回 {@code lastAutoCheckMs + DAY_MS}，落在将来，不会指向过去。
     *
     * @param lastAutoCheckMs 上次自动检查时间戳
     * @param nowMs           当前时间戳
     */
    public static long nextEligibleMs(long lastAutoCheckMs, long nowMs) {
        if (lastAutoCheckMs <= NEVER) {
            return Math.max(0L, nowMs);
        }
        return lastAutoCheckMs + DAY_MS;
    }

    /**
     * 时间戳落在哪个本地日历日：返回 {@code 年 * 1000 + 年内第几天}。
     *
     * <p>不用 {@code 年*365+日} 之类的近似：闰年会让不同年份的近似值撞车，
     * 一圈比对下来变成「今年和去年算同一天」。乘 1000 之后至少能装到 999 天，
     * 而一年最多 366 天，余量足够。
     */
    static int dayIndex(long ms, TimeZone zone) {
        Calendar calendar = new GregorianCalendar(zone != null ? zone : TimeZone.getDefault());
        calendar.setTimeInMillis(ms);
        return calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR);
    }
}
