package com.lykeke.launcher.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.lykeke.launcher.task.TaskScheduler;
import com.lykeke.launcher.update.InstallReceiptStore;

/**
 * 覆盖安装后的重应用入口（平台层）。
 *
 * <p>收到 {@code MY_PACKAGE_REPLACED} 说明本应用刚被新版本替换。系统在这一刻会把
 * 所有属于本包的闹钟与前台服务状态一并清掉，旧设置也不一定跟着活到新进程，
 * 所以这里重跑一遍开机路径：恢复保活编排 + 重排定时任务。
 *
 * <p>只做「转接」，不做业务判断：不弹提示、不重启 Activity、不写日志。
 * 静默重应用是刻意的——升级完用户正在开车，弹个框等于拦路。
 *
 * 系统只在新版本装好、首次拉起新进程时下发它，所以收到即等于「装上了」。
 * 本类因此顺手记一笔落盘（{@link InstallReceiptStore#markInstalled}），
 * 更新页下次打开时就能如实写「上次更新已装好」。这一笔同样是静默的：
 * 它只写盘、不弹窗、不加任何启动开销（一次 {@code commit()}）。
 *
 * <p>分层：本类在 data 层，与 {@link KeepAliveReceiver} 同范式，只把系统广播
 * 转给 domain 层的 {@link KeepAliveController}、{@link TaskScheduler} 与
 * {@link InstallReceiptStore}。
 */
public class PackageReplacedReceiver extends BroadcastReceiver {

    /** 系统在「本包被替换」时下发的 action（API 12 起可用，API 19 无忧）。 */
    public static final String ACTION_MY_PACKAGE_REPLACED = Intent.ACTION_MY_PACKAGE_REPLACED;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        if (!isPackageReplaced(intent)) {
            return;
        }
        recordInstallReceipt(context);
        reapply(context);
    }

    /**
     * 这是不是「本包被替换」的广播。
     *
     * <p>拆成两层是为了能在纯 JVM 单测里验证判定逻辑：{@link KeepAliveController#getInstance}
     * 在 JVM 上拿不到真实 Context 会 NPE，而 {@link Intent} 在单测的桩里
     * {@code getAction()} 恒返回 null，拿它做正向断言等于在测桩、不是测本类。
     * 所以判定只看 action 字符串（{@link #isPackageReplacedAction}），Intent 这层只剩取值。
     *
     * @param intent 收到的广播；null 返回 false
     */
    static boolean isPackageReplaced(Intent intent) {
        return intent != null && isPackageReplacedAction(intent.getAction());
    }

    /**
     * action 字符串是不是 {@code MY_PACKAGE_REPLACED}。
     *
     * @param action 广播 action；null 或空返回 false
     */
    static boolean isPackageReplacedAction(String action) {
        return ACTION_MY_PACKAGE_REPLACED.equals(action);
    }

    /**
     * 升级后的重应用：与 {@link KeepAliveReceiver} 的开机路径同一出口。
     *
     * <p>两件事各自兜住异常：定时任务重排失败不该把保活恢复也一起带走，
     * 反过来也一样。这里没有第二条兜底路径，吞掉是唯一能保证「升级完还能用」的选择。
     */
    private static void reapply(Context context) {
        try {
            KeepAliveController.getInstance(context).onBootCompleted();
        } catch (RuntimeException e) {
            // 保活恢复失败不影响下面的定时任务重排
        }
        try {
            TaskScheduler.getInstance(context).rescheduleAll(context);
        } catch (RuntimeException e) {
            // 定时任务重排失败时保持上一次落盘的计划，下次开机/升级会再排一次
        }
    }

    /**
     *
     * <p><b>独立兜异常</b>：记账失败只意味着更新页少一句「上次更新已装好」，
     * 不该把保活与定时任务的恢复一起带走——那是升级后还能不能用的底线。
     *
     * <p>版本名从 {@code BuildConfig.VERSION_NAME} 以外的来源取会引入第二份真相，
     * 所以由 {@link #versionNameOf(Context)} 只问一次包管理器。
     */
    private static void recordInstallReceipt(Context context) {
        try {
            InstallReceiptStore.create(context)
                    .markInstalled(versionNameOf(context), System.currentTimeMillis());
        } catch (RuntimeException e) {
            // 记账失败不影响保活恢复
        }
    }

    /**
     * 当前装的版本名（用于记账）。
     *
     * <p>读不到返回 null，{@link InstallReceiptStore#markInstalled} 会因此拒写——
     * 宁可不记，也不记一条空版本号的假成功。
     */
    private static String versionNameOf(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return null;
        }
    }
}
