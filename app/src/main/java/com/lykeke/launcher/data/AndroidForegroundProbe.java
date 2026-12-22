package com.lykeke.launcher.data;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;

import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IForegroundProbe;
import com.lykeke.launcher.log.AppLog;

import java.util.List;

/**
 * 「此刻前台是哪个应用」的唯一探测实现（数据与平台层）。
 *
 * <hr>
 * <p><b>全工程只许有这一份</b>：派单要求 #39 Dock 按包名隐藏、#30 返回球智能显隐、
 * 授权引导三条功能共用同一个探测器。这条由 {@code ForegroundProbeGuardTest} 静态钉住——
 * 主源码树里出现 {@code getRunningTasks} / {@code UsageStatsManager} 的文件
 * <b>只能是被白名单点名的那一个</b>（就是本类），别的文件出现即判失败。
 * 所以本类里的方法都尽量私有一层：外面不要抄第二份。
 *
 * <hr>
 * <p><b>三档版本，两条手段，中间有一个空档</b>
 *
 * <table border="1">
 *   <caption>手段与版本</caption>
 *   <tr><th>版本</th><th>手段</th><th>权限</th><th>要用户授权吗</th></tr>
 *   <tr><td>API 19~20</td><td>{@code ActivityManager.getRunningTasks(1)}</td>
 *       <td>{@code GET_TASKS}（普通权限）</td><td><b>不要</b>，装上即在</td></tr>
 *   <tr><td><b>API 21</b></td><td colspan="3"><b>无可用手段</b>——{@code getRunningTasks}
 *       自 21 起对第三方只返回调用方自己的任务；使用统计那一档的门槛是 22。
 *       这一档如实返回 {@link ForegroundApp#unsupported()}，<b>不假装能判</b>。</td></tr>
 *   <tr><td>API 22+</td><td>{@code UsageStatsManager.queryEvents}</td>
 *       <td>{@code PACKAGE_USAGE_STATS}（appop 级）</td>
 *       <td><b>要</b>，去系统设置里点一次「使用情况访问」</td></tr>
 * </table>
 *
 * （{@code FEATURE_REAL_GET_TASKS}）。原来 21 那一档被判成「无可用手段」，
 * 依据是 {@code GET_TASKS} 自 21 起只能读到自己的任务。但系统内部另有一条
 * {@code REAL_GET_TASKS}（{@code signature|privileged}），拿到它的应用
 * {@code getRunningTasks(1)} 读得到别人的任务——真机 {@code dumpsys package permissions}
 * 实测这条的级别就是 {@code signature|privileged}，平台签名命中 signature 分支。
 * 所以现在的判定多一层：
 * <ol>
 *   <li>版本落在 19~20 → 老手段，不需要额外钥匙（普通权限装上即在）；</li>
 *   <li>版本 ≥ 21 <b>且</b> 拿到 {@code REAL_GET_TASKS} → 同样走 {@code getRunningTasks(1)}，
 *       这一档变成可用；</li>
 *   <li>版本 ≥ 22 且没拿到钥匙 → 使用统计那条（要用户在系统设置里点一次）；</li>
 *   <li>版本 21 且没拿到钥匙 → 仍然如实不可知，<b>不假装能判</b>。</li>
 * </ol>
 *
 * <p><b>为什么「有钥匙」这一档还要复核结果</b>：规矩是「不许猜」——拿不到就返回「不知道」。
 * 即便能力门说有钥匙，也可能出现「声明了但被系统静默忽略」的固件，那时
 * {@code getRunningTasks(1)} 返回的列表里只有本应用自己。所以拿到结果之后还要看
 * <b>返回的包名是不是本应用</b>：是的话说明这条通道其实读不到别人，
 * 如实返回 {@link ForegroundApp#unsupported()}，而不是把「我自己」当成前台应用报上去
 * （那会让 Dock 在导航上不隐藏、在桌面上反而隐藏，比不做更糟）。
 *
 * <hr>
 * <p><b>性能：谁都不许被高频调</b>
 *
 * <p>{@code queryEvents} 要跨进程查一次系统使用统计库，API 19 的 {@code getRunningTasks}
 * 也要过一次 ActivityManager，两者在老车机上都不是「随手调」的量级。
 * 因此本类<b>自己节流</b>（{@link IForegroundProbe#MIN_QUERY_INTERVAL_MS}）：
 * 距上次真实查询不足 1 秒时，直接返回上一次的结果，一次系统调用都不做。
 *
 * <p>调用方的节拍因此可以更快（工程里确有 500ms 的节拍源），查询不会跟着翻倍——
 * 这就是「不许高频轮询」的具体落法：<b>节拍归调用方，节流归探测器，两件事都只写一处</b>。
 * 全部消费方都<b>不做</b>外层缓存，否则两处节流会出现「谁的窗口先到听谁的」。
 *
 * <p><b>时间源用 {@link SystemClock#elapsedRealtime()}</b>：车机会在点火时校时，
 * {@code System.currentTimeMillis()} 会跳，拿它算间隔可能出现「间隔为负，永远在窗口内」
 * 或者「间隔突然很大」。开机计时单调，是这种限流该用的钟。
 *
 * <hr>
 * <p><b>授权判定用 {@code AppOpsManager}，不用 {@code checkCallingOrSelfPermission}</b>：
 * {@code PACKAGE_USAGE_STATS} 的 protectionLevel 是 {@code signature|privileged|appop}，
 * 普通应用在 manifest 里声明它之后，{@code checkPermission} 的结果并不可靠
 * （声明即被视为「有这条权限」，但实际能不能读是 appop 说了算）。
 * 唯一可信的判据是 {@code AppOpsManager.OPSTR_GET_USAGE_STATS} 的 mode 是否为
 * {@code MODE_ALLOWED}——这正是系统设置里那个开关真正写下的东西。
 *
 * <p><b>钥匙那一条相反，要问能力门</b>：{@code REAL_GET_TASKS} 没有 appop 那一层，
 * 授予与否就是 {@code checkPermission} 的结论；而能力门是全工程问这件事的唯一入口
 * （判据在 {@code PlatformProbeImpl} 一处）。在这里再查一遍会出现「探测页说没授权、
 * 这里却在读」的分叉。
 */
public final class AndroidForegroundProbe implements IForegroundProbe {

    private static final String TAG = "ForegroundProbe";

    /**
     * 使用统计事件流的回看窗口（毫秒）。
     *
     * <p>取 60 秒是因为：我们只要「<b>最近一次</b>活动是前台还是退到后台」这一个事实。
     * 窗口太短（几秒）会在用户停留在一个应用里不动时取不到事件，退化成「这次没查到」；
     * 太长（几小时）会把几万条事件全拉回内存，在 API 22 的老车机上是一次明显的卡顿。
     * 60 秒足够覆盖「停在导航界面上不动几分钟，然后切走」这种真实场景里的最后一跳。
     */
    private static final long EVENT_LOOKBACK_MS = 60_000L;

    /**
     * 回看窗口内单次遍历的事件上限。
     *
     * <p>{@code UsageEvents.getNextEvent} 是逐条游标，事件再多也只遍历到这里就停——
     * 不是为了「取前 N 条」，是为了在异常的系统实现上给一次死循环兜底
     * （某些车机固件的事件流有重复投递的毛病）。
     */
    private static final int MAX_EVENTS_SCAN = 2000;

    /** 老式手段的版本区间（与 {@code ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY} 同一口径）。 */
    private static final int MIN_LEGACY = 19;
    private static final int MAX_LEGACY_EXCLUSIVE = 21;

    /** 使用统计那一档的版本门槛（与 {@code ICapabilityGate.FEATURE_RECENT_TASKS_MODERN} 同一口径）。 */
    private static final int MIN_MODERN = 22;

    /**
     *
     * <p>取 21 而不是 19：19~20 本来就不需要钥匙，那一档走 {@link #legacyPath}；
     * 21 才是「没有钥匙就什么都读不到」的那一档，也正是这条补上的缺口。
     */
    private static final int MIN_KEY_PATH = 21;

    /**
     * {@code AppOpsManager.unsafeCheckOpNoThrow} 可用的最低版本。
     *
     * <p>API 29 起 {@code checkOpNoThrow} 被标记为「可能抛」的旧接口，官方建议改用
     * {@code unsafeCheckOpNoThrow}；低于 29 的版本没有后者，只能走旧的。
     */
    private static final int MIN_UNSAFE_CHECK_OP = 29;

    private final Context appContext;

    /** 本机能力档，构造时算一次（只是版本号比较，不碰任何系统服务）。 */
    private final boolean legacyPath;

    private final boolean modernPath;

    /**
     *
     * <p>构造时问一次能力门（判据在 {@code PlatformProbeImpl} 一处）；
     * 能力门没装好时按「没有」处理——退回既有行为，不会多读一次别人的任务。
     */
    private final boolean keyPath;

    /** 上一次真实查询的结果；节流窗口内直接返它。 */
    private ForegroundApp last;

    /** 上一次真实查询的时刻（{@link SystemClock#elapsedRealtime()}）。 */
    private long lastQueryAt;

    /**
     * @param context 任意 Context；为 null 时所有查询返回 {@link ForegroundApp#unknown()}
     */
    public AndroidForegroundProbe(Context context) {
        Context app = context != null ? context.getApplicationContext() : null;
        this.appContext = app != null ? app : context;
        int sdk = android.os.Build.VERSION.SDK_INT;
        // 本类是平台适配层：Build.VERSION.SDK_INT 的直读只允许落在能力门与本层
        // （项目约定 §4「版本分档口径裁决」），业务层拿不到这个 int。
        this.legacyPath = sdk >= MIN_LEGACY && sdk < MAX_LEGACY_EXCLUSIVE;
        this.modernPath = sdk >= MIN_MODERN;
        this.keyPath = sdk >= MIN_KEY_PATH && hasRealGetTasksKey();
        this.last = legacyPath || modernPath || keyPath
                ? ForegroundApp.unknown() : ForegroundApp.unsupported();
        this.lastQueryAt = 0L;
    }

    // ---------------- IForegroundProbe ----------------

    @Override
    public ForegroundApp current() {
        if (appContext == null || (!legacyPath && !modernPath && !keyPath)) {
            return ForegroundApp.unsupported();
        }
        if (needsUserGrant() && !hasUsageAccess()) {
            // 没授权：不动节流窗口，用户刚在系统设置里点完授权，下一次调用就该立刻生效
            return ForegroundApp.notAuthorized();
        }
        long now = SystemClock.elapsedRealtime();
        if (last != null && now - lastQueryAt < IForegroundProbe.MIN_QUERY_INTERVAL_MS) {
            return last;
        }
        lastQueryAt = now;
        last = query();
        return last;
    }

    /**
     * 本机是不是「只能靠用户去系统设置里点一次」才能判。
     *
     * <p>三种情况都不用用户点：19~20 的老手段（普通权限装上即在）、
     * 21+ 已拿到 {@code REAL_GET_TASKS}、以及本机这一档根本没手段。
     * 只有「版本到 22 了、没有钥匙」时才需要那一次授权。
     */
    private boolean needsUserGrant() {
        return modernPath && !legacyPath && !keyPath;
    }

    @Override
    public boolean isSupported() {
        return appContext != null && (legacyPath || modernPath || keyPath);
    }

    @Override
    public boolean needsAuthorization() {
        return needsUserGrant();
    }

    // ---------------- 走哪条手段 ----------------

    /**
     * 按本机这一档挑一条手段，读到就返回，读不到按下面三条依次退。
     *
     * <p><b>顺序不能反</b>：有钥匙时先走 {@code getRunningTasks(1)}——它是一次直接的
     * 任务栈查询，不像 {@code queryEvents} 要跨进程扫一段事件流。所以钥匙档优先。
     *
     * <p><b>钥匙档失败时一律退回既有行为</b>：22+ 退使用统计、21 退「不知道」。
     */
    private ForegroundApp query() {
        if (keyPath) {
            ForegroundApp viaKey = queryLegacy();
            if (viaKey.isKnown() && !isSelf(viaKey.packageName())) {
                return viaKey;
            }
            // 读到的是自己（或什么都没读到）：说明这条通道其实读不到别人，不能拿自己充数
        } else if (legacyPath) {
            return queryLegacy();
        }
        if (modernPath) {
            ForegroundApp modern = queryModern();
            if (modern.state() == ForegroundApp.NOT_AUTHORIZED && keyPath) {
                // 有签名钥匙却要说「还没授权」是自相矛盾：这一拍就当没查到，下一拍重试
                return ForegroundApp.unknown();
            }
            return modern;
        }
        return ForegroundApp.unknown();
    }

    /**
     * 这个包名是不是本应用自己。
     *
     * <p>{@code getRunningTasks(1)} 在没真拿到 {@code REAL_GET_TASKS} 的机器上只返回
     * 本应用自己的任务。把「我自己」当成「前台应用」报上去会让 Dock 在导航上不隐藏、
     * 在桌面上反而隐藏——比不做更糟。所以这一条要在用之前判掉。
     *
     * @param packageName 任务栈顶的包名
     * @return true 表示就是本应用
     */
    private boolean isSelf(String packageName) {
        String own = appContext == null ? null : appContext.getPackageName();
        return own != null && own.equals(packageName);
    }

    /**
     *
     * <p>问能力门而不是自己查权限：判据只有 {@code IPlatformProbe} 一处。
     * 能力门拿不到（极端情况下类初始化失败）时按「没有」处理——退回既有行为。
     */
    private static boolean hasRealGetTasksKey() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_REAL_GET_TASKS);
        } catch (RuntimeException broken) {
            AppLog.w(TAG, "能力门不可用，按没有前台识别授权处理");
            return false;
        }
    }

    // ---------------- 老式手段（API 19~20） ----------------

    /**
     * {@code getRunningTasks(1)}：拿任务栈最上面那一个的顶层 Activity 包名。
     *
     * <p><b>只要 1 条</b>：我们要的是「最上面那个」，多取等于多读别人的任务信息。
     * 车机上这条尤其重要——没有理由把用户开过的应用清单读进内存。
     *
     * <p><b>三类降级都在这里</b>：安全异常（没拿到 {@code GET_TASKS}）→ 未授权；
     * 其余异常与空表 → 这次没查到。都记一条脱敏日志（只写异常类名，不写包名）。
     */
    private ForegroundApp queryLegacy() {
        try {
            ActivityManager am =
                    (ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return ForegroundApp.unsupported();
            }
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty() || tasks.get(0) == null) {
                return ForegroundApp.unknown();
            }
            ActivityManager.RunningTaskInfo top = tasks.get(0);
            if (top.topActivity != null) {
                return ForegroundApp.known(top.topActivity.getPackageName());
            }
            if (top.baseActivity != null) {
                return ForegroundApp.known(top.baseActivity.getPackageName());
            }
            return ForegroundApp.unknown();
        } catch (SecurityException e) {
            logOnce("legacy denied:" + e.getClass().getSimpleName());
            return ForegroundApp.notAuthorized();
        } catch (RuntimeException e) {
            logOnce("legacy failed:" + e.getClass().getSimpleName());
            return ForegroundApp.unknown();
        }
    }

    // ---------------- 现代手段（API 22+） ----------------

    /**
     * {@code queryEvents}：取回看窗口内<b>最后一条</b>「进入前台 / 退到后台」事件。
     *
     * <p><b>为什么看「最后一条」就够</b>：我们把「前台是谁」定义为「最近一次
     * 进入前台且之后没有再退到后台的那个包」。逐条扫窗口内的
     * {@code MOVE_TO_FOREGROUND}/{@code MOVE_TO_BACKGROUND}（22~28）与
     * {@code ACTIVITY_RESUMED}/{@code ACTIVITY_PAUSED}（29+ 的改名），
     * 按时间顺序走到最后，{@code current} 就是答案；最后一条是「退到后台」时
     * 说明屏幕已经被收回桌面，那时前台其实是本应用自己，如实报未知即可
     * ——让调用方按「不判」处理，比报一个错误的包名安全。
     *
     * <p><b>不用 {@code queryUsageStats} 的原因</b>：那个接口返回的是按包聚合的
     * 「最近使用时刻」，同一个包里所有 Activity 混在一起，判不出「现在」。
     * 事件流才有先后顺序。
     */
    private ForegroundApp queryModern() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            // UsageStatsManager 在 API 21 以下不存在；低版本由调用方走 queryLegacy
            return ForegroundApp.unsupported();
        }
        try {
            UsageStatsManager usm = (UsageStatsManager) appContext
                    .getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) {
                return ForegroundApp.unsupported();
            }
            long now = System.currentTimeMillis();
            // 事件流怎么走由隔离宿主负责（UsageEvents 是 since-21，留在本类里
            // API 19 的 Dalvik 会打 Could not find class / VFY 警告，见 UsageEventsApi21 注释）。
            String foreground = UsageEventsApi21.scan(
                    usm.queryEvents(now - EVENT_LOOKBACK_MS, now), MAX_EVENTS_SCAN);
            return foreground == null ? ForegroundApp.unknown()
                    : ForegroundApp.known(foreground);
        } catch (SecurityException e) {
            logOnce("modern denied:" + e.getClass().getSimpleName());
            return ForegroundApp.notAuthorized();
        } catch (RuntimeException e) {
            logOnce("modern failed:" + e.getClass().getSimpleName());
            return ForegroundApp.unknown();
        }
    }

    // ---------------- 授权 ----------------

    /**
     * 本机是否已授予「使用情况访问」。
     *
     * <p>判据是 {@code AppOpsManager.OPSTR_GET_USAGE_STATS} 的 mode
     * （{@code MODE_ALLOWED} 才算有）。读不到 / 抛异常一律按「没授权」处理：
     * 宁可多给一条引导，也不能在没权限时硬查一次然后崩掉。
     *
     * @return true 表示已授权
     */
    private boolean hasUsageAccess() {
        try {
            AppOpsManager ops =
                    (AppOpsManager) appContext.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) {
                return false;
            }
            int uid = Process.myUid();
            String pkg = appContext.getPackageName();
            int mode;
            if (android.os.Build.VERSION.SDK_INT >= MIN_UNSAFE_CHECK_OP) {
                mode = ops.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS, uid, pkg);
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, uid, pkg);
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 只记一条脱敏日志：类名之外不写任何内容（不写包名、不写用户数据）。 */
    private static void logOnce(String detail) {
        AppLog.w(TAG, detail);
    }
}
