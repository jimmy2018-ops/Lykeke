package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.view.FocusFinder;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.RecentAppHistory;
import com.lykeke.launcher.domain.RecentTaskEntry;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>本页只是「最近用过什么」的一屏清单</b>：内容来自 {@link RecentAppHistory}
 * 自己记下的历史，<b>不读系统最近任务</b>、不申请任何权限、不认识
 * {@code PackageManager}。显示名与「打开这个应用」都经 {@link Host} 回调向宿主问，
 * 于是本类既不用 import {@code desktop/}，也不用 import {@code data/}。
 *
 * <p><b>为什么显示名不在历史里存</b>：名字会变（用户改别名、应用升级换标签），
 * 存一份就等于存了一份必然过期的副本。每次开页现查一次，别名改了立刻生效。
 *
 * <p><b>无触摸屏</b>：每一行都可聚焦，方向键逐行下移、确认键打开；
 * 底部「清空列表」「返回」同样可聚焦。空列表时那行提示也可聚焦，
 * 焦点链不断，旋钮不会「按了没反应」。
 *
 * <p><b>零动效</b>：本页不加任何入场 / 退场动画（动效红线）。
 */
public class RecentTaskPage extends LinearLayout {

    /** 初始焦点重试上限：布局未就绪时最多重投递这么多次，之后放弃（不无限自旋）。 */
    private static final int MAX_FOCUS_RETRIES = 20;

    /** 宿主回调：本页不认识应用清单，只问、不查。 */
    public interface Host {
        /**
         * 某个包名该显示成什么名字。
         *
         * @return 显示名；查不到时由宿主回落包名，不要返回 null（本页再兜一次空串）
         */
        String labelOf(String packageName);

        /** 用户选了某一行：宿主负责真正打开应用，并顺带把它置顶到历史里。 */
        void openApp(String packageName);

        /** 关页（底部「返回」/ 宿主收起）：宿主负责摘掉本视图。 */
        void dismiss();
    }

    private final RecentAppHistory history;
    private final Host host;

    private TextView titleView;
    private LinearLayout listBox;
    private TextView emptyText;
    private ScrollView listScroll;
    private TextView statusText;
    private View stateBox;
    private View errorBox;
    private View loadingBox;
    private int focusRetries;
    private boolean titleThemeBound;
    private boolean hasPanelSnapshot;
    private boolean lastPanelNight;
    private int lastStateBoxWidth;

    /**
     * 本页当前是第几态（§8.18.2 的四态表）。
     *
     * <p>枚举值与 {@link #renderList()} 里 {@link #showState(int)} 的取值一一对应。
     * 抽成常量是为了让「态」这件事有<b>唯一一处</b>定义——布局里三个块的显隐
     * 与这一处的判定必须同源，否则会出现「空态与错误态同时在屏上」。
     */
    static final int STATE_NORMAL = 0;
    static final int STATE_EMPTY = 1;
    static final int STATE_ERROR = 2;
    static final int STATE_LOADING = 3;

    private final IThemeApplier.Listener titleThemeListener = new IThemeApplier.Listener() {
        @Override
        public void onThemeChanged(ThemeColors colors) {
            hasPanelSnapshot = false;
            syncPanelVisuals(PageNightMode.isNight());
        }
    };

    /**
     * @param context 宿主 Context；为 null 时不装布局（纯 JVM 单测路径）
     * @param history 自记历史；为 null 时按空表渲染，不崩
     * @param host    显示名与打开动作的出口；为 null 时行仍可点，只是什么都不发生
     */
    public RecentTaskPage(Context context, RecentAppHistory history, Host host) {
        super(context);
        setOrientation(VERTICAL);
        this.history = history;
        this.host = host;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_recent_tasks, this, true);
        }
        collectViews();
        applyPageStyle();
        bindGlass();
        addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                syncPanelVisuals(PageNightMode.isNight());
            }
        });
        bindActions();
        renderList();
    }

    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PagePanelStyle.isNightMode(currentDayNightMode());
        PagePanelStyle.applyPageInset(this);
        PageTextPalette.apply(this, night);
        LocalTextBackdrop.applyFrostedGlass(this, night, true, null);
        RecentDayGlass.applySections(this, night, listBox, stateBox);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        PagePanelStyle.applyUsableBottomPadding(this,
                PagePanelStyle.pageInsetVerticalPx(getResources()), heightMeasureSpec);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private void syncPanelVisuals(boolean night) {
        if (getContext() == null) {
            return;
        }
        int boxW = stateBox != null ? stateBox.getWidth() : 0;
        if (hasPanelSnapshot && lastPanelNight == night && lastStateBoxWidth == boxW) {
            return;
        }
        hasPanelSnapshot = true;
        lastPanelNight = night;
        lastStateBoxWidth = boxW;
        PageTextPalette.apply(this, night);
        LocalTextBackdrop.applyFrostedGlass(this, night, true, null);
        RecentDayGlass.applySections(this, night, listBox, stateBox);
    }

    private static int currentDayNightMode() {
        return PageNightMode.mode();
    }

    private void bindGlass() {
        if (!titleThemeBound) {
            titleThemeBound = true;
            ThemeApplier applier = ThemeApplier.getInstance();
            if (applier != null) {
                applier.addListener(titleThemeListener);
            }
        }
    }

    public void unbindGlass() {
        if (titleThemeBound) {
            titleThemeBound = false;
            ThemeApplier applier = ThemeApplier.getInstance();
            if (applier != null) {
                applier.removeListener(titleThemeListener);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        unbindGlass();
        super.onDetachedFromWindow();
    }

    // ---------------- 绑定 ----------------

    private void collectViews() {
        titleView = (TextView) findViewById(R.id.tv_recent_title);
        listBox = (LinearLayout) findViewById(R.id.ll_recent_list);
        emptyText = (TextView) findViewById(R.id.tv_recent_empty);
        listScroll = (ScrollView) findViewById(R.id.recent_list_scroll);
        statusText = (TextView) findViewById(R.id.tv_recent_status);
        stateBox = findViewById(R.id.recent_state_box);
        errorBox = findViewById(R.id.recent_error_box);
        loadingBox = findViewById(R.id.recent_loading_box);
    }

    private void bindActions() {
        bindClick(R.id.btn_recent_clear, new OnClickListener() {
            @Override
            public void onClick(View v) {
                clear();
            }
        });
        bindClick(R.id.btn_recent_close, new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        bindClick(R.id.btn_recent_top_back, new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
    }

    private void bindClick(int viewId, OnClickListener listener) {
        View view = findViewById(viewId);
        if (view != null) {
            view.setOnClickListener(listener);
        }
    }

    /**
     * 接方向键链条：顶部「返回」→ 列表各行 → 清空列表 → 返回。
     *
     * <p>清单装在 {@code focusable=false} 的 {@link android.widget.ScrollView} 里，几何焦点搜索会先命中它；
     * 本页的 {@link #focusSearch} 只做「页内绕行 + 拦住页外」，行与行之间的顺序仍由几何搜索结果决定，
     * 于是最末一行按 DOWN 时可能整段跳格。这里把 {@code nextFocus*} 显式钉死，让链序与几何搜索互为印证。
     *
     * <p><b>容器传整页而不是清单那一段</b>：{@code btn_recent_clear} 与 {@code btn_recent_close} 在
     * 清单容器之外的兄弟段里，只串清单的话这两个按钮进不了链，焦点走到最后一行就断了。
     * 传整页则由几何顺序把它们接在列表之后，底部封口落在「返回」上。
     *
     * <p>每次重建清单后都要重接一次：行是动态造出来的，新行默认没有 id，不重接就接不上。
     */
    private void bindFocusChain() {
        FocusChain.link(this, null, findViewById(R.id.btn_recent_close));
    }

    // ---------------- 渲染 ----------------

    /**
     * 重画整张清单：每条一行，行内是宿主管这个包名要的名字。
     *
     * <p>空表时不铺空骨架，只显示一块空态提示——<b>没有权限引导行</b>，
     * 方案 A 本来就不需要任何授权。
     *
     * 正常 / 空 / 错误 / 加载四种态各有各的落点，
     * 三态（非正常态）共用 {@code recent_state_box} 这一块，块里换内容。
     * 错误态与加载态由 {@link #showError()} / {@link #showLoading()} 显式切进来；
     * 正常路径走 {@link #showState(int)}。
     */
    private void renderList() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        List<RecentTaskEntry> entries = entries();
        boolean empty = entries.isEmpty();
        for (RecentTaskEntry entry : entries) {
            listBox.addView(entryRow(entry));
        }
        showState(empty ? STATE_EMPTY : STATE_NORMAL);
        // 改前空表时同一句话在屏上出现两次（空态块里一句、页左下角又一句，
        setStatus(R.string.recent_tasks_hint);
        bindFocusChain();
    }

    /**
     * 切到某一态：正常 / 空 / 错误 / 加载（§8.18.2）。
     *
     * <p><b>为什么三态共用一块</b>：同一块里换内容而不是换版面——
     * 空态块的内缩 24dp、加载骨架的行距、错误态的标题 + 原因两行，
     * 三者的外框一致，于是切态时版面不跳。
     *
     * @param state {@link #STATE_NORMAL} / {@link #STATE_EMPTY} /
     *              {@link #STATE_ERROR} / {@link #STATE_LOADING}
     */
    void showState(int state) {
        boolean normal = state == STATE_NORMAL;
        if (listScroll != null) {
            listScroll.setVisibility(normal ? VISIBLE : GONE);
        }
        if (stateBox != null) {
            stateBox.setVisibility(normal ? GONE : VISIBLE);
        }
        if (emptyText != null) {
            emptyText.setVisibility(state == STATE_EMPTY ? VISIBLE : GONE);
        }
        if (errorBox != null) {
            errorBox.setVisibility(state == STATE_ERROR ? VISIBLE : GONE);
        }
        if (loadingBox != null) {
            loadingBox.setVisibility(state == STATE_LOADING ? VISIBLE : GONE);
        }
    }

    /**
     * 切到错误态：读不到历史时用（§8.18.2「错误态」）。
     *
     * <p>文案是<b>一句人话</b>（不写「IO 异常」），由
     * {@code recent_tasks_error_title} + {@code recent_tasks_error_reason} 两句组成。
     */
    void showError() {
        showState(STATE_ERROR);
        setStatus(R.string.recent_tasks_error_reason);
    }

    /**
     * 切到加载态：正在读历史时用（§8.18.2「加载态」）。
     *
     * <p>骨架是三行浅色横条，**不显示假应用名**——画一个假名字等于编数据。
     */
    void showLoading() {
        showState(STATE_LOADING);
        setStatus(R.string.recent_tasks_hint);
    }

    /** 当前是第几态（单测核对用）。 */
    int currentState() {
        if (errorBox != null && errorBox.getVisibility() == VISIBLE) {
            return STATE_ERROR;
        }
        if (loadingBox != null && loadingBox.getVisibility() == VISIBLE) {
            return STATE_LOADING;
        }
        if (emptyText != null && emptyText.getVisibility() == VISIBLE) {
            return STATE_EMPTY;
        }
        return STATE_NORMAL;
    }

    /** 历史条目；history 为 null 时当空表，绝不返回 null。 */
    List<RecentTaskEntry> entries() {
        return entriesOf(history);
    }


    /**
     * 历史条目；{@code history} 为 null 或违约返回 null 时当空表。
     *
     * <p>抽成静态纯函数是为了让「页面拿到的是哪几条」这条判据能离开 Android 运行时被验，
     * 生产 {@link #entries()} 就是它的一层薄包装，不存在第二份实现。
     *
     * @param history 历史来源，允许为 null
     * @return 条目清单，永不为 null
     */
    static List<RecentTaskEntry> entriesOf(RecentAppHistory history) {
        if (history == null) {
            return Collections.emptyList();
        }
        List<RecentTaskEntry> list = history.list();
        return list == null ? Collections.<RecentTaskEntry>emptyList() : list;
    }

    /**
     * 页内可聚焦行的总数：列表各行 + 「清空列表」+ 「返回」。
     *
     * <p>后两个按钮在 {@code page_recent_tasks.xml} 里恒存在，所以<b>空表也有 2 行</b>——
     * 这正是「空列表时焦点链不会断在看不见的地方」的算术依据：只要行数 ≥ 1，
     * 绕行就一定能落到一个真实控件上。
     *
     * @param listRowCount 列表条目数（0 = 空表）
     * @return 页内可聚焦行总数，至少 2
     */
    static int pageRowCount(int listRowCount) {
        return Math.max(listRowCount, 0) + 2;
    }

    /**
     *
     * @param baseVerticalInsetPx 基础垂直页边距（px）
     * @param containerHeightPx   容器测量高（px）
     * @param usableHeightPx      可用窗口高（px）
     * @return 生效的底留白（px）
     */
    static int effectiveBottomInsetPx(int baseVerticalInsetPx, int containerHeightPx,
                                      int usableHeightPx) {
        return Math.max(0, baseVerticalInsetPx)
                + PagePanelStyle.usableBottomReservePx(containerHeightPx, usableHeightPx);
    }

    /**
     * 进页时焦点该落在第几行。
     *
     * <p><b>三种状态（空表 / 单条 / 超一屏）的答案都是 0</b>，而且这不是巧合：
     * 第 0 行恒为「列表首行 → 否则清空列表」，两种情形都在几何最上方。
     * 所以本方法只做一件事——把下标钳进合法区间，绝不返回越界值去
     * {@code getChildAt}。
     *
     * <p>为什么「超一屏」不需要单独分支：内容装在 {@code ScrollView} 里，
     * 焦点落到第 0 行后由滚动容器自己跟随。
     *
     * @param listRowCount 列表条目数（0 = 空表）
     * @param wanted       期望落点（通常传 0）
     * @return 合法下标，恒定落在 {@code [0, pageRowCount(listRowCount))}
     */
    static int focusIndexFor(int listRowCount, int wanted) {
        int rows = pageRowCount(listRowCount);
        if (wanted < 0) {
            return 0;
        }
        return wanted >= rows ? rows - 1 : wanted;
    }

    /**
     * 方向键在页内绕行时的目标下标。
     *
     * <p><b>规则</b>：DOWN 到末行再按一次回首行，UP 到首行再按一次回末行。
     * 不回绕的话，系统会顺着几何位置把焦点搜到背后的桌面磁贴上
     * （实测症状：在最近任务页里按方向键，动的是背后的桌面）。
     *
     * <p>抽成纯函数后，「每一格都落在页内」这条不变量可以在 JVM 上穷举验证，
     * 不需要造真的 View 树。
     *
     * @param current 当前焦点行下标（0-based）
     * @param down    true = DOWN 方向，false = UP 方向
     * @param rows    页内可聚焦行总数（列表条目 + 底部两个按钮）
     * @return 绕行后的目标下标；页内没有行时返回 0（原地不动，绝不越界）
     */
    static int wrapTargetIndex(int current, boolean down, int rows) {
        if (rows <= 0) {
            return 0;
        }
        if (down) {
            return current + 1 >= rows ? 0 : current + 1;
        }
        return current - 1 < 0 ? rows - 1 : current - 1;
    }

    /**
     * 某个包名该不该上报给宿主去打开。
     *
     * <p>空包名一次都不许外泄：宿主拿到空串会去查应用清单，白跑一趟还可能刷日志。
     *
     * @param packageName 行上记的包名
     * @return true 表示可以上报
     */
    static boolean shouldOpen(String packageName) {
        return packageName != null && !packageName.trim().isEmpty();
    }

    /**
     * 显示名：问宿主；宿主给不出（null / 空白）时回落包名，绝不显示空白行。
     *
     * @param host 宿主回调，可为 null
     * @param entry 条目，可为 null
     * @return 显示名，非 null
     */
    static String displayNameOf(Host host, RecentTaskEntry entry) {
        if (entry == null) {
            return "";
        }
        String label = host == null ? null : host.labelOf(entry.getPackageName());
        if (label == null || label.trim().isEmpty()) {
            return entry.getPackageName();
        }
        return label;
    }

    /**
     * 清空自记历史。
     *
     * <p>不做二次确认弹窗：清空的只是「我最近开过什么」这份便利记录，
     * 丢了重新用一次就回来，不值得为它多一层交互。
     *
     * @param history 历史来源，可为 null（当作已经空）
     * @return 清完是否确实空了
     */
    static boolean clearHistory(RecentAppHistory history) {
        boolean cleared = history == null || history.clear();
        return cleared && entriesOf(history).isEmpty();
    }

    private Button entryRow(final RecentTaskEntry entry) {
        Button row = new Button(getContext());
        boolean night = PagePanelStyle.isNightMode(currentDayNightMode());
        row.setBackgroundResource(night ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector);
        buttonRowInk(row, night);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        row.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        row.setAllCaps(false);
        row.setSingleLine(true);
        row.setPadding(PagePanelStyle.panelPaddingPx(getResources()), 0,
                PagePanelStyle.panelPaddingPx(getResources()), 0);
        row.setFocusable(true);
        row.setText(displayName(entry));
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                open(entry.getPackageName());
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, PagePanelStyle.rowHeightPx(getResources()));
        lp.bottomMargin = PagePanelStyle.rowGapPx(getResources());
        row.setLayoutParams(lp);
        return row;
    }

    private void buttonRowInk(Button row, boolean night) {
        row.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
    }

    /** 显示名：问宿主；宿主给不出（null / 空白）时回落包名，绝不显示空白行。 */
    String displayName(RecentTaskEntry entry) {
        return displayNameOf(host, entry);
    }

    // ---------------- 两个动作 ----------------

    /**
     * 打开某一行。
     *
     * <p><b>不在这里记历史</b>：打开动作本身会经宿主的唯一收口（{@code launchApp}）
     * 顺带置顶，这里再记一次就成了第二条记录路径，迟早两边不一致。
     *
     * @param packageName 包名
     */
    void open(String packageName) {
        if (host != null && shouldOpen(packageName)) {
            host.openApp(packageName);
        }
    }

    /**
     * 清空自记历史。
     *
     * <p>不做二次确认弹窗：本页照 {@code AppRenamePage} 的轻量范式，清空的只是
     * 「我最近开过什么」这份便利记录，丢了重新用一次就回来，不值得为它多一层交互。
     *
     * @return 清完是否确实空了
     */
    boolean clear() {
        boolean cleared = clearHistory(history);
        renderList();
        return cleared;
    }

    /** 关页。 */
    void dismiss() {
        if (host != null) {
            host.dismiss();
        }
    }

    /** 当前是不是空表（供单测与宿主判定）。 */
    boolean isEmpty() {
        return entries().isEmpty();
    }

    /**
     * 把焦点放到首行：无触摸屏时一进页就有落点。
     *
     * <p><b>必须等挂上去之后再请求</b>：本页是刚 {@code addView} 进 overlay 的，
     * 那一刻还没 attach、也没测量过，直接 {@code requestFocus()} 会返回 false，
     * 焦点留在被盖住的桌面上——无触摸屏车机上表现就是「开了页，旋钮按下去动的还是背后那张卡」。
     * 未 attach 时投递一次重试。
     *
     * <p>空表时落到「清空列表」——那一行永远在，焦点链不会断在看不见的地方。
     */
    public void requestInitialFocus() {
        // 页刚 addView 时还没 attach / 还没测量，这一刻 requestFocus 必返回 false；
        // 未 attach 或宽度仍为 0 就投递一次重试（有上限，避免布局异常时无限自旋）。
        if (!isAttachedToWindow() || getWidth() == 0) {
            if (focusRetries < MAX_FOCUS_RETRIES) {
                focusRetries++;
                post(new Runnable() {
                    @Override
                    public void run() {
                        requestInitialFocus();
                    }
                });
            }
            return;
        }
        focusRetries = 0;
        focusRow(firstFocusableRow());
    }

    /**
     * 把焦点落到某一行上。
     *
     * <p><b>本页根容器自己不抢焦点</b>：先给根 {@code requestFocus()} 再转交子行是错的——
     * 触摸打开时（车主点菜单进来，系统已进 touch mode）根容器抢到焦点后就成了焦点黑洞，
     * 方向键从根冒泡到 overlay、本类的 {@link #focusSearch} 压根不被调用，
     * 实测连按三次 DOWN 焦点都不动。直接请求子行，既能把焦点从背后的桌面收进本页，
     * 也不会留下一个吃按键的根节点。
     *
     * 原注释说「touch mode 下没有这一条的行 requestFocus 一律返回 false」——前提成立，
     * 但补 touchFocus 的代价是**把每一行都变成中招控件**：行是 Button（clickable）且挂了
     * setOnClickListener，带上 touchFocus 后手指第一下只抢焦点、performClick 被跳过
     * （framework：{@code View.onTouchEvent} 的 focusTaken 分支），点最近任务行打不开应用。
     * {@code requestFocusFromTouch()} 先 {@code ensureTouchMode(false)} 再请求，
     * 正好消掉那个前提，且不污染控件属性。
     */
    private void focusRow(View target) {
        if (target == null) {
            return;
        }
        target.requestFocusFromTouch();
    }

    /**
     * 焦点边界：本页是盖在桌面上的整屏页，方向键一律不许跑到背后的磁贴上。
     *
     * <p><b>为什么必须在 {@code focusSearch} 上拦</b>：桌面磁贴同样可聚焦，本页最末一行按 DOWN 时
     * 系统会顺着几何位置继续向外搜，直接搜到背后的 {@code card_weather_wallpaper}——
     * 实测就是这样「在最近任务页里按方向键，动的却是背后的桌面」。父容器（overlay）不能改
     * （音乐页共用它，改了音乐页行为就变），所以在页面自己这一层收口。
     *
     * <p><b>页内循环</b>：向外搜到页外时，向下绕回页内首行、向上绕回页内末行，
     * 于是 DOWN 一定走得到「返回」按钮，再按一次回到首行——旋钮不会卡死在某一行上，
     * 也不会把焦点漏给桌面。
     *
     * @param focused   当前焦点视图，可为 null
     * @param direction 搜索方向，取值见 {@link View#FOCUS_DOWN} 等
     * @return 页内目标；整页没有任何可聚焦行时返回当前焦点（不动）
     */
    @Override
    public View focusSearch(View focused, int direction) {
        List<View> rows = pageRows();
        // 根容器理论上拿不到焦点（见 focusRow），真拿到也立刻交给页内行，不留黑洞。
        if (focused == null || focused == this) {
            int startIndex = focusIndexFor(listRowCount(), 0);
            View start = direction == FOCUS_UP
                    ? rowAt(rows, pageRowCount(listRowCount()) - 1) : rowAt(rows, startIndex);
            return start != null ? start : focused;
        }
        View found = super.focusSearch(focused, direction);
        if (found != null && isInsidePage(found)) {
            return found;
        }
        View inside = searchInsidePage(focused, direction);
        if (inside != null) {
            return inside;
        }
        // 页外绕回：DOWN 到末行回首行、UP 到首行回末行（判据在 wrapTargetIndex）
        boolean down = direction == FOCUS_DOWN || direction == FOCUS_FORWARD;
        int current = rows.indexOf(focused);
        View wrap = current < 0 ? firstFocusableRow() : rowAt(rows, wrapTargetIndex(
                current, down, rows.size()));
        return wrap != null ? wrap : focused;
    }

    /**
     * 页内全部可聚焦行，按下行顺序排列：列表各行 → 清空列表 → 返回。
     *
     * <p>绕行判据（{@link #wrapTargetIndex}）以这份清单为准，而不是靠
     * {@code FocusFinder} 的几何结果——几何结果里混着背后桌面的磁贴。
     */
    private List<View> pageRows() {
        List<View> rows = new ArrayList<View>();
        if (listBox != null) {
            for (int i = 0; i < listBox.getChildCount(); i++) {
                rows.add(listBox.getChildAt(i));
            }
        }
        View clear = findViewById(R.id.btn_recent_clear);
        if (clear != null) {
            rows.add(clear);
        }
        View close = findViewById(R.id.btn_recent_close);
        if (close != null) {
            rows.add(close);
        }
        return rows;
    }

    /** 列表条目数（不含底部两个按钮）。 */
    private int listRowCount() {
        return listBox != null ? listBox.getChildCount() : 0;
    }

    /** 按清单取第 {@code index} 行；越界返回 null。 */
    private static View rowAt(List<View> rows, int index) {
        return index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    /**
     * 在本页子树内按几何关系找下一行。
     *
     * <p><b>为什么还要这一步</b>：{@code super.focusSearch} 一路把问题抛给窗口根节点，
     * 由它拿整棵视图树去比几何位置——那棵树里有背后的桌面磁贴。最近任务页的行只有
     * 列表行 + 两个按钮，彼此隔着一整块空白，整树比较时常被页外视图先命中，
     * 于是向外搜回页外、绕行又绕回首行，表现为「按 DOWN 不动」。限定在页内搜一次，
     * 方向键才能在「列表首行 → 清空列表 → 返回」之间逐格走。
     *
     * @param focused   当前焦点视图，可为 null（此时无从比较，返回 null）
     * @param direction 搜索方向
     * @return 页内下一行；页内没有更远的行时返回 null，交给绕行逻辑
     */
    private View searchInsidePage(View focused, int direction) {
        if (focused == null || !isInsidePage(focused)) {
            return null;
        }
        View inside = FocusFinder.getInstance().findNextFocus(this, focused, direction);
        return inside != focused ? inside : null;
    }

    /** 页内首个可聚焦行：列表首行；空表时是「清空列表」那一行。 */
    private View firstFocusableRow() {
        View first = rowAt(pageRows(), focusIndexFor(listRowCount(), 0));
        return first != null ? first : findViewById(R.id.btn_recent_clear);
    }

    /** 是否为本页之内的视图（含自身）。 */
    private boolean isInsidePage(View view) {
        View current = view;
        while (current != null) {
            if (current == this) {
                return true;
            }
            current = current.getParent() instanceof View ? (View) current.getParent() : null;
        }
        return false;
    }

    /** 行上的包名清单（新在前），供宿主与单测核对顺序。 */
    List<String> packages() {
        List<String> result = new ArrayList<String>();
        for (RecentTaskEntry entry : entries()) {
            result.add(entry.getPackageName());
        }
        return result;
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }
}
