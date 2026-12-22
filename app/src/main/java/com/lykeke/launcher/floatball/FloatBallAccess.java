package com.lykeke.launcher.floatball;

import com.lykeke.launcher.R;

/**
 *
 * <hr>
 * 根因是 {@link FloatBallService#onCreate()} 第一句
 * {@code if (!hasOverlayPermission()) { stopSelf(); return; }}——Android 6+ 新装
 * 默认没有「显示在其他应用上层」，服务静默自杀，球与桌宠一起消失，界面上零解释、零出路。
 *
 * <p>本类把「球为什么不在」这件事收成<b>一个三态判定</b>，界面两侧
 * （工具箱那格与桌面那条一次性提示）都只读它，不各自判一遍：
 * <ul>
 *   <li>{@link #MODE_BLOCKED}：用户开着球，但本机没有悬浮窗授权——要给出路；</li>
 *   <li>{@link #MODE_ON}：授权在、开关开着——球该在屏上；</li>
 *   <li>{@link #MODE_OFF}：用户显式关掉了——尊重那个选择，不催他开。</li>
 * </ul>
 *
 * <p><b>为什么不把版本号读进来</b>：{@code SDK_INT} 只允许落在能力门与平台适配层
 * （见 {@code 项目约定.md} 的版本分档裁决）。API 19~22 没有「悬浮窗授权」这个模型，
 * 那里的 {@code canDrawOverlays} 恒为 true——判定由调用方从
 * {@link com.lykeke.launcher.domain.OverlayPermission} 取来当入参，本类因此可在
 * 纯 JVM 单测里逐档核对。
 *
 * <p><b>零 android 依赖</b>：只 import {@code R}（资源 id 是 int），不碰 View / Context，
 * 判定与文案都能量。
 */
public final class FloatBallAccess {

    /** 用户开着球，但本机没有悬浮窗授权：球画不出来，界面要给「去授权」。 */
    public static final int MODE_BLOCKED = 0;

    /** 授权在、开关开着：球该在屏上。 */
    public static final int MODE_ON = 1;

    /** 用户显式关掉了球：不催、不提示。 */
    public static final int MODE_OFF = 2;

    private FloatBallAccess() {
    }

    /**
     * 此刻处在哪一档（唯一判据）。
     *
     * <p><b>为什么「未授权」优先于「开关开着」</b>：两个条件同时成立时，用户真正看到的是
     * 「球不在屏上」，那就是要解决的那件事；写成「已开启」等于对他说谎。
     *
     * @param canDrawOverlays 本机此刻能不能画悬浮窗（取 {@code OverlayPermission}）
     * @param ballEnabled     用户是否开着球（落盘的 {@code float_ball_enabled}）
     * @return {@link #MODE_BLOCKED} / {@link #MODE_ON} / {@link #MODE_OFF}
     */
    public static int modeOf(boolean canDrawOverlays, boolean ballEnabled) {
        if (!ballEnabled) {
            return MODE_OFF;
        }
        return canDrawOverlays ? MODE_ON : MODE_BLOCKED;
    }

    /**
     * 工具箱那一格上「按下去会发生什么」的文案。
     *
     * <p>三档各给一个动词，用户不必先读状态行再猜按钮：
     * 未授权 → 去授权；开着 → 关闭；关着 → 打开。
     *
     * @param mode {@link #modeOf} 的返回值；越界按 {@link #MODE_OFF} 处理
     * @return 可直接 {@code setText} 的资源 id
     */
    public static int actionLabelRes(int mode) {
        if (mode == MODE_BLOCKED) {
            return R.string.float_ball_action_grant;
        }
        return mode == MODE_ON ? R.string.float_ball_action_off : R.string.float_ball_action_on;
    }

    /**
     * 状态行文案：把「为什么」说清楚，而不是只说球在不在。
     *
     * <p><b>未授权那一句分两种</b>：本机真有授权页 → 让用户点按钮去开；
     * 固件把那一页裁掉了 → 直接给手动路径。给死按钮比不给按钮更糟。
     *
     * @param mode                 {@link #modeOf} 的返回值
     * @param settingsPageAvailable 本机有没有「显示在其他应用上层」授权页
     * @return 可直接 {@code setText} 的资源 id
     */
    public static int stateLabelRes(int mode, boolean settingsPageAvailable) {
        if (mode == MODE_ON) {
            return R.string.float_ball_state_on;
        }
        if (mode == MODE_OFF) {
            return R.string.float_ball_state_off;
        }
        return settingsPageAvailable
                ? R.string.float_ball_state_blocked : R.string.float_ball_state_blocked_manual;
    }

    /**
     * 桌面那条一次性提示的文案（与工具箱那格同源，只是更完整：要把桌宠也说到）。
     *
     * @param mode {@link #modeOf} 的返回值；只有在 {@link #MODE_BLOCKED} 下才会被用上
     * @return 可直接 {@code getString} 的资源 id
     */
    public static int hintMessageRes(int mode) {
        return mode == MODE_BLOCKED
                ? R.string.float_ball_permission_hint : R.string.float_ball_state_on;
    }
}
