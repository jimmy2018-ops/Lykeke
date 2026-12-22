package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.daynight.InkOnBackdrop;

/**
 *
 * <p><b>本类是什么</b>：全工程「玻璃面上的文字」那条链的<b>唯一实现</b>——
 * 采样矩形怎么量、层序怎么合成、墨色怎么挑，三件事都在这里。
 * 调用方只负责把<b>候选色</b>与<b>层序</b>递进来。
 *
 * 只认<b>一层</b>玻璃——{@code ui/EmptyStateInk#surfaceOf} 把「壁纸亮度」
 * 合成<b>一层</b>底厚就当成面亮度。但曲库页上的一段字<b>压着好几层</b>：
 * <pre>
 *   壁纸 → 页面玻璃（MAIN） → 分类片自己那层玻璃（NAV） → 字
 *   壁纸 → 页面玻璃（MAIN） → 分类片自己那层强调墨色      → 字
 * </pre>
 * 只算一层，那层算出来的面比真实的面<b>暗</b>（日间档的白玻璃每加一层就把面抬亮一点），
 * 于是挑出来的墨色<b>偏亮</b>——实测日档空态卡那一行副行只有 4.25:1，
 * 差一点点够不着 4.5 的红线。
 *
 * <ol>
 *   <li><b>采样矩形按 gravity 对齐到字形</b>：原来从<b>视图左边缘</b>起算文字宽度，
 *       而分类片是 {@code Gravity.CENTER}——字在中间，采样却落在左边。
 *       实测专辑片：片 389..648，字实际在 502..535，采样落在 389..422，
 *       左边缘亮度 0.204、中央只有 0.072，差 2.84 倍。
 *       于是拿亮底挑出黑字，黑字压在暗底上（实测 2.61:1）。</li>
 *   <li><b>层序能表达「强调墨色」这一层</b>：分类片<b>选中</b>时那一层不是玻璃，
 *       是 {@code sg_accent_soft_*}（日间黑 12% / 夜间白 12%）。
 *       于是同一段字，选中片与未选中片<b>压着的面根本不是同一张</b>，
 *       墨色必须分别挑——原来选中片直接取「按档定色」，日档就是纯黑，
 *       压在 12% 黑墨底上只有 1.16:1。</li>
 * </ol>
 *
 * <p><b>层怎么表达</b>：一层就是一支 <b>ARGB</b>（自带 alpha）。
 * 玻璃层取 {@link GlassArea#fillOf}（玻璃值的唯一入口），
 * 强调墨色层取 {@link SoftGlassScheme#ROLE_ACCENT_SOFT}；
 * <b>合成公式只有一份</b>（{@link DayNightSurface#surfaceLuminanceOver}）。
 *
 * <p><b>挑色判据不新造</b>：一律问 {@link InkOnBackdrop}——
 * 「按实测面亮度在纯黑 / 纯白里挑对比度高的那个」；
 * 「本色够不着 4.5:1 就升级到主文字那一档」也仍然是既有那条规矩
 * （与 {@code desktop/CardBackdropHost#applySecondaryFallback}、
 * {@code ui/EmptyStateInk#secondaryOnGlass} 同一口径）。
 *
 * <p><b>零新增色值</b>：候选墨色一律由调用方从既有令牌取好递进来。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包 / {@code daynight} 包的类，
 * 不碰 {@code domain} / {@code data} / {@code net}。
 */
public final class GlassTextInk {

    /**
     * 次文字那支本色够不着门槛时的<b>可读性底线</b>（WCAG 2.x AA 正文 4.5:1）。
     *
     * <p>与 {@code desktop/CardBackdropHost#SECONDARY_MIN_RATIO}、
     * {@code ui/BackdropLuminance#SECONDARY_MIN_RATIO}、
     * {@code ui/EmptyStateInk#SECONDARY_MIN_RATIO} <b>同一个数</b>——
     * 「次文字够不着就升级」这条规矩在四处必须是同一个门槛，
     * 否则四处会各自漂移。
     */
    public static final double SECONDARY_MIN_RATIO = 4.5;

    private GlassTextInk() {
        // 纯静态工具：不允许实例化。
    }

    // ---------------- 采样矩形 ----------------

    /**
     * 一段文字在<b>视图内</b>真正占的那一段（横向）。
     *
     * 一行文字的视图可能横跨整行，而<b>字只有那么几个</b>；
     * 更要紧的是<b>字在视图里的哪一段</b>取决于 {@code gravity}——
     * 分类片是 {@code Gravity.CENTER}，字在<b>中间</b>。
     * 按视图左边缘起算，采到的就是「左边那一截压着什么」，
     * 不是「<b>这几个字</b>压着什么」——
     * 实测专辑片左边缘亮度 0.204、中央只有 0.072，差 2.84 倍，
     * 于是拿亮底挑出黑字，黑字压在暗底上（实测 2.61:1）。
     *
     * <p><b>为什么是纯函数</b>：它只吃「视图宽 / 内边距 / gravity / 实测字宽」，
     * 不碰 View —— 于是 JVM 单测能直接断言「居中的字落在中间」
     * （真机上没有办法造一个 {@code Gravity.CENTER} 的 TextView 来量）。
     *
     * @param viewWidth       视图宽（px）
     * @param paddingLeft     视图左内边距（px）
     * @param paddingRight    视图右内边距（px）
     * @param absoluteGravity 已经解析成<b>绝对</b>方向的 gravity
     *                         （{@code Gravity.LEFT} / {@code Gravity.CENTER_HORIZONTAL} /
     *                         {@code Gravity.RIGHT} 三者之一）
     * @param textWidth       实测字宽（{@code Paint#measureText}）
     * @return {@code {left, right}}（视图内坐标）；量不出时返回 null
     */
    public static int[] textSpan(int viewWidth, int paddingLeft, int paddingRight,
                                 int absoluteGravity, float textWidth) {
        if (viewWidth <= 0 || textWidth <= 0) {
            return null;
        }
        int measured = (int) Math.round(textWidth);
        int left;
        if ((absoluteGravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL) {
            // 居中：字宽之外的两边平分
            left = (viewWidth - measured) / 2;
        } else if ((absoluteGravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
            // 右对齐：贴住右内边距
            left = viewWidth - paddingRight - measured;
        } else {
            // 左对齐（START 已被解析成 LEFT）
            left = paddingLeft;
        }
        int right = left + measured;
        if (left < 0) {
            left = 0;
        }
        if (right > viewWidth) {
            right = viewWidth;
        }
        if (right <= left) {
            return null;
        }
        return new int[]{left, right};
    }

    /**
     * 一段文字在<b>视图内</b>真正占的那一段（纵向）。
     *
     * 把「这一行字上方 / 下方的壁纸」也算进采样。壁纸是照片——
     * 同一块控件里可以从暗窗跨到亮橙车身，整块平均出来的亮度与字实际压着的那条
     * 可以差一档。实测 API 28：空态说明行压着亮橙车身，整块平均却把面算成亮面，
     * 于是挑了黑字，黑字压在暗部读不清。
     *
     * <p>取法：内容区（去掉内边距）里，按纵向 gravity 把「字形那一带」
     * （ascent..descent）放到对应位置——居中 / 顶 / 底三种，与 TextView 自己的
     * 排版规则同一口径。量不出时返回 null，调用方退回整块。
     *
     * @param viewHeight 视图高（px）
     * @param paddingTop 上内边距（px）
     * @param paddingBottom 下内边距（px）
     * @param absoluteVerticalGravity 已解析的纵向 gravity
     *        （{@code Gravity.TOP} / {@code Gravity.CENTER_VERTICAL} / {@code Gravity.BOTTOM}）
     * @param ascent  {@code Paint.FontMetrics#ascent}（负值）
     * @param descent {@code Paint.FontMetrics#descent}（正值）
     * @return {@code {top, bottom}}（视图内坐标）；量不出时返回 null
     */
    public static int[] verticalSpan(int viewHeight, int paddingTop, int paddingBottom,
                                     int absoluteVerticalGravity, float ascent, float descent) {
        if (viewHeight <= 0) {
            return null;
        }
        float textHeight = descent - ascent;
        if (textHeight <= 0) {
            return null;
        }
        int contentTop = paddingTop;
        int contentBottom = viewHeight - paddingBottom;
        if (contentBottom <= contentTop) {
            return null;
        }
        float top;
        int vertical = absoluteVerticalGravity & Gravity.VERTICAL_GRAVITY_MASK;
        if (vertical == Gravity.CENTER_VERTICAL) {
            top = contentTop + (contentBottom - contentTop - textHeight) / 2f;
        } else if (vertical == Gravity.BOTTOM) {
            top = contentBottom - textHeight;
        } else {
            top = contentTop;
        }
        int bandTop = Math.round(top);
        int bandBottom = Math.round(top + textHeight);
        if (bandTop < 0) {
            bandTop = 0;
        }
        if (bandBottom > viewHeight) {
            bandBottom = viewHeight;
        }
        if (bandBottom <= bandTop) {
            return null;
        }
        return new int[]{bandTop, bandBottom};
    }

    /**
     * 一段文字<b>真正占的那一块</b>（整屏坐标）。
     *
     * <p><b>怎么量</b>：用 {@link TextView#getPaint()} 实测这段文字的宽度
     * （中英文混排、字形宽窄都不同，按字数估算会错），
     * 再按 {@link #textSpan} 把起点算到<b>字真正在的那一段</b>；
     * 纵向按 {@link #verticalSpan} 只取字形那一带，最后与视图的窗口坐标相加。
     *
     * {@link #verticalSpan} 的注释——整块会把上下的壁纸平均进来，
     * 在高对比照片上可以挑反墨色。量不出字形带时退回整块，旧行为不变。
     *
     * @param view 这一段文字；null 或量不出时返回 null
     * @return {@code {left, top, right, bottom}}（整屏坐标）；量不出时返回 null
     */
    public static int[] textRectOf(TextView view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return null;
        }
        CharSequence text = view.getText();
        if (text == null || text.length() == 0) {
            return null;
        }
        float width = view.getPaint().measureText(text.toString());
        if (width <= 0) {
            return null;
        }
        // START / END 要按布局方向解析成 LEFT / RIGHT（Gravity.getAbsoluteGravity since=17）。
        // `view.getGravity()` 让静态类型落到 View 上——View.getGravity() 是 API 24，
        // API 19 的 Dalvik 会 NoSuchMethodError，而音乐页在 19 上是真会走到这条路的
        int gravity = Gravity.getAbsoluteGravity(((TextView) view).getGravity(),
                view.getLayoutDirection());
        int[] span = textSpan(view.getWidth(), view.getPaddingLeft(), view.getPaddingRight(),
                gravity, width);
        if (span == null) {
            return null;
        }
        android.graphics.Paint.FontMetrics metrics = view.getPaint().getFontMetrics();
        int[] band = verticalSpan(view.getHeight(), view.getPaddingTop(), view.getPaddingBottom(),
                gravity, metrics.ascent, metrics.descent);
        int top = band == null ? 0 : band[0];
        int bottom = band == null ? view.getHeight() : band[1];
        int[] origin = new int[2];
        view.getLocationOnScreen(origin);
        return new int[]{origin[0] + span[0], origin[1] + top,
                origin[0] + span[1], origin[1] + bottom};
    }

    // ---------------- 层序 ----------------

    /**
     * 一叠<b>玻璃层</b>（自下而上）——每区一支 ARGB（自带 alpha）。
     *
     * <p>玻璃值只从 {@link GlassArea} 取（那是玻璃的唯一入口）；
     * 本方法不新增任何色值，也不自己写 alpha。
     *
     * @param res   资源表
     * @param night true 表示夜间档
     * @param areas 玻璃区（{@link GlassArea#MAIN} 等），<b>自下而上</b>
     * @return ARGB 数组；{@code areas} 为空时返回空数组
     */
    public static int[] glassLayers(Resources res, boolean night, int... areas) {
        if (areas == null || areas.length == 0) {
            return new int[0];
        }
        int mode = night ? 1 : 0;
        int[] layers = new int[areas.length];
        for (int i = 0; i < areas.length; i++) {
            layers[i] = GlassArea.fillOf(res, areas[i], mode);
        }
        return layers;
    }

    /**
     * 强调墨色那一层（<b>选中底</b>压着的那层）：日间黑 12% / 夜间白 12%。
     *
     * <p><b>为什么它不是玻璃</b>：玻璃是「白 / 黑按档定极性」，
     * 强调墨色是<b>反</b>过来的（白天压黑、夜间压白）——
     * 它表达的是「当前项」这个信号，不是「这块是玻璃」。
     * 分类片选中时整片换成它，于是<b>选中片与未选中片压着的面不是同一张</b>，
     * 墨色必须分别挑。
     *
     * @param res   资源表
     * @param night true 表示夜间档
     * @return ARGB（自带 alpha）
     */
    public static int inkLayer(Resources res, boolean night) {
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT_SOFT, night ? 1 : 0);
    }

    // ---------------- 面亮度 ----------------

    /**
     * <b>多层</b>合成之后、字真正压着的那张面的相对亮度。
     *
     * @param view   采样所在的视图；null 时返回 NaN
     * @param night  true 表示夜间档（只用于采不到时的兜底）
     * @param layers <b>自下而上</b>的层（每层一支 ARGB，自带 alpha）；
     *               null 或空数组时只按壁纸本身算
     * @param ink    这一段文字（采样范围按它算）；null 时按整块面采
     * @return 面相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    public static double surfaceOf(View view, boolean night, int[] layers, TextView ink) {
        if (view == null) {
            return Double.NaN;
        }
        int[] rect = ink == null ? null : textRectOf(ink);
        return BackdropLuminance.stackedSurfaceOf(view, layers, rect);
    }

    // ---------------- 挑墨色 ----------------

    /**
     * 这块面上该用哪一支<b>主文字</b>色：<b>按实测面亮度在纯黑 / 纯白里挑</b>。
     *
     * <p><b>纯函数</b>（不吃 View）：判据只有「面有多亮」这一件事，
     * 于是它能在 JVM 单测里被逐点断言——「任何面亮度上挑出来的那支都 ≥ 4.5:1」。
     *
     * @param surface 面相对亮度（0~1）
     * @param darkInk 浅底候选字色（调用方从令牌取）
     * @param lightInk 深底候选字色（调用方从令牌取）
     * @return 该用的那一支字色
     */
    public static int inkForSurface(double surface, int darkInk, int lightInk) {
        return InkOnBackdrop.inkFor(surface, darkInk, lightInk) == InkOnBackdrop.DARK
                ? darkInk : lightInk;
    }

    /**
     * 这块面上该用哪一支<b>次文字</b>色：<b>本色够不着底线就升级到主文字那一档</b>。
     *
     * <p><b>为什么是「升级」而不是「换色」</b>：次文字档本来就只有一支，
     * 换成「另一支灰」救不回来——能救的只有一条：<b>要么够黑、要么够白</b>。
     * 这与 {@code desktop/CardBackdropHost#applySecondaryFallback}
     * 与 {@code ui/EmptyStateInk#secondaryOnGlass} 同一口径。
     *
     * @param surface      面相对亮度（0~1）
     * @param mutedDark    次文字档的浅底候选（日间那一支）
     * @param mutedLight   次文字档的深底候选（夜间那一支）
     * @param primaryDark  主文字档的浅底候选（升级时用它）
     * @param primaryLight 主文字档的深底候选（升级时用它）
     * @return 该用的那一支次文字色
     */
    public static int mutedInkForSurface(double surface, int mutedDark, int mutedLight,
                                         int primaryDark, int primaryLight) {
        int chosen = inkForSurface(surface, mutedDark, mutedLight);
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(chosen), surface);
        if (ratio >= SECONDARY_MIN_RATIO) {
            return chosen;
        }
        return inkForSurface(surface, primaryDark, primaryLight);
    }

    /**
     * 这块玻璃面上该用哪一支<b>主文字</b>色：<b>按实测面亮度在纯黑 / 纯白里挑</b>。
     *
     * @param view    采样所在的视图；null 时按 {@code night} 兜底
     * @param night   true 表示夜间档
     * @param darkInk 浅底候选字色（调用方从令牌取）
     * @param lightInk 深底候选字色（调用方从令牌取）
     * @param layers  <b>自下而上</b>的层（每层一支 ARGB）
     * @param ink     这一段文字（采样范围按它算）；null 时按整块面采
     * @return 该用的那一支字色
     */
    public static int primaryOnGlass(View view, boolean night, int darkInk, int lightInk,
                                     int[] layers, TextView ink) {
        double surface = surfaceOf(view, night, layers, ink);
        if (Double.isNaN(surface)) {
            return night ? lightInk : darkInk;
        }
        return inkForSurface(surface, darkInk, lightInk);
    }

    /**
     * 这块玻璃面上该用哪一支<b>次文字</b>色：<b>本色够不着底线就升级到主文字那一档</b>。
     *
     * @param view         采样所在的视图；null 时按 {@code night} 兜底
     * @param night        true 表示夜间档
     * @param mutedDark    次文字档的浅底候选（日间那一支）
     * @param mutedLight   次文字档的深底候选（夜间那一支）
     * @param primaryDark  主文字档的浅底候选（升级时用它）
     * @param primaryLight 主文字档的深底候选（升级时用它）
     * @param layers       <b>自下而上</b>的层（每层一支 ARGB）
     * @param ink          这一段文字（采样范围按它算）；null 时按整块面采
     * @return 该用的那一支次文字色
     */
    public static int mutedInkOnGlass(View view, boolean night, int mutedDark, int mutedLight,
                                      int primaryDark, int primaryLight, int[] layers, TextView ink) {
        double surface = surfaceOf(view, night, layers, ink);
        if (Double.isNaN(surface)) {
            return night ? mutedLight : mutedDark;
        }
        return mutedInkForSurface(surface, mutedDark, mutedLight, primaryDark, primaryLight);
    }

    // ---------------- 候选色 ----------------

    /**
     * 从资源表取两支<b>主文字</b>候选色（日间纯黑 / 夜间纯白）。
     *
     * @param res 资源表
     * @return {@code {日间候选, 夜间候选}}
     */
    public static int[] primaryCandidates(Resources res) {
        return new int[]{
                res.getColor(com.lykeke.launcher.R.color.sg_text_primary_day),
                res.getColor(com.lykeke.launcher.R.color.sg_text_primary_night),
        };
    }

    /**
     * 从资源表取两支<b>次文字</b>候选色（日间 {@code #333333} / 夜间 {@code #D8D8D8}）。
     *
     * @param res 资源表
     * @return {@code {日间候选, 夜间候选}}
     */
    public static int[] secondaryCandidates(Resources res) {
        return new int[]{
                res.getColor(com.lykeke.launcher.R.color.sg_text_secondary_day),
                res.getColor(com.lykeke.launcher.R.color.sg_text_secondary_night),
        };
    }

    /**
     * 从资源表取两支<b>弱文字</b>候选色（日间 {@code #4A4A4A} / 夜间 {@code #CCCCCC}）。
     *
     * @param res 资源表
     * @return {@code {日间候选, 夜间候选}}
     */
    public static int[] mutedCandidates(Resources res) {
        return new int[]{
                res.getColor(com.lykeke.launcher.R.color.sg_text_muted_day),
                res.getColor(com.lykeke.launcher.R.color.sg_text_muted_night),
        };
    }
}
