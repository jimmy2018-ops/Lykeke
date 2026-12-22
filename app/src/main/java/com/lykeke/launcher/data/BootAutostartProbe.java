package com.lykeke.launcher.data;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import com.lykeke.launcher.domain.StartupAutostartSwitch;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p>把「本机能不能收到开机广播」「开机后系统会不会把本应用拉起来」这两件
 * 只有 {@code PackageManager} 才知道的事挡在 domain 层外面，
 * 于是 {@link StartupAutostartSwitch} 的降级分支可以在 JVM 上逐条跑（见它的 {@code Source}）。
 *
 * <p><b>两条判据都不猜</b>：
 * <ol>
 *   <li>{@link #canReceiveBoot()}：{@code RECEIVE_BOOT_COMPLETED} 权限在位
 *       <b>且</b> {@code keepalive.KeepAliveReceiver} 这个组件没被禁用。
 *       少了权限或组件被停用，开机广播根本到不了本进程，开关写着「开」也是空头承诺；</li>
 *   <li>{@link #willLaunchOnBoot()}：直接复用 {@code HomeSettingsLauncher.resolve} 的三态。
 *       只有确定「是默认桌面」才算会拉起——{@code UNKNOWN} 不算，
 *       因为那等于「本机查不到」，不能当成好消息。</li>
 * </ol>
 *
 * <p><b>为什么不尝试 {@code am} / {@code getprop} 之类的旁路</b>：本类只回答「开关能不能
 * 算数」，不做任何系统调用之外的动作；任何一条出错都降级成 false（不假装可用）。
 */
public final class BootAutostartProbe implements StartupAutostartSwitch.Source {

    private static final String TAG = "BootAutostartProbe";

    /** {@code BOOT_COMPLETED} 的接收权限名（系统权限，本应用只声明不申请）。 */
    static final String PERMISSION_BOOT = "android.permission.RECEIVE_BOOT_COMPLETED";

    /**
     * 承接开机恢复的那个接收器（与 {@code AndroidManifest.xml} 里声明的一字不差）。
     *
     * <p>为什么按类名定位而不是遍历：本工程只在 {@code keepalive} 这一处恢复常驻，
     * 遍历所有接收器会把这个判据变成「哪个接收器都行」，而 E1 明确不许新造第二条开机通路。
     */
    static final String RECEIVER_CLASS = "com.lykeke.launcher.keepalive.KeepAliveReceiver";

    private final Context appContext;

    /**
     * @param context 任意 Context；null 时两条判据一律返回 false
     */
    public BootAutostartProbe(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.appContext = app != null ? app : context;
    }

    @Override
    public boolean canReceiveBoot() {
        if (appContext == null) {
            return false;
        }
        try {
            PackageManager pm = appContext.getPackageManager();
            if (pm == null) {
                return false;
            }
            int granted = pm.checkPermission(PERMISSION_BOOT, appContext.getPackageName());
            if (granted != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            return receiverEnabled(pm, appContext.getPackageName());
        } catch (RuntimeException e) {
            AppLog.w(TAG, "开机广播权限查不到: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 接收器组件是否可用。
     *
     * <p>{@code getComponentEnabledSetting} 的四个取值里只有
     * {@code COMPONENT_ENABLED_STATE_DISABLED} / {@code ..._DISABLED_USER} 表示被停用；
     * {@code DEFAULT} 与 {@code ENABLED} 都算可用（清单里写了就够）。
     */
    private static boolean receiverEnabled(PackageManager pm, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        ComponentName receiver = new ComponentName(packageName, RECEIVER_CLASS);
        int state = pm.getComponentEnabledSetting(receiver);
        return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                && state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
    }

    @Override
    public boolean willLaunchOnBoot() {
        // 与「设为默认桌面」同一个判据（HomeSettingsLauncher 背后是同一段 resolveActivity），
        // 不另发明第二套：两边结论不一致会让用户看到两个互相打脸的状态行。
        return HomeSettingsLauncher.resolve(appContext).isYes();
    }
}
