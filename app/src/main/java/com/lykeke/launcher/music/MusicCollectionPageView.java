package com.lykeke.launcher.music;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.ViewGroup;

import com.lykeke.launcher.R;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么三个页面共用一个骨架</b>：三页的版式完全一样——标题行、动作条、
 * 列表、状态块；差别只在「列表里画什么」与「有哪些动作」。写成三个平行的 View 类
 * 就是三份显隐逻辑、三份配色逻辑、三份五态判定——改一次行高要改三处，
 * 而三处迟早会走样。这里把<b>会走样的部分</b>（配色 / 五态 / 焦点链 / 日夜档）收在一处，
 * 三个页面只提供「数据」与「动作」。
 *
 * <p><b>两种摆法</b>：
 * <ul>
 *   <li><b>独立页</b>（队列页）：整页自带标题与分隔线；</li>
 *   <li><b>嵌进曲库页</b>（收藏 / 歌单）：曲库页自己有标题与分隔线，
 *       本页只出内容区——{@link #setChromeVisible(boolean)} 把标题行与分隔线藏掉。</li>
 * </ul>
 *
 * <p><b>五态</b>：正常 / 空 / 错误 / 加载。每态都要有一句人话原因。
 *
 * <p><b>方向键</b>：上下在列表内浏览（由 {@link FocusChain} 显式接链，不靠几何搜索——
 * ScrollView 会先命中，几何搜索会跳格）；BACK 回上一级。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
abstract class MusicCollectionPageView extends LinearLayout implements IThemeApplier.Listener {

    /** 页面内容形态：列表。 */
    protected static final int MODE_LIST = 0;
    /** 页面内容形态：某个歌单的曲目。 */
    protected static final int MODE_DETAIL = 1;

    /** 当前内容形态。 */
    protected int mode = MODE_LIST;

    private LinearLayout rowHost;
    private LinearLayout actionBar;
    private View listBox;
    private View stateBox;
    private TextView stateTitle;
    private TextView stateHint;
    private View titleRow;
    private View divider;

    /** 当前是否夜间档（行底 drawable 选哪一支）。 */
    protected boolean night;

    /**
     * 那一行就成为「记忆行」。动作条里的「作用在某一行」的那些片
     * （上移 / 下移 / 重命名 / 删除）作用在**它**身上。
     *
     * <p><b>为什么不能只认「当前焦点所在行」</b>：按动作片的那一瞬间，
     * 焦点必然在动作片自己身上，不在任何一行里 →
     * 找不到作用对象 → 键是死的（复审实测：动作条四枚片全按了没反应）。
     * 焦点模型里没有一条键路径能同时满足「某行持焦」与「触发动作条」。
     *
     * <p><b>为什么不清除</b>：焦点从列表走到动作条时，记忆行还在；
     * 用户上移到动作条按确定，作用的就是刚才走过的那一行——
     * 这正是「方向键走完全程」要的行为。
     *
     * <p><b>-1 = 还没定过</b>：这时那些片**不画**（画出来按了没反应）。
     */
    private int rememberedRow = -1;

    /**
     * 正在重接焦点链 / 重画动作条（防重入闸）。
     *
     * <p><b>为什么需要</b>：重画会给新控件装焦点监听，而平台在**装监听的那一刻**
     * 若控件已经拿着焦点，会立刻回调一次 {@code onFocusChange}。
     * 于是「重画 → 装监听 → 立刻回调 → 又重画」会绕起来，
     * 动作条里就会积出两套片（实测：夜档的动作条里出现 8 枚片）。
     */
    private boolean relinking;

    /** 列表内容空（决定空态文案）。 */
    private boolean emptyContent;
    /** 读数据失败（决定错误态文案）。 */
    private boolean failed;
    /** 正在读（决定加载态文案）。 */
    private boolean loading;

    protected MusicCollectionPageView(Context context) {
        super(context);
        setOrientation(VERTICAL);
    }

    /** 装页面：铺视图、接日夜档、刷一次配色。子类在 super 之后填内容。 */
    protected void onPageReady() {
        collectViews();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
        applyPalette();
    }

    /**
     * 标题行（页面级的那一行）。
     *
     * <p><b>为什么留一个字段而不是每次 findViewById</b>：标题要在两个时机设
     * ——构造时一次、切日夜时可能要重来一次。留个字段省一次遍历。
     */
    private TextView titleText;

    /** 待设的标题 res（视图晚于 setTitle 就绪时用）。 */
    private int pendingTitleRes;
    /** 捡起布局里的视图。 */
    private void collectViews() {
        rowHost = findViewById(R.id.ll_music_collection_rows);
        actionBar = findViewById(R.id.ll_music_collection_actions);
        listBox = findViewById(R.id.sv_music_collection_list);
        stateBox = findViewById(R.id.ll_music_collection_state);
        stateTitle = findViewById(R.id.tv_music_collection_state_title);
        stateHint = findViewById(R.id.tv_music_collection_state_hint);
        titleRow = findViewById(R.id.tv_music_collection_title);
        titleText = titleRow instanceof TextView ? (TextView) titleRow : null;
        divider = findViewById(R.id.v_music_collection_divider);
        applyPendingTitle();
    }

    /** 日夜档变了：重刷整页配色。 */
    @Override
    public void onThemeChanged(ThemeColors colors) {
        applyPalette();
    }

    /**
     * 按日夜档取色（全部走 {@code sg_*} 双档令牌）。
     *
     * <p>页根底、主文字、次文字、弱文字、分隔线五档全部按档取，
     */
    private void applyPalette() {
        int mode = PageNightMode.mode();
        night = mode == 1;
        // + 顶高光 + card_radius），与音乐页、曲库页、桌面卡片同一套材质。
        // 底下两层都铺——布局根在 XML 里自带底色，只铺一层会被盖住。
        PageGlassSurface.apply(this, getChildCount() > 0 ? getChildAt(0) : null, night);
        // 按实测面亮度挑墨色（界面规范.md §12B）。
        // 页内那几段自带底（bg_music_library_row_* 的行底）的不归它管——
        // 那些行底是近透明的，字色照旧按档走。
        com.lykeke.launcher.ui.PageGlassInk.apply(this, night);
        if (stateTitle != null) {
            stateTitle.setTextColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        }
        if (stateHint != null) {
            stateHint.setTextColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        }
        if (titleRow instanceof TextView) {
            ((TextView) titleRow).setTextColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        }
        if (divider != null) {
            divider.setBackgroundColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_DIVIDER, mode));
        }
        // **顺序要紧**：先重画（动作条会被重建），再给动作条上色。
        //
        // 反过来的话（先 tint 再 render）新建出来的那几枚片拿不到字色——
        // 切到夜间档时动作条的字还是日间那一档的深灰，在黑底上几乎看不见。
        // 实测：夜档的动作条片全是深灰字，压在黑底上读不出来。
        renderRows();
        tintActionBar(mode);
        applyAccentPalette(mode);
        applyState();
        MusicGlassInk.adapt(this, night);
    }

    /**
     * 动作条是不是在列表<b>上方</b>（默认是）。
     *
     * <p><b>为什么要有这个口</b>：收藏 / 歌单 / 队列三页的动作条在顶部
     * （新建 / 重命名 / 删除是「进入这一页就要用的」）；
     * 分组详情页的动作在底部（播放 / 加入队列 / 收藏是「看完这一组再按的」）。
     * 焦点链要跟着这个差别走：
     * <ul>
     *   <li>动作条在上：动作条 → 第一行 → …… → 最后一行（到底停住）；</li>
     *   <li>动作条在下：最后一行 → 动作条 → 最后一行（回到顶部走不动也不丢）。</li>
     * </ul>
     * 写成两套焦点链就是两处会走样的地方；这里只留一个开关。
     *
     * @return true 表示动作条在列表上方
     */
    protected boolean actionBarAboveRows() {
        return true;
    }

    /**
     * 进页面时焦点是不是落在动作条上（默认是）。
     *
     * <p>详情页的主体是曲目列表，焦点落第一行更顺手。
     *
     * @return true 表示落在动作条第一枚上
     */
    protected boolean focusOnActionBar() {
        return true;
    }

    /**
     * 额外的上色钩子（子类覆写）。
     *
     * <p>基类只认自己那几个角色（页根底 / 标题 / 状态两行 / 分隔线）；
     * 子类自己多出来的控件（详情页的副标题与封面位）在这里按档刷。
     *
     * @param mode 日夜档（0 日 / 1 夜）
     */
    protected void applyAccentPalette(int mode) {
    }

    /** 动作条里各枚动作片的字色。 */
    private void tintActionBar(int mode) {
        if (actionBar == null) {
            return;
        }
        for (int i = 0; i < actionBar.getChildCount(); i++) {
            View child = actionBar.getChildAt(i);
            if (child instanceof TextView) {
                ((TextView) child).setTextColor(SoftGlassScheme.color(getResources(),
                        SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
            }
        }
    }

    /** 当前档的行底 drawable（近透明三层 + 焦点框）。 */
    protected int rowBackgroundRes() {
        return night ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day;
    }

    /** 列表容器。 */
    protected LinearLayout rows() {
        return rowHost;
    }

    /** 动作条容器。 */
    protected LinearLayout actions() {
        return actionBar;
    }

    /**
     * 隐藏标题行与分隔线（嵌进曲库页时用——那两件由曲库页出）。
     *
     * @param visible true 表示本页自带标题（独立页）
     */
    public void setChromeVisible(boolean visible) {
        if (titleRow != null) {
            titleRow.setVisibility(visible ? VISIBLE : GONE);
        }
        if (divider != null) {
            divider.setVisibility(visible ? VISIBLE : GONE);
        }
    }

    /**
     * 填标题文案。
     *
     * <p><b>为什么存一份再设</b>：标题可能在 {@link #onPageReady()} 之前就被设一次
     * （子类构造里的顺序），那时视图还没捡起来。
     * 实拍抓出来的问题：队列页整屏没有「播放队列」这四个字——
     * {@code setTitle} 在 {@code collectViews()} 之前跑，{@code titleRow} 还是 null，
     * 标题被静默丢掉了。
     *
     * <p>于是这里先把 res id 记下来，视图捡起来之后补设一次。
     */
    public void setTitle(int titleRes) {
        pendingTitleRes = titleRes;
        if (titleText != null) {
            titleText.setText(titleRes);
        }
    }

    /** 捡起标题行时补设一次标题（视图晚于 setTitle 就绪的情形）。 */
    private void applyPendingTitle() {
        if (pendingTitleRes != 0 && titleText != null) {
            titleText.setText(pendingTitleRes);
        }
    }

    /** 刷新整页：重铺行 + 判五态。 */
    public void refresh() {
        renderRows();
        applyState();
        relinkFocus();
        MusicGlassInk.adapt(this, night);
    }

    /**
 * 铺行与动作条。
 *
 *
 * <p>动作条里那几枚「作用在某一行」的片（重命名 / 删除 / 上移 / 下移 / 移除），
 * 要先知道**这一页有几行**才知道该不该画、作用在哪一行。
 * 原来先画动作条、后铺行 —— 画的那一刻列表还是空的，
 * 于是「默认第一行」这条兜底不生效，片被无条件画出来，
 * 按下去作用对象是空 = 静默 no-op（本工程明令禁止的「画出来按了没反应」）。
 *
 * <p><b>防重入闸</b>：动作条里每加一枚片，若那枚片恰好拿到了焦点，
 * 平台会**同步**回调它的 {@code onFocusChange} → 记忆行变了 → 又调
 * {@code renderActions()} → 又加四枚片……于是动作条里积出两套。
 * 实测（夜档切档后）：动作条里 8 枚片，前一套深灰字、后一套正常色。
 */
    private void renderRows() {
        relinking = true;
        try {
            if (rowHost != null) {
                rowHost.removeAllViews();
                renderContent();
            }
            // 行铺好了，再画动作条 —— 那时「有几行」已经确定。
            renderActions();
        } finally {
            relinking = false;
        }
    }

    /** 重建行内容（子类实现）。 */
    protected abstract void renderContent();

    /** 重建动作条（子类实现：每页的动作不同）。 */
    protected abstract void renderActions();

    // 注：原来还有一个 focusedRowIndex()（从焦点树反查焦点在哪一行），
    // 「焦点落在哪一行」与「动作作用在哪一行」本来就是两件事：
    // 前者是焦点框的位置，后者是动作的对象。

    /**
     * 重接焦点链：动作条 → 列表第一行 → …… → 列表最后一行 → 动作条。
     *
     * <p><b>为什么必须显式接</b>：列表在 {@code ScrollView} 里，ScrollView 是
     * {@code focusable=false} 的大矩形，几何焦点搜索会先命中它，于是从动作条按 DOWN
     * 要么丢焦点、要么跳过整片列表落到几何最远处（ui/FocusChain 的类注释有实测记录）。
     *
     * <p><b>为什么不能直接用 {@link FocusChain#link}</b>：它按几何位置串链，
     * 而一行的两个焦点站（body 与行尾动作片）**横向并排**，几何排序会把它们排成
     * 「body1 → 动作1 → body2 → 动作2」——按 DOWN 从第一行的正文跳到第一行的动作片，
     * 走两下才下一行。这里改成**按行串**：同一行的动作片横向连（左右键走），
     * 纵向一律走「下一行的同一站」。
     */
    private void relinkFocus() {
        if (rowHost == null || relinking) {
            return;
        }
        linkRows();
        View head = firstAction();
        View first = firstBody();
        View last = lastBody();
        if (!actionBarAboveRows()) {
            // 动作条在**下**方：链条是「最后一行 → 动作条 → 最后一行」一圈。
            // 上下键在列表里照旧走（行 → 行），到底之后按 DOWN 就落到动作条上，
            // 从动作条按 UP 回到最后一行——**不丢焦点**，也不跳到几何最远处。
            if (last != null && head != null) {
                last.setNextFocusDownId(idOf(head));
                head.setNextFocusUpId(idOf(last));
            }
            return;
        }
        if (head != null && first != null) {
            head.setNextFocusDownId(idOf(first));
            first.setNextFocusUpId(idOf(head));
        }
        if (last != null) {
            last.setNextFocusDownId(idOf(last));
        }
    }

    /**
     *
     * @return 第一个可获焦行的正文站；一行都没有时返回 null
     */
    private View firstBody() {
        int[] rows = focusableRows();
        return rows.length == 0 ? null : bodyOfRow(rows[0]);
    }

    /** 最后一条<b>带焦点站</b>的行的正文。 */
    private View lastBody() {
        int[] rows = focusableRows();
        return rows.length == 0 ? null : bodyOfRow(rows[rows.length - 1]);
    }

    /**
     * 页面里<b>最靠上</b>那个焦点站（动作条第一枚 / 第一行正文）。
     *
     * <p><b>为什么需要这个口</b>：嵌进曲库页的那几页（收藏 / 歌单 / 最近 / 详情）
     * 要把自己最上面那个焦点站与曲库页的页签行接上——
     * 用户在内容区里按 UP 能回到页签行，才又能左右换页签
     * （内容区的动作条上有横向并排的片，RIGHT 在那些片之间走就回不到页签行）。
     *
     * @return 最靠上的焦点站；这一页没有可获焦的东西时返回 null
     */
    protected View topFocusStation() {
        View head = actionBarAboveRows() ? firstAction() : null;
        return head != null ? head : firstBody();
    }

    /**
     * 把这一页最上面那个焦点站的 UP 接走（接给页签行那一侧）。
     *
     * <p><b>为什么要有这个口</b>：本页自己接的链是
     * 「动作条第一枚 ⇄ 第一行正文」（动作条在上时）或
     * 「最后一行 → 动作条 → 最后一行」（动作条在下时）。
     * 但嵌进曲库页时，**最上面那个焦点站按 UP 应该回页签行**——
     * 否则用户在内容区里按 UP 永远回不到那七片，
     * 「左右键在七片之间走」这条交互就断了。
     *
     * @param targetId 上面那个焦点站
     */
    void linkTopUp(int targetId) {
        View top = topFocusStation();
        if (top != null && targetId != View.NO_ID) {
            top.setNextFocusUpId(targetId);
        }
    }

    /**
     * 把焦点交给本页的入口（动作条第一枚 / 第一行正文）。
     *
     * <p><b>为什么必须显式抢焦点</b>：收藏页与歌单页是**嵌进曲库页内容区**的，
     * 不是独立的全屏页。曲库页的焦点在顶部的六片上，
     * 焦点不会自动往下掉进嵌进来的那一块——
     * 实测：切到「歌单」片之后连按 DOWN，焦点一直在片上走，列表进不去。
     *
     * <p><b>为什么落在动作条第一枚</b>：动作条是这一页的**入口**
     * （新建 / 重命名 / 删除 / 回到歌单），列表在它下面。
     * 先落在入口上，用户第一次按 DOWN 就进列表。
     */
    public void takeFocus() {
        View head = focusOnActionBar() ? firstAction() : null;
        if (head == null) {
            head = firstBody();
        }
        if (head == null) {
            return;
        }
        final View target = head;
        target.post(new Runnable() {
            @Override
            public void run() {
                // 直接返回 false（本页的行是不可获焦的 touchFocus 之外的可点条目），焦点落空。
                target.requestFocusFromTouch();
            }
        });
    }

    /**
     * 按行串链：body 纵向走「下一行的 body」，动作片纵向走「下一行的动作片」，
     * 横向 body → 动作片 → body。
     *
     * 行容器里除了曲目行还夹着<b>组头</b>——组头是不可获焦的一句说明。
     * 若照旧按「子视图下标 +1」串链，上一组最后一行的 DOWN 会指向一个没有焦点站的组头，
     * 结果就是「链接没设上，退回几何搜索」，按一下 DOWN 跳到屏幕最远的地方。
     * 所以先筛出有正文站的行，再在它们之间串。
     */
    private void linkRows() {
        int[] rows = focusableRows();
        for (int k = 0; k < rows.length; k++) {
            int i = rows[k];
            View body = bodyOfRow(i);
            View action = actionOfRow(i);
            if (body == null) {
                continue;
            }
            if (action != null) {
                body.setNextFocusRightId(idOf(action));
                action.setNextFocusLeftId(idOf(body));
            }
            // 装焦点监听时平台可能**立刻**回调（控件已经拿着焦点），
            // 于是会绕回「重画动作条」。这段在闸里跑，回调里那层闸会把它挡掉。
            relinking = true;
            try {
                rememberRowOnFocus(dataIndexOfRow(i), body);
                if (action != null) {
                    rememberRowOnFocus(dataIndexOfRow(i), action);
                }
            } finally {
                relinking = false;
            }
            if (k + 1 < rows.length) {
                View nextBody = bodyOfRow(rows[k + 1]);
                View nextAction = actionOfRow(rows[k + 1]);
                if (nextBody != null) {
                    body.setNextFocusDownId(idOf(nextBody));
                    nextBody.setNextFocusUpId(idOf(body));
                }
                if (action != null && nextAction != null) {
                    action.setNextFocusDownId(idOf(nextAction));
                    nextAction.setNextFocusUpId(idOf(action));
                }
            }
        }
    }

    /**
     *
     * <p>队列页的组头是一句不可获焦的说明，必须跳过；其余页面每行都有正文站，
     */
    private int[] focusableRows() {
        if (rowHost == null) {
            return new int[0];
        }
        int count = rowHost.getChildCount();
        int[] all = new int[count];
        int size = 0;
        for (int i = 0; i < count; i++) {
            if (bodyOfRow(i) != null) {
                all[size++] = i;
            }
        }
        int[] out = new int[size];
        System.arraycopy(all, 0, out, 0, size);
        return out;
    }

    /**
     * 行容器下标 → <b>数据</b>下标。
     *
     * <p><b>为什么两者会不一样</b>：队列页的行容器里夹着组头，第 3 个子视图可能是
     * 「第 1 首」。而动作用的是<b>数据下标</b>（{@code PlayQueue#move} 的参数），
     * 拿子视图下标去动就会挪错一行——而且界面上看着「挪了一格」，很难发现挪错了谁。
     *
     * <p>默认恒等（其余页面没有夹层）；队列页覆写成「数一数它前面有几条曲目行」。
     *
     * @param rowIndex 行容器里的下标
     * @return 数据下标
     */
    protected int dataIndexOfRow(int rowIndex) {
        return rowIndex;
    }

    /**
     * 给某一行的某一站装上「获焦即记住这一行」的监听。
     *
     * <p>行被重画时（换页 / 刷新）监听要重装 —— 所以这段在 {@link #linkRows()} 里，
     * 每重画一次装一次。
     *
     * @param index 行下标
     * @param station 该站控件
     */
    private void rememberRowOnFocus(final int index, View station) {
        station.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus || rememberedRow == index || relinking) {
                    return;
                }
                rememberedRow = index;
                // 动作条里「作用在某一行」的那几枚片**随记忆行变**：
                // 例如歌单页的记忆行是内置「喜欢」时，「重命名 / 删除」不画
                // （内置不可改名不可删）。记忆行变了，动作条要重画一遍。
                //
                // **重画时要防重入**：重画会重建行与动作条，
                // 重建过程里又会给新控件装焦点监听 —— 若此时某片正拿着焦点，
                // 装监听那一刻平台会立刻回调一次 onFocusChange，
                // 于是又进这里、又重画一遍……（实测：动作条里出现两套片，
                // 一套是深灰字一套是正常色）。
                // 所以重画期间立一个闸。
                relinking = true;
                try {
                    renderActions();
                } finally {
                    relinking = false;
                }
                relinkFocus();
            }
        });
    }

    /**
 * 记忆行（动作条里的片作用在它身上）。
 *
 * @return 记忆行的下标；这一页**没有行**时返回 {@code -1}
 */
    protected int rememberedRowIndex() {
        if (rememberedRow >= 0) {
            return rememberedRow;
        }
        // 还没走过任何一行时，**默认第一行**。
        //
        // 为什么不是「-1（不画那几枚片）」：那样的话，用户一打开就直奔动作条时，
        // 上移/下移/移除这三枚片要么不画（用户不知道有这功能）、
        // 要么画了按了没反应（本工程反复禁止的坑）。
        // 默认第一行：这三枚片**永远有对象**，按下去动的是第一行——
        // 用户想动别的行，先用方向键走到那一行，记忆行就换成它了。
        //
        // **判据是「数据行数」不是「行容器里几个子视图」**
        // 行容器是空的（内容被状态块顶掉了），但那是**没有行**，
        // 不是「还没走过行」——那几枚片**不该画**。
        return dataRowCount() > 0 ? 0 : -1;
    }

    /**
     * 这一页有**几行数据**（不是行容器里几个子视图）。
     *
     * <p>子类覆写：收藏页 = 收藏条数；歌单页 = 歌单条数（详情态 = 曲目数）；
     * 队列页 = 队列长度。
     *
     * <p><b>为什么不能看行容器</b>：空态 / 错误态 / 加载态下
     * 列表区被状态块盖住、行容器是空的，但那是「没有行」而不是「还没选行」。
     * 用行容器判会把「没有行」误当成「有行」，于是那几枚片被画出来、
     * 按了作用对象为空 —— 本工程明令禁止的「画出来按了没反应」。
     *
     * @return 数据行数
     */
    protected int dataRowCount() {
        return rowHost == null ? 0 : rowHost.getChildCount();
    }

    /** 第 index 行的正文站（行内第一个可获焦的子视图）。 */
    private View bodyOfRow(int index) {
        return focusStation(rowHost, index, 0);
    }

    /** 第 index 行的动作站（行内第二个可获焦的子视图）。 */
    private View actionOfRow(int index) {
        return focusStation(rowHost, index, 1);
    }

    /**
     * 取某一行里第 station 个可获焦子视图。
     *
     * @param rowHost 行容器
     * @param index   行下标
     * @param station 0 = 正文 / 1 = 动作
     * @return 该站；不存在时返回 null
     */
    private View focusStation(LinearLayout rowHost, int index, int station) {
        if (rowHost == null || index < 0 || index >= rowHost.getChildCount()) {
            return null;
        }
        View row = rowHost.getChildAt(index);
        if (!(row instanceof android.view.ViewGroup)) {
            return null;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) row;
        int seen = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!child.isFocusable() || child.getVisibility() != VISIBLE) {
                continue;
            }
            if (seen == station) {
                return child;
            }
            seen++;
        }
        return null;
    }

    /** 控件 id，没有就补一个（与 {@link FocusChain} 同一口径）。 */
    private int idOf(View view) {
        if (view.getId() == View.NO_ID) {
            view.setId(View.generateViewId());
        }
        return view.getId();
    }

    /** 动作条里第一枚可见动作片（作为焦点链的入口）。 */
    private View firstAction() {
        if (actionBar == null) {
            return null;
        }
        for (int i = 0; i < actionBar.getChildCount(); i++) {
            View child = actionBar.getChildAt(i);
            if (child.getVisibility() == VISIBLE) {
                return child;
            }
        }
        return null;
    }

    // ---------------- 五态 ----------------

    /**
     * 判五态并摆显隐。
     *
     * <p><b>五态</b>：加载（正在读）/ 空（读完了没内容）/ 错误（读失败）/ 正常（有内容）。
     * 每态由子类给一句标题 + 一句人话原因（{@link #setStateText}）。
     */
    private void applyState() {
        boolean showState = failed || emptyContent || loading;
        if (stateBox != null) {
            stateBox.setVisibility(showState ? VISIBLE : GONE);
        }
        if (listBox != null) {
            listBox.setVisibility(showState ? GONE : VISIBLE);
        }
        if (!showState) {
            return;
        }
        // **三态各有各的文案**（不是一句文案走天下）。
        //
        // 原来这里写死了收藏页的那三句——于是队列页空的时候屏幕上写着
        // 「还没有收藏」，用户完全不知道自己在看哪一页（实拍抓出来的）。
        // 三页各有自己的三组文案，由子类覆写 {@link #emptyTitleRes()} 等三个口给。
        if (failed) {
            setStateText(errorTitleRes(), errorHintRes());
            return;
        }
        if (loading) {
            setStateText(loadingTitleRes(), loadingHintRes());
            return;
        }
        setStateText(emptyTitleRes(), emptyHintRes());
    }

    /** 空态标题（子类覆写）。 */
    protected int emptyTitleRes() {
        return R.string.music_favorite_empty_title;
    }

    /** 空态的人话原因（子类覆写）。 */
    protected int emptyHintRes() {
        return R.string.music_favorite_empty_hint;
    }

    /** 错误态标题（子类覆写）。 */
    protected int errorTitleRes() {
        return R.string.music_favorite_error_title;
    }

    /** 错误态的人话原因（子类覆写）。 */
    protected int errorHintRes() {
        return R.string.music_favorite_error_hint;
    }

    /** 加载态标题（子类覆写）。 */
    protected int loadingTitleRes() {
        return R.string.music_favorite_loading_title;
    }

    /** 加载态的人话原因（子类覆写）。 */
    protected int loadingHintRes() {
        return R.string.music_favorite_loading_hint;
    }

    /**
     * 状态块的两行文案（各页覆写给自己的措辞）。
     *
     * @param titleRes 标题
     * @param hintRes  人话原因
     */
    protected void setStateText(int titleRes, int hintRes) {
        if (stateTitle != null) {
            stateTitle.setText(titleRes);
        }
        if (stateHint != null) {
            stateHint.setText(hintRes);
        }
    }

    /**
     * 标成空态。
     *
     * <p><b>为什么是 public</b>：debug 取证页要能把真页面推到这个状态
     * （{@code MusicCollectionStateProbeActivity}）——
     * 错误态与加载态在正常操作下几乎遇不到，没有这张取证页就永远验不实。
     */
    public void markEmpty(boolean value) {
        emptyContent = value;
    }

    /**
     * 标成错误态。
     *
     * <p>public 的理由见 {@link #markEmpty(boolean)}（debug 取证页用）。
     */
    public void markFailed(boolean value) {
        failed = value;
    }

    /**
     * 标成加载态。
     *
     * <p>public 的理由见 {@link #markEmpty(boolean)}（debug 取证页用）。
     */
    public void markLoading(boolean value) {
        loading = value;
    }

    // ---------------- 方向键 ----------------

    /**
     * 方向键路由。
     *
     * <p><b>BACK</b>：本页关掉、回到来处。左右由子类处理（换 tab / 换动作）。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            onBackPressed();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 用户按了返回（子类实现：回到上一级或关页）。 */
    protected abstract void onBackPressed();

    /** 页面卸载：摘掉日夜档监听。 */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
    }

    /** 空表（防御性：调用方忘了判空时用它）。 */
    protected static <T> List<T> emptyIfNull(List<T> list) {
        return list == null ? Collections.<T>emptyList() : list;
    }
}
