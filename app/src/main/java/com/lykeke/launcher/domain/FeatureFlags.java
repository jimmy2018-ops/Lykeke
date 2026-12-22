package com.lykeke.launcher.domain;

import java.util.HashMap;
import java.util.Map;

/**
 * 业务功能点与系统能力的对应台账（P10）。
 *
 * <p>本类是纯数据类，零 android import、零系统调用，只回答两个问题：
 * 「某个业务功能点需要哪个能力」以及「该能力当前具不具备」。判定仍由
 * {@link CapabilityGate} 负责，本类不做任何版本比较。
 *
 * <p>新增业务功能点时只改这一处登记表，UI 层另写一份
 * {@code if (Build.VERSION.SDK_INT >= xx)} 是被架构明令禁止的。
 *
 * <p>命名约定：本类的 {@code FEATURE_*} 是<b>业务功能点</b>（界面上的入口），
 * {@link ICapabilityGate} 的 {@code FEATURE_*} 是<b>系统能力</b>（版本门槛）。
 * 两者名字像但不是一个东西，业务功能点最终都要落到某个系统能力上。
 *
 * 体检查出 10 条登记零生产调用方——那种登记比没有登记更糟：台账里写着「有这条功能」，
 * 而代码里没有任何一处据此放行或置灰，等于一条永远为真的空记录。
 * 本轮的处置是<b>逐条查清、不许一刀切删</b>，结论写在每条常量上方：
 * <ul>
 *   <li><b>已接线</b>：1002 / 1003 / 1009 / 1029——原来该用它判定却直接问了系统能力
 *       （或直接问了包在不在），本轮改回按业务功能点判定（见各常量注释）；</li>
 *   <li><b>删登记</b>：1007 / 1008——本工程根本没有对应功能，
 *       留着它会让 {@code ToolboxTilesTest} 之类的遍历以为有东西可查；</li>
 *   <li><b>标预留</b>：1001 / 1004 / 1015 / 1017——功能确实存在且已在用，
 *       但「能不能用」不随平台变化（都是 {@code FEATURE_BASE}），
 *       因此没有一处需要问它。<b>不删</b>：删了以后 {@code ToolboxTiles} 与
 *       测试里的编号引用要重排，而编号是落盘标识；改为在注释里写明「预留」，
 *       并由 {@code FeatureFlagsTest} 钉住「预留项必须在 {@link #reservedFeatures()} 里」。</li>
 * </ul>
 */
public final class FeatureFlags {

    // ---- 业务功能点（界面入口）----

    /**
     * 音乐全屏页（黑胶 / 声波 / 歌词擦除）。
     *
     * 起的就是这一页），但它落在 {@link ICapabilityGate#FEATURE_BASE}——API 19 起全档可用，
     * 没有任何平台会让它变灰，所以<b>没有任何一处需要问它</b>。
     * 不删的理由：删了以后编号要重排（编号是落盘标识），而这条本来也不是死登记，
     * 是「恒真的能力」；改成显式预留之后，它出现在 {@link #reservedFeatures()} 里，
     * 由 {@code FeatureFlagsTest} 钉住「预留项的约束恰好是 BASE」——哪天有人把它
     * 改成有版本门槛，测试会立刻提醒「这里该有一个消费方了」。
     *
     * <p>真正的入口保护在 {@code ui/PageOverlay}：它按业务功能点统一过
     * {@link FeatureAccess}，恒真时只是不做置灰——不是漏判。
     */
    public static final int FEATURE_MUSIC_FULL_PAGE = 1001;

    /**
     * HUD 走蓝牙 BLE 通道下发（低版本退回 SPP）。
     *
     * {@code hud/HudController#resolveKind} 与 {@code hud/HudSettingsStore#channelOf}
     * 都直接问了系统能力 {@code FEATURE_HUD_BLE}，跳过本业务功能点。
     * {@code HudSettingsStore#channelOf} 已改为经 {@link FeatureAccess#canOpen(int, ICapabilityGate)}
     * 判定本功能点——那两处是同一条选路规则的两个视图，共用同一个判据。
     */
    public static final int FEATURE_HUD_BLE = 1002;

    /**
     * 悬浮小窗承载第三方应用（低版本改为点击直接切到该应用）。
     *
     * {@code pip/EmbedWindowController} 自己持有 {@code MIN_SDK = 26} 并比
     * {@code SDK_INT}，把本功能点该做的事内联写了一遍。现在它改问
     * {@link FeatureAccess#canOpen(int, ICapabilityGate)}——本功能点是这道判定的
     * 唯一业务登记号，与 {@code ui/PageOverlay} 的置灰口径一致。
     */
    public static final int FEATURE_FLOAT_WINDOW = 1003;

    /**
     * 视频壁纸。
     *
     * {@code wallpaper/VideoLibrary} + {@code WallpaperController} + 壁纸页的「选本地视频」），
     * 但它落在 {@link ICapabilityGate#FEATURE_BASE}：{@code MediaPlayer} + {@code SurfaceView}
     * 在 API 19 上全档可用，没有分档可言。与 1001 同一处置。
     *
     * <p>与 {@link #FEATURE_WALLPAPER_PAGE}（1017）的区别是「哪一段」：
     * 1017 是「能不能打开壁纸页」，本条是「页里的视频这一档」。两者都是 BASE，
     * 所以两者都进 {@link #reservedFeatures()}。
     */
    public static final int FEATURE_VIDEO_WALLPAPER = 1004;

    /** 局域网文件传输。 */
    public static final int FEATURE_LAN_TRANSFER = 1005;

    /** 日夜模式跟随光感。 */
    public static final int FEATURE_DAYNIGHT_LIGHT = 1006;

    /**
     * 在使用功能时现场申请权限。
     *
     * {@code MainActivity#askLocationThenLoadWeather} 直接问了系统能力
     * {@code FEATURE_RUNTIME_PERM}，跳过本业务功能点。现在它改问
     * {@link FeatureAccess#canOpen(int, ICapabilityGate)}——「这段流程要不要现场授权」
     * 与「这台车支不支持现场授权」是两层问题，前者归本台账。
     */
    public static final int FEATURE_RUNTIME_PERM_REQUEST = 1009;

    /** 空调面板（演示态）。 */
    public static final int FEATURE_CLIMATE_PANEL = 1010;

    /** 定时任务。 */
    public static final int FEATURE_TASK_SCHEDULER = 1011;

    /** 方控按键映射。 */
    public static final int FEATURE_CUSTOM_KEY_MAP = 1012;

    /** 应用抽屉。 */
    public static final int FEATURE_APP_DRAWER = 1013;

    /**
     * 本地音乐扫盘。
     *
     * 已落盘的兼容性判断按编号对齐，重排会让旧数据错位。
     *
     * {@code LocalMusicScanner}），落在 {@link ICapabilityGate#FEATURE_BASE}——
     * {@code MediaStore} 查询 API 1 起就有，全档可用，因此没有任何一处需要问它。
     * 与 1001 / 1004 同一处置：功能真实、门槛恒真、显式标预留。
     */
    public static final int FEATURE_LOCAL_MUSIC_SCAN = 1015;

    /** 驾驶模式页入口（模式开关 + 提醒阈值，全部本机状态）。 */
    public static final int FEATURE_DRIVE_MODE_PAGE = 1016;

    /**
     * 桌面壁纸选择页入口（静态 / 动态 / 视频）。
     *
     * （{@code desktop/LauncherPages#openWallpaper} → {@code wallpaper/WallpaperPage}），
     * 但它<b>不走 {@code PageOverlay} 的登记</b>——本页由桌面的右键菜单直接打开，
     * 是一条不经能力门入口的路。落在 {@link ICapabilityGate#FEATURE_BASE}，
     * 全档可用，因此没有任何一处需要问它。
     *
     * <p>为什么不补接线：补一条「打开前先过能力门」只会得到一个恒真的判断，
     * 多一次调用、多一处可能被后人误以为「这里真的可能被拦」的地方。
     * 真正的价值在注释里交代清楚，而不是加一段跑不到 else 的 if。
     */
    public static final int FEATURE_WALLPAPER_PAGE = 1017;

    /**
     * 应用自更新入口（检查发布版本 → 手动下载 → 引导系统安装器）。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：检查与下载在 API 19 上就能跑，
     * 安装环节的版本差异（API 24 的 FileProvider、API 26 的安装未知应用授权）
     * 由 update 包内部向能力门逐项询问，不影响入口能否打开。
     */
    public static final int FEATURE_APP_UPDATE = 1018;

    /**
     * HUD 设置页（选设备 + 自动连开关）。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：API 19 上 SPP 通道全档可用，
     * 设置页必须能打开；只有 BLE 档在低版本上由页内按能力门置灰。
     */
    public static final int FEATURE_HUD_SETTINGS = 1019;

    /**
     * 关于页入口（版本号 + 开源许可清单）。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：读版本、读包内 assets 全文
     * 在 API 19 上全档可用，没有任何版本门槛。
     */
    public static final int FEATURE_ABOUT_PAGE = 1020;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：开关与延时的读写、广播接收全在
     * API 19 上可用，没有任何版本门槛。
     */
    public static final int FEATURE_CAMERA360_SETTINGS = 1021;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：{@code getprop} 是 AOSP 自带工具、
     * 读属性与读文件在 API 19 上全档可用，没有任何版本门槛。
     *
     * 入口改为「关于页版本行连击 5 次」的隐藏门（{@code VendorProbeEntry.unlockAction}），
     * 打开时仍走本常量过能力门。<b>常量保留不删</b>——删了以后再加回来要重新排编号，
     * 而且下面两项登记（{@code businessFeatures()} / 能力映射表）也得一起动。
     */
    public static final int FEATURE_VENDOR_PROBE = 1022;

    /**
     * 标准 {@code android.appwidget} 小部件）。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：{@code AppWidgetHost} 自 API 3 起就有，
     * API 19 车机作为 HOME 可直接绑，没有版本门槛。API 21+ 的白名单授权由
     * {@code widget/WidgetBindPolicy} 在运行期按系统版本分支处理，
     * <b>不是</b>本功能点能不能开的问题——入口在任何版本上都要能打开。
     */
    public static final int FEATURE_APPWIDGET_HOST = 1023;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：读日志、读探针快照、写 zip 全在
     * API 19 上可用（{@code java.util.zip} 是 JDK 自带），没有任何版本门槛。
     * <b>本功能不上传任何东西</b>，所以也不需要任何网络能力位——包只落在本地盘。
     */
    public static final int FEATURE_DIAGNOSTIC_REPORT = 1024;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：{@code WindowManager} 浮窗 +
     * 自家 Activity 生命周期计数，API 19 全档可用（悬浮窗授权在 API 23+ 才需要用户单独放行，
     * 那时由 {@code DockOverlayService.hasOverlayPermission} 在运行期如实提示，
     * 不影响本入口能否打开）。默认关，磁贴只负责进设置页。
     */
    public static final int FEATURE_DOCK_OVERLAY = 1025;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：读写 {@code SharedPreferences} 与发
     * HTTP 请求在 API 19 上全档可用（TLS 1.2 由 {@code net/Tls12} 在运行期适配），
     * 没有任何版本门槛。
     *
     * <p><b>为什么必须有这一页</b>：{@code cloud/CloudCredentialStore} 的写口早已实现，
     * 但本页之前全仓零 UI 调用方——用户装上包无法配置云盘，云盘态永远只得到
     * 「还没配置云盘地址」这一句（{@code docs/云盘音乐 UI 冒烟记录.md} §8 遗留 1）。
     */
    public static final int FEATURE_CLOUD_SETTINGS = 1026;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：本页只读写一个落盘的档位标识、
     * 读一次探针缓存的平台名，API 19 上全档可用，没有任何版本门槛。
     * <b>入口必须永远能打开</b>——尤其在探针没认出车机的车上，
     * 这一页是用户唯一能纠正判定的地方。
     */
    public static final int FEATURE_CAR_MODEL_SETTINGS = 1027;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：本页只做两件事——用
     * {@code PackageManager} 解析一次 HOME（API 1+ 就有），以及跳一次系统设置页。
     * 两条在 API 19 上全档可用，没有任何版本门槛。<b>入口必须永远能打开</b>：
     * 用户装在一个从没见过的车机上时，这一页就是唯一能把它接成桌面的地方。
     */
    public static final int FEATURE_HOME_GUIDE = 1028;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_RADIO_SERVICE}：这一档能不能出现，
     * 只取决于本车机有没有那个服务。刻意<b>不</b>落到 {@link ICapabilityGate#FEATURE_BASE}——
     * 挂到 BASE 上会让它在没有收音机的车机上永远显示为可用，用户点进去才发现是空的。
     *
     * <p><b>本常量只用于「这条来源能不能出现」</b>；「这一次能不能调」由
     * {@code radio/RadioAvailability} 的四档另行判定（包在 / 绑上 / 描述符对得上）。
     */
    public static final int FEATURE_RADIO_SOURCE = 1029;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：本页只做两件事——用
     * {@code PackageManager.resolveActivity} 探五个系统页在不在、探到了就 {@code startActivity}。
     * 两条在 API 19 上全档可用，没有任何版本门槛。
     *
     * <p><b>为什么不按系统版本置灰整页</b>：五个目的地里有三个（无障碍 / 存储 /
     * 低版本的未知来源）在 API 19 上就有，按整页设门槛会把能用的也关掉。
     * 版本差异在<b>每一项</b>上判，由 {@code domain/SettingsDestination} 与
     * {@code data/SettingsDestinationLauncher} 承担，入口本身永远能打开。
     */
    public static final int FEATURE_SYSTEM_SETTINGS_DIRECT = 1030;

    /**
     *
     * <p><b>与 {@link #FEATURE_FLOAT_WINDOW}（1003）不是一回事</b>：
     * 1003 是「把别的应用起成自由窗口、窗口正好压在卡片上」——对方的画面在系统那一层，
     * 我们只是把矩形交出去；本号是「在<b>我们自己的视图树</b>里真嵌一块对方的画面」，
     * 走 {@code VirtualDisplay} + {@code Presentation}，代价是触摸必须自己注入。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_VIRTUAL_DISPLAY}（21+ 能建屏）——
     * 刻意<b>不</b>落到 1003 那扇门（26+）：21~25 上建得出虚拟屏、只是装不进别人的 Activity，
     * 那条降级路径（投本工程自己的内容）仍然是有意义的，不该被整块关掉。
     * 「这一档到底能嵌谁」由 {@code pip/VirtualDisplayTier} 分三档回答，与本号分工明确。
     */
    public static final int FEATURE_VIRTUAL_DISPLAY_EMBED = 1031;

    /**
     *
     * <p><b>与 {@link #FEATURE_DOCK_OVERLAY}（1025）不是一回事</b>：1025 是「在屏幕上盖一条
     * 悬浮 Dock」，本号是「底栏上那几个键按下去真的能执行返回 / 回桌面 / 最近任务 / 息屏」。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_NAV_BAR_REPLACE}（23+）——刻意<b>不</b>落到
     * BASE：23 以下的系统在这一档整体置灰并写明原因（见那条能力的注释），
     * 而底栏本身照旧是自绘的、照旧能用（{@code desktop/NavBarController} 走 BASE）。
     */
    public static final int FEATURE_NAV_BAR_ACTIONS = 1032;

    /**
     *
     * <p>落在 BASE：这一页本身只做两件事——选包名清单（已落盘、已有界面）、
     * {@code immersive.status}，要的是 {@code WRITE_SECURE_SETTINGS}）。
     * 两半都不能拖累彼此：能用的那半（按包名隐藏）在 API 19 上就该能用，
     * 另一半在任何版本上都不该让整页变灰。
     *
     * 走的是 {@code WRITE_SECURE_SETTINGS}（我们已声明），所以那一半<b>不是做不到</b>，
     * 而是「有钥匙才能做」。这一档因此仍是 BASE 恒真：它登记的是「入口统一过闸门」，
     * 真正的判据是<b>一次真实的写入结局</b>，落在
     * {@code domain/StatusBarHideSettings#mode()}。
     */
    public static final int FEATURE_PRIVILEGED_PANEL = 1033;

    /**
     *
     * <p>落在 BASE：取色器是<b>纯本地计算 + 自绘控件</b>，API 19 全档可用；
     * 它默认关闭、开启后每次取色都做对比度校验，这套护栏与系统版本无关。
     * 真正决定「能不能用」的是用户的开关，不是车机型号——所以本号恒真，
     * 由 {@code ui/AdvancedColorPage} 里的落盘开关把关。
     */
    public static final int FEATURE_ADVANCED_COLOR = 1034;

    /**
     *
     * <p>落在 BASE：三件事全是本工程自己窗口的
     * {@code WindowManager.LayoutParams} 字段（{@code flags} / {@code alpha}），
     * 一次 {@code updateViewLayout} 就生效，不需要任何系统级权限。
     * 「批量改系统窗口」那一半本工程做不到，做成探测器 + 置灰说明。
     */
    public static final int FEATURE_WINDOW_LAYER = 1035;

    /**
     *
     * <p>落在 BASE：本页只走<b>本应用自己的两处目录</b>（{@code getCacheDir()} 与
     * {@code getExternalFilesDir}），{@code File.delete()} 在那两处 API 19 起全档可用，
     * 不需要任何运行时权限，也不需要别的应用的数据目录。
     * 因此本号恒真——它是一道「入口统一过闸门」的登记，不是版本门槛。
     */
    public static final int FEATURE_STORAGE_CLEAN = 1036;

    /**
     *
     * <p>落在 BASE：本页只读写<b>本应用自己的</b>键值存储，{@code SharedPreferences} 的
     * 读写与删除在 API 19 起全档可用，不需要任何权限，也不碰系统设置。
     * 因此本号恒真——它是一道「入口统一过闸门」的登记，不是版本门槛。
     *
     * <p>「为什么它必须有独立编号」：重置范围由 {@link FactoryResetPlan} 决定，
     * 与存储清理（1036，只删文件）是完全不同的两件事，共用一个号会让两边的
     * 置灰与说明混在一起。
     */
    public static final int FEATURE_FACTORY_RESET = 1037;

    /**
     *
     * <p>落在 BASE：本页只把<b>本应用自己加在副屏上的那个浮窗</b>摆回出厂位置
     * （{@code ClusterLyricOverlay.resetPosition} → {@code updateViewLayout} 改 gravity），
     * 不写任何配置、不碰系统设置、不需要任何权限。因此本号恒真——
     * 它是一道「入口统一过闸门」的登记，不是版本门槛。
     *
     * <p>「为什么它必须有独立编号」：它与恢复出厂（1037）是两件事——
     * 后者删配置，前者只动运行时摆放，一个键都不写（见 {@code cluster/ClusterPositionReset}）。
     * 共用一个号会让「置灰说明」指向错误的范围。
     */
    public static final int FEATURE_CLUSTER_POSITION = 1038;

    /**
     *
     * <p>落在 BASE：本页只读写<b>本应用自己的</b>两个键（{@code tire_obd_address} /
     * {@code tire_thresholds}），输入校验是纯算术，{@code commit()} 同步写在 API 19 全档可用。
     * 蓝牙连接本身不在本页——地址填完由 {@code desktop/TireHost} 在用户进车辆模式时自己连，
     * 因此这一页在任何车机上都该能打开：接不上第三方胎压盒子的车，恰恰最需要它来把地址填对。
     */
    public static final int FEATURE_TIRE_SETTINGS = 1039;

    /**
     *
     * <p>落在 BASE：本页用的 {@code ActivityManager#killBackgroundProcesses} 自 API 1 就有，
     * 权限 {@code KILL_BACKGROUND_PROCESSES} 是 normal 级、装上即在。所以<b>入口</b>不该
     * 因版本被拿走——它是「把本机状态收拾对」这一类事的入口登记。
     *
     * <p><b>真正的门槛在页面里</b>：能力门 {@code FEATURE_KILL_BACKGROUND}（113）
     * 问的是「这台车的 ROM 放不放行这条权限」，拿不到就置灰并写明原因。
     * 两个号分工明确：1039 号段是「入口能不能出现在工具箱」，100+ 号段是「这台机器做不做得到」。
     *
     * <p>与存储清理（1036）分开：后者删文件，前者停应用，代价完全不同
     * （杀错应用会丢用户正在进行的操作）。共用一个号会让置灰说明指错范围。
     */
    public static final int FEATURE_MEMORY_CLEAN = 1040;

    /**
     *
     * <p>落在 BASE：{@code AlarmManager#setTime} / {@code setTimeZone} 自 API 1 就有。
     * 入口该能打开——<b>恰恰是没拿到权限的车机最需要这一页</b>，
     * 因为那一档还要靠它把「现在的系统时间是多少、去掉系统设置的哪一页」讲清楚。
     *
     * <p>真正的门槛是能力门 114 / 115（{@code SET_TIME} / {@code SET_TIME_ZONE}），
     * 两条各判各的：能改时间的机器上时刻那一格亮，时区那一格可能仍是灰的。
     */
    public static final int FEATURE_OFFLINE_CLOCK = 1041;

    /**
     *
     * <p>落在 BASE：本页只做三件平台级的事——{@code File.listFiles()} 列一层目录、
     * {@code getPackageArchiveInfo} 只读解析版本、把安装包交给系统安装器
     * （{@link com.lykeke.launcher.update.ApkInstaller}）。三件事 API 19 起全档可用，
     * 不需要签名特权，也不需要任何新权限（{@code WRITE_EXTERNAL_STORAGE} 早已登记）。
     *
     * <p><b>真正的门槛在页面里</b>：API 23+ 的 {@code READ_EXTERNAL_STORAGE} 是运行时权限，
     * 由 {@code files/StorageAccess} 折成四档，页面据此决定申请、还是给出去设置的手动路径。
     * 所以<b>入口不该因版本被拿走</b>——恰恰是没授权的车机最需要这一页把原因讲清楚，
     * 而不是让入口凭空消失。
     *
     * <p>与存储清理（1036）分开：后者删本应用自己的缓存，前者读共享存储并装第三方包，
     * 代价与风险面完全不同，共用一个号会让置灰说明指错范围。
     */
    public static final int FEATURE_FILE_MANAGER = 1042;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：本页只读写本应用自己的一把键
     * （{@code music_sources_v1}）、只发 HTTP 请求与解析 JSON，
     * 三件事在 API 19 上全档可用，**没有任何版本门槛**。
     *
     * <p><b>为什么要有这个号</b>：入口是「曲库页顶部那枚『音乐服务器』」
     * 登记号让这一处的置灰 / 放行与其它入口走同一套判定，而不是各页自己判。
     */
    public static final int FEATURE_MUSIC_SOURCES = 1043;

    /**
     *
     * <p><b>落在 {@link ICapabilityGate#FEATURE_BASE}</b>：本页只读写本机那个
     * MP3 文件的 ID3 标签（{@code music/tag/Id3Writer}），全是本地文件 IO，
     * API 19 起全档可用，**没有任何版本门槛**。
     *
     * <p><b>为什么要有这个号</b>：入口是曲库页本机行行尾那枚「改标签」动作片。
     * 登记号让这一处的置灰 / 放行与其它入口走同一套判定，而不是各页自己判。
     */
    public static final int FEATURE_MUSIC_TAG_EDIT = 1044;

    /**
     *
     * <p><b>落在 {@link ICapabilityGate#FEATURE_IMMERSIVE_POLICY}（119，21+）</b>：
     * 这两条设置写的是同一个系统键 {@code Settings.Global.policy_control} 里的
     * {@code immersive.navigation} 与 {@code immersive.status} 两条策略串，
     * 而这套机制是 API 21 才进系统的——API 19 上写了没人读（实测依据见
     *
     * <p><b>两个开关共用一个号</b>：它们是<b>同一根因</b>（机制缺失），不是两个功能。
     * 分开登记会出现「状态栏置灰、按应用隐藏却亮着」的假状态——那正是 BUG-05 要消灭的假绿灯。
     *
     * <p><b>为什么入口号落在有门槛的那一段</b>：与「特权页」那种「入口恒开、页面内再判」
     * 的登记不同，这一对开关的<b>可操作性</b>本身就由系统版本决定。19 档整段置灰并写明
     * 「本机系统版本没有这个机制」，不做「已写入未生效」的文案方案——那是假绿灯。
     */
    public static final int FEATURE_DOCK_IMMERSE_HIDE = 1045;

    /**
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：本功能只调用现有接口（空调/日夜/音乐/Dock），
     * 没有新增权限，没有修改窗口类型，API 19 全档可用。
     */
    public static final int FEATURE_MOTION_SCENES = 1046;

    /**
     *
     * <p>把导航下一路名 / 剩余距离投到连接的副屏（Presentation，API 17+）。
     * 开关默认关；无副屏时静默等待，副屏接入时自动显示。820A 的仪表投屏
     * （{@code FEATURE_DASHBOARD_CAST}，OEM 接口）与本条是两个不同的功能点：
     * 那条走厂商接口，这条走标准 {@code DisplayManager} + {@code Presentation}。
     *
     * <p>落在 {@link ICapabilityGate#FEATURE_BASE}：Presentation / DisplayManager 均为
     * API 17+ 平台公开 API，本工程 minSdk = 19，全档可用，无需版本判定或权限申请。
     */
    public static final int FEATURE_FLY_SCREEN = 1047;

    /**
     *
     * <p><b>落在 {@link ICapabilityGate#FEATURE_BASE}</b>：本页现阶段只是 API 19+ 的本地
     * 「待适配」信息页——列出能力矩阵、展示观测与偏好、给一次刷新动作；读写两条路都
     * 走 Pending 适配器，`capabilities()` 恒为空、写操作恒 `NOT_IMPLEMENTED`，没有任何
     * 版本门槛与厂商接口依赖。入口因此全档可用，这是登记后的<b>主动选择</b>，
     * 不是靠「未登记业务号回落 BASE」蒙过去的。
     *
     * <p><b>为什么它必须有独立编号</b>：它是工具箱里的独立一格（{@code ToolboxTiles}），
     * 也是 {@code composition/ambient} 那道生产准入门（{@code AmbientAccessGateImpl}）
     * 检查的唯一业务号；两者共用同一个号，准入口与置灰口径才不会各说各话。
     *
     * <p><b>本号只许可「浏览」</b>：它不代表任何车辆控制权限。氛围灯所有写操作还要
     * 逐项满足 {@code AmbientCapabilities} 与 VERIFIED 域，回到 Pending 阶段一律禁控。
     * 也<b>不</b>新增氛围灯能力号——能力侧仍按既有能力门回答。
     *
     * <p><b>为什么它不是「预留」</b>：本号有真实生产消费方（{@code PageEntries} 绑入口、
     * {@code composition/ambient/AmbientAccessGateImpl} 判准入、{@code domain/ToolboxTiles}
     * 登记磁贴），因此不进 {@link #reservedFeatures()}。
     */
    public static final int FEATURE_AMBIENT_LIGHT = 1048;

    private static final Map<Integer, Integer> CAPABILITIES = createCapabilityMap();

    private FeatureFlags() {
    }

    /**
     * 查询某业务功能点需要哪个系统能力。
     *
     * @param businessFeature 业务功能点常量
     * @return 所需能力；未登记的业务功能点返回 {@link ICapabilityGate#FEATURE_BASE}
     */
    public static int capabilityOf(int businessFeature) {
        Integer capability = CAPABILITIES.get(businessFeature);
        return capability != null ? capability : ICapabilityGate.FEATURE_BASE;
    }

    /**
     * 该业务功能点是否受某个能力约束。
     *
     * @param businessFeature 业务功能点常量
     * @param capability      {@link ICapabilityGate} 里的能力常量
     * @return 该业务功能点所需能力正好等于入参能力时返回 true
     */
    public static boolean requires(int businessFeature, int capability) {
        return capabilityOf(businessFeature) == capability;
    }

    /** 全部已登记的业务功能点，供界面遍历与单测逐项校验。 */
    public static int[] businessFeatures() {
        return new int[]{
                FEATURE_MUSIC_FULL_PAGE,
                FEATURE_HUD_BLE,
                FEATURE_FLOAT_WINDOW,
                FEATURE_VIDEO_WALLPAPER,
                FEATURE_LAN_TRANSFER,
                FEATURE_DAYNIGHT_LIGHT,
                FEATURE_RUNTIME_PERM_REQUEST,
                FEATURE_CLIMATE_PANEL,
                FEATURE_TASK_SCHEDULER,
                FEATURE_CUSTOM_KEY_MAP,
                FEATURE_APP_DRAWER,
                FEATURE_LOCAL_MUSIC_SCAN,
                FEATURE_DRIVE_MODE_PAGE,
                FEATURE_WALLPAPER_PAGE,
                FEATURE_APP_UPDATE,
                FEATURE_HUD_SETTINGS,
                FEATURE_ABOUT_PAGE,
                FEATURE_CAMERA360_SETTINGS,
                FEATURE_VENDOR_PROBE,
                FEATURE_APPWIDGET_HOST,
                FEATURE_DIAGNOSTIC_REPORT,
                FEATURE_DOCK_OVERLAY,
                FEATURE_CLOUD_SETTINGS,
                FEATURE_CAR_MODEL_SETTINGS,
                FEATURE_HOME_GUIDE,
                FEATURE_RADIO_SOURCE,
                FEATURE_SYSTEM_SETTINGS_DIRECT,
                FEATURE_VIRTUAL_DISPLAY_EMBED,
                FEATURE_NAV_BAR_ACTIONS,
                FEATURE_PRIVILEGED_PANEL,
                FEATURE_ADVANCED_COLOR,
                FEATURE_WINDOW_LAYER,
                FEATURE_STORAGE_CLEAN,
                FEATURE_FACTORY_RESET,
                FEATURE_CLUSTER_POSITION,
                FEATURE_TIRE_SETTINGS,
                FEATURE_MEMORY_CLEAN,
                FEATURE_OFFLINE_CLOCK,
                FEATURE_FILE_MANAGER,
                FEATURE_MUSIC_SOURCES,
                FEATURE_MUSIC_TAG_EDIT,
                FEATURE_DOCK_IMMERSE_HIDE,
                FEATURE_MOTION_SCENES,
                FEATURE_FLY_SCREEN,
                FEATURE_AMBIENT_LIGHT
        };
    }

    /**
     * {@link ICapabilityGate#FEATURE_BASE}，因此没有一处需要问它。
     *
     * <p><b>这个名单的用处</b>：把「零生产消费」从一句口头解释变成可断言的清单。
     * 判据三条，由 {@code FeatureFlagsTest} 逐条钉住：
     * <ol>
     *   <li>名单里每一项都必须在 {@link #businessFeatures()} 里；</li>
     *   <li>每一项的约束能力都必须是 {@link ICapabilityGate#FEATURE_BASE}
     *       （恒真才配叫「预留」；有版本门槛的必须去接线）；</li>
     *   <li>{@link #businessFeatures()} 里凡约束为 BASE 且不在
     *       {@code ui/PageOverlay} / {@code FeatureAccess} 覆盖范围内的，必须进本名单——
     *       亦即「没有任何一条业务功能点可以既不在门后、又不被列为预留」。</li>
     * </ol>
     *
     * @return 预留项的编号数组
     */
    public static int[] reservedFeatures() {
        return new int[]{
                FEATURE_MUSIC_FULL_PAGE,
                FEATURE_VIDEO_WALLPAPER,
                FEATURE_LOCAL_MUSIC_SCAN,
                FEATURE_WALLPAPER_PAGE,
                // （FlyScreenSettings.isEnabled），不走 PageOverlay 门、不走 FeatureAccess.canOpen；
                // UI 开关入口在本轮 UI 待改清单里（见验证记录 §飞屏/UI待改清单），列为预留。
                FEATURE_FLY_SCREEN
        };
    }

    /**
     * 某个业务功能点是不是「预留」（见 {@link #reservedFeatures()}）。
     *
     * @param businessFeature 业务功能点常量
     * @return true 表示它是预留项
     */
    public static boolean isReserved(int businessFeature) {
        for (int reserved : reservedFeatures()) {
            if (reserved == businessFeature) {
                return true;
            }
        }
        return false;
    }

    private static Map<Integer, Integer> createCapabilityMap() {
        Map<Integer, Integer> map = new HashMap<Integer, Integer>();
        putBaseCapabilities(map);
        putVersionGatedCapabilities(map);
        return map;
    }

    /**
     * 落在 {@link ICapabilityGate#FEATURE_BASE} 的那批（恒真的门）。
     *
     * <p><b>为什么拆成两个方法</b>：这张表已经四十多条，单个方法早过了
     * {@code 项目约定.md} §2 的 50 行函数门槛（{@code check_thresholds.py}）。
     * 拆开之后每个方法各管一档，注释也留在它管的那几行旁边。
     */
    private static void putBaseCapabilities(Map<Integer, Integer> map) {
        putBaseCapabilitiesFirst(map);
        putBaseCapabilitiesSecond(map);
    }

    /**
     * 落在 {@link ICapabilityGate#FEATURE_BASE} 的那批（恒真的门）· 前半。
     *
     * <p><b>为什么拆成几个方法</b>：这张表已经四十多条，单个方法早过了
     * {@code 项目约定.md} §2 的 50 行函数门槛（{@code check_thresholds.py}）。
     * 拆开之后每个方法各管一档，注释也留在它管的那几行旁边。
     */
    private static void putBaseCapabilitiesFirst(Map<Integer, Integer> map) {
        // API 19 就能跑的功能（含 1001 / 1004 / 1015 / 1017 四个预留项：恒真的门）
        map.put(FEATURE_MUSIC_FULL_PAGE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_VIDEO_WALLPAPER, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_LAN_TRANSFER, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_DAYNIGHT_LIGHT, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_CLIMATE_PANEL, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_TASK_SCHEDULER, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_CUSTOM_KEY_MAP, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_APP_DRAWER, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_LOCAL_MUSIC_SCAN, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_DRIVE_MODE_PAGE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_WALLPAPER_PAGE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_APP_UPDATE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_HUD_SETTINGS, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_ABOUT_PAGE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_CAMERA360_SETTINGS, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_VENDOR_PROBE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_APPWIDGET_HOST, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_DIAGNOSTIC_REPORT, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_DOCK_OVERLAY, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_CLOUD_SETTINGS, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_CAR_MODEL_SETTINGS, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_HOME_GUIDE, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_SYSTEM_SETTINGS_DIRECT, ICapabilityGate.FEATURE_BASE);
    }

    /**
     * 落在 {@link ICapabilityGate#FEATURE_BASE} 的那批（恒真的门）· 后半。
     */
    private static void putBaseCapabilitiesSecond(Map<Integer, Integer> map) {
        // 只有导航栏动作问到 106 那一档（23+ 的无障碍全局动作）
        map.put(FEATURE_PRIVILEGED_PANEL, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_ADVANCED_COLOR, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_WINDOW_LAYER, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_STORAGE_CLEAN, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_FACTORY_RESET, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_CLUSTER_POSITION, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_TIRE_SETTINGS, ICapabilityGate.FEATURE_BASE);
        // 真正的门槛是页面里那三条运行时权限探测（113 / 114 / 115）。
        // 尤其是「离线对时」：没拿到权限的车机恰恰最需要这一页把当前时间与手动路径说清楚。
        map.put(FEATURE_MEMORY_CLEAN, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_OFFLINE_CLOCK, ICapabilityGate.FEATURE_BASE);
        // 把包装给系统安装器，三件事 API 19 全档可用。真正的门槛是页面里那条
        // READ_EXTERNAL_STORAGE 运行时权限（files/StorageAccess 四档），
        // 没授权的车机更该能打开这一页看到原因，而不是入口消失。
        map.put(FEATURE_FILE_MANAGER, ICapabilityGate.FEATURE_BASE);
        // 与版本无关，入口永远能打开。
        map.put(FEATURE_MUSIC_SOURCES, ICapabilityGate.FEATURE_BASE);
        // 与版本无关，入口永远能打开。
        map.put(FEATURE_MUSIC_TAG_EDIT, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_MOTION_SCENES, ICapabilityGate.FEATURE_BASE);
        map.put(FEATURE_FLY_SCREEN, ICapabilityGate.FEATURE_BASE);
        // 与版本、厂商接口都无关；入口主动落在 BASE（不是未知号 fallback）
        map.put(FEATURE_AMBIENT_LIGHT, ICapabilityGate.FEATURE_BASE);
    }

    /**
     * 落在**有版本门槛 / 问探针**那几档的功能。
     *
     * <p><b>为什么单独一个方法</b>：见 {@link #putBaseCapabilities} 的说明。
     */
    private static void putVersionGatedCapabilities(Map<Integer, Integer> map) {
        map.put(FEATURE_NAV_BAR_ACTIONS, ICapabilityGate.FEATURE_NAV_BAR_REPLACE);
        map.put(FEATURE_RADIO_SOURCE, ICapabilityGate.FEATURE_RADIO_SERVICE);
        // 但不受车型档收窄——见 ICapabilityGate#FEATURE_VIRTUAL_DISPLAY 的编号说明）
        map.put(FEATURE_VIRTUAL_DISPLAY_EMBED, ICapabilityGate.FEATURE_VIRTUAL_DISPLAY);
        // 需要更高系统版本的功能
        map.put(FEATURE_HUD_BLE, ICapabilityGate.FEATURE_BLE_SCAN_MODERN);
        map.put(FEATURE_RUNTIME_PERM_REQUEST, ICapabilityGate.FEATURE_RUNTIME_PERM);
        map.put(FEATURE_FLOAT_WINDOW, ICapabilityGate.FEATURE_APP_WIDGET);
        // （policy_control 机制，21+）。两个开关是同一根因，不分开登记。
        map.put(FEATURE_DOCK_IMMERSE_HIDE, ICapabilityGate.FEATURE_IMMERSIVE_POLICY);
    }
}
