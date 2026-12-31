package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.source.SourceConfig;
import com.lykeke.launcher.music.source.SourceKind;
import com.lykeke.launcher.music.source.SourceLibrary;
import com.lykeke.launcher.music.source.SourceStore;
import com.lykeke.launcher.music.source.SourceSync;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.List;

/**
 *
 * <p><b>入口唯一</b>：本页只从<b>曲库页</b>进（{@code MusicLibraryPageView} 的
 * 「音乐服务器」入口），不进音乐页来源片、不进搜索页来源下拉——
 * 那两处分别是「正在放哪一路」与「用哪个搜索服务找歌」，语义不同（§8.14.1 / §8.14.2）。
 *
 * <p><b>页面本体走 {@link PageGlassSurface#build}**（§12A 二级窗口那一档），
 * 页内**不叠第二块玻璃**：段与段之间用 1dp 分隔线，行用近透明三层 + 1dp 发丝边。
 *
 * <p><b>四态</b>（§9）：
 * <ul>
 *   <li><b>空态</b>：还没加过任何服务器 → 描边卡「还没有添加服务器」+ 人话 + 可获焦；</li>
 *   <li><b>列表态</b>：已加 N 台，每行「改」「删」两枚动作片；</li>
 *   <li><b>错误态</b>：校验失败（地址没填 / 端口非法 / 重名）/ 写盘失败 → 状态行一句人话；</li>
 *   <li><b>加载态</b>：正在连服务器 → 状态行「正在连服务器…」，两枚按钮禁用。</li>
 * </ul>
 *
 * <p><b>输入方式</b>：见 {@link MusicSourcesForm} 的类注释——
 * 点输入框弹系统输入法，**不造字符盘**。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code music.source} 的公开类型
 * 与本包的 UI 类，不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicSourcesPageView extends LinearLayout implements IThemeApplier.Listener {

    /**
     * 「已添加」行内文字距左右边框的留白（dp）：**与曲库页同一口径**
     *
     * <p>两处必须同值：行底是同一族圆角 drawable（{@code bg_music_library_row_*}），
     * 圆角吃掉边框的深度一样，留白不一样就会一页贴边、一页不贴。
     * 160dpi 下 16dp = 16px，落在 4dp 栅格上。
     */
    private static final int ROW_INSET_DP = MusicLibraryRows.ROW_INSET_DP;

    /** 行尾动作片（「改」「删」）的内缩（dp）：12dp 够放下两个字且不贴自己那圈的边。 */
    private static final int CHIP_INSET_DP = 12;

    /** 本页的出口（宿主注入；曲库页关页时用它把焦点交回曲库页）。 */
    public interface Host {
        /** 用户按了返回（BACK 键或宿主那枚全局返回键）。 */
        void onClosed();
    }

    /** 远端来源门面（配置与同步都走它）。 */
    private final SourceLibrary library;

    /** 表单那一半。 */
    private final MusicSourcesForm form;

    /** 已添加列表的行容器。 */
    private final LinearLayout addedHost;

    /** 空态描边卡。 */
    private final View emptyCard;

    private final TextView emptyTitle;

    private final TextView emptyHint;

    /** 状态行。 */
    private final TextView statusLine;

    /** 保存 / 刷新两枚。 */
    private final View saveButton;
    private final View refreshButton;

    private final MusicSourcesProbe probe;

    /** 宿主出口。 */
    private final Host host;

    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * @param context 宿主上下文
     * @param library 远端来源门面；{@code null} 时只显示错误态，不落任何配置
     * @param host    出口；null 时本页只显示、不关页（debug 取证页用）
     */
    public MusicSourcesPageView(Context context, SourceLibrary library, Host host) {
        super(context);
        this.library = library;
        this.host = host;
        setOrientation(VERTICAL);
        // **先把布局铺上**（`page_music_sources.xml`）：本类的控件全是按 id 捡的，
        // 不铺就全是 null。inflate 的根会被挂成 this 的第一个子视图——
        // 页面本体要刷玻璃底，铺在**那一层**上（见 `PageGlassSurface` 的类注释）。
        LayoutInflater.from(context).inflate(R.layout.page_music_sources, this, true);
        // **页边距写在布局根上，不写在这里**（`page_music_sources.xml` 的
        // `music_sources_root` 那四个 padding）。
        //
        // 页面本体与布局根**都**要铺玻璃底（`PageGlassSurface.apply`——
        // 布局根在 XML 里自带底色，只铺一层会被那层盖住）。
        // 布局根是 `match_parent`、正好占满 this 的**内容区**，
        // 于是玻璃底铺在布局根上时**把整个内容区涂满**——
        // this 上那 24dp 内边距虽然真的存在（子视图确实被缩进 24dp），
        // 但玻璃底盖在它**下面**，画面上看到的仍是「内容顶到屏幕边缘」，
        // 而且左右两字被玻璃的圆角 + 发丝边切掉一截
        // （实测：「客厅」的「客」字贴边、「改」「删」被切）。
        //
        // **口径与曲库页一致**：`page_music_library.xml` 的内边距也写在
        // **布局根那一层**，页面对象不设内边距——于是内容永远离玻璃边缘一段距离。
        addedHost = findViewById(R.id.ll_music_sources_added);
        emptyCard = findViewById(R.id.ll_music_sources_empty_card);
        emptyTitle = asText(findViewById(R.id.tv_music_sources_empty_title));
        emptyHint = asText(findViewById(R.id.tv_music_sources_empty_hint));
        statusLine = findViewById(R.id.tv_music_sources_status);
        saveButton = findViewById(R.id.btn_music_sources_save);
        refreshButton = findViewById(R.id.btn_music_sources_refresh);
        form = new MusicSourcesForm(this);
        probe = new MusicSourcesProbe(findViewById(R.id.btn_music_sources_probe),
                findViewById(R.id.v_music_sources_probe_dot),
                findViewById(R.id.tv_music_sources_probe_status));
        bindActions();
        MusicSourcesThirdPartyForm.attach(this,
                new SharedPrefsKeyValueStore(StorageRepository.getInstance(context)));
        applyPalette();
        //
        // 采样（{@code ui/BackdropLuminance}）要视图有宽高且在窗口上，
        // 构造期两者都不满足 → 恒采不到 → 墨色只能按档兜底，
        // 也就是改前那个样子。布局回来后卡已有尺寸，这时才采得到它压着的那块壁纸。
        addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (getWidth() <= 0 || getHeight() <= 0 || getWindowToken() == null) {
                    return;
                }
                removeOnLayoutChangeListener(this);
                applyPalette();
            }
        });
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
        refresh();
    }

    // ---------------- 版面 ----------------

    /** 接上保存 / 刷新两枚按钮。 */
    private void bindActions() {
        if (saveButton != null) {
            saveButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    save();
                }
            });
        }
        if (refreshButton != null) {
            refreshButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    sync();
                }
            });
        }
        View probeButton = findViewById(R.id.btn_music_sources_probe);
        if (probeButton != null) {
            probeButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    testConnection();
                }
            });
        }
    }

    /**
     *
     * <p><b>先校验再发请求</b>：地址没填就去打网络，得到的只会是「连不上」，
     * 而真正的原因是「地址还没填」——两句话指向的动作完全不同。
     */
    void testConnection() {
        if (library == null) {
            setStatus(R.string.music_sources_status_failed);
            return;
        }
        SourceConfig draft = form.toConfig();
        int problem = validate(draft);
        if (problem != 0) {
            setStatus(problem);
            return;
        }
        probe.test(draft);
    }

    // ---------------- 数据 ----------------

    /** 重读配置、重铺列表、重判四态。 */
    public void refresh() {
        renderAdded();
        applyState();
        linkFocus();
    }

    /**
     * 把这一页的焦点链接上（竖链 + 三处横排）。
     *
     * <p><b>为什么每次重铺列表后都要重接</b>：「已添加」的行是代码造的，
     * 重铺一次就换一批控件——不重接，链上的 {@code nextFocus*} 会指向已经
     * 被换掉的控件（焦点按 DOWN 就没反应了）。
     */
    private void linkFocus() {
        MusicSourcesFocus.link(form, saveButton, refreshButton,
                findViewById(R.id.btn_music_sources_probe), firstAddedRow());
    }

    /**
     * 铺「已添加」列表（每行：名称 + 类型 + 地址:端口 + 「改」「删」两枚动作片）。
     *
     * <p><b>行内三站</b>：正文 / 改 / 删。左右键在同一行内走，
     * 上下键走「下一行的同一站」。
     */
    private void renderAdded() {
        if (addedHost == null) {
            return;
        }
        addedHost.removeAllViews();
        List<SourceConfig> configs = library == null
                ? java.util.Collections.<SourceConfig>emptyList() : library.store().all();
        TextView count = findViewById(R.id.tv_music_sources_added_title);
        if (count != null) {
            count.setText(getContext().getString(R.string.music_sources_added_title, configs.size()));
        }
        for (final SourceConfig config : configs) {
            addedHost.addView(addedRow(config));
        }
        // 空态：描边卡可获焦（它是这一块里唯一能落焦的地方）；
        // 列表态：列表可滚，卡整条藏起来。
        boolean none = configs.isEmpty();
        if (emptyCard != null) {
            emptyCard.setVisibility(none ? VISIBLE : GONE);
        }
        View scroller = findViewById(R.id.sv_music_sources_added);
        if (scroller != null) {
            scroller.setVisibility(none ? GONE : VISIBLE);
        }
    }

    /**
     * 一行已添加的服务器：正文（名称 + 类型 + 地址:端口）+ 「改」「删」两枚动作片。
     *
     * @param config 那一条配置
     * @return 已配好的行
     */
    private View addedRow(final SourceConfig config) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        // 行底是 card_radius 圆角的近透明三层，文字贴着边框时第一笔会被圆角吃掉。
        // **顺序是硬要求**（先铺底、后设 padding）——理由与做法都在 applyRowLook 里。
        applyRowLook(row);
        row.setClickable(true);
        row.setFocusable(true);
        row.setId(View.generateViewId());

        TextView body = new TextView(getContext());
        body.setText(textOf(config));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        body.setSingleLine(true);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        body.setLayoutParams(bodyLp);
        row.addView(body);

        row.addView(actionChip(R.string.music_sources_edit, new OnClickListener() {
            @Override
            public void onClick(View v) {
                edit(config);
            }
        }));
        row.addView(actionChip(R.string.music_sources_delete, new OnClickListener() {
            @Override
            public void onClick(View v) {
                remove(config);
            }
        }));
        return row;
    }

    /** 一枚行尾动作片（「改」「删」）。 */
    private View actionChip(int textRes, OnClickListener onClick) {
        TextView chip = new TextView(getContext());
        chip.setText(textRes);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        // 铺底与内缩成对做（理由同 applyRowLook）：先 setPadding 再设底会被清零。
        applyChipLook(chip);
        chip.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, night ? 1 : 0));
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setId(View.generateViewId());
        chip.setOnClickListener(onClick);
        return chip;
    }

    /** 一条配置的那行文字（名称 · 类型 · 地址:端口）。 */
    private static String textOf(SourceConfig config) {
        return config.name() + " · " + config.kind().label() + " · "
                + config.address() + ":" + config.effectivePort();
    }

    // ---------------- 增删改 ----------------

    /** 「改」：把那一台灌进表单，并把保存变成「更新」。 */
    private void edit(SourceConfig config) {
        form.fillForEdit(config);
        setStatus(R.string.music_sources_status_ready);
        if (form.nameView() != null) {
            form.nameView().requestFocus();
        }
    }

    /** 「删」：从配置表里去掉那一台。 */
    private void remove(SourceConfig config) {
        if (library == null || config == null) {
            return;
        }
        if (!library.store().remove(config)) {
            setStatus(R.string.music_sources_status_failed);
            return;
        }
        if (form.editing() == config) {
            form.resetForNew();
        }
        setStatus(R.string.music_sources_status_deleted);
        refresh();
    }

    /** 「保存」：校验 → 落盘 → 回读核对 → 重铺列表。 */
    void save() {
        if (library == null) {
            setStatus(R.string.music_sources_status_failed);
            return;
        }
        SourceConfig draft = form.toConfig();
        int problem = validate(draft);
        if (problem != 0) {
            setStatus(problem);
            return;
        }
        SourceStore store = library.store();
        SourceConfig editing = form.editing();
        boolean ok = editing == null ? store.add(draft) : store.update(draft);
        if (!ok) {
            // 重名与写盘失败在这里都返回 false——**先回读一次分清是哪一种**，
            // 「存不上」与「重复了」要给两句不同的人话。
            setStatus(store.find(draft) != null
                    ? R.string.music_sources_status_duplicated
                    : R.string.music_sources_status_failed);
            return;
        }
        form.resetForNew();
        setStatus(editing == null ? R.string.music_sources_status_saved
                : R.string.music_sources_status_updated);
        refresh();
        sync();
    }

    /**
     * 校验表单（**唯一一处判端口合法性的地方**）。
     *
     * @param draft 表单读出来的配置
     * @return 0 表示通过；否则是状态行的 res id
     */
    private int validate(SourceConfig draft) {
        if (!draft.configured()) {
            return R.string.music_sources_status_no_address;
        }
        if (draft.port() != 0 && (draft.port() < 1 || draft.port() > 65535)) {
            return R.string.music_sources_status_bad_port;
        }
        return 0;
    }

    // ---------------- 同步 ----------------

    /** 「刷新」：重新连一次服务器（后台线程，不阻塞界面）。 */
    void sync() {
        if (library == null) {
            setStatus(R.string.music_sources_status_failed);
            return;
        }
        setStatus(R.string.music_sources_status_syncing);
        setBusy(true);
        MusicSources runtime = MusicSources.get(getContext());
        if (runtime == null) {
            setBusy(false);
            setStatus(R.string.music_sources_status_failed);
            return;
        }
        runtime.addListener(SYNC_LISTENER);
        runtime.refresh();
    }

    /**
     * 同步结果的收口（主线程）。
     *
     * <p><b>用完就摘监听</b>：静态单例会一直持有这个监听，不摘就是内存泄漏，
     * 而且下次同步会回调到一个已经不在屏幕上的页面。
     */
    private final MusicSources.Listener SYNC_LISTENER = new MusicSources.Listener() {
        @Override
        public void onSourcesSyncStarted() {
            setStatus(R.string.music_sources_status_syncing);
        }

        @Override
        public void onSourcesRefreshed(List<com.lykeke.launcher.music.source.MergedSong> songs,
                                       SourceSync.Result result) {
            MusicSources runtime = MusicSources.get(getContext());
            if (runtime != null) {
                runtime.removeListener(SYNC_LISTENER);
            }
            setBusy(false);
            if (result != null && result.hasErrors()) {
                setStatus(getContext().getString(R.string.music_sources_status_sync_failed,
                        result.firstError()));
                return;
            }
            int count = result == null ? 0 : result.size();
            setStatus(getContext().getString(R.string.music_sources_status_sync_ok, count));
        }
    };

    // ---------------- 四态 ----------------

    /** 判四态并摆显隐（空态卡与列表互斥；错误 / 加载都落在状态行上）。 */
    private void applyState() {
        boolean none = library == null || library.store().isEmpty();
        if (emptyCard != null) {
            emptyCard.setVisibility(none ? VISIBLE : GONE);
        }
        View scroller = findViewById(R.id.sv_music_sources_added);
        if (scroller != null) {
            scroller.setVisibility(none ? GONE : VISIBLE);
        }
    }    /** 状态行写一句人话。 */
    private void setStatus(int resId) {
        setStatus(getContext().getString(resId));
    }

    /** 状态行写一句人话（带参数的那一句）。 */
    private void setStatus(String text) {
        if (statusLine != null) {
            statusLine.setText(text);
        }
    }

    /** 同步期间禁掉两枚按钮（防连点发两轮请求）。 */
    private void setBusy(boolean busy) {
        if (saveButton != null) {
            saveButton.setEnabled(!busy);
            saveButton.setAlpha(busy ? 0.4f : 1f);
        }
        if (refreshButton != null) {
            refreshButton.setEnabled(!busy);
            refreshButton.setAlpha(busy ? 0.4f : 1f);
        }
    }

    // ---------------- 配色 ----------------

    /** 日夜档变了：重刷整页配色。 */
    @Override
    public void onThemeChanged(ThemeColors colors) {
        applyPalette();
    }

    /** 按当前日夜档刷一遍（全部走 {@code sg_*} 双档令牌 + 局部自适应磨砂）。 */
    private void applyPalette() {
        int mode = PageNightMode.mode();
        night = mode == 1;
        tint(findViewById(R.id.tv_music_sources_title), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        tint(findViewById(R.id.tv_music_sources_added_title), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        tint(findViewById(R.id.tv_music_sources_form_title), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        tint(findViewById(R.id.tv_music_sources_empty_title), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        tint(findViewById(R.id.tv_music_sources_empty_hint), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        tint(findViewById(R.id.tv_music_sources_auth_hint), SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        tint(statusLine, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        if (saveButton != null) {
            saveButton.setBackgroundResource(rowBackgroundRes());
            tint(saveButton, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        }
        if (refreshButton != null) {
            refreshButton.setBackgroundResource(rowBackgroundRes());
            tint(refreshButton, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        }
        View divider = findViewById(R.id.v_music_sources_divider);
        if (divider != null) {
            divider.setBackgroundColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_DIVIDER, mode));
        }
        if (form != null) {
            form.applyLook(night);
        }
        if (probe != null) {
            probe.applyLook(night);
        }
        tintAddedRows(mode);
        View contentRoot = getChildCount() > 0 ? getChildAt(0) : null;
        if (com.lykeke.launcher.ui.WallpaperBlur.current() != null) {
            clearBackgroundKeepingPadding(contentRoot);
            com.lykeke.launcher.ui.LocalTextBackdrop.applyFrostedGlass(this, night, true,
                    new Runnable() {
                        @Override
                        public void run() {
                            applyEmptyStateInk();
                        }
                    });
        } else {
            // 无静态模糊壁纸兜底（视频/动态壁纸或未解码完）：沿用统一整页玻璃与布局补刷。
            PageGlassSurface.apply(this, contentRoot, night);
            applyEmptyStateInk();
        }
    }

    private static void clearBackgroundKeepingPadding(View view) {
        if (view == null || view.getBackground() == null) {
            return;
        }
        int pl = view.getPaddingLeft();
        int pt = view.getPaddingTop();
        int pr = view.getPaddingRight();
        int pb = view.getPaddingBottom();
        view.setBackground(null);
        if (pl != 0 || pt != 0 || pr != 0 || pb != 0) {
            view.setPadding(pl, pt, pr, pb);
        }
    }

    /**
     * 把「已添加」列表的每一行按档刷一遍（底 / 内缩 / 字色）。
     *
     * <p><b>为什么从 {@link #applyPalette} 里抽出来</b>：那一段是三层嵌套循环，
     * 留在页面主流程里会把 {@code applyPalette} 顶过 50 行 / 圈复杂度 10 的门槛
     * （{@code check_thresholds.py}）。抽出来之后「整页按档刷一遍」读起来只剩一行，
     * 而「一行怎么刷」也只有这一处。
     *
     * @param mode 日夜档
     */
    private void tintAddedRows(int mode) {
        if (addedHost == null) {
            return;
        }
        for (int i = 0; i < addedHost.getChildCount(); i++) {
            View row = addedHost.getChildAt(i);
            applyRowLook(row);
            if (row instanceof LinearLayout) {
                tintAddedRowChildren((LinearLayout) row, mode);
            }
        }
    }

    /**
     * 刷一行里的两段：正文（第一格）与「改」「删」两枚动作片。
     *
     * @param group 那一行的容器
     * @param mode  日夜档
     */
    private void tintAddedRowChildren(LinearLayout group, int mode) {
        for (int k = 0; k < group.getChildCount(); k++) {
            View child = group.getChildAt(k);
            if (k == 0) {
                // 正文那一格：底与行同族，但它自己不带内缩
                // （留白由整行的 padding 承担，见 applyRowLook）。
                child.setBackgroundResource(rowBackgroundRes());
            } else {
                // 行尾动作片：底与内缩成对补（见 applyChipLook）。
                applyChipLook(child);
            }
            tint(child, k == 0 ? SoftGlassScheme.ROLE_TEXT_PRIMARY
                    : SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        }
    }

    /**
     *
     * <p>与曲库页那张空态卡走<b>同一套机制</b>（{@code ui/EmptyStateInk}）：
     * 玻璃面（含那层模糊壁纸底）+ 按实测面亮度挑的墨色。
     * 两页的空态卡本来就是<b>同一张脸</b>（同一张 drawable、同一个信息结构），
     * 机制也该是同一套——否则改一处就漏一处。
     */
    private void applyEmptyStateInk() {
        if (emptyCard == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        com.lykeke.launcher.ui.EmptyStateInk.applyGlassSurface(emptyCard, night);
        com.lykeke.launcher.ui.EmptyStateInk.applyInk(emptyCard, night, emptyTitle, emptyHint);
    }

    /** View 取成 TextView；不是 TextView 时返回 null（不崩）。 */
    private static TextView asText(View view) {
        return view instanceof TextView ? (TextView) view : null;
    }

    /** 给一个视图按档取文字色。 */
    private void tint(View view, int role, int mode) {
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(
                    SoftGlassScheme.color(getResources(), role, mode));
        }
    }

    /**
     *
     * <p><b>为什么补底与补内缩必须是同一个动作</b>：
     * {@code setBackgroundResource} 会把该视图自己的 padding 换成 drawable 的
     * （本项目的行底 drawable 没声明 padding，= 0）。
     * 行在**两处**会重新铺底：①{@link #addedRow} 造行时；②切档 / 重刷时的
     * {@link #applyPalette}。只在 ① 设 padding，切一次日夜档就又被清零——
     * 用户看到的是「白天好好的、切到夜间又贴边了」。
     * 所以「铺底 + 内缩」收成这一处，谁铺底就调它。
     *
     * @param row 一行（{@code ll_music_sources_added} 的直接子视图）
     */
    private void applyRowLook(View row) {
        row.setBackgroundResource(rowBackgroundRes());
        int inset = dp(ROW_INSET_DP);
        row.setPadding(inset, 0, inset, 0);
    }

    /**
     * 给一枚动作片铺底 **并把内缩补回去**（理由同 {@link #applyRowLook}）。
     *
     * @param chip 「改」「删」那一枚
     */
    private void applyChipLook(View chip) {
        chip.setBackgroundResource(rowBackgroundRes());
        chip.setPadding(dp(CHIP_INSET_DP), 0, dp(CHIP_INSET_DP), 0);
    }

    /** 当前档的行底 drawable（近透明三层 + 焦点框）。 */
    private int rowBackgroundRes() {
        return night ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day;
    }

    // ---------------- 方向键 ----------------

    /**
     * BACK 收页（回曲库页）。
     *
     * <p>其余方向键由焦点树与各控件自己的链决定，本类不吞任何 {@code KEYCODE_DPAD_*}。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (host != null) {
                host.onClosed();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 页面卸载：摘掉日夜档监听与同步监听。 */
    @Override
    protected void onDetachedFromWindow() {
        MusicSources runtime = MusicSources.get(getContext());
        if (runtime != null) {
            runtime.removeListener(SYNC_LISTENER);
        }
        if (probe != null) {
            probe.detach();
        }
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
        super.onDetachedFromWindow();
    }

    /** 进页面时把焦点交给空态卡（有服务器时交给列表第一行）。 */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        View target = emptyCard != null && emptyCard.getVisibility() == VISIBLE
                ? emptyCard : firstAddedRow();
        if (target != null) {
            target.post(new Runnable() {
                @Override
                public void run() {
                    // touch mode 下普通 requestFocus() 会返回 false、进页焦点落空。
                    target.requestFocusFromTouch();
                }
            });
        }
    }

    /** 已添加列表的第一行。 */
    private View firstAddedRow() {
        if (addedHost == null || addedHost.getChildCount() == 0) {
            return null;
        }
        return addedHost.getChildAt(0);
    }

    /** 表单那一半（焦点链接线用）。 */
    MusicSourcesForm form() {
        return form;
    }

    /** 当前选中的类型（调试 / 取证页用）。 */
    SourceKind currentKind() {
        return form == null ? SourceKind.SUBSONIC : form.selectedKind();
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
