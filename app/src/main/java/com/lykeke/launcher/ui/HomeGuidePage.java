package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.BootAutostartProbe;
import com.lykeke.launcher.data.HomeSettingsLauncher;
import com.lykeke.launcher.domain.DefaultHomeGrant;
import com.lykeke.launcher.domain.DefaultHomeState;
import com.lykeke.launcher.domain.HomeKeyDecision;
import com.lykeke.launcher.domain.HomeKeyTarget;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.StartupAutostartSwitch;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：{@code AndroidManifest.xml} 早就声明了
 * {@code ACTION_MAIN + CATEGORY_HOME + CATEGORY_DEFAULT}（本轮核实过，一行没动），
 * 但全工程<b>没有一处告诉用户「你得去系统设置里把它选成桌面」</b>。
 * 差距表 #6 记的正是这段空白：「靠 HOME category 生效，无独立开机自启开关」。
 *
 * <p><b>为什么不做开机弹窗</b>：老车机熄火即断电，每次上电都弹一层引导会挡住启动路径，
 * 用户还没看到桌面就先被问一句。入口放在工具箱设置里，想看的时候看。
 *
 * <hr>
 * <p><b>三种判定结果各说各话</b>（判据来自 {@link HomeSettingsLauncher#resolve}）：
 * <table border="1">
 *   <caption>三态与界面</caption>
 *   <tr><th>状态</th><th>界面写什么</th><th>「去设置」按钮</th></tr>
 *   <tr><td>{@link DefaultHomeState#YES}</td><td>「本应用已是默认桌面」</td>
 *       <td>隐藏（已经是了，再引导只会让用户困惑）</td></tr>
 *   <tr><td>{@link DefaultHomeState#NO}</td><td>「还不是默认桌面」</td>
 *       <td>显示，点了走三段降级</td></tr>
 *   <tr><td>{@link DefaultHomeState#UNKNOWN}</td><td>「这套系统不允许查询」</td>
 *       <td><b>显示</b>——查不到不等于不是，但用户仍需要一条去设置的路</td></tr>
 * </table>
 *
 * <p><b>跳不过去时不许点了没反应</b>：{@link HomeSettingsLauncher#openHomeSettings} 返回
 * {@link HomeSettingsLauncher#OPENED_NOTHING} 时，本页把状态行换成完整路径
 * 「请到 设置 → 默认应用 → 主屏幕 选择本应用」。这段文字在页内本来就常驻可见
 * （{@code home_guide_manual}），所以即便跳转失败，用户也不会一条路都找不到。
 *
 * <hr>
 * <p><b>开机自启：先查现状再决定要不要做</b>（派单任务 5 第 5 条）
 *
 * <p>现状查证结果：{@code RECEIVE_BOOT_COMPLETED} 早已声明，而且<b>已经有独立的自启能力</b>——
 * {@code keepalive/KeepAliveController} 在 {@code BOOT_COMPLETED} 上恢复常驻服务，
 * 不存在第二个。所以本页<b>不新造第二条开机通路</b>——再造一条会与保活编排抢启动时机。
 *
 * 本页不认识任何落盘键字面量，也不 import storage 层。降级提示（写不进 / 没权限 /
 * 不是默认桌面）由 {@link StartupAutostartSwitch#describe(int)} 给一句话，本页只显示。
 *
 * <hr>
 * 让用户选「按 HOME 回本桌面哪一页」。
 * 判定全在 {@link HomeKeyDecision}，本页只显示当前档位与结果。
 *
 * <hr>
 * （API 19 没有那个权限）」是<b>没有平台签名时</b>的判断。持有
 * {@code SET_PREFERRED_APPLICATIONS} 时「去设置」按钮先试代设，成功就明说
 * 「已设为默认桌面」；没成或没权限一律落到原来的三段降级。
 * 页内 {@code home_guide_limit_body} 那句限制文案也随之改成两档（有签名 / 没签名）。
 * 判定全在 {@link HomeKeyDecision}，本页只显示当前档位与结果。
 */
public class HomeGuidePage extends LinearLayout {

    private final DefaultHomeState homeState;
    private final Activity host;
    private final StartupAutostartSwitch autostart;
    private final StartupAutostartSwitch.Source bootSource;
    private final HomeKeyDecision homeTarget;

    private TextView stateText;
    private TextView manualText;
    private TextView statusText;
    private TextView autostartStateText;
    private TextView targetStateText;
    private Button actionButton;
    private Button autostartButton;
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
            glass = new PageGlassBinder(this, R.id.home_guide_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(PagePanelStyle.isNightMode(nightMode()));
                        }
                    });
        }
        glass.bind();
    }
    private Button targetButton;

    /**
     * 生产构造：状态取自平台层，自启与 HOME 目标都取自进程级设置存取口。
     *
     * @param context 宿主 Context
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public HomeGuidePage(Context context, View.OnClickListener onClose) {
        this(context, HomeSettingsLauncher.resolve(context), switchOf(context),
                probeOf(context), decisionOf(context), onClose);
    }

    /**
     * 便于单测注入：三态、自启开关、开机能力、HOME 目标都由外部给，本页只负责画。
     *
     * @param context    宿主 Context；null 时不加载布局（纯 JVM 单测路径）
     * @param homeState  三态判定结果；null 按「查不到」处理
     * @param autostart  自启开关出口；null 时那一段只说「状态未知」，点了不崩
     * @param bootSource 开机能力事实；null 时按「收不到开机广播」处理
     * @param homeTarget HOME 目标存储；null 时档位按出厂档显示
     * @param onClose    关闭回调
     */
    public HomeGuidePage(Context context, DefaultHomeState homeState,
                         StartupAutostartSwitch autostart,
                         StartupAutostartSwitch.Source bootSource,
                         HomeKeyDecision homeTarget, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.homeState = homeState != null ? homeState : DefaultHomeState.unknown();
        this.host = context instanceof Activity ? (Activity) context : null;
        this.autostart = autostart;
        this.bootSource = bootSource;
        this.homeTarget = homeTarget;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_home_guide, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindAction();
        bindAutostart();
        bindTarget();
        render();
        FocusChain.link(this, findViewById(R.id.btn_home_guide_close),
                findViewById(R.id.btn_home_guide_target));
    }

    // ---------------- 生产装配 ----------------

    /** 开关读写口：与 {@code KeepAliveController} 同一个 {@code ISettingsStore}。 */
    private static StartupAutostartSwitch switchOf(Context context) {
        return new StartupAutostartSwitch(
                context == null ? null : SettingsStores.get(context));
    }

    /** 开机能力事实：权限 / 接收器状态 / 默认桌面三态，全在平台层。 */
    private static StartupAutostartSwitch.Source probeOf(Context context) {
        return context == null ? null : new BootAutostartProbe(context);
    }

    /** HOME 目标存储：与 {@code LauncherActivity} 读的是同一份。 */
    private static HomeKeyDecision decisionOf(Context context) {
        return new HomeKeyDecision(context == null ? null : SettingsStores.get(context));
    }

    // ---------------- 版面 ----------------

    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PagePanelStyle.isNightMode(nightMode());
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.home_guide_section_state), night, false);
        PagePanelStyle.applySection(findViewById(R.id.home_guide_section_autostart), night, false);
        PagePanelStyle.applySection(findViewById(R.id.home_guide_section_target), night, false);
        PagePanelStyle.applySection(findViewById(R.id.home_guide_section_limit), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.home_guide_section_state,
                R.id.home_guide_section_autostart,
                R.id.home_guide_section_target,
                R.id.home_guide_section_limit);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_home_guide_close,
                R.id.btn_home_guide_autostart,
                R.id.btn_home_guide_target);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_home_guide_action), night, true);
    }

    private void collectViews() {
        stateText = (TextView) findViewById(R.id.tv_home_guide_state);
        manualText = (TextView) findViewById(R.id.tv_home_guide_manual);
        statusText = (TextView) findViewById(R.id.tv_home_guide_status);
        autostartStateText = (TextView) findViewById(R.id.tv_home_guide_autostart_state);
        targetStateText = (TextView) findViewById(R.id.tv_home_guide_target_state);
        actionButton = (Button) findViewById(R.id.btn_home_guide_action);
        autostartButton = (Button) findViewById(R.id.btn_home_guide_autostart);
        targetButton = (Button) findViewById(R.id.btn_home_guide_target);
        if (manualText != null) {
            manualText.setText(R.string.home_guide_manual);
        }
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_home_guide_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    // ---------------- 动作 ----------------

    /**
     * 「去设置」：有平台签名时先试代设，试不成再走 {@link HomeSettingsLauncher} 的三段降级。
     *
     * <p><b>顺序是「先加法、后引导」</b>：持有 {@code SET_PREFERRED_APPLICATIONS} 时
     * 直接把自己设成首选（一次加法调用 + 一次解析复核），成了就明说「已设为默认桌面」；
     * 没成、或者压根没那条权限，一律落到原来的三段降级。所以没有平台签名的车机上，
     *
     * <p><b>返回 {@code OPENED_NOTHING} 时必须有反应</b>：状态行换成
     * 「这台车机没提供跳转入口，请按上面的路径手动设置」，而不是静默什么都不发生。
     *
     * <p><b>不做减法</b>：{@link HomeSettingsLauncher#setAsDefaultHome} 只调一次
     * {@code addPreferredActivity}，不禁用别的桌面、不清用户原来的选择
     * （理由见那个方法的类注释，这一条是本轮最要紧的红线）。
     */
    private void bindAction() {
        if (actionButton == null) {
            return;
        }
        actionButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                int grant = HomeSettingsLauncher.setAsDefaultHome(host);
                if (grant == DefaultHomeGrant.OUTCOME_OK) {
                    // 复核已经通过，如实说：成功的只有这一种，其余都要落到引导页
                    setStatus(R.string.home_guide_applied);
                    renderHomeState();
                    return;
                }
                fallbackToGuide(grant);
            }
        });
    }

    /**
     * 代设没成（或没那条权限）时的退路：走原有的三段降级，并把「为什么没自动设上」说出来。
     *
     * @param grant {@link DefaultHomeGrant#OUTCOME_*}
     */
    private void fallbackToGuide(int grant) {
        int result = HomeSettingsLauncher.openHomeSettings(host);
        if (result == HomeSettingsLauncher.OPENED_NOTHING) {
            setStatus(R.string.home_guide_open_failed);
            return;
        }
        setStatus(grant == DefaultHomeGrant.OUTCOME_NO_PRIVILEGE
                ? R.string.home_guide_opened : R.string.home_guide_refused);
    }

    /**
     * 开机自启开关：直接读写 {@link StartupAutostartSwitch}（唯一真值来源）。
     *
     * <p>本页<b>不认识</b>落盘键名、也不新存一份。两份存储必然各说各话，
     * 而「开机自启到底开没开」只有一个真值。
     */
    private void bindAutostart() {
        if (autostartButton == null) {
            return;
        }
        autostartButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (autostart == null) {
                    return;
                }
                boolean next = !autostart.isEnabled();
                if (!autostart.setEnabled(next)) {
                    // 写盘失败：界面保持原状，并在自启那一段说清没写进去
                    render();
                    if (autostartStateText != null) {
                        autostartStateText.setText(
                                StartupAutostartSwitch.describe(StartupAutostartSwitch.REASON_WRITE_FAILED));
                        autostartStateText.setVisibility(VISIBLE);
                    }
                    return;
                }
                render();
                if (autostartStateText != null) {
                    autostartStateText.setText(R.string.home_guide_autostart_state_written);
                    autostartStateText.setVisibility(VISIBLE);
                }
                setStatus(next ? R.string.home_guide_autostart_status_on
                        : R.string.home_guide_autostart_status_off);
            }
        });
    }

    /**
     * HOME 目标：按一下切一档（四档循环），立刻落盘。
     *
     * <p><b>不假装能设默认桌面</b>：切档只影响「本桌面开着时按 HOME 回哪一页」。
     * 拦不到 HOME 的那种情况在页内第四段与目标说明里如实写明。
     */
    private void bindTarget() {
        if (targetButton == null) {
            return;
        }
        targetButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (homeTarget == null) {
                    return;
                }
                int before = homeTarget.target();
                int next = HomeKeyTarget.next(before);
                if (homeTarget.setTarget(next)) {
                    renderTarget();
                    return;
                }
                // 写盘失败：档位保持写之前那个，行里说清没存住
                if (targetStateText != null) {
                    targetStateText.setText(R.string.home_guide_target_state_not_written);
                }
            }
        });
    }

    // ---------------- 渲染 ----------------

    /** 唯一的渲染入口：状态行 / 按钮文案 / 去设置按钮的显隐。 */
    private void render() {
        renderHomeState();
        renderAutostart();
        renderTarget();
    }

    private void renderHomeState() {
        if (stateText != null) {
            stateText.setText(labelOf(homeState));
        }
        if (actionButton != null) {
            // 已是默认桌面时不必再引导：按钮收起来，页里只留一句「已经是了」。
            // 查不到时仍然显示——查不到不等于不是，用户可能还需要这条路。
            actionButton.setVisibility(homeState.isYes() ? GONE : VISIBLE);
        }
    }

    private void renderAutostart() {
        if (autostartButton != null) {
            boolean on = autostart != null && autostart.isEnabled();
            autostartButton.setText(on ? R.string.home_guide_autostart_on
                    : R.string.home_guide_autostart_off);
        }
        if (autostartStateText != null) {
            int reason = autostart == null
                    ? StartupAutostartSwitch.REASON_NO_BOOT_PERMISSION
                    : autostart.stateOf(bootSource);
            autostartStateText.setText(StartupAutostartSwitch.describe(reason));
            autostartStateText.setVisibility(
                    StartupAutostartSwitch.needsWarning(reason) ? VISIBLE : GONE);
        }
    }

    private void renderTarget() {
        int target = homeTarget == null ? HomeKeyTarget.DEFAULT_TARGET : homeTarget.target();
        if (targetButton != null) {
            targetButton.setText(HomeKeyTarget.describe(target));
        }
        if (targetStateText == null) {
            return;
        }
        // 如实降级：本应用不是（或判不出是）默认桌面时，按 HOME 跳转只在它自己前台时有效，
        // 这句限制必须落在页面上，不能只写在类注释里。
        if (homeState.isYes()) {
            targetStateText.setText(textOfTarget(target));
            return;
        }
        targetStateText.setText(R.string.home_guide_target_unreachable);
    }

    /** 「当前：xxx」那一句；没有 Context（纯 JVM 单测路径）时返回空串。 */
    private String textOfTarget(int target) {
        return getContext() == null ? "" : getContext().getString(
                R.string.home_guide_target_state_on, HomeKeyTarget.describe(target));
    }

    /** 三态 → 文案资源；未知值按「查不到」处理，不留空白行。 */
    static int labelOf(DefaultHomeState state) {
        if (state == null) {
            return R.string.home_guide_current_unknown;
        }
        if (state.isYes()) {
            return R.string.home_guide_current_yes;
        }
        if (state.isNo()) {
            return R.string.home_guide_current_no;
        }
        return R.string.home_guide_current_unknown;
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /** 日夜档：本页是弹层、没有日夜广播订阅，取进程内当前生效的那一档。 */
    private static int nightMode() {
        return com.lykeke.launcher.ui.PageNightMode.mode();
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
