package com.lykeke.launcher.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.lykeke.launcher.data.BootAutostartProbe;
import com.lykeke.launcher.domain.BootLaunchGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.StartupAutostartSwitch;

/**
 * 保活系统广播入口（平台层）。
 *
 * <p>只做四件事，不做任何业务判断：
 * <ol>
 *   <li>{@link #ACTION_CHECK}：周期自检闹钟到点，让控制器确认常驻服务还在；</li>
 *   <li>{@link #ACTION_RESTART}：被划掉后的一次性重启闹钟到点；</li>
 *   <li>{@code ACTION_BOOT_COMPLETED}：开机后按落盘开关恢复保活编排。</li>
 * </ol>
 *
 * <p>本类不读配置、不碰闹钟、不判系统版本，全部交回 domain 层的
 * {@link KeepAliveController}，符合「data 层只做系统广播转接」的分层要求。
 * 进程没活着时由 {@link KeepAliveController#getInstance} 现场装配一份，
 * 保证被划掉 / 开机后仍能恢复。
 *
 * <hr>
 *
 * <p>在此之前这里是无条件 {@code onBootCompleted()}——{@code KeepAliveController} 内部
 * 自己会读 {@code keepalive_enabled}，所以「关了不拉起」本来是成立的。本轮把这条判定
 * 提到 domain 层的 {@link BootLaunchGate} 里，理由是<b>让它可以被单测</b>：
 * {@code BroadcastReceiver} 由系统实例化，原来那条「关了就不拉起」只能靠读代码相信，
 * 现在能拿一个探针把「关 / 开 / 没权限 / 不是开机广播」四格逐格跑一遍。
 *
 * <p><b>没有新增接收器、没有新增开机通路</b>：判据换了位置，执行还是原来那一句
 * {@code KeepAliveController.getInstance(context).onBootCompleted()}。
 * 既有幂等语义不变——重复调用不会起第二个常驻服务。
 */
public class KeepAliveReceiver extends BroadcastReceiver {

    /** 周期自检 action，与 {@link AndroidKeepAlivePlatform} 对齐。 */
    public static final String ACTION_CHECK = "com.lykeke.launcher.action.KEEPALIVE_CHECK";

    /** 被划掉后的一次性重启 action，与 {@link AndroidKeepAlivePlatform} 对齐。 */
    public static final String ACTION_RESTART = "com.lykeke.launcher.action.KEEPALIVE_RESTART";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            onBoot(context, action);
            return;
        }
        if (ACTION_CHECK.equals(action) || ACTION_RESTART.equals(action)) {
            KeepAliveController.getInstance(context).onAlarmFired();
        }
    }

    /**
     * 开机分支：先过 {@link BootLaunchGate}，再按既有路径拉起。
     *
     * @param context 广播 Context
     * @param action  收到的 action
     */
    private void onBoot(Context context, String action) {
        BootLaunchGate.handle(autostartOf(context), action, new BootAutostartProbe(context),
                new BootLaunchGate.Launcher() {
                    @Override
                    public void launch() {
                        KeepAliveController.getInstance(context).onBootCompleted();
                    }
                });
    }

    /**
     * 开关读口。
     *
     * <p>包内可见是为了让单测能拿到「这一路径用的到底是哪一个开关」——
     * E1 的验收第 4 条要逐条断言「与既有落盘键是同一条真值来源」。
     *
     * @param context 任意 Context；null 时退化为纯内存（读默认值）
     * @return 开关实例，永不为 null
     */
    static StartupAutostartSwitch autostartOf(Context context) {
        return new StartupAutostartSwitch(
                context == null ? null : SettingsStores.get(context));
    }
}
