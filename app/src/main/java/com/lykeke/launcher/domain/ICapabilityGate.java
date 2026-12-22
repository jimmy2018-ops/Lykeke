package com.lykeke.launcher.domain;

/**
 * 多平台能力门契约（P10）。
 *
 * <p>一个 APK 要同时跑在 CS11 安卓车机（Android 4.4+ / API 19）、E03、820A、E01 上，
 * minSdk 19 不可上抬。功能按系统版本在运行时判定，判定只能发生在本接口的唯一实现
 * {@link CapabilityGate} 里。
 *
 * <p>硬性规则（见 docs/ARCHITECTURE.md 第 0 节与 4.5 节）：
 * <ul>
 *   <li>UI 层禁止 import {@code android.os.Build}，只调 {@link #can(int)} 与 {@link #reasonOf(int)}；</li>
 *   <li>{@link #can(int)} 分两段判定（见 docs/平台分档架构改造.md 修订1 / 修订2）：
 *       版本能力段（FEATURE_BASE~FEATURE_VERSION_LAST）是纯函数，只比较 {@code SDK_INT}
 *       与阈值常量、不读任何系统服务；平台能力段（FEATURE_CAR_CONTROL 等 100-104）
 *       仅依赖注入的 {@code IPlatformProbe} 布尔结果，不读取系统服务；</li>
 *   <li>需要运行时探测的能力（蓝牙是否打开、光感是否存在）不进版本能力段，
 *       由 data 层探测后经 Domain 上报；</li>
 *   <li>禁止按平台名（{@code PlatformType}）做能力判定分支——只按 API 版本 + 接口探测分支；
 *       平台名仅用于日志和用户提示。</li>
 * </ul>
 */
public interface ICapabilityGate {

    // ---- 能力枚举（与系统版本相关） ----

    /** API 19：桌面 / 卡片 / 音乐 / 天气 / HUD 本机 / 探测，任何安卓车机都有。 */
    int FEATURE_BASE = 1;

    /**
     * API 21+：{@code BluetoothLeScanner}（低版本走已废弃的 {@code startLeScan}）。
     *
     * 查证经过与结论：
     * <ol>
     *   <li>唯一的潜在消费方是 {@code hud/BleHudChannel#startScan}——它是全工程唯一
     *       会调 {@code startLeScan} 的地方，而 {@code startLeScan} 恰好就是本号的低版本分支；</li>
     *   <li>但 {@code startScan} / {@code stopScan} <b>零调用方</b>：本工程的 HUD 设备清单
     *       取的是「系统已配对设备」（{@code HudDevice.bonded()}），从不广播扫描——
     *       4.4 上 BLE 设备名常拿不到、靠广播名匹配不可靠，这条路线在实现时就放弃了；</li>
     *   <li>因此本号<b>不是漏接线，是无处可接</b>。给它硬加一个消费方只会给一条死路径
     *       补一个装饰。</li>
     * </ol>
     * <b>保留不删</b>：HUD 的 BLE <b>连接</b>（{@code connectGatt}）仍走本号的兄弟位
     * {@link #FEATURE_HUD_BLE}，而「扫描」这一步将来若要恢复（换设备发现策略），
     * 门槛就是这个号，已经是对的。消费方恢复时必须同时删掉
     * {@code BleHudChannel} 里那段「扫描只能用 startLeScan」的注释依赖，
     * 否则新旧两条扫描路径会并存。
     *
     * <p><b>为什么不顺手删掉 {@code startScan}</b>：删它会连带删 {@code ScanListener}
     * 与 {@code stopScan}（互相引用），那是 40 行公共 API 的删除，属于「清理死代码」的
     * 另一个范畴（本轮 P3-3 只清了零生产调用方的 {@code LocalPlayback}，
     * 因为那是一个整类；这类方法级死代码需要与实际恢复计划绑定，不宜在修 P1 的轮次里动）。
     */
    int FEATURE_BLE_SCAN_MODERN = 2;

    /** API 23+：requestPermissions（低版本用安装时权限）。 */
    int FEATURE_RUNTIME_PERM = 3;

    /**
     * API 26+：{@code NotificationChannel}（低版本用旧式 {@code Notification.Builder}）。
     *
     * 成因是两个通知类（{@code keepalive/KeepAliveNotification} 与
     * {@code lan/LanTransferNotification}）各自内联写了一遍
     * {@code SDK_INT >= VERSION_CODES.O}。两处都改成问本能力之后，门槛只剩一处：
     * 将来若某台车实测通知渠道行为异常、需要单独降档，改这里即可。
     * 业务侧的登记号 1007（{@code FEATURE_NOTIF_GROUP}）同轮<b>已删除</b>——
     * 本工程从未做「通知分组」，那条登记不是「漏接线」而是「无此功能」。
     */
    int FEATURE_NOTIF_CHANNEL = 4;

    /**
     * API 26+：{@code ActivityView} 小窗——<b>本工程未采用这条路线</b>，
     * 真正判「把别的 App 放进卡片」的是 {@link #FEATURE_APP_WIDGET} 的实际消费方
     * {@code pip/EmbedWindowController}（公开接口 {@code setLaunchBounds}）。
     *
     * 逐条查证后的结论是<b>不该接线</b>，原因两条：
     * <ol>
     *   <li>它代表的实现路线（{@code ActivityView}）已在本工程被否决——不在公开 SDK，
     *       要把触摸注入进对方窗口还需 {@code INJECT_EVENTS}（signature 级），
     *       见 {@code pip/IEmbedWindowController} 类注释；</li>
     *   <li>它的门槛（26）与 {@link #FEATURE_APP_WIDGET} 相同，而后者已经承担了
     *       同一件事的门禁。两个号指同一件事、只有一个有人问，正是「台账不等于真相」。</li>
     * </ol>
     * <b>保留而不删</b>：编号是落盘的兼容性标识，且
     * {@code CapabilityGateTest} / {@code RadioAvailabilityTest} 已把它列进
     * 「已登记能力不许撞号」的对照表；删号会让那些守卫失去一档参照。
     * 将来若真用 {@code ActivityView}，消费方直接问本号即可，门槛已经是对的。
     *
     * <p><b>自适应图标同理</b>（{@link #FEATURE_ADAPTIVE_ICON}）：
     * 本工程图标是自绘 PNG（{@code res/mipmap-*dpi/ic_launcher.png}），
     * 没有 {@code res/mipmap-anydpi-v26} 的 {@code <adaptive-icon>} 资源，
     * 因此没有任何运行期代码需要问它。业务侧登记号 1008 同轮<b>已删除</b>。
     */
    int FEATURE_APP_WIDGET = 5;

    /**
     * API 26+：自适应图标（低版本用传统 mipmap）——<b>本工程零资源消费，显式标预留</b>。
     *
     * {@code mipmap-anydpi-v26/ic_launcher.xml}（那个目录整个不存在），
     * manifest 的 {@code android:icon} 指向普通 {@code @mipmap/ic_launcher} PNG。
     * 也就是说「有没有自适应图标」这件事在本工程由资源目录决定，不由代码判断——
     * 补一段 {@code gate.can(FEATURE_ADAPTIVE_ICON)} 只会得到一个谁也不用的布尔。
     *
     * <p>与 {@link #FEATURE_APP_WIDGET} 同一处置：<b>留号、标明预留</b>。
     * 真要做自适应图标时，资源与这一位的消费方要一起补上，那时它会自然变成活门。
     */
    int FEATURE_ADAPTIVE_ICON = 6;

    /** API 21+：BluetoothLeScanner（低版本走 startLeScan）。HUD 外接设备 BLE 推送需此能力。 */
    int FEATURE_HUD_BLE = 7;

    /**
     * API 26+：<b>本工程不做版本判定，只问这一位「能不能进前台服务」</b>。
     *
     * 「API 26+：startForegroundService（低版本用 startService）」，但全工程
     * <b>一次都没有调用过 {@code startForegroundService}</b>——本类的两个消费方
     * （{@code keepalive/KeepAliveService}、{@code lan/LanTransferService}）判完这一位
     * 之后调的都是 {@code Service.startForeground(id, notification)}，那是 API 1 起就有的方法。
     * 结论：这一位的含义是「回落到普通 Service 之前，要不要先试前台」，
     * 不是「能不能用那个新启动方法」。注释改成实现的真相，实现一个字没动。
     *
     * <p><b>为什么门槛仍是 26 而不是 1</b>：{@code startForeground} 本身没有版本门槛，
     * 但它配套的<b>通知渠道</b>（{@code NotificationChannel} / 带渠道 id 的
     * {@code Notification.Builder}）是 26 才有的，而 {@code NotificationChannel} 这个
     * <b>类</b>在低版本上连加载都会失败。所以「能不能安全地进前台」这条整体判断的门槛
     * 落在 26，与 {@link #FEATURE_NOTIF_CHANNEL} 同值但语义不同：前者问「服务能不能提权」，
     * 后者问「通知要不要按渠道模型构造」。
     */
    int FEATURE_FOREGROUND_SERVICE = 8;

    /** API 26+：PictureInPictureMode（低版本改为浮窗或点击直达）。 */
    int FEATURE_PICTURE_IN_PICTURE = 9;

    /**
     * API 19~25：{@code WifiManager.setWifiApEnabled} 反射可开关热点。
     *
     * <p>API 26 起该方法被 {@code ConnectivityManager.startTethering} 取代，
     * 反射拿不到，定时任务里的热点开关按「本车机不支持」置灰提示。
     * 这是少数几个<b>高版本反而不可用</b>的能力，所以不能写成 {@code sdkInt >= xx}。
     */
    int FEATURE_HOTSPOT_TETHER = 10;

    /**
     * API 26+：安装未知来源应用要先声明 {@code REQUEST_INSTALL_PACKAGES}，
     * 并让用户在系统设置里对本应用单独放行。低版本（API 19 ~ 25）是安装时授权，
     * 直接弹系统安装器即可，不需要这一步。
     *
     * <p>只用于引导安装本应用自己的新版本，不安装任何第三方包。
     */
    int FEATURE_INSTALL_PACKAGES_PERM = 11;

    /**
     * API 24+：把文件跨应用共享给系统安装器必须用 {@code content://} URI
     * （{@code FileProvider}），继续传 {@code file://} 会被系统以
     * FileUriExposedException 拒绝。API 19 ~ 23 没有这条限制。
     */
    int FEATURE_FILE_PROVIDER = 12;

    /**
     * API 17+：{@code RenderScript} + {@code ScriptIntrinsicBlur} 可做实时背景模糊。
     *
     * <p>这是 API 19 目标车机上唯一可用的模糊路径，不因「有更新的方案」而跳过。
     * RenderScript 在 API 31 起废弃但仍可用，故本条不设版本上限。
     */
    int FEATURE_BLUR_SCRIPT = 13;

    /**
     * API 21+：系统媒体会话（{@code MediaSessionManager} / {@code MediaController}）可读真实
     * 播放位置与总时长，Dock 进度条因此能真跑。
     *
     * <p><b>为什么单独立一条能力而不是散落写 {@code sdkInt >= 21}</b>：这个判定有三个消费方
     * （进度条、歌词时钟、进度拖动），散写三份就会出现「进度条有真值、歌词还在按时间估算」。
     * 更要紧的是它和 {@link #FEATURE_HOTSPOT_TETHER} 一样<b>不是简单的「越高越好」</b>：
     * 会话里有没有内容取决于播放器报不报、取决于用户有没有给通知使用权，
     * 所以调用方拿到 true 只是「这条路存在」，拿不到会话时仍要按占位降级——
     * 这一条用能力门表达「路通不通」，用返回值表达「这次有没有数据」。
     *
     * 之后<b>刻意留出的空号</b>，`CapabilityGateBlurTest.noDanglingRenderEffectFeature`
     * 钉着「14 号必须落在未登记空隙、一律置灰」。复用空号会静默改变那条守卫的语义，
     * 所以新能力排在它后面。
     */
    int FEATURE_MEDIA_SESSION = 15;

    /**
     * API 19~20：{@code ActivityManager.getRunningTasks(1)} 能读到「此刻前台是哪个任务」。
     *
     * <p><b>这是少数几个「高版本反而不可用」的能力</b>（另一个是
     * {@link #FEATURE_HOTSPOT_TETHER}）：{@code targetSdk} 从 21 起，
     * {@code getRunningTasks} 对第三方只返回调用方自己的任务，所以 API 21 往后这条路就断了。
     * 因此不能写成 {@code sdkInt >= 19}，必须带版本上限。
     *
     * <p><b>它为什么能被零点击授权</b>：{@code GET_TASKS} 在 API 19~20 上是普通权限，
     * 装上即在，不需要用户去系统设置里点任何东西——老车机（CS11，API 19）白拿。
     *
     * {@code CapabilityGateBlurTest.deletedSlotStaysUnused} 钉着它必须仍是空隙；
     * 复用空号会静默改变那条守卫的语义，所以新能力一律往后排。
     */
    int FEATURE_RECENT_TASKS_LEGACY = 16;

    /**
     * API 22+：{@code UsageStatsManager.queryEvents} 能读到最近的前台应用。
     *
     * <p><b>为什么门槛是 22 而不是 21</b>：{@code UsageStatsManager} 类从 API 21 起存在，
     * 但 21 上查询拿不到可信的事件流（该版本是这个接口的初版，实测在车机上返回空表）。
     * 22 起才稳定。于是 <b>API 21 是两种手段都够不着的空档</b>——
     * 那一档不假装能判，探测器如实返回「不可知」。
     *
     * <p><b>这条路要用户授权一次</b>：{@code PACKAGE_USAGE_STATS} 是
     * {@code signature|privileged|appop} 级权限，普通应用装上不算授予，
     * 必须由用户去「设置 → 特殊权限 → 使用情况访问」里点一次。未授权时本能力仍判 true
     * （路存在），但探测器会返回「未授权」这一态——<b>能力门回答「路通不通」，
     * 返回值回答「这次有没有数据」</b>，与 {@link #FEATURE_MEDIA_SESSION} 同一口径。
     */
    int FEATURE_RECENT_TASKS_MODERN = 17;

    /**
     * 版本能力段的最后一个编号。高于它、低于 {@link #FEATURE_CAR_CONTROL} 的值是
     * 未登记的空隙，一律置灰。新增版本能力时改这一处，别在 {@code can()} 里塞 case。
     */
    int FEATURE_VERSION_LAST = FEATURE_RECENT_TASKS_MODERN;

    /**
     *
     * <p><b>为什么不让它进版本段</b>：版本段的判定是「{@code SDK_INT} 够不够」，
     * 而收音机在不在是<b>这台车的事实</b>——同为 API 19 的两台车，一台有、一台没有。
     * 因此它落在版本段之后、{@link #FEATURE_CAR_CONTROL} 之前的「仅探针」区间：
     * {@link CapabilityGate} 对这一段只问 {@code IPlatformProbe}，不比较版本。
     *
     * <p><b>为什么不放进 100 段</b>：100 段是车型档可以收窄的平台能力
     * （{@link CarModelTier#allowsPlatformFeature}），用户选错档会把它们关掉。
     * 收音机服务存在与否是实测事实，不该被一次人工选择改写。
     *
     * <p><b>判定依据</b>：{@code IPlatformProbe.hasRadioService()}——
     * {@code PackageManager} 查 {@code com.ecarx.radio.service} 在不在，启动期一次、
     * 只读缓存。查不到就置灰整个收音机来源，绝不发 {@code bindService} 去碰运气。
     *
     * <p><b>编号 18 的由来</b>：17 是 {@link #FEATURE_RECENT_TASKS_MODERN}（版本段收口），
     * 因此新号从 18 起。
     *
     * 「包在不在」由 {@code data/RadioServiceClient#installed()} 自己查了一遍，
     * 与 {@code IPlatformProbe.hasRadioService()} 是同一件事的两份真相。
     * 现在 {@code music/RadioSourceSwitch#hasRadioService()} 走
     * {@code FeatureAccess.canOpen(FEATURE_RADIO_SOURCE, gate)}——界面置灰与切源放行
     * 落到同一个号上，两次查询的结论不可能再打架。
     */
    int FEATURE_RADIO_SERVICE = 18;

    /**
     * API 26+：申请音频焦点可以用 {@code AudioFocusRequest.Builder}；
     * API 19 ~ 25 必须走旧版 {@code requestAudioFocus(listener, STREAM_MUSIC, AUDIOFOCUS_GAIN)}。
     *
     * <p><b>为什么要单独立一条能力，而不是在播放器里散写 {@code SDK_INT >= 26}</b>：
     * 这条分档有两处消费方——{@code cloud/ExoPlayback} 的播放内核与
     * {@code data/AudioFocusAgent} 的申请 / 释放——散写两份就会出现「申请走新版、
     * 释放还走旧版」，那种半截分支在 API 26+ 上表现为焦点永远释放不掉。
     *
     * <p><b>它不新增任何权限</b>：音频焦点是系统服务的一次调用，不需要 manifest 声明。
     *
     * <p><b>编号 19，且落在版本段之后（不是段内）</b>：
     * 18 已被 {@link #FEATURE_RADIO_SERVICE} 占用，新能力一律往后排、不复用旧号。
     * 而版本段的收口是 {@link #FEATURE_VERSION_LAST}（＝17），<b>它不能上抬到 19</b>——
     * 一上抬，18 就静默落进版本段、被判成「比 {@code SDK_INT}」，收音机来源会在有服务的车上
     * 也无条件置灰（{@code RadioAvailabilityTest.featureNumberSitsBetweenTheTwoSegments}
     * 钉的正是这件事）。所以 19 与 18 同处「版本段与平台段之间的显式判定区」：
     * 18 只问探针，19 只比版本，两条都由 {@link CapabilityGate#can(int)} 显式判，不走段的统一规则。
     */
    int FEATURE_AUDIO_FOCUS_MODERN = 19;

    // ---- 平台特有能力（需 API 版本够 + 接口探测到，见 docs/平台分档架构改造.md §3.3） ----

    /**
     * 820A 车控：空调/胎压/挡位/车门（需 com.ecarx.sdk.vehicle 接口）。
     * 判定依据：API 版本够 + {@code IPlatformProbe.hasEcarxVehicleSdk()} 探测到厂商车控 SDK。
     */
    int FEATURE_CAR_CONTROL = 100;

    /**
     * 仪表投屏：HUD/导航信息投仪表盘（需 com.ecarx.xui.adaptapi 接口）。
     * 判定依据：API 版本够 + {@code IPlatformProbe.hasEcarxXuiAdaptapi()} 探测到仪表投屏接口。
     */
    int FEATURE_DASHBOARD_CAST = 101;

    /**
     * 车机导航快捷：能调起车机导航（广播路径，{@code ecarx.navi.*} 广播覆盖
     * 回家 / 去公司 / 停止导航 / 静音 4 个动作）。
     * 判定依据：API 版本够 + {@code IPlatformProbe.hasNaviBinder()} 用 PackageManager
     * 查到 {@code ecarx.naviservice} 已安装。
     */
    int FEATURE_NAVI_BINDER = 102;

    /**
     * 悬浮窗开放服务：跨应用悬浮窗（需平台侧开放服务接口，E03）。
     * 判定依据：API 版本够 + {@code IPlatformProbe.hasOpenService()} 探测到开放服务。
     *
     * 体检查出它零生产消费，逐条查证：
     * <ol>
     *   <li>「开放服务」是 <b>E03 平台侧向外提供</b>入口的那一侧。本工程<b>是被调用方而不是调用方</b>——我们自己的开放服务
     *       是自建的 {@code com.lykeke.launcher.action.*}（见 {@code desktop/OpenServiceReceiver}），
     *       与它没有任何调用关系；</li>
     *   <li>本工程自己的悬浮能力走的是 {@code WindowManager} 直接加窗
     *       （{@code floatball/} / {@code dockoverlay/} / {@code pip/}），
     *       不需要、也不该依赖别的 App 提供的开放服务；</li>
     *   <li>所以「本车机有没有平台开放服务」这件事，
     *       <b>对本工程的任何功能都没有影响</b>——接一个消费方等于为一个不存在的关系
     *       编一段依赖。</li>
     * </ol>
     * <b>保留不删</b>：它仍在 {@link CarModelTier#allowsPlatformFeature}（E03 档唯一允许的
     * 平台能力）与 {@code IPlatformProbe} 的探测清单里，是「四平台能力矩阵」的一份实测记录；
     * 删掉会让 E03 档变成一项能力都没有，矩阵失真。将来若真要做
     * 「把本工程的动作投给别的开放服务」，那时的消费方就是这个号。
     */
    int FEATURE_OPEN_SERVICE = 103;

    /**
     * {@code android.car} 车控框架（CS11 声明权限，音量控制等）。
     * 判定依据：API 版本够 + {@code IPlatformProbe.hasAndroidCar()} 探测到 android.car 车控框架。
     *
     * 体检查出它零生产消费，逐条查证：
     * <ol>
     *   <li>{@code android.car} 的绝大多数接口要 {@code signature|privileged} 级权限
     *       （{@code CAR_CONTROL_AUDIO_VOLUME} 等），<b>非原厂拿不到</b>。
     *       本工程有平台签名材料（{@code signing/platform/}），但那是为了
     *       「装进车机时不被拒」而不是为了调这些接口——调用需要厂商在 ROM 里
     *       把权限授给本包名，签了名也拿不到；</li>
     *   <li>本工程的车控走的是 OEM 广播 / 反射探测（{@code vehicle/} / {@code climate/} /
     *       {@code tire/}），已在 CSS11 / 820A 上验证可用；</li>
     *   <li>{@code CarService} 的 {@code Car} 对象在 API 19 上即使类存在也拿不到
     *       {@code CAR_SERVICE} binder（{@code getCar} 需要权限）。所以「探测到了类」
     *       与「能用」之间没有因果关系——接一个消费方只会得到一条恒 false 的分支。</li>
     * </ol>
     * <b>保留不删</b>：它和 {@link #FEATURE_OPEN_SERVICE} 一样是四平台矩阵的一份实测记录
     * （CS11 平台声明了 {@code CAR_VENDOR_EXTENSION}，本工程探测它是否存在），
     * 删掉会让「CS11 与 E03 的关键差异」这条调研结论在代码里失去落点。
     */
    int FEATURE_ANDROID_CAR = 104;

    /**
     * API 21+：本机能建虚拟屏（{@code DisplayManager#createVirtualDisplay}）并把内容画上去。
     *
     * <p><b>编号 105，以及为什么它不在 100~104 那一段里</b>：100~104 的判据是
     * 「版本够 <b>且</b> 探针在<b>这台车</b>上探到了厂商接口」——同为 API 26 的两台车，
     * 一台有 820A 车控、一台没有。虚拟屏不是那种东西：它<b>只取决于系统版本</b>，
     * 与厂商接口无关。所以它虽然编号接在 104 后面（编号一律往后排，不复用旧号），
     * 判定上却与 {@link #FEATURE_AUDIO_FOCUS_MODERN} 同一类——由
     * {@link CapabilityGate#can(int)} 显式分支，<b>不进</b> {@code canByPlatform}，
     * 也不受车型档收窄（{@code CarModelGate#isPlatformFeature} 的区间是 100~104）。
     *
     * <p><b>门槛为什么是 21 而不是 19</b>（证据：{@code platforms/android-34/data/api-versions.xml}）：
     * <ul>
     *   <li>{@code VirtualDisplay} 类本身 {@code since="19"}，但 19~20 上只有不带回调的
     *       六参 {@code createVirtualDisplay}；{@code resize(int,int,int)} 与
     *       {@code VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR} 都是 <b>21</b> 才有，
     *       {@code setSurface} 是 20 才有。建出来的屏在 19 上既拿不到状态回调、
     *       也改不了尺寸，接入视图树只能靠猜，等于不可用；</li>
     *   <li>所以 <b>19~20 明确置灰</b>，由 {@code pip/VirtualDisplayTier} 给出
     *       「本机建不了虚拟屏」的人话，界面回退到既有浮窗，不白屏、不崩。</li>
     * </ul>
     *
     * <p><b>「能建屏」不等于「能内嵌他 App」</b>：把 <b>别的应用</b> 的 Activity 摆到虚拟屏上
     * 要 {@code ActivityOptions#setLaunchDisplayId}，那是 <b>26</b> 起
     * （同一份 api-versions.xml：{@code setLaunchDisplayId since="26"}）。
     * 21~25 只能把本工程自己的内容（{@code Presentation}）投到虚拟屏上。
     * 这一层差别<b>不进能力门</b>——能力门只回答「这台车能不能建屏」，
     * 「建了能不能装他 App」由 {@code pip/VirtualDisplayTier} 分三档表达（与
     * {@code FEATURE_RECENT_TASKS_LEGACY} 那种「区间能力」分开处理的理由一致：
     * 一个号只回答一个问题）。
     */
    int FEATURE_VIRTUAL_DISPLAY = 105;

    /**
     *
     * <p><b>这个号回答的是哪件事</b>：本工程自绘底栏的「返回 / 回桌面 / 最近任务 / 息屏」
     * 四个动作，走的是 {@code AccessibilityService#performGlobalAction}（公开 API，
     * 无障碍权限，不是系统签名）。它是<b>公开接口那一路</b>，与本工程既有的
     * {@code floatball/GlobalActionService} 是同一个服务，本号不新增任何服务。
     *
     * <p><b>为什么门槛定 23（派单给定值，如实记在这里）</b>：
     * <ul>
     *   <li>{@code performGlobalAction} 本身自 API 16 起就有，<b>门槛不来自它</b>；</li>
     *   <li>四个动作里「息屏」用的是 {@code GLOBAL_ACTION_LOCK_SCREEN}，那是 <b>28</b> 才有；
     *       低于 28 时 {@code privileged/AccessibilityNavBarHost} 会如实返回「本机没有息屏动作」，
     *       其余三个照常；</li>
     *   <li>「接管系统导航栏窗口」那一档（{@code TYPE_NAVIGATION_BAR_PANEL} / insets 供给）
     *       需要系统签名，<b>不是版本问题</b>，在任何 API 上都判不可用并写清原因。</li>
     * </ul>
     * 因此 23 是派单定的保守下界，含义是「这一档整体（含运行时授权引导）按 23 起开放」。
     * 19~22 档（CS11 安卓车机的下限那一档之外的 19/21/22）由界面置灰，并写明原因；
     * 接入方若实测该档可用，只需把 {@code CapabilityGate#MIN_NAV_BAR_REPLACE} 改小，
     * 号与调用点都不用动。
     *
     * <p><b>编号 106 的位置</b>：与 {@link #FEATURE_VIRTUAL_DISPLAY}（105）同一类——
     * 只比版本、不查厂商接口，因此<b>不进</b> {@code canByPlatform}，
     * 也不受车型档收窄（{@code CarModelGate#isPlatformFeature} 的区间是 100~104）。
     */
    int FEATURE_NAV_BAR_REPLACE = 106;

    /**
     * 主机内嵌：能把第三方应用的界面嵌进本应用显示（需要平台签名的 MANAGE_ACTIVITY_STACKS）。
     *
     * <p><b>它问的是「这台车有没有那把钥匙」，不是「能嵌到多深」</b>：判据只有一条——
     * 注入的 {@code IPlatformProbe#hasHostEmbedPrivilege()} 说本应用真拿到了
     * {@code MANAGE_ACTIVITY_STACKS}（那是 {@code signature|privileged} 级权限，
     * 非平台签名装上去会被系统静默忽略，{@code checkCallingOrSelfPermission} 返回
     * {@code PERMISSION_DENIED}）。版本够不够、显示栈能不能用，由
     * {@link HostEmbedCapability#of(int, boolean, boolean)} 把三件事合成一句人话，
     * 界面只问那一处，不必自己拼条件。
     *
     * <p><b>为什么不判版本、也不进车型段</b>：与 {@link #FEATURE_RADIO_SERVICE} 同一口径——
     * 同为 API 26 的两台车，一台 ROM 用 AOSP 测试密钥构建（本应用签上就能拿特权）、
     * 一台用厂商自有密钥（永远拿不到），这是<b>这台车的事实</b>，不是版本问题。
     * 它也不进 100~104 车型段：用户在车型设置里选错档不该把「能不能嵌」判定改掉。
     * 因此 {@link CapabilityGate#can(int)} 对它走「只问探针」那一条：
     * 探针没注入（null）时一律 false，宁可置灰也不误放行。
     *
     * <p><b>编号为什么是 107</b>：106 是 {@link #FEATURE_NAV_BAR_REPLACE}，新号一律往后排、
     *
     * <p><b>它不进 {@link #FEATURE_VERSION_LAST}</b>：那一段的语义是「只比
     * {@code SDK_INT}」，把一条只看探针的能力放进去会被无条件判成
     * 「{@code sdkInt >= 门槛}」，结果是有特权的车上也永远置灰。
     */
    int FEATURE_HOST_EMBED = 107;

    /**
     * 静默安装：不弹系统安装器，直接由本应用把包装上去（需要平台签名的
     * {@code INSTALL_PACKAGES}）。
     *
     * <p><b>判据只有一条</b>：注入的 {@code IPlatformProbe#hasSilentInstallPrivilege()}
     * 说本应用真拿到了 {@code INSTALL_PACKAGES}（那是 {@code signature|privileged} 级权限，
     * 非平台签名装上去会被系统静默忽略）。与 {@link #FEATURE_HOST_EMBED} 同一路由：
     * 只问探针、不比较版本、不受车型档收窄。
     *
     * <p><b>「有钥匙」≠「这一次装成了」</b>：本号回答「要不要走特权那条路」，
     * 走上去之后每一步（SDK 21+ 的 {@code PackageInstaller} 会话 / SDK 19 的反射
     * {@code installPackage}）都各自兜底，任一失败立刻退回系统安装器那条现有路径。
     * 装前校验（{@code ApkInstallGuard} / {@code ApkIntegrity}）在两条路上<b>都必须先做</b>，
     * 能静默不等于可以不防篡改。
     *
     * <p><b>编号为什么是 108</b>：107 是 {@link #FEATURE_HOST_EMBED}，新号一律往后排、
     */
    int FEATURE_SILENT_INSTALL = 108;

    /**
     * 媒体会话直读：不要求本应用是已启用的通知监听器也能读会话
     * （需要平台签名的 {@code MEDIA_CONTENT_CONTROL}）。
     *
     * <p><b>它回答的是「用哪条授权」，不是「有没有会话」</b>：有这条权限时
     * {@code MediaSessionManager#getActiveSessions} 走 AOSP 的替代授权路径；
     * 没有时走现状的那条（{@code PlayingListener} 的通知使用权）。两条路拿到的
     * 会话内容一样，差别只在「要不要逼车主去系统设置里点一次」。
     *
     * <p><b>它不替代 {@link #FEATURE_MEDIA_SESSION}</b>：那是「这个系统版本有没有
     * {@code android.media.session} 这套类」（21+），本条是「读它要不要通知使用权」。
     * 一个号只回答一个问题，两个都要问，且顺序是先版本后权限。
     *
     * <p>编号 109，路由同 108：只问探针、不比较版本、不受车型档收窄。
     */
    int FEATURE_MEDIA_CONTROL = 109;

    /**
     * 代设默认桌面：本应用替用户把 HOME 指向自己（需要平台签名的
     * {@code SET_PREFERRED_APPLICATIONS}）。
     *
     * <p><b>这个号只决定「要不要试一次」</b>，不保证成功：真去代设之后必须
     * 用 {@code resolveActivity(ACTION_MAIN + CATEGORY_HOME)} 复核一次，
     * 解析到自己才算成。复核不过一律退回既有引导页（系统默认桌面设置页 → HOME chooser
     * → 文字路径三段降级）。
     *
     * <p><b>两条硬红线写在这里，别在实现里\"顺手\"加</b>：
     * <ol>
     *   <li>绝不用 {@code setComponentEnabledSetting(COMPONENT_ENABLED_STATE_DISABLED)}
     *       去禁用别的桌面——那会让用户原来的桌面消失，若我们的也没设上，
     *       用户就落到「一个桌面都没有」的最坏结局；</li>
     *   <li>绝不用 {@code clearPackagePreferredActivities} 清掉用户原来的选择——
     *       那是先把用户的桌面砸掉再指望我们补上，同一类不可逆操作。</li>
     * </ol>
     * 本工程只做「把自己加成首选」，别的桌面保持原样。
     *
     * <p>编号 110，路由同 108：只问探针、不比较版本、不受车型档收窄
     * （API 19 上 {@code replacePreferredActivity} 的签名要反射拿，参数对不上就放弃）。
     */
    int FEATURE_DEFAULT_HOME = 110;

    /**
     * 直接改系统开关：本应用能写 {@code Settings.Global} / {@code Settings.Secure}
     *
     * <p><b>它只决定「要不要走直改那条路」</b>，不保证改得成：真写之后必须回读确认，
     * 回读不是目标值一律按失败处理并给手动路径（见 {@code domain/SystemSwitch#outcomeOf}）。
     *
     * <p><b>拿到它也只改一个键</b>：{@code Settings.Global.ADB_ENABLED}。
     * 其余系统设置一概不碰——派单红线「不许改与本功能无关的系统设置」写在这里，
     * 是因为「有写通道」这件事本身很容易被后人顺手扩用。
     *
     * <p>编号 111，路由同 107/108：只问探针、不比较版本、不受车型档收窄
     * （签名对不对是这台车的事实，与系统版本无关）。
     */
    int FEATURE_SECURE_SETTINGS = 111;

    /**
     *
     * <p><b>与 16 / 17 不是一回事</b>：那两条问的是「本机这一档走哪条手段」
     * （19~20 的 {@code getRunningTasks} / 22+ 的 {@code UsageStatsManager}），
     * 本条问的是「那条手段读不读得到别人」。两条都要成立才有前台包名：
     * 版本够但没钥匙时，{@code getRunningTasks} 只返回调用方自己的任务，
     * 那时候答案不是「前台是别人」而是「不知道」——必须如实返回
     * {@code ForegroundApp#unsupported()}，不许拿自己的包名充数。
     *
     * <p>编号 112，路由同 111：只问探针、不比较版本、不受车型档收窄。
     */
    int FEATURE_REAL_GET_TASKS = 112;

    /**
     *
     * <p><b>它是 normal 级权限</b>，装上即在，不需要平台签名也不需要运行时申请。
     * 所以这一格在绝大多数车机上恒为 true——<b>它不构成功能门槛</b>。
     * 真正的限制是行为上的三条（必须用户明确点、不许自动杀、不许开机杀），
     * 落点在 {@code domain/BackgroundKillPlan}，不在能力门里。
     *
     * <p><b>为什么仍然单列一格</b>：定制 ROM 会把这条从 {@code /system/etc/permissions}
     * 裁掉，届时 {@code checkCallingOrSelfPermission} 返回 {@code DENIED}。
     * 那时界面该说「这台车不放行」，而不是给一个按下去没反应的按钮。
     *
     * <p>编号 113，路由同 111 / 112：只问探针、不比较版本、不受车型档收窄。
     */
    int FEATURE_KILL_BACKGROUND = 113;

    /**
     *
     * <p>{@code signature|privileged} 级，平台签名才授予；拿不到时这一格只能看、
     *
     * <p>编号 114，路由同 113。
     */
    int FEATURE_OFFLINE_CLOCK_TIME = 114;

    /**
     *
     * <p><b>与 114 分开一号</b>：两者在 ROM 上可能只放行其中一个。
     * 合成一格会出现「能改时间不能改时区时，两格一起亮/一起灰」的假话。
     *
     * <p>编号 115，路由同 113。
     */
    int FEATURE_OFFLINE_CLOCK_ZONE = 115;

    /**
     *
     * <p>{@code signature|privileged|development} 级。拿不到时诊断页走现状——
     * 只读本应用自己的落盘日志（{@code domain/LogDumpPolicy} 里那三分支的唯一判据）。
     * <b>它只服务诊断页</b>：不进启动路径、不周期抓、不上传。
     *
     * <p>编号 116，路由同 113。
     */
    int FEATURE_READ_LOGS = 116;

    /**
     *
     * <p><b>实测保护级别</b>（API 35 模拟器，原始读数见
     * {@code docs/平台签名权限取证.md} §8）：
     * {@code prot=signature|role}，即<b>平台签名</b>或 role 持有者二选一。
     * 命中的是 signature 那一半——平台签名可授予，普通签名声明了会被系统静默忽略。
     *
     * <p><b>它回答的是「能不能建一块<b>可信</b>虚拟屏」</b>，不是「能不能建虚拟屏」：
     * 建普通虚拟屏是 {@link #FEATURE_VIRTUAL_DISPLAY}（105，只看版本 21+），
     * 那条路走的是 {@code VIRTUAL_DISPLAY_FLAG_PRESENTATION | OWN_CONTENT_ONLY}，
     * <b>不需要</b>这条权限。本条只决定要不要再加 {@code VIRTUAL_DISPLAY_FLAG_TRUSTED}
     * （那是 {@code @SystemApi}、{@code since=}}{@code 34} 才公开的 1<<10），
     * 加上之后副屏才能显示系统装饰并接收不带用户触摸的输入。
     *
     * <p><b>拿不到时行为一字不变</b>：{@code pip/AndroidVirtualDisplayHost#create}
     * 也不因为「可能拿到」就把 TRUSTED 位硬写进 flags（那会让没签名的包建屏直接失败）。
     *
     * <p>编号 117，路由同 113：只问探针、不比较版本、不受车型档收窄
     * （签名对不对是这台车的事实，与系统版本无关）。
     */
    int FEATURE_TRUSTED_DISPLAY = 117;

    /**
     *
     * <p><b>它问的只有一件事</b>：这台车要不要走「采样背景 + 按距离位移 + RGB 色散」那条路，
     * 还是留在第 160 ~ 202 轮的<b>渐变模拟</b>（{@code ui/GlassSpecularDrawable}，
     * 沿边缘画亮度斜坡、不采背景）。
     *
     * <p><b>为什么门槛是 19（即恒为 true）</b>：{@code drawBitmapMesh} 是 <b>API 1</b> 就有的方法，
     * 硬件加速画布也支持它（AOSP 硬件加速能力表把它列为支持的绘制操作）。
     * 它<b>不是</b>那种「新版本才有的类」——{@code RenderEffect} 要 31、
     * {@code RuntimeShader} 要 33，那两条路在本工程四类车机（最高 28）上一台都跑不了，
     * 而 {@code drawBitmapMesh} 三档全有。因此这一位<b>不构成版本门槛</b>，
     * 它是「这个功能在本工程存在」的登记，用来让调用点统一问一处，而不是散写 {@code SDK_INT}。
     *
     * <p><b>真正的降级不在这里，而在运行时</b>：{@code ui/GlassRefractionStats} 逐帧计时，
     * 连续 8 帧超过单帧预算（默认 16ms）就翻成关闭，此后所有折射绘制恒走渐变模拟。
     * 「能画」与「够快」是两件事，能力门只回答前者——与
     * {@link #FEATURE_MEDIA_SESSION}「能力门回答路通不通、返回值回答这次有没有数据」同一口径。
     *
     * <p><b>内存边界</b>：{@code drawBitmapMesh} 只接受「整张位图 + 网格」，
     * 不接受子矩形，所以每块玻璃都要把自己那块壁纸裁成一张区域位图。
     * 一屏几十块就是几十张。区域位图过大（OOM）时由
     * {@link GlassRefractionDrawable} 按块降级，<b>不 OOM、不白块。</b>
     *
     * <p><b>编号 118</b>：117 是 {@link #FEATURE_TRUSTED_DISPLAY}，新号一律往后排、不复用旧号
     *
     * <p><b>它不进 {@link #FEATURE_VERSION_LAST}</b>：那一段的消费方数量已经很大
     * （{@code CapabilityGateTest} 逐条列举），把一条「恒 true 的登记位」塞进去只会稀释语义。
     * 与 {@link #FEATURE_AUDIO_FOCUS_MODERN}（19）同一处置：落在版本段之后、
     * 由 {@link CapabilityGate#can(int)} 显式判，代码里一眼看得出它比的是什么。
     */
    int FEATURE_GLASS_REFRACTION = 118;

    /**
     * API 21+：系统有没有 {@code policy_control} 这套机制（{@code immersive.*} 策略串）。
     *
     * <p><b>它问的只有一件事</b>：这台车的系统里，{@code Settings.Global.policy_control}
     * 这个键有没有被 WindowManagerService 读取。有，{@code immersive.status} 与
     * {@code immersive.navigation} 这两条设置才可能真的生效；没有，写进去也没人读。
     *
     * <p><b>门槛为什么是 21（实测依据，不是估算）</b>（出处：
     * <ul>
     *   <li><b>API 19（Android 4.4）没有这套机制</b>：该档的 {@code services.odex} 里搜
     *       {@code policy_control} / {@code immersive.status} / {@code ImmersiveModeConfirmation}
     *       <b>全部 0 命中</b>；实测写入 {@code immersive.status=*:} 后回读一致、
     *       但屏顶 26 行像素 RMS 差为 0.000——状态栏纹丝不动，是「写了没人读」的假绿灯；</li>
     *   <li><b>API 22 / 28 实拍真隐藏</b>：同一实验在这两档上状态栏真的消失
     *       （顶部黑条 + 内容顶到 y=0，导航栏仍在）。</li>
     * </ul>
     * 所以 19 关、21 起开，21 就是 {@code Build.VERSION.SDK_INT >= LOLLIPOP}。
     *
     * <p><b>两个开关共用这一道门</b>：「按应用隐藏」（{@code immersive.navigation}）与
     * 「隐藏状态栏」（{@code immersive.status}）是<b>同一根因</b>——同一个机制缺失。
     * 所以 19 档两个开关一起置灰，不分开判。
     *
     * <p><b>真车窗口（不过度承诺）</b>：本条判据是模拟器三档实测（19 / 22 / 28）。
     * 领克 CS11 是 API 19，与 API 19 模拟器同结论<b>是推断，未在真车验证</b>。
     * 若真车 OEM 在 4.4 上自带一套私有机制（能读 {@code policy_control} 或等价能力），
     * 本条会把它判成「没有」而置灰——那时<b>另立一个能力位</b>（走
     * {@link IPlatformProbe} 探测真车事实），不要改本条的门槛去迁就，
     * 等真车取证后再定。
     *
     * <p><b>编号 119</b>：118 是 {@link #FEATURE_GLASS_REFRACTION}，新号一律往后排、
     * 与 18 / 19 / 105 / 106 / 107 同一处置：落在版本段之外，由
     * {@link CapabilityGate#can(int)} 显式判，不进 {@link #FEATURE_VERSION_LAST}。
     */
    int FEATURE_IMMERSIVE_POLICY = 119;

    /**
     * 当前系统是否具备该能力。纯函数，可单测。
     *
     * @param feature {@link #FEATURE_BASE} 等能力常量；未知值返回 false，不抛异常
     */
    boolean can(int feature);

    /**
     * 当前系统版本号。仅供日志与调试，UI 层不得用它做判断。
     */
    int sdkInt();

    /**
     * 能力缺失时给用户的说明文案。已本地化，不含技术术语。
     *
     * @param feature {@link #FEATURE_BASE} 等能力常量；未知值返回通用文案，不抛异常
     */
    String reasonOf(int feature);

    /** 低版本车机上不可用功能的统一提示。 */
    String unsupportedToast();
}
