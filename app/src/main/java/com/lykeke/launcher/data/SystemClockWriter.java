package com.lykeke.launcher.data;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Build;

import com.lykeke.launcher.domain.ClockAdjust;
import com.lykeke.launcher.log.AppLog;

import java.util.TimeZone;

/**
 *
 * <hr>
 * <p><b>为什么单独一个类</b>：{@code ui/ClockSettingsPage} 是纯表现层——它不许 import
 * {@code android.app.AlarmManager}、也不许 import {@code TimeZone}
 * （与 {@code SettingsDirectPage} 不许碰 {@code Settings} 同一口径）。
 * 改系统时钟这件事必须落在 {@code data/}。
 *
 * <ul>
 *   <li>改时刻：{@code setTime} 之后立刻读 {@code System.currentTimeMillis()}，
 *       与目标比一次，差值在 {@link ClockAdjust#APPLIED_TOLERANCE_MS} 内才算成；</li>
 *   <li>改时区：{@code setTimeZone} 之后立刻读 {@code TimeZone.getDefault().getID()}，
 *       与目标 id <b>逐字相等</b>才算成（时区没有「差一点点」这回事）。</li>
 * </ul>
 * 写入调用返回 true 只说明「系统收下了这次调用」，不说明值最后是多少——
 * 部分 ROM 上有「时钟同步服务」会把值立刻拽回去，只凭返回值报成功就是在骗人。
 *
 * <p><b>只碰这两件事</b>：不提供通用的 {@code set(int field, long value)} 出口，
 * 也<b>不改</b> {@code Settings.Global.AUTO_TIME} 那个开关。理由：那个开关是系统在管的，
 * 我们只调一次 {@code setTime}；系统若把值又拽回去，如实报 {@code OUTCOME_REVERTED}，
 * 由界面给出「去系统设置里关掉自动时间」这条手动路径。
 *
 * <p><b>不进启动路径</b>：没有任何静态初始化、没有注册监听、没有定时器。
 * 只有用户在这一页按下「应用」才会被调用一次。熄火断电不丢状态——这里本来就不存状态，
 * 真值在系统那一侧。
 */
public final class SystemClockWriter {

    private static final String TAG = "ClockAdjust";

    private SystemClockWriter() {
    }

    // ---------------- 时刻 ----------------

    /**
     * 时刻写入通道在不在（{@code AlarmManager} 拿得到、且 API 够）。
     *
     * <p>{@code AlarmManager#setTime} 自 API 1 就有，所以这条判据实际只是
     * 「系统服务在不在」——但把它写成一个方法，是为了让「能不能走这条路」
     * 与「有没有权限」成为两个可分别回答的问题（与 {@code BackgroundKiller#isSupported} 同一口径）。
     *
     * @param context 任意 Context；null 返回 false
     * @return true 表示本机有这个通道
     */
    public static boolean canWriteTime(Context context) {
        return alarmManager(context) != null;
    }

    /**
     * 把系统时刻改成目标值，并<b>回读一次</b>确认真的变了。
     *
     * @param context  任意 Context；null 返回 {@link ClockAdjust#OUTCOME_FAILED}
     * @param targetMs 目标时刻（epoch 毫秒，由 {@link ClockAdjust#epochMillisOf} 算好）
     * @return {@link ClockAdjust#OUTCOME_APPLIED} 等五档
     */
    public static int setTime(Context context, long targetMs) {
        if (context == null || targetMs <= 0L) {
            return ClockAdjust.OUTCOME_FAILED;
        }
        AlarmManager manager = alarmManager(context);
        if (manager == null) {
            return ClockAdjust.OUTCOME_FAILED;
        }
        boolean accepted;
        try {
            // setTime(long) 自 API 1 起就有；某些 ROM 上它被标 @SystemApi，
            // 但签名对得上就能调到——调不到会抛，由下面两档兜住。
            manager.setTime(targetMs);
            accepted = true;
        } catch (SecurityException e) {
            // 没有 SET_TIME：系统当场拦下，一次调用都没落地
            logOnce("setTime denied:" + e.getClass().getSimpleName());
            return ClockAdjust.OUTCOME_REFUSED;
        } catch (RuntimeException e) {
            logOnce("setTime failed:" + e.getClass().getSimpleName());
            return ClockAdjust.OUTCOME_FAILED;
        }
        // 无论上面发生了什么，结论都以回读为准（理由见类注释）
        Long readBack = readNow();
        int outcome = ClockAdjust.outcomeOf(targetMs, accepted, readBack, false);
        if (!ClockAdjust.isApplied(outcome)) {
            logOnce("clock not applied:" + outcome);
        }
        return outcome;
    }

    /**
     * 此刻的系统时钟（epoch 毫秒）。
     *
     * <p><b>不缓存</b>：本方法每次现读。缓存在这里毫无价值且会直接毁掉
     * 「回读确认」这件事——回读的必须是系统此刻的真值。
     *
     * @return 当前时刻；读不到返回 null（读不出就是不知道，不许充数）
     */
    public static Long readNow() {
        try {
            long now = System.currentTimeMillis();
            return now > 0L ? Long.valueOf(now) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------- 时区 ----------------

    /**
     * 把系统时区改成目标 id，并<b>回读一次</b>确认真的变了。
     *
     * @param context 任意 Context；null 返回 {@link ClockAdjust#OUTCOME_FAILED}
     * @param zoneId  目标时区 id（形如 {@code Asia/Shanghai}）；空串 / null 按失败处理
     * @return {@link ClockAdjust#OUTCOME_APPLIED} 等五档
     */
    public static int setTimeZone(Context context, String zoneId) {
        if (context == null || zoneId == null || zoneId.trim().isEmpty()) {
            return ClockAdjust.OUTCOME_FAILED;
        }
        String target = zoneId.trim();
        AlarmManager manager = alarmManager(context);
        if (manager == null) {
            return ClockAdjust.OUTCOME_FAILED;
        }
        boolean accepted;
        try {
            manager.setTimeZone(target);
            accepted = true;
        } catch (SecurityException e) {
            logOnce("setTimeZone denied:" + e.getClass().getSimpleName());
            return ClockAdjust.OUTCOME_REFUSED;
        } catch (RuntimeException e) {
            logOnce("setTimeZone failed:" + e.getClass().getSimpleName());
            return ClockAdjust.OUTCOME_FAILED;
        }
        String readBack = readTimeZone();
        // 时区逐字比：没有「差一点点」这回事
        int outcome = accepted && target.equals(readBack)
                ? ClockAdjust.OUTCOME_APPLIED
                : (readBack == null ? ClockAdjust.OUTCOME_UNCONFIRMED
                        : (accepted ? ClockAdjust.OUTCOME_REVERTED : ClockAdjust.OUTCOME_REFUSED));
        if (!ClockAdjust.isApplied(outcome)) {
            logOnce("zone not applied:" + outcome);
        }
        return outcome;
    }

    /**
     * 此刻的系统时区 id。
     *
     * @return 时区 id（形如 {@code Asia/Shanghai}）；读不到返回 null
     */
    public static String readTimeZone() {
        try {
            TimeZone zone = TimeZone.getDefault();
            return zone == null ? null : zone.getID();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** dp 那套口径不适用；这里只回答「本机能不能设时区」（与 {@link #canWriteTime} 对称）。 */
    public static boolean canWriteTimeZone(Context context) {
        return context != null && Build.VERSION.SDK_INT >= 1;
    }

    // ---------------- 杂项 ----------------

    /** {@code AlarmManager}；拿不到返回 null，不抛。 */
    private static AlarmManager alarmManager(Context context) {
        if (context == null) {
            return null;
        }
        try {
            Object service = context.getSystemService(Context.ALARM_SERVICE);
            return service instanceof AlarmManager ? (AlarmManager) service : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 只记一条脱敏日志：结局编号 + 异常类名，不写时刻、不写时区。 */
    private static void logOnce(String detail) {
        AppLog.w(TAG, detail);
    }
}
