package com.lykeke.launcher.domain;

import android.os.Build;

/**
 * 多平台能力门唯一实现（domain 层单例）。
 *
 * <p>启动时读一次 {@link Build#VERSION#SDK_INT} 缓存为 final 字段，之后所有判定都只是
 * 拿这个 int 和阈值常量比大小——不碰系统服务、不落盘、不读配置，因此启动零开销、
 * 可单测、可预测。
 *
 * <p>为什么必须能被单测：CS11 安卓车机是 API 19，是本项目不可上抬的硬件下限，
 * 而 API 26 的能力在 API 19 上必须走「界面保留、控件置灰」的分支。
 * 没有 {@link #forTest(int)} 就永远无法在开发机上验证 19 / 21 / 23 / 26 这几条边界。
 */
public final class CapabilityGate implements ICapabilityGate {

    /** 基础功能（桌面、本机设置等）能跑起来的最低系统版本，即本工程支持的硬件下限。 */
    private static final int MIN_BASE = 19;

    /** 蓝牙现代扫描（BluetoothLeScanner）所需的最低系统版本。 */
    private static final int MIN_BLE_SCAN_MODERN = 21;

    /** 运行时权限（requestPermissions）所需的最低系统版本。 */
    private static final int MIN_RUNTIME_PERM = 23;

    /** 自适应图标所需的最低系统版本。 */
    private static final int MIN_API_26 = 26;

    /** 跨应用共享文件必须用 content:// URI（FileProvider）的最低系统版本。 */
    private static final int MIN_FILE_PROVIDER = 24;

    /**
     * 音频焦点新版接口（{@code AudioFocusRequest.Builder}）所需的最低系统版本。
     *
     * <p>API 19 ~ 25 只有旧版 {@code requestAudioFocus(listener, streamType, durationHint)}，
     * API 26 起多出 {@code AudioFocusRequest} 这一套。两条路都要能走，判定只在本类做一次。
     */
    private static final int MIN_AUDIO_FOCUS_MODERN = 26;

    /** 前台服务 / 画中画所需的最低系统版本。 */
    private static final int MIN_API_26_PIP = 26;

    /** 反射开关热点（setWifiApEnabled）可用的系统版本区间：API 19 ~ API 25。 */
    private static final int MIN_HOTSPOT_TETHER = 19;

    /** 反射开关热点（setWifiApEnabled）可用的系统版本上限（不含）。 */
    private static final int MAX_HOTSPOT_TETHER_EXCLUSIVE = 26;

    /** RenderScript 模糊所需的最低系统版本。 */
    private static final int MIN_BLUR_SCRIPT = 17;

    /** 系统媒体会话（MediaSessionManager）所需的最低系统版本。 */
    private static final int MIN_MEDIA_SESSION = 21;

    /** 老式前台任务查询（{@code ActivityManager.getRunningTasks}）可用的起点。 */
    private static final int MIN_RECENT_TASKS_LEGACY = 19;

    /**
     * 老式前台任务查询可用的<b>上限（不含）</b>。
     *
     * <p>{@code targetSdk} 从 21 起，{@code getRunningTasks} 对第三方只返回调用方自己的任务，
     * 再往上调已经读不到别人了。这是「高版本反而不可用」的第二条能力
     * （第一条是 {@link #FEATURE_HOTSPOT_TETHER}），判定必须写成区间。
     */
    private static final int MAX_RECENT_TASKS_LEGACY_EXCLUSIVE = 21;

    /**
     * 使用统计（{@code UsageStatsManager.queryEvents}）可用的最低系统版本。
     *
     * <p>类从 21 起存在，但 21 上查询拿不到可信事件流，故门槛定在 22；
     * 21 因此是两种手段之间的空档，探测器在那档返回「不可知」。
     */
    private static final int MIN_RECENT_TASKS_MODERN = 22;

    /**
     * 建虚拟屏（{@code DisplayManager#createVirtualDisplay}）可用的最低系统版本。
     *
     * <p><b>为什么是 21 而不是 19</b>：{@code VirtualDisplay} 类虽 {@code since="19"}，
     * 但 {@code resize(int,int,int)} 与 {@code VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR} 都是 21 才有
     * （{@code setSurface} 是 20）。19~20 上建出来的屏既改不了尺寸也拿不到回调，
     * 接不进视图树——判不可用比判可用诚实。
     */
    private static final int MIN_VIRTUAL_DISPLAY = 21;

    /**
     *
     * <p>口径见 {@link ICapabilityGate#FEATURE_NAV_BAR_REPLACE}：{@code performGlobalAction}
     * 自 API 16 就有，23 是派单给这一档整体（含运行时授权引导）定的保守下界；
     * 「息屏」用到的 {@code GLOBAL_ACTION_LOCK_SCREEN} 是 28 才有，那一档由平台实现
     * 到时如实返回不可用，不在这里再切一刀（一个号只回答一个问题）。
     */
    private static final int MIN_NAV_BAR_REPLACE = 23;

    /**
     *
     * <p><b>为什么是 19 而不是更高</b>：{@code Canvas.drawBitmapMesh} 是 API 1 的方法，
     * 硬件加速画布也支持；三档（19 / 22 / 28）能力上<b>没有差别</b>，
     * 只差网格密度预算（那由 {@code ui/GlassRefraction.gridFor} 按档调）。
     *
     * <p><b>它不是「性能保证」</b>：够不够快由 {@code ui/GlassRefractionStats} 运行时实测、
     * 连续超预算就自动退回渐变模拟。能力门只回答「这条路在本机存不存在」。
     */
    private static final int MIN_GLASS_REFRACTION = 19;

    /**
     *
     * <p><b>为什么是 21</b>：{@code policy_control} 这个键与 {@code ImmersiveModeConfirmation}
     * 都是 Android 5.0（API 21）才进 AOSP 的。API 19 的 WindowManagerService 里
     * <b>根本没有这套机制</b>——写了没人读（实测依据见
     * {@link ICapabilityGate#FEATURE_IMMERSIVE_POLICY} 与
     * 22 / 28 实拍状态栏真的消失，故门槛落在 21。
     */
    private static final int MIN_IMMERSIVE_POLICY = 21;

    /**
     * 永远不可能达到的系统版本，用作「该能力不受支持」的版本门槛。
     * {@link Integer#MAX_VALUE} 在可预见的时间内都不会被真实车机达到。
     */
    private static final int IMPOSSIBLE = Integer.MAX_VALUE;

    /** 本车机系统版本较低时的人话提示。 */
    private static final String TOAST_UNSUPPORTED = "本车机系统版本不支持该功能";

    /** 未知能力值的兜底文案。 */
    private static final String REASON_GENERIC = "本车机系统版本较低，该功能不可用";

    /** 能力具备时给那一档能力的通用正向说明（不可用与可用不能共用一句话）。 */
    private static final String REASON_AVAILABLE = "本车机支持该功能";

    private static final String REASON_BASE = "该功能在本车机上可用";
    private static final String REASON_BLE_SCAN_MODERN = "本车机系统版本较低，新式蓝牙扫描不可用";
    private static final String REASON_RUNTIME_PERM = "本车机系统版本较低，无法在使用时申请权限";
    private static final String REASON_NOTIF_CHANNEL = "本车机系统版本较低，通知分组不可用";
    private static final String REASON_APP_WIDGET = "本车机系统版本较低，小窗承载应用不可用";
    private static final String REASON_ADAPTIVE_ICON = "本车机系统版本较低，自适应图标不可用";
    private static final String REASON_HUD_BLE = "本车机系统版本较低，HUD 蓝牙推送不可用";
    private static final String REASON_FOREGROUND_SERVICE = "本车机系统版本较低，前台服务保活不可用";
    private static final String REASON_PICTURE_IN_PICTURE = "本车机系统版本较低，画中画不可用";
    private static final String REASON_HOTSPOT_TETHER =
            "本车机系统不支持定时开关热点，请在系统设置里手动操作";
    private static final String REASON_INSTALL_PACKAGES_PERM =
            "更新前需要先允许本应用安装新版本，请在系统设置里放行";
    private static final String REASON_FILE_PROVIDER =
            "本车机系统版本较低，安装包改用本机文件路径交给安装器";
    private static final String REASON_BLUR_SCRIPT =
            "本车机系统版本不支持毛玻璃效果";
    private static final String REASON_MEDIA_SESSION =
            "本车机系统版本较低，读不到播放器的实时进度，进度条按占位显示";
    private static final String REASON_RECENT_TASKS_LEGACY =
            "本车机系统版本不支持按包名识别前台应用，相关功能保持停用";
    private static final String REASON_RECENT_TASKS_MODERN =
            "本车机系统版本较低，暂时识别不出前台是哪个应用";

    /**
     *
     * <p>不走 {@code reasonForAvailable} 的通用句：用户在「能不能把别的应用放进卡片」这件事上
     * 最需要知道的不是「支持 / 不支持」，而是<b>这台车机到底卡在哪一步</b>——
     * 安卓 4.4（19~20）连虚拟屏都建不了，安卓 5~7（21~25）建得出屏却装不进别的应用
     * （{@code setLaunchDisplayId} 是 26 才有的），安卓 8 起才两样齐。
     * 三句话分开写，界面才能如实说出来；写成一句「版本较低」等于把差别抹掉。
     */
    private static final String REASON_VIRTUAL_DISPLAY_NO =
            "本车机系统版本较低，建不出虚拟屏，内嵌别的应用不可用";
    private static final String REASON_VIRTUAL_DISPLAY_YES = "本车机支持虚拟屏";

    /**
     *
     * <p>不走 {@code reasonForAvailable}：这一档用户最需要知道的不是「支持 / 不支持」，
     * 而是<b>两件事分开了</b>——「接管系统导航栏窗口」本工程做不到（要系统签名），
     * 「返回 / 回桌面 / 最近任务 / 息屏」这四个动作能通过无障碍授权做到。
     * 写成一句「本车机支持该功能」会让用户以为连系统栏都被接管了。
     */
    private static final String REASON_NAV_BAR_NO =
            "本车机系统版本较低，导航栏动作走不了无障碍全局动作；底栏仍是本工程自绘的，不影响使用";
    private static final String REASON_NAV_BAR_YES =
            "本车机支持无障碍全局动作；接管系统导航栏窗口需要系统签名，本机不可用";

    /**
     *
     * <p>不走 {@code reasonForPlatform}：那一段的文案表是按车型档收窄的平台能力排的，
     * 收音机不在其中。也不走 {@code reasonForAvailable}：那句是「本车机支持该功能」，
     * 而用户在这一档最需要知道的是<b>为什么这一整条来源是灰的</b>——
     * 「本车机没有预装收音机服务」比「不可用」具体得多。
     */
    private static final String REASON_RADIO_NO = "本车机没有预装收音机服务，该来源不可用";
    private static final String REASON_RADIO_YES = "本车机有收音机服务，可作为播放来源";

    /**
     *
     * <p><b>为什么不能写成「不支持 / 支持」</b>：这一档用户唯一能行动的是「换个签名重打包」，
     * 那件事对他意味着「本应用没有系统信任的身份」。写清这一点比写「该功能不可用」有用得多：
     * 前者告诉他缺什么、去哪补；后者只告诉他结果，他无从下手。
     *
     * <p>可用那句也要带上边界：拿到特权只证明「能把界面摆上去」，<b>不代表能点</b>
     * （触摸还要 {@code INJECT_EVENTS}）。这一句与 {@code PrivilegedEmbedder} 的
     * 实际能力边界一致。
     */
    private static final String REASON_HOST_EMBED_NO =
            "平台签名缺失：不能把第三方应用嵌进桌面，点开会整屏打开";
    private static final String REASON_HOST_EMBED_YES =
            "本应用已具备平台签名授权，可把第三方应用嵌进桌面（触摸注入另需额外授权）";

    /**
     *
     * <p><b>为什么每一条都要单独写，不能共用一句「不支持」</b>：这三件事在用户那里
     * 落在完全不同的地方——静默安装省的是「点一次确认」，媒体直读省的是「去设置里开通知使用权」，
     * 默认桌面省的是「开机进哪个桌面」。三句话说岔了，用户就不知道该不该折腾平台签名。
     *
     * <p><b>反面那句也要说清「不折腾会怎样」</b>：三条降级路径都是现成的、可用的
     * （系统安装器 / 通知监听器 / 引导页），不是「没有就没了」。只写「不可用」会让人
     * 以为功能坏了。
     */
    private static final String REASON_SILENT_INSTALL_NO =
            "平台签名缺失：安装时会弹出系统安装器，需手动确认";
    private static final String REASON_SILENT_INSTALL_YES =
            "本应用已具备平台签名授权，更新包可直接静默安装";

    private static final String REASON_MEDIA_CONTROL_NO =
            "平台签名缺失：读播放会话需先打开通知使用权";
    private static final String REASON_MEDIA_CONTROL_YES =
            "本应用已具备平台签名授权，不必打开通知使用权也能读播放会话";

    private static final String REASON_DEFAULT_HOME_NO =
            "平台签名缺失：设默认桌面需在系统设置里手动选";
    private static final String REASON_DEFAULT_HOME_YES =
            "本应用已具备平台签名授权，可在本页直接把自己设成默认桌面";

    /**
     *
     * <p><b>反面那句必须点明「退到哪」</b>：两条的降级都是现成的、可用的——
     * 系统开关退到「打开系统页面自己改」，前台识别退到「按老口径一律显示」。
     * 只写「不可用」会让用户以为连页面也打不开了。
     */
    private static final String REASON_SECURE_SETTINGS_NO =
            "平台签名缺失：改不了系统开关，点开只能跳到系统页面自己改";
    private static final String REASON_SECURE_SETTINGS_YES =
            "本应用已具备平台签名授权，可在这里直接改 ADB 开关并回读确认";

    private static final String REASON_REAL_GET_TASKS_NO =
            "平台签名缺失：认不出前台应用，球与 Dock 按老口径";
    private static final String REASON_REAL_GET_TASKS_YES =
            "本应用已具备平台签名授权，能认出此刻前台是哪个应用";

    /**
     *
     * <p><b>反面那句必须点明「退到哪」</b>（与前几轮同一口径）：三条的降级都是现成的——
     * 杀后台退到「只能在系统设置里停应用」，对时退到「只能看当前时间 + 跳系统页面」，
     * 读日志退到「只读本应用自己的落盘日志」。只写「不可用」会让人以为整页坏了。
     *
     * <p><b>为什么杀后台也要写反面</b>：它虽然是 normal 级权限、几乎恒为 true，
     * 但被 ROM 裁掉时用户看到的必须是「这台车不放行」，而不是一个按下去没反应的按钮。
     */
    private static final String REASON_KILL_BACKGROUND_NO =
            "本车机不放行释放内存，要清后台请在系统设置里手动停应用";
    private static final String REASON_KILL_BACKGROUND_YES =
            "本车机支持释放内存；会先列出要清的应用，由你确认后才会执行";

    private static final String REASON_CLOCK_TIME_NO =
            "改不了系统时间，只能跳到系统设置里手动改";
    private static final String REASON_CLOCK_TIME_YES =
            "本应用已具备平台签名授权，可在这里直接对时并回读确认";

    private static final String REASON_CLOCK_ZONE_NO =
            "改不了时区，只能跳到系统设置里手动改";
    private static final String REASON_CLOCK_ZONE_YES =
            "本应用已具备平台签名授权，可在这里直接改时区并回读确认";

    private static final String REASON_READ_LOGS_NO =
            "诊断页只读本应用自己的日志";
    private static final String REASON_READ_LOGS_YES =
            "本应用已具备平台签名授权，诊断页可读系统日志快照";

    /**
     *
     * <p><b>为什么反面那句不是「版本较低」</b>：这条路在 API 19 上就通，
     * 真正会让它关掉的只有<b>运行时测出这台机器扛不住</b>（连续超帧预算）。
     * 写成「版本较低」是假话，用户按那句话去升级系统也升不出性能来。
     */
    private static final String REASON_GLASS_REFRACTION_NO =
            "本机跑不动实时折射，玻璃改回渐变表现";
    private static final String REASON_GLASS_REFRACTION_YES =
            "本机支持实时折射玻璃";

    /**
     *
     * <p><b>反面那句为什么不是「版本较低」</b>：这套机制在 API 19 上是<b>平台级没有</b>，
     * 不是「版本低到跑不动」。写成「版本较低」会让用户以为升级系统就能用，
     * 而 4.4 的车机升不到 5.0；如实说「本机系统版本没有这个机制」才不骗人。
     * 可用那句点明它管的是哪两条设置，避免用户以为只藏状态栏。
     */
    private static final String REASON_IMMERSIVE_POLICY_NO =
            "本机系统版本没有这个机制";
    private static final String REASON_IMMERSIVE_POLICY_YES =
            "本机支持按系统策略隐藏状态栏与底栏";

    /**
     *
     * <p>两句都要点明<b>不是「建不了虚拟屏」</b>：建屏那条路看版本（105），
     * 与这条权限无关。没拿到时普通虚拟屏照建，差的只是「可信」那一位——
     * 副屏上不显示系统装饰、不接收不带用户触摸的输入。
     */
    private static final String REASON_TRUSTED_DISPLAY_NO =
            "副屏只能显示本应用内容，不接管系统装饰";
    private static final String REASON_TRUSTED_DISPLAY_YES =
            "本应用已具备平台签名授权，副屏可被系统当作可信显示";

    /**
     *
     * <p>与收音机那两句同理，不走 {@code reasonForAvailable} 的通用句：这一档用户能感知到的
     * 差别是「导航播报时音乐怎么让路」——旧版接口没有 {@code AudioFocusRequest} 那么细的
     * 参数（延迟获取、静音条件），但三态处置<b>两档完全一样</b>，所以旧档也要说清
     * 「焦点照样申请，只是接口形态不同」，不能写成「不支持该功能」。
     */
    private static final String REASON_AUDIO_FOCUS_LEGACY =
            "本车机系统版本较低，音频焦点走旧版接口，导航让路行为不受影响";
    private static final String REASON_AUDIO_FOCUS_MODERN = "本车机音频焦点走新版接口";

    // ---- 平台特有能力的文案（5 条，见 docs/平台分档架构改造.md §4.2）----

    private static final int[] PLATFORM_IDS = {
            FEATURE_CAR_CONTROL, FEATURE_DASHBOARD_CAST, FEATURE_NAVI_BINDER,
            FEATURE_OPEN_SERVICE, FEATURE_ANDROID_CAR
    };

    /** 与 {@link #PLATFORM_IDS} 逐行对应的「不可用」文案。 */
    private static final String[] PLATFORM_NO_REASONS = {
            "本车机不支持车控（空调/胎压/挡位）",
            "本车机不支持仪表投屏",
            "本车机不支持直接调导航服务",
            "本车机不支持悬浮窗开放服务",
            "本车机不支持 android.car 车控框架"
    };

    /** 与 {@link #PLATFORM_IDS} 逐行对应的「可用」文案。 */
    private static final String[] PLATFORM_YES_REASONS = {
            "本车机支持车控（空调/胎压/挡位）",
            "本车机支持仪表投屏",
            "本车机支持直接调导航服务",
            "本车机支持悬浮窗开放服务",
            "本车机支持 android.car 车控框架"
    };

    /**
     * 「能力 → 版本门槛 / 缺失文案」登记表，三行一一对应。
     *
     * <p>写成表而不是 switch，是因为 switch 每加一个能力就多一个 case，
     * 圈复杂度会随功能增长越过门槛（本文件已经撞到过 11）。新增能力在
     * 这里加一行即可，同时把「能力到底有几个」摆成一处看得见的台账。
     * 三行错位是唯一的风险，由 {@code CapabilityGateTest} 断言「每个已登记能力
     * 的缺失文案都不一样」来兑底。
     */
    private static final int[] CAPABILITY_IDS = {
            FEATURE_BASE, FEATURE_BLE_SCAN_MODERN, FEATURE_RUNTIME_PERM,
            FEATURE_NOTIF_CHANNEL, FEATURE_APP_WIDGET, FEATURE_ADAPTIVE_ICON,
            FEATURE_HUD_BLE, FEATURE_FOREGROUND_SERVICE, FEATURE_PICTURE_IN_PICTURE,
            FEATURE_INSTALL_PACKAGES_PERM, FEATURE_FILE_PROVIDER, FEATURE_HOTSPOT_TETHER,
            FEATURE_BLUR_SCRIPT, FEATURE_MEDIA_SESSION, FEATURE_RECENT_TASKS_LEGACY,
            FEATURE_RECENT_TASKS_MODERN
    };

    /** 与 {@link #CAPABILITY_IDS} 逐行对应的最低系统版本。 */
    private static final int[] CAPABILITY_MIN_SDK = {
            MIN_HOTSPOT_TETHER, MIN_BLE_SCAN_MODERN, MIN_RUNTIME_PERM,
            MIN_API_26, MIN_API_26, MIN_API_26,
            MIN_BLE_SCAN_MODERN, MIN_API_26_PIP, MIN_API_26_PIP,
            MIN_API_26, MIN_FILE_PROVIDER, MIN_HOTSPOT_TETHER,
            MIN_BLUR_SCRIPT, MIN_MEDIA_SESSION, MIN_RECENT_TASKS_LEGACY, MIN_RECENT_TASKS_MODERN
    };

    /** 与 {@link #CAPABILITY_IDS} 逐行对应的缺失文案。 */
    private static final String[] CAPABILITY_REASONS = {
            REASON_BASE, REASON_BLE_SCAN_MODERN, REASON_RUNTIME_PERM,
            REASON_NOTIF_CHANNEL, REASON_APP_WIDGET, REASON_ADAPTIVE_ICON,
            REASON_HUD_BLE, REASON_FOREGROUND_SERVICE, REASON_PICTURE_IN_PICTURE,
            REASON_INSTALL_PACKAGES_PERM, REASON_FILE_PROVIDER, REASON_HOTSPOT_TETHER,
            REASON_BLUR_SCRIPT, REASON_MEDIA_SESSION, REASON_RECENT_TASKS_LEGACY,
            REASON_RECENT_TASKS_MODERN
    };

    private static volatile CapabilityGate instance;

    private final int sdkInt;

    /**
     * 平台探测结果（Application.onCreate 里由 data 层 PlatformProbeImpl 的 create 算好注入）。
     *
     * <p>可为 null：未注入时平台能力（FEATURE_CAR_CONTROL 等）一律判定 false，
     * 宁可置灰也不误放行（架构文档 §4.1 注）。v1 的版本能力判定不依赖本字段。
     */
    private volatile IPlatformProbe probe;

    private CapabilityGate(int sdkInt) {
        this.sdkInt = sdkInt;
        this.probe = null;
    }

    /**
     * 生产工厂：读一次 {@link Build#VERSION#SDK_INT} 后缓存。
     * 这是本类唯一接触 {@code android.os.Build} 的地方。
     */
    public static CapabilityGate create() {
        return new CapabilityGate(Build.VERSION.SDK_INT);
    }

    /**
     * 测试工厂：注入任意系统版本号，用来验证 API 19 / 21 / 23 / 26 的能力边界。
     * 不在生产代码里调用。
     */
    public static CapabilityGate forTest(int sdkInt) {
        return new CapabilityGate(sdkInt);
    }

    /**
     * 测试工厂：注入系统版本号 + mock 平台探测，用来验证 can() 双轨（版本 + 接口探测）判定。
     * 不在生产代码里调用。
     */
    public static CapabilityGate forTest(int sdkInt, IPlatformProbe probe) {
        CapabilityGate gate = new CapabilityGate(sdkInt);
        gate.bind(probe);
        return gate;
    }

    /**
     * 注入平台探测结果。Application.onCreate 里调数据层 PlatformProbeImpl 的
     * create(Context) 算一次并缓存后，经由本方法注入；未注入时平台能力一律 false。
     */
    public void bind(IPlatformProbe probe) {
        this.probe = probe;
    }

    /**
     * 进程内单例。Application.onCreate 里构造一次并缓存。
     */
    public static CapabilityGate getInstance() {
        if (instance == null) {
            synchronized (CapabilityGate.class) {
                if (instance == null) {
                    instance = create();
                }
            }
        }
        return instance;
    }

    @Override
    public boolean can(int feature) {
        // 版本能力段（FEATURE_BASE ~ FEATURE_VERSION_LAST）：原判定逻辑完全保留，不动
        if (feature <= FEATURE_VERSION_LAST) {
            return canByVersion(feature);
        }
        // 也不受车型档收窄（见 ICapabilityGate#FEATURE_RADIO_SERVICE 的编号说明）
        if (feature == FEATURE_RADIO_SERVICE) {
            return canByProbeOnly(feature);
        }
        // 与版本号无关，与车型档也无关（见 ICapabilityGate#FEATURE_HOST_EMBED）
        if (feature == FEATURE_HOST_EMBED) {
            return canByProbeOnly(feature);
        }
        // 与版本号无关，与车型档也无关（见 ICapabilityGate 108/109/110 三条注释）
        if (isPrivilegeFeature(feature)) {
            return canByProbeOnly(feature);
        }
        // 版本段之外、又<b>只比版本</b>的那几条（音频焦点 / 虚拟屏 / 导航栏动作 /
        // 真位移折射 / policy_control 机制）：编号虽在版本段或 100 段之后，
        // 判定却都不依赖厂商接口，统一走 canByVersionOnly（见该方法注释）
        if (isVersionOnlyFeature(feature)) {
            return canByVersionOnly(feature);
        }
        // 平台特有能力（FEATURE_CAR_CONTROL 等 100-104）：API 版本够 && 接口探测到
        if (feature >= FEATURE_CAR_CONTROL) {
            return canByPlatform(feature);
        }
        // FEATURE_VERSION_LAST+1 ~ 99 里未登记的值，一律置灰
        return false;
    }

    /**
     *
     * <p><b>为什么收成一张名单</b>：这些能力的编号落在版本段之外（18 / 19 / 105 / 106 /
     * 107 / 118 / 119），判定却都是「系统版本够不够」。原先在 {@link #can(int)} 里
     * 一条一个 {@code if}，加一条能力就多一格圈复杂度——本方法已经贴着 10 格的门槛，
     * 再挂一条就超标。收成名单后，新增这类能力只需在 {@link #canByVersionOnly(int)}
     * 里加一个分支，{@code can()} 的圈复杂度不再随能力数增长。
     *
     * @param feature 能力编号
     * @return true 表示它只比版本、不查厂商接口
     */
    private static boolean isVersionOnlyFeature(int feature) {
        return feature == FEATURE_AUDIO_FOCUS_MODERN
                || feature == FEATURE_VIRTUAL_DISPLAY
                || feature == FEATURE_NAV_BAR_REPLACE
                || feature == FEATURE_GLASS_REFRACTION
                || feature == FEATURE_IMMERSIVE_POLICY;
    }

    /**
     * 「只比版本」那一段的判定（音频焦点 / 虚拟屏 / 导航栏动作 / 真位移折射 /
     * {@code policy_control} 机制）。
     *
     * <p>每一条的门槛与理由都写在各自的常量与 {@link ICapabilityGate} 注释里，
     * 本方法只做「按号取阈值」这一件事，不新造任何结论。
     *
     * @param feature 能力编号
     * @return true 仅当该能力对应的系统版本门槛已达到
     */
    private boolean canByVersionOnly(int feature) {
        if (feature == FEATURE_AUDIO_FOCUS_MODERN) {
            return sdkInt >= MIN_AUDIO_FOCUS_MODERN;
        }
        if (feature == FEATURE_VIRTUAL_DISPLAY) {
            return sdkInt >= MIN_VIRTUAL_DISPLAY;
        }
        if (feature == FEATURE_NAV_BAR_REPLACE) {
            return sdkInt >= MIN_NAV_BAR_REPLACE;
        }
        if (feature == FEATURE_GLASS_REFRACTION) {
            return sdkInt >= MIN_GLASS_REFRACTION;
        }
        if (feature == FEATURE_IMMERSIVE_POLICY) {
            return sdkInt >= MIN_IMMERSIVE_POLICY;
        }
        return false;
    }

    /**
     * 只问探针、不比较版本的能力段（{@link #FEATURE_RADIO_SERVICE} 与
     * {@link #FEATURE_HOST_EMBED} 等）。
     *
     * <p><b>为什么连版本都不比</b>：这几条通道用到的都是 API 1 起的公开 API
     * （{@code PackageManager} / {@code bindService} / {@code checkCallingOrSelfPermission}），
     * 而它们落在版本段之外，本来就不该再由 {@code SDK_INT} 决定能不能用。
     * 探针没注入（null）时一律 false——宁可置灰也不误放行，与 {@link #canByPlatform} 同一口径。
     */
    private boolean canByProbeOnly(int feature) {
        IPlatformProbe current = probe;
        if (current == null) {
            return false;
        }
        if (feature == FEATURE_RADIO_SERVICE) {
            return current.hasRadioService();
        }
        if (feature == FEATURE_HOST_EMBED) {
            return current.hasHostEmbedPrivilege();
        }
        return hasPrivilegeGranted(current, feature);
    }

    /**
     * 「运行时授权是否真授予了」那一段（早期迭代）。
     *
     * <p><b>为什么从 {@link #canByProbeOnly} 里拆出来</b>：那一条的分支原本已经 12 格，
     * 拆的依据不是「凑行数」，而是这两段回答的<b>根本不是同一类问题</b>：
     * <ul>
     *   <li>{@link #canByProbeOnly} 前半段问「这台车装没装那个服务 / 有没有那条显示栈」——</li>
     *   <li>本方法问「系统有没有给本应用授予那条运行时权限」——</li>
     * </ul>
     * 后者全部走 {@code checkCallingOrSelfPermission}，与 {@link #isPrivilegeFeature(int)}
     * 的名单一一对应（新加一条权限要同时改这两处，名单漏了会掉进最后那行
     * {@code return feature == FEATURE_DEFAULT_HOME ...}，表现为「除首选桌面外全 false」——
     * 不会误放行，只会少点亮，与全工程「宁可置灰」的口径一致）。
     *
     * @param current 已确认非 null 的探针
     * @param feature 能力编号
     * @return true 仅当该编号对应权限已授予
     */
    private static boolean hasPrivilegeGranted(IPlatformProbe current, int feature) {
        if (feature == FEATURE_SILENT_INSTALL) {
            return current.hasSilentInstallPrivilege();
        }
        if (feature == FEATURE_MEDIA_CONTROL) {
            return current.hasMediaControlPrivilege();
        }
        if (feature == FEATURE_SECURE_SETTINGS) {
            return current.hasSecureSettingsPrivilege();
        }
        if (feature == FEATURE_REAL_GET_TASKS) {
            return current.hasRealGetTasksPrivilege();
        }
        if (feature == FEATURE_KILL_BACKGROUND) {
            return current.hasKillBackgroundPrivilege();
        }
        if (feature == FEATURE_OFFLINE_CLOCK_TIME) {
            return current.hasSetTimePrivilege();
        }
        if (feature == FEATURE_OFFLINE_CLOCK_ZONE) {
            return current.hasSetTimeZonePrivilege();
        }
        if (feature == FEATURE_READ_LOGS) {
            return current.hasReadLogsPrivilege();
        }
        if (feature == FEATURE_TRUSTED_DISPLAY) {
            return current.hasTrustedDisplayPrivilege();
        }
        return feature == FEATURE_DEFAULT_HOME && current.hasDefaultHomePrivilege();
    }

    /**
     * {@link #FEATURE_MEDIA_CONTROL} / {@link #FEATURE_DEFAULT_HOME}；
     *
     * <p>五条与 {@link #FEATURE_HOST_EMBED} 同一性质——「这台车的 ROM 信不信任本应用」，
     * 不是版本问题，也不是用户选档能改的事实。判据收在一处，
     * {@link #can(int)} 里就不必再加五条 {@code if}（那会让本方法圈复杂度又多五格）。
     *
     * @param feature 能力编号
     * @return true 表示它是「只问探针」的那几条之一
     */
    private static boolean isPrivilegeFeature(int feature) {
        return feature == FEATURE_SILENT_INSTALL
                || feature == FEATURE_MEDIA_CONTROL
                || feature == FEATURE_DEFAULT_HOME
                || feature == FEATURE_SECURE_SETTINGS
                || feature == FEATURE_REAL_GET_TASKS
                || feature == FEATURE_KILL_BACKGROUND
                || feature == FEATURE_OFFLINE_CLOCK_TIME
                || feature == FEATURE_OFFLINE_CLOCK_ZONE
                || feature == FEATURE_READ_LOGS
                || feature == FEATURE_TRUSTED_DISPLAY;
    }

    /**
     * v1 的原版本能力判定：只比 SDK_INT。一字未动，保证不破坏 v1 的 12 个能力。
     */
    private boolean canByVersion(int feature) {
        if (feature == FEATURE_BASE) {
            // 基础功能恒可用：API 19 是老车机的硬下限，不能连桌面都挂掉
            return true;
        }
        // 区间能力：高版本反而不可用，不能写成 sdkInt >= xx
        if (feature == FEATURE_HOTSPOT_TETHER) {
            return sdkInt >= MIN_HOTSPOT_TETHER && sdkInt < MAX_HOTSPOT_TETHER_EXCLUSIVE;
        }
        // 第二条区间能力：API 19~20 的 getRunningTasks 能读别人，21 起只能读自己
        if (feature == FEATURE_RECENT_TASKS_LEGACY) {
            return sdkInt >= MIN_RECENT_TASKS_LEGACY
                    && sdkInt < MAX_RECENT_TASKS_LEGACY_EXCLUSIVE;
        }
        int minSdk = minSdkOf(feature);
        // 未登记的能力值 minSdk 为 IMPOSSIBLE，一律视为不可用，宁可置灰也不误放行
        return sdkInt >= minSdk;
    }

    /**
     * 平台特有能力的判定 = API 版本够 && 接口探测到（架构文档 §3.4）。
     *
     * <p>probe 未注入（null）时一律返回 false，宁可置灰也不误放行。
     * 用 switch 而不是 if/else 链，避免圈复杂度随能力数增长越过门槛。
     */
    private boolean canByPlatform(int feature) {
        if (probe == null) {
            return false;
        }
        switch (feature) {
            case FEATURE_CAR_CONTROL:
                return sdkInt >= MIN_BASE && probe.hasEcarxVehicleSdk();
            case FEATURE_DASHBOARD_CAST:
                return sdkInt >= MIN_BASE && probe.hasEcarxXuiAdaptapi();
            case FEATURE_NAVI_BINDER:
                return sdkInt >= MIN_BASE && probe.hasNaviBinder();
            case FEATURE_OPEN_SERVICE:
                return sdkInt >= MIN_BASE && probe.hasOpenService();
            case FEATURE_ANDROID_CAR:
                return sdkInt >= MIN_BASE && probe.hasAndroidCar();
            default:
                // 未登记的平台能力，宁可置灰
                return false;
        }
    }

    /**
     * 各能力所需的最低系统版本；未登记的能力返回 {@link #IMPOSSIBLE}，
     * 于是 {@link #can(int)} 的 {@code sdkInt >= minSdk} 恒为 false。
     *
     * <p>查 {@link #CAPABILITY_IDS} 登记表，新增能力只加一行，
     * 不用再往 {@code can()} 里塞 case，避免它随功能增长越过圈复杂度门槛。
     */
    private static int minSdkOf(int feature) {
        int row = rowOf(feature);
        return row < 0 ? IMPOSSIBLE : CAPABILITY_MIN_SDK[row];
    }

    @Override
    public int sdkInt() {
        return sdkInt;
    }

    @Override
    public String reasonOf(int feature) {
        if (feature == FEATURE_RADIO_SERVICE) {
            return can(feature) ? REASON_RADIO_YES : REASON_RADIO_NO;
        }
        // 「只比版本」那几条各自有正反两句文案（见 reasonForVersionOnly），
        // 不走「不支持 / 支持」的通用句——它们要说清楚卡在哪一步
        if (isVersionOnlyFeature(feature)) {
            return reasonForVersionOnly(feature);
        }
        if (feature == FEATURE_HOST_EMBED) {
            return can(feature) ? REASON_HOST_EMBED_YES : REASON_HOST_EMBED_NO;
        }
        if (isPrivilegeFeature(feature)) {
            return privilegeReason(feature);
        }
        if (feature >= FEATURE_CAR_CONTROL) {
            return reasonForPlatform(feature);
        }
        if (!can(feature)) {
            return reasonForMissing(feature);
        }
        return reasonForAvailable(feature);
    }

    private String privilegeReason(int feature) {
        boolean able = can(feature);
        if (feature == FEATURE_SILENT_INSTALL) {
            return able ? REASON_SILENT_INSTALL_YES : REASON_SILENT_INSTALL_NO;
        }
        if (feature == FEATURE_MEDIA_CONTROL) {
            return able ? REASON_MEDIA_CONTROL_YES : REASON_MEDIA_CONTROL_NO;
        }
        if (feature == FEATURE_SECURE_SETTINGS) {
            return able ? REASON_SECURE_SETTINGS_YES : REASON_SECURE_SETTINGS_NO;
        }
        if (feature == FEATURE_REAL_GET_TASKS) {
            return able ? REASON_REAL_GET_TASKS_YES : REASON_REAL_GET_TASKS_NO;
        }
        if (feature == FEATURE_KILL_BACKGROUND) {
            return able ? REASON_KILL_BACKGROUND_YES : REASON_KILL_BACKGROUND_NO;
        }
        if (feature == FEATURE_OFFLINE_CLOCK_TIME) {
            return able ? REASON_CLOCK_TIME_YES : REASON_CLOCK_TIME_NO;
        }
        if (feature == FEATURE_OFFLINE_CLOCK_ZONE) {
            return able ? REASON_CLOCK_ZONE_YES : REASON_CLOCK_ZONE_NO;
        }
        if (feature == FEATURE_READ_LOGS) {
            return able ? REASON_READ_LOGS_YES : REASON_READ_LOGS_NO;
        }
        if (feature == FEATURE_TRUSTED_DISPLAY) {
            return able ? REASON_TRUSTED_DISPLAY_YES : REASON_TRUSTED_DISPLAY_NO;
        }
        return able ? REASON_DEFAULT_HOME_YES : REASON_DEFAULT_HOME_NO;
    }

    /**
     * 「只比版本」那几条能力的正反文案（音频焦点 / 虚拟屏 / 导航栏动作 /
     * 真位移折射 / {@code policy_control} 机制）。
     *
     * <p><b>为什么每条都单独写</b>：这几档用户能感知到的差别不一样——音频焦点是
     * 「接口形态」、虚拟屏是「卡在建屏还是装应用」、导航栏动作是「接管系统栏做不到」、
     * 折射是「跑不跑得动」、{@code policy_control} 是「这台系统根本没有这套机制」。
     * 共用一句「不支持」会把差别抹掉，用户按那句话去升级系统也升不出结果。
     *
     * @param feature 能力编号
     * @return 该能力可用 / 缺失时的人话；未知值走通用文案
     */
    private String reasonForVersionOnly(int feature) {
        if (feature == FEATURE_AUDIO_FOCUS_MODERN) {
            return can(feature) ? REASON_AUDIO_FOCUS_MODERN : REASON_AUDIO_FOCUS_LEGACY;
        }
        if (feature == FEATURE_VIRTUAL_DISPLAY) {
            return can(feature) ? REASON_VIRTUAL_DISPLAY_YES : REASON_VIRTUAL_DISPLAY_NO;
        }
        if (feature == FEATURE_NAV_BAR_REPLACE) {
            return can(feature) ? REASON_NAV_BAR_YES : REASON_NAV_BAR_NO;
        }
        if (feature == FEATURE_GLASS_REFRACTION) {
            return can(feature) ? REASON_GLASS_REFRACTION_YES : REASON_GLASS_REFRACTION_NO;
        }
        if (feature == FEATURE_IMMERSIVE_POLICY) {
            return can(feature) ? REASON_IMMERSIVE_POLICY_YES : REASON_IMMERSIVE_POLICY_NO;
        }
        return REASON_GENERIC;
    }

    /** 平台特有能力的文案：可用/缺失都给人话，未知平台值走通用文案。 */
    private String reasonForPlatform(int feature) {
        int row = platformRowOf(feature);
        if (row < 0) {
            return REASON_GENERIC;
        }
        return canByPlatform(feature)
                ? PLATFORM_YES_REASONS[row]
                : PLATFORM_NO_REASONS[row];
    }

    /** 平台能力在登记表里的行号；未登记返回 -1。 */
    private static int platformRowOf(int feature) {
        for (int row = 0; row < PLATFORM_IDS.length; row++) {
            if (PLATFORM_IDS[row] == feature) {
                return row;
            }
        }
        return -1;
    }

    @Override
    public String unsupportedToast() {
        return TOAST_UNSUPPORTED;
    }

    /**
     * 能力具备时的说明。
     *
     * <p><b>不能复用 {@link #REASON_GENERIC}</b>：那句话是「本车机系统版本较低，该功能不可用」，
     * API 24 上能力判定为 true，界面却写着「版本较低，不可用」。
     * 现在可用一律给一句正向的话；真正需要逐项说明的只有 {@link #FEATURE_BASE}。
     */
    private String reasonForAvailable(int feature) {
        if (feature == FEATURE_BASE) {
            return REASON_BASE;
        }
        return REASON_AVAILABLE;
    }

    /** 能力缺失时的专属文案；未知能力走通用文案。 */
    private String reasonForMissing(int feature) {
        int row = rowOf(feature);
        return row < 0 ? REASON_GENERIC : CAPABILITY_REASONS[row];
    }

    /** 能力在登记表里的行号；未登记返回 -1。 */
    private static int rowOf(int feature) {
        for (int row = 0; row < CAPABILITY_IDS.length; row++) {
            if (CAPABILITY_IDS[row] == feature) {
                return row;
            }
        }
        return -1;
    }
}
