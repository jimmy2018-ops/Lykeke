package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.Typeface;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么需要它</b>：全屏设置页挂上 {@link PageGlassBinder#withFrostedGlass()} 后，
 * 页内若仍保留 {@link PagePanelStyle#applySection} 铺出的 {@code bg_page_panel_*}
 * （70% 实心白底）、{@code @drawable/input}（深色硬条）与 {@code @drawable/btn_primary}
 * （纯绿硬条），整页会呈现出「白块卡片 + 黑/绿硬条按钮」的割裂感。
 * 本类把三类控件统一收口到同一套近透明自适应玻璃材质（零新增色值、保留 padding 与焦点框）。
 *
 * <p><b>分层</b>：只 import {@code android.*}、{@link R} 与本包视图工具，不碰 domain / data / net。
 */
public final class FrostedPageChrome {

    private FrostedPageChrome() {
    }

    /** 将 {@code applySection} 留下的高不透明段卡底替换为近透明玻璃面，保留内边距与焦点可透性。 */
    public static void applySectionGlass(View section, boolean night) {
        if (section == null || section.getContext() == null) {
            return;
        }
        Resources res = section.getResources();
        int pl = section.getPaddingLeft();
        int pt = section.getPaddingTop();
        int pr = section.getPaddingRight();
        int pb = section.getPaddingBottom();
        int fill = GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0);
        section.setBackground(CardGlassBackdrop.plate(res, night, fill, null, GlassArea.MAIN));
        section.setPadding(pl, pt, pr, pb);
        section.setAlpha(1f);
    }

    /** 批量把一组段卡替换为近透明玻璃面。 */
    public static void applySectionsGlass(View root, boolean night, int... sectionIds) {
        if (root == null || sectionIds == null) {
            return;
        }
        for (int id : sectionIds) {
            applySectionGlass(root.findViewById(id), night);
        }
    }

    /** 将普通 / 主操作 / 选中态按钮统一切到近透明玻璃选择器，保留内边距。 */
    public static void styleGlassButton(View button, boolean night, boolean primaryOrSelected) {
        if (button == null || button.getContext() == null) {
            return;
        }
        int pl = button.getPaddingLeft();
        int pt = button.getPaddingTop();
        int pr = button.getPaddingRight();
        int pb = button.getPaddingBottom();
        int bgRes = primaryOrSelected
                ? (night ? R.drawable.bg_music_sources_selected_night
                        : R.drawable.bg_music_sources_selected_day)
                : (night ? R.drawable.bg_music_library_row_night
                        : R.drawable.bg_music_library_row_day);
        button.setBackgroundResource(bgRes);
        button.setPadding(pl, pt, pr, pb);
        if (button instanceof TextView) {
            applyGlassButtonInk((TextView) button, night, primaryOrSelected);
        }
    }

    /** 玻璃按钮按当前或布局后窗口位置自适应挑黑/白墨色（建钮早于首帧布局时挂单次监听补刷）。 */
    private static void applyGlassButtonInk(TextView tv, boolean night,
                                            boolean primaryOrSelected) {
        clearPendingInkHook(tv);
        Resources res = tv.getResources();
        int mode = night ? 1 : 0;
        int ink = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        if (WallpaperBlur.current() != null
                && !Boolean.TRUE.equals(tv.getTag(R.id.tag_owns_background))) {
            if (tv.getWidth() > 0 && tv.getWindowToken() != null) {
                int[] layers = primaryOrSelected
                        ? new int[]{GlassArea.fillOf(res, GlassArea.MAIN, mode),
                                GlassTextInk.inkLayer(res, night)}
                        : GlassTextInk.glassLayers(res, night, GlassArea.MAIN, GlassArea.NAV);
                int[] primary = GlassTextInk.primaryCandidates(res);
                ink = GlassTextInk.primaryOnGlass(
                        tv, night, primary[0], primary[1], layers, tv);
            } else {
                scheduleGlassButtonInk(tv, primaryOrSelected);
            }
        }
        tv.setTextColor(ink);
        tv.setTypeface(primaryOrSelected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private static void clearPendingInkHook(View view) {
        Object existing = view.getTag(R.id.tag_blur_ink_listener);
        if (existing instanceof View.OnLayoutChangeListener) {
            view.removeOnLayoutChangeListener((View.OnLayoutChangeListener) existing);
            view.setTag(R.id.tag_blur_ink_listener, null);
        }
    }

    private static void scheduleGlassButtonInk(final TextView tv,
                                               final boolean primaryOrSelected) {
        View.OnLayoutChangeListener hook = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if (v.getWidth() <= 0 || v.getWindowToken() == null) {
                    return;
                }
                clearPendingInkHook(v);
                applyGlassButtonInk(tv, PageNightMode.isNight(), primaryOrSelected);
            }
        };
        tv.setTag(R.id.tag_blur_ink_listener, hook);
        tv.addOnLayoutChangeListener(hook);
    }

    /** 批量把一组常规按钮统一切到近透明玻璃选择器。 */
    public static void styleGlassButtons(View root, boolean night, int... buttonIds) {
        if (root == null || buttonIds == null) {
            return;
        }
        for (int id : buttonIds) {
            styleGlassButton(root.findViewById(id), night, false);
        }
    }

    /** 将输入框统一切到近透明玻璃底与自适应高对比主/次字色，保留内边距。 */
    public static void styleGlassInput(EditText field, boolean night) {
        if (field == null || field.getContext() == null) {
            return;
        }
        int pl = field.getPaddingLeft();
        int pt = field.getPaddingTop();
        int pr = field.getPaddingRight();
        int pb = field.getPaddingBottom();
        field.setBackgroundResource(night ? R.drawable.bg_music_sources_input_night
                : R.drawable.bg_music_sources_input_day);
        field.setPadding(pl, pt, pr, pb);
        int mode = night ? 1 : 0;
        Resources res = field.getResources();
        field.setTextColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        field.setHintTextColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
    }

    /** 批量把一组输入框切到近透明玻璃底。 */
    public static void styleGlassInputs(View root, boolean night, int... inputIds) {
        if (root == null || inputIds == null) {
            return;
        }
        for (int id : inputIds) {
            View v = root.findViewById(id);
            if (v instanceof EditText) {
                styleGlassInput((EditText) v, night);
            }
        }
    }

    /** 段卡改为近透明后，在整页已挂磨砂时补刷一遍段内文字的局部自适应墨色。 */
    public static void refreshFrostedTree(View page, boolean night) {
        if (page != null && BlurGlassPanel.hasFrostedBackground(page)) {
            BlurGlassPanel.applyFrostedInk(page, night);
        }
    }
}
