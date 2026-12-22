package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 * 应用图标底衬（ui 层，纯 Canvas 自绘）：<b>浅色圆角板 + 板上的图标</b>。
 *
 * <p><b>为什么必须有这块板</b>：Dock 胶囊底是 {@code #CC131824}、抽屉面板是 {@code #F2131824}，
 * 都是深色。图标来自第三方应用（运行时 {@code PackageManager} 取），亮度不可控——
 * 本工程自己的图标（{@code mipmap/ic_launcher}）也是 {@code #15131E} 深底，
 * 直接贴在深底上整格糊成一块黑，用户认不出这是什么应用。板与图标内容无关，是唯一稳妥的做法
 * （{@code docs/新版式设计方向.md} §9.4 第 4 条）。
 *
 * <p><b>为什么图标要缩进板内</b>：板与图标同尺寸时，深色图标会把板盖满，等于没加板
 * （改前「工具箱槽位是一块比周围更暗的实心方块」就是这个根因）。图标按
 * {@link #CONTENT_INSET_RATIO} 内缩，浅色板才会在四周露出来，深浅图标都有同一圈边界。
 *
 * <p><b>一处实现，多处复用</b>：Dock 槽位（{@link DockAppSlotView}）、应用抽屉
 * （{@link AppDrawerView}）与底栏应用选择弹层（{@code desktop.DockAppPickerView}）都用本类，
 * 不许各画一遍——否则同屏两块图标的板色、圆角、留白迟早走形。
 *
 * <p><b>取不到图标</b>：{@link #setIcon} 传 null 时板上画一个通用应用轮廓
 * （窗口框 + 底线，不指向任何具体软件），仍有浅色板托底，深色界面上立得住。
 *
 * <p><b>不动共享 Drawable 的状态</b>：应用图标由 {@code PackageManager} 加载，可能被多处共用，
 * 本类只在绘制前设一次 bounds，不改它的 alpha / ColorFilter，免得一处的透明度串到另一处。
 *
 * <p><b>API 19 口径</b>：只用 {@code RectF} 重载的 {@code drawRoundRect} / {@code addRoundRect}；
 * Canvas 的 float 四参 {@code drawRoundRect} 是 API 21 才有的，在 CS11 车机上会直接
 * {@code NoSuchMethodError}。
 */
public final class AppIconPlate extends Drawable {

    /** 板的圆角占边长比例：介于格子 6dp 与卡片 16dp 之间，深浅图标都不突兀。 */
    private static final float CORNER_RATIO = 0.24f;

    /**
     * 图标内容相对板的内缩比例：四周各留 15%，40dp 板露 6dp 浅色边。
     *
     * 本工程图标是 {@code logo.png} 派生的，四周自带深底（不是透明），内缩只会多套一圈浅色边，
     * 看着像「图标没填满」。第三方应用图标仍是深浅不定，必须留着那圈板（见类注释），
     * 所以内缩只对**别人的图标**生效，用 {@link #ownIcon} 区分。
     */
    private static final float CONTENT_INSET_RATIO = 0.15f;

    /** 本应用包名：它的图标自带深底，不需要浅色板托底，也就不需要内缩。 */
    private static final String OWN_PACKAGE = "com.lykeke.launcher";

    /** 描边宽度占边长比例（40dp 板约 0.8dp）。 */
    private static final float STROKE_RATIO = 0.02f;

    /** 占位轮廓占板内可用区的比例。 */
    private static final float GLYPH_RATIO = 0.58f;

    /**
     *
     * <p>底座太薄就又变回「一条细线」，与改前的空心框一个毛病；
     * 0.12 是「明显是一块」与「别把窗口体挤没」之间的取值。
     */
    private static final float BASE_HEIGHT_RATIO = 0.12f;

    private final Paint platePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF plateBox = new RectF();
    private final RectF contentBox = new RectF();
    private final RectF glyphRect = new RectF();
    private final Rect iconBounds = new Rect();
    private final float strokeWidthPx;

    /** 板上的图标；null 表示画占位轮廓。 */
    private Drawable icon;

    /**
     * 板上的图标是不是本应用自己的。
     *
     * <p>本应用图标自带深底（{@code #15131E}），不需要浅色板托底；为 true 时板不画、
     */
    private boolean ownIcon;

    public AppIconPlate(Context context) {
        this(context, null);
    }

    /**
     * @param context 取配色与密度
     * @param icon    板上的图标；null 时画通用应用轮廓
     */
    public AppIconPlate(Context context, Drawable icon) {
        this.icon = icon;
        platePaint.setStyle(Paint.Style.FILL);
        platePaint.setColor(ContextCompat.getColor(context, R.color.app_icon_plate_fill));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(ContextCompat.getColor(context, R.color.app_icon_plate_stroke));
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeCap(Paint.Cap.ROUND);
        glyphPaint.setStrokeJoin(Paint.Join.ROUND);
        glyphPaint.setColor(ContextCompat.getColor(context, R.color.app_icon_placeholder_glyph));
        // 颜色与描边那一支同源（同一个令牌），不新增色值。
        glyphFillPaint.setStyle(Paint.Style.FILL);
        glyphFillPaint.setColor(ContextCompat.getColor(context, R.color.app_icon_placeholder_glyph));
        strokeWidthPx = context.getResources().getDisplayMetrics().density;
    }

    /**
     * 换板上的图标。
     *
     * @param icon 应用自己的图标；null 时画通用应用轮廓
     */
    public void setIcon(Drawable icon) {
        setIcon(icon, false);
    }

    /**
     * 换板上的图标，并说明它是不是本应用自己的。
     *
     * <p>本应用图标自带深底、铺满整格；别人的图标深浅不定，仍衬浅色板并内缩。
     *
     * @param icon    应用自己的图标；null 时画通用应用轮廓（仍衬板）
     * @param ownIcon true 表示这是本应用图标，不画板、不内缩
     */
    public void setIcon(Drawable icon, boolean ownIcon) {
        this.icon = icon;
        this.ownIcon = ownIcon && icon != null;
        invalidateSelf();
    }

    /** 板上的图标是否被当作「本应用图标」处理（供界面与单测核对，不参与绘制）。 */
    boolean isOwnIcon() {
        return ownIcon;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        float side = Math.min(bounds.width(), bounds.height());
        float radius = side * CORNER_RATIO;
        float inset = side * CONTENT_INSET_RATIO;
        contentBox.set(bounds.left + inset, bounds.top + inset,
                bounds.right - inset, bounds.bottom - inset);
        if (ownIcon) {
            // 本应用图标自带深底，不画板（否则就是用户反馈的那圈「四边白边」）。
            // 但仍按内容区绘制：所有图标都内缩同样的比例，同屏大小才一致——
            // 上一版直接铺满 bounds，Ly 比邻居图标大一圈，同屏看着像排版错位。
            iconBounds.set(Math.round(contentBox.left), Math.round(contentBox.top),
                    Math.round(contentBox.right), Math.round(contentBox.bottom));
            icon.setBounds(iconBounds);
            icon.draw(canvas);
            return;
        }
        plateBox.set(bounds);
        canvas.drawRoundRect(plateBox, radius, radius, platePaint);

        if (icon != null) {
            iconBounds.set(Math.round(contentBox.left), Math.round(contentBox.top),
                    Math.round(contentBox.right), Math.round(contentBox.bottom));
            icon.setBounds(iconBounds);
            icon.draw(canvas);
        } else {
            drawGlyph(canvas);
        }
        // 描边最后画：压在图标之上，图标贴边时板的外轮廓仍然清晰
        strokePaint.setStrokeWidth(strokeWidthPx);
        float half = strokeWidthPx / 2f;
        plateBox.set(bounds.left + half, bounds.top + half,
                bounds.right - half, bounds.bottom - half);
        canvas.drawRoundRect(plateBox, radius, radius, strokePaint);
    }

    /**
     *
     * 实拍（160dpi）里 Dock 上两格就是这个样子：一块浅色方板中间一个几乎看不见的
     * 小方框——读起来就是「<b>有底没图</b>」，正是派单 P0-2 点名的现象。
     *
     * <p><b>为什么「空心细框」不成立</b>：它只提供了一圈 1px 左右的<b>墨</b>，
     * 墨量太少、太靠中间，缩小看就是「板上有个小框」而不是「板上有个图标」。
     * 换成<b>实心</b>的两块（窗口体 + 底座）之后，整块墨的面积大了一个量级，
     * 一眼就看出「这是一个图标」。
     *
     * <p><b>为什么不用纯色方块</b>：纯方块读起来是「一块色板」，不是图标；
     * 「上宽下窄的两块」才读得出「一个应用窗口」。
     */
    private void drawGlyph(Canvas canvas) {
        float content = Math.min(contentBox.width(), contentBox.height()) * GLYPH_RATIO;
        float cx = contentBox.centerX();
        float cy = contentBox.centerY();
        float half = content / 2f;
        float radius = content * 0.18f;

        // 窗口体：实心圆角矩形
        glyphFillPaint.setStyle(Paint.Style.FILL);
        glyphRect.set(cx - half, cy - half, cx + half, cy + half * 0.72f);
        canvas.drawRoundRect(glyphRect, radius, radius, glyphFillPaint);

        // 底座：实心横条，宽约为窗口体的 110%，高约为窗口体的一半
        float baseHalf = half * 0.55f;
        float baseHeight = content * BASE_HEIGHT_RATIO;
        float baseTop = cy + half;
        glyphRect.set(cx - baseHalf, baseTop, cx + baseHalf, baseTop + baseHeight);
        canvas.drawRoundRect(glyphRect, baseHeight / 2f, baseHeight / 2f, glyphFillPaint);
    }

    @Override
    public void setAlpha(int alpha) {
        platePaint.setAlpha(alpha);
        strokePaint.setAlpha(alpha);
        glyphPaint.setAlpha(alpha);
        glyphFillPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        platePaint.setColorFilter(colorFilter);
        strokePaint.setColorFilter(colorFilter);
        glyphPaint.setColorFilter(colorFilter);
        glyphFillPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
