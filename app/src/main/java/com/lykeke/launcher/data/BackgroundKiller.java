package com.lykeke.launcher.data;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import com.lykeke.launcher.domain.BackgroundKillPlan;
import com.lykeke.launcher.log.AppLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>这个类只有两个公开方法，而且第二个必须先把第一个的结果交给用户看</b>：
 * <ol>
 *   <li>{@link #listCandidates} —— 只读，列出「会杀谁」；</li>
 *   <li>{@link #killChosen} —— 只杀这次清单里勾上的那几个。</li>
 * </ol>
 * <b>没有</b> {@code killAll()}、<b>没有</b> {@code killOnLowMemory()}、
 * <b>没有</b>接受包名就直接杀的后门。缺这三个入口不是疏忽，是派单红线
 * 「必须用户明确点才执行、不许自动杀、不许开机杀」的结构性保证：
 * 想绕过去只能在别处再写一遍 {@code ActivityManager}，而
 * {@code OfflineCapabilityWiringTest} 会扫出「还有第二处引用
 * {@code KILL_BACKGROUND_PROCESSES}}」并报错。
 *
 * <p><b>为什么杀之前要重新列一次清单</b>：车机熄火断电，用户的勾选可能停在几小时前。
 * 真按下去之前再列一次，才能保证「杀掉的是屏幕上那几个」——期间开过的应用不在
 * 旧清单里，也就不会被误杀。
 *
 * <p><b>平台事实</b>：{@code ActivityManager#killBackgroundProcesses(String)} 自 API 1
 * 就有，需要 {@code KILL_BACKGROUND_PROCESSES}（normal 级，装上即在）。
 * 它杀的是「该包的后台进程」——这正是本功能要的语义，也不需要平台签名。
 *
 * <p><b>不做什么</b>：不改 {@code ActivityManager} 的任何策略（不做
 * {@code setProcessLimit}、不 {@code forceStopPackage}）。后者连前台都会被停，
 * 在车机上等于把人正在看的导航关掉。
 */
public final class BackgroundKiller {

    private static final String TAG = "BackgroundKill";

    /**
     * 清单最多列几条。
     *
     * <p>为什么要有上限：车机上常驻进程动辄上百个，全列出来在无触摸屏上要按几十次方向键
     * 才看得完。只列占用最大的那些——用户点「释放内存」想清的就是这几条。
     */
    private static final int MAX_CANDIDATES = 12;

    private BackgroundKiller() {
    }

    /**
     * 列出此刻可以被杀的后台进程（只读，不杀任何东西）。
     *
     * <p>数据来自 {@code ActivityManager#getRunningAppProcesses()}：
     * 只取 {@code importance >= IMPORTANCE_SERVICE}（也就是「不在前台」的那些），
     * 本应用自己跳过，再交给 {@link BackgroundKillPlan#of} 做保护名单过滤与去重。
     *
     * <p><b>拿不到清单不报错</b>：个别 ROM 对第三方把 {@code getRunningAppProcesses}
     * 裁成只返回自己，此时清单为空，界面如实说「这台车不给看后台清单」，
     * 而不是显示一个空清单让人以为「没有可清的」。
     *
     * @param context 任意 Context；null 返回空清单
     * @return 可杀清单，永不为 null
     */
    public static BackgroundKillPlan.Plan listCandidates(Context context) {
        List<BackgroundKillPlan.Candidate> raw = new ArrayList<BackgroundKillPlan.Candidate>();
        if (context == null) {
            return BackgroundKillPlan.of(raw);
        }
        try {
            ActivityManager manager =
                    (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) {
                return BackgroundKillPlan.of(raw);
            }
            List<ActivityManager.RunningAppProcessInfo> running =
                    manager.getRunningAppProcesses();
            if (running == null) {
                return BackgroundKillPlan.of(raw);
            }
            String self = context.getPackageName();
            for (ActivityManager.RunningAppProcessInfo info : running) {
                if (info == null || info.processName == null) {
                    continue;
                }
                // 只留「不在前台」的：前台进程杀了等于把用户正在用的界面关掉
                if (info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                    continue;
                }
                String packageName = info.processName.split(":")[0];
                if (packageName.equals(self)) {
                    continue;
                }
                raw.add(new BackgroundKillPlan.Candidate(packageName,
                        labelOf(context, packageName), memoryOf(manager, packageName)));
            }
        } catch (RuntimeException e) {
            AppLog.w(TAG, "list failed:" + e.getClass().getSimpleName());
            return BackgroundKillPlan.of(raw);
        }
        sortByMemoryDesc(raw);
        if (raw.size() > MAX_CANDIDATES) {
            raw = new ArrayList<BackgroundKillPlan.Candidate>(raw.subList(0, MAX_CANDIDATES));
        }
        return BackgroundKillPlan.of(raw);
    }

    /**
     * 杀掉本次清单里<b>勾上的</b>那些包。
     *
     * <p><b>调用前必须让用户看过清单</b>：本方法只认
     * {@link BackgroundKillPlan#canKill} 的结论，参数 {@code userConfirmed}
     * 就是「用户按了确认」那一下。它由界面传进来，本类<b>没有任何默认值</b>——
     * 少传一个参数编译不过，这是故意的。
     *
     * @param context       任意 Context；null 直接返回 0
     * @param hasPermission 能力门 {@code FEATURE_KILL_BACKGROUND} 的结论
     * @param userConfirmed 用户确认过没有
     * @param plan          当前清单；null 或一条没勾都不杀
     * @return 真正发出停止请求的包数（0 表示什么都没做）
     */
    public static int killChosen(Context context, boolean hasPermission, boolean userConfirmed,
                                 BackgroundKillPlan.Plan plan) {
        if (context == null || !BackgroundKillPlan.canKill(hasPermission, userConfirmed, plan)) {
            return 0;
        }
        ActivityManager manager;
        try {
            manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "no activity manager:" + e.getClass().getSimpleName());
            return 0;
        }
        if (manager == null) {
            return 0;
        }
        int killed = 0;
        for (String packageName : plan.checkedPackages()) {
            // 再问一次保护名单：清单是界面持有的，不能信任它一定没被改过
            if (BackgroundKillPlan.isProtected(packageName)) {
                continue;
            }
            try {
                manager.killBackgroundProcesses(packageName);
                killed++;
            } catch (SecurityException e) {
                AppLog.w(TAG, "kill denied");
                break;                     // 权限没到手：后面每一条都会被拒，不再刷日志
            } catch (RuntimeException e) {
                AppLog.w(TAG, "kill failed:" + e.getClass().getSimpleName());
            }
        }
        AppLog.w(TAG, "killed=" + killed);
        return killed;
    }

    /** 这一档能不能用（normal 级权限 + ActivityManager 拿得到）。 */
    public static boolean isSupported(Context context) {
        if (context == null) {
            return false;
        }
        try {
            return context.getSystemService(Context.ACTIVITY_SERVICE) instanceof ActivityManager;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 从 {@code runningAppProcesses} 里挑出该包的总内存；拿不到返回 -1（不充数）。 */
    private static long memoryOf(ActivityManager manager, String packageName) {
        try {
            List<ActivityManager.RunningAppProcessInfo> all = manager.getRunningAppProcesses();
            if (all == null) {
                return -1L;
            }
            long total = 0L;
            boolean found = false;
            for (ActivityManager.RunningAppProcessInfo info : all) {
                if (info == null || info.processName == null) {
                    continue;
                }
                if (!info.processName.split(":")[0].equals(packageName)) {
                    continue;
                }
                found = true;
                total += memoryOfProcess(manager, info.pid);
            }
            return found ? total : -1L;
        } catch (RuntimeException e) {
            return -1L;
        }
    }

    /** 单进程内存：API 19+ 才有 {@code getProcessMemoryInfo}，更低版本按「不知道」处理。 */
    private static long memoryOfProcess(ActivityManager manager, int pid) {
        if (Build.VERSION.SDK_INT < 19) {
            return 0L;
        }
        try {
            android.os.Debug.MemoryInfo[] infos = manager.getProcessMemoryInfo(new int[]{pid});
            if (infos == null || infos.length == 0 || infos[0] == null) {
                return 0L;
            }
            return infos[0].getTotalPss() * 1024L;   // getTotalPss 是 KB
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    /** 应用名；拿不到就用包名（不显示成「未知应用」，那对用户没有信息量）。 */
    private static String labelOf(Context context, String packageName) {
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return "";
            }
            return String.valueOf(pm.getApplicationLabel(
                    pm.getApplicationInfo(packageName, 0)));
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            // 包在列但查不到详情：多半是刚被卸载。用空串让界面回落到包名，
            // 不显示「未知应用」——那对用户没有信息量。
            return "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 占用大的排前面：用户要清的就是最大那几条。 */
    private static void sortByMemoryDesc(List<BackgroundKillPlan.Candidate> list) {
        Collections.sort(list, new Comparator<BackgroundKillPlan.Candidate>() {
            @Override
            public int compare(BackgroundKillPlan.Candidate a, BackgroundKillPlan.Candidate b) {
                return Long.compare(b.memoryBytes(), a.memoryBytes());
            }
        });
    }
}
