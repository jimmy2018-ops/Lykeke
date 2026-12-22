package com.lykeke.launcher.floatball;

import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <pre>
 *   ╭────────────────────────────╮  ← 磨砂玻璃卡（SoftGlassScheme 玻璃档）
 *   │ 微信                  ✕     │  ← 标题栏 48dp：应用名 + 自绘关闭图标
 *   │                            │
 *   │      ┌──────────────┐      │  ← 正文台面（卡片圆角 + 页根底色）
 *   │      │  活画面      │      │     活画面 / 小部件 / 空态三档共用这块
 *   │      │  或 小部件    │      │
 *   │      └──────────────┘      │
 *   │                            │
 *   ╰────────────────────────────╯
 *        [ 选小部件 ]               ← 底部操作区 48dp（一枚，按当前档位换文案）
 * </pre>
 *
 * 需要你安排重新做好排版设计，现在的设计不太合适，很难看」。当时那版的三个毛病：
 * <ol>
 *   <li><b>小部件被拉伸</b>：{@code OverlayWidgetPresenter} 把它以
 *       {@code MATCH_PARENT × MATCH_PARENT} 塞进正文，2×2 的数字时钟被拉成
 *       344×380dp，四周一圈死黑——这是「难看」的主因；</li>
 *   <li><b>窗壳是深色平板</b>：底恒为 {@code bg_drawer_panel}（{@code #F2131824}），
 *       标题栏、正文、按钮三段之间没有任何结构差异，看起来像一块黑板；</li>
 *   <li><b>空态像报错</b>：12dp 内边距 + 16sp 居中灰字，读起来是「出错了」，
 *       而不是「这里还没有东西」。</li>
 * </ol>
 *
 * <p><b>这一版怎么解决</b>：
 * <ul>
 *   <li><b>三段式</b>：标题栏 48dp（应用名 + 自绘叉）/ 正文台面（卡片圆角 + 不透明底）/
 *       底部操作区 48dp（强调底胶囊按钮）；</li>
 *   <li><b>小部件不拉伸</b>：按 {@code AppWidgetProviderInfo#minWidth/minHeight} 的自然尺寸
 *       放进台面并居中，放不下就<b>等比缩小</b>（绝不横向纵向各拉一次），
 *       窗高窗宽按内容自适应——见 {@link OverlayWidgetPresenter}；</li>
 *   <li><b>空态是「有意的空」</b>：一个自绘的加号圈 + 一句引导语，
 *       语气与错误态完全不同（错误态是 {@link LiveScreenPane} 的红/橙那一档）。</li>
 * </ul>
 *
 * <p><b>四态齐全</b>：默认 / 焦点 / 按下 / 不可用，全部由
 * {@link OverlayWindowChrome#actionBackground} 的 {@code StateListDrawable} 一次给全
 * （焦点态 = 2dp 焦点框 + 同色内侧底，§6 的 ≥3:1 硬指标）。
 *
 * <p><b>方向键路径</b>：正文（可聚焦时）→ 底部按钮 → 返回键关窗。
 *
 * <p><b>三件事的归属划清楚了</b>：
 * <ul>
 *   <li><b>本类</b>：窗口壳（三段式 / 关闭 / 拖动分流 / 返回键 / 方向键 / 按钮显隐）；</li>
 *   <li>{@link LiveScreenPane}：画面区与其四种状态（活画面 / 加载中 / 打不开 / 这台车不行）；</li>
 *   <li>{@code OverlayWindowWiring} + {@code OverlayWidgetPresenter}：建屏、注入、挂小部件、
 *       释放——本类一个都不碰，只把「用户点了选应用 / 选小部件 / 整屏打开」报上去。</li>
 * </ul>
 * 建屏逻辑与挂小部件逻辑<b>一行都没有新写在本类</b>。
 */
public class OverlayWindowView extends LinearLayout {

    /** 窗口操作出口。 */
    public interface Listener {

        /** 请求关闭这个窗口。 */
        void onCloseRequested();

        /**
         * 窗口被拖到了新位置。
         *
         * @param x 目标左上角 x（屏幕坐标，未夹取）
         * @param y 目标左上角 y
         */
        void onDrag(int x, int y);

        /** 拖动结束（松手）：宿主在这里落盘。 */
        void onDragFinished();

        /** 用户点了窗口内容 / 按了确认键（用于置顶）。 */
        void onActivated();

        /** 用户点了「选应用」：宿主去开既有的应用选择弹层。 */
        void onPickAppRequested();

        void onPickWidgetRequested();

        /** 用户点了状态层上的「整屏打开」：宿主把选中的应用整屏打开。 */
        void onOpenFullScreenRequested();
    }

    private final TextView titleView;
    private LiveScreenPane pane;
    /**
     *
     * <p>与 {@link #pane} 占同一个位置、同样的布局参数，<b>互斥显隐</b>：
     * 能建屏时露画面区，建不了屏时露这里。做成两块而不是一块切换，
     * 是为了让 {@link LiveScreenPane} 里的 {@code SurfaceView} 在挂小部件时不参与合成
     * （它是「打个洞让合成端贴帧」的控件，留着会盖住别人的视图）。
     */
    private FrameLayout widgetHost;
    /** 正文台面：三档正文共用的那一块容器（台面本身带底与圆角）。 */
    private final FrameLayout stage;
    /** 焦点框：压在台面之上，焦点落在正文时显出来。 */
    private OverlayWindowChrome.FocusRing focusRing;
    /** 空态标记（自绘的加号圈）：空态时显出来。 */
    private OverlayWindowChrome.EmptyMark emptyMark;
    /** 空态那句话。 */
    private TextView emptyText;
    /** 空态那一叠（标记在上、那句话在下）。 */
    private LinearLayout emptyStack;
    /** 底部操作区那一枚按钮（当前档位决定文案）。 */
    private final TextView actionButton;
    /** 自绘的关闭图标（叉）。 */
    private final OverlayWindowChrome.CloseIcon closeIcon;
    private Listener listener;
    /** 当前是哪一档：false = 活画面档（含它的四种状态），true = 第三方小部件档。 */
    private boolean widgetMode;
    /** 当前窗口左上角（屏幕坐标），由宿主在每次拖动前同步。 */
    private int originX;
    private int originY;
    private float downRawX;
    private float downRawY;
    private int dragStartX;
    private int dragStartY;
    private boolean dragging;
    /** 当前装的应用；没选时为 {@link OverlayWindowAppSlot#EMPTY}。 */
    private OverlayWindowAppSlot slot = OverlayWindowAppSlot.EMPTY;

    /**
     *
     * <p><b>为什么要在构造期就有一份</b>：构造函数里先建台面与按钮（那两处要按档取色），
     * 之后才调 {@link #setDayNightMode(int)} 刷一次。构造期这一份初值必须是<b>日间**
     * ——「未判定按日间」，冷启动第一帧不许先黑再闪白。
     */
    private int currentDayNightMode = DayNightHelper.MODE_DAY;

    public OverlayWindowView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        applyShellInsets();
        // 可获焦：方向键要能停到这个窗口上，返回键才有关闭的入口。
        //
        // 挂了 setOnClickListener（置顶），是可点条目。虽然本类重写了 onTouchEvent，
        // 但它在 ACTION_UP 且**没拖动**时 `return super.onTouchEvent(event)`，
        // 也就是照样落进 framework 那个 focusTaken 分支：第一下点只抢焦点、不触发点击。
        // 方控不受影响：focusable=true 就足以进焦点遍历；
        // 窗口内的「取应用」按钮另有自己的 touchFocus（见 buildActionButton）。
        setFocusable(true);
        setClickable(true);

        titleView = new TextView(context);
        closeIcon = new OverlayWindowChrome.CloseIcon(context);
        addView(buildTitleBar(context), new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                OverlayWindowChrome.dp(context, OverlayWindowChrome.TITLE_BAR_HEIGHT_DP)));

        stage = buildStage(context);
        addView(stage, stageParams(context));

        actionButton = buildActionButton(context);
        addView(actionButton, actionParams(context));

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onActivated();
                }
            }
        });
        setDayNightMode(DayNightHelper.MODE_DAY);
    }

    /**
     * 贴上窗壳内边距（§8.10.1 的 8dp 四边）。
     *
     * <p><b>为什么单独一个方法</b>：{@code View#setBackgroundResource} 会把内边距
     * <b>重置成背景图自带的 padding</b>。本工程的玻璃底 XML 没写 padding，于是每次换底
     * 24~32dp 死黑边」正是这条。构造函数与 {@link #setDayNightMode} 换底之后各调一次，
     * 保证「谁换底谁负责贴回来」，不靠调用顺序。
     */
    private void applyShellInsets() {
        int pad = OverlayWindowChrome.dp(getContext(), OverlayWindowChrome.SHELL_PADDING_DP);
        setPadding(pad, pad, pad, pad);
    }

    /**
     *
     * <p>台面自带底与圆角，<b>活画面 / 小部件 / 空态三档共用同一块</b>——
     * 三档的内边距与对齐因此天然一致（用户要「空态像有意的空」，
     * 前提是它与正常态长得一样，只是内容不同）。
     *
     * <p>拆成独立方法只为一件事：构造函数在 {@code 项目约定} §2 的单函数 50 行
     * 门槛里已经贴着线，台面这五块子视图再往里塞必然越界。
     *
     * @param context 任意 Context
     * @return 装好三档正文与焦点框的台面
     */
    private FrameLayout buildStage(Context context) {
        FrameLayout box = new FrameLayout(context);
        box.setBackground(OverlayWindowChrome.stageSurface(context.getResources(),
                currentDayNightMode));
        int stagePad = OverlayWindowChrome.dp(context, OverlayWindowChrome.STAGE_PADDING_DP);
        box.setPadding(stagePad, stagePad, stagePad, stagePad);

        // 建屏 / 注入 / 释放全交给装配层（本类不碰虚拟屏）。
        pane = new LiveScreenPane(context);
        OverlayWindowChrome.fillCentered(box, pane);
        attachPaneListener();

        widgetHost = new FrameLayout(context);
        OverlayWindowChrome.fillCentered(box, widgetHost);
        widgetHost.setVisibility(GONE);

        box.addView(buildEmptyStack(context), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        // 焦点框：压在台面最上面（正文的焦点提示）
        focusRing = new OverlayWindowChrome.FocusRing(context);
        OverlayWindowChrome.fillCentered(box, focusRing);
        focusRing.setVisibility(GONE);
        return box;
    }

    /**
     * 造空态那一叠（自绘的加号圈 + 一句引导语，竖着叠）。
     *
     * <p><b>为什么必须竖着叠</b>：标记与文案都居中放进同一个 FrameLayout 就会
     * 叠在一起——实测就是那个加号圈正好压在「在这儿」三个字上，看着像错版。
     *
     * <p><b>为什么文案不限宽度</b>：按内容收缩时 FrameLayout 里的
     * {@code WRAP_CONTENT} 会把长句压成一行几个字（实测只显示「点「」三个字）。
     * 这一句话要能整句读出来，所以随台面走。
     *
     * @param context 任意 Context
     * @return 空态那一叠（加号圈在上、那句话在下）
     */
    private LinearLayout buildEmptyStack(Context context) {
        emptyStack = new LinearLayout(context);
        emptyStack.setOrientation(LinearLayout.VERTICAL);
        emptyStack.setGravity(Gravity.CENTER);
        // 有小部件时由 setWidgetContentPresent 收起来。
        emptyStack.setVisibility(VISIBLE);

        emptyMark = new OverlayWindowChrome.EmptyMark(context);
        emptyStack.addView(emptyMark, new LinearLayout.LayoutParams(
                OverlayWindowChrome.dp(context, OverlayWindowChrome.EMPTY_MARK_DP),
                OverlayWindowChrome.dp(context, OverlayWindowChrome.EMPTY_MARK_DP)));

        emptyText = new TextView(context);
        emptyText.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setSingleLine(false);
        LinearLayout.LayoutParams emptyTextParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyTextParams.topMargin = OverlayWindowChrome.dp(context,
                OverlayWindowChrome.EMPTY_TEXT_GAP_DP);
        emptyStack.addView(emptyText, emptyTextParams);
        return emptyStack;
    }

    /**
     * 正文台面的布局参数：占满标题栏与底部操作区之间的全部高度。
     *
     * <p>拆出来只为一件事：构造函数在 {@code 项目约定} §2 的单函数 50 行门槛里已经贴着线，
     * 再往里塞画面区的四条事件转发必然越界。
     */
    private LayoutParams stageParams(Context context) {
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        params.topMargin = OverlayWindowChrome.dp(context, OverlayWindowChrome.SECTION_GAP_DP);
        return params;
    }

    /** 底部操作区的布局参数：48dp 高，与台面之间留 8dp。 */
    private LayoutParams actionParams(Context context) {
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                OverlayWindowChrome.dp(context, OverlayWindowChrome.ACTION_BAR_HEIGHT_DP));
        params.topMargin = OverlayWindowChrome.dp(context, OverlayWindowChrome.SECTION_GAP_DP);
        return params;
    }

    /**
     * 画面区 → 本类两条出口的转发（surface 生命周期走 {@link ScreenListener}，
     * 「整屏打开」走 {@link Listener}）。
     *
     * <p>同一份转发在 {@link #attachPaneListener()} 里装一次，换应用时不必重装。
     */
    private void attachPaneListener() {
        pane.setListener(new LiveScreenPane.Listener() {
            @Override
            public void onSurfaceReady(android.view.SurfaceHolder holder) {
                if (listener != null) {
                    listener.onActivated();
                }
                surfaceListener.onSurfaceReady(holder);
            }

            @Override
            public void onSurfaceGone() {
                surfaceListener.onSurfaceGone();
            }

            @Override
            public void onTouch(int action, float localX, float localY) {
                surfaceListener.onTouch(action, localX, localY);
            }

            @Override
            public void onOpenFullScreenRequested() {
                if (listener != null) {
                    listener.onActivated();
                    listener.onOpenFullScreenRequested();
                }
            }

            @Override
            public void onContentFocusChanged(boolean focused) {
                showFocusRing(focused);
            }
        });
    }

    /**
     * 画面区事件的二级出口（由装配层在 {@link #setScreenListener} 里装上）。
     *
     * <p>为什么不并进 {@link Listener}：那三件事（surface 就绪 / 没了 / 触摸）要拿
     * {@code SurfaceHolder} 与三档动作，属于<b>虚拟屏的生命周期</b>，不属于「窗口被用户怎么了」。
     * 混在一个接口里会让「关闭窗口」这种纯 UI 出口也拖着 {@code android.view.SurfaceHolder}。
     */
    public interface ScreenListener {

        /** Surface 就绪：交给虚拟屏。 */
        void onSurfaceReady(android.view.SurfaceHolder holder);

        /** Surface 没了：必须释放虚拟屏。 */
        void onSurfaceGone();

        /** 画面上的触摸。 */
        void onTouch(int action, float localX, float localY);
    }

    /** 空实现：没装装配层时（单测 / 预览）画面区的事件至少不会 NPE。 */
    private ScreenListener surfaceListener = new ScreenListener() {
        @Override
        public void onSurfaceReady(android.view.SurfaceHolder holder) {
        }

        @Override
        public void onSurfaceGone() {
        }

        @Override
        public void onTouch(int action, float localX, float localY) {
        }
    };

    /**
     * 标题栏：标题（占满剩余宽）+ 右侧一枚自绘的关闭叉。
     *
     * 标题文字不处理触摸，事件冒泡到窗口本身的分流里去判 slop。
     * 字号还跟正文同档，标题栏因此显得又挤又灰。
     */
    private View buildTitleBar(Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        titleView.setSingleLine(true);
        titleView.setFocusable(false);
        bar.addView(titleView, new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        closeIcon.setContentDescription(getResources().getString(R.string.overlay_window_close));
        closeIcon.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                requestClose();
            }
        });
        bar.addView(closeIcon, new LayoutParams(
                OverlayWindowChrome.dp(context, OverlayWindowChrome.CLOSE_ICON_DP),
                OverlayWindowChrome.dp(context, OverlayWindowChrome.CLOSE_ICON_DP)));
        return bar;
    }

    /**
     * 底部操作区那一枚按钮（唯一常驻的焦点落点，方向键的最后一条退路）。
     *
     * 但它们从来不会同时出现——两枚按钮占位不同、行高也不同，
     * 换档时按钮会跳位。现在合并成一枚，文案随档位换（「选应用」/「选小部件」），
     * 位置永远不动。
     */
    private TextView buildActionButton(Context context) {
        TextView button = new TextView(context);
        button.setText(R.string.overlay_window_pick_app);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setBackground(OverlayWindowChrome.actionBackground(context.getResources(),
                currentDayNightMode));
        button.setTextColor(OverlayWindowChrome.actionTextColors(context.getResources(),
                currentDayNightMode));
        button.setFocusable(true);
        // 有自己的 setClickable(true) + setOnClickListener，设了 touchFocus 手指点不动它
        // （根因见构造函数那段）。方控照旧：focusable=true 即可获焦。
        button.setClickable(true);
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener == null) {
                    return;
                }
                listener.onActivated();
                if (widgetMode) {
                    listener.onPickWidgetRequested();
                } else {
                    listener.onPickAppRequested();
                }
            }
        });
        return button;
    }

    /** 装配出口。 */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 装上画面区事件的出口（装配层用）。 */
    public void setScreenListener(ScreenListener screenListener) {
        this.surfaceListener = screenListener == null ? new ScreenListener() {
            @Override
            public void onSurfaceReady(android.view.SurfaceHolder holder) {
            }

            @Override
            public void onSurfaceGone() {
            }

            @Override
            public void onTouch(int action, float localX, float localY) {
            }
        } : screenListener;
    }

    /**
     * 换窗里那块画面区要显示的应用。
     *
     * <p>这里只改标题与「是否已选」的判定；<b>真正的建屏与起应用由装配层做</b>
     * （它才知道虚拟屏、触摸注入与释放）。窗里此刻的四种状态由
     * {@link #showLive(boolean)} / {@link #showUnavailable(CharSequence, boolean)}
     * 三条出口切换，本方法<b>不</b>擅自把状态改掉——否则「建屏失败」会被一次刷新盖回「加载中」。
     *
     * @param slot 目标应用；null / 空槽位表示「还没选」
     */
    public void setApp(OverlayWindowAppSlot slot) {
        this.slot = slot == null ? OverlayWindowAppSlot.EMPTY : slot;
        // 标题跟内容走：写着「浮动窗口」而里头放着微信，用户没法说清关的是哪个
        titleView.setText(this.slot.isEmpty()
                ? getResources().getString(R.string.overlay_window_title)
                : this.slot.displayName());
        if (this.slot.isEmpty()) {
            pane.showUnavailable(getResources().getString(R.string.overlay_window_empty_hint), false);
        }
    }

    /** 画面在跑：露出真画面，并按能不能点决定「只能看」徽标。 */
    public void showLive(boolean touchable) {
        pane.showLive(touchable);
        hideEmpty();
    }

    /** 画面跑不起来：显示一句人话原因，按需亮出「整屏打开」。 */
    public void showUnavailable(CharSequence reason, boolean retryable) {
        pane.showUnavailable(reason, retryable);
        hideEmpty();
    }

    /** 正在换应用 / 首帧还没出来。 */
    public void showLoading() {
        pane.showLoading();
        hideEmpty();
    }


    /**
     * 切到「挂第三方小部件」这一档：正文换成小部件落点，底部按钮换成「选小部件」。
     *
     * <p><b>为什么由装配层切而不是本类自己判</b>：档位判定要用能力门、系统版本与平台签名，
     * 那三样都在装配层手里（{@code LiveScreenPresenter}）。本类只认一句
     * 「现在该显示哪种正文」，<b>不读版本、不碰签名</b>。
     *
     * @return 小部件视图该往哪儿加（装配层拿它建 {@code AppWidgetHostView}）
     */
    public FrameLayout enterWidgetMode() {
        widgetMode = true;
        pane.setVisibility(GONE);
        widgetHost.setVisibility(VISIBLE);
        actionButton.setText(R.string.overlay_window_pick_widget);
        hideEmpty();
        return widgetHost;
    }

    /**
     *
     * <p><b>为什么要真禁用而不是「点了没反应」</b>：小部件这一档在<b>能力门不放行</b>
     * 时（没拿到 {@code BIND_APPWIDGET}、平台签名缺失）根本挂不上，
     * 按钮留着可点，用户点了只会看到一句「挂不上」——那不是「不可用」，
     * 那是「有 bug」。正确做法是按钮<b>直接暗下去</b>，弱文字档，
     * 一眼看出这条路当前不通。
     *
     * @param enabled true 表示这一档现在能用
     */
    public void setActionEnabled(boolean enabled) {
        actionButton.setEnabled(enabled);
    }

    /** 此刻是不是「挂小部件」这一档（诊断与单测核对用）。 */
    public boolean isWidgetMode() {
        return widgetMode;
    }

    /** 「选小部件」按钮此刻是否亮着（本档唯一的入口，单测核对它真的可达）。 */
    public boolean pickWidgetShown() {
        return widgetMode && actionButton.getText()
                .equals(getResources().getString(R.string.overlay_window_pick_widget));
    }

    /** 「选应用」按钮此刻是否亮着（活画面档的入口；两档互斥）。 */
    public boolean pickAppShown() {
        return !widgetMode && actionButton.getText()
                .equals(getResources().getString(R.string.overlay_window_pick_app));
    }

    /**
     * 小部件档里显示一句人话（没选过 / 不可用 / 挂不上）。
     *
     * 语气是「还没有东西」而不是「出错了」。这一档本来就没有画面可整屏打开，
     * 退路是底部那枚「选小部件」按钮。
     *
     * @param reason 人话原因
     */
    public void showWidgetHint(CharSequence reason) {
        if (!widgetMode || widgetHost == null) {
            return;
        }
        widgetHost.removeAllViews();
        setWidgetContentPresent(false, reason);
        focusRing.setVisibility(GONE);
    }

    /**
     *
     * <p><b>为什么必须有这一条</b>：空态标记（加号圈）与空态文案是外壳上的两层，
     * 它们压在正文之上。小部件挂上之后若不收，加号圈就盖在小部件上面——
     * 看起来像「这块东西挂错了」，比不做标记还糟。
     *
     * @param hasContent true 表示正文里已经有小部件了
     * @param message    没有内容时给人看的那句话（可为 null；null 表示沿用上一次）
     */
    public void setWidgetContentPresent(boolean hasContent, CharSequence message) {
        if (!widgetMode) {
            return;
        }
        if (message != null) {
            emptyText.setText(message);
        }
        emptyStack.setVisibility(hasContent ? GONE : VISIBLE);
    }

    /** 画面是不是活的（诊断与单测核对用）。 */
    public boolean isLive() {
        return pane.isLive();
    }

    /** 当前画面区里那句话（诊断与单测核对用）。 */
    public CharSequence paneText() {
        return pane.stateText();
    }

    /** 「只能看」徽标此刻是否亮着（画面上不能点时的唯一提示出口）。 */
    public boolean viewOnlyShown() {
        return pane.viewOnlyShown();
    }

    /** 画面区此刻的像素宽（未布局时为 0）：虚拟屏按它建，装配层读这里。 */
    public int paneWidth() {
        return pane.getWidth();
    }

    /** 画面区此刻的像素高（未布局时为 0）。 */
    public int paneHeight() {
        return pane.getHeight();
    }

    /** 当前窗里装的应用（单测与诊断核对用）。 */
    public OverlayWindowAppSlot app() {
        return slot;
    }

    /**
     * 把焦点交给窗里该先落的那一处。
     *
     * <p>三档各落一处：挂小部件档落底部按钮（那一档没有画面可点，这枚按钮是
     * 旋钮 / 方向键的唯一出路）；活画面档有应用落画面（能点则点得动），
     * 没选应用落底部按钮。
     */
    public void focusContent() {
        if (widgetMode || slot.isEmpty()) {
            actionButton.requestFocus();
            return;
        }
        pane.focusScreen();
        showFocusRing(true);
    }

    /** 标题（窗口叫什么由宿主决定，本类不生成文案）。 */
    public void setTitle(CharSequence title) {
        titleView.setText(title == null ? "" : title);
    }

    /** 当前标题，供单测与诊断核对。 */
    public CharSequence title() {
        return titleView.getText();
    }

    /**
     * 同步当前窗口左上角（拖动起点）。宿主每次移动窗口后都要调一次。
     *
     * @param x 左上角 x（屏幕坐标）
     * @param y 左上角 y（屏幕坐标）
     */
    public void setOrigin(int x, int y) {
        this.originX = x;
        this.originY = y;
    }

    /** 当前记录的左上角 x。 */
    public int originX() {
        return originX;
    }

    /** 当前记录的左上角 y。 */
    public int originY() {
        return originY;
    }

    /**
     * 日夜档：底与字色全取既有令牌，不新增颜色。
     *
     * {@code drawer_bg} 恒为 {@code #F2131824}——<b>不管日夜档都是深色</b>。
     * 而过去这里按「日间用 {@code text_primary_light}（#1A1A1A）」上色，
     * 于是日间档开出来的窗是深灰字压深底，正文几乎看不见（实测截图里就是一片糊）。
     *
     * {@code ROLE_CARD_EDGE} 边）。
     *
     * 黑夜模式就是黑」），底与字色都按档取。
     */
    public void setDayNightMode(int dayNightMode) {
        this.currentDayNightMode = dayNightMode;
        Resources res = getResources();
        setBackgroundResource(SoftGlassScheme.cardGlassRes(dayNightMode));
        // setBackgroundResource 会把内边距重置成背景图自带的 padding（本工程的玻璃 XML 没写
        // 就是这个：构造函数里设好的 8dp 壳内边距被这一行悄悄抹掉了。换底之后必须重贴一次。
        applyShellInsets();
        stage.setBackground(OverlayWindowChrome.stageSurface(res, dayNightMode));
        actionButton.setBackground(OverlayWindowChrome.actionBackground(res, dayNightMode));
        int textColor = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, dayNightMode);
        titleView.setTextColor(textColor);
        emptyText.setTextColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, dayNightMode));
        actionButton.setTextColor(OverlayWindowChrome.actionTextColors(res, dayNightMode));
        pane.applyTextColors(res, dayNightMode);
        closeIcon.applyColors(res, dayNightMode);
        focusRing.applyColors(res, dayNightMode);
        emptyMark.applyColors(res, dayNightMode);
    }

    // ---------------- 按键 ----------------

    /**
     * 返回键 = 关掉这个窗口。
     *
     * <p>没有触摸屏的车机上这是最自然的「关掉它」动作，比走回悬浮球菜单再找一遍快得多。
     * 确认键则交给点击：画面区能点时进画面（触摸注入），不能点时是「置顶」，
     * 底部按钮是 {@code clickable}，平台会把 {@code KEYCODE_DPAD_CENTER} /
     * {@code KEYCODE_ENTER} 翻成一次 click。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            requestClose();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 返回键必须在<b>冒泡到父节点之前</b>就吃下来。
     *
     * 交给<b>已聚焦的子视图</b>；子视图（「选小部件」/「选应用」/「整屏打开」）
     * 不消费 BACK 时，按键还<b>不会</b>回头调本类的 {@link #onKeyDown}——它会先去兜一圈
     * 焦点搜索，找不到下一站才回到 {@code super.dispatchKeyEvent}（= 本类的 onKeyDown）。
     * 在这台 API 19 上那一圈转完之后按键就没了：**小部件档的浮窗 BACK 关不掉**，
     * 而右上角的「关闭」又正好落在状态栏下面点不中，于是一个窗口开出来就关不掉。
     *
     * <p>所以这里把 BACK 提到分发链最前面：<b>不管焦点在谁身上</b>，先做「关窗」这件事。
     * 其余按键照旧往下走（方向键要在按钮之间移动，确认键要能激活它们）。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK
                && event.getAction() == KeyEvent.ACTION_DOWN) {
            requestClose();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    // ---------------- 拖动 ----------------

    /**
     * 拖动分流：按下只记起点，越过 slop 才升级为拖动，抬起时若从未越界才算点击。
     *
     * <p>与 {@code floatball/FloatBallDragController} 同一套语义，但本类不去吃
     * {@code performClick()}：窗口的点击语义是「置顶」，由 {@code View} 自己的
     * {@code OnClickListener} 处理即可（这里没有长按要抢）。
     *
     * <p>三种动作各走一个私有方法：{@code switch} 里塞全部逻辑会让圈复杂度直接撞线
     * （本方法原本是 11，超过门槛 10）。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginTouch(event);
                return true;
            case MotionEvent.ACTION_MOVE:
                return moveTouch(event);
            case MotionEvent.ACTION_UP:
                return upTouch(event);
            case MotionEvent.ACTION_CANCEL:
                cancelTouch();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    /** 按下：只记起点，不判定。 */
    private void beginTouch(MotionEvent event) {
        downRawX = event.getRawX();
        downRawY = event.getRawY();
        dragStartX = originX;
        dragStartY = originY;
        dragging = false;
    }

    /** 移动：越过阈值才升级为拖动；还在抖动范围内时什么都不做（既不算拖，也还没到「这是点击」）。 */
    private boolean moveTouch(MotionEvent event) {
        float dx = event.getRawX() - downRawX;
        float dy = event.getRawY() - downRawY;
        if (!dragging && !passedSlop(dx, dy)) {
            return true;
        }
        dragging = true;
        if (listener != null) {
            listener.onDrag(Math.round(dragStartX + dx), Math.round(dragStartY + dy));
        }
        return true;
    }

    /** 抬起：拖过就收尾，否则交给 {@code View} 按点击处理。 */
    private boolean upTouch(MotionEvent event) {
        if (!dragging) {
            return super.onTouchEvent(event);
        }
        endTouch();
        return true;
    }

    /** 取消：被系统打断时同样收尾（落盘最后一次位置）。 */
    private void cancelTouch() {
        if (dragging) {
            endTouch();
        }
    }

    /** 收尾：通知宿主落盘一次，并清掉拖动标记。 */
    private void endTouch() {
        dragging = false;
        if (listener != null) {
            listener.onDragFinished();
        }
    }

    /** 是否已越过系统触摸阈值。阈值从 {@code ViewConfiguration} 取，不写魔数。 */
    private boolean passedSlop(float dx, float dy) {
        int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        return Math.abs(dx) > slop || Math.abs(dy) > slop;
    }

    /** 焦点框显隐（§6：焦点框始终可见）。 */
    private void showFocusRing(boolean visible) {
        focusRing.setVisibility(visible ? VISIBLE : GONE);
    }

    /** 收起空态（切到活画面 / 错误态时）。 */
    private void hideEmpty() {
        if (widgetMode) {
            return;
        }
        emptyStack.setVisibility(GONE);
    }

    private void requestClose() {
        if (listener != null) {
            listener.onCloseRequested();
        }
    }
}
