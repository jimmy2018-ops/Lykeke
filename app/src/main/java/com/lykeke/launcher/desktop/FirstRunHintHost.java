package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.HomeSettingsLauncher;
import com.lykeke.launcher.domain.DefaultHomeState;
import com.lykeke.launcher.domain.OneTimeHint;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.ui.HintBar;

/**
 *
 * <hr>
 * <p><b>它替代了什么</b>：被删除的 {@code FirstRunGuideHost} 三页整屏引导。
 * 唯一保留的主动打扰是这一条：本应用<b>不是默认桌面</b>时，首次启动在桌面底部
 * 给一条轻提示（「去设置」的出路在工具箱的使用说明里，这里只说明事实）；
 * 已是默认桌面、或系统不让查（UNKNOWN）、或看过——都不弹。
 * 用户拍板的设计：「不弹整屏，改为就地提示」。
 *
 * <hr>
 * <p><b>为什么挂在桌面根布局底部</b>：Dock 栏贴着屏幕底，提示条要让人看见又不挡住
 * 问 {@link DockBarView#dockHeightPx()}，不许自己读死标准档）+ Dock 底边距
 * + 一点间隙。等 Dock 量完档位再算，而不是启动那一刻拍脑袋。
 *
 * <hr>
 * <p><b>关掉的三条路</b>：点「知道了」/ 确认键（焦点自动落在按钮上）/
 * BACK（BACK 层清单里的一层，见 {@link LauncherBackRouter}）。
 * 三条路都汇到 {@link HintBar#acknowledge()}：先消失再落盘「看过了」，
 * 之后重启也不再出现。
 */
final class FirstRunHintHost {

    /** 提示条与 Dock 上沿之间再留出的间隙（dp），别贴死。 */
    private static final int GAP_ABOVE_DOCK_DP = 8;

    private final Activity activity;
    private final DockBarView dockBar;
    private final OneTimeHint hint;
    private HintBar bar;

    FirstRunHintHost(Activity activity, DockBarView dockBar) {
        this(activity, dockBar,
                activity == null ? null : OneTimeHint.defaultDesktop(SettingsStores.get(activity)));
    }

    /** 单测注入用：提示状态（看过没有）由外部给，不碰真存储。 */
    FirstRunHintHost(Activity activity, DockBarView dockBar, OneTimeHint hint) {
        this.activity = activity;
        this.dockBar = dockBar;
        this.hint = hint;
    }

    /**
     * 首帧之后调一次：条件齐了就显示，否则什么都不做。
     *
     * <p><b>为什么放在首帧之后调</b>：提示压进 {@code onCreate} 会把首帧往后推——
     * 与 {@link AfterFirstFrame} 的口径一致（原引导也是这个时机）。
     *
     * @return true 表示这次显示出来了
     */
    boolean showIfFirstRun() {
        if (activity == null || activity.isFinishing() || hint == null || bar != null) {
            return false;
        }
        DefaultHomeState state = HomeSettingsLauncher.resolve(activity);
        if (!OneTimeHint.shouldShowDefaultDesktop(hint, state)) {
            return false;
        }
        ViewGroup host = hintHostContainer();
        bar = HintBar.attach(host, R.id.view_hint_bar_first_run,
                activity.getString(R.string.first_run_hint_default_desktop),
                new Runnable() {
                    @Override
                    public void run() {
                        hint.markSeen();
                        releaseContentSpace();
                    }
                });
        if (bar != null) {
            placeAboveDock();
            reserveContentSpace();
        }
        return bar != null;
    }

    /**
     *
     * <p><b>为什么必须让位</b>：这条提示条是<b>贴底</b>的（垫在 Dock 上沿之上），
     * 而桌面<b>小卡行</b>也在那儿——小卡行末尾那一格正是
     * 「桌面还没有快捷方式 / 按这里添加」的空态格。
     *
     * <p><b>实测（API 19 模拟器，1280×768）</b>：
     * 提示条落在 {@code [0,636][1280,680]}，
     * 空态格落在 {@code [24,590][140,666]}——
     * <b>两者在 y 636~666 重叠 30px</b>，
     * 空态格那两行字（y 625~663）<b>被提示条整个盖住</b>。
     * 实拍那张图上只剩「桌面还没有快捷方…」的半截。
     *
     * <p><b>为什么用「让内容上移」而不是「把提示条往上挪」</b>：
     * 提示条往上挪要占掉小卡行那 76dp 的位置——
     * 大卡行会被压扁（卡片高度是权重算出来的）。
     * 让内容上移则只是把大卡行<b>等量缩小</b>，版面比例不变。
     * 这与顶部安全模式横幅那条路径是<b>同一套机制</b>
     * （{@link ModeContentInset}），只是方向相反。
     */
    private void reserveContentSpace() {
        final View container = activity.findViewById(R.id.fl_mode_container);
        if (!(container instanceof ViewGroup) || bar == null) {
            return;
        }
        final ViewGroup modes = (ViewGroup) container;
        final View hint = bar;
        hint.post(new Runnable() {
            @Override
            public void run() {
                int width = container.getWidth() > 0 ? container.getWidth()
                        : activity.getResources().getDisplayMetrics().widthPixels;
                hint.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                // 让位量 = 提示条自身高度 + 它与 Dock 上沿之间的间隙。
                // 加在**内容层**的下内边距上，壁纸原地满铺。
                ModeContentInset.applyBottom(modes,
                        hint.getMeasuredHeight() + dp(GAP_ABOVE_DOCK_DP));
            }
        });
    }

    /**
     * 提示条收起时把让位量<b>撤掉</b>（内容回到原位）。
     *
     * <p><b>为什么必须撤</b>：让位量是加在内容层下内边距上的，
     * 不撤的话提示条一关，桌面底部就永久多出 44px 的空带。
     */
    private void releaseContentSpace() {
        View container = activity.findViewById(R.id.fl_mode_container);
        if (container instanceof ViewGroup) {
            ModeContentInset.applyBottom((ViewGroup) container, 0);
        }
    }

    /** 提示条是否开着（BACK 层清单判叠加用）。 */
    boolean isOpen() {
        return bar != null && bar.isShowing();
    }

    /** BACK 层收口：按返回 = 看过并关掉（与点「知道了」同一条路，先落盘再消失）。 */
    void close() {
        if (bar != null) {
            bar.acknowledge();
            releaseContentSpace();
        }
    }

    // ---------------- 摆位 ----------------

    /** 垫到 Dock 上沿之上：贴底、水平居中，底边距 = Dock 总占高 + 间隙。 */
    private void placeAboveDock() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bar.getLayoutParams();
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = clearanceAboveDock();
        bar.setLayoutParams(lp);
    }

    /** Dock 底栏总占高：Dock 本体（按档位）+ 它的底边距 + 间隙。 */
    private int clearanceAboveDock() {
        int dockHeight = dockBar != null ? dockBar.dockHeightPx()
                : activity.getResources().getDimensionPixelSize(R.dimen.nav_bar_height);
        return dockHeight + dockBottomMargin() + dp(GAP_ABOVE_DOCK_DP);
    }

    /** Dock 的底边距：布局里是 {@code @dimen/nav_bar_margin}，从它自己的 LayoutParams 读。 */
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
