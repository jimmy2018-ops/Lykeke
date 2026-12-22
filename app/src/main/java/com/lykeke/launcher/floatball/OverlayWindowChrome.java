package com.lykeke.launcher.floatball;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.WidgetFit;

/**
 *
 * <hr>
 * 规格全部收在这一处——每一段的高度、每一档内边距、圆角档、焦点框宽度，
 * 以及三个自绘件（关闭图标 / 焦点框 / 空态标记）。
 *
 * <p><b>为什么不让 {@code OverlayWindowView} 自己写这些</b>：那个类已经背了
 * 拖动分流、按键分发、两档内容互斥、焦点分流四件事；再往里塞三段式的尺寸与
 * 自绘件会让它越过单文件 500 纯代码行的门槛（{@code 项目约定} §2）。
 *
 * <p><b>颜色一个都不新增</b>：全部取 {@link SoftGlassScheme} 的既有角色
 * （{@code ROLE_PAGE_BG} / {@code ROLE_TEXT_PRIMARY} / {@code ROLE_TEXT_MUTED} /
 * {@code ROLE_ACCENT} / {@code ROLE_ACCENT_SOFT} / {@code ROLE_CARD_EDGE} /
 * {@code ROLE_FOCUS_RING} / {@code ROLE_FOCUS_HALO}）。
 *
 * <p><b>圆角只走既有令牌</b>：{@code R.dimen.card_radius}（与磨砂玻璃卡 drawable 同源），
 * 不另立一档（{@code 界面规范} §4「第四种圆角值一律归并到最近一档」）。
 */
final class OverlayWindowChrome {

    /** 标题栏高度（dp）：放得下 16sp 应用名 + 一枚 40dp 关闭图标，且是 §5 的 48dp 热区下限。 */
    static final int TITLE_BAR_HEIGHT_DP = 48;

    /** 底部操作区高度（dp）：§5「按钮 48dp 高」。 */
    static final int ACTION_BAR_HEIGHT_DP = 48;

    /** 正文台面内边距（dp）：§3 的 M 档 16dp。 */
    static final int STAGE_PADDING_DP = 16;

    /** 窗壳内边距（dp）：§3 的 S 档 8dp。 */
    static final int SHELL_PADDING_DP = 8;

    /** 标题栏与台面、台面与操作区之间的间距（dp）：§3 的 S 档 8dp。 */
    static final int SECTION_GAP_DP = 8;

    /** 关闭图标控件边长（dp）：40dp（触控热区由 48dp 的标题栏保证）。 */
    static final int CLOSE_ICON_DP = 40;

    /** 关闭图标的笔画跨度（dp）：控件边长的一半。 */
    static final int CLOSE_GLYPH_DP = 20;

    /** 焦点框描边宽度（dp）：§6「焦点框 2dp 描边 + 12%/20% 同色内侧底」。 */
    static final int FOCUS_STROKE_DP = 2;

    /** 空态标记边长（dp）。 */
    static final int EMPTY_MARK_DP = 40;

    /** 空态标记与那句话之间的间距（dp）：§3 的 S 档 8dp。 */
    static final int EMPTY_TEXT_GAP_DP = 8;

    /** 空态台面的最小宽（dp）：小部件档的台面按内容收缩，没内容时不能缩成一个点。 */
    static final int EMPTY_STAGE_MIN_WIDTH_DP = 240;

    /** 空态台面的最小高（dp）。 */
    static final int EMPTY_STAGE_MIN_HEIGHT_DP = 160;

    private OverlayWindowChrome() {
    }

    // ---------------- 尺寸换算 ----------------

    /** dp → 像素。 */
    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 窗壳横向占掉的宽度（px）：左右窗壳内边距 + 左右台面内边距。
     *
     * <p>小部件档的窗宽按它算：<b>内容宽 + 这段</b> = 窗宽，
     * 于是小部件四周只剩台面内边距，不留大片死黑边。
     */
    static int chromeWidthPx(Context context) {
        return 2 * dp(context, SHELL_PADDING_DP) + 2 * dp(context, STAGE_PADDING_DP);
    }

    /**
     * 窗壳纵向占掉的高度（px）：上下窗壳内边距 + 标题栏 + 两段间距 + 底部操作区
     * + <b>上下台面内边距</b>。
     *
     * <p><b>为什么台面内边距也算进竖向</b>：窗高 = 内容高 + 窗壳高，
     * 而内容摆在台面<b>去掉内边距</b>之后的那块地方。少了台面内边距这一项，
     * 算出来的窗就比内容矮一截——小部件会溢出到台面的内边距里，
     * 上下各压出一道边（实测就是这个：内容 416px、窗只留了 384px 的位置）。
     */
    static int chromeHeightPx(Context context) {
        return 2 * dp(context, SHELL_PADDING_DP)
                + dp(context, TITLE_BAR_HEIGHT_DP)
                + 2 * dp(context, SECTION_GAP_DP)
                + dp(context, ACTION_BAR_HEIGHT_DP)
                + 2 * dp(context, STAGE_PADDING_DP);
    }

    /**
     * 给定窗尺寸，正文台面最多能有多少可用空间（px）。
     *
     * <p>小部件档用它当「不许再放大的上限」：小部件的自然尺寸超过它时，
     * 按<b>等比缩小</b>缩进来（绝不横向纵向各拉一次），窗也就不再需要更大。
     *
     * @param windowWidthPx  窗宽（px）
     * @param windowHeightPx 窗高（px）
     * @return {@code [台面宽, 台面高]}（px）
     */
    static int[] maxStagePx(Context context, int windowWidthPx, int windowHeightPx) {
        int width = windowWidthPx - chromeWidthPx(context);
        int height = windowHeightPx - chromeHeightPx(context);
        return new int[]{Math.max(0, width), Math.max(0, height)};
    }

    // ---------------- 小部件等比缩放（纯函数，可 JVM 单测） ----------------

    /**
     * 把「自然尺寸」等比缩进「可用空间」。
     *
     * {@code MATCH_PARENT × MATCH_PARENT} 硬撑到整块正文，2×2 的数字时钟被拉成
     * 344×380dp，四周一圈死黑。小部件是<b>别人画的 {@code RemoteViews}</b>，
     * 它的排版按 {@code AppWidgetProviderInfo#minWidth/minHeight} 设计；
     * 拉大只会把字和间距一起撑变形。因此这里只允许两件事：<b>按原尺寸放</b>，
     * 或者<b>等比缩小</b>到放得下为止——绝不横向纵向各拉一次。
     *
     * （{@code desktop/WidgetTileView}）原来<b>没有</b>这条规则（它直接
     * {@code MATCH_PARENT × MATCH_PARENT}），同一个系统能力两处行为不一致；
     * 现在两条链走<b>同一个出口</b>，将来只可能改一处。
     *
     * @param naturalW 自然宽（px）；非正表示「不知道尺寸」，原样返回
     * @param naturalH 自然高（px）
     * @param availW   可用宽（px）；非正表示「还没量出来」，不缩
     * @param availH   可用高（px）
     * @return 缩放后的 {@code [宽, 高]}（px）
     */
    static int[] fitInside(int naturalW, int naturalH, int availW, int availH) {
        return WidgetFit.fitInside(naturalW, naturalH, availW, availH);
    }

    // ---------------- 背景与文字 ----------------

    /**
     * 正文台面的底：页根底色 + 卡片圆角（不透明）。
     *
     * <p><b>为什么不透明</b>：活画面那档的控件是 {@code SurfaceView}，它在窗口上
     * 「打个洞」让合成端贴帧；状态层必须自带一块不透明底把洞盖住，
     * 否则降级文案底下会透出桌面的天气卡（实测就是一片糊）。
     * 取 {@code ROLE_PAGE_BG}（日间纯白 / 夜间纯黑，恒不透明）
     * 正好与玻璃卡同一套底色语言。
     *
     * @param mode 日夜档（未判定按日间）
     */
    static GradientDrawable stageSurface(Resources res, int mode) {
        GradientDrawable surface = new GradientDrawable();
        surface.setShape(GradientDrawable.RECTANGLE);
        surface.setColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_PAGE_BG, mode));
        surface.setCornerRadius(res.getDimension(R.dimen.card_radius));
        return surface;
    }

    /**
     * 底部操作按钮的背景：四态一次给全（默认 / 焦点 / 按下 / 不可用）。
     *
     * <p>焦点态按 §6 走「2dp 焦点框 + 反向内侧底」两层；按下态用强调底 + 强调边；
     * 不可用态去掉强调底、换成卡片边，文字另走弱文字档。
     *
     * @param mode 日夜档（未判定按日间）
     */
    static StateListDrawable actionBackground(Resources res, int mode) {
        int edge = GlassArea.edgeColor(res, GlassArea.MAIN, mode);
        int accent = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT, mode);
        int accentSoft = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT_SOFT, mode);
        int focusRing = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_RING, mode);
        int focusHalo = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_HALO, mode);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_enabled, android.R.attr.state_pressed},
                filled(res, accentSoft, accent, 1));
        states.addState(new int[]{android.R.attr.state_enabled, android.R.attr.state_focused},
                filled(res, focusHalo, focusRing, FOCUS_STROKE_DP));
        states.addState(new int[]{android.R.attr.state_enabled},
                filled(res, accentSoft, edge, 1));
        states.addState(new int[]{-android.R.attr.state_enabled},
                filled(res, Color.TRANSPARENT, edge, 1));
        return states;
    }

    /** 操作按钮的文字色：可用走主文字、不可用走弱文字（§2 的弱文字档）。 */
    static ColorStateList actionTextColors(Resources res, int mode) {
        int[][] states = new int[][]{
                {android.R.attr.state_enabled},
                {}
        };
        int[] colors = new int[]{
                SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode),
                SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode)
        };
        return new ColorStateList(states, colors);
    }

    /** 一块「底色 + 描边」的圆角矩形（{@code strokeDp} 是 dp，内部换算成 px）。 */
    private static GradientDrawable filled(Resources res, int fillColor, int strokeColor,
                                           int strokeDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(fillColor);
        shape.setCornerRadius(res.getDimension(R.dimen.card_radius));
        // setStroke 的单位是 px，不是 dp：直接把 dp 数传进来，2dp 描边在 2x 屏上只画 1dp。
        shape.setStroke(strokePx(strokeDp, res.getDisplayMetrics().density), strokeColor);
        return shape;
    }

    /**
     * 把 dp 换算成像素（描边宽度用；见 {@link #filled} 的注释）。
     *
     * <p>拆成吃 density 的纯函数，是为了能在 JVM 单测里按 2x / 3x 屏逐档验——
     *
     * @param dp      长度（dp）
     * @param density 屏幕密度（1.0 = mdpi）
     * @return 像素值，至少 1（0px 描边等于没画）
     */
    static int strokePx(int dp, float density) {
        return Math.max(1, Math.round(dp * density));
    }

    // ---------------- 自绘件 ----------------

    /**
     * 关闭图标（自绘）：两条对角线。
     *
     * 纯文字按钮，占掉标题栏近三分之一宽，字号还跟正文同档——
     * 标题栏因此显得又挤又灰。图标是 40dp 见方的一枚叉，笔画 2dp，
     * 位置固定在右上角，标题栏因此干净。
     *
     * <p><b>无障碍</b>：控件本身不可获焦（方向键的出口是底部按钮 + 返回键），
     * 但保留 {@code contentDescription}，读屏软件仍能报出「关闭」。
     */
    static final class CloseIcon extends View {

        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lineColor;

        CloseIcon(Context context) {
            super(context);
            setClickable(true);
            setFocusable(false);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(context, FOCUS_STROKE_DP));
            stroke.setStrokeCap(Paint.Cap.ROUND);
        }

        /** 字色（随方案切）：主文字档。 */
        void applyColors(Resources res, int mode) {
            lineColor = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float inset = dp(getContext(), CLOSE_GLYPH_DP) / 2f;
            float left = inset;
            float right = getWidth() - inset;
            float top = inset;
            float bottom = getHeight() - inset;
            stroke.setColor(lineColor);
            canvas.drawLine(left, top, right, bottom, stroke);
            canvas.drawLine(left, bottom, right, top, stroke);
        }
    }

    /**
     * 焦点框（自绘）：压在正文台面之上的一圈框。
     *
     * <p><b>为什么正文也要焦点框</b>：无触摸屏车机上方向键是唯一入口，
     * 焦点停在活画面上时用户必须看得出「现在在画面里」（§6：焦点框始终可见，
     * 对比度 ≥3:1 —— 焦点环压玻璃卡 5.53:1 / 7.29:1，两套方案都达标）。
     */
    static final class FocusRing extends View {

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        FocusRing(Context context) {
            super(context);
            fill.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(context, FOCUS_STROKE_DP));
            setClickable(false);
            setFocusable(false);
        }

        /** 框色与底色（随方案切）：焦点框 + 反向内侧底。 */
        void applyColors(Resources res, int mode) {
            fill.setColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_HALO, mode));
            stroke.setColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_RING, mode));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (getWidth() <= 0 || getHeight() <= 0) {
                return;
            }
            float radius = getResources().getDimension(R.dimen.card_radius);
            box.set(0, 0, getWidth(), getHeight());
            canvas.drawRoundRect(box, radius, radius, fill);
            canvas.drawRoundRect(box, radius, radius, stroke);
        }
    }

    /**
     * 空态标记（自绘）：一个圆圈里一个加号。
     *
     * 空态是「一句灰字 + 一个按钮」，看上去像出了错。用户说的「很难看」里，
     * 有很大一部分是<b>空态被画成了错误态</b>。一个加号圈明确地说：
     * 这里<b>还没有东西</b>，点下面那枚按钮就能放进来。
     *
     * <p><b>出厂是隐藏的</b>：有内容时它不许压在内容上。
     */
    static final class EmptyMark extends View {

        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int markColor;

        EmptyMark(Context context) {
            super(context);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(context, FOCUS_STROKE_DP));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            setClickable(false);
            setFocusable(false);
        }

        /** 记号颜色（随方案切）：强调色。 */
        void applyColors(Resources res, int mode) {
            markColor = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT, mode);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float radius = Math.min(getWidth(), getHeight()) / 2f;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            stroke.setColor(markColor);
            canvas.drawCircle(cx, cy, radius - stroke.getStrokeWidth(), stroke);
            float arm = radius * 0.45f;
            canvas.drawLine(cx - arm, cy, cx + arm, cy, stroke);
            canvas.drawLine(cx, cy - arm, cx, cy + arm, stroke);
        }
    }

    // ---------------- 装配小工具 ----------------

    /** 把一个子视图按「占满 + 居中」放进 {@link FrameLayout}。 */
    static void fillCentered(FrameLayout host, View child) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        params.gravity = Gravity.CENTER;
        host.addView(child, params);
    }
}
