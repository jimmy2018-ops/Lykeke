package com.lykeke.launcher.vehicle;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 系统应用、屏幕空间与安装权限探测辅助类。
 * 将应用空间与包信息相关探测逻辑从 {@link Probe} 抽离，确保核心类行数和函数复杂度受控。
 */
public final class AppProbeHelper {

    private static final String[] KEYWORDS = {
            "ecarx", "vehicle", "car", "hud", "cluster", "wecar", "dudu"
    };

    private static final String[] WANTED_PERMISSIONS = {
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_ADMIN",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.INTERNET",
    };

    /**
     * 系统里出现过的权限名。
     *
     * <p>采集方式：扫一遍已安装包的 requestedPermissions，
     * 这是旧版本上唯一可行的判断方式 —— 没有接口能直接问
     * 「系统定义了哪些自定义权限」。
     */
    private static final Set<String> SYSTEM_PERMISSIONS = new HashSet<String>();

    private AppProbeHelper() {
    }

    // ---------------- 进程与安装位置 ----------------

    /**
     * 先确认自己是什么身份。
     *
     * <p>uid 1000 是系统 uid，1000–1999 是系统应用区间，
     * 只有落在这个区间才有资格访问车机导出的系统服务。
     */
    public static void probeIdentity(Context ctx, Probe.Report r) {
        int uid = Process.myUid();
        String kind = uid == 1000 ? "系统 uid"
                : (uid >= 1000 && uid < 2000 ? "系统应用区间 " + uid : "普通应用 uid " + uid);
        r.findings.add(new Probe.Finding("进程身份", true, kind));

        probeInstallFlags(ctx, r);
        probeInstallSourceDir(ctx, r);
    }

    private static void probeInstallFlags(Context ctx, Probe.Report r) {
        try {
            ApplicationInfo ai = ctx.getPackageManager()
                    .getApplicationInfo(ctx.getPackageName(), 0);
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean updated = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            String where = "未标记为系统应用";
            if (system) {
                where = updated ? "系统应用（已更新）" : "系统应用";
            }
            r.findings.add(new Probe.Finding("安装属性", true, where + "  flags=0x" + Integer.toHexString(ai.flags)));
        } catch (Exception e) {
            r.findings.add(new Probe.Finding("安装属性", false, describe(e)));
        }
    }

    private static void probeInstallSourceDir(Context ctx, Probe.Report r) {
        String src;
        try {
            src = ctx.getPackageManager()
                    .getApplicationInfo(ctx.getPackageName(), 0).sourceDir;
        } catch (Exception e) {
            src = "?";
        }
        boolean onSystem = src.startsWith("/system/") || src.startsWith("/product/");
        r.findings.add(new Probe.Finding("安装位置", true, src + (onSystem ? "  ← 系统分区" : "  ← 数据分区")));
    }

    // ---------------- 屏幕空间（多用户） ----------------

    /**
     * 车机的每个「屏幕空间」在系统层面就是一个 Android 用户：中控是一个 user，
     * 副驾是另一个，应用装到哪个空间就是装到哪个 user。
     *
     * <p>这条信息是装车时直接要用的：知道本应用现在落在哪个空间、车机一共有几个空间、
     * 桌面是哪个应用，才能判断「装上了但桌面不显示」时该重启谁。
     */
    public static void probeDisplaySpaces(Context ctx, Probe.Report r) {
        int uid = Process.myUid();
        int userId = uid / 100000;
        r.findings.add(new Probe.Finding("屏幕空间", true,
                "本应用在 user " + userId + "（uid " + uid + "）"));

        int userCount = queryUserCount(ctx);
        r.findings.add(new Probe.Finding("用户空间数", userCount > 0,
                userCount > 0 ? userCount + " 个空间"
                        : "无权列举（隐藏接口受限），只知本应用所在空间"));

        List<String> launchers = queryLauncherApps(ctx);
        r.findings.add(new Probe.Finding("桌面应用", !launchers.isEmpty(),
                launchers.isEmpty() ? "查不到桌面应用" : join(launchers)));
    }

    private static int queryUserCount(Context ctx) {
        try {
            Object um = ctx.getSystemService(Context.USER_SERVICE);
            Method m = um.getClass().getMethod("getUsers");
            Object list = m.invoke(um);
            if (list != null) {
                return java.lang.reflect.Array.getLength(list);
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    private static List<String> queryLauncherApps(Context ctx) {
        List<String> launchers = new ArrayList<String>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> rs = ctx.getPackageManager().queryIntentActivities(home, 0);
            if (rs != null) {
                for (ResolveInfo ri : rs) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        launchers.add(ri.activityInfo.packageName);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return launchers;
    }

    // ---------------- 系统特权应用 ----------------

    /**
     * 列出系统里的特权应用。
     *
     * <p>用处在于反查：这个车机上谁拿到了车辆相关能力，
     * 它们装在哪、是什么身份。看到清单就知道自己缺的是签名还是分区。
     */
    public static void probePrivilegedApps(Context ctx, Probe.Report r) {
        PackageManager pm = ctx.getPackageManager();
        List<ApplicationInfo> apps;
        try {
            apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        } catch (Exception e) {
            r.findings.add(new Probe.Finding("系统特权应用", false, describe(e)));
            return;
        }
        if (apps == null) {
            r.findings.add(new Probe.Finding("系统特权应用", false, "取不到应用列表"));
            return;
        }

        List<String> hits = new ArrayList<String>();
        int[] counts = new int[2]; // [0] = systemCount, [1] = privCount
        scanPrivilegedApps(apps, hits, counts);
        formatPrivilegedResult(r, hits, counts[0], counts[1]);
    }

    private static void scanPrivilegedApps(List<ApplicationInfo> apps, List<String> hits, int[] counts) {
        for (ApplicationInfo ai : apps) {
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (system) {
                counts[0]++;
            }
            if (ai.sourceDir != null && ai.sourceDir.contains("/priv-app/")) {
                counts[1]++;
            }
            matchAppKeyword(ai, hits);
        }
    }

    private static void matchAppKeyword(ApplicationInfo ai, List<String> hits) {
        String pkg = ai.packageName;
        if (pkg == null) {
            return;
        }
        String low = pkg.toLowerCase();
        for (String k : KEYWORDS) {
            if (low.contains(k)) {
                String tag = resolveAppTag(ai);
                boolean updated = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                hits.add(pkg + "［" + tag + (updated ? "·已更新" : "") + "］");
                break;
            }
        }
    }

    private static String resolveAppTag(ApplicationInfo ai) {
        String where = ai.sourceDir == null ? "?" : ai.sourceDir;
        if (where.contains("/priv-app/")) {
            return "特权";
        } else if (where.contains("/system/app/")) {
            return "系统";
        } else if (where.startsWith("/data/")) {
            return "数据分区";
        }
        return "其他";
    }

    private static void formatPrivilegedResult(Probe.Report r, List<String> hits, int systemCount, int privCount) {
        StringBuilder sb = new StringBuilder();
        sb.append("系统应用 ").append(systemCount).append(" 个，特权分区 ").append(privCount).append(" 个");
        if (!hits.isEmpty()) {
            sb.append("；车辆相关：").append(join(hits));
        }
        r.findings.add(new Probe.Finding("系统应用清单", !hits.isEmpty() || privCount > 0, sb.toString()));
    }

    // ---------------- 应用自身信息 ----------------

    /**
     * 车辆相关能力有没有，关键看系统里有没有对应的 CarApi 服务包。
     * 这里查一下本应用声明的权限是否被真正授予 —— 声明了不等于拿到了。
     */
    public static void probePackage(Context ctx, Probe.Report r) {
        List<String> denied = new ArrayList<String>();
        for (String p : WANTED_PERMISSIONS) {
            if (!isPermissionGranted(ctx, p)) {
                denied.add(p.substring(p.lastIndexOf('.') + 1));
            }
        }
        r.findings.add(new Probe.Finding("权限授予", denied.isEmpty(),
                denied.isEmpty() ? "声明的关键权限均已授予"
                        : "未授予：" + join(denied)));
    }

    private static boolean isPermissionGranted(Context ctx, String permission) {
        try {
            PackageInfo pi = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions != null) {
                int idx = indexOf(pi.requestedPermissions, permission);
                if (idx >= 0 && pi.requestedPermissionsFlags != null
                        && (pi.requestedPermissionsFlags[idx]
                        & PackageInfo.REQUESTED_PERMISSION_GRANTED) == 0) {
                    return false;
                }
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void collectSystemPermissions(Context ctx) {
        SYSTEM_PERMISSIONS.clear();
        try {
            List<ApplicationInfo> apps = ctx.getPackageManager()
                    .getInstalledApplications(0);
            if (apps == null) {
                return;
            }
            for (ApplicationInfo ai : apps) {
                extractPackagePermissions(ctx, ai);
            }
        } catch (Exception ignored) {
        }
    }

    private static void extractPackagePermissions(Context ctx, ApplicationInfo ai) {
        if (ai.packageName == null) {
            return;
        }
        try {
            PackageInfo pi = ctx.getPackageManager()
                    .getPackageInfo(ai.packageName, PackageManager.GET_PERMISSIONS);
            if (pi != null && pi.requestedPermissions != null) {
                for (String p : pi.requestedPermissions) {
                    SYSTEM_PERMISSIONS.add(p);
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static boolean hasSystemPermission(String name) {
        return SYSTEM_PERMISSIONS.contains(name);
    }

    static String describe(Exception e) {
        Throwable t = e.getCause() != null ? e.getCause() : e;
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    static String join(List<String> xs) {
        StringBuilder sb = new StringBuilder();
        for (String x : xs) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append(x);
        }
        return sb.toString();
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) {
            if (v.equals(arr[i])) {
                return i;
            }
        }
        return -1;
    }
}
