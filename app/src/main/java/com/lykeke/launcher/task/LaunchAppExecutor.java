package com.lykeke.launcher.task;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 延迟启动应用执行器（domain 层，P7）。
 *
 * <p>把原来写在 {@code TaskScheduler} 里的「延迟缓冲 + startActivity」整段搬到这里，
 * 行为不变：先睡 bufferMs 毫秒让用户看清当前界面再切走（驾驶安全），
 * 然后按「包名 + Activity」精确拉起；精确拉起失败再退回
 * {@code PackageManager.getLaunchIntentForPackage} 的 LAUNCHER 入口。
 *
 * <p>分层：只碰 {@link Context#startActivity} 与 {@code PackageManager}，不碰 View、
 * 不碰 SharedPreferences。缓冲时长由构造注入，单测传 0 即可同步执行。
 */
public class LaunchAppExecutor implements ITaskExecutor {

    private static final String TAG = "LaunchAppExecutor";

    /** 默认缓冲：闹钟广播在 main 线程，800ms 不会 ANR，又给驾驶员留了反应时间。 */
    public static final long DEFAULT_BUFFER_MS = 800L;

    private final long bufferMs;

    public LaunchAppExecutor() {
        this(DEFAULT_BUFFER_MS);
    }

    /** 测试用：注入缓冲时长，0 表示不等待。 */
    public LaunchAppExecutor(long bufferMs) {
        this.bufferMs = Math.max(0L, bufferMs);
    }

    @Override
    public int type() {
        return ScheduledTask.TYPE_LAUNCH_APP;
    }

    @Override
    public boolean execute(Context ctx, ScheduledTask task) {
        if (ctx == null || task == null || task.getType() != ScheduledTask.TYPE_LAUNCH_APP) {
            return false;
        }
        if (!sleepBuffer()) {
            return false;
        }
        Context app = appContext(ctx);
        if (app == null) {
            return false;
        }
        return launchExact(app, task) || launchByPackage(app, task.getTargetPackage());
    }

    /** 缓冲等待；被中断时恢复中断位并放弃执行。 */
    private boolean sleepBuffer() {
        if (bufferMs <= 0L) {
            return true;
        }
        try {
            Thread.sleep(bufferMs);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 按「包名 + Activity」精确拉起。Activity 为空时只带包名，交给系统解析 LAUNCHER。 */
    private boolean launchExact(Context app, ScheduledTask task) {
        try {
            Intent intent = new Intent();
            intent.setClassName(task.getTargetPackage(), activityOf(task));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "精确拉起失败，改用 LAUNCHER 入口: " + task.getTargetPackage());
            return false;
        }
    }

    /** 精确拉起失败时退回包名的 LAUNCHER 入口。 */
    private boolean launchByPackage(Context app, String pkg) {
        if (pkg == null || pkg.length() == 0) {
            return false;
        }
        try {
            Intent launch = app.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) {
                return false;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(launch);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "LAUNCHER 入口也拉不起: " + pkg);
            return false;
        }
    }

    private static String activityOf(ScheduledTask task) {
        String activity = task.getTargetActivity();
        return activity != null ? activity : "";
    }

    private static Context appContext(Context ctx) {
        Context app = ctx.getApplicationContext();
        return app != null ? app : ctx;
    }
}
