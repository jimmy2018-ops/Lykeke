package com.lykeke.launcher.cluster;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.LyricGradientProgressDrawable;
import com.lykeke.launcher.music.LyricSettleAnimator;
import com.lykeke.launcher.music.LyricWipeTextView;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.ui.PageTextPalette;

/**
 * 仪表盘歌词条（UI 层视图）。
 *
 * <p>一行擦除式高亮歌词 + 一条细进度条，竖直排列、居中，**有词才有底**。只负责「长什么样」
 * 与「把一行歌词和 0~1 的进度画出来」，窗口怎么挂、歌词从哪来都由
 * {@link ClusterLyricOverlay} 决定。
 *
 * <p><b>两种形态</b>（差距表 #54）：
 * <ul>
 *   <li>{@link #SHAPE_BAR}（出厂档）：歌词 + <b>横向</b>渐变进度条；</li>
 *   <li>{@link #SHAPE_RING}：{@link LyricRingView}——<b>环形</b>渐变进度，歌词在环心。</li>
 * </ul>
 * 两态是同一个面板的两种画法，不是两个视图：{@link #setShape(int)} 只切显隐，
 * 歌词与进度始终由 {@link #render(String, float)} 一处写入，不会出现「条上是新歌词、
 * 环里还是上一句」。
 *
 * <p><b>不吃焦点也不吃触摸</b>：仪表盘上的方向键 / 旋钮必须继续归仪表盘自己，
 * 这里既不可聚焦也不响应触摸，由加窗参数一并保证（见 {@code FLAG_NOT_FOCUSABLE}）。
 *
 * <p><b>视觉</b>：歌词走 {@link LyricWipeTextView} 擦除高亮，切行瞬间由
 * {@link LyricSettleAnimator} 做回弹；进度条经 {@link LyricGradientProgressDrawable}
 * 自绘渐变底轨与填充条。三者均由批4 接入，低版本车机表现一致（API 19 兼容）。
 */
public final class ClusterLyricPanel extends FrameLayout {

    /** 形态：横向渐变进度条（出厂档）。 */
    public static final int SHAPE_BAR = 0;

    /** 形态：环形渐变进度（差距表 #54）。 */
    public static final int SHAPE_RING = 1;

    /** 进度条满格刻度；用整数刻度再除以比例，避免浮点抖动。 */
    private static final int PROGRESS_MAX = 1000;

    /** 歌词字号（sp）。 */
    private static final float LYRIC_TEXT_SP = 22f;

    /** 进度条高度（dp）。 */
    private static final int BAR_HEIGHT_DP = 3;

    /** 进度条与歌词的间距（dp）。 */
    private static final int BAR_TOP_MARGIN_DP = 8;

    /** 左右留白（dp）。 */
    private static final int PADDING_H_DP = 24;

    /** 上下留白（dp）。 */
    private static final int PADDING_V_DP = 12;

    /** 环形形态的尺寸（dp）：正圆，太扁会变成一块饼、太大会溢出仪表区。 */
    private static final int RING_SIZE_DP = 120;

    /** 条形态的容器（歌词 + 进度条）。 */
    private final LinearLayout barBox;

    /** 环形态的视图（歌词在环心）。 */
    private final LyricRingView ringView;

    private final LyricWipeTextView lyric;
    private final ProgressBar bar;

    /** 渐变进度条（批4 New Class）：用它自己的 setProgress(float) 驱动，而非 ProgressBar 的 level。 */
    private final LyricGradientProgressDrawable progressDrawable;

    /** 上一条歌词行，用于在切行瞬间触发回弹动画。 */
    private String renderedLyric = "";

    /** 上一条进度，环形形态的「静止零重绘」由它兜住。 */
    private float renderedFraction;

    /** 当前形态，取值见 {@link #SHAPE_BAR} / {@link #SHAPE_RING}。 */
    private int shape = SHAPE_BAR;

    /** 当档是否自带底：没有歌词时收起，别在仪表盘上留一条白板。 */
    private boolean backdropShown;

    /** 上一次按哪一档铺的底；档没变就不重铺。 */
    private Boolean renderedNight;

    /**
     * 副屏 Context（面板自己用的那份，与 {@code ClusterLyricOverlay} 建面板时同一份）。
     *
     * <p>重铺时要按<b>副屏</b>的密度与资源表取色、取样——不能用主屏那份，
     * 否则副屏上的圆角、发丝边、模糊底都会按主屏换算。
     */
    private final Context panelContext;

    /**
     *
     * <p>面板可能<b>一直挂着不摘</b>：{@code ClusterLyricOverlay} 只在桌面 {@code onPause}
     * 才撤窗，而开车途中用户改了时段、或到了切换点，面板不会重建。
     * 那时底停在上一档、字停在上一档，日间档会出现「白底白字」。
     * 所以重铺要有触发源，不能只指望构造期那一次。
     */
    private final IThemeApplier.Listener themeListener = new IThemeApplier.Listener() {
        @Override
        public void onThemeChanged(ThemeColors colors) {
            boolean night = PageNightMode.isNight();
            if (renderedNight != null && renderedNight == night) {
                return;                       // 档没变：不重铺，不闪
            }
            restyleGlass(night);
        }
    };

    public ClusterLyricPanel(Context context) {
        super(context);
        this.panelContext = context;
        setPadding(dp(context, PADDING_H_DP), dp(context, PADDING_V_DP),
                dp(context, PADDING_H_DP), dp(context, PADDING_V_DP));

        //
        // 底是**别人的画面**（导航地图 / 车模 / 纯色），明暗完全不可控；
        // 歌词字色又写死 `R.color.fg`（#F8FAFC 近白）——
        // 浅色地图上近白字直接消失。
        //
        // 身份是「浮层 / 面板」（界面规范.md §12B.1 第二行），不是独立成屏，
        // 因此走 `applyOpaqueGlassPanel`：**不透明规范底 + 玻璃三层**——
        // 可读性由规范底保证，玻璃感由那三层承担（模糊底 / 折射 / 发丝边 / 顶高光）。
        //
        // **为什么不用整页玻璃**：整页玻璃是近透明的（MAIN 区 ≤25.1%），
        // 挡不住仪表盘那张任意明暗的画面；面板这一档要的就是「不透明白 / 不透明黑」的底。
        //

        barBox = new LinearLayout(context);
        barBox.setOrientation(LinearLayout.VERTICAL);
        barBox.setGravity(Gravity.CENTER_HORIZONTAL);
        lyric = buildLyric(context);
        barBox.addView(lyric, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        bar = buildBar(context);
        progressDrawable = LyricGradientProgressDrawable.apply(bar, context,
                context.getResources().getColor(R.color.accent),
                context.getResources().getColor(R.color.accent_cyan),
                context.getResources().getColor(R.color.divider));
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, BAR_HEIGHT_DP));
        barParams.topMargin = dp(context, BAR_TOP_MARGIN_DP);
        barBox.addView(bar, barParams);
        addView(barBox, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));

        ringView = new LyricRingView(context);
        ringView.setVisibility(GONE);
        LayoutParams ringParams = new LayoutParams(dp(context, RING_SIZE_DP),
                dp(context, RING_SIZE_DP));
        ringParams.gravity = Gravity.CENTER_HORIZONTAL;
        addView(ringView, ringParams);

        // 歌词与环都建好了，这时才轮到上字色。
        applyLyricInk();
    }

    /**
     * 按当档把歌词的字色（含擦除两端）定下来。
     *
     * <p><b>字色为什么跟档</b>：底是当档的规范底
     * （日间 {@code sg_page_bg_day} 纯白 / 夜间 {@code sg_page_bg_night} 纯黑），
     * 字必须跟着换——否则日间档是**白字压白底**。
     * 这一档是「自带底的一段」，按界面规范.md §12B.3「带底的那一段不归自适应墨色管」，
     * 字色走 {@link PageTextPalette}（按档），不走按实测壁纸亮度挑墨色那条链。
     *
     * <p><b>为什么不用 {@code PageTextPalette.apply(this, night)} 遍历</b>：
     * 那一支拿 {@code getCurrentTextColor()} 去反查角色。歌词在构造期已经被设成当档色，
     * 下一档再遍历时会把「夜间主文字」反查成日间主文字——档一翻，字色反而退回假档。
     * 这里直接按角色取色，不看当前值，所以可以反复调。
     */
    private void applyLyricInk() {
        boolean night = PageNightMode.isNight();
        int primary = PageTextPalette.roleInk(panelContext, PageTextPalette.ROLE_PRIMARY, night);
        int muted = PageTextPalette.roleInk(panelContext, PageTextPalette.ROLE_MUTED, night);
        lyric.setTextColor(primary);
        // 擦除渐变的两端：已唱 = 主文字、未唱 = 弱文字。两支都取当档，
        // 夜间弱文字 #B4C0CE 压黑底 9.3:1，日间弱文字压白底 8.1:1。
        lyric.setWipeColors(primary, muted);
        // 环心的字是 Canvas 自绘的，遍历够不着它——同样按角色直接给。
        ringView.setTextColor(primary);
    }

    /**
     * 挂上跟档重铺的接线，并立刻按当前档铺一次。
     *
     * <p>面板可能<b>一直挂着不摘</b>（{@code ClusterLyricOverlay} 只在桌面 {@code onPause}
     * 撤窗）。档中途变了而面板不重建时，若没有这个入口，底与字就都停在上一档。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(themeListener);
        }
        restyleGlass(PageNightMode.isNight());
    }

    /** 摘掉跟档回调；不摘的话回调会一直指向已经撤掉的副屏窗口。 */
    @Override
    protected void onDetachedFromWindow() {
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(themeListener);
        }
        super.onDetachedFromWindow();
    }

    /**
     * 按档重铺底与字色（只在档真的变了时由 {@link #themeListener} 调）。
     *
     * @param night true 表示夜间档
     */
    private void restyleGlass(boolean night) {
        renderedNight = night;
        applyLyricInk();
        showBackdrop(backdropShown);
    }

    /**
     * 有歌词就铺「规范底 + 玻璃三层」，没有歌词就<b>一点底都不留</b>。
     *
     * <p><b>为什么底要跟歌词走</b>：底是**不透明**的（{@code sg_page_bg_day} 纯白 /
     * {@code _night} 纯黑），铺上去就是一块实心板。面板一直挂在仪表盘上，
     * 而 {@code ClusterLyricSource} 在「没在放歌 / 这首没有歌词 / 桌面刚起来还没收到播放通知」
     * 三种情况下上报的都是<b>空串</b>——那时面板里一个字都没有。
     * 若底常驻，仪表盘上就永远横着一条什么都不显示的实心板，
     * 压着导航地图与车模，而它没有任何内容可读。底是给字垫的，没字就不垫。
     *
     * <p><b>为什么连 {@code tag_owns_background} 也一起摘</b>：那个标记的语义是
     * 「这一块自己管底」。没铺底却挂着它，外层弹层会以为这里已有底、不再叠第二层，
     * 于是要么露出一层没底的洞，要么两层都不铺。标记与底同生同灭。
     *
     * @param withBackdrop true 表示铺底
     */
    private void showBackdrop(boolean withBackdrop) {
        backdropShown = withBackdrop;
        if (!withBackdrop) {
            setBackground(null);
            setTag(R.id.tag_owns_background, null);
            return;
        }
        // 铺底前先把「当档」记下来：applyOpaqueGlassPanel 在面板还没量出尺寸时
        // 只挂一次「布局回来再铺」的监听，那次回来时取的就是这里记下的档。
        renderedNight = PageNightMode.isNight();
        PagePanelStyle.applyOpaqueGlassPanel(this, renderedNight);
        // 打上「这一块自己管底」的标记（与 `SettingsDirectPage` 同一口径）：
        // 弹层铺玻璃前要问一句「页面自己有没有管底」，管了就不叠第二层。
        setTag(R.id.tag_owns_background, Boolean.TRUE);
    }

    /**
     * 切形态：条 ↔ 环。
     *
     * <p><b>只切显隐，不重建视图</b>：重建会丢掉「上一句是什么」，于是每次切形态都触发
     * 一次假的回弹动画。两态共用同一份 {@link #renderedLyric}，切过去不会跳行。
     *
     * @param newShape 形态号，非法值按 {@link #SHAPE_BAR} 处理
     */
    public void setShape(int newShape) {
        int safe = newShape == SHAPE_RING ? SHAPE_RING : SHAPE_BAR;
        if (safe == shape) {
            return;
        }
        shape = safe;
        barBox.setVisibility(safe == SHAPE_BAR ? VISIBLE : GONE);
        ringView.setVisibility(safe == SHAPE_RING ? VISIBLE : GONE);
        // 刚切过来那一帧要把当前进度补上，否则环停在 0 直到下一次播放回调
        ringView.setLine(renderedLyric, renderedFraction);
    }

    /** 当前形态，取值见 {@link #SHAPE_BAR} / {@link #SHAPE_RING}。 */
    public int shape() {
        return shape;
    }

    /**
     * 在两种形态间切换并返回切换后的形态（按键入口用）。
     *
     * @return 切换后的形态号
     */
    public int toggleShape() {
        setShape(shape == SHAPE_BAR ? SHAPE_RING : SHAPE_BAR);
        return shape;
    }

    /** 环视图（宿主需要单独驱动时用；不要绕过 {@link #render} 写进度）。 */
    LyricRingView ring() {
        return ringView;
    }

    /**
     * 画一行歌词与它的播放进度。
     *
     * <p>切到新一行（文本与上一次不同且非空）时顺带用 {@link LyricSettleAnimator}
     * 做一次回弹；同一行重报进度只推进擦除与进度条，不重复弹。
     *
     * <p><b>底跟着歌词走</b>：有词才铺玻璃底，空串把底整个摘掉——
     * 理由见 {@link #showBackdrop}。这里只做「有词 / 没词」这一件事，
     * 底具体长什么样仍归 {@link PagePanelStyle}，本类不自己造色值。
     *
     * @param line     歌词文本；null 或空串表示没有歌词，清空显示并收底
     * @param fraction 本行进度 0~1，越界与 NaN 由 {@link LyricWipeTextView} 与这里钳制
     */
    public void render(String line, float fraction) {
        float safe = clamp01(fraction);
        String text = line == null ? "" : line;
        boolean changedLine = !text.equals(renderedLyric);
        renderedLyric = text;
        renderedFraction = safe;
        // 只在「有词 / 没词」翻面的那一刻动底：每句都重铺会把玻璃层反复重建
        boolean wantsBackdrop = !text.isEmpty();
        if (wantsBackdrop != backdropShown) {
            showBackdrop(wantsBackdrop);
        }
        renderBar(text, safe, changedLine);
        ringView.setLine(text, safe);
    }

    /** 条形态那一半：擦除高亮 + 回弹 + 渐变进度条。 */
    private void renderBar(String text, float fraction, boolean changedLine) {
        lyric.setText(text);
        lyric.setProgress(fraction);
        progressDrawable.setProgress(fraction);
        // 只有真正切到新一行才回弹（360ms），同一行重报进度不重复弹
        if (changedLine && !text.isEmpty()) {
            LyricSettleAnimator.play(lyric);
        }
    }

    private static ProgressBar buildBar(Context context) {
        ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(false);
        bar.setMax(PROGRESS_MAX);
        return bar;
    }

    private static LyricWipeTextView buildLyric(Context context) {
        LyricWipeTextView view = new LyricWipeTextView(context);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, LYRIC_TEXT_SP);
        // 字色不在这里定：它要跟档翻，统一由 `applyLyricInk` 按角色取。
        // 这里只留字号与排版，一处只管一件事。
        return view;
    }

    private static int dp(Context context, int value) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }
}
