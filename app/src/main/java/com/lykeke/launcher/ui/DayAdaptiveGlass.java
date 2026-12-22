package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.InkOnBackdrop;

/**
 *
 * <p><b>职责</b>：日档下去掉不透明纯白底，铺 {@link CardGlassBackdrop#plate}
 * （MAIN 上限 {@code 0x40} + 模糊壁纸 + 真位移折射 + 1dp 发丝边 + 顶高光，保住内边距），
 * 并按实测玻璃面亮度为直接压在玻璃上的文字选墨色；夜间档交还
 * {@link PagePanelStyle#applyOpaqueGlassPanel(View, boolean)}。
 *
 * <p><b>零新增色值</b>：候选墨色全部来自既有令牌，玻璃值全部经 {@link GlassArea} 取。
 *
 * <p><b>分层</b>：只 import {@code android.*}、{@code androidx.core.content} 与本包 /
 * {@code daynight} 包的类，不碰 {@code domain} / {@code data} / {@code net}。
 */
public final class DayAdaptiveGlass {

    private static final int OPAQUE_ALPHA_THRESHOLD = 128;

    private DayAdaptiveGlass() {
    }

    /**
     * 按日夜档铺面板底并在日档刷新自适应墨色。
     *
     * @param panel 面板容器；为 null 时忽略
     * @param night true 表示夜间档
     */
    public static void apply(View panel, boolean night) {
        if (panel == null) {
            return;
        }
        if (night) {
            PagePanelStyle.applyOpaqueGlassPanel(panel, true);
            return;
        }
        applyDay(panel);
    }

    /**
     * 日档下对目标面板铺半透液态玻璃并按实测面亮度刷新自适应墨色。
     *
     * <p>未测量（宽高为 0）时挂一次性布局监听，布局就绪且仍为日档时落定底与墨色。
     *
     * @param panel 面板容器；为 null 时忽略
     */
    public static void applyDay(final View panel) {
        if (panel == null || panel.getContext() == null) {
            return;
        }
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
        if (panel.getWidth() <= 0 || panel.getHeight() <= 0) {
            waitForLayoutAndApply(panel);
            return;
        }
        applyDaySurface(panel);
        applyInk(panel);
    }

    /**
     * 对直接压在日档玻璃上的视图子树刷新自适应墨色；自带实底的控件原样保留。
     *
     * @param root 面板或局部子树根；为 null 时忽略
     */
    public static void applyInk(View root) {
        if (root == null || root.getContext() == null) {
            return;
        }
        Resources res = root.getResources();
        int[] layers = dayGlassLayers(res);
        int[] primary = GlassTextInk.primaryCandidates(res);
        tintTree(root, root, layers, primary);
    }

    /**
     * 为动态复用项（如网格单元）在日档下延迟刷新自适应墨色。
     *
     * @param text 目标文本；为 null 时忽略
     */
    public static void applyAdaptiveTextLater(final TextView text) {
        if (text == null) {
            return;
        }
        if (text.getWidth() > 0 && text.getHeight() > 0 && text.getWindowToken() != null) {
            applySingleText(text);
            return;
        }
        text.post(new Runnable() {
            @Override
            public void run() {
                if (!PageNightMode.isNight() && text.getWidth() > 0 && text.getHeight() > 0) {
                    applySingleText(text);
                }
            }
        });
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
                    applyDaySurface(panel);
                    applyInk(panel);
                }
            }
        });
    }

    static void applyDaySurface(View panel) {
        Resources res = panel.getResources();
        int fill = GlassArea.fillColor(res, GlassArea.MAIN, 0, GlassArea.MAX_FILL_ALPHA);
        Drawable plate = CardGlassBackdrop.plate(res, false, fill,
                dayBaseFor(panel), GlassArea.MAIN);
        int left = panel.getPaddingLeft();
        int top = panel.getPaddingTop();
        int right = panel.getPaddingRight();
        int bottom = panel.getPaddingBottom();
        panel.setBackground(plate);
        panel.setAlpha(1f);
        if (left != 0 || top != 0 || right != 0 || bottom != 0) {
            panel.setPadding(left, top, right, bottom);
        }
        panel.setTag(R.id.tag_owns_background, Boolean.TRUE);
    }

    private static Drawable dayBaseFor(View panel) {
        int w = panel.getWidth();
        int h = panel.getHeight();
        if (w <= 0 || h <= 0) {
            return null;
        }
        int[] viewport = BackdropLuminance.viewportOf(panel.getResources());
        if (w >= viewport[0] && h >= viewport[1]) {
            return PageGlassSurface.blurredBaseFor(panel);
        }
        int[] origin = new int[2];
        panel.getLocationOnScreen(origin);
        int left = origin[0] - Math.round(panel.getTranslationX());
        int top = origin[1] - Math.round(panel.getTranslationY());
        return WallpaperBlur.region(viewport[0], viewport[1], left, top, left + w, top + h);
    }

    private static void tintTree(View root, View view, int[] layers, int[] primary) {
        if (view != root && hasOwnOpaqueSurface(view)) {
            return;
        }
        if (view instanceof TextView) {
            applyTextColor((TextView) view, layers, primary);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintTree(root, group.getChildAt(i), layers, primary);
            }
        }
    }

    private static boolean hasOwnOpaqueSurface(View view) {
        if (view instanceof EditText || view instanceof Spinner) {
            return true;
        }
        Drawable bg = view.getBackground();
        if (bg == null) {
            return false;
        }
        int rendered = InputFillTokens.renderedColor(bg);
        return ((rendered >>> 24) & 0xFF) >= OPAQUE_ALPHA_THRESHOLD;
    }

    private static void applySingleText(TextView text) {
        Resources res = text.getResources();
        applyTextColor(text, dayGlassLayers(res), GlassTextInk.primaryCandidates(res));
    }

    private static void applyTextColor(TextView text, int[] layers, int[] primary) {
        Context context = text.getContext();
        int current = text.getCurrentTextColor();
        int role = resolveRole(context, current);
        if (role == PageTextPalette.ROLE_PRIMARY
                || role == PageTextPalette.ROLE_SECONDARY
                || role == PageTextPalette.ROLE_MUTED) {
            text.setTextColor(GlassTextInk.primaryOnGlass(
                    text, false, primary[0], primary[1], layers, text));
        } else {
            ensureSemanticContrast(text, current, role, layers, primary);
        }
    }

    private static int resolveRole(Context context, int color) {
        PageTextPalette.Palette palette = PageTextPalette.Palette.from(context);
        int role = palette != null ? palette.roleOf(color) : -1;
        if (role >= 0 || context == null) {
            return role;
        }
        if (matches(context, color, R.color.sg_text_primary_day, R.color.sg_text_primary_night)) {
            return PageTextPalette.ROLE_PRIMARY;
        }
        if (matches(context, color, R.color.sg_text_secondary_day, R.color.sg_text_secondary_night)) {
            return PageTextPalette.ROLE_SECONDARY;
        }
        if (matches(context, color, R.color.sg_text_muted_day, R.color.sg_text_muted_night)) {
            return PageTextPalette.ROLE_MUTED;
        }
        return -1;
    }

    private static boolean matches(Context context, int color, int dayRes, int nightRes) {
        return color == ContextCompat.getColor(context, dayRes)
                || color == ContextCompat.getColor(context, nightRes);
    }

    private static void ensureSemanticContrast(TextView text, int current, int role,
                                               int[] layers, int[] primary) {
        double surface = GlassTextInk.surfaceOf(text, false, layers, text);
        if (Double.isNaN(surface)) {
            return;
        }
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(current), surface);
        if (ratio >= GlassTextInk.SECONDARY_MIN_RATIO) {
            return;
        }
        Context context = text.getContext();
        int candidate = alternateSemantic(context, current, role);
        if (candidate != current) {
            double altRatio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(candidate), surface);
            if (altRatio >= GlassTextInk.SECONDARY_MIN_RATIO) {
                text.setTextColor(candidate);
                return;
            }
        }
        text.setTextColor(GlassTextInk.inkForSurface(surface, primary[0], primary[1]));
    }

    private static int alternateSemantic(Context context, int current, int role) {
        if (context == null) {
            return current;
        }
        if (role == PageTextPalette.ROLE_ACCENT) {
            return flipPair(context, current, R.color.accent_day, R.color.accent);
        }
        if (role == PageTextPalette.ROLE_WARN) {
            return flipPair(context, current, R.color.warn_day, R.color.warn);
        }
        return flipPair(context, current, R.color.accent_blue_day, R.color.dock_accent);
    }

    private static int flipPair(Context context, int current, int dayRes, int nightRes) {
        int dayColor = ContextCompat.getColor(context, dayRes);
        int nightColor = ContextCompat.getColor(context, nightRes);
        if (current == dayColor) {
            return nightColor;
        }
        return current == nightColor ? dayColor : current;
    }

    private static int[] dayGlassLayers(Resources res) {
        return new int[]{GlassArea.fillColor(res, GlassArea.MAIN, 0, GlassArea.MAX_FILL_ALPHA)};
    }
}
