package com.lykeke.launcher.music;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>信息结构</b>（左侧侧栏 + 分类页签 + 全部播放行，**界面完全自绘**）：
 *
 * <pre>
 * ┌────┬──────────────────────────────┐
 * │ ▎曲 │  曲库                        │
 * │  收 │  [歌曲][专辑][歌手][文件夹]    │
 * │  歌 │  ▶ 全部播放          12 首    │
 * │  最 │  ┌────────────────────────┐  │
 * │  近 │  │ 空态卡                 │  │
 * └────┴──────────────────────────────┘
 * </pre>
 *
 * <p><b>四项</b>：曲库 / 收藏 / 歌单 / 最近。
 * 原来「收藏 / 歌单 / 最近」是曲库页顶部那一排七片里的三片，
 * 侧栏管「去哪一块」，顶部页签管「这一块里按什么分类看」。
 *
 * <p><b>当前项的信号</b>：左边贴一条 3dp 的墨色竖条（位置信号）；
 * 字色<b>按实测面亮度挑</b>——当前项取主文字那一档，未选中项取次文字那一档。
 *
 * （日间纯黑 / 夜间纯白），而导航轨<b>不画底</b>（§8.11.2）——
 * 那两个字<b>直接压在整页玻璃上</b>，日间档实测只有 <b>1.46:1</b>
 * （纯黑压夜景壁纸）。现在当前项与未选中项<b>走同一条自适应链</b>，
 * 只差一个档位；层级由竖条 + 档位表达，不由「按档定色」表达。
 *
 * <p><b>焦点链</b>（派单 §2）：
 * <ul>
 *   <li>导航项之间 UP / DOWN 走（显式接，不靠几何搜索）；</li>
 *   <li>导航项按 RIGHT 进内容区（由曲库页接）；</li>
 *   <li>导航项按 LEFT 不动（导航轨是最左边，出去了就没地方去了）。</li>
 * </ul>
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibraryNavRail extends LinearLayout {

    /** 导航项：曲库。 */
    static final int ITEM_LIBRARY = 0;
    /** 导航项：收藏。 */
    static final int ITEM_FAVORITE = 1;
    /** 导航项：歌单。 */
    static final int ITEM_PLAYLIST = 2;
    /** 导航项：最近。 */
    static final int ITEM_RECENT = 3;

    /** 导航项总数。 */
    static final int ITEM_COUNT = 4;

    /** 每项的字形（自绘，零位图资源）。 */
    private static final int[] GLYPHS = {
            MusicLibraryGlyphView.GLYPH_LIBRARY,
            MusicLibraryGlyphView.GLYPH_FAVORITE,
            MusicLibraryGlyphView.GLYPH_PLAYLIST,
            MusicLibraryGlyphView.GLYPH_RECENT,
    };

    /** 每项的文字（与 §8.11 的四项同名）。 */
    private static final int[] LABEL_RES = {
            R.string.music_library_title,
            R.string.music_library_tab_favorite,
            R.string.music_library_tab_playlist,
            R.string.music_library_tab_recent,
    };

    /** 当前项的下标。 */
    private int current = ITEM_LIBRARY;
    /** 当前是否夜间档（取色与竖条 drawable 选哪一支）。 */
    private boolean night;

    /** 每一项的图标（自绘视图）。 */
    private final MusicLibraryGlyphView[] icons = new MusicLibraryGlyphView[ITEM_COUNT];
    /** 每一项的文字。 */
    private final TextView[] labels = new TextView[ITEM_COUNT];
    /** 每一项的竖条（当前项才看得见）。 */
    private final View[] bars = new View[ITEM_COUNT];
    /** 每一项的整块（焦点站）。 */
    private final View[] items = new View[ITEM_COUNT];

    /** 「用户选了第几项」的回调。 */
    private PickListener listener;

    /** 「用户选了第几项」的回调（点击与获焦都走它）。 */
    interface PickListener {
        /** @param index 导航项下标 */
        void pick(int index);
    }

    /**
     * @param context  宿主上下文
     * @param listener 选中回调
     */
    MusicLibraryNavRail(Context context, PickListener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        setGravity(Gravity.START);
        int width = getResources().getDimensionPixelSize(R.dimen.music_nav_rail_width);
        setLayoutParams(new LayoutParams(width, LayoutParams.MATCH_PARENT));
        buildItems();
        applyLook();
    }

    /** 造四项（图标 + 文字 + 竖条）。 */
    private void buildItems() {
        for (int i = 0; i < ITEM_COUNT; i++) {
            LinearLayout item = buildItem(i);
            icons[i] = (MusicLibraryGlyphView) item.getChildAt(1);
            labels[i] = (TextView) item.getChildAt(2);
            bars[i] = item.getChildAt(0);
            items[i] = item;
            addView(item);
        }
        linkVertically();
    }

    /**
     * 造一项：竖条 + 图标 + 文字（横向排）。
     *
     * @param index 这一项的下标
     * @return 那一项（焦点站）
     */
    private LinearLayout buildItem(final int index) {
        int itemHeight = getResources().getDimensionPixelSize(R.dimen.music_nav_item_height);
        int iconSize = getResources().getDimensionPixelSize(R.dimen.music_nav_icon_size);
        int barWidth = getResources().getDimensionPixelSize(R.dimen.music_nav_bar_width);

        LinearLayout item = new LinearLayout(getContext());
        item.setOrientation(HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, itemHeight));
        item.setFocusable(true);
        //
        // 根因（framework 层）：View.onTouchEvent 处理 ACTION_UP 时先判
        // `isFocusable() && isFocusableInTouchMode() && !isFocused()`，
        // 成立就 requestFocus() 并把 focusTaken 置真；紧接着的 performClick()
        // 被 `if (!focusTaken)` 挡掉。所以**没在前台焦点上的**可点条目
        // 一按就「吃掉焦点、不触发点击」——点「歌单」进不去就是这么来的，
        // 而同一项用 ENTER 是通的（键盘路径不走这段判定）。
        //
        item.setClickable(true);

        View bar = new View(getContext());
        bar.setLayoutParams(new LinearLayout.LayoutParams(barWidth, LayoutParams.MATCH_PARENT));
        bar.setVisibility(GONE);
        item.addView(bar);

        MusicLibraryGlyphView icon = new MusicLibraryGlyphView(getContext());
        icon.setGlyph(GLYPHS[index]);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconParams.leftMargin = barWidth * 2;
        icon.setLayoutParams(iconParams);
        item.addView(icon);

        item.addView(buildLabel(index, barWidth));

        item.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                pick(index);
            }
        });
        item.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    pick(index);
                }
            }
        });
        return item;
    }

    /** 造那一项的文字（16sp，单行，靠左，与图标之间留一道气）。 */
    private TextView buildLabel(int index, int barWidth) {
        TextView label = new TextView(getContext());
        label.setText(LABEL_RES[index]);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, labelSp());
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = barWidth * 2;
        label.setLayoutParams(labelParams);
        return label;
    }

    /** 导航项文字的字号（sp）：取 dimens 令牌那一份（§2「字号只在这几档里取」）。 */
    private float labelSp() {
        return getResources().getDimension(R.dimen.music_nav_label_text)
                / getResources().getDisplayMetrics().scaledDensity;
    }

    /**
     * 上下键在四项之间走（显式接，不靠几何搜索）。
     *
     * 第一项的 UP 与最后一项的 DOWN 没接，于是那两次按键掉进几何搜索——
     * 实测最后一项按 DOWN，焦点顺着坐标跑进了内容区的列表行，
     * 竖轨就变成一条**有缺口**的链，用户一按到底就跳出去、再也回不来。
     *
     * <p>自指之后竖轨是一条**闭合**的链：轨内上下走永远不会跑到别处，
     * 要进内容区按 RIGHT（{@code MusicLibraryFocusLinker#linkNavToContent} 接的）。
     */
    private void linkVertically() {
        for (int i = 0; i < ITEM_COUNT; i++) {
            View item = items[i];
            if (item == null) {
                continue;
            }
            int up = i > 0 ? MusicLibraryTabChips.idOf(items[i - 1]) : MusicLibraryTabChips.idOf(item);
            int down = i + 1 < ITEM_COUNT
                    ? MusicLibraryTabChips.idOf(items[i + 1]) : MusicLibraryTabChips.idOf(item);
            item.setNextFocusUpId(up);
            item.setNextFocusDownId(down);
        }
    }

    /** 选中第几项（并通知宿主）。 */
    private void pick(int index) {
        if (index < 0 || index >= ITEM_COUNT) {
            return;
        }
        if (current != index) {
            current = index;
            applyLook();
        }
        if (listener != null) {
            listener.pick(index);
        }
    }

    /** 当前项的下标。 */
    int currentItem() {
        return current;
    }

    /** 切到第几项（代码驱动，比如曲库页在收藏页里跳回来）。 */
    void setCurrentItem(int index) {
        if (index < 0 || index >= ITEM_COUNT || index == current) {
            return;
        }
        current = index;
        applyLook();
    }

    /** 当前项那一块（焦点站）。 */
    View currentItemView() {
        return items[current];
    }

    /** 焦点落在当前项上。 */
    void focusCurrent() {
        final View target = items[current];
        if (target == null) {
            return;
        }
        target.post(new Runnable() {
            @Override
            public void run() {
                // 于是 touch mode 下普通 requestFocus() 会返回 false、进页焦点落空。
                // 用平台这条入口既拿得到焦点，又不必把 touchFocus 加回去。
                target.requestFocusFromTouch();
            }
        });
    }

    /**
     * 按当前档刷一遍外观：当前项墨色 + 竖条，其余次文字档。
     *
     * <p><b>为什么竖条画成「GONE / VISIBLE」而不是换颜色</b>：
     * 竖条是「当前项」的**位置信号**，不选中的项上不该留一条灰杠。
     *
     * 原来未选中项直接取 {@code sg_text_secondary_*}（日间 {@code #333333}），
     * 而导航轨<b>不画底</b>（界面规范 §8.11.2：它就是页根底）——
     * 也就是说那两个字<b>直接压在这一屏的壁纸上</b>。
     * 按档定色等于假设「日间档的壁纸一定是浅的」，而壁纸是用户自选图，
     * 明暗不可控，于是<b>深灰压深底</b>：实测「收藏」只有 1.75:1、
     * 「最近」2.05:1（判据 ≥4.5）。
     * 现在与桌面卡片、Dock 胶囊、分类片<b>同一条链</b>
     * （{@code daynight/InkOnBackdrop}）：按实测面亮度在纯黑 / 纯白里挑，
     * 本色够不着 4.5:1 就升级到主文字那一档。
     */
    private void applyLook() {
        int mode = night ? 1 : 0;
        int barRes = night ? R.drawable.bg_music_nav_bar_night : R.drawable.bg_music_nav_bar_day;
        for (int i = 0; i < ITEM_COUNT; i++) {
            boolean selected = i == current;
            //
            // 改前它取 {@code ROLE_ACCENT}（日间纯黑 / 夜间纯白）——
            // 而导航轨**不画底**（§8.11.2），那两个字是**直接压在整页玻璃上**的。
            // 日间档实测只有 **1.46:1**（纯黑压夜景壁纸），
            // 与内容区标题那一行是同一个病：按档定色 = 假设「底一定是浅的」。
            //
            // **层级怎么办**：当前项取**主文字**那一档（纯黑 / 纯白），
            // 未选中项取**次文字**那一档（够不着 4.5:1 就升级到主文字）——
            // 两档都按实测挑，层级由**档位**表达，不由「按档定色」表达。
            // 再加上那条 3dp 竖条（位置信号），当前项一眼可辨。
            int color = selected ? adaptivePrimaryInk(labels[i]) : adaptiveInk(labels[i]);
            if (icons[i] != null) {
                icons[i].setColor(color);
            }
            if (labels[i] != null) {
                labels[i].setTextColor(color);
            }
            if (bars[i] != null) {
                bars[i].setVisibility(selected ? VISIBLE : GONE);
                if (selected) {
                    bars[i].setBackgroundResource(barRes);
                }
            }
        }
    }

    /**
     * 未选中项的字色：<b>按实测面亮度在纯黑 / 纯白里挑</b>。
     *
     * <p><b>为什么图标与文字用同一支</b>：图标与文字在界面上是<b>同一个信号</b>
     * （那一项叫什么），颜色分开会出现「图标亮着、文字发灰」的半吊子状态。
     *
     * <p><b>采样按「字占的那一段」</b>：导航轨只有 96dp 宽，
     * 按整块视图采会把图标那一块也算进来；
     * 按字那一段采，量到的才是「<b>这两个字</b>压着什么」。
     *
     * <p><b>层序为什么只有一层</b>：导航轨<b>不画底</b>（§8.11.2），
     * 它的底就是整页那层 MAIN 玻璃——这一层<b>已经算在</b>
     * {@link com.lykeke.launcher.ui.GlassArea#MAIN} 里，不重复合成。
     *
     * @param label 那一项的文字（采样范围按它算）
     * @return 该用的那一支字色
     */
    private int adaptiveInk(TextView label) {
        android.content.res.Resources res = getResources();
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] secondary = com.lykeke.launcher.ui.GlassTextInk.secondaryCandidates(res);
        // 层序（自下而上）：导航轨自己不画底，它压的就是整页那层 MAIN 玻璃。
        int[] layers = {
                com.lykeke.launcher.ui.GlassArea.fillOf(res,
                        com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0),
        };
        return com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                this, night, secondary[0], secondary[1], primary[0], primary[1],
                layers, label);
    }

    /**
     * <b>当前项</b>的字色：按实测面亮度在纯黑 / 纯白里挑（主文字那一档）。
     *
     * （日间纯黑 / 夜间纯白），而导航轨不画底——
     * 那两个字直接压在整页玻璃上，日间档实测只有 <b>1.46:1</b>。
     * 现在与未选中项<b>走同一条链</b>，只是取<b>主文字</b>那一档
     * （未选中项取次文字档，够不着 4.5:1 就升级到主文字）。
     *
     * <p>层序与采样口径与 {@link #adaptiveInk} 完全一样（同一块面、同一段字）——
     * 两处不许各写一份采样。
     *
     * @param label 那一项的文字（采样范围按它算）
     * @return 该用的那一支字色
     */
    private int adaptivePrimaryInk(TextView label) {
        android.content.res.Resources res = getResources();
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] layers = {
                com.lykeke.launcher.ui.GlassArea.fillOf(res,
                        com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0),
        };
        return com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                this, night, primary[0], primary[1], layers, label);
    }

    /** 日夜档变了：重刷外观。 */
    void applyNight(boolean isNight) {
        night = isNight;
        applyLook();
    }
}
