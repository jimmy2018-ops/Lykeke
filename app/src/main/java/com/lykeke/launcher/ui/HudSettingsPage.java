package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.hud.HudDevice;
import com.lykeke.launcher.hud.HudPrefsStore;
import com.lykeke.launcher.hud.HudSettingsStore;
import com.lykeke.launcher.hud.IHudSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 设置页（UI 表现层，P2-1）。
 *
 * <p>补的是这一段缺口：工具箱里选完 HUD 设备只当场推一张图，选择从来不被记住，
 * 而桌面上的自动连接要求「有地址」才发起 —— 于是 HUD 一次都没自动连过。
 * 本页让用户选一台已配对设备并保存，桌面据此自动连。
 *
 * <p><b>读写只经契约</b>：保存走 {@link IHudSettings#save}，清除走 {@link IHudSettings#clear}，
 * 读走 {@link IHudSettings#load}。本页不 import {@code storage} 包，不碰 SharedPreferences；
 * 底层仍是 {@code commit()} 同步落盘，熄火断电不丢。
 *
 * <p><b>校验唯一口径</b>：地址合法性只调 {@link HudSettingsStore#isValidAddress}，
 * 本页不写第二套判定；{@code save()} 内部还会再校验一次，非法时一个字段都不写。
 *
 * <p><b>无触摸屏</b>：设备列表是一列可聚焦按钮，不用文本输入框、不用滑条；
 * 方向键遍历 + 确认键选择，全部功能可走完。
 *
 * <p><b>状态判定</b>抽在 {@link HudSettingsDraft}（纯 Java，零 android import），
 * 单测直接覆盖通道切换、选设备、开关切换，不测 Android View 本身。
 */
public class HudSettingsPage extends LinearLayout {

    private final IHudSettings settings;
    private final ICapabilityGate gate;
    private final HudSettingsDraft draft;
    private final List<HudDevice> devices;

    private Button channelSpp;
    private Button channelBle;
    private TextView channelHint;
    private LinearLayout deviceRows;
    private TextView devicesEmpty;
    private Button autoButton;
    private TextView statusText;
    /** 可调项（亮度 / 限速校正 / 扩展项）；没有 Context 的纯 JVM 路径下为 null。 */
    private HudTuningSection tuning;
    /** 扫描弹层（#86）；叠在本页之上，没有 Context 时恒为 null。 */
    private HudScanPage scanLayer;
    /**
     *
     * <p>本页是竖直 {@code LinearLayout}，正文 ScrollView 吃着 {@code weight=1}；
     * 直接把扫描层加进来会分到 0 高度（在树里、但一个像素都不占，看起来像没反应）。
     * 所以扫描层先包进一块 {@code FrameLayout}，再用 {@code height=0, weight=1} 铺满本页。
     */
    private View scanLayerHost;
    private int[] hiddenSiblings;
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
            glass = new PageGlassBinder(this, R.id.hud_settings_root)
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
     * 生产构造：能力门取进程单例。
     *
     * @param context  宿主 Context
     * @param settings HUD 配置契约；读写与选路判定全走它
     * @param devices  系统已配对设备，可为空列表
     * @param onClose  关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public HudSettingsPage(Context context, IHudSettings settings, List<HudDevice> devices,
                           View.OnClickListener onClose) {
        this(context, settings, devices, com.lykeke.launcher.domain.CapabilityGate.getInstance(), onClose);
    }

    /** 便于单测注入能力门：BLE 档的置灰与提示由它判定。 */
    public HudSettingsPage(Context context, IHudSettings settings, List<HudDevice> devices,
                           ICapabilityGate gate, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.settings = settings;
        this.gate = gate;
        // 存一份副本：扫描层扫到的新设备要能加进候选列表，直接持有调用方传进来的
        // 只读列表会在 add 时抛 UnsupportedOperationException
        this.devices = devices == null
                ? new ArrayList<HudDevice>() : new ArrayList<HudDevice>(devices);
        this.draft = HudSettingsDraft.from(settings == null ? null : settings.load());
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_hud_settings, this, true);
        }
        collectViews();
        bindTuning(context);
        applyPageStyle();
        bindClose(onClose);
        bindChannels();
        bindAuto();
        bindScan();
        bindSave();
        bindClear();
        renderChannels();
        renderDevices();
        renderAuto();
        renderStatus();
        bindFocusChain();
    }

    /**
     * 把本页刷成全屏页统一版面：页边距 + 三段面板。
     *
     * <p>圆角 / 内边距 / 段间距 / 半透明档全部来自 {@link PagePanelStyle}，
     * 本类一个数字都不写死。没有 Context（纯 JVM 单测）时整段是空操作。
     */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = currentModeIsNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.hud_settings_section_channel), night, true);
        PagePanelStyle.applySection(findViewById(R.id.hud_settings_section_devices), night, false);
        PagePanelStyle.applySection(findViewById(R.id.hud_settings_section_auto), night, false);
        PagePanelStyle.applySection(findViewById(R.id.hud_settings_section_tuning), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.hud_settings_section_channel,
                R.id.hud_settings_section_devices,
                R.id.hud_settings_section_auto,
                R.id.hud_settings_section_tuning);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_hud_settings_close,
                R.id.btn_hud_settings_scan,
                R.id.btn_hud_settings_clear,
                R.id.btn_hud_brightness_down,
                R.id.btn_hud_brightness_up,
                R.id.btn_hud_speed_down,
                R.id.btn_hud_speed_up,
                R.id.btn_hud_extended);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_hud_settings_save), night, true);
        renderChannels();
        renderDevices();
        renderAuto();
    }

    /**
     * 装可调项那一段（亮度 / 限速校正 / 扩展项）。
     *
     * <p><b>为什么走独立段</b>：这三样按一下就落盘，与上面「选设备 + 点保存」的生命周期不同。
     * 段内值域、步进、失败回滚全在 {@link HudTuningSection} 与 {@code hud/HudPrefs}，
     * 本页不重复写任何范围数字。
     *
     * <p>没有 Context（纯 JVM 单测路径）时整段跳过：不加载布局、不建存储口。
     *
     * @param context 宿主上下文；null 时跳过
     */
    private void bindTuning(Context context) {
        if (context == null) {
            return;
        }
        LinearLayout container = (LinearLayout) findViewById(R.id.hud_settings_section_tuning);
        tuning = HudTuningSection.attach(container, HudPrefsStore.create(context), statusText);
    }

    /** 当前可调项（没有 Context 时为 null）：供单测与后续下发核对。 */
    HudTuningSection tuning() {
        return tuning;
    }

    /**
     * 本页该用夜间档还是日间档。
     *
     * <p>本页是弹层、没有日夜广播订阅；取 {@code DayNightController} 已算好的当前档，
     * 单例不存在时按日间档（与 {@code ThemeApplier} 口径一致）。
     */
    private static boolean currentModeIsNight() {
        return PageNightMode.isNight();
    }

    // ---------------- 通道 ----------------

    private void bindChannels() {
        bindChannel(channelSpp, IHudSettings.CHANNEL_SPP);
        bindChannel(channelBle, IHudSettings.CHANNEL_BLE);
    }

    private void bindChannel(View button, final int channel) {
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectChannel(channel);
            }
        });
    }

    /**
     * 切通道。BLE 不可用时只给说明、不改档：不让用户存进一个到点才发现连不上的通道。
     *
     * @param channel {@link IHudSettings#CHANNEL_SPP} / {@link IHudSettings#CHANNEL_BLE}
     */
    void selectChannel(int channel) {
        if (channel == IHudSettings.CHANNEL_BLE && !bleAvailable()) {
            setStatus(R.string.hudset_channel_ble_unavailable);
            return;
        }
        draft.selectChannel(channel);
        renderChannels();
        renderDevices();
        renderStatus();
    }

    /** BLE 能不能用：只看能力门，与 {@code HudController} 选路同口径。 */
    boolean bleAvailable() {
        return gate != null && gate.can(ICapabilityGate.FEATURE_HUD_BLE);
    }

    // ---------------- 设备 ----------------

    private void renderDevices() {
        if (deviceRows == null) {
            return;
        }
        deviceRows.removeAllViews();
        boolean empty = devices.isEmpty();
        if (devicesEmpty != null) {
            devicesEmpty.setVisibility(empty ? VISIBLE : GONE);
        }
        for (HudDevice device : devices) {
            deviceRows.addView(deviceRow(device));
        }
    }

    /** 一台设备一行按钮：可获焦、方向键可达，确认键即选中。 */
    private Button deviceRow(final HudDevice device) {
        Button row = new Button(getContext());
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setPadding(PagePanelStyle.panelPaddingPx(getResources()), 0,
                PagePanelStyle.panelPaddingPx(getResources()), 0);
        row.setFocusable(true);
        row.setText(device.toString());
        FrostedPageChrome.styleGlassButton(row, currentModeIsNight(), draft.isSelected(device.address));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, PagePanelStyle.rowHeightPx(getResources()));
        lp.bottomMargin = PagePanelStyle.rowGapPx(getResources());
        row.setLayoutParams(lp);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectDevice(device.address);
            }
        });
        return row;
    }

    /** 选中一台设备：写进当前通道，另一条通道清空（一台 HUD 只走一条通道）。 */
    void selectDevice(String address) {
        if (!HudSettingsStore.isValidAddress(address)) {
            setStatus(R.string.hudset_status_invalid);
            return;
        }
        draft.selectDevice(address);
        renderDevices();
        renderStatus();
    }

    // ---------------- 自动连接 ----------------

    private void bindAuto() {
        if (autoButton == null) {
            return;
        }
        autoButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                draft.toggleAutoConnect();
                renderAuto();
                renderStatus();
            }
        });
    }

    // ---------------- 扫描（#86） ----------------

    /**
     *
     * <p>原来本页只有「系统已配对设备」一列，空列表时用户得不到任何解释。
     * 点这个按钮在原地展开一层扫描弹层（{@link HudScanPage}），
     * 它自己管四态文案、取消与超时；选中一台就把地址填进本页草稿，
     * 用户仍要点「保存」才落盘 —— 扫描不改变落盘语义。
     *
     * <p><b>不做成新的 Activity</b>：本页本身就是一个铺满屏幕的弹层，
     * 再套一层 Activity 会让返回键行为分叉。扫描层用同一个父容器内 addView 叠上去，
     * 关闭时移除即可。
     */
    private void bindScan() {
        View scanButton = findViewById(R.id.btn_hud_settings_scan);
        if (scanButton == null) {
            return;
        }
        scanButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                openScanLayer();
            }
        });
    }

    /**
     * 原地叠一层扫描弹层；已有层时先移除，不做多层堆叠。
     *
     * 把扫描层直接塞进本页（一个<b>竖直 LinearLayout</b>）。本页的孩子是「标题行 +
     * 权重 1 的 ScrollView + 状态行 + 保存行」，多出来的这个 {@code MATCH_PARENT} 孩子
     * 在竖直方向上被分到<b>零高度</b>——扫描层在视图树里存在、却一个像素都不占，
     * 用户看到的就是「按了」搜索附近的 HUD 设备「什么都没发生」。
     *
     * <p>现在改成 {@link #attachScanLayer}：用 {@code FrameLayout} 包一层铺满本页，
     * 让扫描层真正盖在设置页之上（它自带不透明底，盖住后就是完整一屏）。
     */
    void openScanLayer() {
        if (getContext() == null || scanLayer != null) {
            return;
        }
        final HudScanPage page = new HudScanPage(getContext(),
                new com.lykeke.launcher.hud.HudBleScanner(getContext()),
                new HudScanPage.PickListener() {
                    @Override
                    public void onPick(HudDevice device) {
                        selectDevice(device.address);
                        addScannedDevice(device);
                        closeScanLayer();
                    }
                },
                new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeScanLayer();
                    }
                });
        scanLayer = page;
        attachScanLayer(page);
        page.start();
    }

    /**
     *
     * <p><b>为什么要多包一层 FrameLayout</b>：本类是竖直 {@code LinearLayout}，
     * 直接加一个 {@code MATCH_PARENT} 高的孩子会被<b>其他有 weight 的孩子先分走高度</b>，
     * 自己拿到 0。包一层 {@code FrameLayout(height=0, weight=1)} 则把「本页剩下的高度」
     * 整体交给扫描层，且不影响上面那三段的原有分配。
     */
    private void attachScanLayer(View page) {
        int count = getChildCount();
        hiddenSiblings = new int[count];
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            hiddenSiblings[i] = child.getVisibility();
            child.setVisibility(GONE);
        }
        FrameLayout host = new FrameLayout(getContext());
        host.addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        addView(host, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        scanLayerHost = host;
    }

    /**
     * 关掉扫描层并移除视图（幂等）。
     *
     * 原来在 {@code cancel()} <b>之后</b> 才把 {@code scanLayer} 置 null，回调再进来时
     * 它仍非空 → 又调 {@code cancel()} → 无限递归 → 点「关闭」直接
     * {@code StackOverflowError}（实测 emulator-5556 logcat 可复现）。
     * 现在先把引用摘掉再 cancel：回调再进来时看到 null 直接 return。
     */
    void closeScanLayer() {
        final HudScanPage page = scanLayer;
        if (page == null) {
            return;
        }
        scanLayer = null;
        page.cancel();
        if (scanLayerHost != null) {
            removeView(scanLayerHost);
            scanLayerHost = null;
        } else {
            removeView(page);
        }
        if (hiddenSiblings != null) {
            int limit = Math.min(hiddenSiblings.length, getChildCount());
            for (int i = 0; i < limit; i++) {
                getChildAt(i).setVisibility(hiddenSiblings[i]);
            }
            hiddenSiblings = null;
        }
    }

    /** 扫到但系统里还没配对的设备也要能选中，所以补进本页的候选列表。 */
    private void addScannedDevice(HudDevice device) {
        for (HudDevice known : devices) {
            if (known.address.equalsIgnoreCase(device.address)) {
                return;
            }
        }
        devices.add(device);
        renderDevices();
    }

    /** 当前扫描层；没有时为 null（单测读状态用）。 */
    HudScanPage scanLayer() {
        return scanLayer;
    }

    // ---------------- 保存 / 清除 ----------------

    private void bindSave() {
        View save = findViewById(R.id.btn_hud_settings_save);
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
        View clear = findViewById(R.id.btn_hud_settings_clear);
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

    /**
     * 保存：先按唯一口径校验，再交契约落盘，最后回读核对。
     *
     * <p>回读能发现两类失败：写盘没成功、地址被别的入口改掉。两种都不假装成功。
     */
    void save() {
        if (settings == null) {
            return;
        }
        IHudSettings.HudConfig config = draft.toConfig();
        if (!draft.hasDevice()) {
            setStatus(R.string.hudset_status_no_device);
            return;
        }
        if (!HudSettingsStore.isValidAddress(draft.currentAddress())) {
            setStatus(R.string.hudset_status_invalid);
            return;
        }
        if (!settings.save(config) || !storedAsDraft()) {
            setStatus(R.string.hudset_status_failed);
            return;
        }
        setStatusText(getContext() == null ? null
                : getContext().getString(R.string.hudset_status_saved,
                HudSettingsStore.channelOf(config, gate) == IHudSettings.CHANNEL_BLE
                        ? getString(R.string.hudset_channel_ble) : getString(R.string.hudset_channel_spp)));
    }

    /** 清除：等于「不用 HUD」，地址与开关一起清掉。 */
    void clear() {
        if (settings == null) {
            return;
        }
        settings.clear();
        draft.reset();
        renderChannels();
        renderDevices();
        renderAuto();
        setStatus(R.string.hudset_status_cleared);
    }

    /** 回读落盘结果：两条通道地址与自动连开关都跟草稿一致才算保存成功。 */
    private boolean storedAsDraft() {
        IHudSettings.HudConfig stored = settings.load();
        return HudSettingsStore.normalizeAddress(draft.sppAddress())
                .equals(HudSettingsStore.normalizeAddress(stored.sppAddress))
                && HudSettingsStore.normalizeAddress(draft.bleAddress())
                .equals(HudSettingsStore.normalizeAddress(stored.bleAddress))
                && stored.autoConnect == draft.autoConnect();
    }

    // ---------------- 渲染 ----------------

    private void collectViews() {
        channelSpp = (Button) findViewById(R.id.btn_hud_settings_channel_spp);
        channelBle = (Button) findViewById(R.id.btn_hud_settings_channel_ble);
        channelHint = (TextView) findViewById(R.id.tv_hud_settings_channel_hint);
        deviceRows = (LinearLayout) findViewById(R.id.ll_hud_settings_devices);
        devicesEmpty = (TextView) findViewById(R.id.tv_hud_settings_devices_empty);
        autoButton = (Button) findViewById(R.id.btn_hud_settings_auto);
        statusText = (TextView) findViewById(R.id.tv_hud_settings_status);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_hud_settings_close);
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
     * 接方向键链条：返回按钮 → 通道 → 设备每一行 → 自动连 → 清除 → 保存。
     *
     * <p><b>为什么必须接</b>：本页上下两半被一个 {@code focusable=false} 的 ScrollView 隔开，
     * 直接落到「低功耗 BLE」，{@code channel_spp} 与 {@code 清除} 一步都走不到，
     * 到「保存」之后连按 10 次 DOWN 全卡在原处。
     *
     * <p>传整页根（{@code this}）：链路要跨过 ScrollView 之外的通道按钮与底部按钮，
     * 只传滚动区内容会把页面切成两段。设备行是动态生成的、没有 id，由 {@code link} 补。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_hud_settings_close),
                findViewById(R.id.btn_hud_settings_save));
    }

    /** 通道选中态：选中用主题色底；BLE 不可用时整块置灰但仍可点（点了给说明）。 */
    private void renderChannels() {
        paintChannel(channelSpp, draft.channel() == IHudSettings.CHANNEL_SPP);
        paintChannel(channelBle, draft.channel() == IHudSettings.CHANNEL_BLE);
        if (channelBle != null) {
            channelBle.setAlpha(bleAvailable() ? 1f : 0.45f);
        }
        if (channelHint != null) {
            channelHint.setText(hintOf());
        }
    }

    private int hintOf() {
        if (draft.channel() == IHudSettings.CHANNEL_BLE) {
            return R.string.hudset_channel_hint_ble;
        }
        return bleAvailable() ? R.string.hudset_channel_hint_spp
                : R.string.hudset_channel_ble_unavailable;
    }

    private void paintChannel(Button button, boolean selected) {
        if (button == null || getContext() == null) {
            return;
        }
        FrostedPageChrome.styleGlassButton(button, currentModeIsNight(), selected);
    }

    private void renderAuto() {
        if (autoButton != null) {
            autoButton.setText(draft.autoConnect() ? R.string.hudset_auto_on : R.string.hudset_auto_off);
            FrostedPageChrome.styleGlassButton(autoButton, currentModeIsNight(), draft.autoConnect());
        }
    }

    /** 状态行：当前通道会怎么走 + 是否已选设备，让用户看得出保存后会发生什么。 */
    private void renderStatus() {
        int channel = HudSettingsStore.channelOf(draft.toConfig(), gate);
        if (!draft.hasDevice()) {
            setStatus(R.string.hudset_status_ready);
            return;
        }
        setStatusText(getContext() == null ? null : getContext().getString(
                R.string.hudset_effective,
                getString(channel == IHudSettings.CHANNEL_BLE
                        ? R.string.hudset_channel_ble
                        : channel == IHudSettings.CHANNEL_SPP
                        ? R.string.hudset_channel_spp : R.string.hudset_channel_none)));
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    private void setStatusText(String text) {
        if (statusText != null && text != null) {
            statusText.setText(text);
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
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
