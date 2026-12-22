package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * <p><b>它把四件事接起来，一件判定都不自己做</b>：
 * <ol>
 *   <li><b>数据</b>——监听 {@link AlertAggregator#shared()}；「该显示哪一条」归聚合器，
 *       本类只读 {@code current()} / {@code refresh()}，从不自己比等级；</li>
 *   <li><b>抑制</b>——六场景读数从<b>既有宿主</b>现取（编辑态 / 全屏页 / 抽屉与菜单 /
 *       内嵌壳），交给 {@link AlertSuppression} 合成；判据缺失的两场如实报
 *       {@link AlertSuppression#UNKNOWN}，不拿 {@code false} 顶替；</li>
 *   <li><b>时序</b>——{@link AlertBandSchedule} 管最短 3s、值变化不重新计时、BACK 手收；</li>
 *   <li><b>焦点与触摸</b>——{@link AlertBandKeyRoute} 管六个键的去向（含 BACK「先收带」），
 *       触摸由 {@link AlertBandView} 自己吃（点任意处 = ENTER），带外不拦。</li>
 * </ol>
 *
 * <p><b>带为什么不是真正的焦点视图</b>：§4A.8 的核心原则是「带默认<b>不进</b>主焦点链」。
 * 只要它是一个 {@code focusable=true} 的子视图，系统的几何焦点搜索就可能从 Dock 任意一格
 * 按 UP 直接落上去——而 §4A.8.2 明写「非最后一站的 UP <b>不跳到带</b>」。那是框架行为，
 * 拦不住。所以带全程 {@code focusable=false}；「焦点在查看上」是本类的一个布尔
 * （{@link #bandSelected}），焦点环由 {@link AlertBandView#setChipSelected} 自己画。
 * 于是「唯一入口 = Dock 最后一站 UP」在框架层面成立，而不只是靠我们记得。
 *
 * <p><b>开关关着时零成本</b>：{@link AlertFeature#enabled()} 为 false（出厂默认）时本类
 * 不建视图、不登记监听，{@link #handleKeyDown(int)} 第一句就返回，
 * 桌面行为与本功能加入之前一字不差。
 */
final class AlertBandHost {

    /** 打开告警详情的出口。 */
    private final Runnable openDetail;

    private final LauncherActivity host;

    /** 带视图；开关关闭时为 null。 */
    private AlertBandView band;

    /** 显隐时序（最短 3s / 不重新计时 / 手收记忆）。 */
    private final AlertBandSchedule schedule = new AlertBandSchedule();

    /** 焦点此刻是否停在「查看」上（{@link #bandSelected} 为 true 时带画焦点环）。 */
    private boolean bandSelected;

    /** 是否已登记聚合器监听（避免重复登记）。 */
    private boolean listening;

    /** 上一拍的抑制结论（判「抑制是不是刚结束」）。 */
    private int lastVerdict = AlertSuppression.NOT_SUPPRESSED;

    /** 最近一次「补出」由哪一场抑制结束触发（验证记录用）。 */
    private int lastReleasedScene = AlertSuppression.SCENE_COUNT;

    /** 3s 边界上的单次重估（不排循环）。 */
    private final Runnable reevaluate = new Runnable() {
        @Override
        public void run() {
            evaluate(System.currentTimeMillis());
        }
    };

    /**
     * @param host       宿主桌面（六场景判据与焦点出口都在它手上）
     * @param openDetail 打开告警详情的出口；null 时不建动作片
     */
    AlertBandHost(LauncherActivity host, Runnable openDetail) {
        this.host = host;
        this.openDetail = openDetail;
    }

    /**
     * 装配。
     *
     * @param activity   宿主桌面
     * @param root       桌面根容器（带是它的顶层浮层）
     * @param dock       Dock 栏（带的左右与高度跟它走）
     * @param openDetail 打开告警详情的出口
     * @return 装配好的宿主；开关关闭时返回已禁用实例（各处调用都是安全空操作）
     */
    static AlertBandHost attach(LauncherActivity activity, FrameLayout root, DockBarView dock,
                                Runnable openDetail) {
        AlertBandHost alertBand = new AlertBandHost(activity, openDetail);
        if (!AlertFeature.enabled() || root == null) {
            return alertBand;
        }
        alertBand.install(root, dock);
        return alertBand;
    }

    private void install(FrameLayout root, DockBarView dock) {
        band = new AlertBandView(root.getContext());
        band.applyDayNightMode(PageNightMode.mode());
        band.setOnActivate(openDetail);
        band.setOpenDetail(openDetail);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.BOTTOM;
        root.addView(band, params);
        AlertBandTouch.applyTo(band, false);
        layoutUnder(dock);
        AlertAggregator.shared().addListener(aggregatorListener);
        listening = true;
        evaluate(System.currentTimeMillis());
    }

    /**
     * 把带贴在 Dock 上沿（§4A.3：同宽 / 贴住 / 同高）。
     *
     * <p>用 Dock 的<b>实测矩形</b>而不是 XML 里那几个 12dp / 64dp：Dock 高度有三档且用户可调
     * （{@code DockBarView#applyDockHeight}），带必须跟着走，否则换档之后带与 Dock 之间
     * 会裂开一条缝，或者压住 Dock。
     *
     * @param dock Dock 栏；null 或还没布局时不改（不猜一个数）
     */
    void layoutUnder(DockBarView dock) {
        if (band == null || dock == null) {
            return;
        }
        ViewGroup.LayoutParams raw = band.getLayoutParams();
        View parent = (View) dock.getParent();
        if (!(raw instanceof FrameLayout.LayoutParams) || parent == null) {
            return;
        }
        if (parent.getHeight() <= 0 || dock.getHeight() <= 0) {
            return;     // 还没量过：等下一次 layout 再对齐
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) raw;
        int[] rect = AlertBandGeometry.rectOf(dock.getLeft(), dock.getRight(),
                dock.getTop(), dock.getHeight());
        params.leftMargin = rect[0];
        params.rightMargin = Math.max(0, parent.getWidth() - rect[2]);
        params.height = AlertBandGeometry.heightOf(rect);
        // 下沿贴 Dock 上沿、间隙 0dp（§4A.3 第 2 行 + 第 7 行）
        params.bottomMargin = Math.max(0, parent.getHeight() - rect[3]
                - AlertBandGeometry.GAP_DP);
        band.setLayoutParams(params);
    }

    /** 切日夜档（桌面切档时由宿主转发一次）。 */
    void applyDayNight(int mode) {
        if (band != null) {
            band.applyDayNightMode(mode);
        }
    }

    // ---------------- 数据 / 抑制 / 时序 ----------------

    /** 聚合器的状态变化落到带上（回调线程可能是读数线程，统一切回主线程）。 */
    private final AlertAggregator.Listener aggregatorListener = new AlertAggregator.Listener() {
        @Override
        public void onAlertChanged(AlertState state) {
            host.mainHandler.post(reevaluate);
        }
    };

    /** 抑制结束时回读一次源（生产实现就是聚合器的 refresh，§4A.6 判据 1）。 */
    private final AlertBandSchedule.Resampler resampler = new AlertBandSchedule.Resampler() {
        @Override
        public AlertState read(long nowMs) {
            return AlertAggregator.shared().refresh(nowMs);
        }
    };

    /**
     * 重算一拍：六场景 → 时序 → 视图。
     *
     * @param nowMs 本拍时刻
     */
    void evaluate(long nowMs) {
        if (band == null) {
            return;
        }
        AlertSuppression.Result result = AlertSuppression.evaluate(readScenes());
        AlertBandSchedule.Plan plan = schedule.tick(result.verdict,
                AlertAggregator.shared().current(), nowMs, resampler);
        if (AlertSuppression.shouldResample(lastVerdict, result.verdict)) {
            // 判据 1 已由 schedule 内部回读过一次；这里只记下是哪一场结束，供验证记录对账。
            lastReleasedScene = result.scene;
        }
        lastVerdict = result.verdict;
        band.bind(plan.state);
        AlertBandTouch.applyTo(band, plan.visible);
        band.setChipSelected(bandSelected && plan.visible);
        if (plan.visible) {
            layoutUnder(host.dockBar);
            scheduleExpiry(plan.state, nowMs);
        } else {
            bandSelected = false;
            host.mainHandler.removeCallbacks(reevaluate);
        }
    }

    /**
     * 在 3s 边界上排<b>一次</b>重估。
     *
     * <p>为什么需要：告警源消失后可能不再推送（OBD 断开 / 用户退出车辆模式），
     * 聚合器的清除要等满 ttl 才生效，而「满的那一刻」没人再来问一次。
     *
     * <p><b>只排一次、到期就停</b>：到期那一拍若带仍该在（返回 {@code false}），
     * 说明是「告警还在」这一档——那就不再重排，等下一次告警回调或按键把它叫醒。
     * 否则一条长期存在的告警会让这个 Handler 每 3 秒空转一次，在没有熄屏事由的老车机上
     * 是纯白耗电。
     */
    private boolean scheduleExpiry(AlertState state, long nowMs) {
        host.mainHandler.removeCallbacks(reevaluate);
        if (!state.isAlarm()) {
            return false;
        }
        long due = nowMs + Math.max(0L, state.ttl());
        long since = state.since();
        if (since > 0L) {
            due = Math.min(due, since + state.ttl());
        }
        if (due <= nowMs) {
            return false;       // 已经到期：下一次回调自会重估，不再空排
        }
        host.mainHandler.postDelayed(reevaluate, due - nowMs + 16L);
        return true;
    }

    /**
     * 六场景读数：<b>只问既有宿主要状态，不新建任何真相</b>。
     *
     * <p>每一行的来源都在这里，缺的那两场也写明缺什么——这是
     * {@link AlertSuppression} 类注释里那张表在代码侧的对应物。
     */
    private AlertSuppression.Inputs readScenes() {
        boolean editing = host.designerHost != null && host.designerHost.isEditing();
        // 全屏页与歌词舞台是两个宿主，任一个开着都算「全屏页」这一场（§4A.6 第二行）。
        boolean fullPage = (host.pages != null && host.pages.isPageOpen()) || lyricStageShowing();
        boolean drawerMenu = drawerVisible() || quickMenuShowing() || anyModalLayerOpen();
        boolean hostEmbed = host.embedHost != null && host.embedHost.isEmbedded();
        return new AlertSuppression.Inputs(
                AlertSuppression.of(editing),
                AlertSuppression.of(fullPage),
                // 小窗展开态 320x208：该形态在工程里不存在 → 无法判定（缺的是那个形态本身）
                AlertSuppression.UNKNOWN,
                AlertSuppression.of(drawerMenu),
                AlertSuppression.of(hostEmbed),
                // 导航 / 音乐小窗：导航小窗没有静态读数，音乐小窗不存在 → 无法判定
                AlertSuppression.UNKNOWN);
    }

    /** 全屏歌词舞台（BACK 层清单里也有一层，是桌面的全屏层）。 */
    private boolean lyricStageShowing() {
        return host.inputRoute != null && host.inputRoute.isLyricStageShowing();
    }

    /** 应用抽屉。 */
    private boolean drawerVisible() {
        return host.drawerOverlay != null && host.drawerOverlay.getVisibility() == View.VISIBLE;
    }

    /** 桌面快捷菜单。 */
    private boolean quickMenuShowing() {
        return host.quickMenu != null && host.quickMenu.isShowing();
    }

    /**
     * 其余同族弹层：应用选择弹层 / 长按菜单 / 音量弹窗 / 使用说明 / Dock 重排。
     *
     * <p>它们与抽屉、快捷菜单是同一个理由（§4A.6 第四行「弹层之上不该再浮一层」），
     * 所以合成一场。
     */
    private boolean anyModalLayerOpen() {
        return host.inputRoute != null
                && (host.inputRoute.isPickerOpen()
                || host.inputRoute.isContextMenuOpen()
                || host.inputRoute.isVolumePanelShowing()
                || host.inputRoute.isGuideOpen()
                || host.inputRoute.isReordering());
    }

    // ---------------- 按键与焦点（§4A.8.2 那张表） ----------------

    /**
     * 一次按下。
     *
     * @param keyCode 键码
     * @return true 表示本类消费了这个键
     */
    boolean handleKeyDown(int keyCode) {
        if (band == null || !schedule.isVisible()) {
            return false;
        }
        int route = AlertBandKeyRoute.onBandKey(keyCode, schedule.isVisible(), bandSelected,
                dockOnLastStation(), schedule.shownState().focusable());
        if (!AlertBandKeyRoute.consumes(route)) {
            return false;
        }
        apply(route);
        return true;
    }

    /** 执行一个路由结论。 */
    private void apply(int route) {
        switch (route) {
            case AlertBandKeyRoute.FOCUS_ACTION:
                bandSelected = true;
                if (band != null) {
                    band.setChipSelected(true);
                }
                return;
            case AlertBandKeyRoute.STAY_ON_BAND:
                return;
            case AlertBandKeyRoute.DOCK_LAST_SLOT:
                leaveBand();
                return;
            case AlertBandKeyRoute.OPEN_DETAIL:
                if (openDetail != null) {
                    openDetail.run();
                }
                return;
            case AlertBandKeyRoute.RETRACT_BAND:
                retractBand();
                return;
            case AlertBandKeyRoute.DESKTOP_CONTENT:
            default:
                return;
        }
    }

    /**
     * 收带（§4A.8.2 BACK 的唯一动作）：一次只做一件事——收带，焦点回 Dock 最后一站，不掉桌面。
     *
     * <p>BACK 有两条入口：实体键 / 悬浮返回钮走 {@link LauncherBackRouter} 的层动作，
     * 焦点在带上时走 {@link AlertBandKeyRoute#RETRACT_BAND}。两条都必须给出同一个结果，
     * 所以「收带 + 回焦点 + 落视图」只写在这里一处，两条路都调它。
     *
     * @return true 表示本来就在屏上、这次真的收掉了
     */
    boolean retractBand() {
        if (!schedule.retract()) {
            return false;
        }
        leaveBand();
        if (band != null) {
            AlertBandTouch.applyTo(band, false);
        }
        return true;
    }

    /** 焦点回 Dock 最后一站（唯一出口；「焦点不许掉到桌面」就落在这一句）。 */
    private void leaveBand() {
        bandSelected = false;
        if (band != null) {
            band.setChipSelected(false);
        }
        View last = lastDockStation();
        if (last != null) {
            last.requestFocus();
        }
    }

    /**
     * 焦点此刻是不是在 Dock 最后一站（临态宽格 = 媒体宽格）。
     *
     * <p>不引 Dock 的私有字段：站就是 Dock 的最后一个可获焦子视图，
     * 与 §3.5 那张站序表的最后一行（临态宽格）是同一个东西。
     */
    private boolean dockOnLastStation() {
        View last = lastDockStation();
        return last != null && last.isFocused();
    }

    /** Dock 最后一站（最后一个可见且可获焦的子视图）。 */
    private View lastDockStation() {
        ViewGroup dock = host.dockBar;
        if (dock == null) {
            return null;
        }
        for (int i = dock.getChildCount() - 1; i >= 0; i--) {
            View child = dock.getChildAt(i);
            if (child != null && child.getVisibility() == View.VISIBLE && child.isFocusable()) {
                return child;
            }
        }
        return null;
    }

    /** 焦点此刻是否在带上（诊断与单测读）。 */
    boolean bandSelected() {
        return bandSelected;
    }

    /** 带此刻是否在屏上（验收读）。 */
    boolean bandVisible() {
        return schedule.isVisible();
    }

    /** 本轮的焦点站数（§4A.8.1：① 8 / ② 无动作 8 / ② 有动作 9）。 */
    int stationCount() {
        return AlertBandKeyRoute.stationCount(dockStations(), schedule.shownState().focusable());
    }

    /** Dock 站数：快捷 ×3 + 应用 ×2 + 读数 ×2 + 临态宽格 ×1 = 8（§3.5 口径）。 */
    static int dockStations() {
        return DockQuickSlotRow.MAX_CELLS + DockBarView.APP_CELLS + 2 + 1;
    }

    /** 最近一次「补出」由哪一场抑制结束触发；没发生过返回 {@link AlertSuppression#SCENE_COUNT}。 */
    int lastReleasedScene() {
        return lastReleasedScene;
    }

    /** 摘监听与视图（桌面 onDestroy；聚合器是进程单例，不能钉住已销毁的桌面）。 */
    void release() {
        host.mainHandler.removeCallbacks(reevaluate);
        if (listening) {
            AlertAggregator.shared().removeListener(aggregatorListener);
            listening = false;
        }
        if (band != null && band.getParent() instanceof ViewGroup) {
            ((ViewGroup) band.getParent()).removeView(band);
        }
        band = null;
    }
}
