package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.desktop.TireGaugeGrid;
import com.lykeke.launcher.desktop.TireGaugeView;
import com.lykeke.launcher.tire.TireSettings;

/**
 *
 * <p><b>补的是这一段缺口</b>：{@link TireSettings#setObdAddress} 与
 * {@link TireSettings#setThresholds} 早就写好、落盘也走 {@code commit()} 同步写，
 * 但全仓<b>零 UI 调用方</b>——用户接第三方胎压模块时填不进 OBD 盒子地址、
 * 也调不了报警阈值，等于胎压功能只能在出厂默认下用。
 *
 * <p><b>读写只经 {@link TireSettings}</b>（domain 层公开 API）：本页不 import
 * {@code storage/}、不碰 {@code SharedPreferences}，也不改写那两个方法。
 *
 * <p><b>校验与换算在 {@link TireSettingsDraft}</b>（纯 Java，零 android import）：
 * 本页只把输入框里的字交给它、按它的结论提示，不写第二套「四个数怎么算合法」的规则。
 * 合法性唯一由 {@link TireSettings.Thresholds#isValid()} 判定。
 *
 * <p><b>保存后生不生效，本页如实说</b>：
 * <ul>
 *   <li><b>地址</b>：{@code domain/VehicleSignalSources#tire} 在<b>建信号源那一刻</b>
 *       读一次地址（{@code VehicleSignalSources.java:79}），运行中的链路不会自己换地址。
 *       因此保存后经 {@link ApplySink#onAddressSaved()} 问一句「现在有没有在跑的链路」：
 *       在跑就按现有接口（{@code TireHost#restartForNewAddress} → {@code startReading}）
 *       用新地址重连；没在跑就什么都不做，状态行写「下次连接盒子时生效」。</li>
 *   <li><b>阈值</b>：分档由 {@code tire/TireModel} 持有，改盘不会自动改内存里那份。
 *       保存成功后经 {@link ApplySink#onThresholdsSaved()} 把新线推给正在用的模型，
 *       胎压卡当场按新线重算，不必等重启。</li>
 * </ul>
 * 两个 sink 都由组合根（{@code PageEntries}）注入：本页不认识 {@code desktop} 包，
 * 也不 new 任何信号源。
 *
 * <p><b>无触摸屏</b>：五个输入框在 {@link FocusChain} 链上逐项可达（确认键进输入框），
 * 三个按钮同样是链上的一站；方向键走完全程，不依赖触摸。
 */
public class TireSettingsPage extends LinearLayout {

    /**
     * 保存之后的「让它生效」出口（由组合根注入）。
     *
     * <p>为什么是回调而不是直接调宿主：本页在 {@code ui} 包，信号源的起停归
     * {@code desktop/TireHost}（与 {@code TireCardView#setOnUnitSwitch} 同一处置）——
     * 页面只报「用户存完了」，怎么重启是编排层的事。
     */
    public interface ApplySink {

        /**
         * 地址已落盘。
         *
         * @return true 表示有一条正在跑的链路已按新地址重连；false 表示等下次连接
         */
        boolean onAddressSaved();

        /** 阈值已落盘：把新线推给正在用的模型，让分档当场重算。 */
        void onThresholdsSaved();
    }

    /** 四个阈值输入框的固定顺序，与 {@link TireSettingsDraft} 的字段下标一一对应。 */
    private static final int[] FIELD_IDS = {
            R.id.et_tire_settings_danger_low,
            R.id.et_tire_settings_warn_low,
            R.id.et_tire_settings_normal_high,
            R.id.et_tire_settings_warn_high,
    };

    /** 与 {@link #FIELD_IDS} 逐行对应的行标签文案。 */
    private static final int[] FIELD_LABELS = {
            R.string.tire_settings_field_danger_low,
            R.string.tire_settings_field_warn_low,
            R.string.tire_settings_field_normal_high,
            R.string.tire_settings_field_warn_high,
    };

    private final TireSettingsDraft draft;
    private final ApplySink sink;

    private final EditText[] fields = new EditText[FIELD_IDS.length];
    private EditText addressField;
    private TextView unitText;
    private TextView statusText;
    /**
     *
     * <p>这一页是「胎压设置页（四轮圆形仪表）」的真身——
     * 桌面那张卡是缩略版，这一页是完整尺寸（{@code sg_gauge_size}）。
     */
    private TireGaugeGrid gaugeGrid;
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
            glass = new PageGlassBinder(this, R.id.tire_settings_root)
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
     * @param context 宿主 Context
     * @param sink    保存后的生效出口；null 时保存只落盘并提示「下次连接生效」
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public TireSettingsPage(Context context, ApplySink sink, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.sink = sink;
        this.draft = buildDraft(context);
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_tire_settings, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindActions();
        renderAll();
        bindFocusChain();
    }

    /** 用盘上那份配置建草稿；没有 Context（纯 JVM 路径）时退到出厂态。 */
    private static TireSettingsDraft buildDraft(Context context) {
        if (context == null) {
            return new TireSettingsDraft(CardStateMapper.UNIT_BAR, TireSettings.NO_ADDRESS,
                    TireSettings.Thresholds.defaults());
        }
        return new TireSettingsDraft(TireSettings.unit(context), TireSettings.obdAddress(context),
                TireSettings.thresholds(context));
    }

    // ---------------- 版面 ----------------

    /** 全屏页统一版面：页边距 + 三段面板，数值全来自 {@link PagePanelStyle}。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.tire_settings_section_intro), night, true);
        PagePanelStyle.applySection(findViewById(R.id.tire_settings_section_gauges), night, false);
        PagePanelStyle.applySection(findViewById(R.id.tire_settings_section_address), night, false);
        PagePanelStyle.applySection(findViewById(R.id.tire_settings_section_threshold), night,
                false);
        if (gaugeGrid != null) {
            gaugeGrid.setDayNightMode(night ? 1 : 0);
        }
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.tire_settings_section_intro,
                R.id.tire_settings_section_gauges,
                R.id.tire_settings_section_address,
                R.id.tire_settings_section_threshold);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassInputs(this, night,
                R.id.et_tire_settings_address,
                R.id.et_tire_settings_danger_low,
                R.id.et_tire_settings_warn_low,
                R.id.et_tire_settings_normal_high,
                R.id.et_tire_settings_warn_high);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_tire_settings_close,
                R.id.btn_tire_settings_save_address,
                R.id.btn_tire_settings_reset);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_tire_settings_save), night, true);
        if (gaugeGrid != null) {
            gaugeGrid.setDayNightMode(night ? 1 : 0);
        }
    }

    private void collectViews() {
        addressField = findViewById(R.id.et_tire_settings_address);
        for (int i = 0; i < FIELD_IDS.length; i++) {
            fields[i] = findViewById(FIELD_IDS[i]);
        }
        unitText = findViewById(R.id.tv_tire_settings_unit);
        statusText = findViewById(R.id.tv_tire_settings_status);
        gaugeGrid = findViewById(R.id.ll_tire_settings_gauges);
    }

    /**
     *
     * <p><b>这一页是 §8.8 的真身</b>：四只 88dp 正圆仪表 2×2 排开。
     * 桌面那张卡是缩略版（那一格高度有限，仪表会自动收小），
     * 这一页空间够，按规格给足 {@code sg_gauge_size}。
     *
     * <p><b>数据从哪来</b>：读数由 {@code tire/TireModel} 持有。
     * 本页<b>不 new 模型</b>，只由调用方把当前快照递进来——
     * 页面与桌面那张卡看的是同一份真值，
     * 不会出现「设置页显示 2.4、桌面显示 --」。
     *
     * @param pressures 四轮压力（bar）；null 视为全部离线
     * @param levels    四轮分级快照；null 时按卡片族默认阈值现场分级
     */
    public void setTireReadings(float[] pressures, int[] levels) {
        if (gaugeGrid == null) {
            return;
        }
        int[] statuses = levels != null && levels.length == CardStateMapper.TIRE_WHEEL_COUNT
                ? levels : CardStateMapper.classifyTires(pressures);
        for (int i = 0; i < CardStateMapper.TIRE_WHEEL_COUNT; i++) {
            TireGaugeView gauge = gaugeGrid.gauge(i);
            if (gauge == null) {
                continue;
            }
            float pressure = pressures != null && i < pressures.length ? pressures[i] : Float.NaN;
            int status = statuses != null && i < statuses.length
                    ? statuses[i] : CardStateMapper.TIRE_OFFLINE;
            gauge.setGaugeData(pressure, status, unit());
        }
    }

    /** 当前显示单位（bar / psi / kPa）。 */
    private int unit() {
        return draft == null ? CardStateMapper.UNIT_BAR : draft.unit();
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_tire_settings_close);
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
     * 接方向键链条：返回 → 地址 → 保存地址 → 四个阈值 → 恢复默认 → 保存阈值。
     *
     * <p>中间是 {@code focusable=false} 的 ScrollView，几何焦点搜索会先命中它：
     * 不接链时从顶部按 DOWN 要么丢焦点、要么跳过整片输入区直接落到最下面的按钮
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_tire_settings_close),
                findViewById(R.id.btn_tire_settings_save));
    }

    // ---------------- 动作 ----------------

    private void bindActions() {
        bindClick(R.id.btn_tire_settings_save_address, new OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAddress();
            }
        });
        bindClick(R.id.btn_tire_settings_save, new OnClickListener() {
            @Override
            public void onClick(View v) {
                saveThresholds();
            }
        });
        bindClick(R.id.btn_tire_settings_reset, new OnClickListener() {
            @Override
            public void onClick(View v) {
                resetThresholds();
            }
        });
    }

    private void bindClick(int id, OnClickListener listener) {
        View view = findViewById(id);
        if (view != null) {
            view.setOnClickListener(listener);
        }
    }

    /**
     * 保存 OBD 地址：落盘 → 回读核对 → 问一句要不要重连。
     *
     * <p>{@link TireSettings#setObdAddress} 的返回值是 {@code void}，所以「存没存上」
     * 只能靠回读：写盘失败时盘上还是旧值，回读一对就露馅，<b>不假装成功</b>。
     */
    void saveAddress() {
        if (getContext() == null || addressField == null) {
            return;
        }
        draft.setAddress(addressField.getText().toString());
        TireSettings.setObdAddress(getContext(), draft.address());
        if (!TireSettings.obdAddress(getContext()).equals(draft.address().trim())) {
            setStatusText(text(R.string.tire_settings_address_saved_failed));
            return;
        }
        boolean reconnected = sink != null && sink.onAddressSaved();
        setStatusText(text(reconnected
                ? R.string.tire_settings_address_effect_now
                : R.string.tire_settings_address_saved));
    }

    /**
     * 保存阈值：四个输入框 → 校验 → 落盘 → 回读核对 → 推给正在用的模型。
     *
     * <p><b>非法就不存</b>：{@link TireSettingsDraft#validate()} 说不行时一个字节都不写盘，
     * 状态行指出是哪一条不对（而不是笼统一句「保存失败」）。
     */
    void saveThresholds() {
        if (getContext() == null) {
            return;
        }
        readFields();
        TireSettingsDraft.Check check = draft.validate();
        if (!check.ok()) {
            setStatusText(errorText(check));
            return;
        }
        if (!TireSettings.setThresholds(getContext(), check.thresholds)
                || !sameAsStored(check.thresholds)) {
            setStatusText(text(R.string.tire_settings_threshold_saved_failed));
            return;
        }
        if (sink != null) {
            sink.onThresholdsSaved();
        }
        setStatusText(text(R.string.tire_settings_threshold_saved));
    }

    /**
     * 恢复出厂四条线：只改草稿并回填输入框，<b>不落盘</b>。
     *
     * <p>用户可能只是想看看出厂值、还没决定要不要用；真正写入仍要按「保存阈值」。
     */
    void resetThresholds() {
        draft.restoreDefaults();
        renderThresholdFields();
        setStatusText(text(R.string.tire_settings_threshold_reset_done));
    }

    // ---------------- 渲染 ----------------

    /** 把草稿（= 已落盘配置）灌进整页。 */
    private void renderAll() {
        if (addressField != null) {
            addressField.setText(draft.address());
        }
        renderThresholdFields();
        if (unitText != null) {
            unitText.setText(text(R.string.tire_settings_unit_suffix, draft.unitLabel()));
        }
    }

    private void renderThresholdFields() {
        for (int i = 0; i < fields.length; i++) {
            if (fields[i] != null) {
                fields[i].setText(draft.fieldText(i));
            }
        }
    }

    /** 把输入框里现在的字读回草稿（保存之前读一次，不做双向绑定）。 */
    private void readFields() {
        for (int i = 0; i < fields.length; i++) {
            if (fields[i] != null) {
                draft.setFieldText(i, fields[i].getText().toString());
            }
        }
    }

    /**
     * 盘上这份阈值与我刚写的这份是不是同一个（逐字段比 float）。
     *
     * <p>{@code setThresholds} 返回 true 只代表 {@code commit()} 成功；
     * 回读再比一次，才能排除「写进去了但读出来是另一份」（例如被别的入口覆盖）。
     */
    private boolean sameAsStored(TireSettings.Thresholds written) {
        TireSettings.Thresholds stored = TireSettings.thresholds(getContext());
        return stored.dangerLowBar == written.dangerLowBar
                && stored.warnLowBar == written.warnLowBar
                && stored.normalHighBar == written.normalHighBar
                && stored.warnHighBar == written.warnHighBar;
    }

    // ---------------- 文案 ----------------

    /**
     * 校验失败时该说的那一句：只按 {@link TireSettingsDraft} 给的档位挑文案，
     * 判断本身一处不重复。
     */
    private String errorText(TireSettingsDraft.Check check) {
        switch (check.code) {
            case TireSettingsDraft.ERROR_NOT_NUMBER:
                return text(R.string.tire_settings_error_not_number, labelOf(check.field));
            case TireSettingsDraft.ERROR_NOT_POSITIVE:
                return text(R.string.tire_settings_error_not_positive, labelOf(check.field));
            case TireSettingsDraft.ERROR_ORDER:
                return text(R.string.tire_settings_error_order,
                        labelOf(check.field), labelOf(check.otherField));
            default:
                return text(R.string.tire_settings_error_invalid);
        }
    }

    /** 字段下标 → 行标签（越界给空串，不抛、不编造）。 */
    private String labelOf(int index) {
        return index >= 0 && index < FIELD_LABELS.length ? text(FIELD_LABELS[index]) : "";
    }

    private String text(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }

    private String text(int resId, Object... args) {
        return getContext() == null ? "" : getContext().getString(resId, args);
    }

    private void setStatusText(String value) {
        if (statusText != null) {
            statusText.setText(value);
        }
    }

    /** 当前草稿（供单测核对「打开页面时填进去的就是盘上那份」）。 */
    TireSettingsDraft draft() {
        return draft;
    }

    /** 三个动作按钮的 id（供单测核对「版面上真的有三个动作」）。 */
    static int[] actionIds() {
        return new int[]{
                R.id.btn_tire_settings_save_address,
                R.id.btn_tire_settings_save,
                R.id.btn_tire_settings_reset,
        };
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
