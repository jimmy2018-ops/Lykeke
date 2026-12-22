package com.lykeke.launcher.dockoverlay;

import android.content.Context;

import com.lykeke.launcher.domain.IStatusBarHost;
import com.lykeke.launcher.domain.StatusBarImmersiveSwitch;

/**
 * 接到既有的 {@link StatusBarImmersiveWiring} 上。
 *
 * <hr>
 * <p><b>为什么不再返回 {@code UnavailableStatusBarHost}</b>：特权面板那一句「本机不可用」
 * 是假信息——同一台车机、同一份 APK 里，Dock 设置页的「隐藏状态栏」走的就是
 * {@code Settings.Global.policy_control}（早期迭代已实现并验过）。本类让特权面板
 * 与 Dock 设置页<b>共用同一条实现、同一个落盘键</b>，从此「状态栏隐藏」在两个入口
 * 说的都是同一件真事。
 *
 * <hr>
 * <p><b>四件事各归各的实现，本类一行判定都不写</b>：
 * <ul>
 *   <li><b>能不能用</b>——问能力门 {@link StatusBarImmersiveWiring#entryOpen()}
 *       （{@code FEATURE_DOCK_IMMERSE_HIDE}，{@code policy_control} 机制，21+）。
 *       门关时 {@link #isSupported()} 如实返回 false，界面据此置灰；</li>
 *   <li><b>改状态</b>——先落盘用户选择，再 {@link StatusBarImmersiveWiring#sync(Context)}
 *       写系统设置；写入结局由 {@code StatusBarImmersiveSwitch} 的真实写入结果决定，
 *       不按权限名单推断；</li>
 *   <li><b>读状态</b>——读同一份落盘开关（{@link StatusBarImmersiveWiring#isEnabled(Context)}）；</li>
 *   <li><b>不可用原因</b>——门没开说门，门开了但写不进系统说权限，两步分清，不混成一句。</li>
 * </ul>
 *
 * <p><b>线程</b>：{@link StatusBarImmersiveWiring} 的方法本身线程安全（内部 synchronized /
 * 落盘），本类不加锁、不持线程。
 */
public final class ImmersiveStatusBarHost implements IStatusBarHost {

    private final Context context;

    /**
     * @param context 任意 Context（用于取应用上下文与落盘）；为 null 时读写一律按「不可用」处理
     */
    public ImmersiveStatusBarHost(Context context) {
        this.context = context;
    }

    @Override
    public boolean isSupported() {
        return StatusBarImmersiveWiring.entryOpen();
    }

    @Override
    public boolean setStatusBarHidden(boolean hidden) {
        if (!isSupported() || context == null) {
            return false;
        }
        // 先落盘、再写系统：顺序与 Dock 设置页一致，断电时用户的选择不会丢。
        StatusBarImmersiveWiring.setEnabled(context, hidden);
        int outcome = StatusBarImmersiveWiring.sync(context);
        return outcome != StatusBarImmersiveSwitch.SWITCH_UNAVAILABLE;
    }

    @Override
    public boolean isStatusBarHidden() {
        return context != null && StatusBarImmersiveWiring.isEnabled(context);
    }

    @Override
    public String unavailableReason() {
        String gateReason = StatusBarImmersiveWiring.entryReason();
        if (!gateReason.isEmpty()) {
            return gateReason;
        }
        String privilegeReason = StatusBarImmersiveWiring.privilegeReason();
        return privilegeReason.isEmpty() ? "" : privilegeReason;
    }
}
