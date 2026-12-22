package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.motion.PressFeedbackMotion;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.HintBar;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.ui.PageTextPalette;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面应用抽屉视图。
 * 全屏半透明遮罩内的核心面板，顶部提供大标题与关闭大按钮，下方是高质感大图标应用网格。
 */
public class AppDrawerView extends LinearLayout {

    /** 本应用自己的包名：图标自带深底，抽屉里不衬浅色板。 */
    private static final String SELF_PACKAGE = "com.lykeke.launcher";

    public interface OnAppClickListener {
        void onAppClick(AppItem item);
    }

    /** 长按应用：由宿主决定怎么弹菜单（本视图只上报事件）。 */
    public interface OnAppLongClickListener {
        void onAppLongClick(AppItem item);
    }

    /**
     * 应用菜单的动作出口，由宿主接到系统卸载器 / 系统设置 / 改名页。
     *
     * 复用 {@code onAppInfo}——宿主侧这两件事一个发系统 Intent、一个开本应用的全屏页，
     * 混在一个回调里就等于把「点哪一项」的判断搬回宿主，菜单顺序也不再是唯一真相。
     */
    public interface OnAppActionListener {
        void onUninstall(AppItem item);

        void onAppInfo(AppItem item);

        void onRename(AppItem item);
    }

    private GridView gvApps;
    private EditText etSearch;
    private TextView tvDrawerTitle;
    private TextView tvAppCount;
    private TextView tvDrawerHint;
    private View btnDrawerClose;
    private View drawerDivider;
    private AppGridAdapter adapter;
    private OnAppClickListener appClickListener;
    private OnAppLongClickListener appLongClickListener;
    private OnAppActionListener appActionListener;
    private OnClickListener closeClickListener;
    private AlertDialog actionDialog;
    /** 列表是否已经到过一次；用来区分「还在加载」和「本机真没有应用」。 */
    private boolean loadedOnce;
    private int currentDayNightMode = DayNightHelper.MODE_DAY;
    /** 当前搜索词；空串表示不过滤。 */
    private String searchQuery = "";

    public AppDrawerView(Context context) {
        super(context);
        init(context);
    }

    public AppDrawerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private HintBar firstTimeHint;

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_app_drawer, this, true);
        gvApps = findViewById(R.id.gv_apps);
        etSearch = findViewById(R.id.et_drawer_search);
        tvDrawerTitle = findViewById(R.id.tv_drawer_title);
        tvAppCount = findViewById(R.id.tv_app_count);
        tvDrawerHint = findViewById(R.id.tv_drawer_hint);
        btnDrawerClose = findViewById(R.id.btn_drawer_close);
        drawerDivider = findViewById(R.id.drawer_divider);

        adapter = new AppGridAdapter(context);
        gvApps.setAdapter(adapter);
        // 点击挂在 item 视图自身（与壁纸选择页同一套路）：item 根带 focusable="true"
        // 供无屏车机 DPAD 走焦点，GridView 的 OnItemClickListener 在 AbsListView.onTouchUp 里
        // 会被 hasFocusable() 检查整块跳过，老系统（含 API 19）上永远收不到回调。
        // GridView 自身必须不可获焦（构造器里的 setFocusableInTouchMode(true) 会覆盖 XML
        // 的 focusable="false"，所以只能在代码里、且在 setAdapter 之后设置），否则它会抢走
        // 焦点并吞掉 DPAD 导航，焦点框和 CENTER 选中都落不到 item 上。
        gvApps.setFocusable(false);

        if (etSearch != null) {
            etSearch.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    applySearch(s != null ? s.toString() : "");
                }
            });
        }

        if (btnDrawerClose != null) {
            btnDrawerClose.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (closeClickListener != null) {
                        closeClickListener.onClick(v);
                    }
                }
            });
        }
    }

    public void setOnCloseClickListener(OnClickListener listener) {
        this.closeClickListener = listener;
    }

    public void setOnAppClickListener(OnAppClickListener listener) {
        this.appClickListener = listener;
    }

    public void setOnAppLongClickListener(OnAppLongClickListener listener) {
        this.appLongClickListener = listener;
    }

    public void setOnAppActionListener(OnAppActionListener listener) {
        this.appActionListener = listener;
    }

    private void onAppClicked(int position) {
        AppItem item = adapter != null ? adapter.getItem(position) : null;
        if (appClickListener != null && item != null) {
            appClickListener.onAppClick(item);
        }
    }

    private void onAppLongClicked(int position) {
        AppItem item = adapter != null ? adapter.getItem(position) : null;
        if (appLongClickListener != null && item != null) {
            appLongClickListener.onAppLongClick(item);
        }
    }

    /**
     * 弹出「卸载 / 应用信息 / 重命名 / 取消」菜单。
     *
     * <p>用系统 {@link AlertDialog}（API 1+，不引资源）；四条动作走 setItems 列表，
     * 无触摸屏车机可用方向键遍历、确认键选中。条目口径见 {@link AppActionMenu}。
     */
    public void showActionMenu(final AppItem item) {
        if (item == null) {
            return;
        }
        dismissActionMenu();
        String[] actions = new String[AppActionMenu.count()];
        for (int i = 0; i < actions.length; i++) {
            actions[i] = getContext().getString(AppActionMenu.labelResAt(i));
        }
        actionDialog = new AlertDialog.Builder(getContext())
                .setTitle(item.getLabel())
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dispatchAction(item, AppActionMenu.actionOf(which));
                    }
                })
                .create();
        actionDialog.show();
    }

    /** 菜单动作 → 回调；取消项（{@link AppActionMenu#ACTION_NONE}）只关菜单。 */
    private void dispatchAction(AppItem item, int action) {
        if (appActionListener == null) {
            return;
        }
        if (action == AppActionMenu.ACTION_UNINSTALL) {
            appActionListener.onUninstall(item);
        } else if (action == AppActionMenu.ACTION_INFO) {
            appActionListener.onAppInfo(item);
        } else if (action == AppActionMenu.ACTION_RENAME) {
            appActionListener.onRename(item);
        }
    }

    private int baseContentPaddingBottom = -1;

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // 的底留白上，令底部 HintBar 严格留在可用窗口 y<=720 内，同时外层面板底仍铺满全屏。
        View content = getChildCount() > 0 ? getChildAt(0) : null;
        if (content != null) {
            if (baseContentPaddingBottom < 0) {
                baseContentPaddingBottom = content.getPaddingBottom();
            }
            PagePanelStyle.applyUsableBottomPadding(content, baseContentPaddingBottom,
                    heightMeasureSpec);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /** 关闭残留菜单（重复长按 / 宿主收起抽屉时调用），避免窗口泄漏。 */
    public void dismissActionMenu() {
        if (actionDialog != null) {
            actionDialog.dismiss();
            actionDialog = null;
        }
    }

    /**
     * 日夜档：换<b>底</b>、标题字色与分隔线色。
     *
     * {@code setBackgroundResource(R.drawable.bg_drawer_panel)}——<b>同一张</b>底，
     * 只有标题字色不同。于是「切档」这件事实际上只换了字、<b>底没换</b>：
     * 日间档的标题被刷成纯白（#FFFFFFFF），却压在一块**恒深的**
     * {@code drawer_bg}（#F2131824）上——字换了、底没换，两档看上去几乎一样。
     *
     * <p><b>根因</b>：{@code bg_drawer_panel} 里的 {@code drawer_bg} 是**不分档**的
     * 深色常量，而 {@code values-night/} 在本工程永远不会被激活
     * （理由见 {@code daynight/DayNightApplier} 类注释）。
     *
     * <p><b>改法</b>：底改走 {@link PagePanelStyle#applyOpaqueGlassPanel}——
     * 它按档铺「**不透明规范底 + 玻璃三层**」（边缘折射 / 高光 / 厚度）+ 1dp 发丝边，
     * 日间是纯白规范底、夜间是纯黑规范底，底与字色终于<b>同档</b>。
     *
     * <p><b>为什么字色还要单独刷</b>：底换了，字必须跟着换——
     * 日间档是浅底，要深字；夜间档是深底，要浅字。
     * 改前那种「字换了底没换」是最坏的一种：两边都不对。
     *
     * 改前写的是 {@code Color.parseColor(...)} 的硬编码色值；改后标题走
     * {@link PageTextPalette#roleInk} 的 {@code ROLE_PRIMARY}、分隔线走
     * {@link SoftGlassScheme#ROLE_DIVIDER}。**一个色值都没有新增**，
     * 取的全是色板里已有的那一支（详见那两行上的注释）。
     *
     * @param dayNightMode {@link DayNightHelper#MODE_DAY} / {@link DayNightHelper#MODE_NIGHT}
     */
    public void setDayNightMode(int dayNightMode) {
        this.currentDayNightMode = dayNightMode;
        final boolean day = dayNightMode == DayNightHelper.MODE_DAY;
        final boolean night = !day;
        setTag(R.id.tag_owns_background, Boolean.TRUE);
        if (drawerDivider != null) {
            drawerDivider.setBackgroundColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_DIVIDER, day ? 0 : 1));
        }
        PageTextPalette.apply(this, night);
        if (tvDrawerTitle != null) {
            tvDrawerTitle.setTextColor(PageTextPalette.roleInk(getContext(),
                    PageTextPalette.ROLE_PRIMARY, night));
        }
        tintCloseButton(night);
        tintSearchBox(night);
        if (tvAppCount != null) {
            tvAppCount.setBackground(null);
        }
        LocalTextBackdrop.applyFrostedGlass(this, night, true, new Runnable() {
            @Override
            public void run() {
                applyBadgeInk();
            }
        });
        adapter.setNight(night);
    }

    private void tintCloseButton(boolean night) {
        if (!(btnDrawerClose instanceof ViewGroup)) {
            return;
        }
        int padL = btnDrawerClose.getPaddingLeft();
        int padT = btnDrawerClose.getPaddingTop();
        int padR = btnDrawerClose.getPaddingRight();
        int padB = btnDrawerClose.getPaddingBottom();
        btnDrawerClose.setBackgroundResource(night
                ? R.drawable.bg_music_btn_selector : R.drawable.bg_music_btn_day);
        btnDrawerClose.setPadding(padL, padT, padR, padB);
        int ink = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0);
        ViewGroup group = (ViewGroup) btnDrawerClose;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof ImageView) {
                ((ImageView) child).setColorFilter(ink);
            } else if (child instanceof TextView) {
                ((TextView) child).setTextColor(ink);
            }
        }
    }

    /**
     * 搜索框按档换底与字（BUG-14 配套）。
     *
     * <p>布局里写的 {@code @drawable/input} 是深底那一支（夜间档用）；
     * 日间档抽屉铺的是白规范底，深底输入框嵌在里面黑白混杂（工具箱页
     * {@code ToolboxWiring#applyInputChrome} 修的就是同一个问题，口径一致：
     * 夜间 {@code input} / 日间 {@code input_day}，字与 hint 走既有语义令牌，
     * 不新增任何色值）。换背景后重设 padding，避免被 drawable 的默认 padding 抹掉。
     */
    private void tintSearchBox(boolean night) {
        if (etSearch == null) {
            return;
        }
        int padL = etSearch.getPaddingLeft();
        int padT = etSearch.getPaddingTop();
        int padR = etSearch.getPaddingRight();
        int padB = etSearch.getPaddingBottom();
        etSearch.setBackgroundResource(night ? R.drawable.input : R.drawable.input_day);
        etSearch.setPadding(padL, padT, padR, padB);
        etSearch.setTextColor(PageTextPalette.roleInk(getContext(),
                PageTextPalette.ROLE_PRIMARY, night));
        etSearch.setHintTextColor(PageTextPalette.roleInk(getContext(),
                PageTextPalette.ROLE_MUTED, night));
    }

    private void applyBadgeInk() {
        if (tvAppCount == null) {
            return;
        }
        boolean day = currentDayNightMode == DayNightHelper.MODE_DAY;
        boolean night = !day;
        int candidate = androidx.core.content.ContextCompat.getColor(
                getContext(), badgeCountColorRes(day));
        tvAppCount.setTextColor(BlurGlassPanel.contrastSafeColor(this, tvAppCount, night, candidate));
    }

    /** 抽屉展开时按当前壁纸与日夜档重刷一次玻璃底，避免启动期未解码或换壁纸后停在旧底。 */
    public void refreshGlassBackdrop() {
        setDayNightMode(currentDayNightMode);
    }

    /**
     * 灌入应用列表并刷新网格。
     *
     * <p>主线程断言：{@code LauncherManager.loadInstalledApps} 的扫码线程已经把回调
     * post 回主线程，但宿主可能在别的时机（卸载回跳）直接调进来，这里再兜一次——
     * 老车机 API 19 上 GridView 从非 UI 线程 notifyDataSetChanged 会直接崩。
     *
     * <p>列表非空时顺手收起「正在加载」提示；空列表换成「本机没有可打开的应用」，
     * 让用户看到的是结论而不是一片空白。
     */
    /**
     * 在抽屉底部挂一条一次性提示（宿主判定该不该显；本类只负责装入与焦点）。
     *
     * <p><b>为什么提示条放抽屉里而不是叠在抽屉上面</b>：提示讲的就是抽屉里的事
     * （长按图标），它跟抽屉一起开一起关，BACK 收抽屉时提示跟着走，
     * 不会留下一个没人管的浮层。
     *
     * @param text          提示文案（宿主从 strings.xml 取）
     * @param onAcknowledge 确认动作（宿主在里面落盘「看过了」）
     */
    public void showFirstTimeHint(CharSequence text, Runnable onAcknowledge) {
        ViewGroup host = findViewById(R.id.fl_drawer_hint_host) instanceof ViewGroup
                ? (ViewGroup) findViewById(R.id.fl_drawer_hint_host) : null;
        // 抽屉自己的挂载点（fl_drawer_hint_host）与桌面根是两个容器，各挂一条互不影响；
        // 这里沿用默认 id，不占 ids.xml 里那两个「桌面根专用」的身份 id。
        firstTimeHint = HintBar.attach(host, 0, text, onAcknowledge);
    }

    /** 提示条此刻是否可见（宿主判焦点归属用）。 */
    public boolean isFirstTimeHintShowing() {
        return firstTimeHint != null && firstTimeHint.isShowing();
    }

    public void setApps(List<AppItem> apps) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final List<AppItem> snapshot = apps;
            post(new Runnable() {
                @Override
                public void run() {
                    setApps(snapshot);
                }
            });
            return;
        }
        loadedOnce = true;
        if (adapter != null) {
            adapter.setData(apps);
            adapter.applyFilter(searchQuery);
        }
        int count = itemCountOf(apps);
        if (tvAppCount != null) {
            tvAppCount.setText(getContext().getString(R.string.drawer_app_count, count));
        }
        showHint(hintResFor(count, true));
        if (isShown()) {
            focusFirst();      // 列表刚到时焦点可能还悬在容器上，补一次落到第一格
        }
    }

    /**
     * 搜索栏文字变化：记住当前关键词并让网格立即重过滤（BUG-14）。
     *
     * <p>数量徽章与提示行同时跟着过滤结果走——徽章显示「看得见几款」，
     * 过滤后一无所获时提示行换成「没有找到匹配的应用」，不再复用空态文案
     * （那句话会让人以为本机没有应用，与真相相矛盾）。
     *
     * @param query 当前搜索词；null 按空串处理
     */
    private void applySearch(String query) {
        searchQuery = query != null ? query.trim() : "";
        if (adapter == null) {
            return;
        }
        int shown = adapter.applyFilter(searchQuery);
        if (tvAppCount != null) {
            tvAppCount.setText(getContext().getString(R.string.drawer_app_count, shown));
        }
        showHint(shown == 0 ? R.string.drawer_search_empty : 0);
        if (isShown()) {
            focusFirst();
        }
    }

    /** 显示「正在加载」：打开抽屉时先给一句反馈，避免扫码未回时空面板。同时清空搜索框。 */
    public void showLoading() {
        // 每次打开抽屉重置搜索词，避免上次残留关键词遮住新打开时的全量列表
        searchQuery = "";
        if (etSearch != null) {
            etSearch.setText("");
        }
        if (tvAppCount != null) {
            tvAppCount.setText(getContext().getString(R.string.drawer_app_count, 0));
        }
        showHint(hintResFor(0, false));
    }


    /**
     * 列表条目数；{@code apps} 为 null 时算 0 条。
     *
     * <p>抽出来的理由很具体：{@code setApps(null)} 是宿主扫码失败时会走到的路径，
     * 而它紧接着要算「0 款应用」这句文案与空态提示——一次 NPE 就是每台车机都白屏。
     *
     * @param apps 应用清单，允许为 null
     * @return 条目数，非负
     */
    static int itemCountOf(List<AppItem> apps) {
        return apps != null ? apps.size() : 0;
    }

    /**
     * 抽屉底部提示行该显示哪条文案。
     *
     * <p><b>为什么分「加载中」与「真的空」两种</b>：两者用户感受完全不同——
     * 还在扫盘时说「本机没有可打开的应用」，等于在扫码完成前就下了一个错误结论。
     * 判据只有 {@code loadedOnce} 这一个布尔：收到过列表就算「有结论」。
     *
     * @param count      条目数
     * @param loadedOnce 是否已经收到过一次列表
     * @return 文案资源 id；0 表示收起提示行
     */
    static int hintResFor(int count, boolean loadedOnce) {
        if (!loadedOnce) {
            return R.string.drawer_loading;
        }
        return count == 0 ? R.string.drawer_empty : 0;
    }

    /**
     * 一屏能放几行（{@code GridView} 按列数自动换行）。
     *
     * <p>只用于单测核对分页边界：刚好满页（count 是列数整数倍）与少一条
     * （count = 列数 × n − 1）都必须算出同样的行数上限，不多出一行空行。
     *
     * @param count   条目数
     * @param columns 每行列数；≤0 时按 1 列算，避免除零
     * @return 行数，{@code count<=0} 时为 0
     */
    static int rowCountFor(int count, int columns) {
        if (count <= 0) {
            return 0;
        }
        int cols = columns > 0 ? columns : 1;
        return (count + cols - 1) / cols;
    }

    /**
     *
     * @param packageName 包名
     * @return true 表示这是本工程自己的图标
     */
    static boolean isOwnPackage(String packageName) {
        return SELF_PACKAGE.equals(packageName);
    }

    static int badgeCountColorRes(boolean day) {
        return day ? R.color.accent_blue_day : R.color.dock_accent;
    }

    /** 是否已经收到过一次列表（宿主用来决定要不要重新扫）。 */
    public boolean isLoaded() {
        return loadedOnce;
    }

    /**
     * 单条搜索匹配（BUG-14 抽出纯函数，生产与单测共用同一份）。
     *
     * <p>口径：关键词按小写比较，命中显示名（别名优先——{@code getLabel} 已是用户改过的名）
     * 或包名任意一处包含即算匹配；空关键词对任何条目都返回 true（不过滤）。
     * {@code null} 条目与 {@code null} 关键词都有确定行为，车机上扫码回来的脏数据不会崩。
     *
     * @param item        应用条目，允许为 null
     * @param lowerNeedle 已转小写的搜索词；null 按空串处理
     * @return true 表示该条目应留在过滤结果里
     */
    static boolean itemMatches(AppItem item, String query) {
        if (item == null) {
            return false;
        }
        // 自己 trim + lowercase：调用方传来的原始输入不一定规整，
        // 在这里统一处理比要求每个调用点都自己处理安全
        String needle = query != null ? query.trim().toLowerCase() : "";
        if (needle.isEmpty()) {
            return true;
        }
        String label = item.getLabel() != null ? item.getLabel().toLowerCase() : "";
        String pkg = item.getPackageName() != null ? item.getPackageName().toLowerCase() : "";
        return label.contains(needle) || pkg.contains(needle);
    }

    /**
     * 把焦点交给首个应用格子（无触摸屏车机打开抽屉后方向键要有落点）。
     *
     * <p>网格布局是异步的：刚 {@code setApps} 完时子项还没量出来，直接 requestFocus 会落空，
     * 因此 post 一帧再试；一格都没有（本机真没应用）时把焦点留在「返回桌面」按钮上，
     * 至少 BACK 之外还有一个能按的出口。
     */
    public void focusFirst() {
        post(new Runnable() {
            @Override
            public void run() {
                // 一次性提示在场时焦点归「知道了」（HintBar 自己会要焦点），网格让路；
                // 提示关掉后宿主会再调一次本方法，焦点才落回第一格
                if (firstTimeHint != null && firstTimeHint.isShowing()) {
                    return;
                }
                if (gvApps != null && gvApps.getChildCount() > 0) {
                    gvApps.getChildAt(0).requestFocus();
                } else if (btnDrawerClose != null) {
                    btnDrawerClose.requestFocus();
                }
            }
        });
    }

    /** 提示行显隐；{@code textRes} 为 0 表示收起。 */
    private void showHint(int textRes) {
        if (tvDrawerHint == null) {
            return;
        }
        if (textRes == 0) {
            tvDrawerHint.setVisibility(View.GONE);
            return;
        }
        tvDrawerHint.setText(textRes);
        tvDrawerHint.setVisibility(View.VISIBLE);
    }

    private class AppGridAdapter extends BaseAdapter {
        private final Context context;
        /** 全量列表：每次 setData 时保存，过滤以此为数据源。 */
        private final List<AppItem> fullList = new ArrayList<AppItem>();
        /** 当前展示的列表（过滤后或全量）。 */
        private final List<AppItem> list = new ArrayList<AppItem>();
        private boolean night;

        AppGridAdapter(Context context) {
            this.context = context;
        }

        /**
         * 切档：把当前档告诉适配器并让网格重画。
         *
         * <p>为什么要单独这一条路：`PageTextPalette.apply` 只刷「此刻已经存在」的视图树，
         * 网格格��是 `getView` 里才 inflate 出来的（比那次上色晚），
         * 于是格里的名字字色留在 XML 那一支（{@code @color/fg} 近白）上，
         * 日间档就成了白字压白底（实测 1.02:1）。详见
         * {@link AppDrawerView#setDayNightMode(int)} 上那段注释。
         *
         * <p>{@code notifyDataSetChanged()} 让每一格重新走 {@code getView}，
         * 字色于是跟着当档一起重画——这是「切档」唯一可靠的落点。
         *
         * @param night true 表示夜间档
         */
        void setNight(boolean night) {
            if (this.night == night) {
                return;
            }
            this.night = night;
            notifyDataSetChanged();
        }

        void setData(List<AppItem> apps) {
            fullList.clear();
            if (apps != null) {
                fullList.addAll(apps);
            }
            applyFilter("");
        }

        /**
         * 按搜索词重建展示列表（BUG-14）。
         *
         * <p>匹配口径与展示一致：应用别名（用户改过名后 {@code getLabel} 已是别名）
         * 与包名都参与匹配——车机上很多应用显示名是英文，用户记不住显示名但记得包名
         * 里的片段（如 {@code ecarx}）的场景要能搜到。大小写不敏感；空白词等于不过滤。
         *
         * @param query 搜索词；空白按不过滤处理
         * @return 过滤后剩下的条目数
         */
        int applyFilter(String query) {
            String needle = query != null ? query.trim().toLowerCase() : "";
            list.clear();
            for (int i = 0; i < fullList.size(); i++) {
                AppItem item = fullList.get(i);
                if (needle.isEmpty() || matches(item, needle)) {
                    list.add(item);
                }
            }
            notifyDataSetChanged();
            return list.size();
        }

        /** 单条匹配：委托外层静态纯函数，单测覆盖那里即可。 */
        private boolean matches(AppItem item, String lowerNeedle) {
            return AppDrawerView.itemMatches(item, lowerNeedle);
        }

        @Override
        public int getCount() {
            return list.size();
        }

        @Override
        public AppItem getItem(int position) {
            return (position >= 0 && position < list.size()) ? list.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(context).inflate(R.layout.item_drawer_app, parent, false);
                holder = new ViewHolder();
                holder.ivIcon = convertView.findViewById(R.id.iv_app_icon);
                holder.tvLabel = convertView.findViewById(R.id.tv_app_label);
                // 浅色圆角底衬与 Dock 槽位共用同一份自绘实现（§9.4 第 4 条）：
                // 抽屉面板也是深色，深色图标直接贴上去同样看不见
                holder.plate = new AppIconPlate(context);
                holder.ivIcon.setImageDrawable(holder.plate);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            AppItem item = getItem(position);
            if (item != null) {
                holder.tvLabel.setText(item.getLabel());
                holder.plate.setIcon(iconOf(item), isOwnPackage(item.getPackageName()));
            }
            convertView.setBackgroundResource(night
                    ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector);
            holder.tvLabel.setTextColor(SoftGlassScheme.color(context.getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
            // 抽屉项参与焦点遍历：焦点描边呼吸 + 按压反馈（两者都幂等，
            // convertView 复用时会跳过已挂过的项）
            FocusBreathMotion.bind(convertView);
            PressFeedbackMotion.attach(convertView);
            convertView.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onAppClicked(position);
                }
            });
            // 长按与单击同一套「挂在 item 视图自身」的路子：GridView 的 OnItemLongClickListener
            // 在 API 19 上同样受 hasFocusable() 影响，收不到回调。
            convertView.setLongClickable(true);
            convertView.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    onAppLongClicked(position);
                    return true;
                }
            });
            return convertView;
        }

        /**
         * 图标：运行时从 {@code PackageManager} 取该应用自己的图标（{@link AppIcons}），
         * 取不到 / 已卸载 / 抛异常时返回 null，由 {@link AppIconPlate} 在浅色板上画通用应用轮廓。
         *
         * <p>不再按包名硬编码 5 个固定图标：那样只会让「高德 / 音乐 / 360 / 设置 / 工具箱」
         * 之外的几百个应用全变成同一个默认图标，用户认不出自己装了什么。
         */
        private android.graphics.drawable.Drawable iconOf(AppItem app) {
            return AppIcons.resolve(context, app != null ? app.getPackageName() : null).icon();
        }

        private class ViewHolder {
            ImageView ivIcon;
            TextView tvLabel;
            /** 浅色圆角底衬：与 Dock 槽位同一份自绘实现，抽屉里每格一个实例。 */
            AppIconPlate plate;
        }
    }
}
