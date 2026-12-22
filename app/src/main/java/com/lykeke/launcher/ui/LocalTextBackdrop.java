package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 *
 * MAIN 区半透玻璃（≤25.1%）时，跨过暗夜天空（L≈0.07）与橙车高光（L≈0.55）的同一行文字
 * 在数学上不存在单一纯色墨色能全段 ≥4.5:1。本类让<b>面板本体继续保持半透玻璃</b>
 * （{@link CardGlassBackdrop#plate}），只在直接压在玻璃上的文字与可聚焦行背后铺一层紧凑的
 * 局部暗底（复用既有 {@code R.color.overlay_scrim} + {@link GlassArea#MAIN} 夜档发丝边 +
 * {@code R.color.sg_text_primary_night}/{@code sg_text_muted_night}），零新增色值，
 * 保证逐行对比度稳定 ≥4.5:1。
 *
 * <p><b>分层</b>：只 import {@code android.*}、{@code androidx.core.content} 与本包，
 * 不碰 {@code domain} / {@code data} / {@code net}。
 */
public final class LocalTextBackdrop {

    private static final int OPAQUE_ALPHA_THRESHOLD = 128;

    private LocalTextBackdrop() {
    }

    /**
     * 按日夜档配置面板：夜间还回规范底+玻璃三层并还原局部暗底；日档保持半透玻璃并铺局部文字暗底。
     *
     * @param panel 面板容器；为 null 时忽略
     * @param night true 表示夜间档
     */
    public static void apply(View panel, boolean night) {
        applyGlassAndCarve(panel, night, false);
    }

    /** 满屏浮层入口（方角 + 共享模糊壁纸底 + 逐行局部暗底，四角不露桌面）。 */
    public static void applyFullScreen(View panel, boolean night) {
        applyGlassAndCarve(panel, night, true);
    }

    public static void applyBlurGlass(View panel, boolean night, boolean square) {
        BlurGlassPanel.apply(panel, night, square);
    }

    /** 同上，附带布局后额外字色回调。 */
    public static void applyBlurGlass(View panel, boolean night, boolean square, Runnable afterInk) {
        BlurGlassPanel.apply(panel, night, square, afterInk);
    }

    public static void applyFrostedGlass(View panel, boolean night, boolean square, Runnable afterInk) {
        BlurGlassPanel.applyFrosted(panel, night, square, afterInk);
    }

    /** 指定区域液态玻璃背衬（如桌面小组件选层走 NAV 区提升壁纸交叉区对比度）。 */
    public static void applyBlurGlass(
            View panel, boolean night, int area, boolean square, Runnable afterInk) {
        BlurGlassPanel.applyLiquidArea(panel, night, area, square, afterInk);
    }

    /**
     * <b>面板本体走「规范底 + 玻璃三层」的 {@code applyOpaqueGlassPanel}（玻璃能透、有发丝边），
     * 局部暗底只落到「文字那一小块」</b>。
     *
     * <p><b>为什么不再走 {@link #applyDay}</b>：那一支的 {@code DayAdaptiveGlass.applyDaySurface}
     * 会把面板换成<b>半透日间玻璃</b>，透出底下壁纸——同一行文字跨过暗夜天空（L≈0.07）与
     * QuickMenu 实测：日档最差行 3.74 → 11.22:1，面板 320×346px、折射带仍透壁纸。
     *
     * <p><b>逐行怎么筛</b>：可聚焦的 {@code TextView} 行（方向键落点）→
     * {@link #applyFocusableRow}（整行局部暗底 + 2dp 焦点框）；其余不自带不透明底的文字 →
     * {@link #applyTextPill}（紧贴字形的暗底胶囊）。{@code Button} 一律跳过——按钮的
     * 开关态底（{@code btn_primary} / {@code input_*}）自带语义，铺板会盖掉「开 / 关」两态。
     *
     * @param panel 面板容器；为 null 时忽略
     * @param night true 表示夜间档（夜间规范底纯黑，浅字数学上恒 ≥4.5:1，只还原不铺）
     */
    public static void applyGlassAndCarve(View panel, boolean night) {
        applyGlassAndCarve(panel, night, false);
    }

    /** 同上，可指定方角（满屏浮层四角不露底层桌面）。 */
    public static void applyGlassAndCarve(View panel, boolean night, boolean square) {
        if (panel == null) {
            return;
        }
        //
        // 没有文字，字直接压在玻璃上就够清楚（与桌面卡片同一条路）。
        // 再给每行垫黑胶囊只会把玻璃切成一条条黑块，读作「廉价塑料」。
        // 方角档（满屏浮层）跳过 carve；圆角档（弹窗，底是实时内容）仍保留托底。
        boolean carve = !square;
        if (night) {
            restoreTree(panel);
            PagePanelStyle.applyDimmedGlassPanel(panel, true, square);
            if (carve) {
                carveTree(panel);
            }
            return;
        }
        if (panel.getContext() == null) {
            return;
        }
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        PagePanelStyle.applyDimmedGlassPanel(panel, false, square);
        if (carve) {
            carveTree(panel);
        }
    }

    /**
     * 只铺「文字那一小块」局部暗底的遍历（日档，{@link #applyGlassAndCarve} 的步进）：
     * 自带不透明底的子树（磁贴 / 滑块 / 图标底衬）不进——它们已有自己的对比度。
     */
    private static void carveTree(View view) {
        if (view instanceof EditText || view instanceof Spinner || view instanceof Button) {
            return;
        }
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            if (tv.isFocusable()) {
                applyFocusableRow(tv);
            } else if (!hasOpaqueOwnSurface(tv)) {
                applyTextPill(tv);
            }
            return;
        }
        if (view instanceof ViewGroup) {
            if (hasOpaqueOwnSurface(view)) {
                return;
            }
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                carveTree(group.getChildAt(i));
            }
        }
    }

    /**
     * 日档下对目标面板铺半透液态玻璃，并为其上的文字与行控件铺局部暗底。
     *
     * @param panel 面板容器；为 null 时忽略
     */
    public static void applyDay(final View panel) {
        if (panel == null || panel.getContext() == null) {
            return;
        }
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        applyTree(panel, panel);
        if (panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            waitForLayoutAndApply(panel);
            return;
        }
        DayAdaptiveGlass.applyDaySurface(panel);
    }

    /**
     * 仅对子树刷新局部文字暗底（不重铺面板背景），供动态列表/文本更新后补刷。
     *
     * @param root 局部或整屏根视图；为 null 时忽略
     */
    public static void applyToTree(View root) {
        if (root == null || root.getContext() == null) {
            return;
        }
        applyTree(root, root);
    }

    /**
     * 还原视图树上由本类铺过的局部暗底、内边距与原字色（切回夜档时调用）。
     *
     * @param root 根视图；为 null 时忽略
     */
    public static void restoreTree(View root) {
        if (root == null) {
            return;
        }
        restoreSingle(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                restoreTree(group.getChildAt(i));
            }
        }
    }

    /**
     * 为复合型按键容器（如「返回桌面」按钮容器）铺可聚焦局部暗底，并把内部文字/图标刷成浅色。
     *
     * @param buttonContainer 按钮容器；为 null 时忽略
     */
    public static void applyButtonContainer(View buttonContainer) {
        if (buttonContainer == null || buttonContainer.getContext() == null) {
            return;
        }
        saveSnapshot(buttonContainer);
        buttonContainer.setBackground(buildFocusablePlate(buttonContainer.getResources()));
        tintContainerChildren(buttonContainer);
    }

    /**
     * 为单个文本视图铺紧贴字形的局部暗底，并切换到暗底高对比字色。
     *
     * @param tv 文本视图；为 null 时忽略
     */
    public static void applyTextPill(TextView tv) {
        if (tv == null || tv.getContext() == null) {
            return;
        }
        saveSnapshot(tv);
        ensurePillPadding(tv);
        if (!(tv.getBackground() instanceof TextPillDrawable)) {
            tv.setBackground(new TextPillDrawable(tv));
        }
        tv.setTextColor(resolveLightInk(tv));
        tv.invalidate();
    }

    /**
     * 为可聚焦列表行铺整行局部暗底（含 2dp 焦点框），并把字色切到浅色。
     *
     * @param row 可聚焦行；为 null 时忽略
     */
    public static void applyFocusableRow(View row) {
        if (row == null || row.getContext() == null) {
            return;
        }
        saveSnapshot(row);
        row.setBackground(buildFocusablePlate(row.getResources()));
        if (row instanceof TextView) {
            TextView tv = (TextView) row;
            tv.setTextColor(resolveLightInk(tv));
        }
    }

    /** 自绘 Canvas 控件共用的局部暗底色（{@code overlay_scrim}）。 */
    public static int backdropColor(Context context) {
        return context == null ? 0 : ContextCompat.getColor(context, R.color.overlay_scrim);
    }

    /** 自绘 Canvas 控件共用的局部暗底 1dp 发丝边色（MAIN 夜档边）。 */
    public static int backdropEdgeColor(Resources res) {
        return res == null ? 0 : GlassArea.edgeColor(res, GlassArea.MAIN, 1);
    }

    /** 自绘 Canvas 控件共用的暗底主文字色（纯白）。 */
    public static int primaryInk(Context context) {
        return context == null ? 0
                : ContextCompat.getColor(context, R.color.sg_text_primary_night);
    }

    /** 自绘 Canvas 控件共用的暗底弱文字色（#CCCCCC，对暗底 ≥7.9:1）。 */
    public static int mutedInk(Context context) {
        return context == null ? 0
                : ContextCompat.getColor(context, R.color.sg_text_muted_night);
    }

    /**
     * 在 Canvas 上绘制一块局部暗底圆角胶囊（80% 暗底 + 1dp 发丝边），API 1+ 安全。
     */
    public static void drawCanvasPill(Canvas canvas, RectF rect, float radiusPx,
                                      float strokePx, Paint fillPaint, Paint strokePaint) {
        if (canvas == null || rect == null || rect.width() <= 0f || rect.height() <= 0f) {
            return;
        }
        if (fillPaint != null) {
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint);
        }
        if (strokePaint != null && strokePx > 0f) {
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(strokePx);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint);
        }
    }

    /**
     * 面板底由页面自己铺（如工具箱满屏方角玻璃），本入口日档只逐行铺局部暗底、夜档只还原。
     *
     * @param root  根视图；为 null 时忽略
     * @param night true 表示夜间档
     */
    public static void carve(View root, boolean night) {
        if (root == null) {
            return;
        }
        if (night) {
            restoreTree(root);
            return;
        }
        if (root.getContext() == null) {
            return;
        }
        carveTree(root);
    }

    private static void waitForLayoutAndApply(final View panel) {
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (panel.getWidth() <= 0 || panel.getHeight() <= 0) {
                    return;
                }
                panel.removeOnLayoutChangeListener(this);
                if (!PageNightMode.isNight()) {
                    DayAdaptiveGlass.applyDaySurface(panel);
                    applyTree(panel, panel);
                }
            }
        });
    }

    private static void applyTree(View root, View view) {
        if (view instanceof EditText || view instanceof Spinner) {
            return;
        }
        if (view instanceof Button) {
            if (!hasOpaqueOwnSurface(view)) {
                applyFocusableRow(view);
            }
            return;
        }
        if (view instanceof TextView) {
            applyToTextView((TextView) view);
            return;
        }
        if (view instanceof ViewGroup) {
            if (view != root && hasOpaqueOwnSurface(view)) {
                return;
            }
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyTree(root, group.getChildAt(i));
            }
        }
    }

    private static void applyToTextView(TextView tv) {
        if (tv.isFocusable() && tv.isClickable()) {
            applyFocusableRow(tv);
            return;
        }
        if (hasOpaqueOwnSurface(tv)) {
            return;
        }
        applyTextPill(tv);
    }

    static boolean hasOpaqueOwnSurface(View view) {
        if (view.getTag(R.id.tag_local_backdrop_state) != null) {
            return false;
        }
        Drawable bg = view.getBackground();
        if (bg == null) {
            return false;
        }
        int rendered = InputFillTokens.renderedColor(bg);
        return ((rendered >>> 24) & 0xFF) >= OPAQUE_ALPHA_THRESHOLD;
    }

    private static void tintContainerChildren(View view) {
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            saveSnapshot(tv);
            tv.setTextColor(primaryInk(tv.getContext()));
            return;
        }
        if (view instanceof ImageView) {
            ((ImageView) view).setColorFilter(primaryInk(view.getContext()));
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintContainerChildren(group.getChildAt(i));
            }
        }
    }

    private static void ensurePillPadding(TextView tv) {
        ViewGroup.LayoutParams lp = tv.getLayoutParams();
        if (lp != null && lp.height > 0 && lp.height < dp(tv.getResources(), 28)) {
            return;
        }
        int baseH = tv.getResources().getDimensionPixelSize(R.dimen.card_spacing);
        int minH = tv.getTextSize() <= dp(tv.getResources(), 13)
                ? Math.max(2, baseH / 4) : Math.max(4, baseH / 2);
        int minV = Math.max(2, baseH / 4);
        int left = Math.max(tv.getPaddingLeft(), minH);
        int top = Math.max(tv.getPaddingTop(), minV);
        int right = Math.max(tv.getPaddingRight(), minH);
        int bottom = Math.max(tv.getPaddingBottom(), minV);
        if (left != tv.getPaddingLeft() || top != tv.getPaddingTop()
                || right != tv.getPaddingRight() || bottom != tv.getPaddingBottom()) {
            tv.setPadding(left, top, right, bottom);
        }
    }

    private static int resolveLightInk(TextView tv) {
        Context context = tv.getContext();
        Snapshot snap = (Snapshot) tv.getTag(R.id.tag_local_backdrop_state);
        int baseColor = snap != null && snap.textColors != null
                ? snap.textColors.getDefaultColor() : tv.getCurrentTextColor();
        int semantic = mapSemanticInk(context, baseColor);
        if (semantic != 0) {
            return semantic;
        }
        if (isMutedColor(context, baseColor)) {
            return mutedInk(context);
        }
        return primaryInk(context);
    }

    private static int mapSemanticInk(Context context, int color) {
        if (matches(context, color, R.color.accent_blue_day, R.color.accent_blue)
                || color == ContextCompat.getColor(context, R.color.dock_accent)) {
            return ContextCompat.getColor(context, R.color.dock_accent);
        }
        if (matches(context, color, R.color.accent_day, R.color.accent)
                || color == ContextCompat.getColor(context, R.color.sg_status_ok)) {
            return ContextCompat.getColor(context, R.color.sg_status_ok);
        }
        if (matches(context, color, R.color.warn_day, R.color.warn)
                || color == ContextCompat.getColor(context, R.color.sg_status_warn)) {
            return ContextCompat.getColor(context, R.color.sg_status_warn);
        }
        return 0;
    }

    private static boolean isMutedColor(Context context, int color) {
        return matches(context, color, R.color.sg_text_muted_day, R.color.sg_text_muted_night)
                || matches(context, color, R.color.text_muted_light, R.color.muted_fg)
                || color == ContextCompat.getColor(context, R.color.muted_fg_night);
    }

    private static boolean matches(Context context, int color, int a, int b) {
        return color == ContextCompat.getColor(context, a)
                || color == ContextCompat.getColor(context, b);
    }

    private static Drawable buildFocusablePlate(Resources res) {
        float radius = res.getDimension(R.dimen.card_spacing);
        int edgeWidth = Math.max(1, Math.round(res.getDimension(R.dimen.glass_edge_width)));
        int focusWidth = Math.max(2, Math.round(res.getDimension(R.dimen.glass_focus_width)));
        int fill = res.getColor(R.color.overlay_scrim);
        int edge = GlassArea.edgeColor(res, GlassArea.MAIN, 1);
        int ring = res.getColor(R.color.sg_focus_ring_night);
        int outerRing = res.getColor(R.color.sg_focus_ring_day);

        GradientDrawable normal = solidShape(fill, radius, edgeWidth, edge);
        GradientDrawable outer = solidShape(outerRing, radius, focusWidth, outerRing);
        GradientDrawable inner = solidShape(fill, radius, focusWidth, ring);
        LayerDrawable focused = new LayerDrawable(new Drawable[]{outer, inner});
        focused.setLayerInset(1, focusWidth, focusWidth, focusWidth, focusWidth);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[0], normal);
        return states;
    }

    private static GradientDrawable solidShape(int fill, float radius, int strokeW, int strokeColor) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(fill);
        shape.setCornerRadius(radius);
        if (strokeW > 0) {
            shape.setStroke(strokeW, strokeColor);
        }
        return shape;
    }

    private static void saveSnapshot(View view) {
        if (view.getTag(R.id.tag_local_backdrop_state) != null) {
            return;
        }
        ColorStateList colors = view instanceof TextView ? ((TextView) view).getTextColors() : null;
        view.setTag(R.id.tag_local_backdrop_state, new Snapshot(
                view.getBackground(),
                view.getPaddingLeft(), view.getPaddingTop(),
                view.getPaddingRight(), view.getPaddingBottom(),
                colors));
    }

    private static void restoreSingle(View view) {
        Object raw = view.getTag(R.id.tag_local_backdrop_state);
        if (view instanceof ImageView) {
            ((ImageView) view).clearColorFilter();
        }
        if (!(raw instanceof Snapshot)) {
            return;
        }
        Snapshot snap = (Snapshot) raw;
        view.setTag(R.id.tag_local_backdrop_state, null);
        view.setBackground(snap.background);
        view.setPadding(snap.padLeft, snap.padTop, snap.padRight, snap.padBottom);
        if (view instanceof TextView && snap.textColors != null) {
            ((TextView) view).setTextColor(snap.textColors);
        }
    }

    private static int dp(Resources res, int value) {
        return Math.round(value * res.getDisplayMetrics().density);
    }

    private static final class Snapshot {
        final Drawable background;
        final int padLeft;
        final int padTop;
        final int padRight;
        final int padBottom;
        final ColorStateList textColors;

        Snapshot(Drawable background, int padLeft, int padTop, int padRight, int padBottom,
                 ColorStateList textColors) {
            this.background = background;
            this.padLeft = padLeft;
            this.padTop = padTop;
            this.padRight = padRight;
            this.padBottom = padBottom;
            this.textColors = textColors;
        }
    }

    /**
     * 紧贴文字实际排版矩形的局部暗底胶囊：只在有字的那一块画暗底，不把整行拉成死黑条。
     */
    static final class TextPillDrawable extends Drawable {

        private final TextView target;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF pillRect = new RectF();
        private final float radiusPx;
        private final float strokePx;
        private final float padX;
        private final float padY;

        TextPillDrawable(TextView target) {
            this.target = target;
            Resources res = target.getResources();
            this.fillPaint.setColor(res.getColor(R.color.overlay_scrim));
            this.strokePaint.setStyle(Paint.Style.STROKE);
            this.strokePaint.setColor(GlassArea.edgeColor(res, GlassArea.MAIN, 1));
            this.strokePx = Math.max(1f, res.getDimension(R.dimen.glass_edge_width));
            this.strokePaint.setStrokeWidth(this.strokePx);
            this.radiusPx = res.getDimension(R.dimen.card_spacing);
            this.padX = Math.max(4f, res.getDimension(R.dimen.card_spacing) * 0.75f);
            this.padY = Math.max(2f, res.getDimension(R.dimen.card_spacing) * 0.25f);
        }

        @Override
        public void draw(Canvas canvas) {
            if (target.getVisibility() != View.VISIBLE) {
                return;
            }
            CharSequence text = target.getText();
            if (text == null || text.length() == 0) {
                return;
            }
            Layout layout = target.getLayout();
            Rect bounds = getBounds();
            if (layout == null || layout.getLineCount() <= 0 || bounds.width() <= 0) {
                return;
            }
            if (!computeTextBox(layout, bounds)) {
                return;
            }
            canvas.drawRoundRect(pillRect, radiusPx, radiusPx, fillPaint);
            canvas.drawRoundRect(pillRect, radiusPx, radiusPx, strokePaint);
        }

        private boolean computeTextBox(Layout layout, Rect bounds) {
            int lines = layout.getLineCount();
            float minL = Float.MAX_VALUE;
            float maxR = -Float.MAX_VALUE;
            for (int i = 0; i < lines; i++) {
                float l = layout.getLineLeft(i);
                float r = layout.getLineRight(i);
                if (l < minL) {
                    minL = l;
                }
                if (r > maxR) {
                    maxR = r;
                }
            }
            if (maxR <= minL) {
                return false;
            }
            float ox = target.getTotalPaddingLeft() - target.getScrollX();
            float oy = target.getTotalPaddingTop() - target.getScrollY();
            float half = strokePx * 0.5f;
            float left = Math.max(half, ox + minL - padX);
            float top = Math.max(half, oy + layout.getLineTop(0) - padY);
            float right = Math.min(bounds.width() - half, ox + maxR + padX);
            float bottom = Math.min(bounds.height() - half, oy + layout.getLineBottom(lines - 1) + padY);
            if (right <= left || bottom <= top) {
                return false;
            }
            pillRect.set(left, top, right, bottom);
            return true;
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            strokePaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
            strokePaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
