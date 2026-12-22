package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.camera360.ICamera360Settings;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;

/**
 *
 * <p>补的是这一段缺口：环影原来只有「挂 R 档自动开」一个开关，D 档 / N·P 档 / 雷达
 * 三路触发与延时都写死，用户没法按自己的车改。本页把五项全做成可配。
 *
 * <p><b>读写只经契约</b>：读 {@link ICamera360Settings#load}、写 {@link ICamera360Settings#save}、
 * 清 {@link ICamera360Settings#clear}。本页<b>不 import {@code storage/}、不 import {@code desktop/}</b>，
 * 底层仍是 {@code commit()} 同步落盘，熄火断电不丢。
 *
 * <p><b>草稿与判定在 {@link Camera360SettingsDraft}</b>（纯 Java）：页面只绑事件、刷界面。
 *
 * <p><b>无触摸屏</b>：四个开关都是可聚焦按钮（不用 Switch，避免焦点跳格），延时用 Spinner
 * 走既有 {@code DefaultModeHelper} 同款 <code>android.R.layout.simple_spinner_item</code> 范式
 * （零新增 drawable）。方向键遍历 + 确认键执行，全部功能可走完。
 */
public class Camera360SettingsPage extends LinearLayout {

    /** 开关下标：与 {@link Camera360SettingsDraft#toggle(int)} 的入参一一对应。 */
    private static final int SWITCH_R = 0;
    private static final int SWITCH_D = 1;
    private static final int SWITCH_NP = 2;
    private static final int SWITCH_RADAR = 3;
    private static final int SWITCH_TURN = 4;

    /** 延时档位文案资源，顺序与 {@code ICamera360Settings.TriggerDelay.VALUES_MS} 一致。 */
    private static final int[] DELAY_LABELS = {
            R.string.camera360_settings_delay_none,
            R.string.camera360_settings_delay_300,
            R.string.camera360_settings_delay_800,
            R.string.camera360_settings_delay_1500,
    };

    private final ICamera360Settings settings;
    private final Camera360SettingsDraft draft;
    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;
    /**
     *
     * <p>不可用时按钮置灰且不可获焦——方向键不会停在死按钮上（与
     * {@code SettingsDirectPage} 的置灰口径一致），但<b>控件与已存的值都保留</b>：
     * 将来接上信号源，同一个页面自动变回可配，不用改界面。
     */
    private final boolean turnSignalAvailable;
    /** 不可用原因（一句人话），可用时为空串。 */
    private final String turnSignalReason;

    /** 程序化设置 Spinner 选中项时置 true，避免回灌时又被当成用户操作。 */
    private boolean suppressSpinner;

    private Button buttonR;
    private Button buttonD;
    private Button buttonNp;
    private Button buttonRadar;
    private Button buttonTurn;
    private TextView turnHint;
    private Spinner delaySpinner;
    private TextView statusText;

    /**
     * @param context  宿主 Context
     * @param settings 触发配置契约；读写全走它
     * @param onClose  关闭回调；为 null 时页内「返回」隐藏，由弹层兜底
     */
    public Camera360SettingsPage(Context context, ICamera360Settings settings,
                                 View.OnClickListener onClose) {
        this(context, settings, true, "", onClose);
    }

    /**
     *
     * <p>可用性由调用方从 {@code camera360/Camera360Controller#turnSignalAvailable()} 取，
     * 页面<b>不认识任何信号源实现</b>，只认这两个入参——分档判定因此仍是单点
     * （控制器），页面不重复判一遍。
     *
     * @param turnAvailable 本机能不能读转向灯；false 时该项置灰并显示 {@code turnReason}
     * @param turnReason    不可用原因（人话）；可用时传空串即可
     * @param onClose       关闭回调
     */
    public Camera360SettingsPage(Context context, ICamera360Settings settings,
                                 boolean turnAvailable, String turnReason,
                                 View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.settings = settings;
        this.turnSignalAvailable = turnAvailable;
        this.turnSignalReason = turnReason == null ? "" : turnReason;
        this.draft = Camera360SettingsDraft.from(settings == null ? null : settings.load());
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_camera360_settings, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindSwitches();
        bindDelay();
        bindSave();
        bindClear();
        renderAll();
        bindFocusChain();
    }

    // ---------------- 版面 ----------------

    /**
     * 全屏页统一版面：页边距 + 三段面板，数值全来自 {@link PagePanelStyle}。
     *
     * 改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = currentModeIsNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.camera360_settings_section_open), night, true);
        PagePanelStyle.applySection(findViewById(R.id.camera360_settings_section_close), night, false);
        PagePanelStyle.applySection(findViewById(R.id.camera360_settings_section_delay), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.camera360_settings_section_open,
                R.id.camera360_settings_section_close,
                R.id.camera360_settings_section_delay);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_camera360_settings_close,
                R.id.btn_camera360_settings_clear);
        FrostedPageChrome.styleGlassButton(
                findViewById(R.id.btn_camera360_settings_save), night, true);
        FrostedPageChrome.styleGlassButton(delaySpinner, night, false);
        if (delaySpinner != null && delaySpinner.getAdapter() instanceof ThemedSpinner.Adapter) {
            ((ThemedSpinner.Adapter) delaySpinner.getAdapter()).applyMode(night ? 1 : 0);
        }
        paintSwitch(buttonR, draft.autoTriggerEnabled());
        paintSwitch(buttonD, draft.openOnD());
        paintSwitch(buttonNp, draft.closeOnNp());
        paintSwitch(buttonRadar, draft.openOnRadar());
        renderTurnSwitch();
    }

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.camera360_settings_root)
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

    /** 本页是弹层、没有日夜广播订阅：取控制器已算好的当前档，单例不存在时按日间档。 */
    private static boolean currentModeIsNight() {
        return PageNightMode.isNight();
    }

    private void collectViews() {
        buttonR = findViewById(R.id.btn_camera360_open_r);
        buttonD = findViewById(R.id.btn_camera360_open_d);
        buttonNp = findViewById(R.id.btn_camera360_close_np);
        buttonRadar = findViewById(R.id.btn_camera360_open_radar);
        buttonTurn = findViewById(R.id.btn_camera360_open_turn);
        turnHint = findViewById(R.id.tv_camera360_turn_hint);
        delaySpinner = findViewById(R.id.sp_camera360_delay);
        statusText = findViewById(R.id.tv_camera360_settings_status);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_camera360_settings_close);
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
     * 接方向键链条：返回按钮 → 四个开关 → 延时 Spinner → 清除 → 保存。
     *
     * <p><b>为什么必须接</b>：中间是 {@code focusable=false} 的 ScrollView，
     * 从顶部往下也会跳过 Spinner 之外的整片区域。
     *
     * <p>传整页根（{@code this}）：链要跨过 ScrollView 之外的清除 / 保存两个按钮。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_camera360_settings_close),
                findViewById(R.id.btn_camera360_settings_save));
    }

    // ---------------- 开关 ----------------

    private void bindSwitches() {
        bindSwitch(buttonR, SWITCH_R);
        bindSwitch(buttonD, SWITCH_D);
        bindSwitch(buttonNp, SWITCH_NP);
        bindSwitch(buttonRadar, SWITCH_RADAR);
        bindSwitch(buttonTurn, SWITCH_TURN);
    }

    private void bindSwitch(View button, final int which) {
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                draft.toggle(which);
                renderAll();
            }
        });
    }

    // ---------------- 延时 ----------------

    /** Spinner 选项来自既有字符串；选中变化写进草稿，再刷状态行。 */
    private void bindDelay() {
        if (delaySpinner == null || getContext() == null) {
            return;
        }
        // 字色/底只有一份定义，不再「装完 adapter 再补刷一次」。
        final ThemedSpinner.Adapter adapter = ThemedSpinner.adapter(getContext(),
                ThemedSpinner.ofLabels(delayLabels()), PageNightMode.mode());
        delaySpinner.setAdapter(adapter);
        delaySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // 换档后再进页时把行视图刷成当档色（行本身已由 adapter 按档建）
                adapter.applyMode(PageNightMode.mode());
                if (suppressSpinner) {
                    return;
                }
                draft.selectDelayIndex(position);
                renderStatus();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private String[] delayLabels() {
        String[] labels = new String[DELAY_LABELS.length];
        for (int i = 0; i < DELAY_LABELS.length; i++) {
            labels[i] = getContext().getString(DELAY_LABELS[i]);
        }
        return labels;
    }

    // ---------------- 保存 / 恢复默认 ----------------

    private void bindSave() {
        View save = findViewById(R.id.btn_camera360_settings_save);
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

    private void bindClear() {
        View clear = findViewById(R.id.btn_camera360_settings_clear);
        if (clear == null) {
            return;
        }
        clear.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                clear();
            }
        });
    }

    /** 保存：交契约落盘，再回读核对——不假装成功。 */
    void save() {
        if (settings == null) {
            return;
        }
        if (!settings.save(draft.toConfig()) || !draft.matches(settings.load())) {
            setStatus(R.string.camera360_settings_status_failed);
            return;
        }
        String delay = getContext() == null ? "" : getContext().getString(
                DELAY_LABELS[draft.delayIndex()]);
        if (statusText != null && getContext() != null) {
            statusText.setText(getContext().getString(
                    R.string.camera360_settings_status_saved, delay));
        }
    }

    /** 恢复默认：清空这 5 个键，草稿回到出厂态。 */
    void clear() {
        if (settings == null) {
            return;
        }
        settings.clear();
        draft.reset();
        renderAll();
        setStatus(R.string.camera360_settings_status_cleared);
    }

    // ---------------- 渲染 ----------------

    private void renderAll() {
        paintSwitch(buttonR, draft.autoTriggerEnabled());
        paintSwitch(buttonD, draft.openOnD());
        paintSwitch(buttonNp, draft.closeOnNp());
        paintSwitch(buttonRadar, draft.openOnRadar());
        renderTurnSwitch();
        syncSpinner();
        renderStatus();
    }

    /**
     *
     * <p><b>置灰时仍然显示开关的真实状态</b>：用户之前存过的「开」不会因为本机没信号
     * 就变成「关」——那会让用户以为自己的选择丢了。灰掉的只是「能不能按」。
     */
    private void renderTurnSwitch() {
        if (buttonTurn != null) {
            paintSwitch(buttonTurn, draft.openOnTurnSignal());
            buttonTurn.setEnabled(turnSignalAvailable);
            buttonTurn.setFocusable(turnSignalAvailable);
            buttonTurn.setAlpha(turnSignalAvailable ? 1f : 0.5f);
        }
        if (turnHint == null || getContext() == null) {
            return;
        }
        if (turnSignalAvailable) {
            turnHint.setVisibility(GONE);
            return;
        }
        turnHint.setText(getContext().getString(
                R.string.camera360_settings_open_turn_unavailable, turnSignalReason));
        turnHint.setVisibility(VISIBLE);
    }

    /** 开关两态：开＝磨砂选中态 + 粗体，关＝磨砂常规态。 */
    private void paintSwitch(Button button, boolean on) {
        if (button == null || getContext() == null) {
            return;
        }
        FrostedPageChrome.styleGlassButton(button, currentModeIsNight(), on);
        // 名称在前、状态在后：四条标签各不相同，用户扫一眼就知道哪条是开的
        button.setText(switchLabel(button) + " · "
                + getContext().getString(on ? R.string.camera360_settings_on
                : R.string.camera360_settings_off));
    }

    /** 该开关对应的配置项名称（按钮文案的第二段）。 */
    private String switchLabel(Button button) {
        int res = button == buttonR ? R.string.camera360_settings_auto_r
                : button == buttonD ? R.string.camera360_settings_open_d
                : button == buttonNp ? R.string.camera360_settings_close_np
                : button == buttonRadar ? R.string.camera360_settings_open_radar
                : R.string.camera360_settings_open_turn;
        return getContext() == null ? "" : getContext().getString(res);
    }

    /** 把草稿的延时档写回 Spinner（静默，不回灌成用户操作）。 */
    private void syncSpinner() {
        if (delaySpinner == null) {
            return;
        }
        suppressSpinner = true;
        delaySpinner.setSelection(ICamera360Settings.TriggerDelay.clampIndex(draft.delayIndex()));
        suppressSpinner = false;
    }

    /** 状态行：当前会怎么触发，让用户看得出保存后会发生什么。 */
    private void renderStatus() {
        if (statusText == null || getContext() == null) {
            return;
        }
        int opens = 0;
        if (draft.autoTriggerEnabled()) {
            opens++;
        }
        if (draft.openOnD()) {
            opens++;
        }
        if (draft.openOnRadar()) {
            opens++;
        }
        // 转向灯只有本机真能读到时才算「一路有效触发」；读不到时开关虽存着，但不会发生，
        // 不该让状态行把用户数成三路——那又是一句「说支持其实不支持」。
        if (turnSignalAvailable && draft.openOnTurnSignal()) {
            opens++;
        }
        statusText.setText(getContext().getString(R.string.camera360_settings_status_summary,
                opens, getContext().getString(DELAY_LABELS[draft.delayIndex()])));
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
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
