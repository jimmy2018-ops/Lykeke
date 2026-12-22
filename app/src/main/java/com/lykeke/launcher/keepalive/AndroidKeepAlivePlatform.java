package com.lykeke.launcher.keepalive;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/**
 * 保活平台出口的 Android 实现（平台层）。
 *
 * <p>把 {@link KeepAliveService} 启停、{@link AlarmManager} 闹钟、默认桌面判定
 * 集中在这一处，{@link KeepAliveController} 因此保持纯编排、可 JVM 单测。
 *
 * <p>API 19 兼容：只用 {@code setExact}（API 19 起）与 {@code setInexactRepeating}，
 * 不使用需要 API 23+ 的 {@code setExactAndAllowWhileIdle} 等新接口。
 *
 * <p>所有系统调用都吞异常并降级返回：老车机上闹钟被系统限制、服务被厂商冻结都
 * 不能让桌面进程崩掉。
 */
public final class AndroidKeepAlivePlatform implements KeepAliveController.Platform {

    static final int RC_RESTART = 0x0B01;

    static final int RC_CHECK = 0x0B02;

    private final Context appContext;

    /**
     * @param context 任意 Context；内部取 applicationContext，为 null 时退化为空实现
     */
    public AndroidKeepAlivePlatform(Context context) {
        Context app = context != null ? context.getApplicationContext() : null;
        this.appContext = app != null ? app : context;
    }

    @Override
    public boolean isResidentRunning() {
        KeepAliveService service = KeepAliveService.running();
        return service != null && service.isRunning();
    }

    @Override
    public void startResident(boolean foreground) {
        KeepAliveService.start(appContext, foreground);
    }

    @Override
    public void stopResident() {
        KeepAliveService.stop(appContext);
    }

    @Override
    public void scheduleRestart(long delayMillis) {
        if (appContext == null) {
            return;
        }
        AlarmManager am = alarmManager();
        PendingIntent pi = restartIntent(false);
        if (am == null || pi == null) {
            return;
        }
        try {
            // API 19 起 setExact 可用；车机 4.4.2 正好在这一档
            am.setExact(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + Math.max(0L, delayMillis), pi);
        } catch (Exception ignored) {
            // 闹钟被系统限制：常驻服务的 START_STICKY 仍是兜底，不因此崩
        }
    }

    @Override
    public void cancelRestart() {
        cancelAlarm(restartIntent(true));
    }

    @Override
    public void schedulePeriodicCheck(long intervalMillis) {
        if (appContext == null) {
            return;
        }
        AlarmManager am = alarmManager();
        PendingIntent pi = checkIntent(false);
        if (am == null || pi == null) {
            return;
        }
        long interval = Math.max(60L * 1000L, intervalMillis);
        try {
            // 非精确闹钟：随系统批量唤醒，省电、够轻
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + interval, interval, pi);
        } catch (Exception ignored) {
            // 同上，交给 START_STICKY 兜底
        }
    }

    @Override
    public void cancelPeriodicCheck() {
        cancelAlarm(checkIntent(true));
    }

    /**
     * 开机自启是否可用：本应用若是默认桌面，系统开机就会自动拉起；
     * 否则只能靠 {@code BOOT_COMPLETED} 广播 + 常驻服务补偿。
     * 判定用包管理器解析 HOME，不猜车型、不看系统版本。
     */
    @Override
    public boolean isBootAutostartAvailable() {
        if (appContext == null) {
            return false;
        }
        try {
            PackageManager pm = appContext.getPackageManager();
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (info == null || info.activityInfo == null) {
                return false;
            }
            return appContext.getPackageName().equals(info.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------- 内部 ----------------

    private AlarmManager alarmManager() {
        try {
            return (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    private void cancelAlarm(PendingIntent pi) {
        AlarmManager am = alarmManager();
        if (am == null || pi == null) {
            return;
        }
        try {
            am.cancel(pi);
            pi.cancel();
        } catch (Exception ignored) {
            // 取消失败只会多一次空转，不影响功能
        }
    }

    /** 重启闹钟的 PendingIntent；取消时用 FLAG_NO_CREATE，避免取消反而造出新实例。 */
    private PendingIntent restartIntent(boolean forCancel) {
        return buildIntent(KeepAliveReceiver.ACTION_RESTART, RC_RESTART, forCancel);
    }

    private PendingIntent checkIntent(boolean forCancel) {
        return buildIntent(KeepAliveReceiver.ACTION_CHECK, RC_CHECK, forCancel);
    }

    private PendingIntent buildIntent(String action, int requestCode, boolean forCancel) {
        if (appContext == null) {
            return null;
        }
        Intent intent = new Intent(appContext, KeepAliveReceiver.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (forCancel) {
            flags |= PendingIntent.FLAG_NO_CREATE;
        }
        try {
            return PendingIntent.getBroadcast(appContext, requestCode, intent, flags);
        } catch (Exception e) {
            return null;
        }
    }
}
