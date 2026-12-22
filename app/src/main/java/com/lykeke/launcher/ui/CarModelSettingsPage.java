package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.CarModelSettings;
import com.lykeke.launcher.domain.CarModelTier;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;

/**
 *
 * <p><b>补的是这一段缺口</b>：工程早有一套四车机分档（CS11 / E03 / 820A / E01，见
 * {@code domain/CapabilityGate}），判定依据是 {@code IPlatformProbe} 的实测结果，
 * 但<b>用户没有任何入口</b>能纠正它——探针在没见过的新车机上必然全 false，
 * 车主只看到一片置灰，也说不清是接口没有还是档位不对。本页把那份分档变成一份可选项。
 *
 * <p><b>读写的唯一通道是 {@link CarModelSettings}</b>：本页只认注入进来的那一份，
 * <b>不 import {@code storage/}、不碰 {@code SharedPreferences}</b>，落盘仍由数据层
 * {@code commit()} 同步写，熄火断电不丢。
 *
 * <p><b>只收窄、不授予</b>：本页选完档之后，能力门的平台能力判定跟着走
 * （{@code domain/CarModelGate}），但永远只能把探针说能用的能力再收窄，
 * 不能凭空点亮一个没探到的厂商接口。所以选错档到这里也不会出安全问题。
 *
 * <p><b>方向键可达</b>：五个档位是五个可聚焦按钮（不用 {@code RadioGroup}——
 * 它内部的 {@code RadioButton} 会把一行焦点拆成两站），加上返回 / 恢复 / 保存，
 * 全部在 {@link FocusChain} 的链上，无触摸屏也能选完。
 */
public class CarModelSettingsPage extends LinearLayout {

    /** 档位按钮顺序，与 {@link #buttons} 一一对应。 */
    private static final CarModelTier[] TIERS = {
            CarModelTier.AUTO,
            CarModelTier.CS11,
            CarModelTier.E03,
            CarModelTier.A820A,
            CarModelTier.E01,
    };

    /** 与 {@link #TIERS} 逐行对应的按钮文案。 */
    private static final int[] TIER_LABELS = {
            R.string.car_model_settings_auto,
            R.string.car_model_settings_cs11,
            R.string.car_model_settings_e03,
            R.string.car_model_settings_820a,
            R.string.car_model_settings_e01,
    };

    /** 落盘口（domain 公开 API，构造注入）。null 时保存只报失败，不崩。 */
    private final CarModelSettings settings;
    /** 本机探针结果（只读，用来给用户对照）：可为 null。 */
    private final IPlatformProbe probe;
    /** 已落盘的档位；改了还没保存时与 {@link #draft} 不同。 */
    private CarModelTier saved;
    /** 界面上此刻选中的档位（草稿）。 */
    private CarModelTier draft;

    private final Button[] buttons = new Button[TIERS.length];
    private TextView statusText;
    private TextView detectText;
    private TextView impactText;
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
            glass = new PageGlassBinder(this, R.id.car_model_settings_root)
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
     * @param settings 落盘口；null 时保存只报失败，不崩
     * @param probe    本机探针结果，仅用于「检测结果」段；可为 null
     * @param onClose  关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public CarModelSettingsPage(Context context, CarModelSettings settings,
                               IPlatformProbe probe, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.settings = settings;
        this.probe = probe;
        this.saved = settings == null ? CarModelTier.AUTO : settings.load();
        this.draft = saved;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_car_model_settings, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindTiers();
        bindActions();
        renderAll();
        bindFocusChain();
    }

    // ---------------- 版面 ----------------

    /** 全屏页统一版面：页边距 + 两段面板，数值全来自 {@link PagePanelStyle}。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.car_model_settings_section_choose), night, true);
        PagePanelStyle.applySection(findViewById(R.id.car_model_settings_section_detect), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.car_model_settings_section_choose,
                R.id.car_model_settings_section_detect);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_car_model_settings_close,
                R.id.btn_car_model_settings_reset);
        FrostedPageChrome.styleGlassButton(
                findViewById(R.id.btn_car_model_settings_save), night, true);
        renderTiers();
    }

    private void collectViews() {
        buttons[0] = findViewById(R.id.btn_car_model_auto);
        buttons[1] = findViewById(R.id.btn_car_model_cs11);
        buttons[2] = findViewById(R.id.btn_car_model_e03);
        buttons[3] = findViewById(R.id.btn_car_model_820a);
        buttons[4] = findViewById(R.id.btn_car_model_e01);
        statusText = findViewById(R.id.tv_car_model_settings_status);
        detectText = findViewById(R.id.tv_car_model_settings_detect);
        impactText = findViewById(R.id.tv_car_model_settings_impact);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_car_model_settings_close);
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
     * 接方向键链条：返回 → 五个档位 → 恢复默认 → 保存。
     *
     * <p>中间是 {@code focusable=false} 的 ScrollView，几何焦点搜索会先命中它，
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_car_model_settings_close),
                findViewById(R.id.btn_car_model_settings_save));
    }

    // ---------------- 选档 ----------------

    private void bindTiers() {
        for (int i = 0; i < buttons.length; i++) {
            bindTier(buttons[i], TIERS[i]);
        }
    }

    private void bindTier(View button, final CarModelTier tier) {
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                draft = tier;
                renderTiers();
                renderStatus();
                renderImpact();
                announceIfCapabilitiesChanged(tier);
            }
        });
    }

    /**
     * 换了档之后提醒用户「本页之外的东西会跟着变」。
     *
     * <p><b>为什么要说这一句</b>：能力判定的效果不在本页里——它在工具箱磁贴的置灰、
     * 车控 / 仪表投屏 / 导航 / 悬浮窗的可用性上。不提示的话，用户改完这一档
     * 出去看不到任何变化，会以为这个设置没用。
     *
     * <p>只在档位真的会让平台能力判定发生变化时提示：{@code AUTO} 与从前一致，
     * 不必打扰。文案用 {@code Toast}，弹层之上仍可见。
     */
    private void announceIfCapabilitiesChanged(CarModelTier next) {
        if (next == saved) {
            return;
        }
        if (getContext() != null) {
            android.widget.Toast.makeText(getContext(),
                    R.string.car_model_settings_toast_effect,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------- 动作 ----------------

    private void bindActions() {
        bindClick(R.id.btn_car_model_settings_save, new OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        bindClick(R.id.btn_car_model_settings_reset, new OnClickListener() {
            @Override
            public void onClick(View v) {
                reset();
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
     * 保存：落盘并回读核对，<b>不假装成功</b>。
     *
     * <p>回读这一步是必需的：车机上的 {@code commit()} 会因闪存写满等原因失败，
     * 只看返回值就会出现「界面说存了、下次启动又变回去」。
     */
    void save() {
        if (settings == null || !settings.saveAndVerify(draft)) {
            setStatus(R.string.car_model_settings_status_failed);
            return;
        }
        saved = draft;
        // 落盘成功才换档：写失败却改了判定，用户下次启动会看到「档位回去了、能力却还是旧的」
        EffectiveGate.install(saved);
        renderAll();
        setStatus(tierIsAuto() ? R.string.car_model_settings_status_auto
                : R.string.car_model_settings_status_saved);
    }

    /** 恢复出厂：清掉这个键，判定重新全交给探针。 */
    void reset() {
        if (settings != null && !settings.saveAndVerify(CarModelTier.AUTO)) {
            setStatus(R.string.car_model_settings_status_failed);
            return;
        }
        draft = CarModelTier.AUTO;
        saved = CarModelTier.AUTO;
        EffectiveGate.install(saved);
        renderAll();
        setStatus(R.string.car_model_settings_status_reset);
    }

    private boolean tierIsAuto() {
        return saved == CarModelTier.AUTO;
    }

    // ---------------- 渲染 ----------------

    private void renderAll() {
        renderTiers();
        renderDetect();
        renderImpact();
        renderStatus();
    }

    /** 五个档位的选中态：选中＝主题色底 + 深色字，未选中＝常规底 + 主文字色。 */
    private void renderTiers() {
        for (int i = 0; i < buttons.length; i++) {
            paintTier(buttons[i], TIERS[i] == draft);
        }
    }

    private void paintTier(Button button, boolean selected) {
        if (button == null || getContext() == null) {
            return;
        }
        FrostedPageChrome.styleGlassButton(button, PageNightMode.isNight(), selected);
    }

    /**
     * 检测结果段：把探针对这台车的实测结论写出来，供用户对照自己选的档位。
     *
     * <p>只说探到了什么，不说「你应该选哪个」——探针没见过的车机上，
     * 替用户下结论比让用户自己看事实更容易出错。
     */
    private void renderDetect() {
        if (detectText == null || getContext() == null) {
            return;
        }
        if (probe == null) {
            detectText.setText(R.string.car_model_settings_detect_unknown);
            return;
        }
        detectText.setText(getContext().getString(R.string.car_model_settings_detect_result,
                probe.platformType().displayName()));
    }

    /** 状态行：说清「现在选的是什么、存了没有」。 */
    private void renderStatus() {
        if (draft != saved) {
            setStatus(R.string.car_model_settings_status_dirty);
        } else if (tierIsAuto()) {
            setStatus(R.string.car_model_settings_status_auto);
        } else {
            setStatus(R.string.car_model_settings_status_ready);
        }
    }

    /**
     *
     * <p><b>为什么必须写</b>：能力判定的效果不在本页里——它在工具箱磁贴的置灰、
     * 车控 / 仪表投屏 / 导航的可用性上。用户改完这一档出去看不到任何变化，
     * 只会以为这个设置没用，或者更糟：以为车控坏了。
     *
     * <p><b>只列变了的那几项</b>：{@link CarModelTier#diff} 已经只返回差异项，
     * 没变的根本不出现——一堆「没变化」的行会把真正会丢的那一项淹掉。
     *
     * <p><b>「放开」不等于「能用」</b>：档位只是准入门，最终仍要本机探到接口。
     * 文案里那句括号就是为了不让用户把「放开了」读成「现在能用了」。
     */
    private void renderImpact() {
        if (impactText == null || getContext() == null) {
            return;
        }
        CarModelTier.Delta[] deltas = CarModelTier.diff(saved, draft);
        if (deltas.length == 0) {
            // 「已经保存的档」与「此刻选的档」一样时没有可说的差别；只有草稿变了才给一行
            if (saved == draft) {
                impactText.setVisibility(GONE);
                return;
            }
            impactText.setText(R.string.car_model_impact_none);
            impactText.setVisibility(VISIBLE);
            return;
        }
        impactText.setText(impactOf(deltas));
        impactText.setVisibility(VISIBLE);
    }

    /** 把差异项拼成一段话（每项一行，行首是能力名，行尾是放开 / 收回）。 */
    private String impactOf(CarModelTier.Delta[] deltas) {
        StringBuilder text = new StringBuilder(getContext().getString(R.string.car_model_impact_title));
        for (CarModelTier.Delta delta : deltas) {
            text.append('\n').append(getContext().getString(
                    delta.isUnlocked() ? R.string.car_model_impact_unlock
                            : R.string.car_model_impact_lock,
                    getContext().getString(capabilityLabelOf(delta.feature))));
        }
        return text.toString();
    }

    /**
     * 平台能力 → 人话名字。
     *
     * <p>只在 {@link CarModelTier} 承认的那四项上分布；其余（含未来新增的）一律
     * 「这项能力」——不认识的常量不编名字，界面照样能读通。
     *
     * @param capability {@link ICapabilityGate} 的平台能力常量
     * @return 文案资源
     */
    static int capabilityLabelOf(int capability) {
        switch (capability) {
            case ICapabilityGate.FEATURE_CAR_CONTROL:
                return R.string.car_model_impact_car_control;
            case ICapabilityGate.FEATURE_DASHBOARD_CAST:
                return R.string.car_model_impact_dashboard_cast;
            case ICapabilityGate.FEATURE_NAVI_BINDER:
                return R.string.car_model_impact_navi_binder;
            case ICapabilityGate.FEATURE_OPEN_SERVICE:
                return R.string.car_model_impact_open_service;
            default:
                return R.string.car_model_impact_unknown_capability;
        }
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    /** 档位按钮的文案资源（供单测核对「五档各有各的名字」）。 */
    static int labelOf(CarModelTier tier) {
        for (int i = 0; i < TIERS.length; i++) {
            if (TIERS[i] == tier) {
                return TIER_LABELS[i];
            }
        }
        return R.string.car_model_settings_auto;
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
