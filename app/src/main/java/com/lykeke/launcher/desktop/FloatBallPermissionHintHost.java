package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OneTimeHint;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.floatball.FloatBallAccess;
import com.lykeke.launcher.floatball.FloatBallPermissionPrompt;
import com.lykeke.launcher.floatball.FloatBallService;
import com.lykeke.launcher.ui.HintBar;

/**
 *
 * <hr>
 * {@link com.lykeke.launcher.floatball.FloatBallService} 判到没有悬浮窗授权就静默自杀，
 * 球与桌宠（共用一个服务）一起消失，屏幕上<b>零解释、零出路</b>——全工程没有一处
 * 打开过 {@code ACTION_MANAGE_OVERLAY_PERMISSION}。
 *
 * <p><b>为什么是「一条提示 + 两个按钮」而不是弹窗</b>：与首启「还不是默认桌面」同一处置
 * （见 {@code ui/HintBar} 类头的取舍）。车主要干活，整屏弹窗拦启动路径；
 * 一条长在桌面底部的提示条既说清了原因，也把「去授权」放在手指边上。
 *
 * <p><b>为什么与那条默认桌面提示分开两个宿主</b>：两者判据完全不同
 * （{@code DefaultHomeState} vs 悬浮窗授权 × 落盘开关），而且<b>可能同时成立</b>——
 * 它们共用 {@code fl_launcher_root} 同一个容器，{@link HintBar#attach} 又是
 * 「先摘旧的再装新的」。合成一个宿主就会出现「后弹的那条把前一条顶掉」，
 * 用户少看一条。分两份、各自摆位，两条一起在屏上也不互相盖（见 {@link #place()}）。
 *
 * <p><b>为什么按钮是「去授权」而不是「知道了」</b>：这条提示的唯一价值是给出一条路。
 * 「知道了」在这里等于「我知道你坏了，你自己想办法」——用户实报的正是「不知道为什么没了」。
 * 仍然保留「知道了」作为落盘「看过了」的出口，两条都在焦点链上。
 */
final class FloatBallPermissionHintHost {

    /** 提示条与 Dock 上沿之间再留出的间隙（dp）——与 {@link FirstRunHintHost} 同值。 */
    private static final int GAP_ABOVE_DOCK_DP = 8;

    /**
     * 两条提示同屏时的抬升量（dp）：一条提示条实测 64px（16dp 上下内边距 + 一行 14sp），
     * 这里取两条条身高 + 8dp 间隙的量级，让「悬浮球那条」稳稳坐在「默认桌面那条」之上。
     */
    private static final int STACK_LIFT_DP = 72;

    private final Activity activity;
    private final DockBarView dockBar;
    private final OneTimeHint hint;
    private HintBar bar;

    FloatBallPermissionHintHost(Activity activity, DockBarView dockBar) {
        this(activity, dockBar,
                activity == null ? null
                        : OneTimeHint.overlayPermission(SettingsStores.get(activity)));
    }

    /** 单测注入用：提示状态（看过没有）由外部给，不碰真存储。 */
    FloatBallPermissionHintHost(Activity activity, DockBarView dockBar, OneTimeHint hint) {
        this.activity = activity;
        this.dockBar = dockBar;
        this.hint = hint;
    }

    /**
     * 首帧之后调一次：条件齐了就显示，否则什么都不做。
     *
     * <p>判据全在 {@link OneTimeHint#shouldShowOverlayPermission}（纯函数）：
     * 用户开着球 + 本机画不出悬浮窗 + 没看过，三件全成立才弹。
     *
     * @return true 表示这次显示出来了
     */
    boolean showIfNeeded() {
        if (activity == null || activity.isFinishing() || hint == null || bar != null) {
            return false;
        }
        boolean permitted = OverlayPermission.canDrawOverlays(activity);
        // 用服务的公开访问器问开关，不碰包私有的 FloatBallSwitch（同包才能直调）
        if (!OneTimeHint.shouldShowOverlayPermission(hint, FloatBallService.isEnabled(activity),
                permitted)) {
            return false;
        }
        ViewGroup host = hintHostContainer();
        bar = HintBar.attach(host, R.id.view_hint_bar_float_ball,
                activity.getString(R.string.float_ball_permission_hint),
                new Runnable() {
                    @Override
                    public void run() {
                        hint.markSeen();
                    }
                },
                grantLabel(), grantAction());
        if (bar != null) {
            place();
        }
        return bar != null;
    }

    /**
     * 「去授权」按钮的文案：本机把授权页裁掉时不出现这个按钮（状态由文案说明）。
     *
     * @return 按钮文案；null 表示这条提示只给「知道了」
     */
    private CharSequence grantLabel() {
        return OverlayPermission.hasSettingsPage(activity)
                ? activity.getString(R.string.float_ball_action_grant) : null;
    }

    /** 「去授权」的动作：打开系统授权页（唯一出口在 {@link FloatBallPermissionPrompt}）。 */
    private Runnable grantAction() {
        return new Runnable() {
            @Override
            public void run() {
                FloatBallPermissionPrompt.openGrantPage(activity);
            }
        };
    }

    /** 提示条是否开着（BACK 层清单判叠加用）。 */
    boolean isOpen() {
        return bar != null && bar.isShowing();
    }

    /** BACK 层收口：按返回 = 看过并关掉（与点「知道了」同一条路）。 */
    void close() {
        if (bar != null) {
            bar.acknowledge();
        }
    }

    // ---------------- 摆位 ----------------

    /**
     * 垫到 Dock 上沿之上、<b>再抬一个条身</b>。
     *
     * <p>「再抬一个条身」是因为首启那条默认桌面提示也在同一个位置：
     * 两条同时成立时（新装且还不是默认桌面）必须都看得见。本条抬起来坐上面，
     * 后弹的默认桌面那条坐下面——顺序固定，不随调用先后跳动。
     */
    private void place() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bar.getLayoutParams();
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = clearanceAboveDock() + dp(STACK_LIFT_DP);
        bar.setLayoutParams(lp);
    }

    /** Dock 底栏总占高：Dock 本体（按档位）+ 它的底边距 + 间隙。与首启那条同一口径。 */
    private int clearanceAboveDock() {
        int dockHeight = dockBar != null ? dockBar.dockHeightPx()
                : activity.getResources().getDimensionPixelSize(R.dimen.nav_bar_height);
        return dockHeight + dockBottomMargin() + dp(GAP_ABOVE_DOCK_DP);
    }

    private int dockBottomMargin() {
        if (dockBar == null) {
            return activity.getResources().getDimensionPixelSize(R.dimen.nav_bar_margin);
        }
        ViewGroup.LayoutParams raw = dockBar.getLayoutParams();
        return raw instanceof FrameLayout.LayoutParams
                ? ((FrameLayout.LayoutParams) raw).bottomMargin : 0;
    }

    private ViewGroup hintHostContainer() {
        View host = activity.findViewById(R.id.fl_desktop_hint_host);
        if (host instanceof ViewGroup) {
            return (ViewGroup) host;
        }
        View root = activity.findViewById(R.id.fl_launcher_root);
        return root instanceof ViewGroup ? (ViewGroup) root : null;
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
