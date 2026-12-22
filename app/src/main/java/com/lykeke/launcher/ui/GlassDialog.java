package com.lykeke.launcher.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.List;

/**
 *
 * <p><b>为什么不用系统 {@code AlertDialog}</b>：系统对话框是<b>系统窗口</b>——
 * 它的底是系统主题画的实色板，<b>跟本工程的玻璃材质没有任何关系</b>。
 * 于是屏幕上会同时出现三种东西：
 * <ol>
 *   <li>桌面卡片 / Dock：近透明玻璃（能看见底下的车）；</li>
 *   <li>确认框 / 分享预览：<b>一块实色系统板</b>。</li>
 * </ol>
 * 用户点名的第 2 条就是「二级窗口要跟 Dock 同一种玻璃」——
 * 系统对话框属于这一类，因此本类把它换掉。
 *
 * （确认框 3 处 + 选项表 3 处），本类因此多了一支
 * {@link #showItems}（一列可选项）。
 *
 * <p><b>焦点链</b>：系统对话框的按钮天然可获焦、方向键上下走；
 * 本类<b>自己钉</b>这一条——两枚按钮各自可获焦，
 * <b>LEFT / RIGHT</b> 在它们之间走（两枚按钮并排，与系统 {@code AlertDialog} 的行为一致），
 * BACK 等同「取消」（与系统对话框同一语义）。
 * 触摸路径与方向键路径两条都通（项目约定 §11）。
 *
 * <p><b>选项表那一条走的是 UP / DOWN</b>：{@link #showItems} 造的是一列行，
 * 行与行之间是上下走（与系统 {@code setItems} 的行为一致）。
 * 两种形态的按键方向不同，是<b>形态决定的</b>，不是实现不一致。
 *
 * <p><b>安全的那一枚在左边</b>：清空不可逆，安全的那个必须是默认落点——
 * 与 {@code music/RecentClearAction} 原先的口径一致。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包 / {@code R}，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public final class GlassDialog {

    /** 按钮最小高度（dp）：与全站可聚焦行同档（§5 的 48dp 下限，取 48）。 */
    private static final int BUTTON_HEIGHT_DP = 48;

    /** 浮层宽度占屏宽的比例。 */
    private static final float WIDTH_RATIO = 0.62f;

    /** 浮层内边距（dp）。 */
    private static final int PADDING_DP = 16;

    /** 两枚按钮之间的间距（dp）。 */
    private static final int BUTTON_GAP_DP = 8;

    private final Activity host;
    private Dialog dialog;

    public GlassDialog(Activity host) {
        this.host = host;
    }

    /**
     * 弹一个带标题、正文与两枚按钮的玻璃浮层。
     *
     * @param title    标题（可为 null）
     * @param message  正文（可为 null）
     * @param negative 左按钮文案（取消 / 安全的那一枚）
     * @param positive 右按钮文案（执行的那一枚）；为 null 时只画左按钮
     * @param onPositive 右按钮按下时做什么；可为 null
     */
    public void show(CharSequence title, CharSequence message,
                     CharSequence negative, CharSequence positive,
                     final Runnable onPositive) {
        if (host == null || host.isFinishing()) {
            return;
        }
        boolean night = PageNightMode.mode() == 1;
        LinearLayout card = buildCard(night);
        FrameLayout shell = buildShell(card);

        addTitle(card, title, night);
        addMessage(card, message, night);

        LinearLayout buttons = new LinearLayout(host);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        int top = dp(16);
        buttons.setPadding(0, top, 0, 0);
        if (negative != null && negative.length() > 0) {
            buttons.addView(button(negative, night, false, new Runnable() {
                @Override
                public void run() {
                    dismiss();
                }
            }));
        }
        if (positive != null && positive.length() > 0) {
            View spacer = new View(host);
            buttons.addView(spacer, new LinearLayout.LayoutParams(dp(BUTTON_GAP_DP), 1));
            buttons.addView(button(positive, night, true, new Runnable() {
                @Override
                public void run() {
                    dismiss();
                    if (onPositive != null) {
                        onPositive.run();
                    }
                }
            }));
        }
        card.addView(buttons);

        // 焦点落在「取消」那一枚：清空不可逆，安全的那个是默认落点。
        View first = buttons.getChildCount() > 0 ? buttons.getChildAt(0) : null;
        showCard(shell, card, first);
    }

    /**
     *
     * <p><b>为什么要有这一支</b>：本工程原先有六处系统 {@code AlertDialog}，
     * 形态分两种——<b>确认框</b>（标题 + 正文 + 两枚按钮）与
     * <b>选项表</b>（标题 + 一列可选项 + 一枚取消）。
     * 前者走 {@link #show} 就够了；后者需要「一列可获焦的行」，
     * 系统 {@code setItems(...)} 给的那份不能直接搬——它是系统窗口、实色底。
     *
     * <p><b>焦点链自己钉</b>：每一行是一个可获焦的 {@code TextView}，
     * <b>UP / DOWN</b> 在行与行之间走（与系统 {@code setItems} 的行为一致），
     * 焦点落在<b>第一行</b>——系统的选择表也是从第一项起。
     *
     * <p><b>「取消」是唯一的一枚按钮</b>：选项表里选一项就是执行，
     * 没有「执行 / 取消」两枚之分；因此<b>不设</b>「执行」那枚按钮，
     * 也就不存在「哪一枚是默认焦点」的问题。
     *
     * @param title        标题（可为 null）
     * @param items        选项文案；null 或空表时什么都不弹
     * @param onPick       选中第几项时做什么；可为 null
     * @param cancelButton true 表示在选项下面**另加**一枚「取消」按钮；
     *                     false 表示选项表里**自带**「取消」那一行（不另加按钮）
     */
    public void showItems(CharSequence title, List<CharSequence> items,
                          final ItemPick onPick, boolean cancelButton) {
        if (host == null || host.isFinishing() || items == null || items.isEmpty()) {
            return;
        }
        boolean night = PageNightMode.mode() == 1;
        LinearLayout card = buildCard(night);
        FrameLayout shell = buildShell(card);

        addTitle(card, title, night);

        LinearLayout rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        int top = dp(8);
        rows.setPadding(0, top, 0, 0);
        for (int i = 0; i < items.size(); i++) {
            rows.addView(itemRow(items.get(i), night, i, onPick));
        }
        card.addView(rows);

        if (cancelButton) {
            LinearLayout buttons = new LinearLayout(host);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            buttons.setGravity(Gravity.END);
            int gap = dp(16);
            buttons.setPadding(0, gap, 0, 0);
            buttons.addView(button(host.getString(R.string.cancel), night, false,
                    new Runnable() {
                        @Override
                        public void run() {
                            dismiss();
                        }
                    }));
            card.addView(buttons);
        }

        // 焦点落在**第一行**（与系统选择表同一口径：从第一项起）。
        View firstRow = rows.getChildCount() > 0 ? rows.getChildAt(0) : null;
        showCard(shell, card, firstRow);
    }

    /** 选中一项时做什么（下标从 0 起）。 */
    public interface ItemPick {

        /**
         * 用户选了第 {@code index} 项。
         *
         * @param index 下标（0 起）
         */
        void onItemPicked(int index);
    }

    /**
     * 一枚可获焦的选项行：底是焦点底、字是主文字档。
     *
     * <p><b>为什么行底用焦点底</b>：选项行是<b>可获焦</b>的（方向键要能在行间走），
     * 焦点框是它唯一的「现在选中哪一行」的信号——与全站可聚焦行同一套
     * （{@code bg_item_selector} / {@code bg_item_selector_night}）。
     *
     * <p><b>为什么不设 {@code setFocusableInTouchMode}</b>（早期迭代的口径）：
     * 平台 {@code View.onTouchEvent(ACTION_UP)} 会先判
     * {@code if (isFocusable() && isFocusableInTouchMode() && !isFocused())}
     * ——一个「又可点又触摸态可获焦」的控件，
     * 手指第一下<b>只会把触摸态焦点抢过来、{@code performClick()} 被整个跳过</b>。
     * 实测症状就是「点一下没反应，得点两下」。
     * 因此这里<b>只设 {@code setFocusable(true)}</b>；
     * 「触摸模式下拿不到焦点」改用 {@code requestFocusFromTouch()}
     * （它先退出 touch mode 再请求）——与本类 {@code button()} 那一支同一做法。
     */
    private View itemRow(CharSequence text, boolean night, final int index,
                         final ItemPick onPick) {
        TextView row = new TextView(host);
        row.setText(text);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setTextColor(SoftGlassScheme.color(host.getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
        row.setBackgroundResource(night
                ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector);
        int pad = dp(12);
        row.setPadding(pad, dp(10), pad, dp(10));
        row.setFocusable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (onPick != null) {
                    onPick.onItemPicked(index);
                }
            }
        });
        return row;
    }

    /**
     * 玻璃卡面本体：<b>规范底 + 玻璃三层</b>（界面规范.md §12B.1「浮层 / 面板」那一档）。
     *
     *
     * <p><b>为什么必须改</b>：本浮层里装的是<b>正文</b>（重置清单、删除说明、视频提示），
     * 读字是它的全部价值。而 {@code applyFloating} 那一档是<b>近透明</b>的
     * （MAIN 区 ≤25.1%），底下的页面文字会<b>透上来</b>与正文叠在一起。
     * 正文压底 13.29:1，读得清）；换成近透明玻璃之后，正文与底下页面的清单行
     * <b>互相叠字</b>——「会重置：桌面版式、底栏与悬浮 Dock…」那几行
     * 压在底下那一页的清单文字上，两行字混成一片。
     *
     * <p><b>规范怎么说</b>：界面规范.md §12B.1 的三分法里，
     * <b>「浮层 / 面板」（居中弹层、悬浮面板、弹出的选择板）</b>这一档的落点写得很死——
     * <b>不透明规范底 + 玻璃三层</b>（{@code sg_page_bg_day} / {@code sg_page_bg_night}）
     * 压边缘折射 / 高光 / 厚度与 1dp 发丝边；
     * 「可读性由规范底保证，不靠壁纸明暗」。
     * 整页玻璃那一档（{@code PageGlassSurface.apply}）是给<b>独立成屏</b>用的，
     * 它近透明是因为「页内文字按实测面亮度挑墨色」（§12B.3）——
     * 本浮层不适用那套：它的底不是壁纸，是<b>底下那一屏</b>。
     *
     * <p><b>换底之后玻璃感还在</b>：折射带 / 顶高光 / 厚度 / 发丝边都还在，
     * 只是不再透出底下的画面——这正是「规范底 + 玻璃三层」那一档的形态
     * （与 {@code desktop/QuickMenuView}、{@code desktop/DesignerPickerPanel}、
     * {@code floatball/OverlayDialog} 同一套）。
     *
     * <p><b>不新增色值</b>：规范底取既有 {@code sg_page_bg_day} / {@code sg_page_bg_night}，
     * 玻璃三层由 {@code PagePanelStyle} 内部按既有令牌取。
     */
    private LinearLayout buildCard(final boolean night) {
        final LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(PADDING_DP);
        card.setPadding(pad, pad, pad, pad);
        LocalTextBackdrop.applyBlurGlass(card, night, false, new Runnable() {
            @Override
            public void run() {
                adaptCardInks(card, night);
            }
        });
        return card;
    }

    private static void adaptCardInks(ViewGroup container, boolean night) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof Button) {
                if (!Boolean.TRUE.equals(child.getTag(R.id.tag_owns_background))) {
                    BlurGlassPanel.adaptText((TextView) child, night);
                }
                continue;
            }
            if (child instanceof TextView) {
                BlurGlassPanel.adaptText((TextView) child, night);
            } else if (child instanceof ViewGroup) {
                adaptCardInks((ViewGroup) child, night);
            }
        }
    }

    /** 外壳：透明 + 一块只压浮层背后那一层的遮罩 + 浮层卡片本体。 */
    private FrameLayout buildShell(View card) {
        FrameLayout shell = new FrameLayout(host);
        shell.setBackgroundColor(Color.TRANSPARENT);
        // 遮罩只压浮层背后那一层，不铺满整屏
        shell.addView(dimBehind(card), dimParams(card));
        shell.addView(card, cardParams());
        return shell;
    }

    /** 标题行（20sp 主文字档）。 */
    private void addTitle(LinearLayout card, CharSequence title, boolean night) {
        if (title == null || title.length() == 0) {
            return;
        }
        TextView titleView = new TextView(host);
        titleView.setText(title);
        titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f);
        titleView.setGravity(Gravity.START);
        titleView.setTextColor(SoftGlassScheme.color(host.getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
        card.addView(titleView);
    }

    /** 正文行（16sp 次文字档）。 */
    private void addMessage(LinearLayout card, CharSequence message, boolean night) {
        if (message == null || message.length() == 0) {
            return;
        }
        TextView messageView = new TextView(host);
        messageView.setText(message);
        messageView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f);
        messageView.setGravity(Gravity.START);
        int top = dp(8);
        messageView.setPadding(0, top, 0, top);
        messageView.setTextColor(SoftGlassScheme.color(host.getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, night ? 1 : 0));
        card.addView(messageView);
    }

    /**
     * 把卡片挂到窗口上，并把焦点落在 {@code focusTarget}。
     *
     * @param shell       外壳
     * @param card        浮层卡片
     * @param focusTarget 焦点落点；null 时不抢焦点
     */
    private void showCard(FrameLayout shell, View card, View focusTarget) {
        dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(shell);
        dialog.setCancelable(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                dialog = null;
            }
        });
        // BACK 走取消（与系统 AlertDialog 同一语义）
        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface d, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    dismiss();
                    return true;
                }
                return false;
            }
        });
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.30f);
            // Dialog 窗口默认带一层不透明的 {@code windowBackground}（主题里的 @color/bg），
            // 它会把整个浮层窗口填成一块实色板——于是「玻璃浮层」读作「一块深色板」。
            // 这里把它清成透明，玻璃与遮罩才看得见。
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
        }
        dialog.show();
        // 要单独订阅一次全局焦点回调，液态玻璃的移动高光才跟着弹层里的焦点走。
        if (window != null) {
            GlassFocusGlow.watch(window.getDecorView());
            GlassFocusGlow.refresh(window.getDecorView());
        }
        // touch mode，普通 requestFocus() 对没开 touchFocus 的按钮一律返回 false；
        // 而 requestFocusFromTouch() 会先退出 touch mode 再请求，于是不必再给按钮
        // 加 touchFocus（加了会把它变成点不动的可点条目，见 button() 那段注释）。
        //
        // `dialog.show()` 那一刻窗口还没量过尺寸、装饰视图还没挂上去，
        // 这时 requestFocus 找不到「能持有焦点的窗口」——请求被丢掉，
        // 焦点留在宿主那棵树里（弹层里的按钮一个都没获焦）。
        // 实测（API 19 / 1280×768）：改前打开弹层后 dump 里 **0 个获焦节点**，
        // 按一次 DOWN 焦点才落到「不重置」那一枚上。
        // 现在 post 一帧再请求：布局回来，窗口就位，焦点落得进去。
        //
        // **还要带一次兜底**：API 19 上 `requestFocusFromTouch()` 对**按钮**会返回 false
        // （按钮默认不是 focusable-in-touch-mode，而那一支的语义就是「先退 touch mode」，
        // 退不了就不给焦点）。所以它不成时改走普通 `requestFocus()`——
        // 那时窗口已经不在 touch mode 里（刚 post 完一帧），普通请求就够。
        // 两条都不成才算「焦点没落上」，如实记，不假装成功。
        if (focusTarget != null) {
            final View target = focusTarget;
            target.post(new Runnable() {
                @Override
                public void run() {
                    if (!target.requestFocusFromTouch()) {
                        target.requestFocus();
                    }
                }
            });
        }
    }

    /** 收起浮层（幂等）。 */
    public void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    /** 浮层是否开着。 */
    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    /**
     * 一枚按钮：可获焦、焦点框走全站那一套。
     *
     * 改前两枚都是「玻璃面 + 一枚白字」，层级分不开
     * 不足正文 4.5:1；放大后两枚长得一模一样）。
     * 现在：
     * <ul>
     *   <li><b>主按钮</b>（执行的那一枚）= **实心墨色底 + 反白字**
     *       （日间黑底白字 / 夜间白底黑字）→ 对比度 **21:1**，远高于正文红线；</li>
     *   <li><b>次按钮</b>（取消 / 安全的那一枚）= **近透明底 + 1dp 墨色描边**
     *       + 主文字档 → §7「轻质感」那一档。</li>
     * </ul>
     * 配色全部走既有令牌（{@code sg_accent_*} / {@code sg_accent_soft_*} /
     * {@code sg_focus_ring_*} / {@code sg_focus_halo_*}），**不新增任何色值**。
     *
     * <p><b>为什么安全的那一枚必须是次要的</b>：清空不可逆，
     * 更显眼的那一枚必须是「执行」——这与本类类注释里「安全的那一枚在左边」
     * 是同一条口径。
     *
     * @param text     文案
     * @param night    夜间档
     * @param primary  true 表示「执行」那一枚（实心墨色底反相字）
     * @param action   按下时做什么
     */
    private Button button(CharSequence text, boolean night, boolean primary,
                          final Runnable action) {
        Button button = new Button(host);
        button.setText(text);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f);
        button.setAllCaps(false);
        button.setFocusable(true);
        // setOnClickListener）。设了 touchFocus 后手指第一下只抢焦点、performClick
        // 被跳过（framework：View.onTouchEvent 的 focusTaken 分支），确认弹窗点不动。
        // 落焦改走 show() 里的 requestFocusFromTouch()（它先退出 touch mode 再请求）。
        int mode = night ? 1 : 0;
        if (primary) {
            // 实心墨色底 + **反白字**（不是主文字档：主文字档在墨色底上就是隐形）。
            button.setTag(R.id.tag_owns_background, Boolean.TRUE);
            button.setBackgroundResource(night
                    ? R.drawable.bg_dialog_btn_primary_night : R.drawable.bg_dialog_btn_primary_day);
            button.setTextColor(SoftGlassScheme.color(host.getResources(),
                    SoftGlassScheme.ROLE_PAGE_BG, mode));
        } else {
            // 近透明底 + 1dp 描边 + 主文字档（按钮文案是可执行动作，不是说明文字）。
            button.setBackgroundResource(night
                    ? R.drawable.bg_dialog_btn_secondary_night : R.drawable.bg_dialog_btn_secondary_day);
            button.setTextColor(SoftGlassScheme.color(host.getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        }
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return button;
    }

    /** 浮层背后那一层的遮罩：只压浮层底下那块，不铺满整屏。 */
    private View dimBehind(View card) {
        View dim = new View(host);
        int base = host.getResources().getColor(R.color.overlay_scrim);
        dim.setBackgroundColor(CardGlassBackdrop.withAlpha(base, (base >>> 24) / 2));
        dim.setFocusable(false);
        dim.setFocusableInTouchMode(false);
        dim.setClickable(false);
        return dim;
    }

    /**
     * 遮罩与浮层卡片<b>同尺寸同位置</b>。
     *
     * <p><b>为什么不是 MATCH_PARENT</b>：铺满整屏的话，遮罩会把整个背景压暗，
     * 遮罩只压浮层背后那一块，页面以外的桌面原样透出。
     */
    private FrameLayout.LayoutParams dimParams(View card) {
        FrameLayout.LayoutParams cardLp = cardParams();
        return new FrameLayout.LayoutParams(cardLp.width, cardLp.height, Gravity.CENTER);
    }

    /** 浮层卡片的尺寸：宽 = 屏宽 × {@link #WIDTH_RATIO}，高自适应。 */
    private FrameLayout.LayoutParams cardParams() {
        int width = Math.round(host.getResources().getDisplayMetrics().widthPixels
                * WIDTH_RATIO);
        return new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
    }

    /** dp 折算成 px。 */
    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
