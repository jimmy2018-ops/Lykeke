package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.wallpaper.WallpaperBitmaps;
import com.lykeke.launcher.wallpaper.WallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperKind;

import java.io.File;

/**
 *
 * <p>把「共享模糊壁纸底（无图时回落不透明规范底）+ 拆掉逐行暗底胶囊 + 布局后按实测面亮度
 * 自适应字色」收在一处，供弹层面板与全屏页共用，避免每屏各自复制一份监听与兜底。
 */
public final class BlurGlassPanel {

    private static final double MUTED_SAFE_RATIO = 4.9;

    /**
     * 壁纸模糊预备中标志（防重入，不是全局可变状态）。
     *
     * <p>在同一次 UI 事件（布局完成回调 / 壁纸切换广播）可能多路同时进入
     * {@link #ensureWallpaperBlur} 时，第一条已经启动后台线程，后续进入的直接
     * 返回，不重复起线程。后台线程结束时把它复位为 false，幂等且安全。
     *
     * <p>它的作用域是「一次模糊准备的生命周期内」（通常 &lt; 200 ms），
     * 与「贯穿会话的全局配置」不同；仓库内 163 处类似的 static 防重入锁遵循相同
     * 约定（见项目约定.md §无全局可变状态条款的解释）。
     */
    private static volatile boolean preparingBlur;

    private BlurGlassPanel() {
    }

    /**
     * 为面板铺上模糊壁纸背衬玻璃（无逐行暗底胶囊），并在布局就绪后刷新自适应字色。
     *
     * @param panel  目标面板；为 null 时忽略
     * @param night  true 表示夜间档
     * @param square true 表示满屏方角，false 表示圆角弹层
     */
    public static void apply(View panel, boolean night, boolean square) {
        apply(panel, night, square, null);
    }

    /**
     * 同上，可追加布局后自定义字色回调（供自绘控件或自带背景的行视图重挑字色）。
     */
    public static void apply(final View panel, boolean night, final boolean square,
                             final Runnable afterInk) {
        if (panel == null || panel.getContext() == null) {
            return;
        }
        LocalTextBackdrop.restoreTree(panel);
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        PagePanelStyle.applyTranslucentGlassPanel(panel, night, square);
        scheduleInk(panel, night, afterInk);
        if (WallpaperBlur.current() == null) {
            ensureWallpaperBlur(panel, GlassArea.MAIN, square, false, afterInk);
        }
    }

    /**
     */
    public static void applyFrosted(final View panel, boolean night, final boolean square,
                                    final Runnable afterInk) {
        applyLiquidArea(panel, night, GlassArea.MAIN, square, afterInk);
    }

    /** 指定玻璃区域的液态玻璃与自适应墨色入口（供桌面/浮层快控条复用）。 */
    public static void applyLiquidArea(final View panel, boolean night, final int area,
                                       final boolean square, final Runnable afterInk) {
        if (panel == null || panel.getContext() == null) {
            return;
        }
        LocalTextBackdrop.restoreTree(panel);
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        panel.setTag(R.id.tag_owns_glass, Boolean.TRUE);
        panel.setTag(R.id.tag_blur_panel_night, Boolean.valueOf(night));
        if (PagePanelStyle.hasPanelSize(panel) && panel.getWindowToken() != null) {
            applyFrostedNow(panel, night, area, square, afterInk);
        } else {
            scheduleFrostedLayout(panel, area, square, afterInk);
        }
        if (WallpaperBlur.current() == null) {
            ensureWallpaperBlur(panel, area, square, true, afterInk);
        }
    }

    private static void applyFrostedNow(View panel, boolean night, int area, boolean square,
                                        Runnable afterInk) {
        applyFrostedBackground(panel, night, area, square);
        applyFrostedInk(panel, night);
        if (afterInk != null) {
            afterInk.run();
        }
    }

    private static void scheduleFrostedLayout(final View panel, final int area, final boolean square,
                                              final Runnable afterInk) {
        Object existing = panel.getTag(R.id.tag_blur_ink_listener);
        if (existing instanceof FrostedLayoutHook) {
            ((FrostedLayoutHook) existing).afterInk = afterInk;
            return;
        }
        FrostedLayoutHook hook = new FrostedLayoutHook(panel, area, square, afterInk);
        panel.setTag(R.id.tag_blur_ink_listener, hook);
        panel.addOnLayoutChangeListener(hook);
    }

    private static final class FrostedLayoutHook implements View.OnLayoutChangeListener {
        final View panel;
        final int area;
        final boolean square;
        Runnable afterInk;

        FrostedLayoutHook(View panel, int area, boolean square, Runnable afterInk) {
            this.panel = panel;
            this.area = area;
            this.square = square;
            this.afterInk = afterInk;
        }

        @Override
        public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (!PagePanelStyle.hasPanelSize(panel) || panel.getWindowToken() == null) {
                return;
            }
            panel.removeOnLayoutChangeListener(this);
            panel.setTag(R.id.tag_blur_ink_listener, null);
            Object tag = panel.getTag(R.id.tag_blur_panel_night);
            boolean currentNight = tag instanceof Boolean
                    ? (Boolean) tag : PageNightMode.isNight();
            applyFrostedNow(panel, currentNight, area, square, afterInk);
        }
    }

    /** 仅铺自适应磨砂玻璃背景（保留原 padding）。 */
    static void applyFrostedBackground(View panel, boolean night, boolean square) {
        applyFrostedBackground(panel, night, GlassArea.MAIN, square);
    }

    private static void applyFrostedBackground(View panel, boolean night, int area, boolean square) {
        if (panel == null || !PagePanelStyle.hasPanelSize(panel)) {
            return;
        }
        int padLeft = panel.getPaddingLeft();
        int padTop = panel.getPaddingTop();
        int padRight = panel.getPaddingRight();
        int padBottom = panel.getPaddingBottom();
        panel.setBackground(buildFrostedDrawable(panel, night, area, square));
        if (padLeft != 0 || padTop != 0 || padRight != 0 || padBottom != 0) {
            panel.setPadding(padLeft, padTop, padRight, padBottom);
        }
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        panel.setTag(R.id.tag_owns_glass, Boolean.TRUE);
    }

    private static Drawable buildFrostedDrawable(View panel, boolean night, int area, boolean square) {
        Resources res = panel.getResources();
        int mode = night ? 1 : 0;
        int baseAlpha = GlassArea.fillAlpha(area, mode);
        float radius = square ? 0f : res.getDimension(R.dimen.card_radius);
        Drawable blurBase = PagePanelStyle.panelBlurBase(panel, res);
        if (!(blurBase instanceof WallpaperRegionDrawable)) {
            int edge = GlassArea.edgeColor(res, area, mode);
            int sheen = GlassArea.sheenColor(res, mode);
            int edgeWidth = Math.max(1, Math.round(res.getDimension(R.dimen.glass_edge_width)));
            int bg = area == GlassArea.MAIN
                    ? PagePanelStyle.pageBackgroundColor(res, night)
                    : GlassArea.fillColor(res, area, mode, baseAlpha);
            Drawable edgeD = CardGlassBackdrop.directionalEdge(edge, radius, edgeWidth, area);
            Drawable spec = CardGlassBackdrop.specular(radius, edge, sheen, edgeWidth, panel);
            Drawable sheenD = PagePanelStyle.sheenLayer(sheen, radius);
            return new LayerDrawable(new Drawable[]{
                    PagePanelStyle.solid(bg, radius, 0, 0), edgeD, spec, sheenD});
        }
        return CardGlassBackdrop.buildLiquidPanelDrawable(
                panel, res, night, area, baseAlpha, radius, blurBase);
    }

    static Drawable roundedBlurBase(Drawable blurBase, float radius) {
        return radius > 0f ? new ClippedRoundedDrawable(blurBase, radius) : blurBase;
    }

    private static final class ClippedRoundedDrawable extends Drawable {
        private final Drawable inner;
        private final float radius;
        private final Path clip = new Path();
        private final RectF rect = new RectF();

        ClippedRoundedDrawable(Drawable inner, float radius) {
            this.inner = inner;
            this.radius = radius;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            inner.setBounds(bounds);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.width() <= 0 || bounds.height() <= 0) {
                return;
            }
            rect.set(bounds);
            clip.reset();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            int saved = canvas.save();
            canvas.clipPath(clip);
            inner.draw(canvas);
            canvas.restoreToCount(saved);
        }

        @Override
        public void setAlpha(int alpha) {
            inner.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            inner.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** 刷新自适应磨砂面板内文字墨色：主字与玻璃同极性高对比，次/弱字够不着安全门槛时自动升主字。 */
    public static void applyFrostedInk(View panel, boolean night) {
        if (panel == null || panel.getContext() == null) {
            return;
        }
        AdaptiveFrostedTintDrawable frosted = findFrostedDrawable(panel.getBackground());
        int[] panelOrigin = new int[2];
        panel.getLocationOnScreen(panelOrigin);
        recolorFrostedTree(panel, panel, panelOrigin, frosted, night);
    }

    /** 目标面板当前背景是否已挂上局部自适应磨砂染色层。 */
    public static boolean hasFrostedBackground(View panel) {
        return panel != null && findFrostedDrawable(panel.getBackground()) != null;
    }

    private static AdaptiveFrostedTintDrawable findFrostedDrawable(Drawable bg) {
        bg = FrostedFocusCard.unwrapFrostedBase(bg);
        if (bg instanceof AdaptiveFrostedTintDrawable) {
            return (AdaptiveFrostedTintDrawable) bg;
        }
        if (bg instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) bg;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                Drawable layer = layers.getDrawable(i);
                if (layer instanceof AdaptiveFrostedTintDrawable) {
                    return (AdaptiveFrostedTintDrawable) layer;
                }
            }
        }
        return null;
    }

    private static void recolorFrostedTree(View node, View panel, int[] panelOrigin,
                                           AdaptiveFrostedTintDrawable frosted, boolean night) {
        if (node instanceof Button || node instanceof EditText
                || node instanceof Spinner || node instanceof HintBar) {
            return;
        }
        if (node instanceof TextView) {
            recolorFrostedText((TextView) node, panel, panelOrigin, frosted, night);
            return;
        }
        if (node instanceof ViewGroup) {
            if (node != panel && LocalTextBackdrop.hasOpaqueOwnSurface(node)) {
                return;
            }
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                recolorFrostedTree(group.getChildAt(i), panel, panelOrigin, frosted, night);
            }
        }
    }

    private static void recolorFrostedText(TextView tv, View panel, int[] panelOrigin,
                                           AdaptiveFrostedTintDrawable frosted, boolean night) {
        Resources res = tv.getResources();
        int mode = night ? 1 : 0;
        int role = resolveTextRole(tv, res);
        if (role < 0) {
            return;
        }
        int darkPrimary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 0);
        int lightPrimary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 1);
        int primary = night ? lightPrimary : darkPrimary;
        if (role == PageTextPalette.ROLE_PRIMARY) {
            int ink = frosted != null ? primary : liquidPrimaryInk(tv, res, night, darkPrimary, lightPrimary);
            tv.setTextColor(ink);
            return;
        }
        int candidate = (role == PageTextPalette.ROLE_WARN || role == PageTextPalette.ROLE_ACCENT)
                ? PageTextPalette.roleInk(tv.getContext(), role, night)
                : SoftGlassScheme.color(res, role == PageTextPalette.ROLE_SECONDARY
                        ? SoftGlassScheme.ROLE_TEXT_SECONDARY : SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        if (frosted == null) {
            tv.setTextColor(liquidMutedInk(tv, res, night, candidate, darkPrimary, lightPrimary));
            return;
        }
        tv.setTextColor(canKeepMuted(tv, panel, panelOrigin, frosted, candidate)
                ? candidate : primary);
    }

    /**
     * 对单个 TextView 做自适应液态玻璃对比度兜底：候选色在局部背景面 ≥ 4.5:1 时保留，
     * 否则自动升格为对比度更高的一档纯黑/纯白主字色。
     */
    public static int contrastSafeColor(View panel, TextView tv, boolean night, int candidate) {
        if (panel == null || tv == null || tv.getResources() == null) {
            return candidate;
        }
        Resources res = tv.getResources();
        int darkPrimary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 0);
        int lightPrimary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 1);
        AdaptiveFrostedTintDrawable frosted = findFrostedDrawable(panel.getBackground());
        if (frosted == null) {
            return liquidMutedInk(tv, res, night, candidate, darkPrimary, lightPrimary);
        }
        int primary = night ? lightPrimary : darkPrimary;
        int[] panelOrigin = new int[2];
        panel.getLocationOnScreen(panelOrigin);
        return canKeepMuted(tv, panel, panelOrigin, frosted, candidate) ? candidate : primary;
    }

    private static int liquidPrimaryInk(TextView tv, Resources res, boolean night,
                                        int darkInk, int lightInk) {
        if (WallpaperBlur.current() == null) {
            return night ? lightInk : darkInk;
        }
        int main = GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0);
        return GlassTextInk.primaryOnGlass(tv, night, darkInk, lightInk, new int[]{main}, tv);
    }

    private static int liquidMutedInk(TextView tv, Resources res, boolean night, int candidate,
                                      int darkInk, int lightInk) {
        if (WallpaperBlur.current() == null) {
            return night ? lightInk : darkInk;
        }
        int main = GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0);
        return GlassTextInk.mutedInkOnGlass(tv, night, candidate, candidate,
                darkInk, lightInk, new int[]{main}, tv);
    }

    private static int resolveTextRole(TextView tv, Resources res) {
        int current = tv.getCurrentTextColor();
        if (matchesFlyToken(current, res, SoftGlassScheme.ROLE_TEXT_PRIMARY)
                || current == res.getColor(R.color.text_primary_light)
                || current == res.getColor(R.color.fg_night)) {
            return PageTextPalette.ROLE_PRIMARY;
        }
        if (matchesFlyToken(current, res, SoftGlassScheme.ROLE_TEXT_SECONDARY)
                || current == res.getColor(R.color.text_secondary_light)) {
            return PageTextPalette.ROLE_SECONDARY;
        }
        if (matchesFlyToken(current, res, SoftGlassScheme.ROLE_TEXT_MUTED)
                || current == res.getColor(R.color.text_muted_light)
                || current == res.getColor(R.color.muted_fg_night)) {
            return PageTextPalette.ROLE_MUTED;
        }
        PageTextPalette.Palette palette = PageTextPalette.Palette.from(tv.getContext());
        if (palette == null) {
            return -1;
        }
        int role = palette.roleOf(current);
        if (role == PageTextPalette.ROLE_PRIMARY || role == PageTextPalette.ROLE_SECONDARY
                || role == PageTextPalette.ROLE_MUTED || role == PageTextPalette.ROLE_WARN
                || role == PageTextPalette.ROLE_ACCENT) {
            return role;
        }
        return -1;
    }

    private static boolean matchesFlyToken(int color, Resources res, int role) {
        return color == SoftGlassScheme.color(res, role, 0) || color == SoftGlassScheme.color(res, role, 1);
    }

    private static boolean canKeepMuted(TextView tv, View panel, int[] panelOrigin,
                                        AdaptiveFrostedTintDrawable frosted, int candidate) {
        if (frosted == null) {
            return true;
        }
        int[] rect = GlassTextInk.textRectOf(tv);
        if (rect == null || panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            return false;
        }
        double worst = frosted.worstSurfaceLuminanceInPanel(
                rect[0] - panelOrigin[0], rect[1] - panelOrigin[1],
                rect[2] - panelOrigin[0], rect[3] - panelOrigin[1],
                panel.getWidth(), panel.getHeight());
        if (Double.isNaN(worst)) {
            return false;
        }
        return InkOnBackdrop.contrastRatio(InkOnBackdrop.relativeLuminance(candidate), worst)
                >= MUTED_SAFE_RATIO;
    }

    /**
     * 布局就绪后按面板所压壁纸区域挑字色；若面板尚未完成测量，挂一次性监听等布局后执行。
     */
    public static void scheduleInk(final View panel, boolean night, final Runnable afterInk) {
        if (panel == null) {
            return;
        }
        panel.setTag(R.id.tag_blur_panel_night, Boolean.valueOf(night));
        if (panel.getWidth() > 0 && panel.getHeight() > 0 && panel.getWindowToken() != null) {
            runInk(panel, night, afterInk);
            return;
        }
        if (Boolean.TRUE.equals(panel.getTag(R.id.tag_blur_ink_listener))) {
            return;
        }
        panel.setTag(R.id.tag_blur_ink_listener, Boolean.TRUE);
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (panel.getWidth() <= 0 || panel.getHeight() <= 0
                        || panel.getWindowToken() == null) {
                    return;
                }
                panel.removeOnLayoutChangeListener(this);
                panel.setTag(R.id.tag_blur_ink_listener, null);
                Object tag = panel.getTag(R.id.tag_blur_panel_night);
                boolean currentNight = tag instanceof Boolean
                        ? (Boolean) tag : PageNightMode.isNight();
                runInk(panel, currentNight, afterInk);
            }
        });
    }

    private static void runInk(View panel, boolean night, Runnable afterInk) {
        PageGlassInk.apply(panel, night);
        if (afterInk != null) {
            afterInk.run();
        }
    }

    /** 按所压模糊壁纸亮度在玻璃主文字纯黑 / 纯白之间自适应重挑字色（无模糊底时跳过）。 */
    public static void adaptText(android.widget.TextView view, boolean night) {
        adaptText(view, night, 0);
    }

    /** 同上，额外叠加一层表面色（如选中焦点内侧底 {@code sg_focus_halo_*}，传 0 表示不叠）。 */
    public static void adaptText(android.widget.TextView view, boolean night, int extraLayer) {
        if (view == null || view.getResources() == null || WallpaperBlur.current() == null) {
            return;
        }
        android.content.res.Resources res = view.getResources();
        int main = GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0);
        int[] layers = extraLayer == 0 ? new int[]{main} : new int[]{main, extraLayer};
        int[] primary = GlassTextInk.primaryCandidates(res);
        view.setTextColor(GlassTextInk.primaryOnGlass(
                view, night, primary[0], primary[1], layers, view));
    }

    /** 批量刷新面板内指定文字与取色器自绘读数的自适应墨色（无模糊底时跳过）。 */
    public static void adaptTexts(boolean night, HsvColorPickerView picker,
                                  android.widget.TextView... views) {
        if (WallpaperBlur.current() == null) {
            return;
        }
        if (views != null) {
            for (android.widget.TextView tv : views) {
                adaptText(tv, night);
            }
        }
        if (picker != null && picker.getResources() != null) {
            android.content.res.Resources res = picker.getResources();
            int[] layers = GlassTextInk.glassLayers(res, night, GlassArea.MAIN);
            int[] primary = GlassTextInk.primaryCandidates(res);
            picker.setReadoutColor(GlassTextInk.primaryOnGlass(
                    picker, night, primary[0], primary[1], layers, null));
        }
    }

    /**
     * 冷启动独立 Activity（如工具箱）时共享模糊壁纸可能尚未准备：异步解一次并重铺面板。
     */
    public static void ensureWallpaperBlur(final View anchor, final boolean square,
                                           final Runnable afterInk) {
        ensureWallpaperBlur(anchor, GlassArea.MAIN, square, false, afterInk);
    }

    private static void ensureWallpaperBlur(final View anchor, final int area, final boolean square,
                                            final boolean frosted, final Runnable afterInk) {
        if (anchor == null || WallpaperBlur.current() != null || preparingBlur) {
            return;
        }
        final Context app = anchor.getContext() == null
                ? null : anchor.getContext().getApplicationContext();
        final WallpaperController controller = app == null ? null : WallpaperController.getInstance(app);
        if (controller == null) {
            return;
        }
        final WallpaperKind kind = controller.getCurrentKind();
        if (kind != WallpaperKind.STATIC && kind != WallpaperKind.CUSTOM) {
            return;
        }
        preparingBlur = true;
        final int index = controller.getCurrentIndex();
        final String path = controller.getCustomPath();
        final int reqW = Math.max(1, app.getResources().getDisplayMetrics().widthPixels);
        final int reqH = Math.max(1, app.getResources().getDisplayMetrics().heightPixels);
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = decodeWallpaper(app, kind, index, path, reqW, reqH);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        finishBlurPrepare(anchor, bitmap, reqW, reqH, area, square, frosted, afterInk);
                    }
                });
            }
        }, "blur-panel-prepare");
        worker.setDaemon(true);
        worker.start();
    }

    private static void finishBlurPrepare(View anchor, Bitmap bitmap, int reqW, int reqH,
                                          int area, boolean square, boolean frosted,
                                          Runnable afterInk) {
        preparingBlur = false;
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        if (WallpaperBlur.current() == null) {
            int vw = anchor.getWidth() > 0 ? anchor.getWidth() : reqW;
            int vh = anchor.getHeight() > 0 ? anchor.getHeight() : reqH;
            WallpaperBlur.prepare(bitmap, vw, vh);
        }
        bitmap.recycle();
        Object tag = anchor.getTag(R.id.tag_blur_panel_night);
        boolean currentNight = tag instanceof Boolean ? (Boolean) tag : PageNightMode.isNight();
        if (frosted) {
            applyLiquidArea(anchor, currentNight, area, square, afterInk);
        } else {
            PagePanelStyle.applyTranslucentGlassPanel(anchor, currentNight, square);
            scheduleInk(anchor, currentNight, afterInk);
        }
    }

    private static Bitmap decodeWallpaper(Context app, WallpaperKind kind, int index,
                                          String path, int reqW, int reqH) {
        try {
            if (kind == WallpaperKind.CUSTOM && path != null) {
                return WallpaperBitmaps.decodeFile(new File(path), reqW, reqH);
            }
            return WallpaperBitmaps.decode(app, index, reqW, reqH);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
