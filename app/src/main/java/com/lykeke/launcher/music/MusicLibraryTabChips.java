package com.lykeke.launcher.music;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 *
 * <p><b>为什么单独一个类</b>：{@code MusicLibraryPageView} 已经贴着 500 行门槛。
 * 「造一片 + 给它接焦点」是一段与曲库内容无关的话，抽出来之后
 * 页面只剩「本页的页签怎么用」，造法这一段也有地方放。
 *
 * <ol>
 *   <li><b>焦点落到哪一片就切到哪一片</b>——原来四片只是「点一下才切」。
 *       曲库本体四类共用同一份版面，焦点走一走不切没关系；
 *       于是「焦点在收藏片上、屏幕还显示着曲库的列表」就是错的。</li>
 *   <li><b>片要有 id</b>——焦点链靠 id 相连（{@code setNextFocusLeftId}），
 *       代码里造的控件默认没有 id，得补一个。</li>
 * </ol>
 */
final class MusicLibraryTabChips {

    /** 一片的固定外观：片高（dp）。 */
    private static final int HEIGHT_DP = 48;

    private MusicLibraryTabChips() {
    }

    /**
     * 造一页的全部分类片，铺进横排。
     *
     * @param context    宿主上下文
     * @param tabBar    横排容器
     * @param labels    每片的文案
     * @param background 每片的常态底（drawable res）
     * @param onPick    「用户选中了第几片」的回调（点击与获焦都走它）
     * @return 造出来的片（顺序与 index 一致）
     */
    static TextView[] build(android.content.Context context, LinearLayout tabBar,
                            String[] labels, int background, TabPick onPick) {
        int count = labels.length;
        TextView[] chips = new TextView[count];
        tabBar.removeAllViews();
        for (int i = 0; i < count; i++) {
            final int index = i;
            TextView chip = new TextView(context);
            chip.setLayoutParams(new LinearLayout.LayoutParams(
                    0, dp(context, HEIGHT_DP), 1f));
            chip.setGravity(Gravity.CENTER);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, tabSp(context));
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setTypeface(null, Typeface.NORMAL);
            chip.setBackgroundResource(background);
            chip.setText(labels[i]);
            // 焦点链靠 id 相连，代码里造的控件没有 id —— 补一个（与 FocusChain 同一口径）。
            if (chip.getId() == View.NO_ID) {
                chip.setId(View.generateViewId());
            }
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onPick.pick(index);
                }
            });
            chip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    if (hasFocus) {
                        onPick.pick(index);
                    }
                }
            });
            chips[i] = chip;
            tabBar.addView(chip);
        }
        linkHorizontally(chips);
        return chips;
    }

    /**
     * 分类片的字号（sp）：取 {@code music_category_tab_text} 令牌（18sp）。
     *
     * 「页面标题 ≫ 页签 ≫ 列表正文」的层级差，
     * 原来的标题与页签只差 4sp，远看分不出层级。
     * 令牌三档同值（见 values/dimens.xml 的注释）。
     *
     * @param context 任意 Context
     * @return 字号（sp）
     */
    private static float tabSp(android.content.Context context) {
        return context.getResources().getDimension(
                com.lykeke.launcher.R.dimen.music_category_tab_text)
                / context.getResources().getDisplayMetrics().scaledDensity;
    }

    /** dp → px。 */
    private static int dp(android.content.Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * 左右键在片与片之间走（显式接，不靠几何搜索）。
     *
     * <p><b>为什么显式接</b>：分类片在一行 {@code LinearLayout} 里，
     * 几何焦点搜索一般能横着走；但页面根是 ScrollView 那一层，
     * 几何搜索会先命中大矩形，DOWN 直接跳过整片列表
     */
    static void linkHorizontally(TextView[] chips) {
        for (int i = 0; i < chips.length; i++) {
            TextView chip = chips[i];
            if (chip == null) {
                continue;
            }
            if (i > 0 && chips[i - 1] != null) {
                chip.setNextFocusLeftId(chips[i - 1].getId());
            }
            if (i + 1 < chips.length && chips[i + 1] != null) {
                chip.setNextFocusRightId(chips[i + 1].getId());
            }
        }
    }

    /**
     * 当前那一片页签的控件（内容区与页签行接焦点链用）。
     *
     * @param chips 全部片
     * @param index 当前分类下标
     * @return 那一片的控件；下标越界时返回 null
     */
    static View currentChip(TextView[] chips, int index) {
        if (chips == null || index < 0 || index >= chips.length) {
            return null;
        }
        return chips[index];
    }

    /**
     * 控件 id，没有就补一个（与 {@link FocusChain} 同一口径）。
     *
     * @param view 控件；为 null 时返回 {@link View#NO_ID}
     * @return 控件 id
     */
    static int idOf(View view) {
        if (view == null) {
            return View.NO_ID;
        }
        if (view.getId() == View.NO_ID) {
            view.setId(View.generateViewId());
        }
        return view.getId();
    }

    /**
     * 分类片的文案（**四个**：歌曲 / 专辑 / 歌手 / 文件夹）。
     *
     * 「收藏 / 歌单 / 最近」被提到了左侧导航（它们是「去哪一块」，不是分类）。
     *
     * <p><b>为什么放这里</b>：文案与片是一件事的两面——
     * 「第几片是什么」只有一处真相，多一处就要多一处会走样的地方。
     *
     * @param context 任意 Context
     * @param index   片的下标
     * @return 那一片的文案
     */
    static String label(android.content.Context context, int index) {
        if (context == null) {
            return "";
        }
        switch (index) {
            case MusicLibraryPageView.TAB_ALBUM:
                return context.getString(com.lykeke.launcher.R.string.music_library_tab_album);
            case MusicLibraryPageView.TAB_ARTIST:
                return context.getString(com.lykeke.launcher.R.string.music_library_tab_artist);
            case MusicLibraryPageView.TAB_FOLDER:
                return context.getString(com.lykeke.launcher.R.string.music_library_tab_folder);
            default:
                return context.getString(com.lykeke.launcher.R.string.music_library_tab_songs);
        }
    }

    /**
     * 按当前焦点把分类片重画一遍（选中态跟着焦点走）。
     *
     * <p><b>选中态跟着焦点走</b>：焦点落在哪一片，那一片就是选中样式
     * （选中底 + 主文字色），其余各片是常态底 + 次文字色。
     * 用户因此随时看得见「现在看的是哪一类」。
     *
     * 原来未选中片直接取 {@code sg_text_secondary_*}（日间 {@code #333333}），
     * 而这一片压的是<b>两层玻璃</b>（整页那层 MAIN + 分类片自己那层 NAV），
     * 底是<b>用户自选的夜景壁纸</b>——按档定色等于假设「日间档的底一定是浅的」，
     * 于是<b>深灰压深底</b>，实测只有 1.64:1（判据 ≥4.5）。
     * 现在与桌面卡片、Dock 胶囊、空态卡<b>同一条链</b>
     * （{@code daynight/InkOnBackdrop}）：按实测面亮度在纯黑 / 纯白里挑，
     * 本色够不着 4.5:1 就升级到主文字那一档。
     *
     * 原来选中片直接取「按档定色」的主文字档（{@code SoftGlassScheme#ROLE_TEXT_PRIMARY}），
     * 日档就是<b>纯黑</b>——可它压的是 <b>12% 的强调墨色</b>
     * （{@code sg_accent_soft_day} = 黑 12%），
     * 底下又压着一张<b>夜景壁纸</b>：黑字压暗底，实测只有 <b>1.16:1</b>。
     * 现在选中片与未选中片走<b>同一条链</b>，只是<b>层序不同</b>：
     * 未选中片底下是「整页 MAIN 玻璃 + 片自己那层 NAV 玻璃」，
     * 选中片底下是「整页 MAIN 玻璃 + 片自己那层<b>强调墨色</b>」——
     * 两者压着的<b>根本不是同一张面</b>，墨色必须分别挑。
     *
     * @param chips        全部片
     * @param focusedIndex 当前焦点落在哪一片上
     * @param night        当前是否夜间档
     * @param normalBg     常态片底（drawable res）
     * @param selectedBg   选中片底（drawable res）
     */
    static void syncLook(TextView[] chips, int focusedIndex, boolean night,
                         int normalBg, int selectedBg) {
        if (chips == null) {
            return;
        }
        for (int i = 0; i < chips.length; i++) {
            TextView chip = chips[i];
            if (chip == null) {
                continue;
            }
            boolean selected = i == focusedIndex;
            // 选中片用强调底（sg_accent_soft_*，12% 墨色），未选中片用近透明底：
            // 两者都是 sg_* 双档令牌，不引入第三种颜色。
            chip.setBackgroundResource(selected ? selectedBg : normalBg);
            chip.setTextColor(adaptiveInk(chip, night, selected));
        }
    }

    /**
     * 那一片的字色：<b>按实测面亮度在纯黑 / 纯白里挑</b>。
     *
     * 选中片与未选中片<b>压着的面不是同一张</b>——
     * 选中片底下是 12% 的<b>强调墨色</b>（日间黑 / 夜间白，极性与玻璃相反），
     * 未选中片底下是 {@link com.lykeke.launcher.ui.GlassArea#NAV} 那层玻璃。
     * 原来选中片走「按档定色」，等于假设「日间档主文字压在浅底上」——
     * 可它压的是夜景壁纸上的一层黑墨，实测只有 1.16:1。
     *
     * <p><b>为什么选中片用「主文字档」而未选中片用「次文字档」</b>：
     * 层级仍由<b>底</b>与<b>字号</b>表达——选中片的底是强调底（明显的信号），
     * 未选中片是近透明底。字色则各自按<b>自己压着的那张面</b>挑，
     * 两条都必须过 4.5:1。
     *
     * <p><b>为什么采样要按「字占的那一段」</b>：分类片横跨整行，
     * 而字只有两个字；且片是 {@link android.view.Gravity#CENTER}——
     * 字在<b>中间</b>。按视图左边缘采，量到的是「整片压着什么」，
     * 不是「<b>这两个字</b>压着什么」——夜景壁纸上同一片里左边是暗街景、
     * 右边是被车灯照亮的橙色车，两者差着好几倍。
     *
     * <p><b>层序为什么是 MAIN → NAV</b>：字底下压着<b>两层</b>——
     * 整页那层（{@link com.lykeke.launcher.ui.GlassArea#MAIN}）
     * 与分类片自己那层。日间档每加一层白玻璃面就抬亮一点，
     * <b>只算一层等于把这张面算暗了</b>，挑出来的墨色于是偏亮。
     *
     * @param chip     那一片
     * @param night    当前是否夜间档
     * @param selected 这一片是不是选中态
     * @return 该用的那一支字色
     */
    private static int adaptiveInk(TextView chip, boolean night, boolean selected) {
        android.content.res.Resources res = chip.getResources();
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] secondary = com.lykeke.launcher.ui.GlassTextInk.secondaryCandidates(res);
        // 层序（自下而上）：整页那层 MAIN 玻璃在最底，
        // 上面是这一片自己那一层——未选中是 NAV 玻璃，选中是强调墨色。
        int[] layers = new int[]{
                com.lykeke.launcher.ui.GlassArea.fillOf(res,
                        com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0),
                selected
                        ? com.lykeke.launcher.ui.GlassTextInk.inkLayer(res, night)
                        : com.lykeke.launcher.ui.GlassArea.fillOf(res,
                                com.lykeke.launcher.ui.GlassArea.NAV, night ? 1 : 0),
        };
        if (selected) {
            // 选中片：主文字档（纯黑 / 纯白里挑更清楚的那个）。
            return com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                    chip, night, primary[0], primary[1], layers, chip);
        }
        // 未选中片：次文字档，本色够不着 4.5:1 就升级到主文字那一档。
        return com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                chip, night, secondary[0], secondary[1], primary[0], primary[1],
                layers, chip);
    }

    /**
     * 当前焦点落在哪一片上；没有焦点落在分类片上时退回当前分类。
     *
     * @param chips      全部片
     * @param fallback   兜底的那一片（当前分类）
     * @return 焦点所在那一片的下标
     */
    static int focusedIndex(TextView[] chips, int fallback) {
        if (chips == null) {
            return fallback;
        }
        for (int i = 0; i < chips.length; i++) {
            if (chips[i] != null && chips[i].isFocused()) {
                return i;
            }
        }
        return fallback;
    }

    /**
     * 把焦点放到指定那一片上。
     *
     * <p><b>为什么必须显式抢焦点</b>：曲库页是覆盖在音乐页之上的，音乐页被摘走时
     * 焦点跟着它一起没了（焦点不会自动落到覆盖页的第一片上）。
     * 实测：进本页之后连按 DOWN，焦点 nowhere 可去——分类片根本拿不到焦点，
     * 「左右键换分类」这条交互整条是死的。
     *
     * <p><b>为什么 post 一次</b>：挂上窗口的那一刻布局还没量完，
     * 这时候 {@code requestFocus()} 拿不到焦点。
     *
     * @param chips 全部片
     * @param index 要落在哪一片上
     */
    static void focusOn(final TextView[] chips, final int index) {
        if (chips == null || index < 0 || index >= chips.length) {
            return;
        }
        final TextView chip = chips[index];
        if (chip == null) {
            return;
        }
        chip.post(new Runnable() {
            @Override
            public void run() {
                // （它是可点条目），touch mode 下普通 requestFocus() 会返回 false。
                chip.requestFocusFromTouch();
            }
        });
    }

    /** 「用户选中了第几片」的回调（点击与获焦都走它）。 */
    interface TabPick {
        /** @param index 片的下标 */
        void pick(int index);
    }
}
