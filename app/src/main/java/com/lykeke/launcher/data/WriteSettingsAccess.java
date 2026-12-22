package com.lykeke.launcher.data;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;

/**
 *
 * <hr>
 * <p><b>为什么单独一个类</b>：设置页要回答「本机不支持」后面那句人话，而那句话的分叉
 * 取决于<b>缺的是哪条权限、那条权限用户能不能自己补</b>。判据要碰 {@code AppOpsManager}
 * 与系统版本，属于平台事实：表现层（{@code dockoverlay} 包）既不许碰
 * {@code android.provider.Settings}，也不许自己散写 {@code SDK_INT} 判断。
 * 收在这里一处，表现层只问结论。
 *
 * <hr>
 * {@code WRITE_SETTINGS} 注释）：
 * <ul>
 *   <li>API 19 / 22：{@code WRITE_SETTINGS} 是 {@code normal} 级，装上即在，没有 appop 那一层；</li>
 *   <li>API 23+：它是 {@code signature|appop} 级——平台签名那一半不命中时，
 *       用户能在系统设置里给本应用放行（{@code ACTION_MANAGE_WRITE_SETTINGS}）。</li>
 * </ul>
 * 所以「可 appop 授予」=「系统版本够 23 且当前还没放行」。已经放行的那一档不是
 * 「需要用户去放行」，交给签名文案。
 *
 * <p><b>调用点不变量</b>：本类只在「开关已开、但上次写入没成功」这一档被问到
 * （{@code StatusBarHideSectionBinder#reason()}）。本工程产物用平台公签，
 * {@code hasSecureSettingsPrivilege()} 为真、{@code reasonKind} 恒走 {@code REJECTED}，
 * {@code SECURE_SETTINGS} 那一档不会出现——所以 {@link #grantable} 把「已放行」
 * 判成 {@code false}、落到签名文案这件事，在调用点上不会发生。
 *
 * <p><b>别把这条不变量理解成「放行即写入成功」</b>：appop 放行只表示系统允许写这个 key，
 * 策略是否被接受要写后回读确认（{@code PolicyControlJournal} 的 {@code WRITE_CONFIRMED}）。
 * 固件把 {@code policy_control} 改回去就是失败，那正是 {@code REJECTED} 档存在的原因。
 *
 * <p><b>不进启动路径</b>：只在设置页渲染那一帧问一次，不缓存、不注册监听、不落盘。
 */
public final class WriteSettingsAccess {

    /** {@code WRITE_SETTINGS} 带 appop 位（用户可放行）的最低系统版本。 */
    private static final int MIN_APPOP_WRITE_SETTINGS = 23;

    /** {@code AppOpsManager.unsafeCheckOpNoThrow} 可用的最低版本（与 AndroidForegroundProbe 同一口径）。 */
    private static final int MIN_UNSAFE_CHECK_OP = 29;

    private WriteSettingsAccess() {
    }

    /**
     * 用户能不能在系统设置里给本应用放行 {@code WRITE_SETTINGS}。
     *
     * @param context 任意 Context；null 返回 false
     * @return true 表示这条权限是 appop 级、用户有放行入口且当前还没放行
     */
    public static boolean grantable(Context context) {
        if (context == null) {
            return false;
        }
        // 已经放行：不是「需要用户去放行」的一档，交给签名文案
        if (appOpAllowed(context)) {
            return false;
        }
        // 没放行：API 23+ 的 WRITE_SETTINGS 带 appop 位，用户有放行入口；
        // 23 以下它是 normal 级（装上即在），走到这里说明这台 ROM 把它裁了，用户没有入口。
        return Build.VERSION.SDK_INT >= MIN_APPOP_WRITE_SETTINGS;
    }

    /**
     * 本应用当前有没有拿到 {@code WRITE_SETTINGS} 的 appop。
     *
     * <p>用 {@code AppOpsManager} 而不是 {@code checkCallingOrSelfPermission}：
     * {@code signature|appop} 级权限「声明」与「真的放行」是两件事，查权限名单会把
     * 「声明了但没放行」说成已授予（与 {@code AndroidForegroundProbe} 同一口径）。
     * 读不到 / 抛异常一律按「没放行」处理，宁可多给一条引导也不硬查一次然后崩掉。
     */
    private static boolean appOpAllowed(Context context) {
        try {
            AppOpsManager ops =
                    (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) {
                return false;
            }
            int uid = Process.myUid();
            String pkg = context.getPackageName();
            int mode;
            if (Build.VERSION.SDK_INT >= MIN_UNSAFE_CHECK_OP) {
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_WRITE_SETTINGS, uid, pkg);
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_WRITE_SETTINGS, uid, pkg);
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
