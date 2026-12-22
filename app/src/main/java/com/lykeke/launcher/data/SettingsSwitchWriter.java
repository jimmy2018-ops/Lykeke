package com.lykeke.launcher.data;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;

import com.lykeke.launcher.domain.SystemSwitch;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <hr>
 * <p><b>为什么单独一个类</b>：{@code ui/SettingsDirectPage} 是纯表现层——它这一轮已经
 * {@code SettingsDirectPageTest#thePageDoesNotKnowSystemActionStrings}）。写系统设置这件事
 * 必须落在 {@code data/}，与 {@link SettingsDestinationLauncher} 同一分工：
 * 那个管「打开页面」，本类管「直接改」。
 *
 * <p><b>只碰一个键</b>：{@code Settings.Global.ADB_ENABLED}。这是六项里唯一在 AOSP 上
 * 真有一个可写 0/1 键的一项（理由见 {@link SystemSwitch} 类注释里那三条「不做」）。
 * 本类<b>不提供通用写口</b>——给一个 {@code putInt(namespace, key, value)} 出去，
 * 下一个人就会顺手拿它改别的设置，而派单红线正是「不许改与本功能无关的系统设置」。
 * 所以这里只有一个具名方法 {@link #setAdbEnabled}。
 *
 * <p><b>每次写完必回读</b>（派单硬要求）：{@code putInt} 的返回值只说明「这次写有没有被
 * 接受」，不说明值最后是多少。ADB 开关恰好是最容易被上层改回去的那一类——
 * 开发者选项里一关，{@code adb_enabled} 会被置回 0。所以结果一律以
 * {@link #readAdbEnabled} 的回读值为准，四档结局由 {@link SystemSwitch#outcomeOf} 折。
 *
 * <p><b>写不进去不静默</b>：任何异常都落 {@link SystemSwitch#OUTCOME_FAILED}，
 * 记一条脱敏日志（只写异常类名，不写键值），由界面给原因与手动路径。
 *
 * <p><b>不进启动路径</b>：本类没有任何静态初始化、没有注册监听，
 * 只有用户点了那一项才会被调用一次。熄火断电不会丢任何状态——这里本来就不存状态，
 * 真值在系统那一侧。
 */
public final class SettingsSwitchWriter {

    private static final String TAG = "SettingsSwitch";

    /** {@code ADB_ENABLED} 的读权限：读是 {@code @Readable}，写才要 {@code WRITE_SECURE_SETTINGS}。 */
    private static final int ADB_OFF = 0;

    /** 开启态。 */
    private static final int ADB_ON = 1;

    private SettingsSwitchWriter() {
    }

    /**
     * ADB 开关此刻是开还是关。
     *
     * <p><b>键不存在按「关」处理</b>：很多车机出厂没开过 ADB，{@code adb_enabled} 这一行
     * 在 {@code settings.db} 里压根没有，读出来是 {@code null}。写入通道对不存在的键是
     * 「新建并写入」，所以按 0 处理才是对的。
     *
     * @param context 任意 Context；null 时返回 false
     * @return true 表示此刻是开的
     */
    public static boolean readAdbEnabled(Context context) {
        return SystemSwitch.normalize(readAdbValue(context));
    }

    /**
     * ADB 开关此刻的原始读值。
     *
     * @param context 任意 Context；null 或读失败时返回 null（＝键不存在 / 读不出）
     * @return {@link Boolean#TRUE} / {@link Boolean#FALSE} / null
     */
    public static Boolean readAdbValue(Context context) {
        if (context == null) {
            return null;
        }
        try {
            ContentResolver resolver = context.getContentResolver();
            if (resolver == null) {
                return null;
            }
            int raw = Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, ADB_OFF);
            return raw != ADB_OFF;
        } catch (RuntimeException e) {
            // SettingNotFoundException 也会走到这里：键不存在＝没开过，按 null 交给上层归一
            logOnce("read failed:" + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * 把 ADB 开关改成目标值，并<b>回读一次</b>确认真的变了。
     *
     * <p>这是本类唯一的写口，也是「写了就当成功」这条禁令的唯一落点：
     * 返回的结局里只有 {@link SystemSwitch#OUTCOME_APPLIED} 代表回读一致。
     *
     * @param context 任意 Context；null 时返回 {@link SystemSwitch#OUTCOME_FAILED}
     * @param on      目标状态
     * @return {@link SystemSwitch#OUTCOME_APPLIED} / {@code _REFUSED} / {@code _REVERTED} / {@code _FAILED}
     */
    public static int setAdbEnabled(Context context, boolean on) {
        if (context == null) {
            return SystemSwitch.OUTCOME_FAILED;
        }
        boolean wrote;
        try {
            ContentResolver resolver = context.getContentResolver();
            if (resolver == null) {
                return SystemSwitch.OUTCOME_FAILED;
            }
            wrote = Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED,
                    on ? ADB_ON : ADB_OFF);
        } catch (SecurityException e) {
            // 没有 WRITE_SECURE_SETTINGS：系统当场拦下，一次调用都没落地
            logOnce("write denied:" + e.getClass().getSimpleName());
            return SystemSwitch.OUTCOME_REFUSED;
        } catch (RuntimeException e) {
            logOnce("write failed:" + e.getClass().getSimpleName());
            return SystemSwitch.OUTCOME_FAILED;
        }
        // 无论写返回什么，结论都以回读为准（理由见类注释）
        Boolean readBack = readAdbValue(context);
        int outcome = SystemSwitch.outcomeOf(on, wrote, readBack, false);
        if (outcome != SystemSwitch.OUTCOME_APPLIED) {
            logOnce("adb switch not applied:" + outcome);
        }
        return outcome;
    }

    /** 只记一条脱敏日志：类名 + 结局编号，不写键值、不写用户数据。 */
    private static void logOnce(String detail) {
        AppLog.w(TAG, detail);
    }
}
