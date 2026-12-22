package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.R;
import com.lykeke.launcher.data.AndroidForegroundProbe;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.music.PlayingListener;
import com.lykeke.launcher.pip.FlyScreenService;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;

import java.util.List;

/**
 * 悬浮 Dock 的设置页（UI 表现层，由 {@code ui/PageOverlay} 弹层承载，不新增 Activity）。
 *
 * <p><b>四段</b>：开关 / 底样式三档 / 展开态预览 / 状态行。开关与样式都是「按一下立即生效
 * 并落盘」——车机熄火即断电，加一个「保存」按钮只会多一条丢配置的路径。
 *
 * <p><b>为什么有预览段</b>：展开态出现在<b>别的应用</b>上面，用户在本页里根本看不到它。
 * 没有预览就只能「开一下、退出去、看一眼、再回来改」，改一档三轮。
 * 预览段用的就是那一个 {@link DockOverlayRow} 与 {@link DockOverlayPlate}——同一份实现，
 * 不另画一份长得像的。
 *
 * <p><b>输入方式：触摸 + 方向键两套都要走完</b>（目标四类车机全有触摸屏，见项目约定 §1）：
 * 开关是按钮、样式是三选一按钮、预览里的应用格可获焦，触摸直接点、方向键自上而下走完，
 * 确认键执行；{@link FocusChain} 把动态生成的格子也串进链条。两套输入走的是同一批控件与
 * 同一条动作路径，不各写一份。
 *
 * <p><b>分层</b>：本页只 import {@code ui}（版面与取档）与 {@code desktop}（应用槽位实体），
 * 不碰 {@code data}、不自己开 SharedPreferences——落盘全在 {@link DockOverlaySettings}。
 */
public class DockOverlaySettingsPage extends LinearLayout {

    /** 样式按钮的个数与顺序，与 {@link DockOverlayStyle} 的三个常量一一对应。 */
    private static final int[] STYLE_LABELS = {
            R.string.dock_overlay_style_transparent,
            R.string.dock_overlay_style_semi,
            R.string.dock_overlay_style_gradient,
    };

    private final DockOverlaySettings settings;
    private final boolean night;

    private Button switchButton;
    private Button flyScreenButton;
    private TextView switchHint;
    private final Button[] styleButtons = new Button[DockOverlayStyle.STYLE_COUNT];
    private DockOverlayPlate previewPlate;
    private DockOverlayRow previewRow;
    private TextView statusText;

    private DockHideSectionBinder hideBinder;

    private StatusBarHideSectionBinder statusHideBinder;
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
            glass = new PageGlassBinder(this, R.id.dock_overlay_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(PageNightMode.isNight());
                        }
                    });
        }
        glass.bind();
    }

    /**
     * @param context  宿主 Context
     * @param settings 配置契约；读写全走它
     * @param slots    应用槽位清单来源，可为 null（预览段退化为「无应用入口」）
     * @param onClose  关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public DockOverlaySettingsPage(Context context, DockOverlaySettings settings,
                                   List<AppItem> slots, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.settings = settings;
        this.night = PageNightMode.isNight();
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_dock_overlay, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindSwitch();
        bindFlyScreenSwitch();
        bindStyles();
        bindPreviewSlots(slots);
        bindHideSection();
        bindStatusHideSection();
        render();
        FocusChain.link(this, findViewById(R.id.btn_dock_overlay_close),
                findViewById(R.id.btn_dock_overlay_switch));
    }

    // ---------------- 版面 ----------------

    /** 版面参数全部来自 {@link PagePanelStyle}，本类不写死圆角与内边距。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.dock_overlay_section_switch), night, false);
        PagePanelStyle.applySection(findViewById(R.id.fly_screen_section), night, false);
        PagePanelStyle.applySection(findViewById(R.id.dock_overlay_section_style), night, false);
        PagePanelStyle.applySection(findViewById(R.id.dock_overlay_section_preview), night, false);
        // 是一对相邻的开关，各自再包一层面板会像两块卡片。留白一律取 PagePanelStyle 的标准值，
        // 本类不写死任何边距数值。第三段此前漏了这一步（它一直是紧贴预览段），本轮一并补上。
        //
        // 取 dock_overlay_section_* 会拿到 null——那两个名字原本写在 <include android:id> 上，
        // 而 include 的 id 会替换掉被包含布局根节点的 id，于是两个名字都不在视图树里（见 XML 注释）。
        PagePanelStyle.applySectionGap(findViewById(R.id.dock_hide_section), false);
        PagePanelStyle.applySectionGap(findViewById(R.id.status_hide_section), false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean modeNight) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, modeNight,
                R.id.dock_overlay_section_switch,
                R.id.fly_screen_section,
                R.id.dock_overlay_section_style,
                R.id.dock_overlay_section_preview);
        FrostedPageChrome.refreshFrostedTree(this, modeNight);
        FrostedPageChrome.styleGlassButtons(this, modeNight,
                R.id.btn_dock_overlay_close,
                R.id.btn_dock_hide_switch,
                R.id.btn_dock_hide_pick,
                R.id.btn_dock_hide_grant,
                R.id.btn_status_hide_switch);
        renderSwitch(modeNight);
        renderStyles(modeNight);
        if (previewRow != null) {
            previewRow.applyNight(modeNight);
        }
    }

    private void collectViews() {
        switchButton = (Button) findViewById(R.id.btn_dock_overlay_switch);
        flyScreenButton = (Button) findViewById(R.id.btn_fly_screen_switch);
        switchHint = (TextView) findViewById(R.id.tv_dock_overlay_switch_hint);
        styleButtons[DockOverlayStyle.STYLE_TRANSPARENT] =
                (Button) findViewById(R.id.btn_dock_overlay_style_transparent);
        styleButtons[DockOverlayStyle.STYLE_SEMI] =
                (Button) findViewById(R.id.btn_dock_overlay_style_semi);
        styleButtons[DockOverlayStyle.STYLE_GRADIENT] =
                (Button) findViewById(R.id.btn_dock_overlay_style_gradient);
        previewPlate = (DockOverlayPlate) findViewById(R.id.dock_overlay_preview_plate);
        statusText = (TextView) findViewById(R.id.tv_dock_overlay_status);
    }

    /**
     *
     * <p><b>为什么这一段整块交给 {@link DockHideSectionBinder}</b>：开关 / 授权引导 /
     * 选应用 / 状态行四件事本身就是一个完整的小闭环（还要读探测器判本机支不支持），
     * 塞进本类会同时把单文件与单函数两道门槛撞破。本类只负责「把它挂上」。
     *
     * <p><b>探测器是全工程唯一那一份</b>：{@code data/AndroidForegroundProbe}——
     * 悬浮 Dock 服务与返回球用的都是它，三处判定不会各说各话。
     */
    private void bindHideSection() {
        if (getContext() == null) {
            return;
        }
        Context app = getContext().getApplicationContext();
        hideBinder = new DockHideSectionBinder(
                getContext() instanceof android.app.Activity
                        ? (android.app.Activity) getContext() : null,
                new DockHideSettings(SettingsStores.get(app)),
                new AndroidForegroundProbe(app));
        hideBinder.bind(findViewById(R.id.dock_hide_section));
    }

    /**
     *
     * <p><b>与上一段的差别</b>：那一段要注入探测器与落盘配置（它有三种结局，其中一种要靠
     * 探测能力判断）；本段只需要 Context——开关、账本、写入结局全部由
     * {@link StatusBarImmersiveWiring} 那一条链负责，页面不再重复注入一份。
     *
     * <p>页面<b>不在这里读写系统设置</b>：真正写 {@code policy_control} 的动作只发生在
     * 用户按下开关的那一刻（{@link StatusBarHideSectionBinder} 里转发）。
     */
    private void bindStatusHideSection() {
        if (getContext() == null) {
            return;
        }
        statusHideBinder = new StatusBarHideSectionBinder(getContext());
        statusHideBinder.bind(findViewById(R.id.status_hide_section));
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_dock_overlay_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    // ---------------- 开关 ----------------

    private void bindSwitch() {
        if (switchButton == null) {
            return;
        }
        switchButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleEnabled();
            }
        });
    }

    /**
     * 开关取反：<b>先落盘，再启停服务</b>，最后刷界面。
     *
     * <p><b>顺序不能反</b>：熄火即断电，先启停再落盘的话，中途断电会丢掉「用户打开了」这件事，
     * 下次启动横条又不见了。{@code sync} 内部自己再读一次刚落盘的开关值，两处不会分叉。
     *
     * <p><b>为什么这里必须调 sync</b>：本页是这条 Dock 唯一的开关入口，
     * 只改配置不启停服务，用户会看到「已开启」但永远等不到那条横条。
     */
    void toggleEnabled() {
        if (settings == null) {
            return;
        }
        boolean next = !settings.isEnabled();
        settings.setEnabled(next);
        DockOverlayService.sync(getContext());
        render();
    }

    private void bindFlyScreenSwitch() {
        if (flyScreenButton == null) {
            return;
        }
        flyScreenButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFlyScreen();
            }
        });
    }

    private void toggleFlyScreen() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean next = !FlyScreenService.isEnabled(context);
        FlyScreenService.setEnabled(context, next);
        renderSwitch(PageNightMode.isNight());
    }

    // ---------------- 样式 ----------------

    private void bindStyles() {
        for (int i = 0; i < styleButtons.length; i++) {
            final int style = i;
            if (styleButtons[i] == null) {
                continue;
            }
            styleButtons[i].setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectStyle(style);
                }
            });
        }
    }

    /**
     * 选一档底样式并立即落盘；窗口开着的话，下一次重画就读到新档。
     *
     * <p><b>生效路径</b>：本页只落盘 + 刷本页预览，<b>不</b>去摘窗重挂（代价大、还会闪一帧）。
     * 活窗口那边每次挂窗 / 重画都由 {@code DockOverlayWindow#applyCurrentStyle} 现读落盘值，
     * 所以用户从本页退到别的应用、细横条一出现就是新档；若此刻窗口正挂着，
     * 任意一次重画（展开 / 收起 / 前台变化）也会立刻换过来。
     *
     * @param style 三档之一，越界按默认档
     */
    void selectStyle(int style) {
        if (settings == null) {
            return;
        }
        settings.setStyle(style);
        render();
    }

    // ---------------- 预览 ----------------

    /**
     * 预览段：把展开态那一行原样放进来。
     *
     * <p>应用格点下去只更新状态行，不真的启动应用——设置页里切走应用会让用户丢掉刚改的档，
     * 体验上说不通；真正的启动在悬浮窗里（同一条 {@code launchApp}）。
     *
     * 同一口径——设置页里点一下下一首，后台音乐就真的切了歌，而用户只是想看看这条 Dock
     * 长什么样。做法是把三键的宿主传 {@code null}：{@link DockOverlayRow#bindMedia} 收到
     * null 宿主时键照样显示、点了不做事，本页也拿不到发媒体键的入口。
     *
     * <p><b>预览用的是真实媒体状态</b>（{@link PlayingListener#current()}）：没有真实媒体时
     * 「车控读数由宿主注入模型、本页不自取」是两套口径，区别在于：媒体状态是<b>只读</b>的
     * 进程内通知快照，注入它不会让预览产生副作用，而空调模型带监听注册。
     *
     * @param slots 应用槽位清单；null 时预览只有一个空的行
     */
    private void bindPreviewSlots(List<AppItem> slots) {
        if (previewPlate == null) {
            return;
        }
        previewRow = new DockOverlayRow(getContext());
        previewRow.bindSlots(slots, new DockOverlayRow.Host() {
            @Override
            public void onAppSlotActivate(int index) {
                setStatus(R.string.dock_overlay_preview_hint);
            }

            @Override
            public void onMediaAction(int action) {
                // 预览里故意什么都不做：不调 MediaKeys，避免设置页把真实播放切走
                setStatus(R.string.dock_overlay_preview_media_hint);
            }

            @Override
            public void onInteraction() {
                // 预览里没有倒计时，无需动作
            }

            @Override
            public void onHomeRequested() {
                setStatus(R.string.dock_overlay_preview_home_hint);
            }
        });
        previewRow.bindClock(new java.util.Date());
        previewRow.bindMedia(DockOverlayMediaState.of(PlayingListener.current()), null);
        // 字与底必须同一档：底由 renderStyles() 交给 previewPlate.applyStyle(current, night)，
        // 行内文字与全部竖隔线只能由 applyNight 换。漏了这一行，日间档的预览就是浅字压近白底
        // 构造期缓存字段，此处不另读一次 PageNightMode，免得同页出现两种档位。
        previewRow.applyNight(night);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        previewPlate.addView(previewRow, lp);
    }

    // ---------------- 渲染 ----------------

    /** 按当前配置重刷全部可见状态；唯一的渲染入口。 */
    private void render() {
        renderSwitch();
        renderStyles();
        renderStatus();
    }

    private void renderSwitch() {
        renderSwitch(PageNightMode.isNight());
    }

    private void renderSwitch(boolean modeNight) {
        if (switchButton == null || settings == null) {
            return;
        }
        boolean on = settings.isEnabled();
        switchButton.setText(on ? R.string.dock_overlay_switch_on : R.string.dock_overlay_switch_off);
        FrostedPageChrome.styleGlassButton(switchButton, modeNight, on);
        if (flyScreenButton != null && getContext() != null) {
            boolean flyOn = FlyScreenService.isEnabled(getContext());
            flyScreenButton.setText(flyOn
                    ? R.string.fly_screen_switch_on : R.string.fly_screen_switch_off);
            FrostedPageChrome.styleGlassButton(flyScreenButton, modeNight, flyOn);
        }
    }

    private void renderStyles() {
        int current = settings == null ? DockOverlayStyle.DEFAULT_STYLE : settings.style();
        paintStyleButtons(current, night);
        if (previewPlate != null) {
            previewPlate.applyStyle(current, night);
        }
    }

    private void renderStyles(boolean modeNight) {
        int current = settings == null ? DockOverlayStyle.DEFAULT_STYLE : settings.style();
        paintStyleButtons(current, modeNight);
        if (previewPlate != null) {
            previewPlate.applyStyle(current, modeNight);
        }
    }

    private void paintStyleButtons(int current, boolean modeNight) {
        for (int i = 0; i < styleButtons.length; i++) {
            Button button = styleButtons[i];
            if (button == null) {
                continue;
            }
            FrostedPageChrome.styleGlassButton(button, modeNight, i == current);
        }
    }

    /** 状态行：开没开、有没有授权、下一句该做什么。 */
    private void renderStatus() {
        if (statusText == null || settings == null) {
            return;
        }
        if (!settings.isEnabled()) {
            setStatus(R.string.dock_overlay_status_disabled);
        } else if (!DockOverlayService.hasOverlayPermission(getContext())) {
            setStatus(R.string.dock_overlay_status_no_permission);
        } else {
            setStatus(R.string.dock_overlay_status_enabled);
        }
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /** 样式按钮的中文名（无障碍朗读与单测都要它，避免两处各写一份）。 */
    static int styleLabelOf(int style) {
        return STYLE_LABELS[DockOverlayStyle.clampStyle(style)];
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
