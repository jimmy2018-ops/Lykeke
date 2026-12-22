package com.lykeke.launcher.dockoverlay;

import android.content.Context;

import com.lykeke.launcher.data.NavPolicySettings;
import com.lykeke.launcher.data.WriteSettingsAccess;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.StatusBarHideSettings;
import com.lykeke.launcher.domain.StatusBarImmersiveSwitch;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <hr>
 * <p><b>它只做四件接线的事</b>，一条判定都不写：
 * <ol>
 *   <li>{@link #sync(Context)} —— 还账 → 按开关写入或还原（那是
 *       {@link StatusBarImmersiveSwitch#sync()} 的职责）；</li>
 *   <li>{@link #restore(Context)} —— 无条件还原；</li>
 *   <li>{@link #mode(Context)} / {@link #isUnavailable(Context)} —— 给设置页那一句实话；</li>
 *       {@code policy_control} 机制门，21+）。</li>
 * </ol>
 *
 * <hr>
 * <p><b>与 {@link NavImmersiveWiring} 的关系：同一套机制，两条独立条目</b>
 *
 * <p>两者都写 {@code Settings.Global.policy_control}，都由
 * {@code domain/PolicyControlJournal} 记账、都靠 {@code domain/NavImmersivePolicy} 拼串。
 * 差别只有三处：<b>键名</b>（{@code immersive.status} 对 {@code immersive.navigation}）、
 * <b>落盘配置</b>（{@link StatusBarHideSettings} 对 {@code DockHideSettings}）、
 * <b>账本命名空间</b>（{@code status_} 前缀对原名）。
 *
 * <p><b>这是全工程第二个碰 {@code policy_control} 的类吗</b>——不是。
 * 字面量仍然只在 {@code data/NavPolicySettings} 一处；本类用的就是那个类的新实例。
 * 于是「写系统的口子只有一处」这条红线照旧成立，静态守卫
 * {@code NavImmersiveWiringTest#onlyOneFileTouchesTheGlobalKey} 也照旧绿。
 *
 * <hr>
 * <p><b>四条恢复路径本类怎么覆盖</b>（与派单逐条对应）
 *
 * <table border="1">
 *   <caption>路径与落点</caption>
 *   <tr><th>#</th><th>路径</th><th>走哪条</th></tr>
 *   <tr><td>1</td><td>用户关掉「隐藏状态栏」</td><td>设置页拨开关 → {@link #sync(Context)}
 *       （开关已落盘为 false → 走 journal 的幂等恢复）</td></tr>
 *   <tr><td>2</td><td>悬浮 Dock 服务销毁</td><td>{@code DockOverlayService#onDestroy} →
 *       {@link #sync(Context)}</td></tr>
 *   <tr><td>3</td><td>进程被杀 / 强制停止</td><td>{@code LauncherApp} 进程启动 →
 *       {@link #sync(Context)} 的第一件事是 {@code restoreIfPending()}</td></tr>
 *   <tr><td>4</td><td>熄火断电</td><td>同 3——账在盘上，下次上电第一件事就是还回去</td></tr>
 * </table>
 *
 * <p><b>为什么服务销毁那条不是「把值摘掉就走」</b>：Dock 与状态栏是<b>两个独立开关</b>。
 * 用户关掉 Dock（服务销毁）时若无条件把状态栏那一条也摘掉，状态栏功能会在用户毫不知情时
 * 静默失效——那是「恢复过度」，与「永久消失」是同一枚硬币的两面。
 * 所以那条路径走的是 {@link #sync(Context)}：<b>先把上一次的账平掉</b>，
 * 再按当前开关决定要不要重新武装。任何时刻系统里那一条要么是用户原值、要么是本轮按开关
 * 刚写下的值，<b>不存在「上一轮遗留、说不清是谁写的」那一档</b>。
 *
 * <hr>
 * <p><b>日志脱敏</b>：只记结局编号与异常类名，不写策略串（那等于把用户装了什么应用写进日志）。
 */
public final class StatusBarImmersiveWiring {

    private static final String TAG = "StatusBarImm";

    private StatusBarImmersiveWiring() {
    }

    /**
     * 还账 + 按开关同步一次。所有会改变这个系统键的时刻都调它。
     *
     * <p>本方法<b>从不抛异常</b>：它会在 {@code onDestroy} 与进程启动路径上跑，
     * 那里再抛一次就是「用户关掉 Dock 反而崩一次」或「开机崩一次」。
     *
     * @param context 任意 Context；null 时什么都不做
     * @return {@link StatusBarImmersiveSwitch#SWITCH_APPLIED} /
     *         {@link StatusBarImmersiveSwitch#SWITCH_RESTORED} /
     *         {@link StatusBarImmersiveSwitch#SWITCH_UNAVAILABLE}
     */
    public static int sync(Context context) {
        StatusBarImmersiveSwitch switcher = switcherOf(context);
        if (switcher == null) {
            return StatusBarImmersiveSwitch.SWITCH_RESTORED;
        }
        try {
            int outcome = switcher.sync();
            if (outcome == StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE) {
                // 不崩、不静默：如实记一条（只记结局编号，不写策略串、不写包名）
                AppLog.w(TAG, "status bar hide unavailable");
            }
            return outcome;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "sync failed: " + e.getClass().getSimpleName());
            return StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE;
        }
    }

    /**
     * 无条件还原：把状态栏那一条恢复成我们动它之前的样子。
     *
     * <p>与 {@link #sync(Context)} 的区别只有一处——本方法<b>不按开关重新武装</b>。
     * 它用在「用户明确要求还原」以及任何「必须先把系统状态交还」的时刻。
     *
     * <p>本方法同样从不抛异常；失败只意味着账还留着，下次启动补。
     *
     * @param context 任意 Context；null 时什么都不做
     * @return 结局，取值见 {@code PolicyControlJournal#RESTORE_DONE} 等
     */
    public static int restore(Context context) {
        StatusBarImmersiveSwitch switcher = switcherOf(context);
        if (switcher == null) {
            return com.lykeke.launcher.domain.PolicyControlJournal.RESTORE_NONE;
        }
        try {
            return switcher.restore();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "restore failed: " + e.getClass().getSimpleName());
            return com.lykeke.launcher.domain.PolicyControlJournal.RESTORE_FAILED;
        }
    }

    /** 用户是不是开着这个开关（落盘值；null Context 时按「关着」处理）。 */
    public static boolean isEnabled(Context context) {
        if (context == null) {
            return StatusBarHideSettings.DEFAULT_ENABLED;
        }
        return new StatusBarHideSettings(SettingsStores.get(appContext(context))).isEnabled();
    }

    /** 把用户的选择落盘（不写系统设置——写不写由 {@link #sync(Context)} 决定）。 */
    public static boolean setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return false;
        }
        return new StatusBarHideSettings(SettingsStores.get(appContext(context)))
                .setEnabled(enabled);
    }

    /** 上一次真实的写入结局，取值见 {@link StatusBarHideSettings#MODE_UNKNOWN} 等。 */
    public static int mode(Context context) {
        if (context == null) {
            return StatusBarHideSettings.MODE_UNKNOWN;
        }
        return new StatusBarHideSettings(SettingsStores.get(appContext(context))).mode();
    }

    /** 本机是不是已经确认「隐藏状态栏用不了」（上一次真实写入没成）。 */
    public static boolean isUnavailable(Context context) {
        return mode(context) == StatusBarHideSettings.MODE_UNAVAILABLE;
    }


    /**
     * 这一项在能力门上开不开。
     *
     * 落在 {@link ICapabilityGate#FEATURE_IMMERSIVE_POLICY}（119，门槛 21）。
     * 它管的是<b>系统有没有 {@code policy_control} 这套机制</b>——{@code immersive.status}
     * 与 {@code immersive.navigation} 共用这一道门（同一根因，见
     *
     * <p><b>API 19 上它关</b>：那档的系统里没有这套机制，写了没人读。
     * 门关时设置页把开关置灰，本类的 {@link #sync(Context)} 也一次写入都不发。
     *
     * @return true 表示入口开放
     */
    public static boolean entryOpen() {
        return FeatureAccess.canOpen(FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE, EffectiveGate.get());
    }

    /**
     * 门没开时给用户的那句话（门开着时返回空串）。
     *
     * <p>这是既有的门禁文案通道（{@code domain/FeatureAccess#reasonOf}），
     * 不在设置页里另拼一套「不支持」的话术。门关时它给出
     * 「本机系统版本没有这个机制」——不是「版本较低」（那会让人以为升级就能用）。
     */
    public static String entryReason() {
        return FeatureAccess.reasonOf(FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE, EffectiveGate.get());
    }

    /**
     * 「这台机器为什么写不进系统设置」的那一句实话（探测到没有
     * {@code WRITE_SECURE_SETTINGS} 时用）。
     *
     * <p><b>只用于解释，不用于决定写不写</b>：真正的判据是<b>一次真实的写入尝试</b>
     * （见 {@link #mode(Context)}）——权限声明了而系统没授予，只有真写一次才知道
     *
     * @return 文案；有权限时返回空串
     */
    public static String privilegeReason() {
        ICapabilityGate gate = EffectiveGate.get();
        return gate.can(ICapabilityGate.FEATURE_SECURE_SETTINGS)
                ? "" : gate.reasonOf(ICapabilityGate.FEATURE_SECURE_SETTINGS);
    }

    /**
     * 写系统设置缺的那条权限，用户能不能自己在系统设置里放行。
     *
     * <p>与 {@link #privilegeReason()} 回答的不是同一个问题：后者只回答「有没有
     * {@code WRITE_SECURE_SETTINGS}」（平台签名级），本方法回答「缺的那条权限是不是
     * 用户能自己补的 appop」。两者一起，设置页才能把「本机不支持」后面那句人话说准——
     * 把「用户自己能放行」说成「只能改签名」，是把能解决的事说成解决不了。
     *
     * @param context 任意 Context；null 返回 false
     * @return true 表示用户有可执行的放行路径
     */
    public static boolean writeSettingsGrantable(Context context) {
        return WriteSettingsAccess.grantable(context);
    }

    // ---------------- 内部 ----------------

    /** 按 Context 装配一个开关；Context 为 null 时返回 null（调用方走空操作）。 */
    private static StatusBarImmersiveSwitch switcherOf(Context context) {
        if (context == null) {
            return null;
        }
        Context app = appContext(context);
        ISettingsStore storage = SettingsStores.get(app);
        return new StatusBarImmersiveSwitch(new NavPolicySettings(app), storage,
                EffectiveGate.get());
    }

    /** 取应用上下文；应用上下文为空时退回原 Context（测试与畸形调用都能活）。 */
    private static Context appContext(Context context) {
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }
}
