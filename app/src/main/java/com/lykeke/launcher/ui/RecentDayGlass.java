package com.lykeke.launcher.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import com.lykeke.launcher.R;

/**
 *
 * <p>日夜两档统一对分段容器与三态块走 {@link LocalTextBackdrop#applyFrostedGlass}，
 * 去掉不透明规范底与死黑块，并为动态任务行按钮提供同极性高对比墨色与焦点底。
 */
final class RecentDayGlass {

    private RecentDayGlass() {
    }

    /** 为最近任务页两段容器与三态块铺局部自适应磨砂（保留既有内边距与段间距）。 */
    static void applySections(View page, boolean night, ViewGroup listBox, View stateBox) {
        if (page == null) {
            return;
        }
        applySection(page.findViewById(R.id.recent_section_list), night, true);
        applySection(page.findViewById(R.id.recent_section_actions), night, false);
        if (stateBox != null) {
            PageTextPalette.apply(stateBox, night);
            LocalTextBackdrop.applyFrostedGlass(stateBox, night, false, null);
        }
        applyListRowsInk(listBox, night);
    }

    private static void applySection(View section, boolean night, boolean first) {
        if (section == null) {
            return;
        }
        int pad = PagePanelStyle.panelPaddingPx(section.getResources());
        section.setPadding(pad, pad, pad, pad);
        PagePanelStyle.applySectionGap(section, first);
        PageTextPalette.apply(section, night);
        LocalTextBackdrop.applyFrostedGlass(section, night, false, null);
    }

    /** 刷新动态任务行按钮的焦点底与同极性主文字墨色（常态透明直接坐磨砂面）。 */
    static void applyListRowsInk(ViewGroup listBox, boolean night) {
        if (listBox == null) {
            return;
        }
        int ink = SoftGlassScheme.color(listBox.getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0);
        int bgRes = night ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector;
        for (int i = 0; i < listBox.getChildCount(); i++) {
            View child = listBox.getChildAt(i);
            if (child instanceof Button) {
                int pl = child.getPaddingLeft();
                int pt = child.getPaddingTop();
                int pr = child.getPaddingRight();
                int pb = child.getPaddingBottom();
                child.setBackgroundResource(bgRes);
                child.setPadding(pl, pt, pr, pb);
                ((Button) child).setTextColor(ink);
            }
        }
    }
}
