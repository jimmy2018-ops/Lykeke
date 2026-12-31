package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.DesktopShortcutVisibility;
import com.lykeke.launcher.domain.ISettingsStore;

/**
 * 「显示桌面快捷方式」开关段（挂在日夜设置页的滚动内容列末尾）。
 *
 * <hr>
 * <p><b>补的是什么</b>：壁纸模式下快捷方式那一段原来常驻——清单为空时它出一格
 * 「按这里添加」，于是新装车的桌面第一屏就多出一块用户没要过的东西。
 * 现在这一段出厂<b>隐藏</b>，这里给一个能把它打开的开关。
 *
 * <p><b>不改布局 XML</b>：行与按钮在代码里按既有范式建（与 {@link TileColumnsSection}、
 * {@link SettingsDirectPage} 动态建行同一做法），底与字全部取既有
 * {@code input} / {@code fg} / {@code muted_fg}，不新增色值、不新增 drawable。
 *
 * <p><b>为什么是「按一下换一档」而不是 CheckBox</b>：与同一页里的「每行卡片数」那一行
 * 逐像素同族（同一页的同类开关不该长得不一样），而且原生 CheckBox 在 API 19 车机上
 * 的可点击区域只有那个小方块，方向键聚焦时的视觉反馈也比整行按钮弱。
 * 一个按钮读当前态、按下去换另一态，触摸与方向键两条路都是同一下。
 *
 * <p><b>落盘只走一个键</b>：{@link DesktopShortcutVisibility#KEY_VISIBLE}。
 * 切档立即 {@code putBoolean}（底层 {@code commit()} 同步落盘），车机熄火即断电也不会丢。
 *
 * <p><b>清单数据一个字都不动</b>：这里只管「显不显示」，用户已配的
 * {@code desktop_shortcuts} 原样在盘上——关一次开关回来还在。
 *
 * <p>分层：只 {@code android.*} + {@code R} + {@link ISettingsStore}（domain 契约），
 * 不碰 {@code storage} / {@code data}。
 */
public final class ShortcutsVisibilitySection {

    /** 切换之后要通知谁（宿主据此让桌面立即跟上，不必重启）。 */
    public interface OnChanged {
        /**
         * @param visible 切换后是否显示
         */
        void onVisibilityChanged(boolean visible);
    }

    private final View host;
    private final ISettingsStore settings;
    private final LinearLayout container;

    /** 切换后的通知出口；可替换（宿主要在页面建好之后才接得上进来）。 */
    private OnChanged onChanged;

    /** 开关按钮：文案读「现在是哪一档」，按下去换另一档。 */
    private final Button toggleButton;

    /** 落盘键的唯一真相在 domain 层，这里只引用，不另写一个字面量。 */
    private static final String KEY =
            DesktopShortcutVisibility.KEY_VISIBLE;

    /**
     * @param host      宿主页面根（取 Context 与密度）
     * @param settings  设置存取口；null 时只在本段内切换、不落盘
     * @param onChanged 切换通知；null 时只落盘不通知
     * @param parent    段挂到哪儿；null 时只建不挂（纯 JVM 单测路径）
     */
    public ShortcutsVisibilitySection(View host, ISettingsStore settings, OnChanged onChanged,
                               LinearLayout parent) {
        this.host = host;
        this.settings = settings;
        this.onChanged = onChanged;
        this.container = new LinearLayout(contextOf(host));
        this.container.setOrientation(LinearLayout.VERTICAL);
        this.toggleButton = new Button(contextOf(host));
        build();
        if (parent != null) {
            parent.addView(container);
        }
        render();
    }

    /**
     * 建段并挂进内容列，同时铺好面板底（与「每行卡片数」那一同一套）。
     *
     * <p>建在 {@code ui} 包里的理由：面板底是 {@link PagePanelStyle} 的事，
     * 而页面那边已贴着单文件行数门槛——把「建 + 挂 + 铺底」三步收在这里，页面只留一行。
     *
     * @param host   宿主页面根（取 Context 与密度）
     * @param settings 设置存取口；null 时只在本段内切换、不落盘
     * @param l      切换出口；可为 null
     * @param parent 内容列；null 时只建不挂
     * @param night  当前日夜档（给面板底用）
     * @return 建好的段；{@code parent} 为 null 时返回 null（页面按「没这一段」处理）
     */
    public static ShortcutsVisibilitySection attach(View host, ISettingsStore settings, OnChanged l,
                                                    LinearLayout parent, boolean night) {
        if (parent == null) {
            return null;
        }
        ShortcutsVisibilitySection section =
                new ShortcutsVisibilitySection(host, settings, l, parent);
        PagePanelStyle.applySection(section.view(), night, false);
        return section;
    }

    /**
     * 便捷重载：从日夜设置页自己找滚动内容列与当前日夜档。
     *
     * <p>页面那边因此只留一行调用（它贴着单文件行数门槛）；「找内容列 / 判档 / 铺底」
     * 三步收在本类里，与 {@link TileColumnsSection} 同一套版面口径。
     *
     * @param page     日夜设置页（既当 Context 也当查找根）
     * @param settings 设置存取口；null 时只在本段内切换
     * @param l        切换出口；可为 null
     * @return 建好的段；页面结构不符时返回 null
     */
    public static ShortcutsVisibilitySection attach(DayNightSettingsPage page,
                                                    ISettingsStore settings, OnChanged l) {
        if (page == null) {
            return null;
        }
        return attach(page, settings, l, page.scrollContent(), page.currentModeIsNight());
    }

    /** 段落本身。 */
    public View view() {
        return container;
    }

    /**
     * 换一个通知出口（页面建好之后宿主才接得上时用）。
     *
     * @param l 新出口；null 时只落盘不通知
     */
    public void rebind(OnChanged l) {
        this.onChanged = l;
    }

    /** 当前落盘态（供宿主与单测核对）。 */
    public boolean visible() {
        return DesktopShortcutVisibility.isVisible(settings);
    }

    /** 按钮上那一行字（与界面上逐字一致）。 */
    public String valueText() {
        CharSequence text = toggleButton == null ? null : toggleButton.getText();
        return text == null ? "" : text.toString();
    }

    // ---------------- 版面 ----------------

    /**
     * 一行「标题 + 换档按钮」+ 一句说明。
     *
     * <p>形态与 {@link TileColumnsSection} 同族：左边标题占满剩余宽度，右边一个按钮，
     * 下面挂一句 muted 的说明。
     */
    private void build() {
        container.addView(titleOf());
        LinearLayout row = new LinearLayout(contextOf(host));
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        row.addView(stateLabelOf(), weightParams());
        row.addView(buttonOf());
        container.addView(row);
        container.addView(hintOf());
    }

    /** 段标题（这一段是「桌面快捷方式」）。 */
    private TextView titleOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.shortcuts_visible_title);
        view.setTextColor(colorOf(R.color.fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        view.setSingleLine(true);
        view.setPadding(0, 0, 0, dp(2));
        return view;
    }

    /** 左边那行「显示桌面快捷方式」（说明这一行管什么）。 */
    private TextView stateLabelOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.shortcuts_visible_label);
        view.setTextColor(colorOf(R.color.fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        view.setSingleLine(true);
        return view;
    }

    /** 换档按钮：文案读的是「现在是哪一档」，按下去换另一档。 */
    private Button buttonOf() {
        Button button = toggleButton;
        button.setId(R.id.btn_shortcuts_visible_toggle);
        button.setTextColor(colorOf(R.color.fg));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        button.setMinHeight(dp(44));
        button.setMinWidth(0);
        button.setBackgroundResource(R.drawable.input);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle();
            }
        });
        return button;
    }

    /** 一句说明：关掉只是不显示，已配的快捷方式不会被删掉（这是用户最担心的事）。 */
    private TextView hintOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.shortcuts_visible_hint);
        view.setTextColor(colorOf(R.color.muted_fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setPadding(0, 0, 0, dp(6));
        return view;
    }

    // ---------------- 动作 ----------------

    /**
     * 换到另一档并立即落盘；落盘成功才通知宿主。
     *
     * <p><b>为什么「落盘成功才通知」</b>：写盘失败时若已经把桌面上的那一段刷出来了，
     * 用户看到的是一个重启就消失的版面。宁可这一下看起来没反应（界面上如实显示
     * 「没写进去」的那一档），也不给一个会自己变回去的绿灯。
     *
     * @return 切换后的状态
     */
    public boolean toggle() {
        boolean next = !visible();
        boolean saved = DesktopShortcutVisibility.setVisible(settings, next);
        render();
        if (saved && onChanged != null) {
            onChanged.onVisibilityChanged(next);
        }
        return next;
    }

    /** 把按钮文案刷成当前态。 */
    private void render() {
        if (toggleButton != null) {
            toggleButton.setText(visible()
                    ? R.string.shortcuts_visible_on : R.string.shortcuts_visible_off);
        }
    }

    // ---------------- 工具 ----------------

    private static LinearLayout.LayoutParams weightParams() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int colorOf(int resId) {
        Context context = contextOf(host);
        return context == null ? 0 : context.getResources().getColor(resId);
    }

    private int dp(int value) {
        Context context = contextOf(host);
        if (context == null) {
            return value;
        }
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static Context contextOf(View view) {
        return view == null ? null : view.getContext();
    }

    /** 落盘键的字面量只写在这里一次；domain 层的常量与它必须同值（单测钉住）。 */
    static String key() {
        return KEY;
    }
}
