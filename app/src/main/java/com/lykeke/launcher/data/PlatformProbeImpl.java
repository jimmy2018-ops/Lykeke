package com.lykeke.launcher.data;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;
import com.lykeke.launcher.radio.RadioProtocol;

/**
 * 平台接口探测器实现（data 层，唯一接触系统服务/反射的地方）。
 *
 * <p>按 docs/平台分档架构改造.md §2.2：所有 {@code Class.forName} / 反射 / {@code PackageManager}
 * 查询都隔离在本类，domain 层的 {@link CapabilityGate} 只拿布尔探测结果，不直接碰系统。
 *
 * <p>探测特性（架构文档 §5.2 规则 6/7）：
 * <ul>
 *   <li>幂等只读：每个探测方法都 try-catch 包好，失败返回 false，绝不崩；</li>
 *   <li>启动算一次：{@link #create(Context)} 在 Application.onCreate 算一次并缓存，
 *       之后只读缓存，不做运行时重复探测（老车机性能保护）；</li>
 *   <li>不引入厂商 SDK / 密钥：只 {@code Class.forName} + 反射调工厂方法探测接口能否真正
 *       拿到实例，不 import 厂商类，纯本地探测，不走云端鉴权、不联网。</li>
 * </ul>
 *
 * <p>探测口径依据 docs/820A仪表投屏与导航binder接口调研.md §4 / §5：
 * 仪表投屏必须 {@code Device.create(context)} 真返回非 null 才算可用；
 * 导航 binder 无法无签名绑定，语义降级为「能调起车机导航」＝导航包已安装。
 */
public final class PlatformProbeImpl implements IPlatformProbe {

    /**
     * 车型识别 / 仪表投屏适配接口的入口类。
     *
     * <p>注意包名是 {@code adaptapi.device.Device}（多一层 device 包），
     * 见 docs/820A仪表投屏与导航binder接口调研.md §4 第 1 行。
     */
    private static final String CLS_XUI_ADAPTAPI = "com.ecarx.xui.adaptapi.device.Device";

    /**
     * Android 车控框架入口类。
     *
     * <p>注意：类存在只证明 classpath 有类，不证明系统里有车服务，故
     * {@link #androidCarReady(Context)} 必须与 {@link #PKG_ANDROID_CAR} 双重探测。
     */
    private static final String CLS_ANDROID_CAR = "android.car.Car";

    /**
     * android.car 的系统车服务包名（{@code com.android.car.CarService} 所在包）。
     *
     * <p>用 PackageManager 查它，证明「系统里真有车服务」，且该检查不依赖任何
     * car 类，能绕开 {@code Class.forName} 的 classpath 假阳性
     * （见 docs/CS11 android.car 接口调研.md §4.4 第一级第 2 步）。
     */
    private static final String PKG_ANDROID_CAR = "com.android.car";

    /**
     * E03 悬浮窗开放服务的宿主包名（提供该服务的外部组件）。
     *
     * <p>注意：openservice action 字符串不是包名，
     * 拿它查 {@code getPackageInfo} 必抛 {@code NameNotFoundException}
     * （见 docs/E03 悬浮窗开放服务调研.md §4.5）。
     */
    private static final String PKG_VENDOR_A_WEBVIEW =
            VendorTargetRegistry.PKG_VENDOR_A_WEBVIEW;

    /**
     * E03 悬浮窗开放服务的广播 action（对外契约标识，收发两端必须逐字一致）。
     *
     * <p>「装了那个组件」≠「开放服务可调」，故与包名分开两重探测。
     */
    private static final String ACTION_OPEN_SERVICE =
            VendorTargetRegistry.ACTION_VENDOR_A_OPEN_SERVICE;

    /** E01 独立桌面应用的包名（功能探测目标）。 */
    private static final String PKG_E01_DESKTOP =
            VendorTargetRegistry.PKG_VENDOR_B_DESKTOP;

    /**
     * 车机导航（ECARX 导航服务）的包名。
     *
     * <p>它是包名，不是系统服务名：导航 binder 只能 bindService（需平台签名），
     * 无签名不可用，故 {@link #hasNaviBinder()} 的语义是「能调起车机导航」，
     * 用本包是否安装来判定（调研文档 §5.2）。
     */
    private static final String PKG_NAVI = "ecarx.naviservice";

    /**
     *
     * {@code private static final String PKG_RADIO = "com.ecarx.radio.service"}，
     * 与 {@code radio/RadioProtocol#PKG} 各存一份——服务端一改名，探针判「在」、
     * 绑定却发往另一个包名，症状是「来源不是灰的，但永远连不上」，极难查。
     * 现在只认 {@link RadioProtocol#PKG} 这一处定义：包名是协议的一部分，
     * 与 transaction code 属于同一份事实，该和它们放一起。
     *
     * <p>与导航不同的是收音机这个<b>服务不带任何权限校验</b>（`docs/收音机协议取证.md` §1），
     * 所以「包在」之后真的能绑、能调——绑不上只说明这一刻系统资源紧张，
     * 不影响「这条来源该不该出现在界面上」。
     */
    private static final String PKG_RADIO = RadioProtocol.PKG;

    /** 未知车型 / 平台的兜底值。 */
    private static final String UNKNOWN = "unknown";

    /**
     *
     * <p><b>它是 {@code signature|privileged} 级</b>：清单里声明了也不会自动授予。
     * 本工程有 AOSP 公开测试密钥（{@code signing/platform/}），在 ROM 用同一把钥匙构建的
     * 车机上签上就有；用厂商自有密钥构建的车机上，声明了也永远是
     * {@code PERMISSION_DENIED}——所以「查得到授予」才是判据，「清单里有」不是。
     *
     * <p>权限名以字面量写在这里而不是写进 manifest 再读回来：{@code checkCallingOrSelfPermission}
     * 收的就是这个字符串，与 manifest 里的那条是同一件事的两处表示，改一处必须改另一处；
     * 单测 {@code HostEmbedCapabilityTest} 会比对两边一致。
     */
    static final String PERM_MANAGE_ACTIVITY_STACKS =
            "android.permission.MANAGE_ACTIVITY_STACKS";

    /**
     *
     * <p>{@code signature|privileged} 级，与 {@link #PERM_MANAGE_ACTIVITY_STACKS} 同一处置：
     * 「声明」与「授予」是两件事，只有 {@link #granted} 那句查询是判据。
     */
    static final String PERM_INSTALL_PACKAGES = "android.permission.INSTALL_PACKAGES";

    /**
     *
     * <p>有它时 {@code getActiveSessions} 不必要求本应用是已启用的通知监听器。
     */
    static final String PERM_MEDIA_CONTENT_CONTROL = "android.permission.MEDIA_CONTENT_CONTROL";

    /**
     *
     * <p>{@code signature|installer|verifier} 级，签名那一半命中即可。
     */
    static final String PERM_SET_PREFERRED_APPLICATIONS =
            "android.permission.SET_PREFERRED_APPLICATIONS";

    /**
     *
     * <p>{@code signature|privileged|development|installer|role} 级。本轮只用它写
     * {@code Settings.Global.ADB_ENABLED} 一个键，别的系统设置一概不碰
     * （理由与那三条「不做」见 {@code domain/SystemSwitch} 类注释）。
     */
    static final String PERM_WRITE_SECURE_SETTINGS =
            "android.permission.WRITE_SECURE_SETTINGS";

    /**
     *
     * <p>它不是 {@code GET_TASKS}（普通权限，装上即在）：{@code GET_TASKS} 从 API 21 起
     * 只能读到调用方自己的任务，真正放行「读别人」的是系统内部这条
     * {@code REAL_GET_TASKS}（{@code signature|privileged}）。
     */
    static final String PERM_REAL_GET_TASKS = "android.permission.REAL_GET_TASKS";

    /**
     *
     * <p><b>为什么必须按版本换名字</b>：{@code REAL_GET_TASKS} 是 API 21 才启用的权限名，
     * 19~20 的框架里根本没有这一条（{@code pm list permissions} 查不到），
     * 那一档读别人任务栈靠的是 {@code MANAGE_ACTIVITY_STACKS}。
     *
     * 平台公签包明明拿到了 {@code MANAGE_ACTIVITY_STACKS}，
     * {@code hasRealGetTasksPrivilege()} 却恒为 false，
     * 于是「环境明细」把一条<b>实际可用</b>的能力报成「✗ 没有平台签名授权」。
     */
    static final String PERM_MANAGE_ACTIVITY_STACKS_LEGACY = PERM_MANAGE_ACTIVITY_STACKS;

    /** {@code REAL_GET_TASKS} 这个权限名开始生效的系统版本（API 21）。 */
    private static final int MIN_REAL_GET_TASKS_NAME = 21;

    /**
     *
     * <p><b>normal 级</b>：不需要平台签名、不需要运行时申请，装上即在。
     * 单列一条只是为了在定制 ROM 把它裁掉时能如实报「本机不放行」。
     */
    static final String PERM_KILL_BACKGROUND_PROCESSES =
            "android.permission.KILL_BACKGROUND_PROCESSES";

    static final String PERM_SET_TIME = "android.permission.SET_TIME";

    static final String PERM_SET_TIME_ZONE = "android.permission.SET_TIME_ZONE";

    /**
     *
     * <p>{@code signature|privileged|development} 级。它<b>只服务诊断页</b>：
     * 不进启动路径、不周期抓、不上传（见 {@code domain/LogDumpPolicy}）。
     */
    static final String PERM_READ_LOGS = "android.permission.READ_LOGS";

    /**
     *
     * <p><b>实测 {@code signature|role} 级</b>（API 35 模拟器 {@code dumpsys package
     * permissions} 原始读数，见 {@code docs/平台签名权限取证.md} §8）。平台签名那一半命中即可；
     * 普通签名的包声明了会被系统静默忽略，{@code checkCallingOrSelfPermission} 返回 DENIED。
     *
     * <p>它只管「能不能把副屏标记为可信」，不管「能不能建屏」——建屏是版本问题（21+）。
     */
    static final String PERM_ADD_TRUSTED_DISPLAY = "android.permission.ADD_TRUSTED_DISPLAY";

    /**
     *
     * <p><b>为什么是「类名可注入」而不是「类加载器可注入」</b>：Gradle 的测试 worker
     * 用的是它自己的类加载器，{@code Class.forName(name, true, 自定义加载器)} 会被
     * 它抢先解析成「没有这个类」——实测注入的加载器连一次 {@code loadClass} 都不会被调到。
     * 类名换掉则与加载器无关：生产传 {@link #CLS_XUI_ADAPTAPI}，单测传本包假类的类名，
     * 被验的仍然是本类生产路径里那唯一一份反射代码。
     *
     * <p>范式沿用 {@code data/EcarxKeyCaptureSource.ReflectionBridge}：厂商类名本来就是
     * 「接口签名事实」，作为参数传进来，单测就能在无厂商 jar 时走通同一条路。
     *
     * <p>默认值直接引用 {@link #CLS_XUI_ADAPTAPI}，不抄一份字面量——两处各写一遍，
     * 改类名时漏改一处就会变得「探针查 A、真调 B」。
     */
    private static volatile String vendorClass = CLS_XUI_ADAPTAPI;

    /** 单测接缝：把厂商入口类名换成给定值；传 {@code null} 等价于复位。 */
    static void setVendorClassForTest(String className) {
        vendorClass = className == null ? CLS_XUI_ADAPTAPI : className;
    }

    /** 单测收尾：归还生产类名。忘了调会让后面所有用例都看见假厂商类。 */
    static void resetForTest() {
        vendorClass = CLS_XUI_ADAPTAPI;
    }

    /** 当前生效的厂商入口类名（三处反射共用，避免「只改了一处」）。 */
    private static String vendorClass() {
        String name = vendorClass;
        return name == null ? CLS_XUI_ADAPTAPI : name;
    }

    // ---- 缓存：create() 一次算全，之后只读 ----
    private final boolean ecarxVehicleSdk;
    private final int vehicleSdkIndex;
    private final String vehicleSdkClassName;
    private final boolean ecarxXuiAdaptapi;
    private final boolean androidCar;
    private final boolean naviBinder;
    private final boolean openService;
    private final boolean radioService;
    private final boolean e01Sdk;

    private final boolean hostEmbedPrivilege;

    private final boolean silentInstallPrivilege;

    private final boolean mediaControlPrivilege;

    private final boolean defaultHomePrivilege;

    private final boolean secureSettingsPrivilege;

    private final boolean realGetTasksPrivilege;

    private final boolean killBackgroundPrivilege;

    private final boolean setTimePrivilege;

    private final boolean setTimeZonePrivilege;

    private final boolean readLogsPrivilege;

    private final boolean trustedDisplayPrivilege;

    /**
     *
     * <p>类型是 {@link KeyActionProbes} 而不是再摊几个 boolean 字段：那几个值的探测
     * 自成一套（环视包 / 语音 Intent / 投屏出口），摊平进来会让本类越过 500 行门槛。
     * 它们仍然<b>一次算全、之后只读</b>，语义没变。
     */
    private final KeyActionProbes actions;

    private final String vehicleType;
    private final PlatformType platformType;

    private PlatformProbeImpl(boolean ecarxVehicleSdk,
                              int vehicleSdkIndex,
                              String vehicleSdkClassName,
                              boolean ecarxXuiAdaptapi,
                              boolean androidCar,
                              boolean naviBinder,
                              boolean openService,
                              boolean radioService,
                              boolean e01Sdk,
                              boolean hostEmbedPrivilege,
                              boolean silentInstallPrivilege,
                              boolean mediaControlPrivilege,
                              boolean defaultHomePrivilege,
                              boolean secureSettingsPrivilege,
                              boolean realGetTasksPrivilege,
                              boolean killBackgroundPrivilege,
                              boolean setTimePrivilege,
                              boolean setTimeZonePrivilege,
                              boolean readLogsPrivilege,
                              boolean trustedDisplayPrivilege,
                              KeyActionProbes actions,
                              String vehicleType,
                              PlatformType platformType) {
        this.ecarxVehicleSdk = ecarxVehicleSdk;
        this.vehicleSdkIndex = vehicleSdkIndex;
        this.vehicleSdkClassName = vehicleSdkClassName;
        this.ecarxXuiAdaptapi = ecarxXuiAdaptapi;
        this.androidCar = androidCar;
        this.naviBinder = naviBinder;
        this.openService = openService;
        this.radioService = radioService;
        this.e01Sdk = e01Sdk;
        this.hostEmbedPrivilege = hostEmbedPrivilege;
        this.silentInstallPrivilege = silentInstallPrivilege;
        this.mediaControlPrivilege = mediaControlPrivilege;
        this.defaultHomePrivilege = defaultHomePrivilege;
        this.secureSettingsPrivilege = secureSettingsPrivilege;
        this.realGetTasksPrivilege = realGetTasksPrivilege;
        this.killBackgroundPrivilege = killBackgroundPrivilege;
        this.setTimePrivilege = setTimePrivilege;
        this.setTimeZonePrivilege = setTimeZonePrivilege;
        this.readLogsPrivilege = readLogsPrivilege;
        this.trustedDisplayPrivilege = trustedDisplayPrivilege;
        this.actions = actions != null ? actions : KeyActionProbes.unsupported();
        this.vehicleType = vehicleType;
        this.platformType = platformType;
    }

    /**
     * 静态工厂：在 Application.onCreate 算一次并缓存所有探测结果。
     *
     * <p>探测全本地（{@code Class.forName} / 反射 / {@code PackageManager}），
     * 无网络、无扫盘、无蓝牙，符合极简启动红线。
     *
     * @param context 用于 PackageManager 查询开放服务与导航包，以及反射调
     *                {@code Device.create(context)}；不持有、不启动任何服务
     */
    public static PlatformProbeImpl create(Context context) {
        // 一次拿到「实例 + 序号 + 类名」三件套：分三次去问就会出现「可用为真、序号却是 -1」
        // 这种自相矛盾的诊断结果，也正是「显示第 2 个、实际用第 1 个」的温床。
        VendorApiResolver.Hit vehicleHit = VendorApiResolver.hitOf(context);
        boolean vehicle = vehicleHit.instance != null;
        boolean xui = xuiAdaptapiReady(context);
        boolean androidCar = androidCarReady(context);
        boolean navi = packageInstalled(context, PKG_NAVI);
        boolean open = openServiceReady(context);
        boolean radio = packageInstalled(context, PKG_RADIO);
        boolean e01Sdk = packageInstalled(context, PKG_E01_DESKTOP);
        String vehicleType = probeVehicleType(xui, context);
        PlatformType platform = inferPlatform(vehicle, open, androidCar, e01Sdk);
        return new PlatformProbeImpl(vehicle, vehicleHit.index, vehicleHit.className,
                xui, androidCar, navi, open, radio, e01Sdk,
                granted(context, PERM_MANAGE_ACTIVITY_STACKS),
                granted(context, PERM_INSTALL_PACKAGES),
                granted(context, PERM_MEDIA_CONTENT_CONTROL),
                granted(context, PERM_SET_PREFERRED_APPLICATIONS),
                granted(context, PERM_WRITE_SECURE_SETTINGS),
                grantedReadTasks(context),
                granted(context, PERM_KILL_BACKGROUND_PROCESSES),
                granted(context, PERM_SET_TIME),
                granted(context, PERM_SET_TIME_ZONE),
                granted(context, PERM_READ_LOGS),
                granted(context, PERM_ADD_TRUSTED_DISPLAY),
                KeyActionProbes.create(context), vehicleType, platform);
    }

    /**
     * 没有上下文时的空探测：四个方控动作一律判不可用，厂商能力同样全 false。
     *
     * <p>给「探测结果尚未注入」的兜底路径用（单测、或首次装配中途）。宁可置灰也不误放行。
     */
    public static PlatformProbeImpl unsupported() {
        return new PlatformProbeImpl(false, IPlatformProbe.VEHICLE_SDK_NONE, null,
                false, false, false, false, false, false, false,
                false, false, false, false, false,
                false, false, false, false, false,
                KeyActionProbes.unsupported(), UNKNOWN, PlatformType.UNKNOWN);
    }

    // ---- IPlatformProbe：全部只读缓存 ----

    @Override
    public boolean hasEcarxVehicleSdk() {
        return ecarxVehicleSdk;
    }

    @Override
    public int vehicleSdkCandidateIndex() {
        return vehicleSdkIndex;
    }

    @Override
    public String vehicleSdkCandidateClassName() {
        return vehicleSdkClassName;
    }

    @Override
    public boolean hasEcarxXuiAdaptapi() {
        return ecarxXuiAdaptapi;
    }

    @Override
    public boolean hasAndroidCar() {
        return androidCar;
    }

    @Override
    public boolean hasNaviBinder() {
        return naviBinder;
    }

    @Override
    public boolean hasOpenService() {
        return openService;
    }

    @Override
    public boolean hasRadioService() {
        return radioService;
    }

    @Override
    public boolean hasHostEmbedPrivilege() {
        return hostEmbedPrivilege;
    }

    @Override
    public boolean hasSilentInstallPrivilege() {
        return silentInstallPrivilege;
    }

    @Override
    public boolean hasMediaControlPrivilege() {
        return mediaControlPrivilege;
    }

    @Override
    public boolean hasDefaultHomePrivilege() {
        return defaultHomePrivilege;
    }

    @Override
    public boolean hasSecureSettingsPrivilege() {
        return secureSettingsPrivilege;
    }

    @Override
    public boolean hasRealGetTasksPrivilege() {
        return realGetTasksPrivilege;
    }

    @Override
    public boolean hasKillBackgroundPrivilege() {
        return killBackgroundPrivilege;
    }

    @Override
    public boolean hasSetTimePrivilege() {
        return setTimePrivilege;
    }

    @Override
    public boolean hasSetTimeZonePrivilege() {
        return setTimeZonePrivilege;
    }

    @Override
    public boolean hasReadLogsPrivilege() {
        return readLogsPrivilege;
    }

    @Override
    public boolean hasTrustedDisplayPrivilege() {
        return trustedDisplayPrivilege;
    }


    @Override
    public boolean canToggle360Camera() {
        return actions.canToggle360Camera();
    }

    @Override
    public boolean canVoiceCommand() {
        return actions.canVoiceCommand();
    }

    /**
     * 驾驶模式恒可用——这是本轮纠正的那条错误结论。
     *
     * <p>{@code drive/DriveModeController.enable()/disable()} 只做两件事：改本机一个 boolean、
     * 经 {@link com.lykeke.launcher.storage.StorageRepository} 同步写一次盘，再通知监听者。
     * 全程不调任何厂商 SDK、不发车辆总线指令，因此唯一的前置条件是「能拿到应用私有存储」。
     *
     * 是本轮被用户指出并纠正的错误结论。现在由 {@link KeyActionProbes} 如实探测。
     */
    @Override
    public boolean canDriveMode() {
        return actions.canDriveMode();
    }

    @Override
    public int naviCastOutlet() {
        return actions.naviCastOutlet();
    }

    @Override
    public String vehicleType() {
        return vehicleType;
    }

    @Override
    public PlatformType platformType() {
        return platformType;
    }

    // ---- 内部探测（每个都 try-catch，失败返回 false / unknown）----

    /**
     * 双重探测 android.car 车控框架（docs/CS11 android.car 接口调研.md §4.4 第一级）：
     * 第一重 {@code Class.forName("android.car.Car")} 类存在（短路，不给非车机加开销）；
     * 第二重 PackageManager 查 {@code com.android.car} 包在不在（系统里真有车服务）。
     * 两重都过才算 true。
     *
     * <p>为什么要第二重：{@code Class.forName} 只证明当前进程 classpath 有类，
     * 证明不了系统有车服务——误打包 car 库、或厂商只移植类没移植服务时都会假阳性。
     * 第二重不依赖任何 car 类，类缺失也能查，且同步、无 binder 交互，可放启动期。
     *
     * <p>更严的第二级（{@code createCar()} → {@code connect()} → {@code isConnected()}
     * → 一次读调用）涉及异步连接，属 UI 层惰性触发，不在本类启动探测范围内。
     */
    private static boolean androidCarReady(Context context) {
        if (!classExists(CLS_ANDROID_CAR)) {
            return false;
        }
        return packageInstalled(context, PKG_ANDROID_CAR);
    }

    /**
     * 双重探测 E03 悬浮窗开放服务（docs/E03 悬浮窗开放服务调研.md §4.5）：
     * 第一重 PackageManager 查宿主组件是否安装（短路，没装的车机不给后续查询开销）；
     * 第二重 {@code queryBroadcastReceivers} 查开放服务 action 在宿主包内有无接收者
     * （真能调得动，而不是只装了组件）。
     * 两重都过才算 true —— 「装了组件」≠「开放服务可调」。
     *
     * <p>第二重必须 {@code setPackage(PKG_VENDOR_A_WEBVIEW)}：宿主 {@code targetSdk=31}，
     * 裸发隐式广播会被 API 26+ 隐式广播限制挡掉，指定包名后该查询不再是隐式广播。
     *
     * <p>{@code queryBroadcastReceivers} 是 API 1+ 公开 API，无需反射；
     * 本类只做启动期一次查询，不发广播、不拉起任何进程。
     */
    private static boolean openServiceReady(Context context) {
        if (!packageInstalled(context, PKG_VENDOR_A_WEBVIEW)) {
            return false;
        }
        return hasReceiver(context, ACTION_OPEN_SERVICE, PKG_VENDOR_A_WEBVIEW);
    }

    /**
     * 查询指定 action（限定包名）是否有广播接收者。
     *
     * <p>调用方需自行保证 {@code packageName} 是真实包名：{@code setPackage} 传非包名
     * 不会抛异常，但会查不到接收者返回空列表。异常一律吞掉返回 false。
     */
    private static boolean hasReceiver(Context context, String action, String packageName) {
        if (context == null) {
            return false;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            Intent intent = new Intent(action).setPackage(packageName);
            return !pm.queryBroadcastReceivers(intent, 0).isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 探测指定类是否可加载；失败（含经典 / NoClassDefFoundError）返回 false。 */
    private static boolean classExists(String className) {
        try {
            Class.forName(className);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 双重探测仪表投屏 / 车型识别适配接口（调研文档 §5.1 实现顺序第 2 条）：
     * 第一重 Class.forName 入口类存在（短路，不给非 820A 车机加开销）；
     * 第二重反射 Device.create(context) 返回非 null（真正能否拿到实例）。
     * 两重都过才算 true —— 该类不在 APK 内，且无平台签名时 create() 很可能返回 null
     * 或抛 SecurityException，所以「类存在」不等于「能用」。
     */
    private static boolean xuiAdaptapiReady(Context context) {
        if (!classExists(vendorClass())) {
            return false;
        }
        return createXuiDevice(context) != null;
    }

    /**
     * 反射 {@code Device.create(context)} 拿适配接口实例。类缺失、无签名返回 null、
     * 抛 SecurityException 等情况一律返回 null，绝不抛；{@code context} 为空直接返回 null。
     */
    private static Object createXuiDevice(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return Class.forName(vendorClass())
                    .getMethod("create", Context.class).invoke(null, context);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     *
     * <p><b>用 {@code checkCallingOrSelfPermission} 而不是查 manifest</b>：
     * {@code signature|privileged} 级权限「声明」与「授予」是两件事，普通签名的包
     * 把名字写进清单后系统静默忽略，只有这一句查询能如实得到
     * {@code PERMISSION_DENIED}。{@code context} 为空时按「没授予」处理。
     *
     * <p>不抛异常：部分固件对未知权限名抛 {@code IllegalArgumentException}，一律算未授予。
     *
     * @param context    任意 Context；null 时返回 false
     * @param permission 完整权限名
     * @return true 仅当系统明确说这条权限已授予
     */
    private static boolean granted(Context context, String permission) {
        if (context == null) {
            return false;
        }
        try {
            return context.checkCallingOrSelfPermission(permission)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     *
     * <p>API 21+ 叫 {@code REAL_GET_TASKS}，19~20 叫 {@code MANAGE_ACTIVITY_STACKS}——
     * 同一件事的两个名字，旧版本的系统里新名字那条权限根本不存在，
     * 只查新名字会把「有特权」的 19 车机报成「没有平台签名授权」。
     *
     * <p>只做这一次版本分支：本方法就是这条权限名的唯一真相，
     * 调用方（{@link #create}）不需要知道版本。
     */
    private static boolean grantedReadTasks(Context context) {
        String name = android.os.Build.VERSION.SDK_INT >= MIN_REAL_GET_TASKS_NAME
                ? PERM_REAL_GET_TASKS
                : PERM_MANAGE_ACTIVITY_STACKS_LEGACY;
        return granted(context, name);
    }

    /** 用 PackageManager 查目标包是否已安装/可用。 */    private static boolean packageInstalled(Context context, String packageName) {
        if (context == null) {
            return false;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            pm.getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 反射 {@code Device.create(context)} 拿实例后调实例方法 {@code getVehicleType()}
     * 取车型字符串。
     *
     * <p>{@code getVehicleType()} 是实例方法（调研文档 §4 第 3 行），
     * 早先 {@code invoke(null)} 静态调用必失败，故 vehicleType 恒 "unknown"。
     * 只在探测到适配接口可用时才尝试，失败一律返回 "unknown"。
     */
    private static String probeVehicleType(boolean xuiAvailable, Context context) {
        if (!xuiAvailable) {
            return UNKNOWN;
        }
        Object device = createXuiDevice(context);
        if (device == null) {
            return UNKNOWN;
        }
        try {
            // 用 SDK 声明的 Device 类取方法，而不是 device.getClass()：
            // 后者可能返回非 public 的实现类，getMethod 后 invoke 会抛 IllegalAccessException。
            Object value = Class.forName(vendorClass())
                    .getMethod("getVehicleType").invoke(device);
            return value == null ? UNKNOWN : String.valueOf(value);
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }

    /**
     * 根据探测结果推断平台类型（仅日志/用户提示用，不参与能力判定）。
     * 判定逻辑只看接口探测结果，不看平台名。
     */
    private static PlatformType inferPlatform(boolean vehicleSdk,
                                              boolean openService,
                                              boolean androidCar,
                                              boolean e01Sdk) {
        if (vehicleSdk) {
            return PlatformType.A820A;
        }
        if (openService) {
            return PlatformType.E03;
        }
        if (androidCar) {
            return PlatformType.CS11;
        }
        if (e01Sdk) {
            return PlatformType.E01;
        }
        return PlatformType.UNKNOWN;
    }
}