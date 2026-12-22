package com.lykeke.launcher.vehicle;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;

import com.lykeke.launcher.data.CarCapabilityProbe;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 车辆信号可用性探测。
 *
 * <p>车机是否把车辆数据开放给普通应用，没有统一答案 —— 取决于固件里
 * 服务端的导出配置和 SELinux 策略。文档和经验都不可靠，只能在实车上试。
 *
 * <p>本类只做<b>探测与如实汇报</b>：逐条尝试各种公开的取值途径，
 * 记录成功与否和具体错误。不绕过任何权限检查 —— 拿不到就报拿不到。
 *
 * <p>跑完把结果发回来，就能据此决定车辆信号到底要不要额外权限，
 * 或者这条路在固件上根本没开。
 */
public final class Probe {

    /** 单条探测结果。 */
    public static class Finding {
        /** 途径名称，给用户看的。 */
        public final String name;
        /** 是否拿到值。 */
        public final boolean ok;
        /** 拿到的值，或失败原因。 */
        public final String detail;

        Finding(String name, boolean ok, String detail) {
            this.name = name;
            this.ok = ok;
            this.detail = detail;
        }
    }

    /** 一次完整探测的报告。 */
    public static class Report {
        public final List<Finding> findings = new ArrayList<Finding>();
        /** 是否至少有一条途径拿到了车辆身份信息。 */
        public boolean gotIdentity;
        /** 是否至少有一条途径拿到了车辆信号服务。 */
        public boolean gotSignal;

        /** 有多少条途径成功。 */
        public int okCount() {
            int n = 0;
            for (Finding f : findings) {
                if (f.ok) {
                    n++;
                }
            }
            return n;
        }
    }

    /** 用于读取系统属性和 binder 服务的反射入口。 */
    private static Method sysPropGet;
    private static Method serviceGet;
    private static Method checkPermission;

    /**
     * 车辆属性服务的候选名。
     *
     * <p>ECARX 是这套车机的语音与车辆信号底座，服务名的差异来自固件版本和
     * 是否开启 AAOS 兼容层，所以常见几种一起试。命中哪个不重要，
     * 重要的是到底有没有一个能读到 —— 一个都没有就是固件没开放。
     */
    private static final String[] SIGNAL_SERVICES = {
            "ecarx_vehicle",
            "ecarx.vehicleinfo",
            "ecarx_vehicle_info",
            "ecarx_property",
            "ecarx.carproperty",
            "vehicle",
            "vendor.vehicle",
            "car",
            "car_service",
            "carprop",
    };

    private Probe() {
    }

    public static Report run(Context ctx) {
        Report r = new Report();
        initReflection();
        AppProbeHelper.collectSystemPermissions(ctx);
        AppProbeHelper.probeIdentity(ctx, r);
        probeSystemProperties(r);
        probeSignalServices(r);
        probeEcarxPush(r);
        probeNaviInterface(ctx, r);
        AppProbeHelper.probePrivilegedApps(ctx, r);
        AppProbeHelper.probeDisplaySpaces(ctx, r);
        AppProbeHelper.probePackage(ctx, r);
        return r;
    }

    // ---------------- VIN / 序列号 ----------------

    /**
     * 车辆身份信息有几条公开途径，逐条试。
     *
     * <p>注意顺序：先试系统属性再试 Build，因为部分固件会把 VIN
     * 直接编译进 {@code ro.boot.*} 属性，普通应用可读。
     */
    private static void probeSystemProperties(Report r) {
        String[] keys = {"ro.boot.vin", "ro.vin", "ro.boot.serialno", "ro.serialno"};
        for (String k : keys) {
            String v = sysProp(k);
            r.findings.add(new Finding("属性 " + k, v != null, v == null ? "读不到或不存在" : v));
            if (v != null && !v.trim().isEmpty()) {
                r.gotIdentity = true;
            }
        }
        probeSerial(r);
    }

    private static void probeSerial(Report r) {
        // Build.getSerial() 是 API 18 正式接口，4.4 上可用
        String serial = null;
        try {
            Method m = Build.class.getMethod("getSerial");
            serial = String.valueOf(m.invoke(null));
        } catch (Exception ignored) {
            serial = null;
        }
        if (serial == null || serial.equals("unknown")) {
            serial = null;
        }
        r.findings.add(new Finding("Build.getSerial()", serial != null,
                serial == null ? "返回 unknown 或受限" : serial));
        if (serial != null) {
            r.gotIdentity = true;
        }
    }

    // ---------------- 车辆信号服务 ----------------

    /**
     * 尝试取车机的车辆属性服务。
     *
     * <p>两条路：Android 10+ 的 CarApi（4.4 上不存在，直接跳过），
     * 以及车机厂商可能导出的 binder 服务。服务名各家不统一，
     * 常见几种都试一遍。
     */
    private static void probeSignalServices(Report r) {
        probeCarClasses(r);
        probeAdaptApiClasses(r);
        probeBinderSignalServices(r);
    }

    /**
     *
     * <p>清单与探测逻辑都在 {@link CarCapabilityProbe}（data 层，纯反射零 import）：
     * 本方法只把结果粘进报告。三个类名是<b>接口事实</b>（车机上有这些类名），
     * 不是猜的；列在这里是为了让「这台车机到底开放了什么」有一句可查的实话。
     */
    private static void probeAdaptApiClasses(Report r) {
        for (CarCapabilityProbe.Finding f : CarCapabilityProbe.probeAll()) {
            r.findings.add(new Finding("适配接口 " + f.className, f.present,
                    f.present ? "存在，公开方法 " + f.methodCount + " 个：" + f.methodSummary
                            : "不存在"));
        }
    }

    private static void probeCarClasses(Report r) {
        boolean carApiPresent = classPresent("android.car.hardware.property.CarPropertyManager");
        r.findings.add(new Finding("CarApi（AAOS）", carApiPresent,
                carApiPresent ? "系统带 CarApi，车机为 Android 10+ 架构"
                        : "系统无 CarApi（旧版车机属正常）"));

        String[] carClasses = {
                "android.car.hardware.property.CarPropertyManager",
                "car.carproperty.CarPropertyManager",
                "android.car.hardware.property.ICarProperty",
                "ecarx.car.ICarProperty",
        };
        for (String cn : carClasses) {
            boolean present = classPresent(cn);
            r.findings.add(new Finding("车辆属性类 " + cn, present, present ? "存在" : "不存在"));
        }
    }

    private static void probeBinderSignalServices(Report r) {
        int hits = 0;
        StringBuilder got = new StringBuilder();
        for (String s : SIGNAL_SERVICES) {
            Object handle = binderService(s);
            if (handle != null) {
                hits++;
                if (got.length() > 0) {
                    got.append('、');
                }
                got.append(s);
                r.gotSignal = true;
            }
        }
        r.findings.add(new Finding("binder 车辆服务", hits > 0,
                hits > 0 ? "命中 " + hits + " 个：" + got
                        : "候选 " + SIGNAL_SERVICES.length + " 个全部不可读"));
    }

    // ---------------- ECARX 推送通道 ----------------

    /**
     * 探测 ECARX 推送通道。
     *
     * <p>车机固件里带 {@code ecarx.permission.PUSH} 这个权限，说明它有一套
     * 主动推送机制（HUD 图文下发、语音播报都走它）。这条通道比自建蓝牙
     * 链路稳，所以先确认它在不在、被谁占着。
     *
     * <p>只读探测：检查权限声明是否存在、是否有服务在用，
     * 不注册推送也不接收数据。
     */
    private static void probeEcarxPush(Report r) {
        String[] pushPerms = {
                "ecarx.permission.PUSH",
                "com.ecarx.permission.PUSH",
                "android.car.permission.CAR_VENDOR_EXTENSION",
                "ecarx.oem.permission.OPENAPI_NAVI_PERMISSION",
                "android.car.permission.CAR_CONTROL_AUDIO_VOLUME",
                "android.cevt.dimsupportservice.permission.DIM_MESSAGING",
        };
        for (String p : pushPerms) {
            r.findings.add(new Finding("推送权限 " + p, false,
                    permissionDeclared(p) ? "系统有此权限定义" : "系统无此权限定义"));
        }
        probePushServices(r);
    }

    private static void probePushServices(Report r) {
        String[] pushServices = {
                "ecarx_push", "ecarx.push", "ecarx_ipc", "ecarx.appmanager",
        };
        int hits = 0;
        StringBuilder got = new StringBuilder();
        for (String s : pushServices) {
            if (binderService(s) != null) {
                hits++;
                if (got.length() > 0) {
                    got.append('、');
                }
                got.append(s);
            }
        }
        r.findings.add(new Finding("推送服务", hits > 0,
                hits > 0 ? "命中：" + got : "候选 " + pushServices.length + " 个均不可读"));
    }

    // ---------------- 导航意图接口 ----------------

    /**
     * 车机自带导航对外暴露的是一组广播 action：发起/停止导航、回家、去公司、
     * 目的地搜索、更新引导信息。这是公开可见的接口表面——任何应用都能发广播，
     * 不需要 OEM 私有 SDK。
     *
     * <p>逐个 action 查系统里有没有接收者：有接收者说明这条指令在本固件上是活的，
     * 一个都没有说明这套 action 没实现（或接收者未导出）。
     */
    private static void probeNaviInterface(Context ctx, Report r) {
        String[] actions = {
                "ecarx.navi.START_NAVI",
                "ecarx.navi.STOP_NAVI",
                "ecarx.navi.GO_HOME",
                "ecarx.navi.DESTINATION_SEARCH",
                "ecarx.navi.UPDATE_GUIDEINFO",
                "ecarx.intent.action.NAVI_SERVICE_STARTED",
        };
        PackageManager pm = ctx.getPackageManager();
        List<String> live = new ArrayList<String>();
        for (String a : actions) {
            try {
                List<ResolveInfo> rs = pm.queryBroadcastReceivers(new Intent(a), 0);
                if (rs != null && !rs.isEmpty()) {
                    live.add(a);
                }
            } catch (Exception ignored) {
            }
        }
        r.findings.add(new Finding("导航意图接口", !live.isEmpty(),
                live.isEmpty() ? actions.length + " 个候选 action 均无接收者"
                        : live.size() + "/" + actions.length + " 个有接收者：" + join(live)));
        if (!live.isEmpty()) {
            r.gotSignal = true;
        }
    }

    // ---------------- 反射工具 ----------------

    private static void initReflection() {
        if (sysPropGet == null) {
            try {
                Class<?> c = Class.forName("android.os.SystemProperties");
                sysPropGet = c.getMethod("get", String.class);
            } catch (Exception ignored) {
                sysPropGet = null;
            }
        }
        if (serviceGet == null) {
            try {
                Class<?> c = Class.forName("android.os.ServiceManager");
                serviceGet = c.getMethod("getService", String.class);
            } catch (Exception ignored) {
                serviceGet = null;
            }
        }
        if (checkPermission == null) {
            try {
                Class<?> c = Class.forName("android.os.PermissionManager");
                checkPermission = c.getMethod("checkPermission", String.class, String.class);
            } catch (Exception ignored) {
                checkPermission = null;
            }
        }
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 判断系统是否定义了这个权限。
     *
     * <p>{@code checkPermission} 返回 granted 只说明本应用拿到了，
     * 拿不到时区分不了「权限不存在」和「存在但没给我」——
     * 所以先查本应用有没有声明：没声明却仍返回 granted，
     * 说明这是系统级签名权限，已被授予。
     */
    private static boolean permissionDeclared(String name) {
        try {
            if (checkPermission != null) {
                Object v = checkPermission.invoke(null, name, "android");
                return v instanceof Integer && ((Integer) v) == 0 /* GRANTED */;
            }
        } catch (Exception ignored) {
        }
        return AppProbeHelper.hasSystemPermission(name);
    }

    private static String sysProp(String key) {
        if (sysPropGet == null) {
            return null;
        }
        try {
            Object v = sysPropGet.invoke(null, key);
            if (v == null) {
                return null;
            }
            String s = String.valueOf(v).trim();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private static Object binderService(String name) {
        if (serviceGet == null) {
            return null;
        }
        try {
            return serviceGet.invoke(null, name);
        } catch (Exception e) {
            return null;
        }
    }

    private static String join(List<String> xs) {
        StringBuilder sb = new StringBuilder();
        for (String x : xs) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append(x);
        }
        return sb.toString();
    }
}
