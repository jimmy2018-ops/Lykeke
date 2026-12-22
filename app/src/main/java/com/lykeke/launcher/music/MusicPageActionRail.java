package com.lykeke.launcher.music;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * 音乐页是弹层，桌面 Dock 在它下面仍然可见（整页玻璃底只有 10.2% 不透明度），
 * 而音乐页底部那一排入口（曲库 / 播放队列 / 投屏 / 分享歌词）**正好压在 Dock 那条
 * 水平带上**。实拍裁图放大后可见「未播放」（Dock 媒体格）与「曲库」（音乐页入口）
 * 两行字叠在一起，完全读不出来
 *
 * <p><b>竖排能彻底避开</b>：竖轨与 Dock 那条带不再抢<b>同一条边</b>——
 * Dock 是横的、贴屏幕下沿；竖轨是竖的、贴屏幕左边。两条各走各的边，
 * 交叠的那一小块面积自然消失。
 *
 * <p><b>为什么下沿还要让开 Dock</b>：竖轨虽然与 Dock 不共边，但它的下沿若一路
 * 排到屏幕最底，仍会压到 Dock 胶囊的上沿。竖轨高度因此**扣掉一条让位**
 * （{@code music_page_rail_bottom_inset} = Dock 高 + Dock 下边距，向上取到 4dp 栅格）。
 *
 * <p><b>四项与顺序</b>（不变）：曲库 / 播放队列 / 投屏 / 分享歌词。
 *
 * <p><b>为什么这里没有「当前项竖条」</b>：曲库页那条轨管的是「去哪一块」，
 * 「当前项」是<b>位置</b>信号，要一条竖条；本页这四项管的是「对当前这一首做什么」，
 * 是<b>动作</b>——没有「当前」这一说。
 * 混用两套信号会让用户分不清「我在哪」与「焦点在哪」（§8.11.2 那条理由）。
 * 因此这里只留**焦点态**（全站那一套：2dp 墨色环 + 环外反向亮带）。
 *
 * <p><b>与曲库页那条竖轨的关系</b>：曲库页左边也有一条竖轨
 * （{@link MusicLibraryNavRail}，四项是「曲库 / 收藏 / 歌单 / 最近」）。
 * 两条轨**各管各的页**，但**外观规格同档**（96dp 宽 / 64dp 行高 /
 * 24dp 图标 / 16sp 文字），免得同一个桌面里两条轨长得不一样、读成两个子系统。
 *
 * <p><b>零新增色值</b>：文字与图标走 {@link com.lykeke.launcher.ui.GlassTextInk}
 * 那条自适应链（候选色仍取 {@code SoftGlassScheme} 的既有角色），
 * 底与焦点框走既有的 {@code bg_music_btn_day/_night}
 * （那一支就是全站的玻璃底 + 焦点环）。
 * **本类不写任何色值。**
 *
 * <p><b>焦点链</b>（§6.1 口径）：
 * <ul>
 *   <li>四项之间 UP / DOWN 走（显式接，不靠几何搜索）；</li>
 *   <li>按 RIGHT 进内容区（由音乐页接）；</li>
 *   <li>按 LEFT 不动（竖轨是最左边，出去了就没地方去）。</li>
 * </ul>
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicPageActionRail extends LinearLayout {

    /** 导航项：曲库。 */
    static final int ITEM_LIBRARY = 0;
    /** 导航项：播放队列。 */
    static final int ITEM_QUEUE = 1;
    /** 导航项：投屏。 */
    static final int ITEM_CAST = 2;
    /** 导航项：分享歌词。 */
    static final int ITEM_SHARE = 3;

    /** 导航项总数。 */
    static final int ITEM_COUNT = 4;

    /** 每项的文字（与底部那一排同一批文案，顺序不变）。 */
    private static final int[] LABEL_RES = {
            R.string.music_library_title,
            R.string.music_queue_title,
            R.string.music_cast_action,
            R.string.music_lyric_share_action,
    };

    /** 每项的字形（自绘，零位图资源）。 */
    private static final int[] GLYPHS = {
            MusicLibraryGlyphView.GLYPH_LIBRARY,
            MusicLibraryGlyphView.GLYPH_PLAYLIST,
            MusicLibraryGlyphView.GLYPH_CAST,
            MusicLibraryGlyphView.GLYPH_SHARE,
    };

    /** 当前是否夜间档（取色与按钮底选哪一支）。 */
    private boolean night;

    /** 每一项的图标（自绘视图）。 */
    private final MusicLibraryGlyphView[] icons = new MusicLibraryGlyphView[ITEM_COUNT];
    /** 每一项的文字。 */
    private final TextView[] labels = new TextView[ITEM_COUNT];
    /** 每一项的整块（焦点站 / 点击站）。 */
    private final View[] items = new View[ITEM_COUNT];

    /**
     * @param context  宿主上下文
     * @param listener 选中回调；可为 null（本类自己不需要它——动作由各自那一项自己接）
     */
    MusicPageActionRail(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.TOP);
        buildItems();
        applyLook();
    }

    /** 造四项（图标 + 文字），并把上下键在四项之间接上。 */
    private void buildItems() {
        for (int i = 0; i < ITEM_COUNT; i++) {
            LinearLayout item = buildItem(i);
            icons[i] = (MusicLibraryGlyphView) item.getChildAt(0);
            labels[i] = (TextView) item.getChildAt(1);
            items[i] = item;
            addView(item);
        }
        linkVertically();
    }

    /**
     * 造一项：图标在上、文字在下（竖着摞）。
     *
     * <p><b>为什么竖着摞而不是并排</b>：这一轨的四项里有两项是**四字**
     * （「播放队列」「分享歌词」），并排排的话图标要占 24dp、
     * 文字只剩 60dp——16sp 的四字正好要 64dp，**放不下会被切**（实测切成了「播放队」）。
     * 竖着摞则文字独占整轨宽（96dp），四字有富余。
     *
     * <p><b>与曲库页那条轨的差别</b>：那条轨四项都是两字，并排放得下，
     * 所以它是并排的。两条轨的**规格**（96dp 宽 / 64dp 行高 / 24dp 图标 / 16sp 文字）
     * 仍然同档——同一个桌面里两条轨读起来是一个系统。
     *
     * @param index 这一项的下标
     * @return 那一项（焦点站 / 点击站）
     */
    private LinearLayout buildItem(int index) {
        int itemHeight = getResources().getDimensionPixelSize(
                R.dimen.music_page_rail_item_height);
        int iconSize = getResources().getDimensionPixelSize(
                R.dimen.music_page_rail_icon_size);

        LinearLayout item = new LinearLayout(getContext());
        item.setOrientation(VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, itemHeight));
        item.setFocusable(true);
        //
        // 实测（本轮在真机上验的）：一项同时是 focusableInTouchMode 时，
        // 按下那一笔会先让它拿到「触摸态焦点」，
        // 于是 UP 那一笔不再走 performClick()——**点下去没反应**，
        // 而同一项用 ENTER 键却是通的（焦点环也画得出来）。
        // 页面里其余能点的控件（btn_music_page_play 等）也都没设这一条，
        // 口径一致。
        //
        item.setClickable(true);
        //
        // 理由：这一项<b>自己带底</b>（{@code bg_music_btn_*}），
        // 而那个 selector 的常态支与 {@code state_focused} 支是<b>两层不同的底</b>
        // （常态 = NAV 玻璃 / 焦点 = 焦点环内侧那层）——
        // 压着的面不是同一张，墨色必须按新面重挑。
        // 不重挑的后果：焦点框一出现，字就压错了一层底。
        item.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                applyLook();
            }
        });

        MusicLibraryGlyphView icon = new MusicLibraryGlyphView(getContext());
        icon.setGlyph(GLYPHS[index]);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        icon.setLayoutParams(iconParams);
        item.addView(icon);

        item.addView(buildLabel(index));
        return item;
    }

    /**
     * 造那一项的文字（16sp，单行，居中）。
     *
     * <p><b>文字块不吃触摸</b>（clickable=false）：文字是那一项的一部分，
     * 点文字与点那一项是同一个动作；文字自己收下 DOWN 又不消费的话，
     * 父项就永远等不到 UP，「按下去没反应」就是这么来的。
     */
    private TextView buildLabel(int index) {
        TextView label = new TextView(getContext());
        label.setText(LABEL_RES[index]);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, labelSp());
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setClickable(false);
        label.setFocusable(false);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = gapIconText();
        label.setLayoutParams(labelParams);
        return label;
    }

    /**
     * 导航项文字的字号（sp）：取 {@code music_nav_label_text} 那一份。
     *
     * <p><b>为什么不取 {@code text_card_body}</b>：那一档在窄屏两档里是 14sp
     * （§2「12~15sp 只允许承载非关键辅助信息」），
     * 而这是四个**可按的动作**，属正文档，必须 ≥16sp。
     * {@code music_nav_label_text} 三档恒为 16sp，
     * 且与曲库页那条竖轨用的是同一支令牌——两条轨字阶同档。
     */
    private float labelSp() {
        return getResources().getDimension(R.dimen.music_nav_label_text)
                / getResources().getDisplayMetrics().scaledDensity;
    }

    /** 图标与文字之间那道气（`music_page_rail_gap`，0dp 半档）。 */
    private int gapIconText() {
        return getResources().getDimensionPixelSize(R.dimen.music_page_rail_gap);
    }

    /**
     * 上下键在四项之间走（显式接，不靠几何搜索）。
     *
     * <p><b>为什么两端自指</b>：第一项的 UP 指向自己、最后一项的 DOWN 指向自己——
     * 不接的话，末尾那一次 DOWN 会掉进几何搜索，
     * 焦点会顺着坐标跑到内容区里的某一枚控件（实测：最后一项按 DOWN 落到了
     * 「上一首」上）。自指之后，竖轨是一条**闭合**的链：
     * 在轨内上下走不会跑到别处去。
     */
    private void linkVertically() {
        for (int i = 0; i < ITEM_COUNT; i++) {
            View item = items[i];
            if (item == null) {
                continue;
            }
            if (i > 0) {
                item.setNextFocusUpId(idOf(items[i - 1]));
            } else {
                item.setNextFocusUpId(idOf(item));
            }
            if (i + 1 < ITEM_COUNT) {
                item.setNextFocusDownId(idOf(items[i + 1]));
            } else {
                item.setNextFocusDownId(idOf(item));
            }
        }
    }

    /**
     *
     * <p><b>为什么要显式接</b>：竖轨在页面<b>最左</b>，内容区在它右边——
     * 按 RIGHT 自然会走到右边，但几何搜索要靠坐标算，
     * 竖轨四项高度不一、位置又让开了上下两块，坐标不一定算得准。
     * 显式接一条 RIGHT → 内容区第一枚控件，四项都一样稳。
     *
     * <p><b>LEFT 不接</b>：竖轨已经是页面最左边，LEFT 出去没地方去——
     * 按了不动，比跳到页外更符合「这里是最左」这件事。
     *
     * @param content 内容区里第一枚可聚焦的控件；null 时不接
     */
    void linkRightInto(View content) {
        if (content == null) {
            return;
        }
        int target = idOf(content);
        for (int i = 0; i < ITEM_COUNT; i++) {
            View item = items[i];
            if (item != null) {
                item.setNextFocusRightId(target);
            }
        }
    }

    /**
     *
     * <p><b>为什么要有回程</b>：竖轨是页面<b>唯一</b>的导航列，
     * 用户在内容区里按 LEFT 若回不去，就等于「那条轨只能进不能出」——
     * 键鼠用户会觉得这条轨是死的。
     * 接回去之后，LEFT 在内容区与竖轨之间来回，同一个动作有两种结果，
     * 这与系统里侧栏的行为一致。
     *
     * @param content 内容区里第一枚可聚焦的控件；null 时不接
     */
    void linkLeftBack(View content) {
        if (content == null || items[0] == null) {
            return;
        }
        content.setNextFocusLeftId(idOf(items[0]));
    }

    /**
     * 控件 id，没有就补一个（与 {@code ui/FocusChain} 同一口径）。
     *
     * @param view 任意视图
     * @return 该视图的 id
     */
    private static int idOf(View view) {
        if (view.getId() == View.NO_ID) {
            view.setId(View.generateViewId());
        }
        return view.getId();
    }

    /**
     * 某一项的**整块**（焦点站 / 点击站）。
     *
     * @param index 项号
     * @return 那一项；下标越界时返回 null
     */
    View itemView(int index) {
        if (index < 0 || index >= ITEM_COUNT) {
            return null;
        }
        return items[index];
    }

    /**
     * 某一项的**文字**（改文案 / 改字色用）。
     *
     * <p>竖轨里每一项是「图标 + 文字」两块拼的容器，
     * 那一项本身不是 TextView——要改文案得拿到里面的文字块。
     *
     * @param index 项号
     * @return 那一项的文字；下标越界时返回 null
     */
    TextView labelOf(int index) {
        if (index < 0 || index >= ITEM_COUNT) {
            return null;
        }
        return labels[index];
    }

    /**
     * 某一项的**图标**（改字形 / 改色用）。
     *
     * @param index 项号
     * @return 那一项的图标；下标越界时返回 null
     */
    MusicLibraryGlyphView iconOf(int index) {
        if (index < 0 || index >= ITEM_COUNT) {
            return null;
        }
        return icons[index];
    }

    /**
     * 按当前档刷一遍外观：字色 + 按钮底（含焦点态那一支）。
     *
     * <p><b>底为什么走 {@code bg_music_btn_*} 这一支</b>：那是全站的
     * 「玻璃底 + 1dp 发丝边 + 焦点时 2dp 墨环 + 环外反向亮带」——
     * §6.1 那一套焦点框就在这个 selector 里，**本类不另画焦点环**。
     *
     * 原来取 {@code ROLE_TEXT_PRIMARY}（<b>按档定色</b>：日间纯黑 / 夜间纯白），
     * 可这一轨坐的是<b>整页玻璃</b>——底只有 10% 不透明度，
     * 字真正压着的是<b>用户自选的壁纸</b>。
     * 「按档定色」等于假设「日间档的底一定是浅的」，
     * 于是在<b>夜景壁纸</b>上就是「黑字压深底」：
     * 实测日档「播放队列 / 投屏 / 分享歌词」三项分别只有
     * 3.68 / 3.31 / 3.33:1（判据 ≥4.5）。
     * 现在与曲库页竖轨、分类片<b>同一条链</b>
     * （{@code daynight/InkOnBackdrop}）：按实测面亮度在纯黑 / 纯白里挑。
     */
    private void applyLook() {
        int mode = night ? 1 : 0;
        int buttonBg = night ? R.drawable.bg_music_btn_night : R.drawable.bg_music_btn_day;
        for (int i = 0; i < ITEM_COUNT; i++) {
            int ink = adaptiveInk(labels[i], i);
            if (icons[i] != null) {
                icons[i].setColor(ink);
            }
            if (labels[i] != null) {
                labels[i].setTextColor(ink);
            }
            if (items[i] != null) {
                items[i].setBackgroundResource(buttonBg);
            }
        }
    }

    /**
     * 那一项的字色：<b>按实测面亮度在纯黑 / 纯白里挑</b>。
     *
     * <p><b>为什么图标与文字用同一支</b>：图标与文字在界面上是<b>同一个信号</b>
     * （那一项叫什么），颜色分开会出现「图标亮着、文字发灰」的半吊子状态。
     *
     * <p><b>采样按「字占的那一段」</b>：竖轨只有 96dp 宽，
     * 按整块视图采会把图标那一块也算进来；
     * 按字那一段采，量到的才是「<b>这几个字</b>压着什么」。
     *
     * <p><b>层序：整页那层 MAIN 玻璃 + 那一项自己那一层</b>。
     * 自己那一层按这一项的<b>状态</b>取（见 {@link #itemLayer}）——
     * 常态是 {@code bg_music_btn_*} 的常态支（NAV 玻璃），
     * 获焦时是它的 {@code state_focused} 支（焦点环内侧那层）。
     *
     * {@code sg_accent_soft_*}（<b>黑</b> 12%），
     * 那是 {@code bg_music_btn_*} 的 <b>{@code state_pressed}</b> 支——
     * <b>常态根本没有那一层</b>。日间档的真实底是<b>白</b>玻璃（NAV 14.9%），
     * 按「黑 12%」去算就把面算暗了一档，于是挑出黑字，
     * 压在夜景壁纸上只剩 2.04~2.36:1（判据 ≥4.5）。
     *
     * <p><b>为什么走主文字档</b>（界面规范 §8.9.4「图标 / 文字字色 =
     * {@code sg_text_primary_*}」）：这一轨的四项是<b>可按的动作</b>，
     * 且实测面在 0.12~0.29 之间来回——主文字档在纯黑 / 纯白里挑，
     * 挑中的那一支在<b>真实面</b>上永远是<b>对比度最高</b>的那一支，
     * 容错窗口最大。
     *
     * @param label 那一项的文字（采样范围按它算）
     * @param index 那一项的下标（决定自己那一层取哪一支）
     * @return 该用的那一支字色
     */
    private int adaptiveInk(TextView label, int index) {
        android.content.res.Resources res = getResources();
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        // 层序（自下而上）：整页那层 MAIN 玻璃在最底，上面是这一项自己那一层。
        int[] layers = {
                com.lykeke.launcher.ui.GlassArea.fillOf(res,
                        com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0),
                itemLayer(index),
        };
        return com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                this, night, primary[0], primary[1], layers, label);
    }

    /**
     * 那一项<b>自己</b>压着的那一层底（{@code bg_music_btn_*} 那一支）。
     *
     * <p><b>为什么按状态取两支</b>：{@code bg_music_btn_day/_night} 是个 selector，
     * 常态支是 NAV 玻璃（{@code sg_nav_glass_*}），
     * {@code state_focused} 支是焦点环内侧那层（{@code sg_focus_halo_*}）——
     * <b>两支的厚薄与极性都不同</b>，压着的面不是同一张。
     *
     * @param index 那一项的下标
     * @return 该项自己那一层的 ARGB（自带 alpha）
     */
    private int itemLayer(int index) {
        android.content.res.Resources res = getResources();
        if (index >= 0 && index < ITEM_COUNT && items[index] != null
                && items[index].isFocused()) {
            return com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                    com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_HALO, night ? 1 : 0);
        }
        return com.lykeke.launcher.ui.GlassArea.fillOf(res,
                com.lykeke.launcher.ui.GlassArea.NAV, night ? 1 : 0);
    }

    /** 日夜档变了：重刷外观。 */
    void applyNight(boolean isNight) {
        night = isNight;
        applyLook();
    }
}
