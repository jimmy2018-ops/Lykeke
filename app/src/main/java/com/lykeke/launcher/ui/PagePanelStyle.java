package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 全屏页版面规格（UI 表现层）：五个全屏页的<b>唯一真相来源</b>。
 *
 * <p>照 {@code docs/新版式设计方向.md} §5.3「保持全屏形态、内部现代化：
 * 大圆角面板 + 半透明 + 栅格留白，控件分区清晰」，把圆角、面板内边距、段间距、
 * 半透明档与日夜两档背景收在这一处。页内不许再写死这些数字——
 * 同一个版面参数写五份，第五份一定和第一份不一样。</p>
 *
 * <p><b>数值来源</b>（能复用就复用，不另立数字）：面板圆角 → {@code @dimen/card_radius}
 * （{@code bg_page_panel_*} 直接用）；内边距 → {@code card_padding}；段间距 →
 * {@code card_spacing}；页边距 → {@code page_inset} / {@code page_inset_vertical}；
 * 半透明档 → {@code fraction.page_panel_alpha}。</p>
 *
 * 且本机有模糊路径时，把面板底色换成「糊过的壁纸那一块 + 既有遮罩色 + 既有描边」的合成位图；
 * 关掉或拿不到一律原样走 2 参重载，<b>旧重载行为一个字不改</b>，六个既有调用点不用动。</p>
 *
 * <p><b>边界</b>：本类只出数值与 drawable，<b>不 new 任何 View</b>；{@code apply*} 只调既有 View
 * 的 setter。模糊算法在 {@link PanelBlurPainter}，本类只负责「裁哪一块、什么时候降级」。</p>
 */
public final class PagePanelStyle {

    /**
     *
     * <p><b>为什么与 {@code GlassRefraction} 同名</b>：这一层是<b>折射层的铺设方</b>——
     * 验收判据「{@code applyOpaqueGlassPanel: size=} 不得是 0x0」
     * 要与折射那条日志（{@code degraded} / {@code GLASSFRAME}）在<b>同一支</b>日志里查，
     * 一个标签查到底，不必在两支之间来回对时间戳。
     */
    private static final String TAG = "GlassRefraction";

    /**
     *
     * <p>用户没选过 {@code blur_enabled} 时按这一档生效——毛玻璃是本轮全站玻璃视觉的主效果，
     * 默认关着等于最平的那一版。开关仍在日夜设置页，用户关掉后落盘值覆盖本常量。
     */
    static final boolean DEFAULT_BLUR_ENABLED = true;

    /** 应用上下文（读 {@code blur_enabled} 用）：静态方法拿不到 Activity，只存应用上下文。 */
    private static volatile Context applicationContext;

    private PagePanelStyle() {
    }

    // ---------------- 规格取值（全部来自 dimens.xml） ----------------

    /** 面板内边距（px）。 */
    public static int panelPaddingPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.card_padding);
    }

    /** 面板之间的段间距（px）。 */
    public static int sectionGapPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.card_spacing);
    }

    /**
     * 面板圆角半径（px）：{@code @dimen/card_radius}，全站卡片与全屏页面板共用一档。
     *
     * <p><b>自绘视图也要走这里</b>：{@code bg_card_*}/{@code bg_page_panel_*} 这类
     * shape drawable 在 XML 里写 {@code @dimen/card_radius} 就够了，但用 Canvas 自己
     * 画的视图（如地图底图）拿不到那份 drawable，只能在代码里解出同一个半径。
     * 与其在那些类里另写一个数字，不如从这里取——同一个圆角改一处，全站一起变。
     */
    public static int panelCornerRadiusPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.card_radius);
    }

    /** 页面横向留白（px）。 */
    public static int pageInsetHorizontalPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.page_inset);
    }

    /** 页面上下留白（px）。 */
    public static int pageInsetVerticalPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.page_inset_vertical);
    }

    /**
     * 面板半透明档（0~1），日间与夜间共用一档。
     *
     * <p>{@code page_panel_alpha} 是 {@code type="fraction"}，用 {@link Resources#getFraction}
     * 取，与 density 无关——若写成 {@code type="dimen"}，同一份 0.90 在 density 2.0 的屏上
     * 会被乘成 1.8，钳到 1.0 就变成完全不通明的第二重真相。
     */
    public static float panelAlpha(Resources res) {
        return res == null ? 0f : res.getFraction(R.fraction.page_panel_alpha, 1, 1);
    }

    /**
     * 日/夜两档面板背景资源。
     *
     * @param night true 取夜间档
     * @return 背景 drawable 资源 id
     */
    public static int panelBackgroundRes(boolean night) {
        return night ? R.drawable.bg_page_panel_night : R.drawable.bg_page_panel_day;
    }

    /**
     * 页内可聚焦行的高度（px）：无触摸屏车机上，行高太小旋钮选不准。
     *
     * <p>来自 {@code dimens.page_row_height}（48dp）。五个页的行必须同高，
     * 否则同一份「方向键逐行下移」在不同页上手感不一致。
     */
    public static int rowHeightPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.page_row_height);
    }

    /** 页内行间距（px），来自 {@code dimens.page_row_gap}（8dp）。 */
    public static int rowGapPx(Resources res) {
        return res == null ? 0 : res.getDimensionPixelSize(R.dimen.page_row_gap);
    }

    // ---------------- 一行套用 ----------------

    /**
     * 把一块面板刷成统一形态：日夜两档背景 + 内边距 + 半透明档。
     *
     * @param panel 面板容器；为 null 时忽略
     * @param night true 用夜间档
     */
    public static void applyPanel(View panel, boolean night) {
        if (panel == null) {
            return;
        }
        Resources res = panel.getResources();
        panel.setBackgroundResource(panelBackgroundRes(night));
        int padding = panelPaddingPx(res);
        panel.setPadding(padding, padding, padding, padding);
        panel.setAlpha(panelAlpha(res));
    }

    /**
     *
     * <p><b>旧 2 参重载一字不改</b>：{@code blurEnabled == false}、或本机没有可用模糊路径、
     * 或壁纸/位图任何一步拿不到，一律原样停在 2 参重载画出来的那块半透明面板上，
     * 于是五个页面的六个既有调用点连签名都不用动。
     *
     * <p>合成位图里已经压了既有遮罩色与既有描边（见 {@link #blurBackdrop}），所以视觉上
     * 仍是那块半透明面板，只是透出来的底不再是纯色而是糊过的壁纸。
     *
     * @param panel       面板容器；为 null 时忽略
     * @param night       true 用夜间档
     * @param blurEnabled 用户开关；false 时行为与 2 参重载完全一致
     */
    public static void applyPanel(final View panel, final boolean night, boolean blurEnabled) {
        if (panel == null) {
            return;
        }
        applyPanel(panel, night);
        if (!shouldGlass(blurEnabled, PanelBlurPainter.canBlur())) {
            return;
        }
        if (panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            // 页面刚 inflate 出来还没测量：此刻裁不出面板那一块，等一次布局再试
            applyBackdropAfterLayout(panel, night, true);
            return;
        }
        applyBackdrop(panel, night, true);
    }

    /**
     * 把一块「自带圆角底色的视图」换成毛玻璃底（全屏页浮层遮罩 / 桌面卡片共用）。
     *
     * <p><b>语义</b>：开关开着且本机有模糊路径 → 贴玻璃；否则 → 还回贴之前记下的
     * {@code view.getBackground()}（从未贴过玻璃的视图在关闭态是空操作，所以关掉开关时零视觉差异）。
     * 只改背景，<b>不碰 padding、不碰 alpha</b>；玻璃类由 {@link #refreshBlurPanels()} 重刷。
     *
     * <p>包私有钩子（单测入口）：{@code view == null} 零动作；开关关 / 本机不能模糊就把底还回去。
     */
    public static void applyGlassBackground(final View view, final boolean night) {
        if (view == null) {
            return;
        }
        // 本入口是独立入口：桌面卡片只走这里、不走 applyPanel，
        // 不在这里绑上下文的话 applicationContext 永远是 null，
        // isBlurEnabled() 会在第一个判空处直接返回 false，玻璃永远贴不上。
        bindContext(view.getContext());
        GlassRefreshLedger.track(view, night, true);
        applyGlassBackground(view, night, isBlurEnabled(), PanelBlurPainter.canBlur());
    }

    /**
     *
     * <p><b>为什么</b>：柔和玻璃 的磨砂玻璃是「半透明底 + 顶高光 + 发丝边」三层<b>静态</b>结构
     * （本轮那几份 drawable 已经画好）。真模糊（截桌面快照再糊）会把那三层整块盖掉——
     * 实测：夜间的胎压卡从深色玻璃变成一片糊白，正是真模糊干的。
     *
     * <p>真模糊仍然服务<b>全屏页面板与浮层</b>（那些没有 柔和玻璃 静态玻璃底），所以
     * 这里只对「柔和玻璃 卡片底」关掉，不动别的路径。
     *
     * <p><b>怎么认出「这是一块 柔和玻璃 卡片底」</b>：卡片自己带标记（见
     * {@link #markSoftGlassSurface(View)}），不靠猜背景是什么颜色——
     * 猜颜色就等于把「长得像的」也算进去，早晚会误伤。
     *
     * @param view 目标视图；为 null 时零动作
     */
    public static void markSoftGlassSurface(View view) {
        if (view != null) {
            view.setTag(R.id.tag_sg_surface, Boolean.TRUE);
        }
    }

    /** 这块视图是不是 柔和玻璃 静态玻璃底（真模糊对它无效）。 */
    static boolean isSoftGlassSurface(View view) {
        return view != null && Boolean.TRUE.equals(view.getTag(R.id.tag_sg_surface));
    }

    /** @see #applyGlassBackground(View, boolean) */
    static void applyGlassBackground(final View view, final boolean night,
                                     boolean enabled, boolean blurAvailable) {
        if (view == null) {
            return;
        }
        if (isSoftGlassSurface(view)) {
            // 柔和玻璃 静态玻璃底：真模糊会把那三层结构整块盖掉，这里一律不贴。
            return;
        }
        if (!shouldGlass(enabled, blurAvailable)) {
            GlassBaseLedger.restore(view);      // 开关关了就别留着那条玻璃底
            return;
        }
        if (view.getWidth() <= 0 || view.getHeight() <= 0) {
            applyBackdropAfterLayout(view, night, false);   // 还没测量：等一次布局再贴
        } else {
            applyBackdrop(view, night, false);
        }
    }

    /** 该不该做玻璃：开关 && 本机可模糊。 */
    public static boolean shouldGlass(boolean enabled, boolean blurAvailable) {
        return enabled && blurAvailable;
    }

    /**
     * 等一次布局之后再贴底（面板 / 浮层 / 卡片共用）。
     *
     * <p><b>为什么必须要这一步</b>：页面在构造函数里就调 {@code applySection}，那一刻面板的
     * 宽高还是 0，裁不出一块「面板在屏幕上占的位置」。只试一次、不重投：只在测量之后试一次，
     * 命中就上、没命中就放弃——重投会在 setBackground 触发的二次布局上打转。
     */
    private static void applyBackdropAfterLayout(final View view, final boolean night,
                                                 final boolean withAlpha) {
        //
        // 原来的写法在桌面卡片上会**看运气**：卡片的构造期宽高都是 0，post 排进队列；
        // 队列执行时若这一帧还没量完，条件不成立、直接放弃，玻璃就永远不贴。
        // 三张卡构造顺序不同，天气卡侥幸量到了、胎压卡没有——同一屏上
        // 天气卡糊成白片、胎压卡几乎不糊，用户看到的「两张卡不一样」根因就在这里。
        // 布局监听只在真正量出尺寸后触发，不依赖 post 与测量谁先谁后。
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (view.getWidth() <= 0 || view.getHeight() <= 0) {
                    return;                     // 这次布局还没给出尺寸，等下一次
                }
                view.removeOnLayoutChangeListener(this);   // 只贴一次，摘掉避免二次布局打转
                applyBackdrop(view, currentNight(view, night), withAlpha);
            }
        });
        view.requestLayout();
    }

    /** 账本里该视图当前的日夜档；没登记过（非玻璃目标）就用调用方给的档。 */
    private static boolean currentNight(View view, boolean fallback) {
        return GlassRefreshLedger.currentNight(view, fallback);
    }

    /**
     * 真正把模糊底贴上去；拿不到就什么都不做，视图留在调用点自己画的那一块底上。
     * 玻璃类贴之前先记账，否则开关关了没有东西可还。
     */
    private static void applyBackdrop(View view, boolean night, boolean withAlpha) {
        if (isSoftGlassSurface(view)) {
            // 柔和玻璃 静态玻璃底：真模糊会把那三层结构整块盖掉，这里一律不贴。
            // 这一处是唯一的收口——「等一次布局再贴」那条路最后也走这里，
            // 只在入口处判一次不够（排队的那次贴会绕过入口）。
            return;
        }
        Drawable blur = PanelBlurBackdrop.of(view, night);
        if (blur == null) {
            return;
        }
        if (!withAlpha) {
            GlassBaseLedger.remember(view, view.getBackground(), blur);
        }
        view.setBackground(blur);
        if (withAlpha) {
            view.setAlpha(1f);      // 面板类连 alpha 一起压；玻璃类不碰 alpha（卡片的透明度归卡片自己）
        }
    }

    // ---------------- 玻璃底的回退账本 ----------------
    //
    // 视图 → 「它自己的底 + 我们贴上去的那张」的账不在本类：贴之前记账、关掉开关时还回去，
    // 全在包私有的 {@link GlassBaseLedger} 里（数据结构与那段弱引用推理放在一起）。

    /**
     * 把页内一段（标题 + 控件组）刷成统一形态：段间留白 + 面板形态（含毛玻璃档）。
     *
     * <p>{@code first} 为 true 时不留上边距——页首那段再多 10dp 会把内容顶下去，
     * 600px 高的车机上这一条边距很实在。
     *
     * <p><b>为什么走 3 参重载</b>：五个页面的十七个 {@code applySection} 调用点一个都不改，
     * 毛玻璃一开就自动生效。开关状态由 {@link #isBlurEnabled()} 统一回答，
     * 页面不必各自去读存储——那样五个页就有五份读法。
     *
     * @param section 段容器；为 null 时忽略
     * @param night   true 用夜间档
     * @param first   是否是页内第一段
     */
    public static void applySection(View section, boolean night, boolean first) {
        if (section == null) {
            return;
        }
        applyPanel(section, night, isBlurEnabled());
        if (isBlurEnabled()) {
            GlassRefreshLedger.track(section, night, false);  // 开关一变由 refreshBlurPanels 重刷
        }
        //
        // 为什么必须在这里、而不是各页自己补：段面板的底换成了当档那一块
        // （日档 55% 白玻璃 / 夜档 55% 深玻璃），可段里的字是**布局里 inflate 出来的**，
        // 它们的 `android:textColor` 写的是 `@color/fg`（#F8FAFC 近白）这类
        // 「深底浅字」令牌，只有一份、没有日间变体。底换了档、字没换，
        // 关于页段标题 1.22:1 / 按键映射 1.22:1 / 故障汇报 1.23:1 / 抬头显示 1.21:1，
        // 门槛 4.5:1，全都不达标。
        //
        // 为什么刷在 `applyPanel` **之后**（顺序有讲究）：`applyPanel` 会
        // `setBackgroundResource` + `setPadding`，而 `setBackground` 会把该视图自己的
        // padding 重置成 drawable 的 padding；字色与底是同一件事的两半，
        // 底先落定、字随后压上去，才谈得上「这一档的对比度」。
        //
        // 为什么用 `PageTextPalette` 而不是 `PageGlassInk`：段面板**自带底**
        // （`bg_page_panel_*` 55% 玻璃），按界面规范.md §12B.3 那一行
        // 「带底的那一段不归自适应墨色管」——它的字色按档走 `PageTextPalette` 就够；
        // 按整页玻璃去挑反而会挑错（日档壁纸亮、面板也亮，两边碰巧同向时看不出差别，
        // 不同向时就会挑出反的那一支）。
        PageTextPalette.apply(section, night);
        applySectionGap(section, first);
        //
        // 整页玻璃跟上了档（`PageGlassBinder` 有 `IThemeApplier.Listener`），
        // **段面板没跟上**——`applySection` 只在构造期调一次。
        // 实测（旧版包与新版包，同一台机、同一条流程各拍一遍）：
        // 段间缝（只有整页玻璃）9.3 → 150.3（跟上了）；
        // 段底（`applySection` 的底）**旧版包 28.0 → 37.7（停住不动，没跟上）**，
        // **新版包 28.0 → 229.0（跟上了，与新开日档页同位置 229.0 对上）**。
        // 不是反了，是停住不动。
        //
        // **为什么登记在这里而不是各页自己管**：分段清单是「这一页有哪几段」这件事，
        // 只有铺段底的那一处知道。登记口收在这里，切档回调只管「按新档把登记过的段重刷一遍」。
        SectionFollowTier.register(section, night, first);
    }

    /**
     * 页内分段跟档的<b>唯一入口</b>：页在装配时登记自己，切档回调来时按新档重刷全部分段。
     *
     * <p><b>为什么不在 {@code PagePanelStyle} 里直接写「切档时刷一遍」</b>：
     * 那样每一页都要自己注册一条 {@code IThemeApplier.Listener}，
     * 同一个档位就有 N 处各刷一遍，且顺序不确定——中间那一帧会露出上一档的发丝边。
     * 于是「注册」收在 {@link PageGlassBinder} 那一条回调上：
     * <b>一次切档、一个回调、先页后段</b>。
     *
     * @param page  页面根；为 null 时什么都不做
     * @param night 新的一档
     * @return 实际重刷的段数
     */
    public static int refreshSections(View page, boolean night) {
        return SectionFollowTier.refresh(page, night);
    }

    /**
     * 登记一段<b>走 {@link #applyPanel} 而不是 {@link #applySection}</b> 的段，
     *
     * <p><b>为什么要有这一支</b>：{@link #applySection} 自己管「换底 + 按档字色 + 段间距」，
     * 所以它天然跟档（登记进 {@link SectionFollowTier}）。
     * 而 {@link #applyPanel} <b>只换底</b>——它管的是「一块面板长什么样」，
     * 不管「段里那些字是什么颜色」。全工程有一处段走的是它：
     * {@code ui/DayNightSettingsPage} 的「显示效果」段（它的底由毛玻璃开关决定，
     * 改走 {@code applySection} 会把开关语义一起改掉）。
     *
     * <p>那一段的字色由调用方补一次 {@link PageTextPalette#apply(View, boolean)}，
     * 但<b>切档时</b>没人会再补——于是它停在装配那一刻的档上。
     * 本方法把它登记进跟档清单，切档回调来时按新档<b>重刷它的底与字色</b>。
     *
     * <p><b>重刷走的是 {@link #applyPanel} + {@link PageTextPalette#apply}</b>（同一支），
     * 与装配期逐字一致。
     *
     * @param section 段容器；为 null 时忽略
     * @param night   该段当前用的档
     * @param blur    该段的底是否走毛玻璃（由开关决定）
     * @param first   该段是不是它那一页的第一段
     */
    public static void registerPanelSection(View section, boolean night, boolean blur,
                                           boolean first) {
        if (section == null) {
            return;
        }
        SectionFollowTier.registerPanelSection(section, night, blur, first);
    }

    /**
     * 只调整段间距，不动背景（用于已经自带底色的容器）。
     *
     * @param section 段容器；为 null 时忽略
     * @param first   是否是页内第一段
     */
    public static void applySectionGap(View section, boolean first) {
        if (section == null) {
            return;
        }
        LinearLayout.LayoutParams lp = linearParamsOf(section);
        if (lp == null) {
            return;
        }
        lp.topMargin = first ? 0 : sectionGapPx(section.getResources());
        section.setLayoutParams(lp);
    }

    /**
     * 页面根容器留白：四周统一，避免五个页各写一套 padding。
     *
     * @param root 页面根容器；为 null 时忽略
     */
    public static void applyPageInset(View root) {
        if (root == null) {
            return;
        }
        bindContext(root.getContext());
        Resources res = root.getResources();
        int horizontal = pageInsetHorizontalPx(res);
        int vertical = pageInsetVerticalPx(res);
        root.setPadding(horizontal, vertical, horizontal, vertical);
    }

    /**
     * 页边距 + 根底色一起刷（带日夜档）。
     *
     * <p><b>为什么要刷根底</b>：各弹层页的布局根节点写死 {@code android:background="@color/bg"}
     * （{@code #FF0F0F23} 深黑），只有一份、没有夜间变体。日间档下桌面卡片是白玻璃、
     * 弹层页根底却是深黑，用户说的「桌面 UI 与详情页颜色不统一」有一半来自这里。
     * 底色仍取 {@code ThemeColors} 那一套，不在本类写颜色值。</p>
     *
     * @param root  页面根容器；为 null 时忽略
     * @param night true 用夜间档
     */
    public static void applyPageInset(View root, boolean night) {
        applyPageInset(root);
        if (root != null) {
            root.setBackgroundColor(themeColors(night).background());
            PageTextPalette.apply(root, night);   // 底与字永远同一档
        }
    }

    /**
     * 页根底色（按档）：**规范底**——日间 {@code sg_page_bg_day}（纯白）/ 夜间
     * {@code sg_page_bg_night}（纯黑）。
     *
     * <p><b>为什么这一档要走 {@code sg_page_bg_*} 而不是 {@code ThemeColors.background()}</b>：
     * 后者是页面<b>内容层</b>的老底色（浅灰 / 深蓝黑），而 {@code 界面规范.md}
     * §1.2 / §1.3 定的页根底是纯白 / 纯黑——用户口径「白天模式就是白，黑夜模式就是黑」。
     * 两支色都在既有色板里，本方法只做**角色 → 资源**的翻译，不新增色值。
     *
     * 本方法给那类页一个「说明行有规范底可压」的落点。
     *
     * @param res   资源表（取本应用的色板）；null 时返回 0
     * @param night true 取夜间档
     * @return ARGB 颜色值；资源表为 null 时返回 0
     */
    public static int pageBackgroundColor(Resources res, boolean night) {
        if (res == null) {
            return 0;
        }
        return res.getColor(night ? R.color.sg_page_bg_night : R.color.sg_page_bg_day);
    }

    /**
     *
     * <p><b>为什么这类面板不能是纯近透明玻璃</b>：面板里装的是**运行期上色的内容**
     * （天气读数、探测明细、HUD 预览、菜单行），那些字色里含在线绿 / 失败橙 / 告警红，
     * 而它们压在面板底上。若面板底下直接透出<b>夜景壁纸</b>，10% 的玻璃（§7 的硬上限）
     * 状态行「释放内存：✓ 可用」那几行直接压在车身上，读不出来。
     *
     * <p><b>所以这类面板是「规范底 + 玻璃」**：底层是<b>不透明</b>的
     * {@code sg_page_bg_day} / {@code sg_page_bg_night}（§1.2 / §1.3 的页根底），
     * 上面压玻璃三层（边缘折射 / 高光 / 厚度）与 1dp 发丝边。
     * 玻璃质感（折射带、顶高光、圆角、边）都还在，
     * 只是**不再透出壁纸**——可读性由规范底保证，不靠壁纸明暗。
     *
     * <p><b>与 {@link PageGlassSurface} 的分工</b>：那一支是「铺满全屏的整页」
     * （底下是壁纸，页面本身是玻璃）；本类是「居中弹层面板」
     * （面板里要读字，底下垫规范底）。两者都不许直接引用玻璃令牌，
     * 玻璃值一律经 {@link GlassArea} 取。
     *
     *
     * <p><b>实测复现的缺陷</b>：装机 logcat 抓到
     * {@code I/GlassRefraction: applyOpaqueGlassPanel: size=0x0} <b>多次</b>——
     * 面板在 {@code show()} 之前宽高为 0，此刻它压着的那块壁纸区域
     * <b>根本不存在</b>，取不到采样源，铺上去的等于「没有折射层的那一档」。
     * 改前虽然有一道「等布局回来再补铺」，
     * 但那一次<b>0×0 的铺底仍然发生了</b>——它盖掉了面板自己的底，
     * 而补铺只在<b>面板自己的布局</b>回来时才发生；
     * 浮层窗口（Dialog）第一次布局回来之前，那一屏就是「0×0 铺过」的形态。
     *
     * <p><b>修法</b>：宽高为 0 时<b>直接不铺</b>，改为等一次布局
     * （{@link #refreshOpaqueGlassAfterLayout}），回来再铺。
     * 判据从「铺完再补刷」改成「<b>先有尺寸再铺</b>」——
     * <b>0×0 的那一次铺底整个取消</b>。
     *
     * @param panel 面板；为 null 时什么都不做
     * @param night true 表示夜间档
     */
    public static void applyOpaqueGlassPanel(View panel, boolean night) {
        applyOpaqueGlassPanel(panel, night, false);
    }

    /**
     *
     * <p><b>为何满屏页要去圆角</b>：圆角 {@code card_radius} 是「一块浮在别的东西
     * 之上的卡片」的形状；满屏页没有「外面的底」——四角画上圆角，屏四个角就会
     * 露出后面那一层（桌面 / 壁纸），读作「一块没铺满的卡片」。
     *
     * <p>半径归零只影响形状，玻璃三层（折射 / 高光 / 厚度）与发丝边一字未改。
     *
     * @param panel  面板；为 null 时什么都不做
     * @param night  true 表示夜间档
     * @param square true 表示方角（半径 0，满屏页用）
     */
    public static void applyOpaqueGlassPanel(View panel, boolean night, boolean square) {
        applyPanelGlass(panel, night, square, true);
    }

    /**
     * 同上，但底是<b>半透</b>的：玻璃层下面不垫不透明规范底，壁纸从玻璃里透出来。
     *
     * 满屏页上读作「一整块纯黑硬板」，玻璃的折射 / 高光 / 发丝边全看不见。
     * 只给「整屏都是自绘内容、底下没有第三方来源」的满屏页用（工具箱）。
     *
     * <p>文字可读性不再靠面板底，改由<b>逐行局部暗底</b>保证
     * （见 {@code ToolboxPanelLayout#applyTextBackdrops}）。
     *
     * @param panel  面板；为 null 时什么都不做
     * @param night  true 表示夜间档
     * @param square true 表示方角（半径 0，满屏页用）
     */
    public static void applyTranslucentGlassPanel(View panel, boolean night, boolean square) {
        applyPanelGlass(panel, night, square, false);
    }

    /**
     * 同上，但底是<b>压暗</b>的：保留玻璃，同时把底下那一层（桌面 / 别的页面）压下去。
     *
     * 共享模糊壁纸层（{@link WallpaperBlur#region}），玻璃透出的只有壁纸、绝不透出
     * 底层桌面卡片文字；仅在无模糊底（视频 / 动态壁纸 / 解码中）时回落到压暗规范底挡住桌面。
     *
     * @param panel  面板；为 null 时什么都不做
     * @param night  true 表示夜间档
     * @param square true 表示方角（半径 0，满屏页用）
     */
    public static void applyDimmedGlassPanel(View panel, boolean night, boolean square) {
        applyPanelGlass(panel, night, square, false, 0xC8);
    }

    private static void applyPanelGlass(View panel, boolean night, boolean square,
                                        boolean opaqueBase) {
        applyPanelGlass(panel, night, square, opaqueBase, 0xFF);
    }

    private static void applyPanelGlass(View panel, boolean night, boolean square,
                                        boolean opaqueBase, int baseAlpha) {
        if (panel == null) {
            return;
        }
        if (!hasPanelSize(panel)) {
            refreshOpaqueGlassAfterLayout(panel, night, square, opaqueBase, baseAlpha);
            return;
        }
        Resources res = panel.getResources();
        int pageBg = resolvePanelBaseColor(res, night, opaqueBase, baseAlpha);
        int glass = GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0);
        int edge = GlassArea.edgeColor(res, GlassArea.MAIN, night ? 1 : 0);
        int sheen = GlassArea.sheenColor(res, night ? 1 : 0);
        float radius = square ? 0f : res.getDimension(R.dimen.card_radius);
        int edgeWidth = Math.round(res.getDimension(R.dimen.glass_edge_width));
        int padLeft = panel.getPaddingLeft();
        int padTop = panel.getPaddingTop();
        int padRight = panel.getPaddingRight();
        int padBottom = panel.getPaddingBottom();
        if (opaqueBase) {
            panel.setBackground(buildOpaqueGlassPanel(panel, res, pageBg, glass, edge, sheen,
                    radius, edgeWidth, night));
        } else {
            panel.setBackground(buildTranslucentGlassPanel(panel, res, pageBg, glass, edge, sheen,
                    radius, edgeWidth, night));
        }
        if (padLeft != 0 || padTop != 0 || padRight != 0 || padBottom != 0) {
            panel.setPadding(padLeft, padTop, padRight, padBottom);
        }
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        Log.i(TAG, "applyOpaqueGlassPanel: size=" + panel.getWidth() + "x" + panel.getHeight());
    }

    private static int resolvePanelBaseColor(Resources res, boolean night,
                                             boolean opaqueBase, int baseAlpha) {
        int normBg = res.getColor(night ? R.color.sg_page_bg_night : R.color.sg_page_bg_day);
        if (opaqueBase) {
            return normBg;
        }
        if (baseAlpha == 0xFF) {
            return android.graphics.Color.TRANSPARENT;
        }
        return (normBg & 0x00FFFFFF) | (baseAlpha << 24);
    }

    /**
     *
     * @param panel 面板
     * @return true 表示已有非零宽高
     */
    static boolean hasPanelSize(View panel) {
        return panel != null && panel.getWidth() > 0 && panel.getHeight() > 0;
    }

    /**
     * 等面板下一次布局，回来再铺一遍（只铺这一次）。
     *
     * <p><b>为什么必须有</b>：折射层的采样源是「面板压着的那块模糊壁纸」，
     * 而那块区域要靠面板自己的<b>屏幕矩形</b>算出来。
     * 面板在 {@code show()} 之前宽高为 0，此刻那块区域不存在。
     * 不补刷的话，这一屏就永远停在「没有折射层」那一档——
     *
     * 面板还没量出尺寸时 {@link #applyOpaqueGlassPanel} <b>直接不铺</b>，
     * 只挂上这一道监听；布局回来、宽高非零之后才真正铺一次。
     * 于是 logcat 里 {@code applyOpaqueGlassPanel: size=0x0} <b>一条都不会有</b>。
     *
     * <p><b>为什么不多等几帧</b>：浮层窗口第一次布局回来时，
     * 面板已经量出尺寸，但<b>壁纸的模糊位图</b>可能还没准备好
     * （实测 {@code panelBlurBase: blurBitmap=NULL -> NULL}）。
     * 那时铺上去仍然没有折射层——但**底与发丝边已经在**，
     * 不像改前那样连底都是 0×0 那一档。
     * 壁纸模糊位图到位后由 {@link PageGlassSurface#applyFloating}
     * 那条链自己再刷一次（同一套补刷机制）。
     *
     * @param panel 面板
     * @param night true 表示夜间档
     */
    /** 等面板量出尺寸后再铺底，带上「底是否不透明」与回落透明度，确保延时重铺不丢档位。 */
    private static void refreshOpaqueGlassAfterLayout(final View panel, final boolean night,
                                                      final boolean square,
                                                      final boolean opaqueBase,
                                                      final int baseAlpha) {
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (!hasPanelSize(panel)) {
                    return;
                }
                panel.removeOnLayoutChangeListener(this);
                applyPanelGlass(panel, night, square, opaqueBase, baseAlpha);
            }
        });
    }

    /**
     *
     *
     * 规范底 + 高光/厚度 + 顶高光，<b>没有折射层</b>。
     * 于是所有走 {@link #applyOpaqueGlassPanel(View, boolean)} 的屏
     * （设置直达 / 天气详情 / 工具箱面板 / 空调面板 / 快捷菜单 / 最近任务）
     * 「液态玻璃现在看着只是模糊 + 半玻璃」的来源之一：
     * 实测那一屏的运行期计数是 {@code layersCreated=0 layersRefused=0}，
     * <b>连一次都没试过建折射层</b>。
     *
     * <p><b>为什么现在能建了</b>：这一叠原本没有<b>模糊底</b>，
     * 而折射层要采样「共享的那张模糊壁纸」才有东西可弯。
     * 现在取块走 {@link #floatingBaseFor(View)} 那一套（同参照系换算，
     * 见 {@link PageGlassSurface#floatingBaseFor}）——
     * 弹层面板压着的那块壁纸区域因此有了采样源。
     *
     * <p><b>为什么规范底还在最下面</b>：规范底是<b>不透明</b>的，
     * 它保证字读得清；折射层画在它<b>上面</b>，
     * 于是「被弯折的那一层」正是压着规范底的那一层——
     * 边缘那圈仍然是弯折的，卡面中央仍然是规范底（可读性不丢）。
     *
     * @param panel   面板（折射层按它自己的屏幕矩形取采样源）
     * @param res      资源表
     * @param pageBg   规范底色（不透明）
     * @param glass    玻璃填充色
     * @param edge     发丝边色
     * @param sheen    顶高光色
     * @param radius   圆角半径（px）
     * @param edgeWidth 发丝边宽度（px）
     * @param night    true 表示夜间档
     * @return 可直接 {@code setBackground} 的那叠 drawable
     */
    static android.graphics.drawable.Drawable buildOpaqueGlassPanel(View panel, Resources res,
                                                                   int pageBg,
                                                                   int glass, int edge, int sheen,
                                                                   float radius, int edgeWidth,
                                                                   boolean night) {
        android.graphics.drawable.Drawable refraction = CardGlassBackdrop.refraction(
                radius, panelBlurBase(panel, res));
        if (refraction == null) {
            // 结构与改前完全一致，不留洞。
            return new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{
                            solid(pageBg, radius, edgeWidth, edge),
                            CardGlassBackdrop.specular(radius, edge, sheen, edgeWidth),
                            sheenLayer(sheen, radius)});
        }
        //
        // 折射层 {@link GlassRefractionDrawable} 画的是**整块**被弯折的壁纸，且
        // {@code mergeChannels} 把 alpha 一律填成 {@code 0xFF}——它是**不透明**的。
        // （{@code sg_page_bg_day} / {@code _night}）**整个盖掉了**：面板中央露出的其实是
        // 壁纸，不是规范底。这与本方法类注释当初写的设计正好相反——
        // 「卡面中央仍然是规范底（可读性不丢）」那句从来没成立过。
        // 后果横跨所有走这一叠的屏（设置直达 / 天气详情 / 工具箱面板 / 空调面板 /
        // 快捷菜单 / 最近任务）：字真正压着的是用户自选壁纸，明暗不可控。
        // 字 `rgb(248,250,252)` 压的就是壁纸那辆橙色车（`rgb(182,88,49)`），不是规范底。
        //
        // 修法：在折射层**之上**再铺一层不透明规范底，按这一屏自己的页边距内缩——
        // 规范底正好盖住「内容会画到的那一块」，字一律压在规范底上；页边距那一圈外沿
        // 仍透出弯折的壁纸，玻璃感（折射带 + 顶高光 + 发丝边）留在框上、不伸进内容区。
        // 这正是 §12B.1「浮层 / 面板：底层是不透明规范底……可读性由规范底保证，
        // 不靠壁纸明暗」一直要求、而实现没兑现的那一条，且对走这一叠的 6 屏同时成立。
        //
        // **为什么按 padding 内缩、而不是按折射带宽（{@link GlassRefraction#rimWidth}）内缩**：
        // 带宽 56px 比页边距（{@code page_inset} 11.6dp）宽得多，按带宽内缩会把段标题
        // 又压回最左那一圈壁纸上——带宽是「玻璃弯折的物理范围」，页边距才是
        // 「内容真正开始的位置」，读字要保的是后者。padding 为 0 的面板内缩 0，
        // 规范底铺满整块（折射带不露），是可读性优先的兜底，不留半截。
        int insetLeft = panel.getPaddingLeft();
        int insetTop = panel.getPaddingTop();
        int insetRight = panel.getPaddingRight();
        int insetBottom = panel.getPaddingBottom();
        float innerRadius = Math.max(0f, radius - Math.max(
                Math.max(insetLeft, insetRight), Math.max(insetTop, insetBottom)));
        android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{
                        solid(pageBg, radius, edgeWidth, edge),
                        refraction,
                        solid(pageBg, innerRadius, 0, 0),
                        CardGlassBackdrop.specular(radius, edge, sheen, edgeWidth),
                        sheenLayer(sheen, radius)});
        layers.setLayerInset(2, insetLeft, insetTop, insetRight, insetBottom);
        return layers;
    }

    /**
     * 半透玻璃层叠：底部垫共享模糊壁纸层，只透壁纸、不透底层桌面文字；
     * 无静态壁纸模糊底时回落压暗/不透明规范底兜住桌面。
     */
    static android.graphics.drawable.Drawable buildTranslucentGlassPanel(View panel, Resources res,
                                                                        int fallbackBg,
                                                                        int glass, int edge, int sheen,
                                                                        float radius, int edgeWidth,
                                                                        boolean night) {
        android.graphics.drawable.Drawable blurBase = panelBlurBase(panel, res);
        int adaptiveEdge = CardGlassBackdrop.adaptiveEdgeColor(res, night, GlassArea.MAIN, blurBase);
        int strokeW = Math.max(1, edgeWidth);
        android.graphics.drawable.Drawable edgeD = CardGlassBackdrop.directionalEdge(
                adaptiveEdge, radius, strokeW, GlassArea.MAIN);
        android.graphics.drawable.Drawable spec = CardGlassBackdrop.specular(
                radius, adaptiveEdge, sheen, strokeW);
        android.graphics.drawable.Drawable sheenD = sheenLayer(sheen, radius);
        if (blurBase == null) {
            int bg = fallbackBg != android.graphics.Color.TRANSPARENT ? fallbackBg
                    : res.getColor(night ? R.color.sg_page_bg_night : R.color.sg_page_bg_day);
            return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    solid(bg, radius, strokeW, android.graphics.Color.TRANSPARENT),
                    edgeD, spec, sheenD});
        }
        android.graphics.drawable.Drawable tint = solid(
                glass, radius, strokeW, android.graphics.Color.TRANSPARENT);
        android.graphics.drawable.Drawable refraction = CardGlassBackdrop.refraction(radius, blurBase);
        if (refraction == null) {
            return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    blurBase, tint, edgeD, spec, sheenD});
        }
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                blurBase, refraction, tint, edgeD, spec, sheenD});
    }

    /**
     *
     * <p><b>为什么按「视口 + 屏幕矩形」取</b>：与
     * {@link PageGlassSurface#floatingBaseFor(View)} 同一口径——
     * 模糊位图是按<b>壁纸画布</b> centerCrop 铺出来的，
     * 视口只能用壁纸视图当时的尺寸，区域用面板在屏幕上的矩形。
     *
     * <p><b>为什么取屏幕矩形而不是整块视口</b>：这一叠也服务那些
     * <b>只占屏幕一部分</b>的面板（浮层卡片、对话框）——
     * 它们压着的是自己那一块，不是整屏。取整屏会让折射层采样到
     * 一块与面板位置无关的壁纸，边缘那圈弯折出来的内容与面板底下的对不上。
     *
     * <p><b>为什么面板没量出尺寸就返回 null</b>：
     * 面板在 {@code show()} 之前宽高为 0，此刻取不到；
     * 取不到就返回 null，折射层那一支自动不画（与改前观感一致），
     * 布局回来之后<b>重铺一次</b>才补上。
     *
     * @param panel 面板（用它自己的屏幕矩形）
     * @param res   资源表（只用于取视口兜底值）
     * @return 模糊底；取不到时返回 null
     */
    static android.graphics.drawable.Drawable panelBlurBase(View panel, Resources res) {
        if (panel == null || panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            return null;
        }
        int[] viewport = BackdropLuminance.viewportOf(res);
        int[] origin = new int[2];
        panel.getLocationOnScreen(origin);
        // 扣除入场平移动画的瞬时位移，避免滑入过程中采样坐标落出屏外。
        int left = origin[0] - Math.round(panel.getTranslationX());
        int top = origin[1] - Math.round(panel.getTranslationY());
        android.graphics.drawable.Drawable base = WallpaperBlur.region(viewport[0], viewport[1],
                left, top, left + panel.getWidth(),
                top + panel.getHeight());
        // 「这一屏的折射层<b>建出来没有</b>」。
        // 改前这条信息只在<b>取证期的临时分支</b>里打过（没进仓库），
        // 于是「面板页有没有折射」只能靠猜。
        //
        // **为什么记「视口」与「模糊位图」两个数**：视口错（拿内容区高当壁纸画布高）
        // 模糊位图为 null 是「壁纸还没解码完 / 根本没有静态壁纸」——
        // 两者都可能导致「折射层建不出来」，必须分开记。
        Log.i(TAG, "panelBlurBase: panel " + panel.getWidth() + "x" + panel.getHeight()
                + " origin=" + origin[0] + "," + origin[1]
                + " viewport=" + viewport[0] + "x" + viewport[1]
                + " blurBitmap=" + (WallpaperBlur.current() == null
                ? "NULL" : (WallpaperBlur.current().getWidth() + "x"
                + WallpaperBlur.current().getHeight()))
                + " -> " + (base == null ? "NULL" : "ok"));
        return base;
    }

    /** 一层纯色圆角矩形（描边宽为 0 时不描边）。 */
    static android.graphics.drawable.Drawable solid(int color, float radius,
                                                    int strokeWidth, int strokeColor) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        shape.setColor(color);
        shape.setCornerRadius(radius);
        if (strokeWidth > 0) {
            shape.setStroke(strokeWidth, strokeColor);
        }
        return shape;
    }

    /** 顶高光：顶部一条极弱渐变（与卡片同一支 sheen 色）。 */
    static android.graphics.drawable.Drawable sheenLayer(int sheenColor, float radius) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{sheenColor, 0x00000000, 0x00000000});
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        shape.setCornerRadius(radius);
        return shape;
    }

    /** 取一套主题色：只读 {@code ThemeColors} 的常量，本类不定义任何色值。 */
    private static ThemeColors themeColors(boolean night) {
        return night ? ThemeColors.nightColors() : ThemeColors.dayColors();
    }

    /**
     * 面板底色用到当前页的日夜档时，只认 {@code daynight} 既有判定，不另立一套。
     *
     * @param nightMode {@code DayNightHelper} 的 0 日 / 1 夜 / -1 未判定
     * @return true 表示该用夜间档
     */
    public static boolean isNightMode(int nightMode) {
        return com.lykeke.launcher.daynight.DayNightHelper.isNightMode(nightMode);
    }

    // ---------------- 毛玻璃能力判定（只走能力门） ----------------

    /**
     * 本机能不能做毛玻璃：只问 {@code FEATURE_BLUR_SCRIPT} 这一条能力。
     * 判定只走 {@link ICapabilityGate}。
     *
     * <p>不许写死 {@code true}：下限 API 17 让它事实上恒可用，但将来若某台车机裁掉了
     * RenderScript，这里就成了谎报可用——开关点下去什么也不发生。
     */
    public static boolean blurAvailable() {
        return blurAvailable(CapabilityGate.getInstance());
    }

    /** 便于单测注入能力门。 */
    public static boolean blurAvailable(ICapabilityGate gate) {
        return gate != null && gate.can(ICapabilityGate.FEATURE_BLUR_SCRIPT);
    }

    /**
     * 判定并把结论注入 {@link PanelBlurPainter}，返回「该不该显示毛玻璃开关」。
     *
     * <p>判定与注入合成一处，是为了让「开关出现」与「开关真的有效果」共用同一个布尔；
     * 分两处算，迟早出现「开关在，但点了没反应」。
     *
     * @param anyView 取应用上下文用（RenderScript 需要真实 Context）；允许 null
     * @param gate    能力门；允许 null（视为不可用）
     */
    static boolean bindBlurAvailability(View anyView, ICapabilityGate gate) {
        final boolean available = blurAvailable(gate);
        if (anyView != null) {
            PanelBlurPainter.bindContext(anyView.getContext());
        }
        PanelBlurPainter.bindAvailability(new PanelBlurPainter.Availability() {
            @Override
            public boolean canBlur() {
                return available;
            }
        });
        return available;
    }

    /**
     * 毛玻璃当前开没开：读落盘键 {@code blur_enabled}（与 {@link DayNightSettingsPage} 同一个键）。
     *
     * {@code PanelBlurBackdrop} 的裁壁纸块早就写好了，默认关着就永远是用户看到的最平那一版。
     * 这是<b>改默认值</b>，不是删开关——日夜设置页的毛玻璃开关仍然可以关，关掉即回到半透明面板。
     *
     * <p>只有<b>读存储失败</b>才回落 false：此时不知道用户选过什么，宁可少一层效果，
     * 也不因为读不到配置去建位图。控制器不存在 / 读异常都算这一档。
     *
     * <p><b>为什么判定放这里</b>：五个全屏页都要问同一个问题，各读一次存储就是五份读法；
     * 收在一处，改键名时只改这一行。
     */
    public static boolean isBlurEnabled() {
        try {
            Context context = appContext();
            if (context == null) {
                return false;   // 没有上下文＝读不到存储，按最坏情况处理
            }
            return SettingsStores.get(context)
                    .getBoolean(DayNightSettingsPage.KEY_BLUR_ENABLED, DEFAULT_BLUR_ENABLED);
        } catch (RuntimeException e) {
            return false;       // 读不到就是没开，不抛到 UI 层
        }
    }

    /** 记一份应用上下文：静态方法读设置需要一个 Context，本类不持有 Activity。 */
    static void bindContext(Context context) {
        if (context != null && applicationContext == null) {
            applicationContext = context.getApplicationContext();
        }
    }

    private static Context appContext() {
        return applicationContext;
    }

    /**
     * 毛玻璃开关变化后重刷所有已登记的目标；由设置页在开关切换后调用一次。
     *
     * <p>已经 detached 的视图顺手从表里摘掉：下次进页面它自己会走一遍完整版面。
     *
     * <p><b>两类目标走两条路</b>：面板类重刷整段版面（背景 + alpha），玻璃类只重算背景——
     * 给卡片套上 page panel 的内边距与 alpha 会把桌面压成一片灰。
     *
     * <p><b>玻璃类的语义：开关开着 → 贴玻璃；关着或本机不能模糊 → 还回视图自己的底。</b>
     * 「还回去」靠 {@link GlassBaseLedger}：贴之前把 {@code view.getBackground()} 记进那本账，
     * 从未贴过的视图在关闭态是空操作，所以出厂默认（开关关）与「开关开过又关掉」两种情况都不留痕迹。
     */
    public static void refreshBlurPanels() {
        final boolean enabled = isBlurEnabled();
        final boolean blurAvailable = PanelBlurPainter.canBlur();
        GlassRefreshLedger.forEach(new GlassRefreshLedger.Visitor() {
            @Override
            public void visit(View tracked, boolean night, boolean glass) {
                if (glass) {
                    applyGlassBackground(tracked, night, enabled, blurAvailable);
                } else {
                    applyPanel(tracked, night, enabled);
                }
            }
        });
    }

    // ---------------- 内部 ----------------

    /** 取一层 {@link LinearLayout.LayoutParams}；不是线性布局则返回 null（不强改别人的父容器）。 */
    private static LinearLayout.LayoutParams linearParamsOf(View section) {
        ViewGroup.LayoutParams lp = section.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            return (LinearLayout.LayoutParams) lp;
        }
        return null;
    }

    /**
     *
     * <p>API 19 上 {@code LAYOUT_HIDE_NAVIGATION} 让容器拿到物理屏高（如 768px），
     * 而 {@code DisplayMetrics.heightPixels} 仍是扣除导航栏后的可用高（720px）；
     * 原生 1280×720 / 1024×600 上两者相等，返回 0，不多留白。
     *
     * @param containerHeightPx 容器测量高（px）
     * @param usableHeightPx    可用窗口高（{@code DisplayMetrics.heightPixels}，px）
     * @return 需追加在底部内边距上的像素数（≥0）
     */
    public static int usableBottomReservePx(int containerHeightPx, int usableHeightPx) {
        if (containerHeightPx <= 0 || usableHeightPx <= 0) {
            return 0;
        }
        return Math.max(0, containerHeightPx - usableHeightPx);
    }

    /**
     * 若底部额外留白有变化，先更新 {@code target} 的 {@code paddingBottom}（须在 {@code super.onMeasure} 前调）。
     *
     * @param target            承受底留白的视图
     * @param baseBottomPx      基础底留白（px）
     * @param heightMeasureSpec 父容器传入的高度测量规格
     */
    public static void applyUsableBottomPadding(View target, int baseBottomPx,
                                              int heightMeasureSpec) {
        if (target == null
                || View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.UNSPECIFIED) {
            return;
        }
        Resources res = target.getResources();
        int usable = res != null && res.getDisplayMetrics() != null
                ? res.getDisplayMetrics().heightPixels : 0;
        int desired = Math.max(0, baseBottomPx)
                + usableBottomReservePx(View.MeasureSpec.getSize(heightMeasureSpec), usable);
        if (target.getPaddingBottom() != desired) {
            target.setPadding(target.getPaddingLeft(), target.getPaddingTop(),
                    target.getPaddingRight(), desired);
        }
    }
}
