package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ColorPickerGuard;
import com.lykeke.launcher.domain.ColorPickerSettings;
import com.lykeke.launcher.domain.HsvColor;

/**
 *
 * <hr>
 * <p><b>这一页是「给自由，但告诉你什么不能选」的落地</b>：
 * <ol>
 *   <li><b>默认关闭</b>：不打开总开关，两个色条整段不显示，页面上只有一句说明；</li>
 *   <li><b>取完色立刻校验</b>：{@link #refresh()} 每次颜色变化都调
 *       {@link ColorPickerGuard#levelOf(int, int)}，读数行当场写出比值；</li>
 *   <li><b>低于 3:1 拦住</b>：保存按钮置灰 + 退出焦点链，警告行写出「只有 x:1，不能保存」；</li>
 *   <li><b>「改回去」始终可点</b>：它不受对比度判定影响——能在读不清的时候救回来的，
 *       只有这个按钮。</li>
 * </ol>
 *
 * <p><b>校验用哪一对颜色</b>：候选色压<b>当前主题的卡片底</b>（{@code ThemeColors#surface()}）。
 * 那正是强调色实际要压的那块底：焦点框、选中态、强调文字都落在卡片上。
 * 压在页根上会偏乐观（页根比卡片深/浅一档），压在纯白上会偏悲观——两者都不是真实场景。
 *
 * <p><b>纯算术不在本类</b>：HSV 换算在 {@link HsvColor}，护栏在三档判定在
 * {@link ColorPickerGuard}，本类只做「读输入 → 调它们 → 写字」。
 *
 * <p><b>方向键可达</b>：两个色条都是可获焦的 {@link HsvPickerView}，
 * 左右 / 上下键调值；页内按钮全在 {@link FocusChain} 的链上。
 */
public class AdvancedColorPage extends LinearLayout {

    /** 兜底强调色（当前主题取不到时用；与 {@code ThemeColors.dayColors().accent()} 同值）。 */
    private static final int FALLBACK_ACCENT = 0xFF2A6FDB;

    private final ColorPickerSettings settings;

    /** 能力门是否放行这一档（1034 号的消费结果）。 */
    private final boolean supported;

    /** 候选色压的那个底（当前主题的卡片底）。 */
    private final int background;

    /** 打开本页之前那一支色：「改回去」的落点。 */
    private final int originalAccent;

    private HsvPickerView hueBar;
    private HsvPickerView svBar;
    private TextView stateText;
    private TextView previewText;
    private TextView ratioText;
    private TextView warningText;
    private TextView statusText;
    private Button switchButton;
    private Button saveButton;
    private Button restoreButton;

    /** 当前候选色（HSV 三量的派生缓存，每次变化重算一次）。 */
    private int candidate;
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
            glass = new PageGlassBinder(this, R.id.advanced_color_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChromeTheme();
                        }
                    });
        }
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.advanced_color_section_switch, R.id.advanced_color_section_picker);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_advanced_color_close, R.id.btn_advanced_color_switch,
                R.id.btn_advanced_color_save, R.id.btn_advanced_color_restore);
        refresh();
    }

    /**
     * 生产构造：能力门说这一档可用。
     *
     * @param context   宿主 Context
     * @param settings  落盘配置
     * @param night     当前是否夜间档（决定页底与兜底强调色）
     * @param onClose   关闭回调；null 时页内「返回」隐藏
     */
    public AdvancedColorPage(Context context, ColorPickerSettings settings, boolean night,
                             View.OnClickListener onClose) {
        this(context, settings, night, true, accentOf(night), onClose);
    }

    /**
     *
     * @param context    宿主 Context
     * @param settings   落盘配置
     * @param night      是否夜间档
     * @param supported  能力门是否放行这一档
     * @param onClose    关闭回调
     */
    public AdvancedColorPage(Context context, ColorPickerSettings settings, boolean night,
                             boolean supported, View.OnClickListener onClose) {
        this(context, settings, night, supported, accentOf(night), onClose);
    }

    /**
     * 便于单测注入：底色与「改回去」的落点都由外部给。
     *
     * @param context    宿主 Context；null 时不加载布局（纯 JVM 单测路径）
     * @param settings   落盘配置；null 时整页只读
     * @param night      是否夜间档（只影响页面风格）
     * @param supported  能力门是否放行这一档；false 时整页置灰并写明原因
     * @param originalAccent 打开本页之前那一支强调色
     * @param onClose    关闭回调
     */
    public AdvancedColorPage(Context context, ColorPickerSettings settings, boolean night,
                             boolean supported, int originalAccent,
                             View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.settings = settings;
        this.supported = supported;
        this.originalAccent = originalAccent;
        this.background = night ? 0xFF141923 : 0xFFFFFFFF;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_advanced_color, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindSwitch();
        bindBars();
        bindActions();
        loadInitialColor();
        render();
        FocusChain.link(this, findViewById(R.id.btn_advanced_color_close),
                findViewById(R.id.btn_advanced_color_restore));
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        hueBar = (HsvPickerView) findViewById(R.id.hsv_hue_bar);
        svBar = (HsvPickerView) findViewById(R.id.hsv_sv_bar);
        stateText = (TextView) findViewById(R.id.tv_advanced_color_state);
        previewText = (TextView) findViewById(R.id.tv_advanced_color_preview);
        ratioText = (TextView) findViewById(R.id.tv_advanced_color_ratio);
        warningText = (TextView) findViewById(R.id.tv_advanced_color_warning);
        statusText = (TextView) findViewById(R.id.tv_advanced_color_status);
        switchButton = (Button) findViewById(R.id.btn_advanced_color_switch);
        saveButton = (Button) findViewById(R.id.btn_advanced_color_save);
        restoreButton = (Button) findViewById(R.id.btn_advanced_color_restore);
    }

    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        PagePanelStyle.applyPageInset(this);
            bindGlass();
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_advanced_color_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    // ---------------- 起始颜色 ----------------

    /**
     * 起始候选色：用户挑过的 > 打开本页之前那一支。
     *
     * <p>刻意<b>不</b>从「当前主题强调色」再读一次：那会让「改回去」与「起始色」
     * 变成两个来源，用户点「改回去」之后重进本页会看到与刚才不同的起点。
     */
    private void loadInitialColor() {
        int stored = settings == null ? ColorPickerSettings.NO_COLOR : settings.color();
        int start = ColorPickerGuard.restoreOf(stored, originalAccent);
        float[] hsv = HsvColor.fromArgb(start);
        candidate = start;
        if (hueBar != null) {
            hueBar.setColor(hsv[0], hsv[1], hsv[2]);
        }
        if (svBar != null) {
            svBar.setColor(hsv[0], hsv[1], hsv[2]);
        }
    }

    // ---------------- 接线 ----------------

    private void bindSwitch() {
        if (switchButton == null) {
            return;
        }
        switchButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (settings == null) {
                    return;
                }
                settings.setEnabled(!settings.isEnabled());
                render();
            }
        });
    }

    /** 两个色条：任一变化都广播给另一个，并把候选色重算一次。 */
    private void bindBars() {
        if (hueBar != null) {
            hueBar.setKind(HsvPickerView.KIND_HUE);
            hueBar.setListener(colorSync);
        }
        if (svBar != null) {
            svBar.setKind(HsvPickerView.KIND_SATURATION);
            svBar.setListener(colorSync);
        }
    }

    /** 色条变化：同步另一条 + 重算候选色 + 重刷校验行。 */
    private final HsvPickerView.Listener colorSync = new HsvPickerView.Listener() {
        @Override
        public void onColorChanged(View view, float hue, float sat, float value) {
            if (hueBar != null) {
                hueBar.setColor(hue, sat, value);
            }
            if (svBar != null) {
                svBar.setColor(hue, sat, value);
            }
            candidate = HsvColor.toArgb(hue, sat, value);
            refresh();
        }
    };

    private void bindActions() {
        if (saveButton != null) {
            saveButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    save();
                }
            });
        }
        if (restoreButton != null) {
            restoreButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    restore();
                }
            });
        }
    }

    // ---------------- 动作 ----------------

    /**
     * 保存候选色。
     *
     * <p><b>低于 3:1 直接拒绝</b>：按钮本来就该是灰的，这里再判一次是防「焦点没走空、
     * 确认键仍然落到它身上」——置灰不等于点不到（{@code dockoverlay} 那段踩过同样的坑）。
     */
    private void save() {
        int level = ColorPickerGuard.levelOf(candidate, background);
        if (level == ColorPickerGuard.LEVEL_BLOCK) {
            setStatus(getContext().getString(R.string.advanced_color_blocked,
                    ColorPickerGuard.format(ColorPickerGuard.ratio(candidate, background))));
            return;
        }
        if (settings != null) {
            settings.setOriginal(originalAccent);
            settings.setColor(candidate);
        }
        setStatus(getContext().getString(R.string.advanced_color_saved));
        render();
    }

    /** 改回去：无论当前候选色多离谱都允许，这是唯一能救回来的按钮。 */
    private void restore() {
        int restored = settings == null
                ? originalAccent : settings.colorToRestore(originalAccent);
        float[] hsv = HsvColor.fromArgb(restored);
        candidate = restored;
        if (hueBar != null) {
            hueBar.setColor(hsv[0], hsv[1], hsv[2]);
        }
        if (svBar != null) {
            svBar.setColor(hsv[0], hsv[1], hsv[2]);
        }
        if (settings != null) {
            settings.setColor(restored);
        }
        setStatus(getContext().getString(R.string.advanced_color_restored));
        refresh();
    }

    // ---------------- 渲染 ----------------

    /** 按「能力门 + 开关 + 候选色」刷一次整页。 */
    private void render() {
        boolean enabled = supported && settings != null && settings.isEnabled();
        renderSwitch(enabled);
        renderPickerVisibility(enabled);
        refresh();
        renderState(enabled);
    }

    private void renderSwitch(boolean enabled) {
        if (switchButton != null) {
            switchButton.setText(enabled ? R.string.advanced_color_switch_on
                    : R.string.advanced_color_switch_off);
            // 能力门不放行时整段置灰 + 摘焦点，并在状态行写原因（不把页面删掉）
            switchButton.setEnabled(supported);
            switchButton.setFocusable(supported);
            switchButton.setAlpha(supported ? 1f : 0.4f);
        }
    }

    /** 关闭时整段取色区收起：不打开开关就看不到色条，这是「默认不启用」的具体形态。 */
    private void renderPickerVisibility(boolean enabled) {
        View section = findViewById(R.id.advanced_color_section_picker);
        if (section != null) {
            section.setVisibility(enabled ? VISIBLE : GONE);
        }
        if (saveButton != null) {
            saveButton.setEnabled(enabled);
            saveButton.setFocusable(enabled);
        }
        if (restoreButton != null) {
            restoreButton.setEnabled(enabled);
            restoreButton.setFocusable(enabled);
        }
    }

    private void renderState(boolean enabled) {
        if (stateText == null) {
            return;
        }
        if (!supported) {
            // 能力门不放行：说清是「这一档在车上不成立」，不是「你没打开开关」
            stateText.setText(com.lykeke.launcher.domain.FeatureAccess.reasonOf(
                    com.lykeke.launcher.domain.FeatureFlags.FEATURE_ADVANCED_COLOR,
                    com.lykeke.launcher.domain.EffectiveGate.get()));
            return;
        }
        if (!enabled) {
            stateText.setText(R.string.advanced_color_state_off);
            return;
        }
        stateText.setText(getContext().getString(R.string.advanced_color_state_on,
                hexOf(candidate),
                ColorPickerGuard.format(ColorPickerGuard.ratio(candidate, background))));
    }

    /**
     * 刷校验三行：预览、读数、警告与保存可用性。
     *
     * <p>这是「每次颜色变化都验一次」的唯一落点——所有改色路径最后都走到这里。
     */
    private void refresh() {
        double ratio = ColorPickerGuard.ratio(candidate, background);
        int level = ColorPickerGuard.levelOf(candidate, background);
        if (previewText != null) {
            // 预览用候选色当文字、当底：读不清的组合在这里最刺眼
            previewText.setTextColor(candidate);
            previewText.setBackgroundColor(background);
        }
        if (ratioText != null) {
            ratioText.setText(getContext().getString(R.string.advanced_color_ratio,
                    ColorPickerGuard.format(ratio),
                    ColorPickerGuard.format(ColorPickerGuard.TEXT_MIN),
                    ColorPickerGuard.format(ColorPickerGuard.STATE_MIN)));
        }
        if (warningText != null) {
            warningText.setText(ColorPickerGuard.messageOf(level));
            warningText.setVisibility(level == ColorPickerGuard.LEVEL_PASS ? INVISIBLE : VISIBLE);
        }
        applySaveEnabled(level);
    }

    /** 保存按钮：低于 3:1 置灰 + 退出焦点链（置灰不等于点不到，见 {@link #save()}）。 */
    private void applySaveEnabled(int level) {
        if (saveButton == null) {
            return;
        }
        boolean enabled = supported && settings != null && settings.isEnabled()
                && level != ColorPickerGuard.LEVEL_BLOCK;
        saveButton.setEnabled(enabled);
        saveButton.setFocusable(enabled);
        saveButton.setAlpha(enabled ? 1f : 0.4f);
    }

    private void setStatus(String text) {
        if (statusText != null) {
            statusText.setText(text == null ? "" : text);
        }
    }

    // ---------------- 纯函数 ----------------

    /** 候选色（供单测核对「取色结果与校验用的是同一支」）。 */
    int candidateColor() {
        return candidate;
    }

    /** 校验用的底（供单测核对「压的是卡片底，不是纯白」）。 */
    int backgroundForTest() {
        return background;
    }

    /** 候选色此刻的校验档位。 */
    int level() {
        return ColorPickerGuard.levelOf(candidate, background);
    }

    /** ARGB → {@code #RRGGBB}（只给人看，界面不写裸色值常量）。 */
    static String hexOf(int argb) {
        return String.format(java.util.Locale.US, "#%06X", argb & 0xFFFFFF);
    }

    /** 某档日夜下的兜底强调色（与 {@code ThemeColors} 的两支逐字节相同）。 */
    private static int accentOf(boolean night) {
        return night ? 0xFF22C55E : FALLBACK_ACCENT;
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
