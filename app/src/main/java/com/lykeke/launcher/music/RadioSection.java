package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.radio.RadioAvailability;

/**
 * 收音机态在音乐页上占的那一整块（UI 表现层）：读数面板 + 操作条 + 站点列表。
 *
 * <p><b>为什么要把三块打成一个容器</b>：它们仨的显隐、可用性、焦点域共享同一份状态
 * （「此刻是不是收音机来源」「连上没」），分散在页面里就要在三处各判一次显隐。
 * 打成一块以后，页面只要能说一句 {@link #apply(boolean, boolean)}，其余全在这里。
 *
 * <p><b>为什么三块各自成类</b>：读数面板要独占方向键、操作条是一排格子、站点列表
 * 是可滚动的一张表——三者的焦点行为与版式完全不同。合成一个类会立刻撞 500 行门槛，
 * 也会让「改调频按键」和「改列表行高」两件事缠在一起。
 *
 * <p><b>焦点顺序</b>：面板 → 操作条 → 站点列表。方向键在这三段之间靠焦点树自然流转；
 * 面板内部消费上下键（旋钮调频），要离开面板请长按下键或按 Tab（见
 * {@link RadioPanel}）。这条出入口是「方向键能走完全部功能」的关键。
 */
final class RadioSection extends LinearLayout {

    /** 三块之间的间距（dp）：8 的倍数。 */
    private static final int BLOCK_GAP_DP = 8;

    private final RadioPanel panel;
    private final RadioActionBar actions;
    private final RadioStationList stations;
    private RadioHost host;

    RadioSection(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);

        panel = new RadioPanel(context);
        actions = new RadioActionBar(context);
        stations = new RadioStationList(context);

        addView(panel, blockParams(0));
        addView(actions, blockParams(1));
        addView(stations, blockParams(2));
    }

    /** 三块的间距：第一块不留上边距，其余各留 8dp。 */
    private LayoutParams blockParams(int index) {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT);
        lp.topMargin = index == 0 ? 0 : dp(BLOCK_GAP_DP);
        return lp;
    }

    /** 挂上动作出口；三块共用同一份。 */
    void bind(RadioHost newHost) {
        this.host = newHost;
        panel.bind(newHost);
        actions.bind(newHost);
        stations.bind(newHost);
    }

    /**
     *
     * <p>三块的字色原来各自写的 {@code @color/fg} / {@code @color/muted_fg}，
     * 都是深色主题的固定件。音乐页接入日夜档后，日间档整页变白，
     * 这些字不跟着换就是「深字压深底」。这里一次转发给三块，不各写一遍。
     *
     * @param mode 日夜档（0 日 / 1 夜）
     */
    void setDayNightMode(int mode) {
        MusicTextTint.apply(panel, mode);
        MusicTextTint.apply(actions, mode);
        MusicTextTint.apply(stations, mode);
    }

    /**
     * 按当前态刷一次。
     *
     * @param radioSource 现在是不是收音机来源（决定整块的显隐）
     * @param takeFocus   要不要顺手把焦点抓到面板上（刚切进收音机态时为 true）
     */
    void apply(boolean radioSource, boolean takeFocus) {
        setVisibility(radioSource ? VISIBLE : GONE);
        if (!radioSource) {
            return;
        }
        panel.refresh();
        actions.applyEnabledState();
        stations.reload();
        if (takeFocus) {
            requestPanelFocus();
        }
    }

    /**
     *
     * <p><b>为什么这一段必须有</b>：绑定是异步的，几秒的空档里如果界面什么都不说，
     * 用户会以为没按上、接着按——而防重入会把后续点击判成 {@code BUSY}，
     * 用户体验就是「按了没反应，按好多次也没反应」。
     *
     * <p>连接期间操作条与站点列表都置灰：那时还没有可用的会话，按下去只会得到
     * 「收音机未连接」。读数面板则显式显示「正在连接」，不显示一个陈旧的频道号。
     *
     * @param connecting true 表示正在连接
     */
    void showConnecting(boolean connecting) {
        panel.showConnecting(connecting);
        actions.setConnecting(connecting);
        if (!connecting) {
            stations.reload();
        }
    }

    /**
     * 把焦点放到读数面板上。
     *
     * <p>post 一次：刚 {@code setVisibility(VISIBLE)} 的视图本帧还没布局，
     * 直接 {@code requestFocus()} 在部分固件上返回 false，焦点就落回桌面卡片了。
     */
    void requestPanelFocus() {
        panel.post(new Runnable() {
            @Override
            public void run() {
                panel.requestFocus();
            }
        });
    }

    /** 把焦点交给操作条（读数面板的长按下键 / Tab 出口）。 */
    void focusActions() {
        if (!RadioAvailability.canControl(host == null ? -1 : host.level())) {
            return;
        }
        actions.post(new Runnable() {
            @Override
            public void run() {
                if (!actions.focusFirst()) {
                    stations.focusFirst();
                }
            }
        });
    }

    /** 只刷读数（调频之后用；列表与结果不重读，省一次跨进程往返）。 */
    void refreshReadout() {
        panel.refresh();
    }

    /**
     * 一整套动作做完之后刷新三块。
     *
     * <p>搜台 / 扫描 / 收藏都会改车机那边的表，所以列表要重读；读数也要重读
     * （搜台会把频率换到搜到的台上）。
     */
    void refreshAll() {
        panel.refresh();
        stations.reload();
    }

    /** 读数面板（单测与焦点链检查用）。 */
    RadioPanel panel() {
        return panel;
    }

    /** 操作条。 */
    RadioActionBar actionBar() {
        return actions;
    }

    /** 站点列表。 */
    RadioStationList stationList() {
        return stations;
    }

    /** 整块是否可见（单测断言用）。 */
    boolean showing() {
        return getVisibility() == View.VISIBLE;
    }

    /** dp → px（四舍五入）。 */
    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }
}
