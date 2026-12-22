package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.WallpaperBlur;

/**
 * 音乐域列表行 / 子页 / 弹层通用的液态玻璃自适应墨色助手（UI 表现层）。
 *
 * <p>集中处理行底（{@code bg_music_library_row_*}）及子页控件的实测面亮度采样与
 * 对比度升级，避免在曲库行、收藏/歌单/队列/详情页、搜索页、标签页与投屏浮层各自复制一套逻辑。
 */
final class MusicGlassInk {

    /** 自绘图标染色接口。 */
    interface AdaptiveGlyph {
        void setAdaptiveColor(int color);
    }

    private MusicGlassInk() {
    }

    /** 按壁纸实测亮度刷新子树墨色；视图尚未量出尺寸时等布局回来后再刷。 */
    static void adapt(final View root, final boolean night) {
        adapt(root, night, false, 0);
    }

    /**
     * 按壁纸实测亮度<b>中位数</b>刷新子树墨色；{@code minSpanDp > 0} 时为极窄字形补齐最小邻域，
     * 避免单竖笔（如 {@code I}）或窄亮边把挑色拉偏。
     */
    static void adaptMedian(final View root, final boolean night, final int minSpanDp) {
        adapt(root, night, true, minSpanDp);
    }

    private static void adapt(final View root, final boolean night,
                              final boolean useMedian, final int minSpanDp) {
        if (root == null || root.getContext() == null || WallpaperBlur.current() == null) {
            return;
        }
        if (allLaidOut(root)) {
            adaptTree(root, root, night, useMedian, minSpanDp);
            return;
        }
        if (root.getWindowToken() != null && root.getWidth() > 0) {
            root.post(new Runnable() {
                @Override
                public void run() {
                    if (allLaidOut(root)) {
                        adaptTree(root, root, PageNightMode.isNight(), useMedian, minSpanDp);
                    } else {
                        scheduleLayout(root, useMedian, minSpanDp);
                    }
                }
            });
            return;
        }
        scheduleLayout(root, useMedian, minSpanDp);
    }

    private static void scheduleLayout(final View root,
                                       final boolean useMedian, final int minSpanDp) {
        Object existing = root.getTag(R.id.tag_blur_ink_listener);
        if (existing instanceof View.OnLayoutChangeListener) {
            root.removeOnLayoutChangeListener((View.OnLayoutChangeListener) existing);
        }
        View.OnLayoutChangeListener hook = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if (!allLaidOut(v)) {
                    return;
                }
                v.removeOnLayoutChangeListener(this);
                v.setTag(R.id.tag_blur_ink_listener, null);
                adaptTree(v, v, PageNightMode.isNight(), useMedian, minSpanDp);
            }
        };
        root.setTag(R.id.tag_blur_ink_listener, hook);
        root.addOnLayoutChangeListener(hook);
    }

    private static boolean allLaidOut(View root) {
        if (root.getWidth() <= 0 || root.getHeight() <= 0 || root.getWindowToken() == null) {
            return false;
        }
        return checkLeavesLaidOut(root);
    }

    private static boolean checkLeavesLaidOut(View node) {
        if (node.getVisibility() != View.VISIBLE) {
            return true;
        }
        if (node instanceof TextView || node instanceof AdaptiveGlyph
                || node instanceof MusicLibraryGlyphView) {
            return node.getWidth() > 0 && node.getHeight() > 0;
        }
        if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (!checkLeavesLaidOut(group.getChildAt(i))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void adaptTree(View node, View root, boolean night,
                                  boolean useMedian, int minSpanDp) {
        if (node == null || node.getVisibility() != View.VISIBLE) {
            return;
        }
        if (node instanceof AdaptiveGlyph) {
            ((AdaptiveGlyph) node).setAdaptiveColor(
                    primaryColor(node, root, night, null, useMedian, minSpanDp));
            return;
        }
        if (node instanceof MusicLibraryGlyphView) {
            ((MusicLibraryGlyphView) node).setColor(
                    primaryColor(node, root, night, null, useMedian, minSpanDp));
            return;
        }
        if (node instanceof TextView) {
            recolorText((TextView) node, root, night, useMedian, minSpanDp);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                adaptTree(group.getChildAt(i), root, night, useMedian, minSpanDp);
            }
        }
    }

    private static void recolorText(TextView tv, View root, boolean night,
                                    boolean useMedian, int minSpanDp) {
        if (Boolean.TRUE.equals(tv.getTag(R.id.tag_owns_background))) {
            return;
        }
        Resources res = tv.getResources();
        int role = roleOf(res, tv.getCurrentTextColor());
        int[] layers = layersFor(tv, root, res, night);
        int[] primary = GlassTextInk.primaryCandidates(res);
        int ink = pickInk(tv, night, res, role, layers, primary, useMedian, minSpanDp);
        if (ink != 0) {
            tv.setTextColor(ink);
        }
        if (tv instanceof EditText) {
            ((EditText) tv).setHintTextColor(
                    mutedInk(tv, night, res, layers, primary, useMedian, minSpanDp));
        }
    }

    private static int[] layersFor(View leaf, View root, Resources res, boolean night) {
        int mode = night ? 1 : 0;
        int main = GlassArea.fillOf(res, GlassArea.MAIN, mode);
        int count = countCompactSurfaces(leaf, root);
        if (count == 0) {
            return new int[]{main};
        }
        int nav = GlassArea.fillOf(res, GlassArea.NAV, mode);
        int[] layers = new int[1 + count];
        layers[0] = main;
        for (int i = 1; i <= count; i++) {
            layers[i] = nav;
        }
        return layers;
    }

    private static int countCompactSurfaces(View leaf, View root) {
        float density = leaf.getResources().getDisplayMetrics().density;
        int maxH = Math.round(160f * density);
        int count = 0;
        View cur = leaf;
        while (cur != null && count < 3) {
            boolean isLargeRoot = cur == root && cur.getHeight() > maxH;
            if (!isLargeRoot && cur.getBackground() != null
                    && cur.getHeight() > 0 && cur.getHeight() <= maxH) {
                count++;
            }
            if (cur == root) {
                break;
            }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return count;
    }

    private static int roleOf(Resources res, int color) {
        if (sameRole(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, color)) {
            return 0;
        }
        if (sameRole(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, color)) {
            return 1;
        }
        if (sameRole(res, SoftGlassScheme.ROLE_TEXT_MUTED, color)) {
            return 2;
        }
        return -1;
    }

    private static boolean sameRole(Resources res, int role, int color) {
        return color == SoftGlassScheme.color(res, role, 0)
                || color == SoftGlassScheme.color(res, role, 1);
    }

    private static int pickInk(TextView tv, boolean night, Resources res, int role,
                               int[] layers, int[] primary, boolean useMedian, int minSpanDp) {
        if (role == 0 || role == 1 || (role < 0 && tv instanceof Button)) {
            if (!useMedian) {
                return GlassTextInk.primaryOnGlass(tv, night, primary[0], primary[1], layers, tv);
            }
            double surface = medianSurface(tv, layers, tv, minSpanDp);
            return Double.isNaN(surface) ? (night ? primary[1] : primary[0])
                    : GlassTextInk.inkForSurface(surface, primary[0], primary[1]);
        }
        if (role == 2) {
            return mutedInk(tv, night, res, layers, primary, useMedian, minSpanDp);
        }
        return BlurGlassPanel.contrastSafeColor(tv, tv, night, tv.getCurrentTextColor());
    }

    private static int mutedInk(TextView tv, boolean night, Resources res,
                                int[] layers, int[] primary, boolean useMedian, int minSpanDp) {
        int[] muted = GlassTextInk.mutedCandidates(res);
        if (!useMedian) {
            return GlassTextInk.mutedInkOnGlass(
                    tv, night, muted[0], muted[1], primary[0], primary[1], layers, tv);
        }
        double surface = medianSurface(tv, layers, tv, minSpanDp);
        return Double.isNaN(surface) ? (night ? muted[1] : muted[0])
                : GlassTextInk.mutedInkForSurface(
                        surface, muted[0], muted[1], primary[0], primary[1]);
    }

    private static int primaryColor(View view, View root, boolean night, TextView tv,
                                    boolean useMedian, int minSpanDp) {
        Resources res = view.getResources();
        int[] layers = layersFor(view, root, res, night);
        int[] primary = GlassTextInk.primaryCandidates(res);
        if (!useMedian) {
            return GlassTextInk.primaryOnGlass(view, night, primary[0], primary[1], layers, tv);
        }
        double surface = medianSurface(view, layers, tv, minSpanDp);
        return Double.isNaN(surface) ? (night ? primary[1] : primary[0])
                : GlassTextInk.inkForSurface(surface, primary[0], primary[1]);
    }

    private static double medianSurface(View view, int[] layers, TextView tv, int minSpanDp) {
        return BackdropLuminance.medianStackedSurfaceOf(
                view, layers, paddedTextRect(view, tv, minSpanDp));
    }

    private static int[] paddedTextRect(View view, TextView tv, int minSpanDp) {
        if (tv == null) {
            return null;
        }
        int[] rect = GlassTextInk.textRectOf(tv);
        if (rect == null || minSpanDp <= 0) {
            return rect;
        }
        int minPx = Math.round(minSpanDp * view.getResources().getDisplayMetrics().density);
        int cx = (rect[0] + rect[2]) / 2;
        int cy = (rect[1] + rect[3]) / 2;
        int halfW = Math.max((rect[2] - rect[0]) / 2, minPx / 2);
        int halfH = Math.max((rect[3] - rect[1]) / 2, minPx / 2);
        int[] pos = new int[2];
        view.getLocationOnScreen(pos);
        int left = Math.max(pos[0], cx - halfW);
        int top = Math.max(pos[1], cy - halfH);
        int right = Math.min(pos[0] + view.getWidth(), cx + halfW);
        int bottom = Math.min(pos[1] + view.getHeight(), cy + halfH);
        return right > left && bottom > top ? new int[]{left, top, right, bottom} : rect;
    }
}
