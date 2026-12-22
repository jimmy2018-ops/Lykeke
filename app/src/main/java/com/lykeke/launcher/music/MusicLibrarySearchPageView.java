package com.lykeke.launcher.music;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>补的是什么</b>：搜索此前藏在「设置 → 音乐搜索」（{@code MainActivity} 里那张
 * 在线检索表单），与曲库毫无关系，用户根本找不到。本页是<b>曲库自己那一块</b>的搜索：
 * 筛的是已经扫出来的本地曲目，结果行与曲库页同一张脸（{@link MusicLibrarySongRow}）。
 *
 * <p><b>为什么没有 {@code EditText}</b>（派单 §3-1 的硬约束）：
 * 车机没有软键盘，{@code EditText} 拿到焦点也敲不进字。本页的输入是
 * <b>方向键选字母 + 候选歌名</b>，两条路都能只靠方向键与确认键走完：
 * <ol>
 *   <li>上方一条 <b>A–Z / # 候选条</b>：左右键在 27 格里走，确认键把它追加到查询串；</li>
 *   <li>下方<b>候选歌名</b>：每追加一个字母就用 {@link MusicSearchIndex} 重筛一遍，
 *       曲名去重后最多列 {@link MusicSearchInput#MAX_SUGGESTIONS} 条。选中一条即起播；</li>
 *   <li>「退格」「清空」两枚，处理敲错的情形。</li>
 * </ol>
 * 纯计算在 {@link MusicSearchInput}（零 Android import、有单测），本类只摆视图。
 *
 * <p><b>焦点链</b>（显式接，不靠几何搜索——外面是 ScrollView）：
 * 候选条 →（DOWN）→ 第一行候选 → … → 最后一行 →（DOWN）→ 底部两枚 →（UP）回到候选条。
 * 候选条内部 LEFT / RIGHT 走字母，到了两头自指（不出屏）。
 *
 * <p><b>零新增色值</b>：底 / 字 / 行底 / 焦点框全部走 {@code sg_*} 双档令牌
 * （{@link SoftGlassScheme} 的角色 + {@code bg_music_library_row_day/_night}）。
 *
 * <p><b>空态自带底板</b>：没找到时那句话压在一块 {@code bg_music_library_empty_card_*}
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code com.lykeke.launcher.ui.*}
 * 与本包的 UI 类，不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicLibrarySearchPageView extends LinearLayout implements IThemeApplier.Listener {

    /** 候选条格子高（dp）：车规可聚焦格 ≥48dp（界面规范 §5）。 */
    private static final int PALETTE_CELL_HEIGHT_DP = 48;
    /** 「退格 / 清空」两枚的高度（dp）。 */
    private static final int ACTION_HEIGHT_DP = 44;
    /** 查询串字号（sp）：比正文大一档，它是这一页的当前状态。 */
    private static final float QUERY_SP = 18f;

    private static final int QUERY_PAD_H = 16;

    /** 查询串那一行的上下内缩（dp）。 */
    private static final int QUERY_PAD_V = 10;

    /** 本页的出口（宿主注入）。 */
    public interface Host {
        /** 用户选中了某一首：起播它，并关掉本页。 */
        void onPlay(LocalSong song);

        /** 用户按了返回。 */
        void onClose();
    }

    private final Host host;
    private List<LocalSong> library = Collections.emptyList();
    /** 候选条上的 27 格（A–Z / #）。 */
    private final List<TextView> paletteCells = new ArrayList<TextView>();
    /** 当前查询串（唯一真相；视图都从它派生）。 */
    private String query = "";
    private boolean night;

    private TextView queryView;
    private LinearLayout resultHost;
    private ScrollView resultScroller;
    private View emptyCard;
    private TextView emptyTitle;
    private TextView emptyHint;
    private View backspaceButton;
    private View clearButton;

    /**
     * 造页面。
     *
     * <p>骨架分成四段各自一个方法（查询行 / 候选条 / 结果与空态 / 底部两枚）：
     * 一张 500 行门槛的页面里，构造函数只该做「按顺序装起来」这一句事。
     *
     * @param context 宿主上下文
     * @param host    出口；null 时本页只显示列表、不播放也不关页（单测 / 取证页用）
     */
    public MusicLibrarySearchPageView(Context context, Host host) {
        super(context);
        this.host = host;
        setOrientation(VERTICAL);
        setPadding(dp(20), dp(14), dp(20), dp(14));
        buildQueryRow();
        buildPalette();
        buildBody();
        buildActions();
        applyPalette();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
        refreshResults();
    }

    // ---------------- 视图骨架 ----------------

    /** 顶部：一句标题 + 当前查询串（**不是输入框**，见类注释）。 */
    private void buildQueryRow() {
        TextView title = new TextView(getContext());
        title.setText(R.string.music_library_search_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        addView(title);

        queryView = new TextView(getContext());
        queryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, QUERY_SP);
        queryView.setSingleLine(true);
        queryView.setEllipsize(TextUtils.TruncateAt.END);
        queryView.setPadding(dp(QUERY_PAD_H), dp(QUERY_PAD_V),
                dp(QUERY_PAD_H), dp(QUERY_PAD_V));
        queryView.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                focusPalette();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        queryView.setLayoutParams(lp);
        addView(queryView);
    }

    /** A–Z / # 候选条（可获焦、左右键在格间走、确认键追加）。 */
    private void buildPalette() {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(HORIZONTAL);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(PALETTE_CELL_HEIGHT_DP));
        barLp.topMargin = dp(12);
        bar.setLayoutParams(barLp);
        addView(bar);

        String palette = MusicSearchInput.PALETTE;
        for (int i = 0; i < palette.length(); i++) {
            final int index = i;
            TextView cell = new TextView(getContext());
            cell.setText(String.valueOf(palette.charAt(i)));
            cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            cell.setTypeface(null, android.graphics.Typeface.BOLD);
            cell.setGravity(Gravity.CENTER);
            cell.setSingleLine(true);
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setId(View.generateViewId());
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, dp(PALETTE_CELL_HEIGHT_DP), 1f);
            cellLp.leftMargin = dp(1);
            cell.setLayoutParams(cellLp);
            cell.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickLetter(index);
                }
            });
            paletteCells.add(cell);
            bar.addView(cell);
        }
        // 27 格横排在一屏上每格只有 40px 出头，字仍读得清（14sp 单字）；
        // 左右键**显式**首尾相接，不靠几何搜索（bar 外面还有 ScrollView，见类注释）。
        for (int i = 0; i < paletteCells.size(); i++) {
            TextView cell = paletteCells.get(i);
            TextView left = paletteCells.get(i == 0 ? paletteCells.size() - 1 : i - 1);
            TextView right = paletteCells.get(i + 1 < paletteCells.size() ? i + 1 : 0);
            cell.setNextFocusLeftId(left.getId());
            cell.setNextFocusRightId(right.getId());
        }
    }

    /** 中间：结果列表 + 空态卡（两者互斥显隐，同一格里切，版面不跳）。 */
    private void buildBody() {
        FrameLayout body = new FrameLayout(getContext());
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(8);
        body.setLayoutParams(bodyLp);
        addView(body);

        resultScroller = new ScrollView(getContext());
        resultScroller.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        resultScroller.setFillViewport(true);
        resultHost = new LinearLayout(getContext());
        resultHost.setOrientation(VERTICAL);
        resultScroller.addView(resultHost, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        body.addView(resultScroller);

        emptyCard = new LinearLayout(getContext());
        ((LinearLayout) emptyCard).setOrientation(VERTICAL);
        emptyCard.setPadding(dp(24), dp(20), dp(24), dp(20));
        emptyCard.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        emptyCard.setVisibility(GONE);
        emptyTitle = new TextView(getContext());
        emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        emptyTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        ((LinearLayout) emptyCard).addView(emptyTitle);
        emptyHint = new TextView(getContext());
        emptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(8);
        emptyHint.setLayoutParams(hintLp);
        ((LinearLayout) emptyCard).addView(emptyHint);
        body.addView(emptyCard);
    }

    /** 底部：退格 / 清空（两枚都能用方向键停到）。 */
    private void buildActions() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);
        row.setLayoutParams(rowLp);
        addView(row);

        backspaceButton = actionButton(R.string.music_library_search_backspace,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        query = MusicSearchInput.backspace(query);
                        refreshResults();
                    }
                });
        row.addView(backspaceButton);

        clearButton = actionButton(R.string.music_library_search_clear,
                new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        query = "";
                        refreshResults();
                        focusPalette();
                    }
                });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                0, dp(ACTION_HEIGHT_DP), 1f);
        clearLp.leftMargin = dp(8);
        clearButton.setLayoutParams(clearLp);
        row.addView(clearButton);
    }

    /** 造一枚底部动作片（底按档换，字色按档取）。 */
    private View actionButton(int textRes, OnClickListener onClick) {
        TextView button = new TextView(getContext());
        button.setText(textRes);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setClickable(true);
        button.setFocusable(true);
        button.setId(View.generateViewId());
        button.setLayoutParams(new LinearLayout.LayoutParams(0, dp(ACTION_HEIGHT_DP), 1f));
        button.setOnClickListener(onClick);
        return button;
    }

    // ---------------- 数据 ----------------

    /**
     * 灌一份曲库快照（本页只读它，不自己扫盘）。
     *
     * @param songs 曲库快照；{@code null} 当空表
     */
    public void setLibrary(List<LocalSong> songs) {
        library = songs == null ? Collections.<LocalSong>emptyList() : songs;
        refreshResults();
    }

    /** 当前查询串（取证页 / 单测读）。 */
    public String query() {
        return query;
    }

    /**
     * 按候选条上的字母把查询串敲进去（**仅 debug 取证页用**：入口是 {@code MusicP3ProbeActivity}）。
     *
     * <p>走的是与用户按键**完全同一条路**（{@link MusicSearchInput#appendAt} → 重算），
     * 所以取证页拍到的候选行是真算出来的，不是摆上去的假行。
     * 不是 {@code public} 之外的旁路：它就在本类里，与 {@code pickLetter} 共用一句实现。
     *
     * @param letters 要敲的字母（每个字符按 {@code appendLetter} 追加）
     */
    void typeForProbe(String letters) {
        if (letters == null) {
            return;
        }
        for (int i = 0; i < letters.length(); i++) {
            query = MusicSearchInput.appendLetter(query, letters.charAt(i));
        }
        refreshResults();
    }

    /**
     * 按当前查询串重算候选与空态（**唯一的重算入口**）。
     *
     * <p>查询串、候选歌名、空态三者是同一次计算的三面——分散到三个方法里就会
     * 「字母敲了、候选没变」或者「候选有了、空态还亮着」。
     */
    private void refreshResults() {
        queryView.setText(query.isEmpty()
                ? getContext().getString(R.string.music_library_search_placeholder)
                : query.toUpperCase(java.util.Locale.US));
        List<LocalSong> matched = query.trim().isEmpty()
                ? Collections.<LocalSong>emptyList()
                : MusicSearchIndex.search(library, query);
        List<LocalSong> candidates = MusicSearchInput.suggestions(library, query,
                MusicSearchInput.MAX_SUGGESTIONS);
        renderCandidates(candidates);
        applyEmptyState(MusicSearchInput.stateOf(query, matched.size()));
        linkFocusChain(candidates);
        MusicGlassInk.adaptMedian(this, night, 16);
    }

    /**
     * 铺候选行（复用曲库页那一张脸：{@link MusicLibrarySongRow}）。
     *
     * <p><b>用光板行（{@link MusicLibrarySongRow#buildPlain}）而不是带动作片的 {@code build}</b>：
     * 搜索页的语义只有「找到并播放」，它不提供收藏、也不提供加入歌单。
     * 带动作片再把两个回调写成空方法，就是**画出来按了没反应**——
     * 实拍已经抓到过这一条（第一版候选行上写着「收藏」「加入歌单」，按下去什么都不发生）。
     */
    private void renderCandidates(List<LocalSong> candidates) {
        resultHost.removeAllViews();
        for (int i = 0; i < candidates.size(); i++) {
            final LocalSong song = candidates.get(i);
            resultHost.addView(MusicLibrarySongRow.buildPlain(getContext(), song, false,
                    rowBackgroundRes(), night, new MusicLibrarySongRow.OnPick() {
                        @Override
                        public void onPlay(LocalSong picked) {
                            play(picked);
                        }
                    }));
        }
    }

    /**
     * 空态（自带底板的那张卡）。
     *
     * <p>只有「搜了但没命中」才亮这张卡（{@link MusicSearchInput#stateOf} 的 1）——
     * 还没输入时亮着「没找到」是错的，用户什么都没搜。
     *
     * @param state {@link MusicSearchInput#stateOf} 的三档
     */
    private void applyEmptyState(int state) {
        boolean showEmpty = state == 1;
        emptyCard.setVisibility(showEmpty ? VISIBLE : GONE);
        resultScroller.setVisibility(showEmpty ? GONE : VISIBLE);
        if (!showEmpty) {
            return;
        }
        emptyTitle.setText(R.string.music_library_search_empty_title);
        emptyHint.setText(R.string.music_library_search_empty_hint);
    }

    /** 起播一首并关页（出口由宿主给；没注入时什么都不做）。 */
    private void play(LocalSong song) {
        if (song != null && host != null) {
            host.onPlay(song);
        }
    }

    /** 把一格的字母追加到查询串。 */
    private void pickLetter(int index) {
        query = MusicSearchInput.appendAt(query, index);
        refreshResults();
        if (!paletteCells.isEmpty()) {
            // 普通的 requestFocus() 会直接返回 false（实测日志：focusPalette requestFocus=false），
            // 然后再按旋钮（DPAD）/ BACK 就全漏给 Activity，BACK 把整个曲库页关掉回到音乐页。
            paletteCells.get(index).requestFocusFromTouch();
        }
    }

    /**
     * 焦点交给候选条中间那一格（进页面与清空之后的落点）。
     *
     * 本页是点开搜索框进来的，那时窗口已在 touch mode，
     * 普通 requestFocus() 返回 false（实测：{@code focusPalette requestFocus=false}），
     * 于是整页焦点悬空：旋钮（DPAD）全死，BACK 落入 Activity →
     * 把整个曲库页关掉回音乐页（实测：在歌单页开搜索按 BACK 直接回音乐页）。
     * {@code requestFocusFromTouch()} 先退出 touch mode 再请求，
     * 又拿得到焦点。
     */
    private void focusPalette() {
        if (paletteCells.isEmpty()) {
            return;
        }
        final TextView cell = paletteCells.get(paletteCells.size() / 2);
        cell.post(new Runnable() {
            @Override
            public void run() {
                cell.requestFocusFromTouch();
            }
        });
    }

    // ---------------- 焦点链 ----------------

    /**
     * 候选条 ⇄ 候选行 ⇄ 底部动作 的纵向串链。
     *
     * <p><b>为什么显式接</b>：两段内容都在 {@code ScrollView} 里，而 ScrollView 是
     * {@code focusable=false} 的大矩形——几何搜索会先命中它，DOWN 直接从候选条跳到几何最远处
     * （{@code ui/FocusChain} 类注释里有实测记录）。
     *
     * @param candidates 当前候选（行是刚重建的，id 也刚生成）
     */
    private void linkFocusChain(List<LocalSong> candidates) {
        View first = MusicLibraryFocusChain.bodyOf(
                resultHost.getChildCount() > 0 ? resultHost.getChildAt(0) : null);
        View last = MusicLibraryFocusChain.bodyOf(resultHost.getChildCount() > 0
                ? resultHost.getChildAt(resultHost.getChildCount() - 1) : null);
        View paletteHead = paletteCells.isEmpty() ? null : paletteCells.get(0);
        View paletteTail = paletteCells.isEmpty() ? null : paletteCells.get(paletteCells.size() - 1);
        int actionHeadId = MusicLibraryTabChips.idOf(backspaceButton);
        int clearId = MusicLibraryTabChips.idOf(clearButton);

        if (paletteHead != null) {
            paletteHead.setNextFocusUpId(paletteHead.getId());
            // 候选条 DOWN：有候选进第一行；没候选中直接落到退格（不丢焦点、不出屏）。
            if (first != null) {
                paletteHead.setNextFocusDownId(MusicLibraryTabChips.idOf(first));
            } else {
                paletteHead.setNextFocusDownId(actionHeadId);
            }
        }
        if (paletteTail != null) {
            paletteTail.setNextFocusDownId(paletteHead == null ? actionHeadId : actionHeadId);
        }
        linkCandidateRows(first, last, paletteHead, actionHeadId);
        linkActionRow(first, paletteHead, actionHeadId, clearId);
    }

    /** 候选行：行 → 下一行；首行 UP → 候选条；末行 DOWN → 退格。 */
    private void linkCandidateRows(View first, View last, View paletteHead, int actionHeadId) {
        for (int i = 0; i < resultHost.getChildCount(); i++) {
            View body = MusicLibraryFocusChain.bodyOf(resultHost.getChildAt(i));
            if (body == null) {
                continue;
            }
            View next = MusicLibraryFocusChain.bodyOf(
                    i + 1 < resultHost.getChildCount() ? resultHost.getChildAt(i + 1) : null);
            if (next != null) {
                body.setNextFocusDownId(MusicLibraryTabChips.idOf(next));
            } else {
                body.setNextFocusDownId(actionHeadId);
            }
        }
        if (first != null && paletteHead != null) {
            first.setNextFocusUpId(paletteHead.getId());
        }
    }

    /** 底部两枚：LEFT / RIGHT 互相走；UP 回上一个焦点站（末行，没有则候选条）。 */
    private void linkActionRow(View first, View paletteHead, int actionHeadId, int clearId) {
        View backspace = backspaceButton;
        if (backspace != null) {
            backspace.setNextFocusRightId(clearId);
            backspace.setNextFocusUpId(upTargetId(first, lastBody(), paletteHead));
        }
        if (clearButton != null) {
            clearButton.setNextFocusLeftId(actionHeadId);
            clearButton.setNextFocusUpId(upTargetId(first, lastBody(), paletteHead));
        }
    }

    /** 底部两枚按 UP 该回哪一站：末行 → 首行 → 候选条（依次退，总有一处落点）。 */
    private int upTargetId(View first, View last, View paletteHead) {
        if (last != null) {
            return MusicLibraryTabChips.idOf(last);
        }
        if (first != null) {
            return MusicLibraryTabChips.idOf(first);
        }
        return paletteHead == null ? MusicLibraryTabChips.idOf(backspaceButton)
                : paletteHead.getId();
    }

    /** 当前最后一行正文站。 */
    private View lastBody() {
        return MusicLibraryFocusChain.bodyOf(resultHost.getChildCount() > 0
                ? resultHost.getChildAt(resultHost.getChildCount() - 1) : null);
    }

    // ---------------- 配色 ----------------

    @Override
    public void onThemeChanged(ThemeColors colors) {
        applyPalette();
    }

    /** 按日夜档刷一遍（全部走 {@code sg_*} 双档令牌，本页不写任何色值）。 */
    private void applyPalette() {
        int mode = PageNightMode.mode();
        night = mode == 1;
        int primary = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int muted = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        // （模糊底 + sg_card_glass_* + 1dp 发丝边 + 顶高光 + card_radius），
        // 与曲库页、音乐页同一套材质——它压在壁纸上，不该是唯一一块实色。
        PageGlassSurface.apply(this, null, night);
        if (getChildCount() > 0 && getChildAt(0) instanceof TextView) {
            getChildAt(0).setBackground(null);
            ((TextView) getChildAt(0)).setTextColor(primary);
        }
        if (queryView != null) {
            queryView.setBackgroundResource(rowBackgroundRes());
            // **设底会把 padding 重置成 drawable 的（=0）**，所以这里必须**再设一次**
            // 不补的话查询串第一个字贴在这行圆角边框上，被圆角切掉一截。
            queryView.setPadding(dp(QUERY_PAD_H), dp(QUERY_PAD_V),
                    dp(QUERY_PAD_H), dp(QUERY_PAD_V));
            queryView.setTextColor(primary);
        }
        for (TextView cell : paletteCells) {
            cell.setBackgroundResource(rowBackgroundRes());
            cell.setTextColor(primary);
        }
        emptyCard.setBackgroundResource(night
                ? R.drawable.bg_music_library_empty_card_night
                : R.drawable.bg_music_library_empty_card_day);
        // 同上：描边卡的底一换，卡自己的 padding 就归零，标题与说明会贴到卡边上。
        emptyCard.setPadding(dp(24), dp(20), dp(24), dp(20));
        emptyTitle.setTextColor(primary);
        emptyHint.setTextColor(muted);
        tintAction(backspaceButton, primary);
        tintAction(clearButton, primary);
        // 行底的 drawable 跟着档换：重建一次候选（行是代码造的，只有重画才会换底）。
        refreshResults();
        MusicGlassInk.adaptMedian(this, night, 16);
    }

    /** 一枚底部动作片按档上色。 */
    private void tintAction(View view, int color) {
        if (view instanceof TextView) {
            ((TextView) view).setBackgroundResource(rowBackgroundRes());
            ((TextView) view).setTextColor(color);
        }
    }

    /** 当前档的行底 drawable（近透明三层 + 焦点框）。 */
    private int rowBackgroundRes() {
        return night ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day;
    }

    // ---------------- 方向键 ----------------

    /**
     * BACK 收页。
     *
     * <p>其余方向键全部由上面那条焦点链决定，本类不吞任何 KEYCODE_DPAD_*。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (host != null) {
                host.onClose();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 页面卸载：摘掉日夜档监听。 */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
    }

    /** 进页面时把焦点交给候选条（覆盖页拿不到焦点时整页除 BACK 都是死的）。 */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        focusPalette();
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
