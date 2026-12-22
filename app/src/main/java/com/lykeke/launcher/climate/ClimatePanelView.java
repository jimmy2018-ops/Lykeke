package com.lykeke.launcher.climate;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.MaxHeightScrollView;
import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PageNightMode;

/**
 * 空调面板页（UI 层）。
 *
 * <p>把 {@code view_climate_panel.xml} 的控件接到 {@link IHvacController}：
 * 旋钮 / 风量 / 座椅 / 功能键往 domain 写，domain 的任何变更（本地记忆恢复、
 * 吹风模式变更、后续接入真实信号源）通过 {@link IHvacController.HvacListener}
 * 回流到界面。界面不保存任何业务状态，只做「读快照 → 刷界面」。
 *
 * 「480dp × match_parent」的一整列，固定需要约 480dp 高，而目标车机逻辑高度只有
 * 384dp（1280×768@320dpi）那档——座椅档位与底部提示被裁到屏外且不能滚，
 * 用户看到的是「空调页坏了，下面几个键点不到」。本轮三处修正：
 * <ol>
 *   <li>内容区换成 {@link MaxHeightScrollView}，上限 = 屏高 × 66%（比例的唯一真相在
 *   <li>标题栏（含总开关与退出钮）固定在滚动区之外，滚到任何位置都点得到；</li>
 *   <li>宽度由壳决定：悬浮窗壳按屏宽与 560dp 取小值（{@code HvacPanelManager.SizePolicy}），
 *       弹层壳按页面声明铺满。</li>
 * </ol>
 *
 * <p><b>退出钮是这一页唯一的显式出口</b>：Dock 空调格弹出的是 {@code WindowManager}
 * 独立窗口，实体 BACK 键到不了它——没有退出钮，用户只能等 8 秒自动消失。
 * 按钮把「用户要关」报给外壳（{@link #setOnCloseRequested(Runnable)}），
 * 本类不自己关窗：它不知道自己在悬浮窗里还是嵌在弹层里。
 *
 * <p>分档：{@link IHvacController#getTier()} 为 {@link IHvacController#TIER_UNSUPPORTED}
 * 时面板整体置灰并显示 {@link IHvacController#unavailableReason()}，
 * 不做静默失灵；演示态打「演示数据」角标并保留底部说明。
 * <b>退出钮永不置灰</b>：车控不可用时它恰恰是唯一的出路。
 *
 * <p>无触摸屏车机：所有控件都是可聚焦的标准控件或自绘控件，
 * 旋钮 / 风量 / 座椅支持方向键，功能键用 DPAD_CENTER 即可走完。
 *
 */
public class ClimatePanelView extends LinearLayout implements IHvacController.HvacListener {

    /**
     * 内容区上限比例的单一真相在 {@code HvacPanelManager.SizePolicy}
     * （{@code MAX_HEIGHT_RATIO} / {@code contentMaxHeightPx(int)}）。
     *
     * {@code MAX_HEIGHT_RATIO}，注释自称「同源」，实际是两个可以各改各的数字。
     * 本轮要把面板从 0.8 收到 0.66，改一处漏一处就会出现「外框按新比例、内容区还是老比例」
     * ——窗口矮了、内容区还按旧上限量，等于白收。现在只剩一个数字，两个调用方都调它。
     */

    private IHvacController controller;

    private TextView title;
    private TextView hint;
    /** 总开关：标题栏里固定可见，因此单独持有（不随内容滚动）。 */
    private Button power;
    private Button closeButton;
    private TempDialView driverDial;
    private TempDialView passengerDial;
    private FanLevelView fan;
    private TextView driverValue;
    private TextView passengerValue;
    private TextView fanValue;
    private SeatLevelView heatDriver;
    private SeatLevelView ventDriver;
    private SeatLevelView heatPassenger;
    private SeatLevelView ventPassenger;
    private Button ac;
    private Button auto;
    private Button sync;
    private Button circulation;
    private Button defrostFront;
    private Button defrostRear;
    private Button blowing;
    private Button eco;
    private Button maxAc;
    /** 三个新档位的可用性说明行；全可用时隐藏。 */
    private TextView partHint;

    /** 可滚动内容区：屏高夹在与窗口同一个比例以内，内容超了能滚。 */
    private MaxHeightScrollView scroller;

    private ClimatePanelParkExitSection parkExit;

    private MiniClimateView mini;
    private ClimateQuickModeView quickModeView;
    private ClimateExtrasView extrasView;
    /** 完整档 ↔ 紧凑档切换钮。 */
    private Button miniToggle;
    /** 当前是否显示紧凑档。 */
    private boolean compact;

    /** 用户操作回调：面板内任一次交互触发，由外壳用于重置自动消失定时。 */
    private Runnable userInteractionListener;

    /**
     *
     * <p>默认 false = 悬浮窗口径（高度按屏高 × 66% 夹）；
     * 弹层那一份由 {@link #setFillContentArea(boolean)} 改成 true（铺满），
     * 否则底下那一层宿主页会露出来，读作两层页面叠在一起。
     */
    private boolean fillContentArea;

    /** 退出回调：退出钮被按下时调用，由外壳关闭窗口。 */
    private Runnable closeListener;

    public void setOnUserInteraction(Runnable listener) {
        this.userInteractionListener = listener;
    }

    /**
     * 挂退出回调：面板自己那个「收起面板」按钮按下时调用。
     *
     * <p>关窗归外壳，本类只把「用户要关」这件事报上去——它不认识
     * {@code WindowManager}，也不知道自己是被 {@code HvacPanelManager} 弹出
     * 还是被 {@code PageOverlay} 嵌进页面。
     *
     * @param listener 关闭出口；null 表示退出钮不响应（仍会显示，但点了没动作）
     */
    public void setOnCloseRequested(Runnable listener) {
        this.closeListener = listener;
    }

    public ClimatePanelView(Context context, IHvacController hvacController) {
        super(context);
        setOrientation(VERTICAL);
        // 不设 setGravity(CENTER)：根是竖排，居中会让标题栏在窗口里垂直漂到中间，
        setGravity(Gravity.TOP);
        //
        // 改前：`view_climate_panel.xml` 的根节点带 `android:background="@color/card"`，
        // 但那个布局是 `inflate(..., this, true)` 挂进**本类**的——XML 根成了本类的
        // **子视图**，底画在子视图上；本类自己**没有底**。
        // 于是「打开即独占」铺满内容区之后，壁纸从这一层的空隙里透出来，
        // 实测面板里那些按钮与说明字**直接压在橙色车头上**，
        // 工具箱的磁贴网格也一起露了出来（读作两层页面叠在一起）。
        //
        // 改法：底铺在**本类**上，而且**先铺一层不透明纯色**再叠玻璃——
        // 玻璃那一族（MAIN 区 0x1A，10%）本身挡不住夜景壁纸，
        // 可读性由不透明底保证（§10.1 第 1、2 条：「可读性归墨色与规范底」）。
        //
        // {@link com.lykeke.launcher.ui.PagePanelStyle#applyOpaqueGlassPanel}——
        // **规范底 + 玻璃三层 + 顶高光**（界面规范.md §12B「浮层 / 面板」那一档）。
        // 改前是一块**纯色实底**（`sg_page_bg_*`），玻璃的模糊底 / 折射 / 发丝边
        // 一样也没有，读作「一块贴在桌面上的塑料板」——
        applyPanelSurface(PageNightMode.isNight());
        setTag(R.id.tag_owns_background, Boolean.TRUE);
        LayoutInflater.from(context).inflate(R.layout.view_climate_panel, this, true);
        controller = hvacController;
        if (controller == null) {
            return;
        }
        collectViews();
        new ClimatePanelWiring(controller, this::notifyUserInteraction).wire(wiringControls());
        wireClose();
        parkExit = new ClimatePanelParkExitSection(this, context);
        parkExit.bind();
        wireFeatureSections();
        wireCompactToggle();
        // 焦点链必须在动态段接好之后才串：策略段、快速模式段与紧凑档都要在链上，
        bindFocusChain();
        applySizeCaps();
        // 挂在根上而不是逐个按钮：按钮自己已有 input / btn_primary 的 state 底，
        // 再叠一层就成了两层高亮；面板根是一整块不透明底，这一层正好压在它上面。
        CardPressFeedback.attach(this);
        controller.addListener(this);
        //
        // 改前面板的按钮底与字只有一条入口——宿主调 `setTheme`。
        // 悬浮窗宿主（`HvacPanelManager.applyTheme`）会调，**弹层宿主不会**
        // （`PageEntries.climatePage` 只 new 出面板、不推主题）。
        // 于是弹层里那一屏的按钮底一直停在 XML 的 `@drawable/input`（深底），
        // （底没跟档，只是那一处还多了字没跟档）。
        //
        // 这里让面板自己上色，两个宿主就都对了；宿主那一次 `setTheme` 仍保留
        // （它推的是**带强调色**的那一套，见 `currentThemeColors`）。
        setTheme(currentThemeColors());
    }

    /**
     * 当前档该用的一套主题色（唯一取值处）。
     *
     * <p><b>为什么强调色要问 {@link ThemeApplier}、其余五色要问
     * {@link ThemeColors}</b>：用户换过色板之后，「当前那套色」不再等于任何一个常量，
     * 但<b>档位</b>仍然准确（{@link ThemeApplier#isNight()}）。所以：
     * <ul>
     *   <li>强调色取应用器当前的（带用户选的色板），它两档都是亮色，压在当档底上都达标；</li>
     *   <li>背景 / 卡片底 / 主次文字取 {@link ThemeColors} 的当档常量——
     *       那五色是<b>可读性的地基</b>，换色板不许动（{@code theme/ThemePalette} 同一条口径）。</li>
     * </ul>
     *
     * @return 当档的一套主题色；永不为 null
     */
    static ThemeColors currentThemeColors() {
        boolean night = PageNightMode.isNight();
        ThemeColors base = night ? ThemeColors.nightColors() : ThemeColors.dayColors();
        ThemeApplier applier = ThemeApplier.getInstance();
        ThemeColors live = applier != null ? applier.currentColors() : null;
        if (live == null) {
            return base;
        }
        return new ThemeColors(live.accent(), base.background(),
                base.surface(), live.accent(),
                base.textPrimary(), base.textSecondary());
    }

    private void notifyUserInteraction() {
        if (userInteractionListener != null) {
            userInteractionListener.run();
        }
    }

    /**
     * 尺寸约束：内容区最多占屏高与窗口同一个比例。
     *
     * <p><b>为什么在构造期算而不是写在 XML 里</b>：上限是「屏高 × 比例」，XML 的
     * {@code @dimen} 拿不到运行时屏高（三档 dimens 只按宽度分档，而高度档差异更大：
     * 384dp / 600dp / 720dp 三档都要对）。而且 {@code ScrollView} 不认
     * {@code android:maxHeight}（那是 TextView / ImageView 的属性，写了等于没写），
     * 只能靠 {@link MaxHeightScrollView#setMaxHeight(int)} 在 {@code onMeasure} 里夹。
     *
     * <p><b>宽度不在这里改</b>：面板被两种壳承载——{@code HvacPanelManager} 的悬浮窗
     * （宽度由 {@code HvacPanelManager.SizePolicy} 按屏宽与 dp 上限取小值）
     * 与 {@code PageOverlay} 的弹层（弹层按页面 XML 的 {@code match_parent} 铺满）。
     * 在这里硬改 {@code getLayoutParams()} 会把弹层那一份也改成固定像素，
     * 两个壳互相打架；宽度由壳自己决定，面板只管高度这道与自己内容强相关的约束。
     */
    private void applySizeCaps() {
        if (scroller == null) {
            return;
        }
        if (fillContentArea) {
            // 内容区按剩余高度自己撑开（0dp + weight），不再按屏高比例夹一道。
            // 改前按 66% 夹，面板只有 564px 高，底下那一截把**工具箱磁贴网格**露了出来
            // 读作两层页面叠在一起），而且面板底部那行说明字被下一层盖掉一半。
            applyFillContentArea();
            return;
        }
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        scroller.setMaxHeight(HvacPanelManager.SizePolicy.contentMaxHeightPx(screenHeight));
    }

    /**
     * 铺满内容区：根高 MATCH_PARENT + 内容区 0dp/weight 吃掉剩余高度。
     *
     * <p><b>为什么不用「按比例再算一次」</b>：比例那一档是给<b>悬浮窗</b>用的
     * （独立窗口、内容可能比屏高）。弹层这一档是**整屏弹层**——
     * 弹层本身就是满屏的，面板不铺满就会在底下露出宿主页（工具箱磁贴网格），
     * 于是「两层页面同屏」。铺满是这里唯一正确的做法。
     */
    private void applyFillContentArea() {
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (scroller == null) {
            return;
        }
        scroller.setMaxHeight(0);            // 不再按比例夹：高度由剩余空间决定
        ViewGroup.LayoutParams raw = scroller.getLayoutParams();
        if (raw instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams linear = (LinearLayout.LayoutParams) raw;
            linear.height = 0;               // 0dp + weight = 吃掉标题栏以下的全部
            linear.weight = 1f;
            scroller.setLayoutParams(linear);
        }
    }

    /**
     *
     * <p><b>两种壳两种口径</b>：悬浮窗（{@code HvacPanelManager}）是独立窗口，
     * 高度按屏高 × 66% 夹（内容可能比屏高）；弹层（{@code PageOverlay}）是整屏浮层，
     * 必须铺满，否则底下的宿主页会露出来（读作两层页面叠在一起）。
     *
     * <p>开关在<b>构造后、挂载前</b>调：宽度与高度都影响首帧布局，
     * 挂上去再改会闪一帧。
     *
     * @param fill true 表示铺满内容区
     */
    public void setFillContentArea(boolean fill) {
        this.fillContentArea = fill;
        applySizeCaps();
        applyPanelSurface(PageNightMode.isNight());
    }


    /**
     * 把快速模式段与座椅/舒适段挂进可滚动内容区。
     *
     * <p>两个段各自持有自己的 domain 控制器（槽位落盘、信号置灰都在里面），
     * 本类只做「建视图 + 摆位置」，不重复实现任何控制逻辑。
     */
    private void wireFeatureSections() {
        quickModeView = new ClimateQuickModeView(getContext(), controller);
        extrasView = new ClimateExtrasView(getContext(), controller);
        // 非 820A / 读不到座椅属性时，工厂返回的是不可用哨兵，界面仍然置灰。
        extrasView.setSeatSignalSource(
                VehicleSignalSources.getInstance(getContext()).seatSignal());
        // 非 820A 时 seatWriteChannel 返回 CLOSED，自动调温返回 UNAVAILABLE，
        // 界面据此置灰并显示不可用原因。
        extrasView.setSeatWriteChannel(
                VehicleSignalSources.getInstance(getContext()).seatWriteChannel());
        extrasView.setOutsideTempSource(
                VehicleSignalSources.getInstance(getContext()).outsideTempSource());
        addScrollSection(quickModeView);
        addScrollSection(extrasView);
    }

    /** 在滚动内容区末尾追加一段，段间留一个区块间距。 */
    private void addScrollSection(View section) {
        ViewGroup content = scrollerContent();
        if (content == null || section == null) {
            return;
        }
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT);
        params.topMargin = sectionGap();
        content.addView(section, params);
    }

    /** 滚动容器内的那层 LinearLayout（内容容器）。 */
    private ViewGroup scrollerContent() {
        if (scroller == null || scroller.getChildCount() == 0) {
            return null;
        }
        View child = scroller.getChildAt(0);
        return child instanceof ViewGroup ? (ViewGroup) child : null;
    }

    /**
     * 建紧凑档面板与「完整档 / 紧凑档」切换钮。
     *
     * <p>紧凑档是桌面小卡片形态：只留开关与温度 / 风量步进，不显示温度盘与出风动效，
     * 与完整面板共用同一个 {@link IHvacController}，控制逻辑不另写一套。
     */
    private void wireCompactToggle() {
        miniToggle = (Button) findViewById(R.id.btnMiniToggle);
        mini = new MiniClimateView(getContext(), controller);
        addView(mini, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        if (miniToggle != null) {
            miniToggle.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleCompact();
                }
            });
        }
        applyCompact();
    }

    /** 完整档 ↔ 紧凑档；切换后重接焦点链，方向键在新形态下照样能走完。 */
    private void toggleCompact() {
        compact = !compact;
        applyCompact();
        bindFocusChain();
    }

    /** 按当前档位切换滚动区与紧凑面板的可见性，并刷新切换钮文案。 */
    private void applyCompact() {
        boolean showMini = compact;
        if (scroller != null) {
            scroller.setVisibility(showMini ? GONE : VISIBLE);
        }
        if (mini != null) {
            mini.setVisibility(showMini ? VISIBLE : GONE);
        }
        if (miniToggle != null) {
            miniToggle.setText(showMini ? R.string.hvac_switch_full : R.string.hvac_switch_mini);
        }
    }

    private int sectionGap() {
        return getResources().getDimensionPixelSize(R.dimen.hvac_gap_section);
    }

    /**
     * 退出钮：报给外壳去关窗口。
     *
     * <p>按钮缺席时静默跳过——XML 里少一个 id 不该让整页构造失败；
     */
    private void wireClose() {
        if (closeButton == null) {
            return;
        }
        closeButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (closeListener != null) {
                    closeListener.run();
                }
            }
        });
    }

    /**
     * 接方向键链条：总开关 → 退出钮 → 主驾旋钮 → 风量 → 副驾旋钮 → 六个功能键
     * → 吹风 → 四座椅档位。
     *
     * 就一动不动。根因有两层：①{@code TempDialView} 当时把 {@code DPAD_UP/DOWN}
     * 吃掉去调温（已改为左右调温、上下换控件）；②本页十几个可聚焦控件横跨四行，
     * 几何搜索在左右并排的几组里判断不稳定。链条按几何顺序逐站钉死，不依赖几何搜索。
     *
     * 它也必须可聚焦——否则没有触摸屏时用户走不到它，这一页就只剩自动消失一条出口。
     * 它排在总开关之后（标题栏里第二个可聚焦控件）。
     *
     * <p><b>挂接时机</b>：{@code inflate} 与 {@link #collectViews()} 之后。
     */
    private void bindFocusChain() {
        View entry = findViewById(R.id.btnPower);
        FocusChain.link(this, entry, null);
        focusEntry(entry);
    }

    /**
     * 把初始焦点落在总开关上，让链条入口确定。
     *
     * <p>不落这一步时，开页第一次按键走几何搜索，会先命中 {@code dialDriver}
     * （面板正中、面积最大），用户按顺序走一圈要绕到最后才看见总开关。
     *
     * 原来这里先 {@code setFocusableInTouchMode(true)} 再 {@code requestFocus()}，
     * 理由是「本面板由触摸点开，系统已在 touch mode，只 setFocusable 的按钮 requestFocus
     * 返回 false」—— 前提成立，但落点是 {@code btnPower}，它在
     * {@code ClimatePanelWiring} 里挂了 setOnClickListener、是可点条目；
     * 补上 touchFocus 就等于让「空调总开关」手指点不动（framework：
     * {@code View.onTouchEvent} 的 focusTaken 分支）。
     * {@link View#requestFocusFromTouch()} 先 {@code ensureTouchMode(false)} 再请求，
     * 正好消掉那个前提。
     * 落焦用 {@code post}：构造期视图还没 attach，直接请求会被丢掉。
     */
    private void focusEntry(final View entry) {
        if (entry == null) {
            return;
        }
        entry.post(new Runnable() {
            @Override
            public void run() {
                entry.requestFocusFromTouch();
            }
        });
    }

    /**
     * 日夜主题应用：把面板内全部自绘控件的文字 / 刻度 / 点亮色一次切到对应档。
     *
     * <p>由弹出式面板 {@code HvacPanelManager.applyTheme} 调用；配色全部来自
     * {@link ThemeColors}（domain 值对象），本类不硬编码任何色值。
     *
     * 改前这里有<b>两处</b>各刷一半：{@link #applyEnabledFontColors} 按
     * {@code isActivated()} 取字色（而全仓没有任何一处调过 {@code setActivated}，
     * 于是永远是「关」的那支），{@link #applyTitleBarColors} 另刷一遍底——
     * 底与字分属两条路径，就有了「底是夜间档、字是日间档」这种配对不上的时候
     */
    public void setTheme(ThemeColors colors) {
        if (colors == null) {
            return;
        }
        int primary = colors.textPrimary();
        int secondary = colors.textSecondary();
        int accent = colors.accent();
        title.setTextColor(primary);
        hint.setTextColor(secondary);
        driverValue.setTextColor(primary);
        passengerValue.setTextColor(primary);
        fanValue.setTextColor(secondary);
        driverDial.setLabelColor(secondary);
        driverDial.setTextColor(primary);
        driverDial.setAccentColor(accent);
        passengerDial.setLabelColor(secondary);
        passengerDial.setTextColor(primary);
        passengerDial.setAccentColor(accent);
        fan.setLabelColor(secondary);
        fan.setTextColor(primary);
        fan.setOnColor(accent);
        heatDriver.setLabelColor(secondary);
        heatDriver.setTextColor(primary);
        heatPassenger.setLabelColor(secondary);
        heatPassenger.setTextColor(primary);
        ventDriver.setLabelColor(secondary);
        ventDriver.setTextColor(primary);
        ventPassenger.setLabelColor(secondary);
        ventPassenger.setTextColor(primary);
        applyButtonChrome();
        if (quickModeView != null) {
            quickModeView.setTheme(colors);
        }
        if (extrasView != null) {
            extrasView.setTheme(colors);
        }
        if (mini != null) {
            mini.setTheme(colors);
        }
    }

    void applyPanelSurface(boolean night) {
        LocalTextBackdrop.applyFrostedGlass(this, night, fillContentArea, this::syncFrostedCanvasInk);
    }

    private void syncFrostedCanvasInk() {
        int primary = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY,
                PageNightMode.isNight() ? 1 : 0);
        driverDial.setLabelColor(primary);
        driverDial.setTextColor(primary);
        passengerDial.setLabelColor(primary);
        passengerDial.setTextColor(primary);
        fan.setLabelColor(primary);
        heatDriver.setLabelColor(primary);
        heatPassenger.setLabelColor(primary);
        ventDriver.setLabelColor(primary);
        ventPassenger.setLabelColor(primary);
    }

    /**
     *
     * <p><b>为什么不再按 {@code isActivated()} 分支</b>：那个判据从来没成立过——
     * 全仓<b>没有任何一处</b>调过 {@code setActivated()}，所以
     * {@code isActivated()} 恒为 false，每一枚开关都被刷成「关」的那支字色。
     * 开着的开关底是 {@code btn_primary}（绿底），字却压着次文字
     * （实测日间 3.32:1 / 夜间 1.34:1，门槛 4.5:1）。
     *
     * <p>现在开 / 关两态由 {@link #renderToggles} 与 {@link #renderParts} 拿
     * <b>业务快照</b>（{@code state.ac} / {@code controller.isEco()} …）决定，
     * 经 {@link ClimatePanelButtons} 一次把「底 + 字」刷成一对。
     * {@code isActivated()} 这条死判据整个删掉——它留下的只有「亮底压错字」这个后果。
     *
     * <p><b>吹风按钮不在这一列</b>：它是模式轮换，不是开关，走
     * {@link ClimatePanelButtons.Role#MODE}（永远不画亮底）。
     *
     * <p><b>标题栏三个按钮都是 {@link ClimatePanelButtons.Role#ACTION}</b>：
     * 总开关、紧凑档切换钮、退出钮都<b>不参与开关态</b>，
     * 拿当档底 + 当档主文字。
     */
    private void applyButtonChrome() {
        ClimatePanelButtons.paint(power, ClimatePanelButtons.Role.ACTION, false);
        if (closeButton != null) {
            ClimatePanelButtons.paint(closeButton, ClimatePanelButtons.Role.ACTION, false);
        }
        if (miniToggle != null) {
            ClimatePanelButtons.paint(miniToggle, ClimatePanelButtons.Role.ACTION, false);
        }
    }

    /**
     *
     * <p><b>为什么必须有这个回调</b>：改前面板<b>只在构造期上色一次</b>
     * （{@code HvacPanelManager.applyTheme} 调 {@link #setTheme}），
     * 之后<b>没有任何回调</b>跟着档走。于是：
     * <ul>
     *   <li>悬浮窗径：面板挂着的时候用户切了档，底与字都停在上一档；
     *   <li>弹层径：{@code PageOverlay} 那条链只铺<b>整页玻璃</b>，
     *       面板自己的按钮底与字不在它的职责里。</li>
     * </ul>
     *
     * <p><b>为什么只在档真的变了时才重刷</b>：{@link ThemeApplier} 只在整套色
     * 变了才回调，但档位本身仍可能与上次刷的时候相同（例如换了色板）。
     * 记一个 {@link #renderedNight}，档没变就跳过——避免无谓的一帧重刷。
     *
     * <p><b>为什么回调里走 {@link #render()} 而不是只刷按钮</b>：切档时
     * 自绘控件（旋钮 / 风量 / 座椅）的刻度与点亮色也要跟着换，
     * {@link #render()} 是这一块唯一的刷新口（与 {@code ClusterLyricPanel}
     * 那条「一次切档刷一整块」的口径一致）。
     */
    private final IThemeApplier.Listener themeListener = new IThemeApplier.Listener() {
        @Override
        public void onThemeChanged(ThemeColors colors) {
            boolean night = PageNightMode.isNight();
            if (renderedNight != null && renderedNight == night) {
                return;                       // 档没变：不重刷，不闪
            }
            renderedNight = night;
            if (colors != null) {
                setTheme(colors);
            }
            applyPanelSurface(night);
            if (controller != null) {
                render();
            }
        }
    };

    /**
     * 上一次刷过的档位（null = 还没刷过）。
     *
     * <p>用来判「档是不是真的变了」——{@link ThemeApplier} 的回调条件是
     * 「整套色变了」，不是「档变了」：换了色板时色会变而档不变。
     */
    private Boolean renderedNight;

    /**
     * 挂上跟档重刷的接线（{@link #onAttachedToWindow}）。
     *
     * <p>与 {@code cluster/ClusterLyricPanel} 同一口径：视图挂上窗口才注册，
     * 摘下来就反注册——不摘的话，回调会一直指向已经撤掉的窗口。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        renderedNight = PageNightMode.isNight();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(themeListener);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(themeListener);
        }
        super.onDetachedFromWindow();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onHvacChanged() {
        if (controller == null) {
            return;
        }
        render();
    }

    // ---------------- 渲染 ----------------

    /** 一次性把快照画到界面上；所有取值都来自 controller，界面不缓存业务状态。 */
    private void render() {
        ClimateState state = controller.getState();
        int tier = controller.getTier();
        boolean enabled = tier != IHvacController.TIER_UNSUPPORTED;
        boolean demo = tier == IHvacController.TIER_DEMO;

        renderTitle(tier, demo);
        renderValues(state);
        renderSeats(state);
        renderToggles(state);
        blowing.setText(getContext().getString(R.string.hvac_blowing_mode,
                getContext().getString(
                        ClimatePanelWiring.blowingLabelRes(controller.getBlowingMode()))));
        applyEnabled(enabled);
        // 三档在 applyEnabled 之后：applyEnabled 按「整块面板可不可用」统一置灰，
        // 而这三档还要叠一层「本机有没有这个字段」，顺序反了会被整块那层盖掉
        renderParts();
    }

    private void renderTitle(int tier, boolean demo) {
        String base = getContext().getString(R.string.hvac_title);
        if (tier == IHvacController.TIER_UNSUPPORTED) {
            title.setText(base);
            hint.setText(controller.unavailableReason());
            hint.setVisibility(VISIBLE);
            return;
        }
        title.setText(demo
                ? base + " · " + getContext().getString(R.string.hvac_demo_badge) : base);
        hint.setText(R.string.hvac_demo_hint);
        hint.setVisibility(demo ? VISIBLE : GONE);
    }

    /**
     *
     * <p>三条规矩：
     * <ol>
     *   <li><b>不可用置灰不隐藏</b>：这一档是「这台车有没有」，藏起来就变成「本工程没做」；</li>
     *   <li><b>不可用要写清是哪一档</b>：说明行只说「该车型不支持」，用户不知道指哪个；</li>
     *   <li><b>最大制冷期间吹风置灰</b>：那时吹风被锁死在吹面（规则在 {@link ClimateState}），
     *       让按钮亮着可点却改不动，比置灰更让人困惑。</li>
     * </ol>
     *
     * <p>本方法只读 {@link IHvacController} 的查询结果，不自己判能力门、不碰写通路。
     */
    private void renderParts() {
        boolean ecoOk = controller.partAvailable(IHvacController.PART_ECO);
        boolean maxAcOk = controller.partAvailable(IHvacController.PART_MAX_AC);
        boolean blowOk = controller.partAvailable(IHvacController.PART_BLOW);
        boolean globalOn = controller.getTier() != IHvacController.TIER_UNSUPPORTED;

        eco.setEnabled(globalOn && ecoOk);
        maxAc.setEnabled(globalOn && maxAcOk);
        blowing.setEnabled(globalOn && blowOk && !controller.isMaxAc());
        paintToggle(eco, controller.isEco());
        paintToggle(maxAc, controller.isMaxAc());
        //
        // 改前它<b>根本不进任何绘制路径</b>：底一直停在 XML 里的 @drawable/input
        // （深底 #27273B），日间档别处都换成 input_day（浅底）了，它没换——
        // 底停在夜间档、字却被 applyEnabledFontColors 刷成日间档的深字，
        //
        // **为什么是 MODE 而不是 TOGGLE**：吹风按钮是「模式轮换」——
        // 点一下在吹面 / 吹面吹脚 / 吹脚 / 吹脚除霜 / 除霜之间换一档，
        // 它没有「开 / 关」两态。给它画亮底等于假装它是个开关，
        // 用户会以为按一下能关掉出风。所以它永远只拿「当档底 + 当档字」。
        ClimatePanelButtons.paint(blowing, ClimatePanelButtons.Role.MODE, false);

        String note = partNote(ecoOk, maxAcOk, blowOk);
        partHint.setText(note);
        partHint.setVisibility(note.isEmpty() ? GONE : VISIBLE);
    }

    /** 说明行的文字：优先报不支持哪一档，其次报互斥锁；都正常时返回空串。 */
    private String partNote(boolean ecoOk, boolean maxAcOk, boolean blowOk) {
        if (!ecoOk || !maxAcOk || !blowOk) {
            StringBuilder sb = new StringBuilder();
            appendMissing(sb, ecoOk, R.string.hvac_eco);
            appendMissing(sb, maxAcOk, R.string.hvac_max_ac);
            appendMissing(sb, blowOk, R.string.hvac_blowing_mode_name);
            return getContext().getString(R.string.hvac_part_unsupported, sb.toString());
        }
        if (controller.isMaxAc()) {
            return getContext().getString(R.string.hvac_part_locked_by_max_ac);
        }
        return "";
    }

    /** 把不可用的那一档名字拼进说明行；多个之间用顿号。 */
    private void appendMissing(StringBuilder sb, boolean available, int nameRes) {
        if (available) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('、');
        }
        sb.append(getContext().getString(nameRes));
    }

    private void renderValues(ClimateState state) {
        boolean sync = state.sync;
        power.setText(state.power
                ? R.string.hvac_power_turn_off : R.string.hvac_power_turn_on);

        driverDial.setTempC(state.driverTemp);
        passengerDial.setTempC(sync ? state.driverTemp : state.passengerTemp);
        fan.setLevel(state.fanLevel);
        driverValue.setText(getContext().getString(R.string.hvac_temp_value, state.driverTemp));
        passengerValue.setText(getContext().getString(R.string.hvac_temp_value,
                sync ? state.driverTemp : state.passengerTemp));
        fanValue.setText(getContext().getString(R.string.hvac_fan_value, state.fanLevel));
    }

    private void renderSeats(ClimateState state) {
        heatDriver.setLevel(state.seatHeatDriver);
        ventDriver.setLevel(state.seatVentDriver);
        heatPassenger.setLevel(state.seatHeatPassenger);
        ventPassenger.setLevel(state.seatVentPassenger);
    }

    private void renderToggles(ClimateState state) {
        paintToggle(ac, state.ac);
        paintToggle(auto, state.auto);
        paintToggle(sync, state.sync);
        paintToggle(circulation, state.circulation);
        paintToggle(defrostFront, state.defrostFront);
        paintToggle(defrostRear, state.defrostRear);
    }

    /**
     * 开关按钮的显式态：亮底 = 开，当档底 = 关，底与字成对刷。
     *
     * 改前这里自己算底、自己算字，两支各写一遍；{@link #applyEnabledFontColors}
     * 又来刷第三遍字——三处各管一半，才有「亮底压次文字」（3.32:1）那个后果。
     * 现在底与字由同一个 {@link ClimatePanelButtons.Style} 一次定出来。
     *
     * <p><b>开态的底仍走 {@code btn_primary}</b>（{@code accent}）——
     * 它是<b>有语义的底</b>（表示「这一路开着」），不是主题底，
     * 不跟档翻（与 {@code ui/PageTextPalette} 那条「品牌色 / 语义色原样保留」同一口径）。
     *
     * （浅灰底）、夜间档取 {@code input}（深底）。
     */
    private void paintToggle(Button button, boolean on) {
        ClimatePanelButtons.paint(button, ClimatePanelButtons.Role.TOGGLE, on);
    }

    /**
     * 能力缺失时整页置灰，但仍可点——点了也不会改状态，原因写在底部说明里。
     *
     * <p><b>退出钮是例外</b>：车控不可用时它恰恰是唯一的出路，跟着置灰会让用户
     * 被困在这一页里等 8 秒自动消失。
     */
    private void applyEnabled(boolean enabled) {
        View[] views = {power, driverDial, passengerDial, fan, ac, auto, sync,
                circulation, defrostFront, defrostRear, blowing, eco, maxAc,
                heatDriver, ventDriver, heatPassenger, ventPassenger};
        for (int i = 0; i < views.length; i++) {
            views[i].setEnabled(enabled);
        }
        setAlpha((enabled || !PageNightMode.isNight()) ? 1f : 0.5f);
        if (closeButton != null) {
            closeButton.setEnabled(true);
            closeButton.setAlpha(1f);
        }
        // 下车策略段不跟着整页档位走：它自己的可用性由 ParkExitSignalSource 决定，
        // 车控信号缺失（TIER_UNSUPPORTED）与「本机没有下车信号」是两件事，
        // 叠在一起置灰会让原因分不清是谁造成的。
        if (parkExit != null) {
            parkExit.render();
        }
    }

    // ---------------- 控件装配 ----------------

    private void collectViews() {
        title = (TextView) findViewById(R.id.tvHvacTitle);
        hint = (TextView) findViewById(R.id.tvHvacHint);
        power = (Button) findViewById(R.id.btnPower);
        closeButton = (Button) findViewById(R.id.btnHvacClose);
        scroller = (MaxHeightScrollView) findViewById(R.id.hvacScroll);
        driverDial = (TempDialView) findViewById(R.id.dialDriver);
        passengerDial = (TempDialView) findViewById(R.id.dialPassenger);
        fan = (FanLevelView) findViewById(R.id.fanLevel);
        driverValue = (TextView) findViewById(R.id.tvDriverValue);
        passengerValue = (TextView) findViewById(R.id.tvPassengerValue);
        fanValue = (TextView) findViewById(R.id.tvFanValue);
        heatDriver = (SeatLevelView) findViewById(R.id.seatHeatDriver);
        ventDriver = (SeatLevelView) findViewById(R.id.seatVentDriver);
        heatPassenger = (SeatLevelView) findViewById(R.id.seatHeatPassenger);
        ventPassenger = (SeatLevelView) findViewById(R.id.seatVentPassenger);
        ac = (Button) findViewById(R.id.btnAc);
        auto = (Button) findViewById(R.id.btnAuto);
        sync = (Button) findViewById(R.id.btnSync);
        circulation = (Button) findViewById(R.id.btnCirculation);
        defrostFront = (Button) findViewById(R.id.btnDefrostFront);
        defrostRear = (Button) findViewById(R.id.btnDefrostRear);
        blowing = (Button) findViewById(R.id.btnBlowing);
        eco = (Button) findViewById(R.id.btnHvacEco);
        maxAc = (Button) findViewById(R.id.btnHvacMaxAc);
        partHint = (TextView) findViewById(R.id.tvHvacPartHint);

        driverDial.setLabel(TempDialView.LABEL_DRIVER);
        passengerDial.setLabel(TempDialView.LABEL_PASSENGER);
        heatDriver.setMode(SeatLevelView.MODE_HEAT);
        heatPassenger.setMode(SeatLevelView.MODE_HEAT);
        ventDriver.setMode(SeatLevelView.MODE_VENT);
        ventPassenger.setMode(SeatLevelView.MODE_VENT);
    }

    /** 把已解析的控件交给 {@link ClimatePanelWiring}（它只认入参，不自己 findViewById）。 */
    private ClimatePanelWiring.Controls wiringControls() {
        ClimatePanelWiring.Controls controls = new ClimatePanelWiring.Controls();
        controls.power = power;
        controls.driverDial = driverDial;
        controls.passengerDial = passengerDial;
        controls.fan = fan;
        controls.heatDriver = heatDriver;
        controls.ventDriver = ventDriver;
        controls.heatPassenger = heatPassenger;
        controls.ventPassenger = ventPassenger;
        controls.ac = ac;
        controls.auto = auto;
        controls.sync = sync;
        controls.circulation = circulation;
        controls.defrostFront = defrostFront;
        controls.defrostRear = defrostRear;
        controls.blowing = blowing;
        controls.eco = eco;
        controls.maxAc = maxAc;
        return controls;
    }
}
