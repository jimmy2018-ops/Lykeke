package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.CardPressFeedback;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.GlassArea;

import java.util.List;

/**
 * 「应用容器卡片」（方向 B）纯黑白日夜双档样式与对比度自适应工具（UI 表现层）。
 *
 * <p>零新增色值：所有色彩均经 {@link SoftGlassScheme} 与 {@link GlassArea} 取用，
 * 焦点双线环与骨架/选中底严格遵循 {@code 界面规范.md} §6.1 / §7。
 */
final class AppContainerChrome {

    private AppContainerChrome() {
    }

    /**
     * 「应用容器卡片」与宿主（壁纸模式）之间的底层交接面。
     *
     * <p>宿主只需要做两件事：展开期间把重叠底层让位、收起后把焦点还回来；
     * 浮卡与横条自己不直接认识 {@code tilesRow} / {@code gridBand} 这些具体控件。
     */
    interface HostBridge {

        /** 展开态变化时让宿主暂隐 / 恢复重叠底层，并锁住 / 放开底层焦点。 */
        void onMaskOverlaps(boolean masked);

        /** 收起后把焦点还回闭合态横条。 */
        void onFocusRestoreRequested();
    }

    /** 闭合态横条横排的尺寸口径：格数少时平分一行，格数多时整行横向滚动。 */
    static final class CollapsedRowMetrics {
        final int minSlotWidthPx;
        final int gapPx;

        CollapsedRowMetrics(int minSlotWidthPx, int gapPx) {
            this.minSlotWidthPx = minSlotWidthPx;
            this.gapPx = Math.max(0, gapPx);
        }
    }

    /**
     * 把一轮横条格子的宽度算平：
     *
     * <p>装得下（等分宽 ≥ 最小格宽）就平分一行，一格不滚；装不下就退到最小格宽，整行横向滚。
     * 格子永远只有一行，所以无论多少款应用，图标与名称都不会被压扁或挤出横条。
     */
    static int collapsedSlotWidth(int availableWidthPx, int slotCount,
                                  CollapsedRowMetrics metrics) {
        int minW = Math.max(0, metrics.minSlotWidthPx);
        if (slotCount <= 0) {
            return 0;
        }
        if (availableWidthPx <= 0) {
            return minW;
        }
        int equalWidth = AppContainerPagerMath.collapsedSlotWidth(
                availableWidthPx, slotCount, metrics.gapPx);
        return equalWidth >= minW ? equalWidth : minW;
    }

    /** 一整排的宽度：用来决定要不要真的横向滚。 */
    static int collapsedRowWidth(int availableWidthPx, int slotCount,
                                 CollapsedRowMetrics metrics) {
        if (slotCount <= 0) {
            return 0;
        }
        int each = collapsedSlotWidth(availableWidthPx, slotCount, metrics);
        return each * slotCount + metrics.gapPx * Math.max(0, slotCount - 1);
    }

    /** 一排装不下时整行横向滚动，装得下时一律不动。 */
    static boolean collapsedRowScrolls(int availableWidthPx, int slotCount,
                                       CollapsedRowMetrics metrics) {
        return availableWidthPx > 0
                && collapsedRowWidth(availableWidthPx, slotCount, metrics) > availableWidthPx;
    }

    /** 把横向滚动偏移对准到某一格，让焦点格始终落在视口里。 */
    static void scrollRowToChild(View row, View child) {
        if (row == null || child == null) {
            return;
        }
        row.scrollTo(Math.max(0, child.getLeft() - row.getPaddingLeft()), 0);
    }

    /**
     * 构建立体可获焦状态底：聚焦/按下态绘 {@code 2dp} 墨环 + 外侧 {@code 2dp} 反向晕带；
     * 选中态叠 {@code sg_accent_soft_*}（12%），常规未选中态透明。
     */
    static Drawable interactiveCellBackground(Resources res, int flyMode,
                                              float radiusPx, boolean selected) {
        StateListDrawable states = new StateListDrawable();
        Drawable focused = focusedDrawable(res, flyMode, radiusPx, selected);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[0], selected
                ? softFillDrawable(res, flyMode, radiusPx)
                : transparentDrawable(radiusPx));
        return states;
    }


    /**
     * 空态一行：图标 + 提示语，整行可点重刷。
     *
     * <p>空态只占横条单行高度，{@code gravity=CENTER} 让图文垂直居中不被裁切；
     * 整行是自己的一块立体可获焦底板，方向键落上来不会漏给壁纸模式底层。
     *
     * @param inkSink 非单元文字的墨色通道，跟着玻璃面一起刷新
     */
    static LinearLayout buildEmptyRow(Context ctx, AppContainerGlyphs glyphs,
                                      List<AppContainerSlotCell.InkTarget> inkSink,
                                      int flyMode, int ink, int slotHeightPx) {
        Resources res = ctx.getResources();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setFocusable(true);
        row.setClickable(true);
        decorateAction(row, ctx, flyMode, false);

        int iconSize = res.getDimensionPixelSize(
                R.dimen.app_container_empty_icon_collapsed);
        AppContainerGlyphs.GlyphView icon = new AppContainerGlyphs.GlyphView(
                ctx, glyphs, AppContainerGlyphs.Kind.EMPTY_BOX_PLUS, ink);
        row.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

        TextView msg = statusMessage(ctx, R.string.app_container_empty_collapsed,
                res, slotHeightPx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = res.getDimensionPixelSize(R.dimen.card_spacing);
        row.addView(msg, lp);
        inkSink.add(new AppContainerSlotCell.InkTarget(msg));
        return row;
    }

    /**
     * 错误态一行：状态点 + 说明文字 + 「重试」钮。
     *
     * <p>重试钮是一枚可获焦底板——空 / 错误态的焦点只能在它和「收起」之间折返，
     * 不能逃到被浮卡盖住的底层。
     */
    static LinearLayout buildErrorRow(Context ctx, List<AppContainerSlotCell.InkTarget> inkSink,
                                      int flyMode, int slotHeightPx) {
        Resources res = ctx.getResources();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        int dotSize = res.getDimensionPixelSize(R.dimen.status_dot_size);
        View dot = new View(ctx);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(ContextCompat.getColor(ctx, R.color.sg_status_danger));
        dot.setBackground(dotBg);
        row.addView(dot, new LinearLayout.LayoutParams(dotSize, dotSize));

        TextView msg = statusMessage(ctx, R.string.app_container_error_msg,
                res, slotHeightPx);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        msgLp.leftMargin = res.getDimensionPixelSize(R.dimen.card_spacing);
        row.addView(msg, msgLp);
        inkSink.add(new AppContainerSlotCell.InkTarget(msg));

        TextView retry = new TextView(ctx);
        retry.setText(R.string.app_container_retry);
        retry.setTypeface(Typeface.DEFAULT_BOLD);
        retry.setGravity(Gravity.CENTER);
        retry.setFocusable(true);
        retry.setClickable(true);
        applyStatusText(retry, ctx, res);
        decorateAction(retry, ctx, flyMode, true);
        int hPad = res.getDimensionPixelSize(R.dimen.card_padding);
        retry.setPadding(hPad, 0, hPad, 0);
        row.addView(retry, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, slotHeightPx));
        inkSink.add(new AppContainerSlotCell.InkTarget(retry));
        return row;
    }


    /**
     * 头部块：「应用 + 计数」两行，整块可点展开。
     *
     * <p>字阶按 {@code 界面规范.md} §2 的档位取（标题 {@code text_card_body}、计数
     * {@code text_number_main}），两行都带玻璃阴影，压在任何壁纸分块上都能读。
     */
    static LinearLayout buildHeaderBox(Context ctx, Runnable onExpand) {
        Resources res = ctx.getResources();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setClickable(true);
        box.setFocusable(false);
        box.setOnClickListener(v -> {
            if (onExpand != null) {
                onExpand.run();
            }
        });

        box.addView(boldStatusText(ctx, R.string.app_container_title,
                res, R.dimen.text_card_body));
        box.addView(boldStatusText(ctx, R.string.app_container_count_unknown,
                res, R.dimen.text_number_main));
        return box;
    }

    /** 头部块里的一枚居中粗体文字（标题 / 计数共用同一套写法）。 */
    private static TextView boldStatusText(Context ctx, int textRes,
                                           Resources res, int sizeRes) {
        TextView view = new TextView(ctx);
        view.setText(textRes);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(sizeRes));
        view.setShadowLayer(res.getDimension(R.dimen.glass_text_shadow_radius),
                res.getDimension(R.dimen.glass_text_shadow_dx),
                res.getDimension(R.dimen.glass_text_shadow_dy),
                ContextCompat.getColor(ctx, R.color.wallpaper_text_shadow));
        return view;
    }


    /**
     * 右端「展开」开关格：展开图标 + 「展开」+ 展开数副标的竖排可获焦块。
     *
     * <p>副标题（{@code app_container_expand_all}）的字阶按 {@code 界面规范.md} §2 的下限
     * 取 {@code text_card_body}——上轮它被压到更小的档位，看上去像残缺的小字。
     */
    static LinearLayout buildExpandButton(Context ctx, AppContainerGlyphs glyphs,
                                           int ink, Runnable onExpand) {
        Resources res = ctx.getResources();
        LinearLayout btn = new LinearLayout(ctx);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setContentDescription(res.getString(R.string.app_container_expand));
        btn.setOnClickListener(v -> {
            if (onExpand != null) {
                onExpand.run();
            }
        });

        int glyphSize = res.getDimensionPixelSize(R.dimen.app_container_expand_glyph);
        btn.addView(new AppContainerGlyphs.GlyphView(
                        ctx, glyphs, AppContainerGlyphs.Kind.EXPAND_UP, ink),
                new LinearLayout.LayoutParams(glyphSize, glyphSize));

        TextView label = boldStatusText(ctx, R.string.app_container_expand,
                res, R.dimen.text_card_body);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = res.getDimensionPixelSize(R.dimen.app_container_label_gap);
        btn.addView(label, labelLp);

        TextView sub = new TextView(ctx);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setGravity(Gravity.CENTER);
        applyStatusText(sub, ctx, res);
        sub.setVisibility(View.GONE);
        btn.addView(sub);

        float radius = res.getDimension(R.dimen.app_container_cell_radius);
        FocusBreathMotion.bind(btn, radius);
        CardPressFeedback.attach(btn);
        return btn;
    }

    /** 状态区一行文字：单行截断 + 规范字阶 + 玻璃阴影。 */
    private static TextView statusMessage(Context ctx, int textRes,
                                          Resources res, int slotHeightPx) {
        TextView view = new TextView(ctx);
        view.setText(textRes);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        applyStatusText(view, ctx, res);
        return view;
    }

    /** 壁纸玻璃上的文字一律带阴影兜底（{@code 界面规范.md} §17）。 */
    static void applyStatusText(TextView view, Context ctx, Resources res) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        view.setShadowLayer(res.getDimension(R.dimen.glass_text_shadow_radius),
                res.getDimension(R.dimen.glass_text_shadow_dx),
                res.getDimension(R.dimen.glass_text_shadow_dy),
                ContextCompat.getColor(ctx, R.color.wallpaper_text_shadow));
    }

    /** 可获焦的一块状态底板：立体底 + 焦点晕 + 按压反馈。 */
    static void decorateAction(View view, Context ctx, int flyMode, boolean primary) {
        Resources res = ctx.getResources();
        float radius = res.getDimension(R.dimen.app_container_cell_radius);
        view.setBackground(interactiveCellBackground(res, flyMode, radius, primary));
        FocusBreathMotion.bind(view, radius);
        FocusBreathMotion.setFocusColor(view, SoftGlassCardLook.focusColor(res, flyMode));
        CardPressFeedback.attach(view);
    }

    /** 选中态在 {@link AppIconPlate} 外扩 2dp 的 1.5dp 纯黑白描边底。 */
    static Drawable selectedIconRing(Resources res, int flyMode, float iconRadiusPx) {
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.RECTANGLE);
        ring.setColor(Color.TRANSPARENT);
        ring.setCornerRadius(iconRadiusPx);
        int strokePx = Math.max(1, Math.round(1.5f * res.getDisplayMetrics().density));
        ring.setStroke(strokePx, SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT, flyMode));
        return ring;
    }

    /** 加载骨架占位块底（8dp 圆角 + 12% 黑白淡底）。 */
    static Drawable skeletonDrawable(Resources res, int flyMode) {
        return softFillDrawable(res, flyMode,
                res.getDimension(R.dimen.app_container_cell_radius));
    }

    /**
     * 自适应玻璃面上的主墨色：按壁纸分块中位亮度与 {@link GlassArea#MAIN} 玻璃层合成后挑选；
     * 采不到样本（{@code NaN}，如视频壁纸）时按纯黑底兜底浅字（{@code 界面规范.md} §1.5）。
     */
    static int adaptivePrimaryInk(View anchor, Resources res, int flyMode, int glassAlpha) {
        int darkInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_DAY);
        int lightInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_NIGHT);
        if (anchor == null) {
            return SoftGlassScheme.night(flyMode) ? lightInk : darkInk;
        }
        int layer = GlassArea.fillColor(res, GlassArea.MAIN, flyMode, glassAlpha);
        double surface = BackdropLuminance.medianStackedSurfaceOf(
                anchor, new int[]{layer}, null);
        if (Double.isNaN(surface)) {
            return lightInk;
        }
        return InkOnBackdrop.preferDarkInk(surface, darkInk, lightInk) ? darkInk : lightInk;
    }

    /**
     * 弱化/次要文字色：基于主墨色选取同极性次要档，并在对比度不足时保底纯黑/纯白。
     */
    static int adaptiveMutedInk(Resources res, int primaryInk) {
        int darkPrimary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_DAY);
        if (primaryInk == darkPrimary) {
            return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, DayNightHelper.MODE_DAY);
        }
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, DayNightHelper.MODE_NIGHT);
    }

    /** 当前页码胶囊底（实心纯黑白强调色）。 */
    static Drawable pageDotDrawable(Resources res, int flyMode, boolean active) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.RECTANGLE);
        float radius = res.getDimension(R.dimen.app_container_dot_size) / 2f;
        dot.setCornerRadius(radius);
        int role = active ? SoftGlassScheme.ROLE_ACCENT : SoftGlassScheme.ROLE_ACCENT_SOFT;
        dot.setColor(SoftGlassScheme.color(res, role, flyMode));
        return dot;
    }

    private static Drawable focusedDrawable(Resources res, int flyMode,
                                            float radiusPx, boolean selected) {
        int haloPx = Math.max(1, Math.round(res.getDimension(R.dimen.sg_focus_halo_width)));
        int ringPx = Math.max(1, Math.round(res.getDimension(R.dimen.glass_focus_width)));
        int haloColor = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_HALO, flyMode);
        int ringColor = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_RING, flyMode);

        GradientDrawable halo = new GradientDrawable();
        halo.setShape(GradientDrawable.RECTANGLE);
        halo.setColor(selected ? SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT_SOFT, flyMode)
                : Color.TRANSPARENT);
        halo.setCornerRadius(radiusPx);
        halo.setStroke(ringPx + haloPx, haloColor);

        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.RECTANGLE);
        ring.setColor(Color.TRANSPARENT);
        ring.setCornerRadius(radiusPx);
        ring.setStroke(ringPx, ringColor);

        LayerDrawable layer = new LayerDrawable(new Drawable[]{halo, ring});
        layer.setLayerInset(1, haloPx, haloPx, haloPx, haloPx);
        return layer;
    }

    private static Drawable softFillDrawable(Resources res, int flyMode, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radiusPx);
        d.setColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT_SOFT, flyMode));
        return d;
    }

    private static Drawable transparentDrawable(float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radiusPx);
        d.setColor(Color.TRANSPARENT);
        return d;
    }
}
