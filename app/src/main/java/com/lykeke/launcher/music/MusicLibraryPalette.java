package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;

/**
 *
 * <p><b>为什么抽出来</b>：曲库页卡在 500 行纯代码门槛上（{@code check_thresholds.py}），
 * 「按档把底 / 字 / 分隔线 / 行底刷成另一支」是一段与「曲库现在显示什么内容」无关的话，
 * 搬出来之后页面腾出了三十多行，且上色口径仍然只有这一处。
 *
 * <p><b>抽出来时踩到的那个坑（原样保留注释）</b>：底必须画在**真正铺满整页**的那一层上。
 * 本页是 LinearLayout，{@code inflate(..., this, true)} 把布局根挂成了 this 的子视图，
 * 而布局根自己在 XML 里写着 {@code android:background="@color/sg_page_bg_day"}（白）——
 * 只给 this 刷黑会被那层白底整个盖住，夜间档下就是「白底 + 白字」
 * （实测标题 / 页签像素都是 #FFFFFF，一个字看不见）。所以两处都刷。
 *
 * <p><b>零新增色值</b>：全部走 {@code sg_*} 双档令牌（{@link SoftGlassScheme} 的角色 +
 * {@code bg_music_library_row_day/_night}）。
 *
 * 改前 {@code apply()} 里有一行 {@code applyColor(tv_music_library_title, ...)}，
 * 排在 {@code PageGlassInk.apply} <b>之后</b>，
 * 把按实测面亮度挑出来的墨色又按档刷回黑字——日间档实测只有 <b>1.45:1</b>。
 * 那一行删掉了，墨色改由 {@link MusicLibraryTitleInk} 挑，并排在 {@link #apply()} 的最末。
 * 根因与为什么「调顺序」修不了，见 {@link MusicLibraryTitleInk} 的类注释。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibraryPalette {

    /** 页根（LinearLayout 那一层）。 */
    private final LinearLayout page;
    /** inflate 出来的布局根（可能是 page 自己）。 */
    private final View contentRoot;
    /** 空 / 错误 / 加载态那张卡。 */
    private final MusicLibraryStatePanel statePanel;
    /** 壳（左侧导航 + 页签行 + 全部播放行）。 */
    private final MusicLibraryShell shell;
    private final MusicLibrarySearchEntry searchEntry;
    /** 两枚带底的按钮（返回占位与重扫出口）。 */
    private final View backButton;
    private final View rescanButton;
    /**
     *
     * <p><b>为什么单独一个字段</b>：它要按档换底 + 换字色（图标、文字、提示三处），
     * 而 {@link #applyColor} 只管 {@code TextView} 的字色。
     */
    private MusicLibrarySourcesEntry sourcesEntry;
    /**
     */
    private View sourceStatus;

    /** 档变了要重铺行（行底 drawable 跟着换、行文字色也要重刷）。 */
    private final Runnable rerender;

    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * 本类按档刷底的两枚视图（重扫出口）的左右内缩（dp）。
     *
     * <p>与行内留白同一口径（{@link MusicLibraryRows#ROW_INSET_DP}）：它们铺的是同一族
     * 圆角 drawable，留白不一样就会一行宽一行窄。16 = 4×4，在 4dp 栅格上。
     */
    private static final int SLOT_INSET_DP = MusicLibraryRows.ROW_INSET_DP;

    /**
     * @param page        页根
     * @param contentRoot 布局根
     * @param statePanel  状态卡
     * @param shell       壳
     * @param searchEntry 搜索入口（可 null）
     * @param backButton  返回占位
     * @param rescanButton 重扫出口
     */
    MusicLibraryPalette(LinearLayout page, View contentRoot, MusicLibraryStatePanel statePanel,
                        MusicLibraryShell shell, MusicLibrarySearchEntry searchEntry,
                        View backButton, View rescanButton) {
        this(page, contentRoot, statePanel, shell, searchEntry, backButton, rescanButton, null);
    }

    /**
     * @param rerender 档变了要重铺行（页面给自己接一句）；null 表示不重铺
     */
    MusicLibraryPalette(LinearLayout page, View contentRoot, MusicLibraryStatePanel statePanel,
                        MusicLibraryShell shell, MusicLibrarySearchEntry searchEntry,
                        View backButton, View rescanButton, Runnable rerender) {
        this.page = page;
        this.contentRoot = contentRoot;
        this.statePanel = statePanel;
        this.shell = shell;
        this.searchEntry = searchEntry;
        this.backButton = backButton;
        this.rescanButton = rescanButton;
        this.rerender = rerender;
    }

    /** 当前是否夜间档（行底 drawable 选哪一支）。 */
    boolean night() {
        return night;
    }

    /**
     *
     * @param entry 入口；null 表示这一版没有入口
     */
    void setSourcesEntry(MusicLibrarySourcesEntry entry) {
        this.sourcesEntry = entry;
    }

    /**
     *
     * @param status 状态行；null 表示这一版没有
     */
    void setSourceStatus(View status) {
        this.sourceStatus = status;
    }

    /** 按当前日夜档把整页刷一遍。 */
    void apply() {
        int mode = com.lykeke.launcher.ui.PageNightMode.mode();
        night = mode == 1;
        Resources res = page.getResources();
        // + 顶高光 + card_radius），与音乐页、与桌面卡片同一套材质。
        // 底下两层都铺——布局根在 XML 里带着 @color/sg_page_bg_day（白），
        // 只铺一层会被那层盖住（见本类注释里那条实测教训）。
        PageGlassSurface.apply(page, contentRoot, night);
        // （界面规范.md §12B）。页内那几段自带底的（分类片 / 行底 / 空态卡）
        // 不归它管——那些底各有各的墨色链。
        //
        // 它的遍历规则是「跳过自带底的那一段」，而本页的页根只有一个子节点
        // （inflate 出来的布局根），那个布局根自己就铺着整页玻璃底，
        // 于是整棵子树在第一层就被跳过，一个 TextView 都没走到
        // （插桩实测：APPLY root=MusicLibraryPageView childCount=1 →
        //  SKIP LinearLayout bg=LayerDrawable → 零条 TEXT 记录）。
        // 所以**不能靠调顺序修**：调顺序也改不动一个从没被走到的分支。
        // 内容区标题的墨色改由 {@link MusicLibraryTitleInk} 自己挑，
        // 而且**那是整页上色的最后一步**（见本方法末尾）。
        com.lykeke.launcher.ui.PageGlassInk.apply(page, night);
        applyColor(R.id.tv_music_library_state_title, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        applyColor(R.id.tv_music_library_state_hint, SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        applyColor(R.id.btn_music_library_back, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        applyColor(R.id.btn_music_library_rescan, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        View divider = page.findViewById(R.id.v_music_library_divider);
        if (divider != null) {
            divider.setBackgroundColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_DIVIDER, mode));
        }
        // 两枚按钮的底在布局里写死的是日间那一支，这里按档换成另一支。
        applyRowBackground(backButton);
        applyRowBackground(rescanButton);
        if (searchEntry != null) {
            searchEntry.applyLook(night);
        }
        if (sourcesEntry != null) {
            sourcesEntry.applyLook(night);
        }
        if (sourceStatus instanceof android.widget.TextView) {
            android.widget.TextView statusTv = (android.widget.TextView) sourceStatus;
            if (com.lykeke.launcher.ui.WallpaperBlur.current() != null
                    && statusTv.getWidth() > 0 && statusTv.getWindowToken() != null) {
                int[] layers = com.lykeke.launcher.ui.GlassTextInk.glassLayers(
                        res, night, com.lykeke.launcher.ui.GlassArea.MAIN);
                int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
                statusTv.setTextColor(com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                        statusTv, night, primary[0], primary[1], layers, statusTv));
            } else {
                statusTv.setTextColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
            }
        }
        statePanel.applyNight(night);
        if (shell != null) {
            shell.applyNight(night);
        }
        if (rerender != null) {
            rerender.run();
        }
        // ------------------------------------------------------------------
        //
        // 改前这里有一行
        //     applyColor(R.id.tv_music_library_title, ROLE_TEXT_PRIMARY, mode);
        // 它把 {@code PageGlassInk} 按实测面亮度挑出来的墨色**又按档刷回黑字**
        // （日间档纯黑压夜景壁纸 → 实测 1.45:1）。
        // 现在那一行**删掉了**：内容区标题的墨色由
        // {@link MusicLibraryTitleInk} 按实测面亮度挑，
        // 并且**这一步排在整页上色的最后**——
        // 之后再没有任何一处改这一行字的字色。
        //
        // **为什么放在最后而不是紧跟 PageGlassInk**：因为还有几处在它之后上色
        // （搜索入口 / 服务器入口 / 状态行 / 空态卡 / 壳），
        // 那一行字若被它们中间某一处覆盖，自适应墨色就白挑了。
        // 「自适应墨色是最后一步」是 §12B 那条口径的字面意思。
        // ------------------------------------------------------------------
        MusicLibraryTitleInk.apply(page.findViewById(R.id.tv_music_library_title), night);
    }

    /**
     *
     * <p><b>为什么补底与补内缩必须成对</b>：{@code setBackgroundResource} 会把该视图
     * 自己的 padding 换成 drawable 的（本项目的行底 drawable 没声明 padding，= 0）。
     * 「重扫」出口的内缩写在 XML 里，切一次日夜档就被清零一次——
     * 于是那两个字会贴到自己那圈圆角边框上。
     *
     * <p>不可见的返回占位（1dp 的 {@link View}）不是 {@code TextView}，跳过。
     */
    private void applyRowBackground(View view) {
        if (view == null) {
            return;
        }
        view.setBackgroundResource(rowBackgroundRes());
        if (view instanceof android.widget.TextView) {
            int inset = (int) (SLOT_INSET_DP * page.getResources().getDisplayMetrics().density
                    + 0.5f);
            view.setPadding(inset, 0, inset, 0);
        }
    }

    /**
     * 当前档的行底 drawable（近透明三层 + 焦点框）。
     *
     * @return 日间档或夜间档那一支
     */
    int rowBackgroundRes() {
        return night ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day;
    }

    /**
     * 给一个 TextView 按档取文字色。
     *
     * <p>按 View 取再判类型：{@code btn_music_library_back} 现在是个不可见的占位 View
     * （理由见布局里那段注释），直接强转 TextView 会 ClassCastException。
     *
     * @param id   视图 id
     * @param role {@link SoftGlassScheme} 的文字角色
     * @param mode 日夜档
     */
    private void applyColor(int id, int role, int mode) {
        View view = page.findViewById(id);
        if (!(view instanceof android.widget.TextView)) {
            return;
        }
        android.widget.TextView tv = (android.widget.TextView) view;
        android.content.res.Resources res = page.getResources();
        if (com.lykeke.launcher.ui.WallpaperBlur.current() != null
                && tv.getWidth() > 0 && tv.getWindowToken() != null) {
            int[] layers = com.lykeke.launcher.ui.GlassTextInk.glassLayers(
                    res, night, com.lykeke.launcher.ui.GlassArea.MAIN);
            int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
            if (role == SoftGlassScheme.ROLE_TEXT_PRIMARY) {
                tv.setTextColor(com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                        tv, night, primary[0], primary[1], layers, tv));
            } else {
                int[] muted = com.lykeke.launcher.ui.GlassTextInk.mutedCandidates(res);
                tv.setTextColor(com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                        tv, night, muted[0], muted[1], primary[0], primary[1], layers, tv));
            }
            return;
        }
        tv.setTextColor(SoftGlassScheme.color(res, role, mode));
    }
}
