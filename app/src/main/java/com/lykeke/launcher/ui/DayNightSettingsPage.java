package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.DayNightSettings;
import com.lykeke.launcher.daynight.IDayNightController;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

import java.util.Locale;

/**
 * 日夜设置页（UI 表现层，P1-3）。
 *
 * <p>三态选择（手动 / 定时 / 光感）+ 日间起点 + 夜间起点。页面走
 * {@link PageOverlay} 弹层，不新增 Activity；返回键天然关闭。
 *
 * <p><b>读写只经控制器</b>：写走 {@link IDayNightController#setScheduleMode} 与
 * {@link IDayNightController#setSwitchTime}，读走控制器的
 * {@code dayStartHour()} 等只读方法。本页不 import {@code storage} 包，
 * 也不碰 {@link DayNightSettings} 背后的存储——分层红线照旧。
 * 底层仍是 {@code commit()} 同步落盘，熄火断电不丢。
 *
 * <p><b>校验唯一口径</b>：时间合法性只调 {@link DayNightSettings#isValidTime}，
 * 页面不写第二套判定。
 *
 * <p><b>能力门</b>：光感档走 {@link FeatureFlags#FEATURE_DAYNIGHT_LIGHT} +
 * {@link DayNightController#sensorFollowAvailable()}。不可用时该项置灰但仍可点，
 * 点下去给人话说明——照 {@link PageOverlay#bind} 的口径，不静默失灵。
 *
 * <p><b>无触摸屏</b>：时间是「减 / 加」按钮逐项调，不是滑条也不是输入框；
 * 方向键 / 旋钮逐项聚焦，确认键改值，全部功能走完不需要触摸。
 *
 * 落到窗口级亮度（{@link BrightnessHost}），<b>不申请 {@code WRITE_SETTINGS}</b>、
 * 不碰 {@code AndroidManifest.xml}。亮度算术在 {@code domain/BrightnessPolicy}（纯函数，可单测），
 * 落盘在 {@code domain/BrightnessSettings}（单键 {@code commit()} 同步写），
 * 页面这一段的三处文字刷新收在 {@link BrightnessRow} 里。
 *
 * <p><b>状态判定</b>抽在 {@link DayNightSettingsDraft}（纯 Java，零 android import），
 * 单测直接覆盖三态切换、非法时间拒绝与越界钳制，不测 Android View 本身。
 */
public class DayNightSettingsPage extends LinearLayout {

    /** 编辑字段：日间小时。 */
    private static final int FIELD_DAY_HOUR = 0;
    /** 编辑字段：日间分钟。 */
    private static final int FIELD_DAY_MINUTE = 1;
    /** 编辑字段：夜间小时。 */
    private static final int FIELD_NIGHT_HOUR = 2;
    /** 编辑字段：夜间分钟。 */
    private static final int FIELD_NIGHT_MINUTE = 3;

    /** 一天的小时数 / 一小时的分钟数，步进环绕用。 */
    static final int HOURS_PER_DAY = 24;
    static final int MINUTES_PER_HOUR = 60;

    /**
     *
     * 背景模糊只是玻璃底下那层可选底图，玻璃各层（折射 / 底色 / 高光 / 发丝边）不依赖它。
     * 默认开；用户关掉后落盘值覆盖出厂档，卡片与面板回到不带模糊底的半透明底。
     */
    public static final String KEY_BLUR_ENABLED = "blur_enabled";

    private final DayNightController controller;
    private final ICapabilityGate gate;
    private final DayNightSettingsDraft draft;

    /** 显示效果开关的落盘口；null 时（纯 JVM 单测）只留内存态，不崩。 */
    private final ISettingsStore settings;

    private Button modeManual;
    private Button modeTimed;
    private Button modeSensor;
    private TextView modeHint;
    private TextView dayHourText;
    private TextView dayMinuteText;
    private TextView nightHourText;
    private TextView nightMinuteText;
    private TextView statusText;
    private TextView blurValue;
    private BlurSwitch blurSwitch;
    private BrightnessRow brightnessRow;
    private ThemePaletteRow paletteRow;
    private CustomColorSection customColor;

    private TileColumnsSection columnsSection;

    /**
     * 生产构造：能力门取进程单例。
     *
     * @param context    宿主 Context
     * @param controller 日夜调度器；读写与能力探测全走它
     * @param onClose    关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public DayNightSettingsPage(Context context, DayNightController controller,
                                View.OnClickListener onClose) {
        this(context, controller, CapabilityGate.getInstance(),
                context == null ? null : SettingsStores.get(context), onClose);
    }

    /** 便于单测注入能力门：光感档的置灰与提示由它判定；背景模糊开关不落盘。 */
    public DayNightSettingsPage(Context context, DayNightController controller,
                                ICapabilityGate gate, View.OnClickListener onClose) {
        this(context, controller, gate, null, onClose);
    }

    /**
     *
     * @param settings 设置存取；null 时不落盘，开关只在本页内生效（纯 JVM 单测路径）
     */
    public DayNightSettingsPage(Context context, DayNightController controller,
                                ICapabilityGate gate, ISettingsStore settings,
                                View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.controller = controller;
        this.gate = gate;
        this.settings = settings;
        this.draft = DayNightSettingsDraft.from(controller);
        // 落盘的档位可能是「有光感时选的」，这台车机现在没光感：草稿回到实际生效的档，
        // 否则保存时的回读永远对不上，用户会一直看到「设置未能写入」
        if (draft.mode() == IDayNightController.SCHEDULE_SENSOR && !sensorAvailable()) {
            draft.selectMode(IDayNightController.SCHEDULE_TIMED);
        }
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_daynight, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindModes();
        bindSteps();
        bindSave();
        bindBlur();
        bindColumns();
        bindBrightness();
        bindPalette();
        renderModes();
        renderTimes();
        renderCurrent();
        bindFocusChain();
    }

    // ---------------- 版面（唯一真相来源：PagePanelStyle） ----------------

    /**
     * 把本页刷成全屏页统一版面：页边距 + 两段面板。
     *
     * <p>圆角 / 内边距 / 段间距 / 半透明档全部来自 {@link PagePanelStyle}，
     * 本类一个数字都不写死。没有 Context（纯 JVM 单测）时整段是空操作。
     */
    private void applyPageStyle() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean night = currentModeIsNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.daynight_section_mode), night, true);
        PagePanelStyle.applySection(findViewById(R.id.daynight_section_time), night, false);
        // 显示效果段：背景模糊开关打开时这一段也走模糊底，与另外两段同档
        boolean blur = isBlurEnabled();
        View displaySection = findViewById(R.id.daynight_section_display);
        PagePanelStyle.applyPanel(displaySection, night, blur);
        // 底跟了档，字也要跟：`applySection` 换底后会补一次 `PageTextPalette.apply(section, night)`，
        // `applyPanel` **只换底**——全工程就这一处「段走 applyPanel 而不是 applySection」。
        //
        // **为什么不改走 applySection**：这一段的底由**背景模糊开关**决定
        // （开 → 模糊底；关 → 半透明面板底），`applySection` 的底是固定那一支，
        // 改过去会把开关语义一起改掉。取「底仍走 applyPanel + 字色补一次
        // `PageTextPalette.apply`」——口径与 applySection 同源、同顺序（先底后字）。
        PageTextPalette.apply(displaySection, night);
        PagePanelStyle.applySectionGap(displaySection, false);
        // 否则切档时没人补那一次字色，段停在装配那一刻的档上。
        PagePanelStyle.registerPanelSection(displaySection, night, blur, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night, R.id.daynight_section_mode,
                R.id.daynight_section_time, R.id.daynight_section_display,
                R.id.daynight_section_palette, R.id.daynight_section_brightness);
        if (columnsSection != null) {
            FrostedPageChrome.applySectionGlass(columnsSection.view(), night);
        }
        FrostedPageChrome.styleGlassButtons(this, night, R.id.btn_daynight_blur,
                R.id.btn_daynight_brightness_auto);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night, R.id.btn_daynight_close,
                R.id.btn_daynight_day_hour_minus, R.id.btn_daynight_day_hour_plus,
                R.id.btn_daynight_day_minute_minus, R.id.btn_daynight_day_minute_plus,
                R.id.btn_daynight_night_hour_minus, R.id.btn_daynight_night_hour_plus,
                R.id.btn_daynight_night_minute_minus, R.id.btn_daynight_night_minute_plus,
                R.id.btn_tile_columns_toggle, R.id.btn_daynight_palette_prev,
                R.id.btn_daynight_palette_next, R.id.btn_daynight_custom_color,
                R.id.btn_daynight_brightness_down, R.id.btn_daynight_brightness_up);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_daynight_save), night, true);
        renderModes();
    }


    /**
     * 本机该不该出现「背景模糊」这一行：能力门 `FEATURE_BLUR_SCRIPT` 可用。
     *
     * <p>不可用时<b>整段不出现</b>（不是置灰）：下限 API 17 让结果事实上恒可用，
     * 但判定必须真的去问能力门，不许写死 true。
     */
    boolean blurRowAvailable() {
        return blurSwitch != null && blurSwitch.isAvailable();
    }

    /**
     * 背景模糊当前开没开：读落盘键 {@link #KEY_BLUR_ENABLED}，出厂档见
     * {@link PagePanelStyle#DEFAULT_BLUR_ENABLED}（默认开）。
     */
    boolean isBlurEnabled() {
        return blurSwitch != null && blurSwitch.isEnabled();
    }

    /**
     * 切换背景模糊并立即落盘（车机熄火即断电，不做延迟写）。
     *
     * <p>切完立刻把本页版面重刷一遍：开关一按就得看见效果，不能等下次进页面
     * （派单 §1.8「通知各 {@code applyPanel} 调用方重刷」）。
     *
     * @return 切换后是否处于开启态
     */
    boolean toggleBlur() {
        boolean enabled = blurSwitch != null && blurSwitch.toggle();
        applyPageStyle();                   // 本页三段立刻跟着开关走
        PagePanelStyle.refreshBlurPanels(); // 别的已开着的全屏页也一起刷
        return enabled;
    }

    /** 绑定开关行：能力不可用则整段 GONE，焦点遍历自动跳过。 */
    private void bindBlur() {
        blurSwitch = new BlurSwitch(this, gate, settings,
                findViewById(R.id.btn_daynight_blur), blurValue, new Runnable() {
                    @Override
                    public void run() {
                        toggleBlur();   // 点行 → 落盘 → 重刷本页与别的已开页面
                    }
                });
        if (!blurSwitch.isAvailable()) {
            View section = findViewById(R.id.daynight_section_display);
            if (section != null) {
                section.setVisibility(GONE);
            }
        }
    }

    /**
     *
     * <p><b>为什么挂在日夜设置页</b>：它和「背景模糊」「主题色」同属「屏幕长什么样」这一类，
     * 也正好是用户会去翻的那一页；单独开一页只为放一个两档开关，代价大于收益。
     *
     * <p><b>不改布局 XML</b>：整段由 {@link TileColumnsSection} 在代码里按既有范式建，
     * 挂进滚动区内容列的末尾（取 ScrollView 的唯一子节点，不新增布局 id）。
     * 无 Context（纯 JVM 单测）或找不到滚动区时整段跳过，不崩。
     *
     * <p><b>换档不在这里重排桌面</b>：本页是弹层里的独立视图，不认识桌面。
     * 落盘由本段自己做完，桌面下次进前台 / 重排时读同一个键即生效（{@code TileColumnSettings}
     * 是唯一真相）。
     */
    private void bindColumns() {
        LinearLayout content = scrollContent();
        if (content == null) {
            return;
        }
        columnsSection = new TileColumnsSection(this, settings, null, content);
        PagePanelStyle.applySection(columnsSection.view(), currentModeIsNight(), false);
    }

    /**
     * 把「显示桌面快捷方式」开关段挂进滚动内容列末尾（与「每行卡片数」同一范式：
     * 代码建段、底与字取既有色令牌、不改布局 XML），并接上切换出口。没 Context / 找不到
     * 滚动区时返回 null（页面按「没这一段」处理，不崩）。
     *
     * @param l 切换出口（宿主拿它让桌面立即跟上）；null 时只落盘
     * @return 挂上的段，可能为 null
     */
    public ShortcutsVisibilitySection attachShortcutsSection(ShortcutsVisibilitySection.OnChanged l) {
        return ShortcutsVisibilitySection.attach(this, settings, l);
    }

    /**
     * 本页滚动区的内容列（{@code page_daynight.xml} 里那个无 id 的竖排 {@link LinearLayout}）。
     *
     * <p>靠结构取而不是新增布局 id：一旦给内容列起名，页面上就多一个只为代码服务的标记，
     * 而这一层结构本来就不会变（标题行 + 滚动区 + 底部状态行是这个页面的骨架）。
     *
     * @return 内容列；结构不符时返回 null
     */
    LinearLayout scrollContent() {
        View scroll = findViewById(R.id.daynight_root);
        if (!(scroll instanceof android.view.ViewGroup)) {
            return null;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) scroll;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof android.widget.ScrollView) {
                View inner = ((android.widget.ScrollView) child).getChildAt(0);
                return inner instanceof LinearLayout ? (LinearLayout) inner : null;
            }
        }
        return null;
    }

    /** 当前「每行卡片数」档（供单测核对换档真的落到了同一份配置上）。 */
    int tileColumns() {
        return columnsSection == null ? 0 : columnsSection.columns();
    }

    /** 换一次「每行卡片数」档（供单测直接驱动，不经点按）。 */
    int toggleTileColumns() {
        return columnsSection == null ? 0 : columnsSection.toggle();
    }

    /**
     * 本页该用夜间档还是日间档。
     *
     * <p>读控制器算好的当前档；控制器缺失或未判定时按日间档
     * （与 {@code ThemeApplier} 的「未收到通知前按日间」同一口径）。
     */
    boolean currentModeIsNight() {
        if (controller == null) {
            return false;
        }
        return DayNightHelper.isNightMode(controller.currentMode());
    }


    /**
     * 绑定亮度一段：自动档开关 + 调暗 / 调亮两个按钮。
     *
     * <p><b>为什么这里新建一个 {@link BrightnessHost}</b>：本页是弹层里的<b>独立 View</b>，
     * 不是桌面窗口的一部分，亮度要落在宿主 Activity 的窗口上；{@code attach} 会沿
     * Context 链找到宿主 Activity，所以拿到的就是眼前这块窗口。桌面走的是它自己那一份，
     * 两边写的都是同一个 {@code LayoutParams.screenBrightness} 语义，不存在两份状态。
     *
     * <p>拿不到窗口时（纯 JVM 单测）三行照常显示，读写只落在内存态，不崩。
     */
    private void bindBrightness() {
        brightnessRow = new BrightnessRow(this, BrightnessHost.attach(getContext()),
                new Runnable() {
                    @Override
                    public void run() {
                        reportBrightness();
                    }
                });
        brightnessRow.applyMode(PageNightMode.mode());
        PagePanelStyle.applySection(findViewById(R.id.daynight_section_brightness),
                currentModeIsNight(), false);
    }

    /** 改完亮度说一句结果：成功报当前百分比，写不进去如实说。 */
    private void reportBrightness() {
        setStatusText(getContext() == null ? null
                : getContext().getString(R.string.daynight_brightness_saved,
                brightnessRow.percent()));
    }

    /** 本页亮度是否处于「跟随日夜」档（供单测与焦点提示核对）。 */
    boolean brightnessIsAuto() {
        return brightnessRow != null && brightnessRow.isAuto();
    }


    /**
     * 绑定主题色一段：两个步进按钮 + 一行读数。
     *
     * <p><b>为什么应用器与落盘口都在这里取</b>：本页是弹层里的独立 View，
     * 主题色是进程级状态（{@code ThemeApplier} 单例），落盘口由 {@link SettingsStores} 给。
     * 两者都不可用时（纯 JVM 单测）这一段只显示不生效，不崩。
     */
    private void bindPalette() {
        paletteRow = new ThemePaletteRow(this,
                com.lykeke.launcher.theme.ThemeApplier.getInstance(),
                settings == null ? null
                        : new com.lykeke.launcher.theme.ThemePaletteStore(settings),
                new Runnable() {
                    @Override
                    public void run() {
                        reportPalette();
                    }
                });
        paletteRow.restore();              // 进页先回读落盘索引，读数与真实生效色一致
        PagePanelStyle.applySection(findViewById(R.id.daynight_section_palette),
                currentModeIsNight(), false);
        bindCustomColor();
    }

    /**
     *
     * <p>「出现 / 不出现」与弹层绑定都在 {@link CustomColorSection}；本方法只把
     * 「用户确定了哪一支色」这件事接到状态行与色板读数上。
     */
    private void bindCustomColor() {
        customColor = CustomColorSection.bind(this, activityOf(), settings,
                new CustomColorSection.Host() {
                    @Override
                    public void onCustomColorConfirmed(int color) {
                        renderCustomColorStatus();
                        if (paletteRow != null) {
                            paletteRow.render();
                        }
                    }
                });
    }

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
            glass = new PageGlassBinder(this, R.id.daynight_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(currentModeIsNight());
                        }
                    });
        }
        glass.bind();
    }

    /** 打开取色弹层后说一句：当前这支自定义色是多少、对比度多少。 */
    private void renderCustomColorStatus() {
        if (getContext() == null || customColor == null) {
            return;
        }
        setStatusText(customColor.statusText(customColorBackground()));
    }

    /** 自定义色的校验底：当前档的卡片底（与弹层内同一口径）。 */
    private int customColorBackground() {
        boolean night = currentModeIsNight();
        return night ? com.lykeke.launcher.theme.ThemeColors.nightColors().surface()
                : com.lykeke.launcher.theme.ThemeColors.dayColors().surface();
    }

    /** 宿主 Activity：本页恒由 {@code PageOverlay} 装在 Activity 上，取不到时按 null 处理。 */
    private android.app.Activity activityOf() {
        Context context = getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof android.app.Activity) {
                return (android.app.Activity) context;
            }
            android.content.ContextWrapper wrapper = (android.content.ContextWrapper) context;
            if (wrapper.getBaseContext() == null || wrapper.getBaseContext() == context) {
                return null;
            }
            context = wrapper.getBaseContext();
        }
        return null;
    }

    /** 改完主题色说一句结果：成功报当前色名，写不进去如实说。 */
    private void reportPalette() {
        if (paletteRow == null || getContext() == null) {
            return;
        }
        setStatusText(getContext().getString(R.string.daynight_palette_saved, paletteRow.name()));
    }

    /** 当前色板索引（供单测核对「方向键改的是同一份状态」）。 */
    int paletteIndex() {
        return paletteRow == null ? 0 : paletteRow.index();
    }

    /** 下一档 / 上一档（供单测直接驱动，不经按键）。 */
    boolean stepPalette(int delta) {
        return paletteRow != null && paletteRow.step(delta);
    }

    // ---------------- 三态 ----------------

    private void bindModes() {
        bindMode(modeManual, IDayNightController.SCHEDULE_MANUAL);
        bindMode(modeTimed, IDayNightController.SCHEDULE_TIMED);
        bindMode(modeSensor, IDayNightController.SCHEDULE_SENSOR);
    }

    private void bindMode(View button, final int mode) {
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectMode(mode);
            }
        });
    }

    /**
     * 选一个调度模式并立即落盘。
     *
     * <p>光感不可用时只给说明、不改档：不把用户丢进一个到点才发现不生效的档位。
     *
     * @param mode {@link IDayNightController} 里的三个调度常量
     */
    void selectMode(int mode) {
        if (mode == IDayNightController.SCHEDULE_SENSOR && !sensorAvailable()) {
            setStatus(R.string.daynight_sensor_unavailable);
            return;
        }
        draft.selectMode(mode);
        if (controller != null) {
            controller.setScheduleMode(draft.mode());
        }
        renderModes();
        reportIfDegraded(mode);
    }

    /** 控制器把光感档降级成定时档时明确告诉用户，不让选中态自己变回去而没人解释。 */
    private void reportIfDegraded(int requested) {
        int actual = controller == null ? draft.mode() : controller.scheduleMode();
        boolean degraded = requested == IDayNightController.SCHEDULE_SENSOR
                && actual != IDayNightController.SCHEDULE_SENSOR;
        setStatus(degraded ? R.string.daynight_sensor_unavailable : R.string.daynight_mode_saved);
    }

    /** 光感档能不能用：业务功能点 + 控制器运行时探测（光感 / 系统 UiMode 二选一）。 */
    boolean sensorAvailable() {
        return controller != null
                && FeatureAccess.canOpen(FeatureFlags.FEATURE_DAYNIGHT_LIGHT, gate)
                && controller.sensorFollowAvailable();
    }

    // ---------------- 时间 ----------------

    private void bindSteps() {
        bindStep(R.id.btn_daynight_day_hour_minus, FIELD_DAY_HOUR, -1);
        bindStep(R.id.btn_daynight_day_hour_plus, FIELD_DAY_HOUR, 1);
        bindStep(R.id.btn_daynight_day_minute_minus, FIELD_DAY_MINUTE, -1);
        bindStep(R.id.btn_daynight_day_minute_plus, FIELD_DAY_MINUTE, 1);
        bindStep(R.id.btn_daynight_night_hour_minus, FIELD_NIGHT_HOUR, -1);
        bindStep(R.id.btn_daynight_night_hour_plus, FIELD_NIGHT_HOUR, 1);
        bindStep(R.id.btn_daynight_night_minute_minus, FIELD_NIGHT_MINUTE, -1);
        bindStep(R.id.btn_daynight_night_minute_plus, FIELD_NIGHT_MINUTE, 1);
    }

    private void bindStep(int viewId, final int field, final int delta) {
        View button = findViewById(viewId);
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                applyStep(field, delta);
            }
        });
    }

    /** 单步调整一个字段：小时按 24 环绕、分钟按 60 环绕，不靠输入法也不靠滑条。 */
    void applyStep(int field, int delta) {
        switch (field) {
            case FIELD_DAY_HOUR:
                draft.stepDayHour(delta);
                break;
            case FIELD_DAY_MINUTE:
                draft.stepDayMinute(delta);
                break;
            case FIELD_NIGHT_HOUR:
                draft.stepNightHour(delta);
                break;
            case FIELD_NIGHT_MINUTE:
                draft.stepNightMinute(delta);
                break;
            default:
                return;
        }
        renderTimes();
        setStatus(draft.isValidTime()
                ? R.string.daynight_status_ready : R.string.daynight_invalid_time);
    }

    // ---------------- 保存 ----------------

    private void bindSave() {
        View save = findViewById(R.id.btn_daynight_save);
        if (save == null) {
            return;
        }
        save.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
    }

    /**
     * 保存：先按唯一口径校验，再交控制器落盘，最后回读核对。
     *
     * <p>回读能发现两类失败：写盘没成功、控制器把光感档降级了。两种都不假装成功。
     */
    void save() {
        if (!draft.isValidTime()) {
            setStatus(R.string.daynight_invalid_time);
            return;
        }
        if (controller == null) {
            return;
        }
        controller.setSwitchTime(draft.dayHour(), draft.dayMinute(),
                draft.nightHour(), draft.nightMinute());
        controller.setScheduleMode(draft.mode());
        if (!storedAsDraft()) {
            setStatus(R.string.daynight_save_failed);
            return;
        }
        setStatusText(getContext() == null ? null
                : getContext().getString(R.string.daynight_status_saved,
                timeText(draft.dayHour(), draft.dayMinute()),
                timeText(draft.nightHour(), draft.nightMinute())));
    }

    /** 回读落盘结果：四个时间字段与调度模式都跟草稿一致才算保存成功。 */
    private boolean storedAsDraft() {
        return controller.dayStartHour() == draft.dayHour()
                && controller.dayStartMinute() == draft.dayMinute()
                && controller.nightStartHour() == draft.nightHour()
                && controller.nightStartMinute() == draft.nightMinute()
                && controller.scheduleMode() == draft.mode();
    }

    // ---------------- 渲染 ----------------

    private void collectViews() {
        modeManual = (Button) findViewById(R.id.btn_daynight_mode_manual);
        modeTimed = (Button) findViewById(R.id.btn_daynight_mode_timed);
        modeSensor = (Button) findViewById(R.id.btn_daynight_mode_sensor);
        modeHint = (TextView) findViewById(R.id.tv_daynight_mode_hint);
        dayHourText = (TextView) findViewById(R.id.tv_daynight_day_hour);
        dayMinuteText = (TextView) findViewById(R.id.tv_daynight_day_minute);
        nightHourText = (TextView) findViewById(R.id.tv_daynight_night_hour);
        nightMinuteText = (TextView) findViewById(R.id.tv_daynight_night_minute);
        statusText = (TextView) findViewById(R.id.tv_daynight_status);
        blurValue = (TextView) findViewById(R.id.tv_daynight_blur_value);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_daynight_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /**
     * 接方向键链条：返回 → 三种模式 → 八个时间加减 → 背景模糊开关 → 亮度三行
     * → 主题色上一种 / 下一种 → 保存。
     *
     * 按 DOWN 只认出「光感 → 日间加 → 夜间加 → 背景模糊 → 保存」五项，8 个时间加减只有 2 个可达。
     * 传整页根（{@code this}）：保存按钮在 ScrollView 之外，只传内容区会把它落下。
     *
     * 放在「调完环境参数、最后选风格、然后保存」的次序上。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_daynight_close),
                findViewById(R.id.btn_daynight_save));
    }

    /** 三态选中态：选中用主题色底，未选中用普通底；光感不可用时整块置灰。 */
    private void renderModes() {
        paintMode(modeManual, draft.mode() == IDayNightController.SCHEDULE_MANUAL);
        paintMode(modeTimed, draft.mode() == IDayNightController.SCHEDULE_TIMED);
        boolean sensor = sensorAvailable();
        paintMode(modeSensor, draft.mode() == IDayNightController.SCHEDULE_SENSOR);
        if (modeSensor != null) {
            modeSensor.setAlpha(sensor ? 1f : FeatureAccess.DISABLED_ALPHA);
        }
        if (modeHint != null) {
            modeHint.setText(sensor ? R.string.daynight_mode_sensor_hint
                    : R.string.daynight_sensor_unavailable);
        }
    }

    private void paintMode(Button button, boolean selected) {
        FrostedPageChrome.styleGlassButton(button, currentModeIsNight(), selected);
    }

    private void renderTimes() {
        setText(dayHourText, twoDigits(draft.dayHour()));
        setText(dayMinuteText, twoDigits(draft.dayMinute()));
        setText(nightHourText, twoDigits(draft.nightHour()));
        setText(nightMinuteText, twoDigits(draft.nightMinute()));
    }

    /** 状态行：当前实际生效的日夜档（不是草稿），让用户看得出设置有没有落地。 */
    private void renderCurrent() {
        int mode = controller == null ? DayNightHelper.MODE_UNSET : controller.currentMode();
        if (DayNightHelper.isDayMode(mode)) {
            setStatus(R.string.daynight_current_day);
        } else if (DayNightHelper.isNightMode(mode)) {
            setStatus(R.string.daynight_current_night);
        } else {
            setStatus(R.string.daynight_status_ready);
        }
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /** 无 Context（纯 JVM 单测）时跳过，不为了刷一行状态去建一个假文案。 */
    private void setStatusText(String text) {
        if (statusText != null && text != null) {
            statusText.setText(text);
        }
    }

    private static void setText(TextView view, String text) {
        if (view != null) {
            view.setText(text);
        }
    }

    // ---------------- 纯逻辑 ----------------

    /** 两位数时间：08 / 30，固定 Locale 避免某些固件按本地数字排版。 */
    static String twoDigits(int value) {
        return String.format(Locale.US, "%02d", value);
    }

    /** "06:00" 形式的时刻文本，给状态行用。 */
    static String timeText(int hour, int minute) {
        return twoDigits(hour) + ":" + twoDigits(minute);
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
