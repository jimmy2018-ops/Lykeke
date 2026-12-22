package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.ui.PageTextPalette;
/**
 * Dock 槽位重排对话框（UI 表现层，差距表 #49）。
 *
 * <hr>
 * <p><b>补的是什么</b>：重排能力早就有，但它<b>没有管理弹层</b>——用户在底栏上盲按方向键，
 * 屏幕上只有一行提示。本类补的是「一个独立的对话框，四个格子列出来，选中哪格改哪格」，
 * 也就是把重排这件事做成一块看得见的管理面板。差别不是好看：<b>用户能看见自己在改什么</b>。
 *
 * <p><b>键盘全部可达</b>（无触摸屏是主通道）：
 * <ul>
 *   <li>左右键：换选中格（回绕）；</li>
 *   <li>上下键：换当前格的槽位类型（已占满的类型自动跳过）；</li>
 *   <li>菜单键：把当前格与右邻格换位；</li>
 *   <li>确认键：保存并关闭；返回键：放弃并回滚。</li>
 * </ul>
 * 状态机全在 {@link SlotReorderDialogState}（纯逻辑、可单测），本类只画、只转发按键。
 *
 * <p><b>落盘复用既有事务</b>：打开时调 {@link INavBarController#enterReorderMode()}，
 * 关闭时调 {@link INavBarController#exitReorderMode(boolean)}——那是 Dock 槽位本来就有的事务
 * （改动攒内存、退出时一次 {@code commit()}）。本类不碰存储，「熄火即断电」不需要第二份实现。
 *
 * <p><b>零新增资源</b>：颜色取 {@link PageTextPalette} 与 {@code ToolboxTileColors} 的既有令牌，
 * 圆角与内边距取 {@link PagePanelStyle}，不新增 {@code colors.xml} / {@code dimens.xml} 条目。
 */
public final class SlotReorderDialog {

    /** 对话框内容的唯一持有者：所有按键都落到它的方法上。 */
    private final Activity host;
    private final INavBarController slots;
    private final SlotReorderDialogState state;

    private Dialog dialog;

    /** 每行的视图（下标与控制器槽位一一对应）。 */
    private final TextView[] rows;
    private final TextView statusView;

    /**
     * 建一个对话框（未显示）。
     *
     * @param host  宿主 Activity
     * @param slots 槽位数据来源；null 时构造出来的对话框不可用
     */
    public SlotReorderDialog(Activity host, INavBarController slots) {
        this.host = host;
        this.slots = slots;
        int count = slots == null ? 0 : Math.max(0, slots.slotCount());
        this.state = new SlotReorderDialogState(count);
        this.rows = new TextView[count];
        this.statusView = host == null ? null : new TextView(host);
    }

    private LinearLayout rootPanel;

    /**
     * 打开对话框。
     *
     * <p>打开时进控制器的重排模式（记一次回滚快照），关闭时按用户的选择提交或回滚。
     *
     * @return true 表示确实显示了出来
     */
    public boolean show() {
        if (host == null || slots == null || host.isFinishing() || dialog != null) {
            return false;
        }
        slots.enterReorderMode();
        LinearLayout content = buildContent();
        dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        dialog.setCancelable(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                finish(false);
            }
        });
        Dialog configured = dialog;
        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface d, int keyCode, KeyEvent event) {
                if (event.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                return handleKey(keyCode);
            }
        });
        applyWindow(configured);
        configured.show();
        render();
        return true;
    }

    /** 关闭对话框（幂等）；外部要收掉它时调这个并传 save。 */
    public void dismiss(boolean save) {
        finish(save);
    }

    /** 当前是否显示着。 */
    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    /** 当前选中格（供宿主与单测核对）。 */
    public int selected() {
        return state.selected();
    }

    // ---------------- 按键 ----------------

    /**
     * 处理一个键。
     *
     * @param keyCode {@code KeyEvent.KEYCODE_*} 之一
     * @return true 表示本对话框已消费
     */
    boolean handleKey(int keyCode) {
        String current = currentType();
        int action = state.onKey(mapKey(keyCode), current, allowed());
        switch (action) {
            case SlotReorderDialogState.ACTION_CONTENT:
                applyPending();
                return true;
            case SlotReorderDialogState.ACTION_COMMIT:
                finish(true);
                return true;
            case SlotReorderDialogState.ACTION_CANCEL:
                finish(false);
                return true;
            case SlotReorderDialogState.ACTION_SELECTION:
                render();
                return true;
            default:
                return consumeMenuKey(keyCode);
        }
    }

    /** 菜单键换位（状态机里没有这一档：它改的是控制器上的顺序，不属于「选中与类型」）。 */
    private boolean consumeMenuKey(int keyCode) {
        if (keyCode != KeyEvent.KEYCODE_MENU) {
            return false;
        }
        int target = state.moveTarget(1);
        if (target < 0) {
            return true;                    // 已在最后一格：吃掉按键，不来回弹
        }
        slots.moveSlot(state.selected(), target);
        state.followMove(target);
        render();
        return true;
    }

    /** 上下键算出来的新类型写进控制器。 */
    private void applyPending() {
        String next = state.consumePendingType();
        if (next != null && slots.setSlotType(state.selected(), next)) {
            render();
            return;
        }
        render();                           // 被规则拦下也要重画一次，让状态行说清原因
    }

    /** 当前选中格的类型；没有选中返回 null。 */
    private String currentType() {
        return slots == null ? null : slots.typeAt(state.selected());
    }

    /** 类型上限的唯一来源是控制器，本类不复制规则。 */
    private SlotReorderDialogState.Allowed allowed() {
        return new SlotReorderDialogState.Allowed() {
            @Override
            public boolean canAdd(String type) {
                return slots != null && slots.canAdd(type);
            }
        };
    }

    /** 平台的键码 → 本状态的四个名字（映射只写这一处）。 */
    private static int mapKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return SlotReorderDialogState.KeyCodes.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return SlotReorderDialogState.KeyCodes.RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP:
                return SlotReorderDialogState.KeyCodes.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return SlotReorderDialogState.KeyCodes.DOWN;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return SlotReorderDialogState.KeyCodes.CONFIRM;
            case KeyEvent.KEYCODE_BACK:
                return SlotReorderDialogState.KeyCodes.BACK;
            default:
                return 0;
        }
    }

    /** 收尾：退出控制器的重排模式（提交或回滚），关对话框。 */
    private void finish(boolean save) {
        if (slots != null) {
            slots.exitReorderMode(save);
        }
        Dialog closing = dialog;
        dialog = null;
        if (closing != null && closing.isShowing()) {
            try {
                closing.dismiss();
            } catch (RuntimeException ignored) {
                // 宿主已销毁：窗口令牌失效时 dismiss 会抛，忽略
            }
        }
    }

    // ---------------- 版面 ----------------

    /**
     * 内容：标题 + 四行槽位 + 状态行 + 按键提示。
     *
     * <p><b>每行都是可聚焦的 {@code TextView}</b>：触摸点一下等于选中，方向键走链时也停得住。
     * 用 {@link FocusChain} 串起来，回绕与首尾闭合交给它（本类不重写焦点链条）。
     *
     * 6 格（{@code DockLayoutSettings.MAX_COUNT}）× 48dp + 行距 + 标题 + 提示 + 状态行
     * ≈ 490dp，装不进 384dp 屏——底下 2~3 格会被裁到屏外，用户既点不到也滚不到。
     * 现在标题 / 提示 / 状态行常驻，只有槽位行那一块滚（见 {@link #rowsScroll()}）。
     */
    private LinearLayout buildContent() {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Math.max(0, PagePanelStyle.panelPaddingPx(host.getResources()));
        int vertical = Math.max(0, PagePanelStyle.pageInsetVerticalPx(host.getResources()));
        root.setPadding(side, vertical, side, vertical);
        //
        // 改前这一块**什么都没铺**，底是窗口那块 `ColorDrawable(R.color.bg)`
        // （#FF0F0F23，alpha 100%，不分日夜档）——一块深蓝黑实色板，
        // 没有模糊底 / 折射 / 发丝边 / 顶高光，
        // 而且日间档下它是深底、内容层却按 `PageTextPalette` 刷成深字（深底深字）。
        //
        // 身份是「浮层 / 面板」（§12B.1 第二行）：居中弹窗，底下是桌面，
        // 因此走 `applyOpaqueGlassPanel`——不透明规范底 + 玻璃三层，
        // 底与字终于**同档**。
        //
        // **页边距先设再铺底**：`applyOpaqueGlassPanel` 按面板自己的 padding
        // 内缩那一层不透明规范底（§12B.2 第 3 条那个坑）。
        root.setTag(R.id.tag_owns_background, Boolean.TRUE);
        LinearLayout.LayoutParams wrap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(titleView(), wrap);
        root.addView(rowsScroll());
        root.addView(hintView(), wrap);
        root.addView(statusHolder(), wrap);
        this.rootPanel = root;
        applyPalette(root);
        LocalTextBackdrop.applyFrostedGlass(root, PageNightMode.isNight(), false, null);
        FocusChain.link(root, null, null);
        return root;
    }

    /**
     * 槽位行那一块：有高度上限的 {@link MaxHeightScrollView}。
     *
     * <p><b>为什么要上限</b>：对话框窗口是高 {@code WRAP_CONTENT}，DecorView 拿到的是
     * {@code AT_MOST(屏高)}。普通 ScrollView 在这种父容器里会自己顶到屏高，然后
     * LinearLayout 把「标题 + 它 + 提示 + 状态行」加总时超出的部分被<b>直接裁掉</b>——
     * 下面那两行提示用户永远看不到，也滚不出来。所以上限必须显式给，口径与
     * {@code quick_menu} 同一套（{@link MaxHeightMeasure}）。
     *
     * <p>上限取屏高的 5/8：384dp 档约 240dp（4 行多一点可见，剩下的滚），600dp 档约 375dp
     * （6 格全放得下时 {@code MaxHeightMeasure} 不会把容器压矮，保持内容高度）。
     *
     * <p>{@code focusable=false}：滚动容器一旦自己可聚焦，方向键会停死在它身上
     * （见 {@link FocusChain} 对 ScrollView 的处理）。行是动态 addView 的，链条由
     * {@link FocusChain} 跨容器串起来，不靠几何搜索。
     */
    private MaxHeightScrollView rowsScroll() {
        MaxHeightScrollView scroll = new MaxHeightScrollView(host);
        scroll.setMaxHeight(Math.max(0,
                host.getResources().getDisplayMetrics().heightPixels * LIST_HEIGHT_NUM / LIST_HEIGHT_DEN));
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < rows.length; i++) {
            rows[i] = rowView(i);
            box.addView(rows[i]);
        }
        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    /**
     * 标题行：说清这一层是「底栏重排」。
     *
     * 字必须同档（改前写死 {@code R.color.fg}，日间档就是近白字压白底）。
     */
    private TextView titleView() {
        TextView title = new TextView(host);
        title.setText(R.string.slot_reorder_title);
        title.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_PRIMARY,
                PageNightMode.isNight()));
        title.setTextSize(18f);
        title.setPadding(0, 0, 0, pad(PagePanelStyle.rowGapPx(host.getResources())));
        return title;
    }

    /**
     * 单行槽位：可聚焦、点一下选中。
     *
     */
    private TextView rowView(final int index) {
        TextView row = new TextView(host);
        row.setFocusable(true);
        row.setClickable(true);
        row.setSingleLine(true);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_PRIMARY,
                PageNightMode.isNight()));
        row.setTextSize(16f);
        row.setPadding(pad(PagePanelStyle.panelPaddingPx(host.getResources())), 0,
                pad(PagePanelStyle.panelPaddingPx(host.getResources())), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                PagePanelStyle.rowHeightPx(host.getResources()));
        lp.topMargin = pad(PagePanelStyle.rowGapPx(host.getResources()));
        row.setLayoutParams(lp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (state.select(index) == SlotReorderDialogState.ACTION_SELECTION) {
                    render();
                }
            }
        });
        return row;
    }

    /**
     * 按键提示：四句与 {@link #handleKey} 的分支逐条对应，不写做不到的事。
     *
     * 那是「深底浅字」体系的令牌，不分档）。
     */
    private TextView hintView() {
        TextView hint = new TextView(host);
        hint.setText(R.string.slot_reorder_hint);
        hint.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_MUTED,
                PageNightMode.isNight()));
        hint.setTextSize(12f);
        hint.setPadding(0, pad(PagePanelStyle.rowGapPx(host.getResources())), 0, 0);
        return hint;
    }

    /**
     * 状态行：每次操作后给一句读数，别让用户猜按键有没有生效。
     *
     */
    private View statusHolder() {
        statusView.setTextColor(PageTextPalette.roleInk(host, PageTextPalette.ROLE_MUTED,
                PageNightMode.isNight()));
        statusView.setTextSize(13f);
        statusView.setPadding(0, pad(PagePanelStyle.rowGapPx(host.getResources())), 0, 0);
        return statusView;
    }

    /**
     * 把当前状态刷到界面上（唯一的渲染入口）。
     *
     * （焦点环是<b>纯黑</b>），那是日间档那一支；夜间档在纯黑规范底上，
     * 一圈纯黑焦点环等于看不见（§6.2：日间纯黑 / 夜间纯白）。
     * 现在按档取：日间 {@code bg_item_focused}、夜间 {@code bg_item_focused_night}，
     * 与 {@code desktop/QuickMenuView#applyFocusBackground} 同一口径。
     */
    private void render() {
        if (slots == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        int focusedRes = night ? R.drawable.bg_item_focused_night : R.drawable.bg_item_focused;
        int normalRes = night ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector;
        int primaryInk = SoftGlassScheme.color(host.getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY,
                night ? 1 : 0);
        int selected = state.selected();
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] == null) {
                continue;
            }
            rows[i].setText(String.valueOf(i + 1) + " · " + labelOf(slots.typeAt(i)));
            rows[i].setAlpha(1f);
            rows[i].setBackgroundResource(i == selected ? focusedRes : normalRes);
            rows[i].setSelected(i == selected);
            rows[i].setTextColor(primaryInk);
        }
        if (statusView != null) {
            statusView.setText(host.getString(R.string.slot_reorder_status,
                    Math.max(0, selected) + 1, rows.length));
        }
        if (rootPanel != null && rootPanel.getWidth() > 0) {
            BlurGlassPanel.applyFrostedInk(rootPanel, night);
        }
    }

    /** 类型 → 中文名；未知类型显示「动作」，不吞掉信息。 */
    private String labelOf(String type) {
        if (INavBarController.SLOT_TYPE_CLOCK.equals(type)) {
            return host.getString(R.string.designer_dock_type_clock);
        }
        if (INavBarController.SLOT_TYPE_LYRIC.equals(type)) {
            return host.getString(R.string.designer_dock_type_lyric);
        }
        if (INavBarController.SLOT_TYPE_MEDIA.equals(type)) {
            return host.getString(R.string.designer_dock_type_media);
        }
        if (INavBarController.SLOT_TYPE_CLIMATE.equals(type)) {
            return host.getString(R.string.designer_dock_type_climate);
        }
        if (INavBarController.SLOT_TYPE_FAN.equals(type)) {
            return host.getString(R.string.designer_dock_type_fan);
        }
        if (INavBarController.SLOT_TYPE_ICON.equals(type)) {
            return host.getString(R.string.designer_dock_type_icon);
        }
        if (INavBarController.SLOT_TYPE_SEPARATOR.equals(type)) {
            return host.getString(R.string.designer_dock_type_separator);
        }
        if (INavBarController.SLOT_TYPE_EMPTY.equals(type)) {
            return host.getString(R.string.designer_dock_type_empty);
        }
        return host.getString(R.string.designer_dock_type_action);
    }

    /**
     * 窗口：铺满屏宽的居中卡片 + 半透明遮罩。
     *
     * {@code bg} = <b>#FF0F0F23，alpha 100%</b>，而且**不分日夜档**。
     * 整个弹窗是一块<b>深蓝黑实色板</b>：没有模糊底、没有折射、没有发丝边、没有顶高光。
     * 而且日间档下它是深底，而内容层按 {@code PageTextPalette} 刷成了深字——
     * 那是「深底深字」，读不出来。
     *
     * <p>现在：窗口底改<b>透明</b>，底由内容根走
     * {@link PagePanelStyle#applyOpaqueGlassPanel}（不透明规范底 + 玻璃三层），
     * 与 {@code ui/PageOverlay} 那些浮层页同一支。底与字于是**同档**。
     */
    private void applyWindow(Dialog target) {
        Window window = target.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0.55f);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setLayout(WINDOW_WIDTH_RATIO_NUM * host.getResources().getDisplayMetrics().widthPixels
                / WINDOW_WIDTH_RATIO_DEN, WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.CENTER);
    }

    /** 对话框宽度占屏宽的比例分子 / 分母（4/5：四行文字排得开，又不至于铺满）。 */
    private static final int WINDOW_WIDTH_RATIO_NUM = 4;
    private static final int WINDOW_WIDTH_RATIO_DEN = 5;

    /**
     * 槽位行滚动区的上限占屏高的比例（5/8）。
     *
     * <p>剩下的 3/8 要留给标题、按键提示、状态行与内边距；给出上限而不是让 ScrollView
     * 自己撑，是因为 {@code WRAP_CONTENT} 对话框里它会先吃满屏高，把提示行挤出可视区。
     */
    private static final int LIST_HEIGHT_NUM = 5;
    private static final int LIST_HEIGHT_DEN = 8;

    /** 日夜档：与全屏页同一个判定入口，不自己判时钟。 */
    private void applyPalette(View root) {
        PageTextPalette.apply(root, PageNightMode.isNight());
    }

    /** 负值兜底：资源缺失时 {@code PagePanelStyle} 会给 0，这里只防负数算成负内边距。 */
    private static int pad(int px) {
        return Math.max(0, px);
    }
}
