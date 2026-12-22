package com.lykeke.launcher.ui.colorpicker;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ColorPickerGuard;
import com.lykeke.launcher.domain.ColorPickerSettings;
import com.lykeke.launcher.domain.HsvColor;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.HsvColorPickerView;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.ui.PageTextPalette;

/**
 *
 * <hr>
 * <p><b>它补的是差距表 #119</b>：需要一个从设置页
 * 弹出、调完点「确定」才生效的取色弹层。本工程在此之前没有这个形态：
 * {@code ui/AdvancedColorPage} 是一整页，改完要点页内的「用这支颜色」。
 *
 * <p><b>与 {@code AdvancedColorPage} 的分工</b>：
 * <ul>
 *   <li>本类走<b>主题设置页的正门</b>（日夜设置页「主题色」那一段），标题「自定义主题色」，
 *       按钮「确定」/「取消」，拖滑块<b>实时预览</b>，点确定才落盘；</li>
 *   <li>{@code AdvancedColorPage} 是工具箱里那扇「高级」门，带开关、带「改回去」，
 *       面向「我要一个完全自由的颜色，并且我接受它可能读不清」的用户。</li>
 * </ul>
 * 两者共用同一批纯函数（{@link HsvColor} / {@link ColorPickerGuard}）与同一份落盘
 * （{@link ColorPickerSettings}），没有第二套换算、没有第二个色值来源。
 *
 * <p><b>实时预览怎么做到「点取消能恢复」</b>：拖动时调
 * {@link ThemeApplier#applyCustomColor(int)}——全站界面立刻按新色重绘，用户看的就是
 * 真实效果；点「取消」把进来之前记下的那支色重新灌回去，点「确定」才写盘。
 * 于是「取消」恢复的是<b>他打开弹窗之前</b>那一支，不是上一支拖动位置。
 *
 * <p><b>对比度护栏不绕过</b>：低于 {@link ColorPickerGuard#STATE_MIN}（3:1）时
 *
 * <p><b>无权限时静默隐藏入口</b>：{@link #available(Context)} 回答「这一台能不能取色」。
 * 取色是纯本地计算 + 自绘控件，今日在 API 19 全档可用；判据仍真的去问能力门
 * （{@code FeatureFlags.FEATURE_ADVANCED_COLOR}），哪天某台车机把它裁掉，
 * 入口就整段不出现——不是置灰、不是点了报错。
 *
 * <p><b>零触摸屏也能走完</b>：取色面板是 {@link HsvColorPickerView}（可获焦，左右键调值、
 * 上下键换行），确定 / 取消都是普通按钮，三者用 {@link FocusChain} 串成一条闭合链。
 */
public final class DialogColorPickerBinding {

    /** 弹窗宽度占屏宽的比例分子 / 分母（4/5：三行滑块 + 读数排得开，又不至于铺满）。 */
    private static final int WINDOW_WIDTH_NUM = 4;

    /** 弹窗宽度占屏宽的比例分母。 */
    private static final int WINDOW_WIDTH_DEN = 5;

    private final Activity host;
    private final ColorPickerSettings settings;
    private final ThemeApplier applier;

    /** 取色面板（三滑块 + 预览）。 */
    private final HsvColorPickerView picker;

    /** 打开弹窗之前生效的那一支色：「取消」的落点。 */
    private int originalColor;

    /** 当前候选色（每次变化重算一次）。 */
    private int candidate;

    private Dialog dialog;
    private TextView ratioText;
    private TextView warningText;
    private TextView statusText;
    private Button confirmButton;

    /**
     * 造一个弹窗绑定（未显示）。
     *
     * @param host     宿主；为 null 时 {@link #show()} 直接返回 false
     * @param settings 落盘配置；为 null 时只预览不落盘
     * @param applier  主题应用器；为 null 时取进程单例，仍为 null 则只预览不改界面
     */
    public DialogColorPickerBinding(Activity host, ColorPickerSettings settings,
                                    ThemeApplier applier) {
        this.host = host;
        this.settings = settings;
        this.applier = applier != null ? applier : ThemeApplier.getInstance();
        this.picker = host == null ? null : new HsvColorPickerView(host, HsvColorPickerView.MODE_DIAL);
        if (picker != null) {
            picker.setNight(PageNightMode.isNight());   // 自绘读数不会走 PageTextPalette，档位在这里灌
        }
        loadInitialColor();
        bindPicker();
    }

    /**
     * 生产构造：落盘与主题都走进程级实现。
     *
     * @param host 宿主 Activity
     */
    public DialogColorPickerBinding(Activity host) {
        this(host, settingsOf(host), ThemeApplier.getInstance());
    }

    /**
     * 这一台车机能不能用自定义主题色。
     *
     * <p><b>判据只有一处</b>：能力门 {@code FEATURE_ADVANCED_COLOR}。取色是纯本地计算，
     * 落在 BASE 档，今日恒真；但这个判断必须真的去问，否则「哪天某台车机裁掉它」
     * 就只能靠一行注释来记住。入口据此决定显不显示，不显示时<b>整段不出现</b>。
     *
     * @param host 任意 Context；null 时为 false
     * @return true 表示入口可以出现
     */
    public static boolean available(Context host) {
        if (host == null) {
            return false;
        }
        return com.lykeke.launcher.domain.FeatureAccess.canOpen(
                com.lykeke.launcher.domain.FeatureFlags.FEATURE_ADVANCED_COLOR,
                com.lykeke.launcher.domain.EffectiveGate.get());
    }

    /** 关闭回调：告诉宿主「用户点了哪个按钮、最后是哪一支色」。 */
    public interface Outcome {

        /**
         * @param confirmed true 表示点了「确定」并已落盘；false 表示取消 / 返回键
         * @param color     关闭后生效的那一支色（取消时是打开之前那一支）
         */
        void onClosed(boolean confirmed, int color);
    }

    /** 关闭回调；未设置时关闭即关闭，宿主不刷新。 */
    private Outcome outcome;

    /**
     * 挂关闭回调。
     *
     * <p><b>为什么需要它</b>：弹层关掉之后宿主那一行「当前：自定义色 #xxxxxx」必须跟着变，
     * 否则用户点完「确定」看到读数还是旧的，会以为没生效。宿主不实现这个回调也不影响功能，
     * 只是少一次刷新。
     *
     * @param outcome 回调；null 表示不通知
     */
    public void setOutcome(Outcome outcome) {
        this.outcome = outcome;
    }

    /** 弹窗是否显示着。 */
    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    // ---------------- 显示 / 关闭 ----------------

    /**
     * 打开弹窗。
     *
     * @return true 表示确实显示了出来
     */
    public boolean show() {
        if (host == null || picker == null || host.isFinishing() || dialog != null) {
            return false;
        }
        if (!available(host)) {
            return false;                   // 无权限：静默不出现，不改其他功能
        }
        loadInitialColor();
        LinearLayout content = buildContent();
        dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        dialog.setCancelable(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                cancel();
            }
        });
        applyWindow(dialog);
        dialog.show();
        applyPalette(content);
        refresh();
        return true;
    }

    /** 关闭弹窗（幂等），按「取消」处理：把颜色还给打开之前那一支。 */
    public void dismiss() {
        cancel();
    }

    /**
     * 确定：落盘 + 保持生效。
     *
     * <p><b>低于 3:1 直接拒绝</b>：按钮本来就该是灰的，这里再判一次是防
     * 「焦点没走空、确认键仍然落到它身上」——置灰不等于点不到。
     */
    void confirm() {
        int background = backgroundOf();
        int level = ColorPickerGuard.levelOf(candidate, background);
        if (level == ColorPickerGuard.LEVEL_BLOCK) {
            setStatus(host.getString(R.string.color_picker_blocked,
                    ColorPickerGuard.format(ColorPickerGuard.ratio(candidate, background))));
            return;
        }
        if (settings != null) {
            settings.setOriginal(originalColor);
            settings.setColor(candidate);
            settings.setEnabled(true);
        }
        int saved = candidate;
        closeDialog();
        if (outcome != null) {
            outcome.onClosed(true, saved);
        }
    }

    /** 取消：把颜色还给打开之前那一支（不写盘）。 */
    void cancel() {
        if (applier != null) {
            applier.applyCustomColor(originalColor);
        }
        candidate = originalColor;
        int restored = originalColor;
        closeDialog();
        if (outcome != null) {
            outcome.onClosed(false, restored);
        }
    }

    private void closeDialog() {
        Dialog closing = dialog;
        dialog = null;
        if (closing == null) {
            return;
        }
        try {
            closing.dismiss();
        } catch (RuntimeException ignored) {
            // 宿主已销毁：窗口令牌失效时 dismiss 会抛，忽略
        }
    }

    // ---------------- 起始色 ----------------

    /**
     * 起始候选色：用户挑过的 > 当前生效的强调色。
     *
     * <p>同时记下 {@link #originalColor}：它是「取消」的落点，只在这里记一次，
     * 拖动过程中不覆盖——否则取消恢复的是上一支拖动位置而不是进来之前那支。
     */
    private void loadInitialColor() {
        originalColor = applier == null ? fallbackAccent() : applier.currentColors().accent();
        int stored = settings == null ? ColorPickerSettings.NO_COLOR : settings.color();
        candidate = ColorPickerGuard.restoreOf(stored, originalColor) | 0xFF000000;
        if (picker != null) {
            float[] hsv = HsvColor.fromArgb(candidate);
            picker.setColor(hsv[0], hsv[1], hsv[2]);
        }
    }

    /** 当前档的兜底强调色（应用器取不到时才用；与 {@code ThemeColors} 的两支同值）。 */
    private int fallbackAccent() {
        ThemeColors colors = PageNightMode.isNight()
                ? ThemeColors.nightColors() : ThemeColors.dayColors();
        return colors.accent();
    }

    /** 候选色将要压的那个底：当前档的卡片底，与 {@code AdvancedColorPage} 同一口径。 */
    private int backgroundOf() {
        if (applier != null) {
            return applier.currentColors().surface();
        }
        return PageNightMode.isNight()
                ? ThemeColors.nightColors().surface() : ThemeColors.dayColors().surface();
    }

    // ---------------- 版面 ----------------

    /**
     * 内容：标题 + 取色面板 + 对比度两行 + 状态行 + 确定 / 取消。
     *
     * <p><b>取色面板必须先摘父</b>：{@link #picker} 是本对象持有的长期字段（构造期建一次），
     * 而每次 {@link #show()} 都会新建一层 {@code LinearLayout} 往里 {@code addView}。
     * 上一轮弹层关掉之后，它仍然挂在**上一份** dialog 的内容容器里；
     * 不先摘掉就会抛 {@code IllegalStateException: The specified child already has a parent}
     * ——实测第二次点入口必崩。{@code removeView} 在父为空时是空操作，重复调用安全。
     */
    private LinearLayout buildContent() {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Math.max(0, PagePanelStyle.panelPaddingPx(host.getResources()));
        int vertical = Math.max(0, PagePanelStyle.pageInsetVerticalPx(host.getResources()));
        root.setPadding(side, vertical, side, vertical);
        //
        // 身份是「浮层 / 面板」（§12B.1 第二行）：居中弹窗，底下是设置页，
        // 因此走 `applyOpaqueGlassPanel`——不透明规范底 + 玻璃三层，
        // 底与字终于**同档**。
        //
        // **页边距先设再铺底**：`applyOpaqueGlassPanel` 按面板自己的 padding
        // 内缩那一层不透明规范底（§12B.2 第 3 条那个坑）。
        root.setTag(R.id.tag_owns_background, Boolean.TRUE);
        final TextView title = titleView();
        root.addView(title);
        if (picker.getParent() instanceof ViewGroup) {
            ((ViewGroup) picker.getParent()).removeView(picker);
        }
        boolean night = PageNightMode.isNight();
        picker.setNight(night);
        picker.setLocalTextBackdrop(false);
        root.addView(picker, pickerParams());
        root.addView(ratioView());
        root.addView(warningView());
        root.addView(statusView());
        root.addView(buttonRow());
        applyPalette(root);
        LocalTextBackdrop.applyBlurGlass(root, night, false,
                () -> com.lykeke.launcher.ui.BlurGlassPanel.adaptTexts(
                        night, picker, title, ratioText, warningText, statusText));
        FocusChain.link(root, confirmButton, null);
        return root;
    }

    /**
     * 标题：说清这一层在改什么。
     *
     * 字必须同档；改前写死 {@code R.color.fg}，日间档就是近白字压白底）。
     */
    private TextView titleView() {
        TextView title = new TextView(host);
        title.setText(R.string.color_picker_title);
        title.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_PRIMARY,
                PageNightMode.isNight()));
        title.setTextSize(18f);
        title.setPadding(0, 0, 0, pad(PagePanelStyle.rowGapPx(host.getResources())));
        return title;
    }

    /**
     * 取色面板：高度按屏高给（三行滑块 + 预览区）。
     *
     * <p><b>为什么是 2/5 而不是更大</b>：弹窗还要装标题、对比度读数、警告、状态行与
     * 两个按钮。600px 高的车机屏上按 3/5 给，按钮会被挤到窗口下沿之外——
     * 实测那一版「确定 / 取消」贴到屏底，手指很难点准。2/5 下三行滑块每行仍有约 48px，
     * 与 {@code page_row_height} 同一档，旋钮也选得准。
     */
    private LinearLayout.LayoutParams pickerParams() {
        int height = Math.max(0, host.getResources().getDisplayMetrics().heightPixels * 2 / 5);
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
    }

    /**
     * 对比度读数行：绝对值 + 两条门槛，不写「不合格」这种没信息量的话。
     *
     */
    private TextView ratioView() {
        ratioText = new TextView(host);
        ratioText.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_PRIMARY,
                PageNightMode.isNight()));
        ratioText.setTextSize(14f);
        ratioText.setPadding(0, pad(PagePanelStyle.rowGapPx(host.getResources())), 0, 0);
        return ratioText;
    }

    /**
     * 警告行：三档里除「达标」之外都写一句人话。
     *
     * （改前写死 {@code R.color.warn} = {@code #F59E0B}，
     * 那是「深底浅字」体系的令牌、不分档；日间档的纯白规范底上，
     * 琥珀色警告行只有 2.08:1，读不出来）。
     */
    private TextView warningView() {
        warningText = new TextView(host);
        warningText.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_WARN,
                PageNightMode.isNight()));
        warningText.setTextSize(13f);
        warningText.setPadding(0, pad(PagePanelStyle.rowGapPx(host.getResources())), 0, 0);
        return warningText;
    }

    /**
     * 状态行：落盘失败与「低于 3:1 不能保存」都写在这里。
     *
     * 那是「深底浅字」体系的令牌，不分档）。
     */
    private TextView statusView() {
        statusText = new TextView(host);
        statusText.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_MUTED,
                PageNightMode.isNight()));
        statusText.setTextSize(13f);
        statusText.setPadding(0, pad(PagePanelStyle.rowGapPx(host.getResources())), 0, 0);
        return statusText;
    }

    /** 按钮行：确定 / 取消，两个都是 48dp 的焦点落点。 */
    private LinearLayout buttonRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, pad(PagePanelStyle.rowGapPx(host.getResources())), 0, 0);
        confirmButton = button(R.string.color_picker_confirm);
        confirmButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirm();
            }
        });
        Button cancelButton = button(R.string.color_picker_cancel);
        cancelButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancel();
            }
        });
        row.addView(confirmButton, halfParams(0));
        row.addView(cancelButton, halfParams(1));
        return row;
    }

    /** 半宽按钮：左权重 1、右权重 1，右侧留一段间距。 */
    private LinearLayout.LayoutParams halfParams(int index) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, PagePanelStyle.rowHeightPx(host.getResources()), 1f);
        if (index > 0) {
            lp.leftMargin = pad(PagePanelStyle.rowGapPx(host.getResources()));
        }
        return lp;
    }

    /**
     * 建一个按钮（走既有样式底，不新造视觉）。
     *
     * 写死 {@code R.drawable.input}（深底）与 {@code R.color/fg}（近白字）
     * 就会变成「浅色字压深底 + 深色块摆在白底上」两处都不对。
     */
    private Button button(int textRes) {
        Button button = new Button(host);
        boolean night = PageNightMode.isNight();
        button.setBackgroundResource(night ? R.drawable.input : R.drawable.input_day);
        button.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_PRIMARY, night));
        button.setTextSize(15f);
        button.setText(textRes);
        return button;
    }

    /**
     * 把面板接上取色器：每次变化都「实时生效 + 重刷读数」。
     *
     * <p>这条回调是<b>唯一</b>的改色路径——拖动与方向键都走到这里。
     */
    private void bindPicker() {
        picker.setListener(new HsvColorPickerView.Listener() {
            @Override
            public void onColorChanged(float hue, float saturation, float value) {
                candidate = HsvColor.toArgb(hue, saturation, value);
                if (applier != null) {
                    applier.applyCustomColor(candidate);   // 全站实时预览
                }
                refresh();
            }
        });
    }

    /** 刷三行：读数、警告、确定按钮可用性。所有改色路径最后都走到这里。 */
    private void refresh() {
        int background = backgroundOf();
        double ratio = ColorPickerGuard.ratio(candidate, background);
        int level = ColorPickerGuard.levelOf(candidate, background);
        if (ratioText != null) {
            ratioText.setText(host.getString(R.string.color_picker_ratio,
                    ColorPickerGuard.format(ratio),
                    ColorPickerGuard.format(ColorPickerGuard.TEXT_MIN)));
        }
        if (warningText != null) {
            // 不直接用 ColorPickerGuard.messageOf：那三句里「点『改回去』」指的是
            // AdvancedColorPage 的按钮，本弹层没有这颗按钮（恢复靠「取消」）。
            // 直接搬会出现「让你点一个不存在的按钮」——实测截图里就是这样。
            warningText.setText(host.getString(warningResOf(level)));
            warningText.setVisibility(level == ColorPickerGuard.LEVEL_PASS
                    ? View.INVISIBLE : View.VISIBLE);
        }
        if (confirmButton != null) {
            boolean enabled = level != ColorPickerGuard.LEVEL_BLOCK;
            confirmButton.setEnabled(enabled);
            confirmButton.setFocusable(enabled);
            confirmButton.setAlpha(enabled || !PageNightMode.isNight() ? 1f : 0.4f);
            confirmButton.setTextColor(PageTextPalette.roleInk(host,
                    enabled ? PageTextPalette.ROLE_PRIMARY : PageTextPalette.ROLE_MUTED,
                    PageNightMode.isNight()));
        }
    }

    /**
     * 三档对应的提示文案资源。
     *
     * <p>与 {@link ColorPickerGuard#messageOf(int)} 的三档一一对应，但措辞换成本弹层的：
     * 这里的恢复路径是<b>点「取消」退回原色</b>，不是高级颜色页那颗「改回去」。
     *
     * @param level {@link ColorPickerGuard#LEVEL_PASS} / {@link ColorPickerGuard#LEVEL_WARN} /
     *              {@link ColorPickerGuard#LEVEL_BLOCK}
     * @return 文案资源 id
     */
    private static int warningResOf(int level) {
        if (level == ColorPickerGuard.LEVEL_PASS) {
            return R.string.color_picker_warn_pass;
        }
        return level == ColorPickerGuard.LEVEL_WARN
                ? R.string.color_picker_warn_low : R.string.color_picker_warn_block;
    }

    private void setStatus(String text) {
        if (statusText != null) {
            statusText.setText(text == null ? "" : text);
        }
    }

    /**
     * 窗口：居中卡片 + 半透明遮罩。
     *
     * <p><b>底必须跟档走</b>：{@link #applyPalette} 会把字色按日 / 夜两档翻一遍
     * （日间档把近白的 {@code fg} 换成深色）。若窗口底固定写 {@code R.color.bg}（深黑），
     * 日间档就是「深字压深底」——实测截图里标题与状态行整段看不见。
     * 底与字必须同档。
     *
     * 改前是 {@code window.setBackgroundDrawableResource(
     * PagePanelStyle.panelBackgroundRes(night))}——那是
     * {@code bg_page_panel_*} = <b>55% 纯色 + 1.5dp 描边</b>，
     * <b>没有模糊底、没有折射、没有顶高光</b>——正是界面规范.md §12B.4 第 1 行
     * 点名的「硬玻璃」。
     *
     * <p>现在：窗口底改<b>透明</b>，底由内容根走
     * {@link PagePanelStyle#applyOpaqueGlassPanel}（不透明规范底 + 玻璃三层），
     * 与 {@code desktop/SlotReorderDialog}、{@code ui/PageOverlay} 那些浮层同一支。
     */
    private void applyWindow(Dialog target) {
        Window window = target.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0.6f);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        int width = host.getResources().getDisplayMetrics().widthPixels * WINDOW_WIDTH_NUM
                / WINDOW_WIDTH_DEN;
        window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.CENTER);
    }

    /** 字色按当前档走（与全屏页同一个入口）。 */
    private void applyPalette(View root) {
        PageTextPalette.apply(root, PageNightMode.isNight());
    }

    /** 负值兜底：资源缺失时 {@code PagePanelStyle} 会给 0，这里只防负数算成负内边距。 */
    private static int pad(int px) {
        return Math.max(0, px);
    }

    /**
     * 落盘配置：走进程级设置口。
     *
     * @param host 宿主；null 时返回不落盘的实例
     */
    private static ColorPickerSettings settingsOf(Context host) {
        return new ColorPickerSettings(host == null ? null
                : com.lykeke.launcher.domain.SettingsStores.get(host));
    }
}
