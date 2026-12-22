package com.lykeke.launcher.data;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.util.DisplayMetrics;

import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformProbes;
import com.lykeke.launcher.domain.SelfCheckReadings;

import java.security.MessageDigest;

/**
 * 环境自检读数的装配（data 层，唯一接触系统服务的地方）。
 *
 * <p><b>它替谁干活</b>：{@code domain/SelfCheckReadings} 是纯值对象、零 Android import；
 * 真正去问 {@code Build} / {@code PackageManager} / {@code StatFs} /
 * {@code ConnectivityManager} 的事都在这里，装配完交回业务层。
 *
 * <p><b>四条硬约束（改这个类之前先读一遍）</b>：
 * <ol>
 *   <li><b>零出站</b>：本类<b>不发任何请求</b>、不开任何端口、不做组播发现。
 *       网络只问 {@link ConnectivityManager} 的当前状态（一次本地 binder 查询）。
 *       所以 {@code 投屏设备数} 一栏永远写「不可用（不发起设备发现）」——
 *       为了凑一个数字去扫网段，等于给诊断包加了一个外联，红线不许；</li>
 *   <li><b>绝不读定位坐标</b>：定位只判三态（可用 / 未授权 / 无读数），
 *       <b>不调</b> {@code getLastKnownLocation}、<b>不注册</b>任何定位监听——
 *       那些 API 一调，经纬度就进了进程内存，本工程连这一步都不做；</li>
 *   <li><b>逐项兜底</b>：每个取值都 try-catch，取不到写 {@code unknown}。
 *       任何一项失败都不许把整份读数拖垮——诊断包的价值在于「有多少写多少」；</li>
 *   <li><b>不加权限</b>：本类用到的每条能力（{@code PackageManager} / {@code StatFs} /
 *       {@code ConnectivityManager} 状态 / 堆用量）都是普通应用与生俱来的，
 *       本类<b>不新增、也不请求</b>任何 {@code uses-permission}。</li>
 * </ol>
 *
 * <p><b>线程</b>：{@link #read(Context)} 会查 {@code StatFs} 与 {@code PackageManager}，
 * 属轻量本地调用，但打包本来就跑在后台线程上（{@code DiagnosticExporter} 的
 * {@code lykeke-diag}），调用方照旧在后台调。
 */
public final class SelfCheckSource {

    /** 平台公签（AOSP 公开测试密钥）的证书 SHA-256，小写十六进制。 */
    private static final String PLATFORM_SHA256 =
            "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8";

    /** 人话：是 / 否 / 取不到。 */
    private static final String YES = "是";
    private static final String NO = "否";

    /** 一兆字节。 */
    private static final long MB = 1024L * 1024L;

    private SelfCheckSource() {
    }

    /**
     * 装配一份环境自检读数。
     *
     * <p>任何一项失败只会让那一项变成 {@code unknown}，不会抛异常、不会返回 null。
     *
     * @param context 任意 Context；null 时返回全 {@code unknown} 的读数
     * @return 读数，永不为 null
     */
    public static SelfCheckReadings read(Context context) {
        if (context == null) {
            return SelfCheckReadings.empty();
        }
        Context app = context.getApplicationContext();
        Context base = app != null ? app : context;
        SelfCheckReadings.Builder builder = new SelfCheckReadings.Builder();
        platform(builder, base);
        screen(builder, base);
        signature(builder, base);
        storage(builder);
        memory(builder, base);
        network(builder, base);
        builder.castDevices("不可用（诊断包不发起设备发现）");
        builder.locationState(locationState(base));
        return builder.build();
    }

    // ---------------- 平台与机型 ----------------

    /**
     * 平台显示名 / 系统版本 / SDK 号 / 机型 / 构建指纹。
     *
     * <p><b>构建指纹是什么</b>：{@code Build.FINGERPRINT}，形如
     * {@code LynkCo/CS11/CS11:4.4.2/KOT49H/xxx:user/release-keys}。
     * 同一台车机刷不同固件时，系统版本串（{@code 4.4.2}）一字不差，
     * 只有指纹里的 build id 与 incremental 能把两版固件区分开——
     * 而「同一系统版本、不同固件」恰恰是行为差异最常见的来源。
     *
     * <p><b>不含隐私</b>：指纹是 {@code brand/product/device/release/id/incremental/tags}
     * 的拼接，没有车架号、没有定位、没有账号。它仍照旧过一遍既有的
     * {@code DiagnosticPackage.scrub} 兜底，本类不新增任何脱敏规则。
     */
    private static void platform(SelfCheckReadings.Builder builder, Context base) {
        builder.platformName(platformName(base));
        builder.systemVersion(valueOf(Build.VERSION.RELEASE));
        builder.sdkInt(String.valueOf(Build.VERSION.SDK_INT));
        builder.deviceModel(valueOf(Build.MODEL));
        builder.buildFingerprint(valueOf(Build.FINGERPRINT));
    }

    /**
     * 平台显示名：走既有探测器的结论（{@code IPlatformProbe#platformType}）。
     *
     * <p>识别不到时写 {@code unknown}——本类<b>不猜</b>平台：按属性名猜出来的平台
     * 一旦猜错，维护者会拿着错误的平台去查一个不相干的问题。
     */
    private static String platformName(Context base) {
        try {
            IPlatformProbe probe = PlatformProbes.create(base);
            if (probe == null || probe.platformType() == null) {
                return SelfCheckReadings.UNKNOWN;
            }
            return probe.platformType().displayName();
        } catch (Throwable t) {
            return SelfCheckReadings.UNKNOWN;
        }
    }

    // ---------------- 屏幕 ----------------

    /** 屏幕像素宽高 / 密度 / 逻辑 dp 宽高。 */
    private static void screen(SelfCheckReadings.Builder builder, Context base) {
        try {
            DisplayMetrics metrics = base.getResources().getDisplayMetrics();
            if (metrics == null) {
                return;
            }
            int dpi = metrics.densityDpi;
            builder.screenWidthPx(String.valueOf(metrics.widthPixels));
            builder.screenHeightPx(String.valueOf(metrics.heightPixels));
            builder.densityDpi(dpi > 0 ? String.valueOf(dpi) : null);
            builder.screenWidthDp(dp(metrics.widthPixels, dpi));
            builder.screenHeightDp(dp(metrics.heightPixels, dpi));
        } catch (Throwable t) {
            // 拿不到就留 null，构造器会折成 unknown
        }
    }

    /** 像素折 dp：{@code px * 160 / dpi}；dpi 不合法时返回 null（写 unknown）。 */
    private static String dp(int pixels, int dpi) {
        if (dpi <= 0) {
            return null;
        }
        return String.valueOf(Math.round(pixels * 160f / dpi));
    }

    // ---------------- 签名与特权 ----------------

    /** 签名状态 + 是否平台签名 + 关键特权是否可用。 */
    private static void signature(SelfCheckReadings.Builder builder, Context base) {
        String digest = certificateSha256(base);
        if (digest.isEmpty()) {
            builder.signatureState("读不到本包证书");
        } else {
            builder.signatureState("读得到本包证书");
            builder.platformSigned(PLATFORM_SHA256.equals(digest) ? YES : NO);
        }
        builder.privilegedAvailable(privilegeText());
    }

    /**
     * 关键特权是否可用：只报几条 signature 级权限的授予结论，人话。
     *
     * <p>判据全部走能力门（{@link EffectiveGate}），不在这里自己查权限——
     * 能力门是「这台车信不信任本应用」的唯一裁决口，第二份判据必然漂移。
     */
    private static String privilegeText() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            if (gate == null) {
                return SelfCheckReadings.UNKNOWN;
            }
            return "静默安装=" + yesNo(gate.can(ICapabilityGate.FEATURE_SILENT_INSTALL))
                    + " 媒体直读=" + yesNo(gate.can(ICapabilityGate.FEATURE_MEDIA_CONTROL))
                    + " 系统开关=" + yesNo(gate.can(ICapabilityGate.FEATURE_SECURE_SETTINGS))
                    + " 读系统日志=" + yesNo(gate.can(ICapabilityGate.FEATURE_READ_LOGS));
        } catch (Throwable t) {
            return SelfCheckReadings.UNKNOWN;
        }
    }

    /** 布尔折成「是 / 否」。 */
    private static String yesNo(boolean able) {
        return able ? YES : NO;
    }

    /**
     * 本包第一张证书的 SHA-256（小写十六进制）；读不到返回空串。
     *
     * <p>API 28 起用 {@code GET_SIGNING_CERTIFICATES}，更早用 {@code GET_SIGNATURES}；
     * 两条都失败就返回空串，由调用方写「读不到本包证书」。
     */
    @SuppressWarnings("deprecation")
    private static String certificateSha256(Context base) {
        try {
            PackageManager pm = base.getPackageManager();
            if (pm == null) {
                return "";
            }
            String pkg = base.getPackageName();
            Signature[] signatures = signaturesOf(pm, pkg);
            if (signatures == null || signatures.length == 0 || signatures[0] == null) {
                return "";
            }
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(signatures[0].toByteArray());
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 按版本取签名数组；任何异常返回 null。 */
    @SuppressWarnings("deprecation")
    private static Signature[] signaturesOf(PackageManager pm, String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pm.getPackageInfo(pkg,
                        PackageManager.GET_SIGNING_CERTIFICATES);
                if (info != null && info.signingInfo != null) {
                    return info.signingInfo.getApkContentsSigners();
                }
            }
            PackageInfo legacy = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
            return legacy == null ? null : legacy.signatures;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- 存储与内存 ----------------

    /** 内部存储：可用 / 总量（人话 MB）。 */
    private static void storage(SelfCheckReadings.Builder builder) {
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            builder.storageFree(megabytes(fs.getAvailableBytes()));
            builder.storageTotal(megabytes(fs.getTotalBytes()));
        } catch (Throwable t) {
            // 拿不到就留 unknown
        }
    }

    /** 内存：可分配堆上限 / 已用（人话 MB）。 */
    private static void memory(SelfCheckReadings.Builder builder, Context base) {
        try {
            Runtime runtime = Runtime.getRuntime();
            builder.heapLimit(megabytes(runtime.maxMemory()));
            builder.heapUsed(megabytes(runtime.totalMemory() - runtime.freeMemory()));
        } catch (Throwable t) {
            // 拿不到就留 unknown
        }
    }

    /** 字节数折成人话 MB；负数（取不到）返回 null（写 unknown）。 */
    private static String megabytes(long bytes) {
        if (bytes < 0L) {
            return null;
        }
        return (bytes / MB) + " MB";
    }

    // ---------------- 网络 ----------------

    /**
     * 网络：是否连通 + 接入方式。
     *
     * <p><b>只读状态</b>：{@code getActiveNetworkInfo()} 是一次本地 binder 查询，
     * 不探测、不 ping、不解析任何地址。SSID 与 IP <b>一个字都不取</b>——
     * 本类<b>不 import</b> {@code WifiManager}，也就不存在「顺手多读一个字段」的可能。
     */
    @SuppressWarnings("deprecation")
    private static void network(SelfCheckReadings.Builder builder, Context base) {
        try {
            Object service = base.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (!(service instanceof ConnectivityManager)) {
                builder.networkConnected(SelfCheckReadings.UNKNOWN);
                builder.networkType(SelfCheckReadings.UNKNOWN);
                return;
            }
            NetworkInfo info = ((ConnectivityManager) service).getActiveNetworkInfo();
            if (info == null) {
                builder.networkConnected(NO);
                builder.networkType("无");
                return;
            }
            builder.networkConnected(info.isConnected() ? YES : NO);
            builder.networkType(networkTypeOf(info.getType()));
        } catch (Throwable t) {
            builder.networkConnected(SelfCheckReadings.UNKNOWN);
            builder.networkType(SelfCheckReadings.UNKNOWN);
        }
    }

    /** 接入方式的四档；不认识的写「其他」，不把系统常量名当答案。 */
    private static String networkTypeOf(int type) {
        if (type == ConnectivityManager.TYPE_WIFI) {
            return "WIFI";
        }
        if (type == ConnectivityManager.TYPE_ETHERNET) {
            return "以太网";
        }
        if (type == ConnectivityManager.TYPE_MOBILE) {
            return "移动网络";
        }
        return "其他";
    }

    // ---------------- 定位 ----------------

    /**
     * 定位三态：可用 / 未授权 / 无读数。
     *
     * <p><b>只判前置条件，不取任何坐标</b>：先看本机有没有定位服务，再看权限授没授，
     * 最后看 GPS 开关开没开。三个都过了才是「可用」。
     *
     * <p><b>为什么不真的定一次再报</b>：本类不在前台、没有 Activity 生命周期，
     * 注册一次监听就再没人注销；更要紧的是——只要监听一注册，经纬度就进了进程内存，
     * 而本包一个数字都不该带出去。所以这里回答的是「这台车能不能定位」，
     * 不是「此刻定到了哪里」。
     */
    private static String locationState(Context base) {
        try {
            Object service = base.getSystemService(Context.LOCATION_SERVICE);
            if (!(service instanceof android.location.LocationManager)) {
                return SelfCheckReadings.LOCATION_NO_READING;
            }
            android.location.LocationManager manager =
                    (android.location.LocationManager) service;
            if (!permitted(base)) {
                return SelfCheckReadings.LOCATION_DENIED;
            }
            if (manager.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
                return SelfCheckReadings.LOCATION_AVAILABLE;
            }
            return SelfCheckReadings.LOCATION_NO_READING;
        } catch (Throwable t) {
            return SelfCheckReadings.LOCATION_NO_READING;
        }
    }

    /** 定位权限授没授；查不到按「没授」处理（宁可说没授权，也不谎称可用）。 */
    private static boolean permitted(Context base) {
        try {
            return base.checkCallingOrSelfPermission(
                    "android.permission.ACCESS_FINE_LOCATION")
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 空白折成 null（构造器会写 unknown）。 */
    private static String valueOf(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
