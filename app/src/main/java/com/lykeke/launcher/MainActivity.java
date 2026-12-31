package com.lykeke.launcher;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.core.app.ActivityCompat;

import com.lykeke.launcher.cover.CoverService;
import com.lykeke.launcher.daynight.AmapThemeBridge;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.HostEmbedCapability;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.OneTimeHint;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.WeatherLoader;
import com.lykeke.launcher.desktop.BackButton;
import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.desktop.QuickActions;
import com.lykeke.launcher.desktop.WeatherCardText;
import com.lykeke.launcher.desktop.WeatherSourceText;
import com.lykeke.launcher.floatball.FloatBallService;
import com.lykeke.launcher.floatball.FloatBallTileBinder;
import com.lykeke.launcher.floatball.FloatBallYieldRegistration;
import com.lykeke.launcher.floatball.OverlayPermissionRow;
import com.lykeke.launcher.hud.HudHelper;
import com.lykeke.launcher.music.MusicSearchPage;
import com.lykeke.launcher.music.Source;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.ui.HintBar;
import com.lykeke.launcher.ui.PageOverlay;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PlatformPrivilegeText;
import com.lykeke.launcher.ui.ThemedSpinner;
import com.lykeke.launcher.ui.ToolboxWiring;
import com.lykeke.launcher.vehicle.Probe;
import com.lykeke.launcher.weather.Weather;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 车机主界面诊断与控制台。
 * 负责各子系统状态展示、触发自检与服务交互。
 *
 * 本页不再自己贴沉浸式标志位。
 */
public class MainActivity extends ImmersiveActivity
        implements ToolboxWiring.CoverStateRepainter {

    private static final int REQ_LOCATION = 41;

    /**
     * 封面服务状态行的两档色资源。
     *
     * （{@code #9AA0B4} / {@code #22C55E}），压在日间浅玻璃磁贴上只有 2.29:1 与 2.05:1。
     * 这块磁贴在日间是白底，绿色强调字读不出来——真机像素实测 648 个像素是
     * {@code #22C55E} 压 {@code #F1F3F7}。改走 {@code colors.xml} 的日夜分档令牌后，
     * 日间是 8.21:1、夜间 8.53:1。
     */
    private static final int COLOR_MUTED_DAY = R.color.text_muted_light;
    private static final int COLOR_MUTED_NIGHT = R.color.muted_fg_night;
    private static final int COLOR_OK_DAY = R.color.accent_day;
    private static final int COLOR_OK_NIGHT = R.color.accent;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView tvEnv;
    /**
     * 原因那句直接引 {@link HostEmbedCapability#reason()}，不在这里另写一份。
     */
    private TextView tvHostEmbed;
    private TextView tvSilentInstall;
    private TextView tvMediaControl;
    private TextView tvDefaultHome;
    private TextView tvSecureSettings;
    private TextView tvForegroundIdentity;
    private TextView tvKillBackground;
    private TextView tvOfflineClock;
    private TextView tvReadLogs;
    /** 天气磁贴两行读数：取数、兜底与两行文案全在 {@link WeatherPanelBinder}。 */
    private WeatherPanelBinder weatherPanel;
    private TextView tvStatus;
    private TextView tvLyricTitle;
    private LinearLayout songBox;
    private LinearLayout lyricBox;
    private LinearLayout probeBox;
    private View divider;
    private EditText etKeyword;
    private Spinner spSource;
    private Button btnSearch;
    private Button btnProbe;
    private HintBar toolboxHint;
    private Button btnCover;
    private Button btnHud;
    private TextView tvCover;
    /** 封面服务是否在跑：{@link #setCoverState} 唯一写入，切档重上色时读它。 */
    private boolean coverRunning;
    private TextView tvHud;
    private ImageView ivHud;
    private Spinner spHudDevice;
    private Spinner spDefaultMode;
    private Button btnHudPush;

    private HudHelper hudHelper;
    private MusicSearchHelper musicHelper;
    private PageOverlay pageOverlay;
    private VendorProbeEntry probeEntry;
    private Source picked;

    /** 日夜接线（薄壳）：注册即上色，onDestroy 必须 release，否则 ThemeApplier 会持有本页。 */
    private PageThemeBinder themeBinder;

    /** 车机日夜广播订阅：让本页跟着桌面一起换档（桌面收导航与车道，本页只听日夜）。 */
    private final AmapThemeBridge amapTheme = new AmapThemeBridge();

    private PlayingStatusBinder playingBinder;

    /**
     *
     * <p><b>为什么用这一格</b>：登记与销账必须<b>成对</b>，
     * 收在一个对象里，「开一次登记一次、销毁一次销一次」不会漏一边。
     */
    private final FloatBallYieldRegistration ballYield = new FloatBallYieldRegistration();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        initViews();
        // 随开页新建，所以 binder 也在 bindMusicSearch 里建（attach 在开页时调）。
        initSpinners();
        initListeners();
        initPageEntries();
        wireToolboxBackButton();
        applyToolboxPanelLayout();
        askLocationThenLoadWeather();
        ToolboxWiring.install(this);
        showToolboxHintIfNeeded();
        bindDayNight();
        // 此前只有桌面 onCreate 调这个，于是「工具箱快捷方式冷启动 / 桌面被回收后进工具箱」
        // 两条路径上球都不在屏。start 幂等（已在屏就什么都不做），重复调用安全。
        FloatBallService.start(this);
        // 那一格的状态行与按钮必须照着真实状态画，否则用户看到的是「已开启」但屏上什么都没有。
        FloatBallTileBinder.attach(this);
    }

    /**
     *
     * <p>两件事：① 按屏宽 100% 给面板定宽（铺满整屏）；② 铺玻璃底（MAIN 区，按档）。
     *
     * 在 1280 屏上只给 922px 宽，两侧各空 179px，只能排 3 列、28 块磁贴要滚 5 屏。
     * 这一页是整页磁贴（界面层级），满屏才是它该有的形态。
     * 宽度与玻璃底两件 XML 写不出来的事都收在 {@link com.lykeke.launcher.ui.ToolboxPanelLayout}，
     * 本方法只调那两句。
     */
    private void applyToolboxPanelLayout() {
        View panel = findViewById(R.id.scroll);
        if (panel == null) {
            return;
        }
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        com.lykeke.launcher.ui.ToolboxPanelLayout.applyPanelWidth(panel, screenWidth);
        com.lykeke.launcher.ui.ToolboxPanelLayout.applyFullGlass(panel,
                com.lykeke.launcher.ui.PageNightMode.isNight());
    }

    /**
     * 工具箱顶部的一次性提示：「这里所有功能都能用方向键选」。
     *
     * <p><b>为什么只提示一次</b>：这是一句操作常识提示，不是状态展示——
     * 出现一次就够）。看过与否落盘在 domain 层 {@link OneTimeHint}
     * （键 {@code hint_toolbox_dpad_seen}），熄火不丢。
     *
     * <p><b>为什么在 onCreate 而不是首帧后</b>：工具箱是二级页，用户已经主动进来了，
     * 提示条不拦任何内容（磁贴在它下方照常可点），早一帧出现就早一帧能被看到。
     */
    private void showToolboxHintIfNeeded() {
        final OneTimeHint hint = OneTimeHint.toolboxDpad(SettingsStores.get(this));
        if (!hint.shouldShow()) {
            return;
        }
        toolboxHint = HintBar.attach(
                (ViewGroup) findViewById(R.id.fl_toolbox_hint_host),
                0,
                getString(R.string.hint_toolbox_dpad),
                new Runnable() {
                    @Override
                    public void run() {
                        hint.markSeen();
                    }
                });
    }

    /**
     * BACK 的第一优先级是收提示条：无触摸屏车机上提示在场时，返回键就是它的关钮之一
     * （确认键走「知道了」按钮，焦点自动落在上面）。收完本轮按键不继续下发。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && toolboxHint != null && toolboxHint.isShowing()) {
            toolboxHint.acknowledge();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     *
     * <p><b>修的是用户实报的「工具箱没有返回按钮」</b>：本页原先只有实体 BACK 一条退路，
     * 而这台车机的无障碍服务一旦没绑定（或用户根本按不到物理返回键），进来就出不去——
     * 用户原话是「卡在这里出不来」。桌面早就有那颗自绘返回钮，工具箱却没有。
     *
     * <p><b>复用桌面那一颗，不另画一个</b>：控件是 {@link BackButton}，尺寸取它自己的
     * {@code sizePx()}（与 {@code NavTouchHost} 同一口径 = 48dp），点击 / 确认键 / 长按
     * 三条语义都留在控件里。本方法只做两件事——按控件尺寸下发宽高、把两个出口接到
     * 「退回桌面」上。
     *
     * <p><b>单击与长按都回桌面，是有意的</b>：工具箱是桌面上的一级页面，它下面没有第二层。
     * 桌面上「单击退一层 / 长按回主屏」有意义（那里有抽屉、菜单、各页面），在这里两层
     * 目标完全相同；让它「单击没反应」才是骗人。
     *
     * <p><b>为什么用 {@code finish()} 而不是 {@code startActivity}</b>：工具箱是被桌面
     * {@code startActivity} 拉起来的独立 Activity。直接结束自己 = 栈顶回到桌面，这是
     * 唯一不会又新建一份桌面实例的退法（桌面是 {@code singleTask}，另起一次只会把它提到
     * 前台并重建）。与「按实体 BACK 键」落到同一结果。
     */
    private void wireToolboxBackButton() {
        View back = findViewById(R.id.btn_toolbox_back);
        if (!(back instanceof BackButton)) {
            return;
        }
        BackButton button = (BackButton) back;
        ViewGroup.LayoutParams params = button.getLayoutParams();
        if (params != null) {
            int size = BackButton.sizePx(this);
            if (size > 0) {
                params.width = size;
                params.height = size;
                button.setLayoutParams(params);
            }
        }
        button.setOnNavAction(new BackButton.OnNavAction() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onHome() {
                finish();
            }
        });
    }

    /**
     * 日夜接线：把本页挂到进程单例 {@code ThemeApplier} 上，切档时刷新整页配色。
     *
     * <p><b>为什么走回调而不是 {@code values-night/}</b>：{@code UiModeManager#setNightMode}
     * 需要 {@code MODIFY_DAY_NIGHT_MODE}（signature|privileged 级），本工程不依赖平台签名，
     * 系统 UiMode 只读不写，资源限定符 {@code -night} 永远不会被激活。因此日夜档一律由
     * {@code ThemeApplier} 算好推下来（见 {@code daynight/DayNightApplier} 类注释）。
     *
     * <p><b>首帧就有颜色</b>：{@code addListener} 注册即回调当前色，
     * 不用等用户手动切日夜才上色。
     *
     * <p><b>先把落盘档喂给应用器</b>：{@code ThemeApplier} 在本工程里只有桌面
     * （{@code desktop/LauncherTheme.applyMode}）会推档，进程冷启动后它默认是日间。
     * 本页若只注册不听，从桌面切到夜间档再进工具箱会看到日间配色。
     * 所以先按 {@code DayNightController} 已算好的当前档（缓存/落盘值优先，仅当值非法时才
     * 按墙钟重算）
     * 喂一次——<b>只读不写</b>，不 start 控制器、不碰闹钟、不注册会与桌面互相
     * {@code stop()} 的监听。
     */
    private void bindDayNight() {
        seedThemeFromDayNightController();
        amapTheme.bind(this);
        themeBinder = new PageThemeBinder(this, R.id.toolbox_root,
                mode -> {
                    // 否则夜里切成日间档，那一行还留着夜间浅字压在浅底上（实测看不见）。
                    ToolboxWiring.applyDayNight(this, mode);
                    OverlayPermissionRow.attach(this);
                    // 早期迭代：面板玻璃底与自适应对比度兜底放在装配层上色之后，
                    // 让磨砂厚度与提升后的字色一起落定。
                    View panel = findViewById(R.id.scroll);
                    com.lykeke.launcher.ui.ToolboxPanelLayout.applyFullGlass(panel, mode == 1);
                });
        themeBinder.bind();
    }

    /**
     * 把日夜调度器当前的档喂给主题应用器。
     *
     * <p><b>为什么用 {@code getInstance} 而不是 {@code peekInstance}</b>：工具箱页可以被
     * 快捷方式直接冷启动，那时桌面还没起、单例也不存在；{@code peekInstance()} 会返回 null，
     * 本页就退化成日间档，夜里从「工具箱」图标直接进来会白一片。{@code getInstance} 只是
     * <b>构造</b>调度器，{@code currentMode()} <b>以缓存值优先</b>——缓存是构造时取自
     * {@code settings.lastMode()} 的落盘值，只有它非法（{@code MODE_UNSET} = -1 之类）时才
     * 按调度模式重算一次并写回，不是每次调用都按墙钟算。读取不 {@code start()}、
     * 不挂闹钟、不注册会被桌面 {@code stop()} 摘掉的监听，也不落盘、不发主题回调。
     *
     * <p><b>为什么要重复喂</b>：日夜链路的驱动方是桌面（{@code DayNightHost} 起调度 →
     * {@code LauncherTheme.applyMode} → {@code ThemeApplier} 通知）。本页只订阅
     * {@code ThemeApplier}，不自己起调度——两个 {@code start()/stop()} 会互相把对方的监听摘光。
     * 因此本页在 {@code onCreate} 与 {@code onResume} 各喂一次：
     * 页面在后台期间跨过 18:00 再回来，也能拿到最新档，不靠桌面是否恰好推过。
     */
    private void seedThemeFromDayNightController() {
        DayNightController controller = DayNightController.getInstance(this);
        ThemeApplier applier = ThemeApplier.getInstance();
        if (controller != null && applier != null) {
            applier.onDayNightChanged(controller.currentMode());
        }
    }

    /**
     * 当前档位（只读）：与 {@link #seedThemeFromDayNightController()} 同一来源。
     *
     * <p>Spinner 的选中视图迟到时要按同一个档上色，不能自己再算一次——
     * 两处各算一遍就会出现「页面已经是夜间档、下拉还是日间字色」的错配。</p>
     */
    private int currentDayNightMode() {
        DayNightController controller = DayNightController.getInstance(this);
        return controller != null ? controller.currentMode() : DayNightHelper.MODE_DAY;
    }

    private void initViews() {
        tvEnv = find(R.id.tvEnv);
        tvHostEmbed = find(R.id.tvHostEmbed);
        tvSilentInstall = find(R.id.tvSilentInstall);
        tvMediaControl = find(R.id.tvMediaControl);
        tvDefaultHome = find(R.id.tvDefaultHome);
        tvSecureSettings = find(R.id.tvSecureSettings);
        tvForegroundIdentity = find(R.id.tvForegroundIdentity);
        tvKillBackground = find(R.id.tvKillBackground);
        tvOfflineClock = find(R.id.tvOfflineClock);
        tvReadLogs = find(R.id.tvReadLogs);
        weatherPanel = new WeatherPanelBinder(this, io, main);
        btnProbe = find(R.id.btnProbe);
        probeBox = find(R.id.probeBox);
        btnCover = find(R.id.btnCover);
        btnHud = find(R.id.btnHud);
        tvCover = find(R.id.tvCover);
        tvHud = find(R.id.tvHud);
        ivHud = find(R.id.ivHud);
        spHudDevice = find(R.id.spHudDevice);
        btnHudPush = find(R.id.btnHudPush);
        spDefaultMode = find(R.id.spDefaultMode);
        // 值完全一样（CapabilityGate 启动时读一次并缓存），只是全工程只剩一个真相源。
        tvEnv.setText(getString(R.string.env_probe) + " · API "
                + com.lykeke.launcher.domain.EffectiveGate.get().sdkInt());        bindHostEmbedState();
        bindPlatformPrivilegeState();
        hudHelper = new HudHelper(this, io, main, btnHud, tvHud, ivHud, spHudDevice, btnHudPush);
        // 它们搬到 page_music_search.xml，随「音乐搜索」那一页建出来时再接（bindMusicSearch）。
    }

    /**
     *
     * <p><b>为什么接线是「每次开页接一次」而不是 {@code onCreate} 一次</b>：
     * 表单已经搬进页面，页面由 {@link PageOverlay} 每次新造、关掉就销毁，
     * 控件引用不可能在宿主里长期持有。这里把原来 {@code initViews} /
     * {@code initSpinners} / {@code initListeners} / {@code doSearch} 四段里
     * 与音乐搜索有关的部分<b>原样</b>接在页面自己的视图上——控件 id 一个没改，
     * 行为与迁移前逐条一致。
     *
     * @param page 刚建好的音乐搜索页
     */
    private void bindMusicSearch(MusicSearchPage page) {
        if (page == null) {
            return;
        }
        etKeyword = (EditText) page.findViewById(R.id.etKeyword);
        spSource = (Spinner) page.findViewById(R.id.spSource);
        btnSearch = (Button) page.findViewById(R.id.btnSearch);
        tvStatus = (TextView) page.findViewById(R.id.tvStatus);
        tvLyricTitle = (TextView) page.findViewById(R.id.tvLyricTitle);
        songBox = (LinearLayout) page.findViewById(R.id.lyricSongs);
        lyricBox = (LinearLayout) page.findViewById(R.id.lyricLines);
        divider = page.findViewById(R.id.divider);
        musicHelper = new MusicSearchHelper(this, io, main, songBox, lyricBox, tvLyricTitle,
                divider, tvStatus, btnSearch);
        musicHelper.bindSourcePicker(spSource, new MusicSearchHelper.SourcePick() {
            @Override
            public void onPicked(Source source) {
                picked = source;
            }
        });
        btnSearch.setOnClickListener(v -> doSearch());
        etKeyword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch();
                return true;
            }
            return false;
        });
        // binder 每开一次页新建：它持有的是本页刚建的 tvStatus / etKeyword。
        playingBinder = new PlayingStatusBinder(tvStatus, etKeyword, main, this::doSearch);
        playingBinder.attach();
        // 第三方音源起播：IO 线程解析 URL、主线程 playRemote 的实现收在 ThirdPartyPlayRunner
        musicHelper.setPlayCallback(ThirdPartyPlayRunner.shared(this));
    }

    /** 关页 / 销毁宿主：注销播放监听，别让一个已销毁的页面继续被回调写字。 */
    private void unbindMusicSearch() {
        if (playingBinder != null) {
            playingBinder.detach();
            playingBinder = null;
        }
        musicHelper = null;
        etKeyword = null;
        spSource = null;
        btnSearch = null;
        tvStatus = null;
        tvLyricTitle = null;
        songBox = null;
        lyricBox = null;
        divider = null;
    }

    /**
     *
     * <p><b>为什么每次进页都现算</b>：用户在别的机器上换了签名重装、或者本机固件被
     * 刷过之后，这一档会变。缓存一份判定只会在那种时候骗人，而这是用户判断
     * 「我要不要折腾平台签名」的唯一依据。
     *
     * <p><b>判定只走一处</b>：{@link HostEmbedCapability} 的三态由 domain 层算好
     * （版本 / 显示栈 / 特权三件事合成一句人话），本方法只负责把一行字贴到界面上。
     * 三档标签取自字符串资源，原因那句直接引 {@link HostEmbedCapability#reason()}，
     * 不在这里另写一份——两份迟早说成两件事。
     */
    private void bindHostEmbedState() {
        if (tvHostEmbed == null) {
            return;
        }
        HostEmbedCapability capability = hostEmbedCapability();
        StringBuilder line = new StringBuilder(getString(R.string.host_embed_state_prefix));
        if (capability.isAvailable()) {
            line.append(getString(R.string.host_embed_state_ok));
        } else {
            line.append(capability.state() == HostEmbedCapability.State.NO_PRIVILEGE
                    ? getString(R.string.host_embed_state_no_privilege)
                    : getString(R.string.host_embed_state_unsupported));
            String reason = capability.reason();
            if (reason != null && !reason.trim().isEmpty()) {
                line.append(" —— ").append(reason);
            }
        }
        tvHostEmbed.setText(line.toString());
    }

    /**
     * 三态判定：版本 + 显示栈 + 特权。
     *
     * <p>版本与显示栈取自生效能力门（{@link com.lykeke.launcher.domain.EffectiveGate}），
     * 不是这里自己读 {@code Build.VERSION}——那个数字全工程只有一个真相源。
     * 显示栈能不能用由 {@code DisplayManager} 是否拿得到回答。
     */
    private HostEmbedCapability hostEmbedCapability() {
        ICapabilityGate gate = com.lykeke.launcher.domain.EffectiveGate.get();
        boolean displayReady = getSystemService(DISPLAY_SERVICE) != null;
        return HostEmbedCapability.of(gate.sdkInt(),
                gate.can(ICapabilityGate.FEATURE_HOST_EMBED), displayReady);
    }

    /**
     *
     * <p><b>判定只走能力门</b>：三条结论一律问 {@code EffectiveGate}（本页不 import
     * {@code android.os.Build}，也不自己查权限）。原因那句也来自能力门的 {@code reasonOf}，
     * 不在本类或资源里另写一份——两份迟早说成两件事。
     *
     * <p><b>为什么每次进页都现算</b>：与「主机内嵌」那行同一个理由——用户可能在另一台
     * 机器上换了签名重装，缓存一份判定只会在那种时候骗人，而这一页正是他判断
     * 「我要不要折腾平台签名」的唯一依据。
     *
     * <p><b>拼装抽在 {@link PlatformPrivilegeText}</b>：本工程没有 Robolectric，
     * {@code setText} 在 JVM 上跑不动，而那三行最易错的地方就是「哪一档贴哪句」。
     */
    private void bindPlatformPrivilegeState() {
        ICapabilityGate gate = com.lykeke.launcher.domain.EffectiveGate.get();
        boolean silent = gate.can(ICapabilityGate.FEATURE_SILENT_INSTALL);
        boolean media = gate.can(ICapabilityGate.FEATURE_MEDIA_CONTROL);
        boolean home = gate.can(ICapabilityGate.FEATURE_DEFAULT_HOME);
        bindPrivilegeLine(tvSilentInstall, R.string.platform_privilege_silent_install,
                ICapabilityGate.FEATURE_SILENT_INSTALL, silent, gate);
        bindPrivilegeLine(tvMediaControl, R.string.platform_privilege_media_control,
                ICapabilityGate.FEATURE_MEDIA_CONTROL, media, gate);
        bindPrivilegeLine(tvDefaultHome, R.string.platform_privilege_default_home,
                ICapabilityGate.FEATURE_DEFAULT_HOME, home, gate);
        boolean secure = gate.can(ICapabilityGate.FEATURE_SECURE_SETTINGS);
        boolean foreground = gate.can(ICapabilityGate.FEATURE_REAL_GET_TASKS);
        bindPrivilegeLine(tvSecureSettings, R.string.platform_privilege_secure_settings,
                ICapabilityGate.FEATURE_SECURE_SETTINGS, secure, gate);
        bindPrivilegeLine(tvForegroundIdentity, R.string.platform_privilege_foreground_identity,
                ICapabilityGate.FEATURE_REAL_GET_TASKS, foreground, gate);
        // 「离线对时」这一行按**时刻**那把钥匙显示；时区那一格在页内各自判。
        boolean kill = gate.can(ICapabilityGate.FEATURE_KILL_BACKGROUND);
        boolean clock = gate.can(ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME);
        boolean logs = gate.can(ICapabilityGate.FEATURE_READ_LOGS);
        bindPrivilegeLine(tvKillBackground, R.string.platform_privilege_kill_background,
                ICapabilityGate.FEATURE_KILL_BACKGROUND, kill, gate);
        bindPrivilegeLine(tvOfflineClock, R.string.platform_privilege_clock,
                ICapabilityGate.FEATURE_OFFLINE_CLOCK_TIME, clock, gate);
        bindPrivilegeLine(tvReadLogs, R.string.platform_privilege_read_logs,
                ICapabilityGate.FEATURE_READ_LOGS, logs, gate);
    }

    /**
     * 贴一行。
     *
     * @param target   目标行；null 时什么也不做（布局换了也不会崩）
     * @param nameRes  功能名资源
     * @param feature  对应的能力编号（取原因用）
     * @param available 能力门结论
     * @param gate     能力门（取原因）
     */
    private void bindPrivilegeLine(TextView target, int nameRes, int feature,
                                   boolean available, ICapabilityGate gate) {
        if (target == null) {
            return;
        }
        target.setText(PlatformPrivilegeText.of(
                getString(nameRes),
                getString(R.string.platform_privilege_ok),
                getString(R.string.platform_privilege_no),
                available,
                available ? "" : gate.reasonOf(feature)));
    }

    /**
     *
     * <p>音乐搜索的来源下拉已随表单搬进 {@link MusicSearchPage}，由
     * {@link MusicSearchHelper#bindSourcePicker} 在开页时装——本方法只管桌面这一枚。
     */
    private void initSpinners() {
        DefaultModeHelper.bind(this, spDefaultMode);
    }

    private void initListeners() {
        find(R.id.btnWeather).setOnClickListener(v -> loadWeather());
        btnProbe.setOnClickListener(v -> runProbe());
        btnCover.setOnClickListener(v -> toggleCover());
        btnHud.setOnClickListener(v -> buildHud());
        find(R.id.btnHudPick).setOnClickListener(v -> loadHudDevices());
        btnHudPush.setOnClickListener(v -> pushHud());
        find(R.id.btnHudLocal).setOnClickListener(v -> pushHudLocal());
        // 系统设置：桌面「设置」开的是本页，系统设置在这里当二级入口（车机固件可能把它裁掉）
        find(R.id.btnSystemSettings).setOnClickListener(
                v -> QuickActions.launchSystemSettings(this));
        // 点它永远开不出东西）。按钮真按下去与磁贴确认键落到同一个出口。
        find(R.id.btnMusicSearchOpen).setOnClickListener(v -> openMusicSearchPage());
        // 遮罩已退场（layout 里 visibility=gone）；这一句留着无害（点不到），
        // 也不删——免得以后又回到弹层形态时忘了把语义补回去。
        View scrim = find(R.id.toolbox_scrim);
        if (scrim != null) {
            scrim.setOnClickListener(v -> finish());
        }
        // 逻辑在 ui/ToolboxEnvDetails 一处（MainActivity 不再自己写一遍显隐规则）。
        // 根取 android.R.id.content：明细容器与按钮都在 setContentView 的那棵树下。
        com.lykeke.launcher.ui.ToolboxEnvDetails.bind(findViewById(android.R.id.content));
    }

    /**
     *
     * <p>页面每开一次新造一份（表单状态不跨开关保留），控件接线在
     * {@link #bindMusicSearch} 里现接——与迁移前 {@code onCreate} 里那几段逐条对应。
     * 关页时由 {@link #unbindMusicSearch()} 注销播放监听，避免已销毁的页面继续被回调写字。
     *
     * <p><b>为什么门用 {@code FEATURE_CLOUD_SETTINGS}</b>：音乐搜索这一页与云盘设置同属
     * {@code FEATURE_BASE} 档，用它的门既能过能力门这一关，又不会把「音乐全屏页」那个
     * 标了预留、且由 {@code FeatureFlagsReservedTest} 钉着「生产代码不许引用」的编号
     * 变成活门。那条守护正是为「有人接了线却忘了更新语义」立的。
     */
    private void openMusicSearchPage() {
        if (pageOverlay == null) {
            return;
        }
        final MusicSearchPage page = new MusicSearchPage(this);
        bindMusicSearch(page);
        boolean opened = pageOverlay.open(FeatureFlags.FEATURE_CLOUD_SETTINGS,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        return page;
                    }
                }, true);
        if (!opened) {
            unbindMusicSearch();
        }
    }

    /**
     * 座舱页面入口：空调 / 驾驶模式 / 定时任务 / 局域网 / 更新 / 方控诊断 / 关于 / 故障汇报，
     * 统一走能力门。
     *
     * 那条接线后，本方法同时顶到单函数 50 行与单文件 500 行两道门槛，登记整段迁出；
     * 宿主只剩建弹层与建侦察页装配点两件事，每页构造仍然只有一处。
     *
     * <p><b>接口侦察页不再绑磁贴</b>：磁贴在 {@code ToolboxTiles} 里标了 {@code hidden}，
     * 不进工具箱网格，内容源块由 {@code ToolboxWiring.collapseHiddenContents} 收起来。
     * 入口改到关于页版本行连击 5 次，构造在 {@link VendorProbeEntry}。原来那条
     * {@code find(R.id.btnVendorProbe).bind(...)} 已撤掉：块是 {@code GONE} 的、点不到，
     * 留着只是一条无人可达的注册，反而会让人误以为磁贴入口还在。
     */
    private void initPageEntries() {
        pageOverlay = new PageOverlay(this);
        probeEntry = new VendorProbeEntry(this, io, closeOverlay());
        PageEntries.register(this, pageOverlay, probeEntry, closeOverlay());
    }

    private View.OnClickListener closeOverlay() {
        return v -> pageOverlay.close();
    }

    /**
     * 天气要位置：先看能不能「在使用时申请权限」，能就现场问一次。
     *
     * {@code FEATURE_RUNTIME_PERM}，跳过业务台账
     * {@link FeatureFlags#FEATURE_RUNTIME_PERM_REQUEST}——登记号零生产消费，
     * 台账与代码各说各话。两层的分工是：业务功能点回答「这个入口/这段流程要不要现场授权」，
     * 系统能力回答「这台车支不支持现场授权」；直接问后者会让将来「哪条流程该现场申请」
     * 这件事散落在各调用点（本工程已有 {@code pip/FloatWindowController} 另一处）。
     */
    private void askLocationThenLoadWeather() {
        ICapabilityGate gate = CapabilityGate.getInstance();
        if (FeatureAccess.canOpen(FeatureFlags.FEATURE_RUNTIME_PERM_REQUEST, gate)
                && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
        }
        loadWeather();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_LOCATION) {
            loadWeather();
        }
    }

    /**
     * 取一次天气。
     *
     * <p>三级兜底（车机 → 公网 → 缓存）与两行文案全部在 {@link WeatherPanelBinder}：
     * 取数与兜底是一件事，本站只负责在需要的时候叫一声。
     */
    private void loadWeather() {
        weatherPanel.load();
    }

    private void doSearch() {
        if (musicHelper == null || etKeyword == null) {
            return;                     // 页没开：搜索框与 helper 都不存在
        }
        musicHelper.search(etKeyword.getText().toString().trim(), picked);
    }

    private void runProbe() {
        btnProbe.setEnabled(false);
        probeBox.setVisibility(View.VISIBLE);
        probeBox.removeAllViews();
        ProbeReportHelper.showRunning(this, probeBox);
        io.execute(() -> {
            final Probe.Report r = Probe.run(MainActivity.this);
            main.post(() -> {
                btnProbe.setEnabled(true);
                ProbeReportHelper.show(MainActivity.this, probeBox, r);
            });
        });
    }

    private void toggleCover() {
        CoverService svc = CoverService.running();
        if (svc != null && svc.isRunning()) {
            CoverService.stop(this);
            setCoverState(false);
        } else {
            CoverService.start(this);
            setCoverState(true);
        }
    }

    private void setCoverState(boolean on) {
        coverRunning = on;
        btnCover.setText(on ? R.string.stop : R.string.start);
        tvCover.setText(on ? R.string.cover_running : R.string.cover_stopped);
        boolean day = DayNightHelper.isDayMode(currentDayNightMode());
        int token = on
                ? (day ? COLOR_OK_DAY : COLOR_OK_NIGHT)
                : (day ? COLOR_MUTED_DAY : COLOR_MUTED_NIGHT);
        tvCover.setTextColor(getResources().getColor(token));
    }

    /**
     *
     * <p>{@code ToolboxWiring.applyDayNight} 切档时会调一次；本方法只重上颜色，
     * 不改文案、不重算运行状态——状态由 {@link #setCoverState(boolean)} 唯一决定，
     * 这里读的就是它记下的那个值。
     */
    @Override
    public void repaintCoverState() {
        setCoverState(coverRunning);
    }

    @Override
    protected void onResume() {
        super.onResume();
        CoverService svc = CoverService.running();
        setCoverState(svc != null && svc.isRunning());
        if (playingBinder != null) {
            playingBinder.refresh();
        }
        // 回到前台先对齐一次日夜档：页面在后台期间可能跨过了 18:00 / 06:00
        seedThemeFromDayNightController();
        // 还开着，监听者还在、接收器却没了——切档广播进不来，本页冻在旧档。
        // startListening 幂等，回前台重新申明一次即可（理由见 AmapThemeBridge#ensureListening）。
        amapTheme.ensureListening();
        // 收不到任何回调——每次回到本页重判一次，并顺手把球拉起来（判据全在 floatball 包）。
        FloatBallTileBinder.refreshOnResume(this);
        // 授权页在本进程之外，收不到任何回调；本行不缓存结论，每次可见都重新问一次系统。
        OverlayPermissionRow.attach(this);
        // 工具箱是**另一个 Activity**（另一个窗口），它自己的焦点树要单独订阅一次。
        com.lykeke.launcher.ui.GlassFocusGlow.watch(getWindow().getDecorView());
        com.lykeke.launcher.ui.GlassFocusGlow.refresh(getWindow().getDecorView());
        // 弹层是模态的，底下一层整体退场——浮层之上的球本就不该抢焦点，
        // 而球的默认落点（右上角）正好压住标题栏那枚返回键（实测重叠 42×43px）。
        // 让位只改「此刻在不在屏上」，落点一个字节都不改。
        ballYield.open();
        PageOverlay.resume(pageOverlay);
    }

    private void buildHud() {
        hudHelper.buildHud();
    }

    private void loadHudDevices() {
        hudHelper.loadHudDevices();
    }

    private void pushHud() {
        hudHelper.pushHud();
    }

    private void pushHudLocal() {
        String action = ((EditText) find(R.id.etHudAction)).getText().toString().trim();
        hudHelper.pushHudLocal(action);
    }

    @Override
    protected void onDestroy() {
        PageOverlay.close(pageOverlay);
        // 与 onResume 的登记配对；计数在 FloatBallYield 一处，不在这里记。
        ballYield.close();
        unbindMusicSearch();
        amapTheme.release();
        // 必须先摘主题回调：ThemeApplier 是进程单例，不摘会一直持有已销毁的页面视图
        if (themeBinder != null) {
            themeBinder.release();
            themeBinder = null;
        }
        super.onDestroy();
        if (hudHelper != null) {
            hudHelper.close();
        }
        io.shutdownNow();
    }

    @SuppressWarnings("unchecked")
    private <T extends View> T find(int id) {
        return (T) findViewById(id);
    }
}
