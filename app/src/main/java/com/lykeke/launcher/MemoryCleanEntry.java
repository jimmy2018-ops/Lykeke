package com.lykeke.launcher;

import android.content.Context;

import com.lykeke.launcher.data.BackgroundKiller;
import com.lykeke.launcher.domain.BackgroundKillPlan;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.ui.MemoryCleanPage;

/**
 *
 * <hr>
 * <p><b>为什么需要这一层</b>：{@code ui/MemoryCleanPage} 只认
 * {@link MemoryCleanPage.KillSink} 这个接口，不 import {@code data/BackgroundKiller}——
 * UI 层不该认识 {@code ActivityManager}（与 {@code SettingsDirectPage} 不认识
 * {@code Settings} 同一口径）。真正的平台调用收在 {@link BackgroundKiller} 里，
 * 而「谁来当那个 sink」由本类决定，与 {@code PrivilegedEntry} 同一范式。
 *
 * <p><b>sink 里再判一次权限</b>：页面已经判过一次（置灰按钮），这里再问一次能力门。
 * 两处判同一件事不是重复，是「杀进程」这件事的代价决定了它值得两道门——
 * 页面那道防误点，这道防「页面被别处复用时忘了判」。
 *
 * <p><b>本类不提供任何自动入口</b>：没有静态初始化、没有定时器、没有开机钩子。
 * 唯一能调到 {@link BackgroundKiller#killChosen} 的地方，是
 * {@link MemoryCleanPage} 里用户在确认之后按下的那一下。
 */
final class MemoryCleanEntry {

    private MemoryCleanEntry() {
    }

    /**
     * 造一个把界面勾选送到平台的 sink。
     *
     * @param context 宿主 Context（用它的 Application 上下文，不持有 Activity）
     * @return sink，永不返回 null（拿不到上下文时返回一个「什么都不做」的实现）
     */
    static MemoryCleanPage.KillSink killSink(Context context) {
        final Context app = context == null ? null
                : (context.getApplicationContext() != null
                        ? context.getApplicationContext() : context);
        return new MemoryCleanPage.KillSink() {
            @Override
            public int kill(BackgroundKillPlan.Plan plan) {
                if (app == null) {
                    return 0;
                }
                return BackgroundKiller.killChosen(app, killAllowed(), true, plan);
            }
        };
    }

    /**
     * 本机放不放行杀后台（再问一次能力门，理由见类注释）。
     *
     * @return true 仅当能力门明确说行
     */
    private static boolean killAllowed() {
        try {
            ICapabilityGate gate = EffectiveGate.get();
            return gate != null && gate.can(ICapabilityGate.FEATURE_KILL_BACKGROUND);
        } catch (RuntimeException broken) {
            return false;
        }
    }
}
