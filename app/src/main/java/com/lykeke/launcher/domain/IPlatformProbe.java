package com.lykeke.launcher.domain;

/**
 * 平台接口探测器契约。
 *
 * <p>探测厂商车控/仪表/导航接口是否在本车机可用。实现放 data 层（接触系统服务/反射），
 * domain 层的 {@link CapabilityGate} 只调本接口拿结果，不直接碰系统。
 * 见 docs/平台分档架构改造.md §2.2（为什么实现放 data 层）。
 *
 * <p>所有方法都是幂等只读探测，不抛异常（探测失败返回 false，不崩）。
 * 探测结果在 Application.onCreate 里算一次并缓存，之后只读。
 *
 * 编译期 {@code static final boolean[]} 写死「哪个动作能执行」，其中驾驶模式那一条与事实相反
 * （它只写本机设置，压根不碰厂商接口）。现在四个<b>有外部前置条件</b>的动作一律在本接口上
 * 问一句，答不上来就置灰——与能力门 {@code canByPlatform()} 同一套裁决口径。
 * 没有外部条件的五个动作（清除 / 静音 / 切歌 / 回主页）不探测，它们只调平台公开 API。
 *
 * 与常量编号 8 一并删除——那个功能（只压暗本应用窗口）解决不了任何一个真实熄屏场景，
 * 用户已否决。编号 8 只烧不复用，见 {@code ICustomKeyManager.RETIRED_ACTIONS}。
 */
public interface IPlatformProbe {

    /**
     * 探测车控 SDK 候选表是否有一条真能调通（拿到实例）。820A 已验证可用。
     *
     * 那是把一个类名当成了结论。现在由 {@code data/VendorApiResolver} 按候选表
     * 逐个试（表在 {@code data/VendorApiCandidates}，当前 4 条），判据三重：
     * 类在、有 {@code public static get(Context)}、返回非 null。
     * 「能拿到实例即 true」——候选全不通即 false，与改前行为一致（车控置灰）。
     *
     * <p>本接口<b>不复述候选表内容</b>：表只写在 {@code VendorApiCandidates} 一处，
     * 在这里抄一份就多一个会漂移的真相源。
     */
    boolean hasEcarxVehicleSdk();

    /** 车控 SDK 候选表四条全不通：序号为 -1、类名为 null。 */
    int VEHICLE_SDK_NONE = -1;

    /**
     * 命中的是候选表里第几个车控 SDK 入口（0-based，仅诊断页显示用）。
     *
     * <p>与 {@link #hasEcarxVehicleSdk()} 来自<b>同一次探测</b>：{@code true} 时必然是
     * 一个合法序号，{@code false} 时必然是 {@link #VEHICLE_SDK_NONE}。
     * 调用方不必自己判「序号是否越界」。
     *
     * @return 命中的候选序号；候选表四条全不通（或本机压根没探过）返回 {@link #VEHICLE_SDK_NONE}
     */
    int vehicleSdkCandidateIndex();

    /**
     * 命中的车控 SDK 入口类名（仅诊断页显示用）。
     *
     * <p>与 {@link #vehicleSdkCandidateIndex()} 同源，两者要么一起有值，要么一起为空。
     * 只用于把「这台车机走的是哪条候选」写给人看，不参与任何能力判定。
     *
     * @return 命中的候选类名（形如 {@code com.ecarx.sdk.vehicle.VehicleAPI}）；
     *         候选表四条全不通（或本机压根没探过）返回 null
     */
    String vehicleSdkCandidateClassName();
    /** 探测仪表投屏/车型识别接口（com.ecarx.xui.adaptapi）是否可加载。820A 独有。 */
    boolean hasEcarxXuiAdaptapi();

    /** 探测 android.car.Car 车控框架是否可用。CS11 声明车控权限。 */
    boolean hasAndroidCar();

    /** 探测能否调起车机导航（PackageManager 查 ecarx.naviservice 包是否安装）。 */
    boolean hasNaviBinder();

    /** 探测悬浮窗开放服务是否可用（E03 平台能力）。 */
    boolean hasOpenService();

    /**
     *
     * <p><b>判据只有一条</b>：{@code PackageManager} 查得到
     * {@code com.ecarx.radio.service} 这个包。查不到就是这台车没有它——
     * 本工程<b>不</b>发 {@code bindService} 去试探（绑失败了也证明不了什么，
     * 只会在系统日志里留一串失败记录并唤醒一个本不该起的进程）。
     *
     * <p><b>「包在」不等于「调得动」</b>：能力门回答的是「这条来源能不能出现在界面上」，
     * 真正「这次能不能控」由 {@code radio/RadioAvailability} 按
     * 「包在 + 绑上了 + 描述符对得上」三件事另行判定。两者不可互相顶替：
     * 包在但绑不上时，界面该显示「正在连接」，而不是把来源片整个拿掉。
     *
     * <p>启动期算一次、只读缓存，与其他探测同一口径。
     */
    boolean hasRadioService();

    /**
     *
     * <p><b>判据只有一条</b>：{@code checkCallingOrSelfPermission} 说这条权限被授予了。
     * 它是 {@code signature|privileged} 级，清单里声明了也不会自动拿到——
     * <b>请求与授予是两件事</b>：普通签名的包把这条写进 manifest，系统静默忽略，
     * 查询返回 {@code PERMISSION_DENIED}。所以「清单里有」不能当判据，
     * 「查得到授予」才是。
     *
     * <p><b>「有权限」不等于「能用」</b>：能力门回答「这台车有没有那把钥匙」，
     * 真正「这一次能不能把界面摆上去」由 {@code data/PrivilegedEmbedder} 的每一步
     * 各自兜底（建屏 / 挂 surface / 按 displayId 启动，三处任一失败即回落整屏）。
     * 两者不可互相顶替：有权限但显示栈被裁掉时，界面该显示「这台车做不到」，
     * 而不是把「已内嵌」标记点亮。
     *
     * <p>启动期算一次、只读缓存，与其他探测同一口径。
     *
     * <p><b>为什么给一个默认实现</b>：回答不了这个问题的实现（测试替身、为本次探测
     * 短命的桩）一律收紧成 {@code false}——「没有权限」是所有降级路径里最安全的一档
     * （界面置灰 + 整屏打开）。这与 {@code data/IHvacWriteChannel#hasMethod(int)} 的
     * 处置同一口径：{@code false} 不会误放行，只会少点亮一个功能。
     * 生产实现 {@code PlatformProbeImpl} 必然覆写它，并由
     * {@code PlatformProbeImplTest} 钉住「{@code unsupported()} 与 {@code create(null)}
     * 在这条能力位上一致」。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasHostEmbedPrivilege() {
        return false;
    }


    /**
     * 本应用是否真拿到了 {@code INSTALL_PACKAGES}（静默安装用）。
     *
     * <p><b>它是 {@code signature|privileged} 级</b>，与 {@link #hasHostEmbedPrivilege()}
     * 同一处置：清单里写了不算数，只有 {@code checkCallingOrSelfPermission} 说已授予才算。
     * 普通签名的包声明后系统静默忽略，查询返回 {@code PERMISSION_DENIED}。
     *
     * <p><b>「有权限」不等于「装得上」</b>：本条回答「这台车有没有那把钥匙」，
     * 「这一次装没装成」由 {@code update/SilentInstaller} 每一步各自兜底
     * （建会话 / 写包 / 提交，任一失败即退回系统安装器）。两者不可互相顶替。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasSilentInstallPrivilege() {
        return false;
    }

    /**
     * 本应用是否真拿到了 {@code MEDIA_CONTENT_CONTROL}（媒体会话直读用）。
     *
     * <p>有它时 {@code MediaSessionManager#getActiveSessions} 不需要「通知使用权」也能读到会话，
     * 也就不必逼车主去系统设置里打开一个老车机上常常找不到的入口。
     * 没有它时走的是现状：要求本应用是已启用的通知监听器。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasMediaControlPrivilege() {
        return false;
    }

    /**
     * 本应用是否真拿到了 {@code SET_PREFERRED_APPLICATIONS}（代设默认桌面用）。
     *
     * <p><b>只读事实，不代表\"敢用\"</b>：拿到它只说明 {@code replacePreferredActivity}
     * 这类调用不会被权限拦下；真去代设时由
     * {@code data/HomeSettingsLauncher#setAsDefaultHome} 调用后<b>用解析结果复核</b>，
     * 复核不过一律退回既有引导页。本工程<b>不做</b>禁用别的桌面、也不清用户原来的选择。
     *
     * <p>顺带说明：{@code CHANGE_COMPONENT_ENABLED_STATE} 虽然也能在这一档拿到，
     * 但本工程<b>不声明、不使用</b>它——那条权限唯一能做的事在本工程里正好是被禁止的那两件事。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasDefaultHomePrivilege() {
        return false;
    }


    /**
     * 本应用是否真拿到了 {@code WRITE_SECURE_SETTINGS}（直接改系统开关用）。
     *
     * <p><b>它是 {@code signature|privileged|development|installer|role} 级</b>
     * （真机 {@code dumpsys package permissions} 实测，见 {@code docs/平台签名权限取证.md}）。
     * 注意其中的 {@code development} 与 {@code installer} 两项：ADB 用
     * {@code pm grant} 下发的包会走 {@code development} 分支，第三方安装器走
     * {@code installer} 分支——都不是本工程的路径，所以真正的判据仍是
     * 「查得到授予」，不是「清单里有」。
     *
     * <p><b>拿到它也不等于敢改</b>：真正写的时候只碰
     * {@code Settings.Global.ADB_ENABLED} 这一个键（见 {@code data/SettingsSwitchWriter}），
     * 且每次写完必须回读确认。本方法只回答「这台车的 ROM 信不信任本应用」。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasSecureSettingsPrivilege() {
        return false;
    }

    /**
     * 本应用是否真拿到了 {@code REAL_GET_TASKS}（读「此刻前台是哪个包」用）。
     *
     * <p><b>它为什么单列一条</b>：{@code GET_TASKS} 是普通权限，装上即在，但它从 API 21 起
     * 对第三方只返回<b>调用方自己</b>的任务——真正决定「能不能读别人」的是系统内部那条
     * {@code REAL_GET_TASKS}（{@code signature|privileged}）。所以本工程的探测顺序是：
     * 先看版本（19~20 走老手段），版本过了再看这条钥匙（21+ 只有拿到它才有意义）。
     *
     * <p><b>它只用于显隐判断</b>：返回球什么时候出现、悬浮 Dock 要不要让位。
     * 不记账、不上报、不落盘——派单硬要求「这份能力只用于显隐判断」。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasRealGetTasksPrivilege() {
        return false;
    }


    /**
     *
     * <p><b>它是普通权限，装上即在</b>（{@code normal} 级，不需要平台签名，也不需要
     * 运行时申请）。所以这里「查得到授予」在绝大多数车机上都会是 true——
     * 它<b>不是</b>这一功能的门槛。真正的门槛是派单红线那条：
     * <b>必须用户明确点了才执行，不许自动杀、不许开机杀</b>，
     * 落点是 {@code domain/BackgroundKillPlan}（可杀清单 + 二次确认）与
     * {@code data/BackgroundKiller}（唯一执行口，只有 {@code killChosen} 一个写方法，
     * 并且只杀用户在这次清单里勾上的那几个包）。
     *
     * <p><b>为什么普通权限也要探测</b>：个别车机 ROM 会把这条从
     * {@code /system/etc/permissions} 里裁掉（定制固件常见做法），此时查询返回
     * {@code DENIED}，界面该如实说「这台车不放行」而不是按下去没反应。
     * 与 123/124 那五条同一判据：清单里有不算数，查得到授予才算。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasKillBackgroundPrivilege() {
        return false;
    }

    /**
     *
     * <p><b>它是 {@code signature|privileged} 级</b>：普通签名的包声明了会被系统静默忽略，
     * 查询返回 {@code PERMISSION_DENIED}。授予时才能调
     * {@code AlarmManager#setTime}，见 {@code data/SystemClockWriter}。
     *
     * <p><b>「有权限」不等于「改成功」</b>：{@code setTime} 之后必须回读
     * {@code System.currentTimeMillis()} 与目标比一次，差值在容差内才算成
     * （判定在 {@code domain/ClockAdjust#outcomeOf}，五档结局与 {@code SystemSwitch} 同构）。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasSetTimePrivilege() {
        return false;
    }

    /**
     *
     * <p><b>它是 {@code signature|privileged} 级</b>，与 {@link #hasSetTimePrivilege()}
     * 同一处置、同一降级路径。它<b>单独一条</b>而不是与时区合成一条，
     * 是因为两者在 ROM 上可能只放行其中一个：能改时区不能改时间时，
     * 界面必须只点亮能改的那一格，不能一起灰也不能一起亮。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasSetTimeZonePrivilege() {
        return false;
    }

    /**
     *
     * <p><b>它是 {@code signature|privileged|development} 级</b>。拿到时诊断页可以
     * 直接读 {@code logcat} 的 {@code -d} 快照；拿不到就走现状——
     * 本应用自己的 {@code log.FileLogger} 落盘文件，行为一字不变。
     *
     * <p><b>它只给诊断页</b>：不进启动路径、不周期抓、不上传。
     * 这三条写在 {@code domain/LogDumpPolicy} 里，并由单测钉住
     * 「{@code LauncherApp} 与启动路径上的类都不引用它」。
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasReadLogsPrivilege() {
        return false;
    }

    /**
     *
     * <p><b>实测保护级别 {@code signature|role}</b>（API 35 模拟器原始读数：
     * {@code prot=signature|role}，见 {@code docs/平台签名权限取证.md} §8）。
     * 命中 signature 那一半：平台签名即可授予；普通签名声明了会被系统静默忽略，
     * 查询返回 {@code PERMISSION_DENIED}。
     *
     * <p><b>它不管「能不能建屏」</b>：建普通虚拟屏只要版本 21+（能力 105），
     * 与这条权限无关。本条只决定要不要往 {@code createVirtualDisplay} 的 flags 里
     * 加第十位的 {@code VIRTUAL_DISPLAY_FLAG_TRUSTED}——那里加上之后
     * 副屏才被系统当作可信显示（显示系统装饰、接收不带用户触摸的输入）。
     *
     *
     * @return true 仅当系统明确说这条权限已授予本应用
     */
    default boolean hasTrustedDisplayPrivilege() {
        return false;
    }


    /**
     * 探测 360 环视能否真的拉起。
     *
     * <p>判据与执行路径一一对应：执行侧先找环视应用的启动入口，找不到再发拉起广播。
     * 因此探测侧同样两重——任一环视包有启动入口，或任一组件接住拉起广播，才算可用。
     */
    boolean canToggle360Camera();

    /** 探测系统里有没有应用响应 {@code ACTION_VOICE_COMMAND}（问 PackageManager，不写死包名）。 */
    boolean canVoiceCommand();

    /** 探测驾驶模式开关能否生效：它只依赖本机设置存储，能拿到应用私有配置即可用。 */
    boolean canDriveMode();

    /** 本机的导航投屏一个都收不到：既没有高德广播接收方，也没有可下发的投屏开关。 */
    int NAVI_CAST_NONE = 0;

    /** 只能收：高德导航广播收得到，但本工程没有下发投屏开关的入口。 */
    int NAVI_CAST_READ_ONLY = 1;

    /** 能收也能下发：存在一条真实的投屏开关出口。 */
    int NAVI_CAST_SWITCHABLE = 2;

    /**
     * 探测导航投屏的出口等级。
     *
     * <p>为什么返回等级而不是布尔：置灰理由必须具体。{@link #NAVI_CAST_NONE}
     * 与 {@link #NAVI_CAST_READ_ONLY} 在界面上是两句不同的话——
     * 「本机收不到导航广播」和「只读订阅、没有下发口」不是一回事。
     *
     * @return {@link #NAVI_CAST_NONE} / {@link #NAVI_CAST_READ_ONLY} / {@link #NAVI_CAST_SWITCHABLE}
     */
    int naviCastOutlet();

    // ---------------- 仅日志/提示用 ----------------

    /**
     * 车型识别（仅日志/提示用，不参与能力判定逻辑）。
     *
     * @return 识别到的车型字符串，识别不到返回 "unknown"
     */
    String vehicleType();

    /**
     * 推断的平台类型（仅日志/用户提示用，不参与能力判定逻辑）。
     * 判定逻辑只看接口探测结果，不看平台名。
     */
    PlatformType platformType();
}
