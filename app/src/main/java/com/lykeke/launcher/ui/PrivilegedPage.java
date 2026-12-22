package com.lykeke.launcher.ui;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.INavBarHost;
import com.lykeke.launcher.domain.IStatusBarHost;
import com.lykeke.launcher.domain.IWindowController;
import com.lykeke.launcher.domain.NoForceStopPolicy;
import com.lykeke.launcher.domain.SteeringKeySettings;
import com.lykeke.launcher.domain.SystemWindowProbe;
import com.lykeke.launcher.domain.UnavailableNavBarHost;
import com.lykeke.launcher.domain.UnavailableStatusBarHost;
import com.lykeke.launcher.domain.WindowLayerPolicy;

import android.widget.LinearLayout;

/**
 *
 * <hr>
 * <p><b>这一页存在的唯一理由</b>：把「需要权限 / 厂商能力」的五件事放在一处，
 * 每一件都写成三段——<b>能做什么 / 做不到的为什么 / 怎么接上</b>。
 * 写成一句「本机不支持」是免责声明，不是说明，派单明令不许。
 *
 * <p><b>本类一行判定都不写</b>：能做什么全在 {@link INavBarHost} /
 * {@link IStatusBarHost} / {@link IWindowController} 的实现里，本类连
 * {@code Build.VERSION} 都不碰。跳转（无障碍设置页 / Dock 隐藏设置页）也不在本类，
 * 由 {@link Navigations} 注入——{@code ui/} 不许 {@code startActivity}，
 * 那是 {@code ProbeWriteLayeringTest} 钉着的分层红线。
 *
 * <p><b>置灰项的处置</b>：{@code setEnabled(false)} + {@code setFocusable(false)}。
 * 两条一起做——只置灰不摘焦点的话，各家固件仍会把焦点停在灰按钮上，用户按确认键
 * 却什么都没发生，那正是「点了没反应」。
 *
 * <p><b>方向键可达</b>：页内全部是可聚焦按钮，接在 {@link FocusChain} 的闭合链上。
 */
public class PrivilegedPage extends LinearLayout {

    /**
     * 本页需要的两条跳转（由组合根实现，UI 层不碰 {@code startActivity}）。
     *
     * <p>抽成接口而不是直接调 {@code data/SettingsDestinationLauncher}：
     * {@code ARCHITECTURE.md} §1.2 禁止 UI 直接 new data 类，且 JVM 单测里
     * 那两个跳转本来也跑不了——注入之后本页可以被完全假实现驱动。
     */
    public interface Navigations {

        /**
         * 打开系统的无障碍设置页。
         *
         * @return true 表示真的跳过去了
         */
        boolean openAccessibilitySettings();

        /** 打开 Dock 的按包名隐藏设置（页面内那一段）。 */
        void openDockHideSettings();
    }

    /**
     * 窗口操作针对的窗口 id。
     *
     * <p>取 {@code pip} 浮窗的标识：那是本工程里由用户主动开关、最可能被调整层级的那一个。
     * 与 {@code floatball/OverlayWindowController} 的 id 命名同一套约定。
     */
    static final String WINDOW_ID = "pip_float";

    /**
     * 本机是否具备强制停止权限（由组合根探测后注入）。
     *
     * {@code checkCallingOrSelfPermission} 探测后注入。manifest 没声明
     * {@code KILL_BACKGROUND_PROCESSES} 时探测如实返回 false，置灰与原因文案照旧；
     * 有平台签名并补上权限时这一项自动可用，界面一行不用改。
     */
    private boolean killPermissionAvailable;

    /** 组合根注入权限探测结果（{@code PrivilegedEntry} 在造页后调用一次）。 */
    public void setKillPermissionAvailable(boolean available) {
        this.killPermissionAvailable = available;
    }

    private final Activity host;
    private final INavBarHost navHost;
    private final IStatusBarHost statusBarHost;
    private final IWindowController windowController;
    private final SteeringKeySettings steeringSettings;
    private final DockHideSummary dockHide;
    private final Navigations navigations;

    private TextView navState;
    private TextView navReason;
    private TextView dockStatus;
    private TextView statusBarState;
    private TextView steeringState;
    private TextView steeringRisk;
    private TextView windowState;
    private TextView windowProbe;
    private TextView statusText;
    private Button navGrant;
    private Button steeringToggle;
    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.privileged_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChromeTheme();
                        }
                    });
        }
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.privileged_section_nav, R.id.privileged_section_dock,
                R.id.privileged_section_statusbar, R.id.privileged_section_steering,
                R.id.privileged_section_window);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_privileged_close, R.id.btn_privileged_nav_back,
                R.id.btn_privileged_nav_home, R.id.btn_privileged_nav_recents,
                R.id.btn_privileged_nav_off, R.id.btn_privileged_nav_grant,
                R.id.btn_privileged_dock_open, R.id.btn_privileged_statusbar_toggle,
                R.id.btn_privileged_steering_toggle, R.id.btn_privileged_window_alpha_down,
                R.id.btn_privileged_window_alpha_up, R.id.btn_privileged_window_hide,
                R.id.btn_privileged_window_raise);
    }
    private Button hideStatusBar;

    /**
     * 生产构造：五个能力全部经接口注入。
     *
     * @param activity         宿主
     * @param navHost          导航栏动作出口
     * @param statusBarHost    状态栏隐藏位出口
     * @param windowController 窗口层级出口
     * @param steeringSettings 转向盘键配置
     * @param dockHide         按包名隐藏 Dock 的现状摘要
     * @param navigations      两条跳转；null 时两个按钮只写提示不做动作
     * @param onClose          关闭回调；null 时页内「返回」隐藏
     */
    public PrivilegedPage(Activity activity, INavBarHost navHost, IStatusBarHost statusBarHost,
                          IWindowController windowController, SteeringKeySettings steeringSettings,
                          DockHideSummary dockHide, Navigations navigations,
                          View.OnClickListener onClose) {
        super(activity);
        setOrientation(VERTICAL);
        this.host = activity;
        this.navHost = navHost;
        this.statusBarHost = statusBarHost;
        this.windowController = windowController;
        this.steeringSettings = steeringSettings;
        this.dockHide = dockHide;
        this.navigations = navigations;
        if (activity != null) {
            LayoutInflater.from(activity).inflate(R.layout.page_privileged, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindNavActions();
        bindGrant();
        bindDock();
        bindStatusBar();
        bindSteering();
        bindWindow();
        render();
        FocusChain.link(this, findViewById(R.id.btn_privileged_close),
                findViewById(R.id.btn_privileged_window_raise));
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        navState = (TextView) findViewById(R.id.tv_privileged_nav_state);
        navReason = (TextView) findViewById(R.id.tv_privileged_nav_reason);
        dockStatus = (TextView) findViewById(R.id.tv_privileged_dock_status);
        statusBarState = (TextView) findViewById(R.id.tv_privileged_statusbar_state);
        steeringState = (TextView) findViewById(R.id.tv_privileged_steering_state);
        steeringRisk = (TextView) findViewById(R.id.tv_privileged_steering_risk);
        windowState = (TextView) findViewById(R.id.tv_privileged_window_state);
        windowProbe = (TextView) findViewById(R.id.tv_privileged_window_probe);
        statusText = (TextView) findViewById(R.id.tv_privileged_status);
        navGrant = (Button) findViewById(R.id.btn_privileged_nav_grant);
        steeringToggle = (Button) findViewById(R.id.btn_privileged_steering_toggle);
        hideStatusBar = (Button) findViewById(R.id.btn_privileged_statusbar_toggle);
    }

    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        PagePanelStyle.applyPageInset(this);
            bindGlass();
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_privileged_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    // ---------------- ① 导航栏动作 ----------------

    private void bindNavActions() {
        bindNav(R.id.btn_privileged_nav_back, INavBarHost.ACTION_BACK,
                R.string.privileged_nav_done_back);
        bindNav(R.id.btn_privileged_nav_home, INavBarHost.ACTION_HOME,
                R.string.privileged_nav_done_home);
        bindNav(R.id.btn_privileged_nav_recents, INavBarHost.ACTION_RECENTS,
                R.string.privileged_nav_done_recents);
        bindNav(R.id.btn_privileged_nav_off, INavBarHost.ACTION_DISPLAY_OFF,
                R.string.privileged_nav_done_off);
    }

    /**
     * 一个动作按钮：能执行就接动作，不能就置灰 + 摘焦点。
     *
     * @param viewId  按钮 id
     * @param action  {@link INavBarHost} 的动作号
     * @param doneRes 成功回执
     */
    private void bindNav(int viewId, final int action, final int doneRes) {
        Button button = (Button) findViewById(viewId);
        if (button == null) {
            return;
        }
        boolean usable = navHost != null && navHost.canPerform(action);
        applyEnabled(button, usable);
        if (!usable) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                runNav(action, doneRes);
            }
        });
    }

    private void runNav(int action, int doneRes) {
        boolean done = navHost != null && navHost.perform(action);
        if (done) {
            setStatus(getContext().getString(doneRes));
            return;
        }
        String reason = navHost == null ? "" : navHost.reasonOf(action);
        setStatus(getContext().getString(R.string.privileged_nav_failed, reason));
    }

    /** 「去打开无障碍服务」：跳系统无障碍设置页（跳转经注入，UI 层不 startActivity）。 */
    private void bindGrant() {
        if (navGrant == null) {
            return;
        }
        navGrant.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (navigations == null) {
                    return;
                }
                // 跳不过去也要给完整路径（那一行本来就常驻在页面里），不许点了没反应
                boolean opened = navigations.openAccessibilitySettings();
                setStatus(opened ? R.string.privileged_nav_grant_opened
                        : R.string.privileged_nav_grant_hint);
            }
        });
    }

    /** 三个动作都不通时才出「去授权」：版权够着就没什么可授的。 */
    private void renderGrant() {
        if (navGrant == null) {
            return;
        }
        boolean needsGrant = navHost != null && !navHost.canPerform(INavBarHost.ACTION_BACK);
        navGrant.setVisibility(needsGrant ? VISIBLE : GONE);
        navGrant.setFocusable(needsGrant);
    }

    // ---------------- ② 按包名隐藏 Dock ----------------

    private void bindDock() {
        Button open = (Button) findViewById(R.id.btn_privileged_dock_open);
        if (open == null) {
            return;
        }
        boolean usable = dockHide != null && dockHide.supported();
        applyEnabled(open, usable);
        if (!usable) {
            return;
        }
        open.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (navigations == null) {
                    return;
                }
                navigations.openDockHideSettings();
                setStatus(R.string.privileged_dock_opened);
            }
        });
    }

    // ---------------- ③ 状态栏隐藏位 ----------------

    private void bindStatusBar() {
        if (hideStatusBar == null) {
            return;
        }
        boolean usable = statusBarHost != null && statusBarHost.isSupported();
        applyEnabled(hideStatusBar, usable);
        if (!usable) {
            return;
        }
        hideStatusBar.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean hidden = !statusBarHost.isStatusBarHidden();
                boolean done = statusBarHost.setStatusBarHidden(hidden);
                setStatus(done ? R.string.privileged_statusbar_done
                        : R.string.privileged_statusbar_failed);
                renderStatusBar();
            }
        });
    }

    // ---------------- ④ 转向盘键 ----------------

    private void bindSteering() {
        if (steeringToggle == null) {
            return;
        }
        steeringToggle.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSteering();
            }
        });
    }

    /**
     * 切换「强制停止」开关。
     *
     * <p><b>打开之前先判权限</b>：本工程没有 {@code KILL_BACKGROUND_PROCESSES}，
     * 所以点了「打开」只回一句「缺什么权限 + 看文档」，开关状态一个字不改——
     * 保存一个用不上的「已开启」，就是派单禁止的假支持。
     * <b>关闭永远允许</b>：用户任何时候都必须能把它关掉。
     */
    private void toggleSteering() {
        if (steeringSettings == null) {
            return;
        }
        boolean current = steeringSettings.forceStopEnabled();
        if (!current && !forceStopAvailable()) {
            setStatus(R.string.privileged_steering_denied);
            return;
        }
        boolean next = !current;
        steeringSettings.setForceStopEnabled(next);
        setStatus(next ? R.string.privileged_steering_toggled_on
                : R.string.privileged_steering_toggled_off);
        renderSteering();
    }

    // ---------------- ⑤ 窗口层级 ----------------

    private void bindWindow() {
        bindWindowButton(R.id.btn_privileged_window_alpha_down, false);
        bindWindowButton(R.id.btn_privileged_window_alpha_up, true);
        Button hide = (Button) findViewById(R.id.btn_privileged_window_hide);
        if (hide != null) {
            hide.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleHidden();
                }
            });
        }
        Button raise = (Button) findViewById(R.id.btn_privileged_window_raise);
        if (raise != null) {
            raise.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean done = windowController != null
                            && windowController.raiseOwnWindow(WINDOW_ID);
                    setStatus(done ? R.string.privileged_window_done_raise
                            : R.string.privileged_window_no_window);
                    renderWindow();
                }
            });
        }
    }

    /** 透明度增减按钮：{@code up} true 表示调浓。 */
    private void bindWindowButton(int viewId, final boolean up) {
        Button button = (Button) findViewById(viewId);
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                stepAlpha(up);
            }
        });
    }

    private void stepAlpha(boolean up) {
        if (windowController == null) {
            return;
        }
        float current = windowController.alphaOf(WINDOW_ID);
        float next = WindowLayerPolicy.stepAlpha(current, up);
        boolean done = windowController.setOwnWindowAlpha(WINDOW_ID, next);
        if (done) {
            setStatus(getContext().getString(R.string.privileged_window_done_alpha,
                    formatOpacityPercent(next)));
        } else {
            setStatus(R.string.privileged_window_no_window);
        }
        renderWindow();
    }

    private void toggleHidden() {
        if (windowController == null) {
            return;
        }
        boolean hide = !windowController.isHidden(WINDOW_ID);
        windowController.setOwnWindowHidden(WINDOW_ID, hide);
        renderWindow();
    }

    // ---------------- 渲染 ----------------

    /** 唯一的渲染入口：五段各自刷一次。 */
    void render() {
        renderNav();
        renderDock();
        renderStatusBar();
        renderSteering();
        renderWindow();
    }

    private void renderNav() {
        if (navState != null) {
            String text;
            boolean backUsable = navHost != null && navHost.canPerform(INavBarHost.ACTION_BACK);
            boolean offUsable = navHost != null
                    && navHost.canPerform(INavBarHost.ACTION_DISPLAY_OFF);
            if (!backUsable) {
                text = getContext().getString(R.string.privileged_nav_state_blocked,
                        navHost == null ? UnavailableNavBarHost.REASON_NO_GLOBAL_ACTION
                                : navHost.reasonOf(INavBarHost.ACTION_BACK));
            } else if (!offUsable) {
                // 息屏要 28 起；能调但说不清具体版本时也不报数字，只说「这一档没有」
                String reason = navHost == null ? "" : navHost.displayOffReason();
                text = getContext().getString(R.string.privileged_nav_state_partial, reason);
            } else {
                text = getContext().getString(R.string.privileged_nav_state_ready);
            }
            navState.setText(text);
        }
        if (navReason != null) {
            // 「接管系统导航栏窗口」做不到的原因常驻显示：这一句是本页最该被读到的一句
            navReason.setText(navHost == null
                    ? UnavailableNavBarHost.REASON_NO_NAV_WINDOW : navHost.navWindowReason());
        }
        renderGrant();
    }

    private void renderDock() {
        if (dockStatus == null) {
            return;
        }
        if (dockHide == null || !dockHide.supported()) {
            dockStatus.setText(R.string.privileged_dock_status_unsupported);
            return;
        }
        dockStatus.setText(getContext().getString(R.string.privileged_dock_status,
                getContext().getString(dockHide.enabled()
                        ? R.string.dock_hide_switch_on : R.string.dock_hide_switch_off),
                dockHide.count()));
    }

    private void renderStatusBar() {
        if (statusBarState == null) {
            return;
        }
        boolean usable = statusBarHost != null && statusBarHost.isSupported();
        if (hideStatusBar != null) {
            applyEnabled(hideStatusBar, usable);
        }
        if (!usable) {
            String reason = statusBarHost == null
                    ? UnavailableStatusBarHost.REASON_NO_PERMISSION
                    : statusBarHost.unavailableReason();
            statusBarState.setText(getContext().getString(R.string.privileged_statusbar_state,
                    reason));
            if (hideStatusBar != null) {
                hideStatusBar.setText(R.string.privileged_statusbar_toggle);
            }
            return;
        }
        // 可用时状态行读的是同一个落盘开关（与 Dock 设置页共用一个键），
        // 按钮字样按此刻的真实隐藏态取反——不再恒写「本机不可用」。
        boolean hidden = statusBarHost.isStatusBarHidden();
        statusBarState.setText(getContext().getString(R.string.privileged_statusbar_state_ready,
                getContext().getString(hidden
                        ? R.string.dock_hide_switch_on : R.string.dock_hide_switch_off)));
        if (hideStatusBar != null) {
            hideStatusBar.setText(hidden
                    ? R.string.privileged_statusbar_show : R.string.privileged_statusbar_hide);
        }
    }

    private void renderSteering() {
        if (steeringState == null) {
            return;
        }
        boolean enabled = steeringSettings != null && steeringSettings.forceStopEnabled();
        boolean available = forceStopAvailable();
        int packages = steeringSettings == null ? 0 : steeringSettings.forceStopPackages().size();
        String text;
        if (!enabled) {
            text = getContext().getString(R.string.privileged_steering_state_safe);
        } else if (!available) {
            text = getContext().getString(R.string.privileged_steering_state_blocked);
        } else if (packages == 0) {
            text = getContext().getString(R.string.privileged_steering_state_empty);
        } else {
            text = getContext().getString(R.string.privileged_steering_state_risky,
                    steeringSettings.forceStopPackages().toString());
        }
        steeringState.setText(text);
        if (steeringToggle != null) {
            steeringToggle.setText(enabled ? R.string.privileged_steering_on
                    : R.string.privileged_steering_off);
            // 开关本身永远可点：用户任何时候都必须能把它关掉
            applyEnabled(steeringToggle, true);
        }
        if (steeringRisk != null) {
            // 风险说明常驻，且与本段同进同出：删掉它这条开关就不合格
            steeringRisk.setText(NoForceStopPolicy.FORCE_STOP_RISK);
            steeringRisk.setVisibility(VISIBLE);
        }
    }

    private void renderWindow() {
        if (windowState == null) {
            return;
        }
        float alpha = windowController == null ? 1f : windowController.alphaOf(WINDOW_ID);
        boolean hidden = windowController != null && windowController.isHidden(WINDOW_ID);
        windowState.setText(getContext().getString(R.string.privileged_window_state,
                formatOpacityPercent(alpha),
                getContext().getString(hidden ? R.string.privileged_window_hidden
                        : R.string.privileged_window_shown)));
        if (windowProbe != null) {
            SystemWindowProbe probe = windowController == null
                    ? SystemWindowProbe.none(UnavailableStatusBarHost.REASON_NO_PERMISSION)
                    : windowController.probeSystemWindows();
            windowProbe.setText(getContext().getString(R.string.privileged_window_probe,
                    probe.detail()));
        }
    }

    /** 透明度按百分比显示（如 100%），不借用对比度的 :1 格式。 */
    private static String formatOpacityPercent(float alpha) {
        return Math.round(alpha * 100f) + "%";
    }

    /** 置灰 + 摘焦点两条一起做（见类注释）。 */
    private static void applyEnabled(Button button, boolean usable) {
        button.setEnabled(usable);
        button.setFocusable(usable);
        button.setAlpha(usable ? 1f : 0.4f);
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    private void setStatus(String text) {
        if (statusText != null) {
            statusText.setText(text == null ? "" : text);
        }
    }

    /**
     * 强制停止执行器在本机是否可用。
     *
     */
    private boolean forceStopAvailable() {
        return killPermissionAvailable;
    }

    // ---------------- 装配用的小值对象 ----------------

    /** 按包名隐藏 Dock 的现状摘要（UI 只读这三项，不认识落盘实现）。 */
    public static final class DockHideSummary {

        private final boolean supported;
        private final boolean enabled;
        private final int count;

        /**
         * @param supported 本机这一档能不能判前台应用
         * @param enabled   用户有没有打开按包名隐藏
         * @param count     清单里有几个应用
         */
        public DockHideSummary(boolean supported, boolean enabled, int count) {
            this.supported = supported;
            this.enabled = enabled;
            this.count = count;
        }

        /** 本机能不能用。 */
        public boolean supported() {
            return supported;
        }

        /** 用户开没开。 */
        public boolean enabled() {
            return enabled;
        }

        /** 清单里几个应用。 */
        public int count() {
            return count;
        }
    }

    /**
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面——
     * 用户在设置里改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

}
