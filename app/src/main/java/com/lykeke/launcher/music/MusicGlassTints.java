package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.AdaptiveFrostedTintDrawable;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;
import com.lykeke.launcher.ui.WallpaperBlur;
import com.lykeke.launcher.ui.WallpaperRegionDrawable;

import java.util.ArrayList;
import java.util.List;

/**
 * 音乐搜索页自适应磨砂压面层（复用 {@link AdaptiveFrostedTintDrawable} 与 {@link GlassTextInk}，
 * 不另造玻璃令牌、不改共享 ui 类）。
 *
 * <p>页压面直接插入页背景 {@link LayerDrawable} 的 fill 之上；行/歌词卡压面通过
 * {@link TintedGlassDrawable} 组合在 FrostedFocusCard 玻璃栈之上，原玻璃模糊、折射、发丝边
 * 与按压/焦点环完整保留，避免反射改私有 final 字段在不同运行时下的不确定性。
 */
final class MusicGlassTints {

    private static final double CONTROL_MUTED_MIN_CR = 4.7d;
    private static final int SAMPLE_EDGE = 16;
    /**
     * 行/歌词磨砂卡雾层下限：取 MAIN 玻璃令牌的 {@link GlassArea#fillAlpha} 那一档（约 25%），
     * 与全站卡片同一支底。数值只在这里定一次，日夜各取一次令牌，不写死色值。
     */
    private static final int ROW_BASE_ALPHA_DAY = GlassArea.MAX_FILL_ALPHA;
    private static final int ROW_BASE_ALPHA_NIGHT = GlassArea.MAX_FILL_ALPHA;

    /** 一个承载面（整页或一行）的压面缓存，位置/档位/模糊源不变时复用同一 tint。 */
    static final class Ref {
        AdaptiveFrostedTintDrawable tint;
        Drawable ownerBg;
        Bitmap blur;
        int mode = -1;
        int left;
        int top;
        int width;
        int height;
    }

    /** 原玻璃/焦点环底图 + 上方自适应磨砂压面层的组合 Drawable（纯 API 1 接口）。 */
    private static final class TintedGlassDrawable extends Drawable implements Drawable.Callback {
        final Drawable glass;
        final AdaptiveFrostedTintDrawable tint;

        TintedGlassDrawable(Drawable glass, AdaptiveFrostedTintDrawable tint) {
            this.glass = glass;
            this.tint = tint;
            glass.setCallback(this);
            tint.setCallback(this);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            glass.setBounds(bounds);
            tint.setBounds(bounds);
        }

        @Override
        public void draw(Canvas canvas) {
            glass.draw(canvas);
            tint.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
            glass.setAlpha(alpha);
            tint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            glass.setColorFilter(colorFilter);
            tint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public boolean isStateful() {
            return glass.isStateful();
        }

        @Override
        protected boolean onStateChange(int[] stateSet) {
            boolean changed = glass.setState(stateSet);
            if (changed) {
                invalidateSelf();
            }
            return changed;
        }

        @Override
        public void invalidateDrawable(Drawable who) {
            invalidateSelf();
        }

        @Override
        public void scheduleDrawable(Drawable who, Runnable what, long when) {
            scheduleSelf(what, when);
        }

        @Override
        public void unscheduleDrawable(Drawable who, Runnable what) {
            unscheduleSelf(what);
        }
    }

    private MusicGlassTints() {
    }

    /** 该 View 当前是否仍挂着这块压面（位置随滚动变化时需要重铺行压面）。 */
    static boolean isCurrent(View view, Ref ref, boolean night, boolean followPosition) {
        if (view == null || ref == null || ref.tint == null) {
            return false;
        }
        if (view.getBackground() != ref.ownerBg || ref.mode != (night ? 1 : 0)
                || ref.blur != WallpaperBlur.current()) {
            return false;
        }
        if (ref.ownerBg instanceof LayerDrawable
                && !hasLayer((LayerDrawable) ref.ownerBg, ref.tint)) {
            return false;
        }
        if (!followPosition) {
            return true;
        }
        int[] b = viewBoundsOnScreen(view);
        return ref.left == b[0] && ref.top == b[1]
                && ref.width == b[2] - b[0] && ref.height == b[3] - b[1];
    }

    /** 页压面：this 背景即 PageGlassBinder 铺的 LayerDrawable，插入后直接 setBackground。 */
    static boolean applyPageTint(View page, Ref ref, boolean night) {
        if (page == null || isCurrent(page, ref, night, true)) {
            return true;
        }
        Drawable bg = page.getBackground();
        WallpaperRegionDrawable region = regionFor(page);
        if (!(bg instanceof LayerDrawable) || region == null) {
            return false;
        }
        AdaptiveFrostedTintDrawable tint = newTint(page.getResources(), region, night, 0f, 0);
        LayerDrawable next = withTintLayer((LayerDrawable) bg, tint);
        int pl = page.getPaddingLeft();
        int pt = page.getPaddingTop();
        int pr = page.getPaddingRight();
        int pb = page.getPaddingBottom();
        page.setBackground(next);
        page.setPadding(pl, pt, pr, pb);
        fillRef(ref, page, tint, night);
        page.invalidate();
        return true;
    }

    /** 行/歌词磨砂卡压面：把 tint 组合到 FrostedFocusCard 已铺好的玻璃与焦点环之上。 */
    static boolean applyRowTint(View row, Ref ref, boolean night) {
        if (row == null || row.getBackground() == null) {
            return false;
        }
        if (isCurrent(row, ref, night, true)) {
            return true;
        }
        WallpaperRegionDrawable region = regionFor(row);
        if (region == null) {
            return false;
        }
        Drawable glass = row.getBackground();
        if (glass instanceof TintedGlassDrawable) {
            glass = ((TintedGlassDrawable) glass).glass;
        }
        float radius = row.getResources().getDimension(R.dimen.card_radius);
        int baseAlpha = night ? ROW_BASE_ALPHA_NIGHT : ROW_BASE_ALPHA_DAY;
        AdaptiveFrostedTintDrawable tint = newTint(row.getResources(), region, night, radius, baseAlpha);
        TintedGlassDrawable wrapped = new TintedGlassDrawable(glass, tint);
        int pl = row.getPaddingLeft();
        int pt = row.getPaddingTop();
        int pr = row.getPaddingRight();
        int pb = row.getPaddingBottom();
        row.setBackground(wrapped);
        row.setPadding(pl, pt, pr, pb);
        fillRef(ref, row, tint, night);
        row.invalidate();
        return true;
    }

    /** 压在 tint 玻璃上的文字：按该段字框的最不利合成面亮度交给 GlassTextInk 挑墨。 */
    static void applyTintInk(View panel, Ref ref, TextView tv, boolean night,
                             boolean primaryRole, int[] fallbackLayers) {
        if (tv == null) {
            return;
        }
        if (!isCurrent(panel, ref, night, true)) {
            applyLayerInk(tv, night, primaryRole, fallbackLayers);
            return;
        }
        int[] rect = rectInPanel(panel, tv);
        if (rect == null || panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            applyLayerInk(tv, night, primaryRole, fallbackLayers);
            return;
        }
        double worst = ref.tint.worstSurfaceLuminanceInPanel(rect[0], rect[1],
                rect[2], rect[3], panel.getWidth(), panel.getHeight());
        double surface = safeSurface(worst, night);
        tv.setTextColor(inkForSurface(surface, primaryRole, tv));
    }

    /** 非 tint 控件（搜索按钮 / 输入框 / 下拉收起态）沿用 GlassTextInk 层序挑墨。 */
    static void applyLayerInk(TextView tv, boolean night, boolean primaryRole, int[] layers) {
        if (tv != null) {
            tv.setTextColor(layerInk(tv, night, primaryRole, layers));
        }
    }

    static int layerInk(TextView tv, boolean night, boolean primaryRole, int[] layers) {
        int[] prim = GlassTextInk.primaryCandidates(tv.getResources());
        int[] muted = GlassTextInk.mutedCandidates(tv.getResources());
        if (primaryRole) {
            return GlassTextInk.primaryOnGlass(tv, night, prim[0], prim[1], layers, tv);
        }
        return GlassTextInk.mutedInkOnGlass(tv, night, muted[0], muted[1],
                prim[0], prim[1], layers, tv);
    }

    /**
     * 自带底 drawable 的控件（按钮 / 输入框 / 下拉收起底）：把底中心实画颜色与其 alpha
     * 叠到所在玻璃面亮度上算真实面亮度再挑墨，避免只看 MAIN/NAV 玻璃层忽略亮输入底。
     */
    static int controlInk(View page, Ref pageRef, View control, TextView sample,
                          boolean night, boolean primaryRole, int[] fallbackLayers) {
        double surface = controlSurface(page, pageRef, control, sample, night, fallbackLayers);
        if (Double.isNaN(surface)) {
            return layerInk(sample, night, primaryRole, fallbackLayers);
        }
        Resources res = control.getResources();
        int[] prim = GlassTextInk.primaryCandidates(res);
        int[] muted = GlassTextInk.mutedCandidates(res);
        if (primaryRole) {
            return GlassTextInk.inkForSurface(surface, prim[0], prim[1]);
        }
        int m = GlassTextInk.inkForSurface(surface, muted[0], muted[1]);
        double ratio = InkOnBackdrop.contrastRatio(InkOnBackdrop.relativeLuminance(m), surface);
        return ratio >= CONTROL_MUTED_MIN_CR
                ? m : GlassTextInk.inkForSurface(surface, prim[0], prim[1]);
    }

    private static double controlSurface(View page, Ref pageRef, View control, TextView sample,
                                         boolean night, int[] fallbackLayers) {
        double base = Double.NaN;
        if (isCurrent(page, pageRef, night, true) && page.getWidth() > 0
                && page.getHeight() > 0 && sample != null) {
            int[] rect = rectInPanel(page, sample);
            if (rect != null) {
                base = pageRef.tint.worstSurfaceLuminanceInPanel(rect[0], rect[1],
                        rect[2], rect[3], page.getWidth(), page.getHeight());
            }
        }
        if (Double.isNaN(base)) {
            return Double.NaN;
        }
        int argb = centerFillColor(control.getBackground());
        float a = Color.alpha(argb) / 255f;
        if (a <= 0f) {
            return base;
        }
        double fillLum = InkOnBackdrop.relativeLuminance(
                Color.rgb(Color.red(argb), Color.green(argb), Color.blue(argb)));
        return Math.max(0d, Math.min(1d, a * fillLum + (1f - a) * base));
    }

    /** 字框换算到 panel 局部坐标（textRectOf 返回的是 tv 局部坐标）；空 EditText 回退到 hint 实宽。 */
    private static int[] rectInPanel(View panel, TextView tv) {
        if (panel == null || tv == null || panel.getWidth() <= 0 || panel.getHeight() <= 0
                || tv.getWidth() <= 0 || tv.getHeight() <= 0) {
            return null;
        }
        int[] pPos = new int[2];
        int[] tPos = new int[2];
        panel.getLocationOnScreen(pPos);
        tv.getLocationOnScreen(tPos);
        int ox = tPos[0] - pPos[0];
        int oy = tPos[1] - pPos[1];
        int[] r = GlassTextInk.textRectOf(tv);
        if (r != null) {
            return new int[]{r[0] + ox, r[1] + oy, r[2] + ox, r[3] + oy};
        }
        int pl = tv.getPaddingLeft();
        int pt = tv.getPaddingTop();
        int pb = tv.getPaddingBottom();
        int iw = Math.max(8, tv.getWidth() - pl - tv.getPaddingRight());
        CharSequence hint = tv.getHint();
        if (hint != null && hint.length() > 0) {
            iw = Math.max(16, Math.min(iw, (int) Math.ceil(tv.getPaint().measureText(hint.toString()))));
        }
        return new int[]{ox + pl, oy + pt, ox + pl + iw, oy + tv.getHeight() - pb};
    }

    /** 把控件底（含 selector 当前态）画进小位图取中心像素，画完恢复 bounds，不碰 View padding。 */
    private static int centerFillColor(Drawable bg) {
        if (bg == null) {
            return 0;
        }
        Drawable target = bg.getCurrent() != null ? bg.getCurrent() : bg;
        Rect old = new Rect(target.getBounds());
        Bitmap bmp = Bitmap.createBitmap(SAMPLE_EDGE, SAMPLE_EDGE, Bitmap.Config.ARGB_8888);
        try {
            target.setBounds(0, 0, SAMPLE_EDGE, SAMPLE_EDGE);
            target.draw(new Canvas(bmp));
            return bmp.getPixel(SAMPLE_EDGE / 2, SAMPLE_EDGE / 2);
        } catch (RuntimeException ignored) {
            return 0;
        } finally {
            target.setBounds(old);
            bmp.recycle();
        }
    }

    /** 已含毛玻璃折射位移、顶高光余量的保守面亮度：恒留在黑白交叉点对应侧。 */
    private static double safeSurface(double worst, boolean night) {
        if (Double.isNaN(worst)) {
            worst = night ? 0.115 : 0.25;
        }
        return night ? Math.min(0.175, worst + 0.035) : Math.max(0.185, worst - 0.035);
    }

    private static int inkForSurface(double surface, boolean primaryRole, TextView tv) {
        Resources res = tv.getResources();
        int[] prim = GlassTextInk.primaryCandidates(res);
        int[] muted = GlassTextInk.mutedCandidates(res);
        return primaryRole
                ? GlassTextInk.inkForSurface(surface, prim[0], prim[1])
                : GlassTextInk.mutedInkForSurface(surface, muted[0], muted[1], prim[0], prim[1]);
    }

    /**
     * 行/歌词卡压面：贴壁纸明暗自适应加厚。
     *
     * <p>雾层下限取 MAIN 玻璃令牌的 {@link GlassArea#fillAlpha}（日/夜各一值），
     * 与全站卡片同一支底；不加厚时不透出令牌本身的 alpha，所以行能透出壁纸明暗。
     */
    private static AdaptiveFrostedTintDrawable newTint(Resources res,
            WallpaperRegionDrawable region, boolean night, float radius, int baseAlpha) {
        int mode = night ? 1 : 0;
        int tintColor = GlassArea.fillColor(res, GlassArea.MAIN, mode, 255);
        int edgeColor = GlassArea.edgeColor(res, GlassArea.MAIN, mode);
        // 色值取 MAIN 玻璃底令牌，edgeWidth=0 边线仍由玻璃自带层画；baseAlpha 只作雾层下限。
        return new AdaptiveFrostedTintDrawable(
                region, tintColor, baseAlpha, night, radius, 0, edgeColor);
    }

    /** 只使用 API 1 的 LayerDrawable 方法重建层数组（API 23 的 insert/setDrawable 不可用）。 */
    private static LayerDrawable withTintLayer(LayerDrawable old, AdaptiveFrostedTintDrawable tint) {
        List<Drawable> kept = new ArrayList<Drawable>();
        for (int i = 0; i < old.getNumberOfLayers(); i++) {
            Drawable layer = old.getDrawable(i);
            if (!(layer instanceof AdaptiveFrostedTintDrawable)) {
                kept.add(layer);
            }
        }
        int size = kept.size();
        int fillIdx = size == 0 ? 0 : Math.max(0, Math.min(size - 1, size - 4));
        kept.add(size == 0 ? 0 : fillIdx + 1, tint);
        LayerDrawable next = new LayerDrawable(kept.toArray(new Drawable[kept.size()]));
        next.setBounds(old.getBounds());
        next.setCallback(old.getCallback());
        return next;
    }

    private static boolean hasLayer(LayerDrawable host, AdaptiveFrostedTintDrawable tint) {
        for (int i = 0; i < host.getNumberOfLayers(); i++) {
            if (host.getDrawable(i) == tint) {
                return true;
            }
        }
        return false;
    }

    private static void fillRef(Ref ref, View view, AdaptiveFrostedTintDrawable tint, boolean night) {
        int[] b = viewBoundsOnScreen(view);
        ref.tint = tint;
        ref.ownerBg = view.getBackground();
        ref.blur = WallpaperBlur.current();
        ref.mode = night ? 1 : 0;
        ref.left = b[0];
        ref.top = b[1];
        ref.width = b[2] - b[0];
        ref.height = b[3] - b[1];
    }

    private static int[] viewBoundsOnScreen(View view) {
        int[] pos = new int[2];
        view.getLocationOnScreen(pos);
        int left = pos[0] - Math.round(view.getTranslationX());
        int top = pos[1] - Math.round(view.getTranslationY());
        return new int[]{left, top, left + view.getWidth(), top + view.getHeight()};
    }

    private static WallpaperRegionDrawable regionFor(View view) {
        int[] b = viewBoundsOnScreen(view);
        Resources res = view.getResources();
        int vw = WallpaperBlur.viewportWidth();
        int vh = WallpaperBlur.viewportHeight();
        if (vw <= 0 || vh <= 0) {
            vw = res.getDisplayMetrics().widthPixels;
            vh = res.getDisplayMetrics().heightPixels;
        }
        Drawable d = WallpaperBlur.region(vw, vh, b[0], b[1], b[2], b[3]);
        return d instanceof WallpaperRegionDrawable ? (WallpaperRegionDrawable) d : null;
    }
}
