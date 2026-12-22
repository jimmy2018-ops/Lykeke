package com.lykeke.launcher.volume;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PageTextPalette;

/**
 *
 * <p><b>只管画与收事件</b>：三路滑条 + 每路一个静音键 + 当前行的焦点高亮。
 * 所有判定（哪一路、调多少、静音记不记得住）都在 {@link VolumePanel} 里，本类一行业务规则都不写——
 * 它连 {@code AudioManager} 都不 import。
 *
 * <p><b>两条输入通道并存，语义完全一致</b>：
 * <ul>
 *       点静音键 = 切这一路静音。滑条触摸区固定 {@value #TOUCH_TARGET_DP}dp，
 *       {@code WRAP_CONTENT} 实测只有 18dp，车机上点不中。</li>
 *       走 {@link #onKeyDown(int, KeyEvent)} 而不是逐个控件的焦点遍历——旋钮 / 方向键在车机 ROM 上
 *       未必能落进控件，把按键集中在一处解释才不会「某几台车走不到」。</li>
 * </ul>
 * 两条通道都只调 {@link VolumePanel} 的方法，谁也不自己算音量；触摸改了档位之后
 * 键盘的当前行也跟着变，用户不会「摸着调完媒体、一按右键却动了导航」。
 *
 * <p><b>滑条是真输入但不可聚焦</b>：{@code setFocusable(false)} 保留，触摸照常生效——
 * 焦点仍归本视图统一解释，方向键不会被吸进某一条滑条里。
 *
 * <p><b>不抢焦点害别的弹窗</b>：本视图被放进 {@code Dialog}，由 Dialog 自己管窗口；
 * 弹窗只在自己显示期间吃方向键。本类不碰任何窗口标志位。
 */
public final class VolumePanelView extends LinearLayout implements VolumePanel.Listener {

    /** 触摸目标最小高度（dp）：Material 的 48dp 是手指能稳定点到的最小尺寸。 */
    static final int TOUCH_TARGET_DP = 48;

    /** 关闭回调：宿主据此收掉弹窗并把焦点还回去。 */
    public interface OnClose {
        /** 用户按了返回 / 关闭键。 */
        void onCloseRequested();
    }

    private final VolumePanel panel;

    /** 每行的滑条（可触摸输入，也可被键盘改写进度）。 */
    private final SeekBar[] bars = new SeekBar[3];

    /** 每行的静音键。 */
    private final Button[] muteButtons = new Button[3];

    /** 每行的标题行（名称 + 当前档位），当前行高亮。 */
    private final TextView[] labels = new TextView[3];

    /** 正在被手指拖着的那一行；-1 表示没有拖动。拖动期间重画不得回写进度，否则拖动会被拽回去。 */
    private int draggingRow = -1;

    private OnClose closeListener;

    /**
     * @param context 宿主上下文
     * @param panel   音量状态机；null 时本视图只画一个空壳（不崩）
     */
    public VolumePanelView(Context context, VolumePanel panel) {
        super(context);
        this.panel = panel;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setPadding(dp(16), dp(12), dp(16), dp(12));
        // **纯色实底板**（`#FF161B26`，alpha 100%），只有 14dp 圆角，
        // 没有模糊底、没有折射、没有发丝边、没有顶高光。
        // 读作「一块贴在桌面上的塑料板」，正是界面规范.md §12B.4 点名的「硬玻璃」。
        //
        // 身份是「浮层 / 面板」（§12B.1 第二行）：它是居中弹出的音量面板，
        // 底下是桌面壁纸，因此走 `applyOpaqueGlassPanel`——
        // **不透明规范底 + 玻璃三层**（边缘折射 / 高光 / 厚度）+ 1dp 发丝边。
        // 可读性由规范底保证，玻璃感由那三层承担。
        applyPanelGlass(context);
        buildChildren(context);
        // 字色按档：**必须在建行之后**刷——行是这会儿才建出来的，
        // 建之前刷不到（与 `SettingsDirectPage` 同一口径）。
        boolean night = PageNightMode.isNight();
        PageTextPalette.apply(this, night);
        LocalTextBackdrop.applyFrostedGlass(this, night, false, null);
        if (panel != null) {
            panel.addListener(this);
        }
        render();
    }

    /**
     * 铺「规范底 + 玻璃三层」，并把面板里的字色按档翻一遍。
     *
     * <p><b>字色为什么也要跟档</b>：底换成了当档的规范底
     * （日间纯白 / 夜间纯黑），字必须跟着换——否则日间档是**白字压白底**。
     * 这一档是「自带底的一段」，按界面规范.md §12B.3，字色走 {@link PageTextPalette}（按档）。
     *
     * <p><b>为什么在构造期调</b>：{@code applyOpaqueGlassPanel} 在面板还没量出尺寸时
     * 不铺（0×0 那一次铺底等于没铺，还会盖掉面板自己的底），
     * 它自己等一次布局回来再铺——这里走的就是那条既有机制，不另开补刷路径。
     *
     * <p><b>页边距先设再铺底</b>：{@code applyOpaqueGlassPanel} 按面板自己的 padding
     * 内缩那一层不透明规范底（内容区那一块）——padding 还没设时内缩量为 0，
     * 规范底会铺满整块、字又压回折射带上（§12B.2 第 3 条那个坑）。
     */
    private void applyPanelGlass(Context context) {
        if (context == null) {
            return;
        }
        setTag(R.id.tag_owns_background, Boolean.TRUE);
    }

    /** 挂关闭回调（宿主用来收窗口 + 复位焦点）。 */
    public void setOnClose(OnClose listener) {
        this.closeListener = listener;
    }

    // ---------------- 装配 ----------------

    private void buildChildren(Context context) {
        TextView title = new TextView(context);
        title.setText(R.string.volume_panel_title);
        title.setTextColor(getResources().getColor(R.color.fg));
        title.setTextSize(16f);
        title.setPadding(0, 0, 0, dp(8));
        addView(title);

        for (int i = 0; i < bars.length; i++) {
            addView(buildRow(context, i), new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        TextView hint = new TextView(context);
        hint.setText(R.string.volume_panel_key_hint);
        hint.setTextColor(getResources().getColor(R.color.muted_fg));
        hint.setTextSize(12f);
        hint.setPadding(0, dp(8), 0, 0);
        addView(hint);
    }

    /**
     * 一行：名称 + 滑条 + 静音键。
     *
     * <p>四段各是一个私有构造方法（建行 → 建标签 → 建滑条 → 建静音键），本方法只做装配与接线。
     * 接线语句留在本方法里不是随手放：单测 {@code VolumePanelTouchTest} 按签名取<b>本方法</b>
     * 的方法体，逐条断言「滑条挂了 OnSeekBarChangeListener 且没被关成读数条」
     * 「静音键有真回调用到 toggleMuteOf」「点行能选中」「触摸区 ≥48dp」。
     */
    private View buildRow(Context context, final int index) {
        // ① 建行：点这一行 = 选中这一路（触摸屏上的「上下键」等价物）
        LinearLayout row = newRow(context);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectRowOf(index);
            }
        });
        // ② 建标签：路名，当前行由 render 高亮
        TextView label = newLabel(context, index);
        row.addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.42f));
        SeekBar bar = newSeekBar(context, index);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                // fromUser = 手指点 / 拖出来的，才回写；程序化 setProgress 不写
                if (fromUser) {
                    applyLevel(index, progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                draggingRow = index;
                selectRowOf(index);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                draggingRow = -1;
                render();
            }
        });
        // 高度写死 48dp：WRAP_CONTENT 时实测只有 18dp，触摸区太小点不中
        row.addView(bar, new LayoutParams(0, dp(TOUCH_TARGET_DP), 0.40f));
        Button mute = newMuteButton(context, index);
        mute.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleMuteOf(index);
            }
        });
        row.addView(mute, new LayoutParams(0, dp(TOUCH_TARGET_DP), 0.18f));

        return row;
    }

    /** 建行的骨架：横排、垂直居中、留上下内边距。点击回调由 {@link #buildRow} 挂。 */
    private LinearLayout newRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        return row;
    }

    /** 建标签：路名文本，记进 {@link #labels} 供 {@code render} 改色 / 改字。 */
    private TextView newLabel(Context context, int index) {
        TextView label = new TextView(context);
        label.setTextSize(13f);
        label.setSingleLine(true);
        label.setMinimumWidth(dp(84));
        label.setFocusable(false);
        labels[index] = label;
        return label;
    }

    /**
     * 建滑条本体：真输入但不可聚焦。
     *
     */
    private SeekBar newSeekBar(Context context, int index) {
        SeekBar bar = new SeekBar(context);
        bar.setFocusable(false);
        bar.setEnabled(true);
        bar.setContentDescription(context.getString(R.string.volume_panel_slider_desc,
                context.getString(nameResOf(index))));
        bars[index] = bar;
        return bar;
    }

    /**
     * 建静音键本体：文字 / 底色按既有档位，不抢焦点（方向键不会被吸进按钮）。
     *
     *
     * 不再取不分档的 {@code R.color.fg}——底换成日间纯白规范底之后，
     * 近白字压白底等于看不见。
     */
    private Button newMuteButton(Context context, int index) {
        Button mute = new Button(context);
        mute.setTextColor(PageTextPalette.roleInk(context, PageTextPalette.ROLE_PRIMARY,
                PageNightMode.isNight()));
        mute.setTextSize(12f);
        mute.setBackgroundResource(R.drawable.input);
        mute.setFocusable(false);
        muteButtons[index] = mute;
        return mute;
    }

    // ---------------- 触摸 → 状态机 ----------------

    /** 点 / 拖滑条：把这一路调到滑条报的档位，然后按状态机重画（写失败会弹回原位）。 */
    void applyLevel(int index, int level) {
        if (panel == null) {
            return;
        }
        panel.selectRow(index);
        panel.setLevel(index, level);
        render();
    }

    /** 点静音键：切这一路静音。 */
    void toggleMuteOf(int index) {
        if (panel == null) {
            return;
        }
        panel.selectRow(index);
        panel.toggleMute(index);
        render();
    }

    /** 点某一行 / 碰某一条滑条：把这一路设为当前行。 */
    void selectRowOf(int index) {
        if (panel != null && panel.selectRow(index) == VolumePanel.HANDLED) {
            render();
        }
    }

    // ---------------- 渲染 ----------------

    @Override
    public void onVolumeChanged() {
        render();
    }

    /** 按状态机重画三行；当前行用强调色，其余保持常态。 */
    private void render() {
        if (panel == null) {
            return;
        }
        //
        // 改前这里直接取 `R.color.accent` / `R.color.fg_secondary`——那是「深底浅字」
        // 体系的令牌，不分档；面板底换成日间的纯白规范底之后，日间档就成了
        // **浅色字压浅底**（`fg_secondary` = #B9BED0 压白底只有 1.9:1）。
        //
        // 走 {@link PageTextPalette#roleInk} 取当档那一支：
        // 与 `apply` 走同一张反查表，不另立第二份映射。
        boolean night = PageNightMode.isNight();
        int mode = night ? 1 : 0;
        int currentInk = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int otherInk = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        int mutedInk = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        for (int i = 0; i < bars.length; i++) {
            boolean available = panel.availableOf(i);
            int level = panel.levelOf(i);
            int max = panel.maxOf(i);
            String name = getContext().getString(nameResOf(i));

            labels[i].setText(labelText(name, level, max, available));
            bars[i].setMax(Math.max(1, max));
            if (i != draggingRow) {
                bars[i].setProgress(level);
            }
            bars[i].setEnabled(available);
            bars[i].setAlpha(available ? 1f : 0.35f);

            boolean muted = level == 0;
            muteButtons[i].setText(muted
                    ? R.string.volume_panel_unmute : R.string.volume_panel_mute);
            muteButtons[i].setContentDescription(getContext().getString(
                    muted ? R.string.volume_panel_unmute_desc : R.string.volume_panel_mute_desc,
                    name));
            muteButtons[i].setEnabled(available);
            styleRowVisuals(i, available, night, currentInk, otherInk, mutedInk);
        }
        if (getWidth() > 0) {
            BlurGlassPanel.applyFrostedInk(this, night);
        }
    }

    private void styleRowVisuals(int index, boolean available, boolean night,
                                 int currentInk, int otherInk, int mutedInk) {
        boolean current = index == panel.currentRow();
        labels[index].setAlpha(1f);
        labels[index].setTypeface(null, current ? Typeface.BOLD : Typeface.NORMAL);
        labels[index].setTextColor(available ? (current ? currentInk : otherInk) : mutedInk);
        muteButtons[index].setAlpha(available ? 1f : 0.45f);
        muteButtons[index].setTextColor(PageTextPalette.roleInk(getContext(),
                available ? PageTextPalette.ROLE_PRIMARY : PageTextPalette.ROLE_MUTED, night));
    }

    /** 行文案：不可用时写明「该车型不支持」，可用时给「名称 当前/最大」。 */
    private String labelText(String name, int level, int max, boolean available) {
        if (!available) {
            return getContext().getString(R.string.volume_panel_unsupported, name);
        }
        return getContext().getString(R.string.volume_panel_level, name, level, max);
    }

    /** 行号 → 名称资源；按该行的音频流取，不按行号硬编码（顺序改了这里不用动）。 */
    static int nameResOf(int index) {
        int stream = VolumeStreams.at(index);
        if (stream == VolumeStreams.NAVIGATION) {
            return R.string.volume_panel_navigation;
        }
        if (stream == VolumeStreams.SYSTEM) {
            return R.string.volume_panel_system;
        }
        return R.string.volume_panel_music;
    }


    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (panel == null) {
            return super.onKeyDown(keyCode, event);
        }
        int action = actionOf(keyCode);
        if (action == VolumePanel.IGNORED) {
            return super.onKeyDown(keyCode, event);
        }
        if (panel.navigate(action) == VolumePanel.HANDLED) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 键码 → 导航动作。
     *
     * <p>确认键 = 静音，因此它不经过 {@link VolumePanel#navigate(int)}，在这里就地处理。
     *
     * @return 导航动作；不认识返回 {@link VolumePanel#IGNORED}
     */
    private int actionOf(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return VolumePanel.NAV_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return VolumePanel.NAV_DOWN;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return VolumePanel.NAV_PLUS;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return VolumePanel.NAV_MINUS;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                panel.toggleMute(panel.currentRow());
                return VolumePanel.IGNORED;
            default:
                return VolumePanel.IGNORED;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK
                && event.getAction() == KeyEvent.ACTION_DOWN) {
            requestClose();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** 请求关闭：交给宿主的 {@link OnClose}（本视图不知道自己在 Dialog 还是悬浮窗里）。 */
    public void requestClose() {
        if (panel != null) {
            panel.back();
        }
        if (closeListener != null) {
            closeListener.onCloseRequested();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (panel != null) {
            panel.removeListener(this);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
