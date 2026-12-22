package com.lykeke.launcher.dockoverlay;

import android.content.Context;

import com.lykeke.launcher.data.NavPolicySettings;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.NavImmersivePolicy;
import com.lykeke.launcher.domain.PolicyControlJournal;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <hr>
 * <p><b>它只做三件接线的事</b>，一条判定都不写：
 * <ol>
 *   <li>{@link #attach(boolean)} —— 服务挂上时：先补账，再快照并写入；</li>
 *   <li>{@link #detach()} —— 服务销毁 / 用户关开关时：一律恢复；</li>
 *   <li>{@link #isGlobalHideActive()} —— 本实例此刻有没有把那条设置写上去。</li>
 * </ol>
 * 判定全在 {@link PolicyControlJournal}（纯 Java 可单测）与
 * {@link NavImmersivePolicy}（纯拼装）里。
 *
 * <hr>
 * <p><b>为什么恢复必须「无条件」而且写在三处</b>：{@code policy_control} 是系统级全局设置，
 * 写进去以后它不属于我们任何窗口。三条会丢恢复时机的路径：
 *
 * <table border="1">
 *   <caption>三条路径与各自的兜底</caption>
 *   <tr><th>路径</th><th>会不会走 onDestroy</th><th>靠什么恢复</th></tr>
 *   <tr><td>用户在设置页关掉 Dock / 关掉隐藏</td><td>会（{@code stopService} / 重新接线）</td>
 *       <td>{@link #detach()}</td></tr>
 *   <tr><td>进程被杀 / 强制停止 / 拔掉启动器</td><td><b>不会</b></td>
 *       <td>进程启动时 {@code LauncherApp} 调 {@link #restoreOnProcessStart(Context)} 补账</td></tr>
 *   <tr><td>熄火断电</td><td><b>不会</b></td><td>同上——账在盘上，下次上电第一件事就是还回去</td></tr>
 * </table>
 *
 * <p>这就是「进程级 finally」的落地形态：<b>写前记账、启动补账、销毁时也记一遍</b>。
 * 语法上没有 {@code try/finally} 可用（服务生命周期不是一个函数），
 * 但语义上「每一次进入都有对应的退出」由这三处共同保证。
 *
 * <hr>
 * <p><b>权限失败怎么降级</b>：写入结局不是 {@link PolicyControlJournal#APPLY_APPLIED} 时，
 * 本类把落盘的隐藏方式记成 {@link DockHideSettings#MODE_PROBE}，
 * 并让设置页写明「本机不支持全局隐藏，已回退到探测模式」。
 * 全程不抛异常、不写第二套判定。
 */
public final class NavImmersiveWiring {

    private static final String TAG = "NavImmersive";

    private final DockHideSettings hideSettings;

    private final PolicyControlJournal journal;

    /** 本实例此刻有没有把那条设置写上去（决定 Dock 要不要再按包名自藏）。 */
    private boolean globalActive;

    /**
     * @param context 任意 Context（内部取应用上下文）；null 时本类退化为全空操作
     */
    NavImmersiveWiring(Context context) {
        this(context, null);
    }

    /**
     * @param context  任意 Context（内部取应用上下文）；null 时本类退化为全空操作
     * @param packages 只在这些应用里隐藏；null / 空集表示不限定应用（写成 {@code *}）
     */
    NavImmersiveWiring(Context context, java.util.Set<String> packages) {
        if (context == null) {
            hideSettings = null;
            journal = null;
            return;
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        hideSettings = new DockHideSettings(SettingsStores.get(app));
        journal = new PolicyControlJournal(
                new NavPolicySettings(app),
                SettingsStores.get(app),
                NavImmersivePolicy.KEY_NAVIGATION,
                NavImmersivePolicy.valueOf(packages));
    }

    /**
     * 接线：补账 → 判定要不要写 → 写 → 落盘这次走的哪条路。
     *
     * <p><b>补账排在写入前面</b>：上一次进程留下的 pending 必须先还原，
     * 否则快照会把「我们自己上一轮写的值」当成原值记下来，恢复时就永远回不到用户原来的样子。
     *
     * <p><b>功能关着也要补账</b>：用户关掉开关、进程随即被杀的情况下，
     * 那笔账还在盘上——补账不能等「开关开着」才做。
     *
     * @param wanted 用户这次要不要按应用隐藏
     * @return true 表示全局隐藏生效（调用方据此<b>不</b>起前台探测节拍）
     */
    boolean attach(boolean wanted) {
        if (journal == null || hideSettings == null) {
            globalActive = false;
            return false;
        }
        journal.restoreIfPending();
        if (!wanted) {
            // 用户关掉了这条功能：把我们写过的值还回去，Dock 不再按包名自藏
            journal.restore();
            globalActive = false;
            return false;
        }
        if (!immersivePolicyOpen()) {
            // 门关：本机系统版本没有 policy_control 机制（API 19），一次写入都不发。
            // 设置页由能力门置灰并写明原因，这里不假装全局隐藏生效、也不落一个假档。
            AppLog.w(TAG, "immersive policy mechanism absent");
            globalActive = false;
            return false;
        }
        int outcome = journal.apply();
        globalActive = outcome == PolicyControlJournal.APPLY_APPLIED;        hideSettings.setMode(globalActive
                ? DockHideSettings.MODE_GLOBAL : DockHideSettings.MODE_PROBE);
        if (!globalActive) {
            // 不崩、不静默：如实记一条（只记结局编号，不写策略串、不写包名）
            AppLog.w(TAG, "global hide unavailable, outcome=" + outcome);
        }
        return globalActive;
    }

    /**
     * 本机系统版本有没有 {@code policy_control} 这套机制（{@code immersive.*}，21+）。
     *
     * 门关时 {@link #attach(boolean)} 一次写入都不发——不是「写了再解释没生效」。
     *
     * @return true 表示这套机制在本机存在
     */
    private static boolean immersivePolicyOpen() {
        return FeatureAccess.canOpen(FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE, EffectiveGate.get());
    }

    /**
     * 服务销毁 / 用户关开关时的接线：一律恢复。
     *
     * <p>本方法<b>从不抛异常</b>：它跑在 {@code onDestroy} 上，那里再抛一次就是
     * 「用户关掉 Dock 反而崩一次」。失败只意味着账还留着，下次启动补。
     */
    void detach() {
        globalActive = false;
        if (journal == null) {
            return;
        }
        try {
            journal.restore();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "restore failed: " + e.getClass().getSimpleName());
        }
    }

    /**
     * 进程启动时的补账（{@code LauncherApp} 调）。
     *
     * <p><b>为什么进程启动就要补，而不是等服务起来再补</b>：用户关掉 Dock 之后
     * 服务根本不会再起——那种情况只有进程启动这条路还兜得住。
     *
     * @param context 任意 Context；null 时什么都不做
     * @return 结局，取值见 {@link PolicyControlJournal#RESTORE_DONE} 等
     */
    public static int restoreOnProcessStart(Context context) {
        if (context == null) {
            return PolicyControlJournal.RESTORE_NONE;
        }
        try {
            Context app = context.getApplicationContext() != null
                    ? context.getApplicationContext() : context;
            PolicyControlJournal journal = new PolicyControlJournal(
                    new NavPolicySettings(app),
                    SettingsStores.get(app),
                    NavImmersivePolicy.KEY_NAVIGATION,
                    NavImmersivePolicy.WILDCARD);
            int outcome = journal.restoreIfPending();
            if (outcome == PolicyControlJournal.RESTORE_FAILED) {
                AppLog.w(TAG, "pending restore failed, will retry next launch");
            }
            return outcome;
        } catch (RuntimeException e) {
            // 补账失败只是「下次再来」，绝不能把进程启动拖垮
            AppLog.w(TAG, "restore on start failed: " + e.getClass().getSimpleName());
            return PolicyControlJournal.RESTORE_FAILED;
        }
    }

    /**
     * 设置页要显示的那一句「这台车机走的是哪条路」。
     *
     * <p>判据是上一轮<b>真实的写入结局</b>（落盘的 {@link DockHideSettings#mode()}），
     * 不是查权限名单——权限声明了而系统没授予，只有真写一次才知道。
     *
     * @param context 任意 Context；null 时按「还不知道」处理
     * @return {@link DockHideSettings#MODE_GLOBAL} / {@link DockHideSettings#MODE_PROBE} /
     *         {@link DockHideSettings#MODE_UNKNOWN}
     */
    public static int currentMode(Context context) {
        if (context == null) {
            return DockHideSettings.MODE_UNKNOWN;
        }
        return new DockHideSettings(
                SettingsStores.get(context.getApplicationContext() != null
                        ? context.getApplicationContext() : context)).mode();
    }

    /** 本实例此刻是否已把那条系统设置写上去（= 服务不该再按包名自藏）。 */
    boolean isGlobalHideActive() {
        return globalActive;
    }
}
