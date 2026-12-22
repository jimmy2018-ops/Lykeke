package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;

/**
 *
 * <p>玻璃边框与底色统一经 {@link GlassArea} 取值，不直接引用 {@code sg_*_glass/edge_*}，
 * 符合 {@code check_glass_areas} 与 {@code 界面规范.md} §18.3。
 */
final class AmbientLightChrome {

    interface ZoneClickListener {
        void onZoneSelected(AmbientZoneId zone);
    }

    private AmbientLightChrome() {
    }

    static void applyChromeTheme(AmbientLightPage page, View rightWorkbench,
                                 View bottomBar, View channelBadgeBox,
                                 Button btnDetailAction, View detailDivider,
                                 View navMaster, View barMaster,
                                 View navMusicSync, View barMusicSync,
                                 LinearLayout zonesContainer, AmbientLightUiState state) {
        if (page == null || page.getContext() == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        int mode = PageNightMode.mode();
        FrostedPageChrome.applySectionGlass(rightWorkbench, night);
        FrostedPageChrome.applySectionsGlass(page, night,
                R.id.ambient_card_observed, R.id.ambient_card_prefs);
        FrostedPageChrome.refreshFrostedTree(page, night);
        applyBarAndBadgeChrome(page.getResources(), bottomBar, channelBadgeBox, night, mode);
        applyActionButtonsChrome(page, btnDetailAction, night, mode);
        applyLeftSelectionChrome(page, navMaster, barMaster, navMusicSync, barMusicSync,
                zonesContainer, state.selectedKey(), night);
        if (detailDivider != null) {
            detailDivider.setBackgroundColor(page.getResources().getColor(
                    night ? R.color.sg_divider_night : R.color.sg_divider_day));
        }
    }

    private static void applyBarAndBadgeChrome(Resources res, View bottomBar,
                                               View channelBadgeBox, boolean night, int mode) {
        if (bottomBar != null) {
            int pl = bottomBar.getPaddingLeft();
            int pt = bottomBar.getPaddingTop();
            int pr = bottomBar.getPaddingRight();
            int pb = bottomBar.getPaddingBottom();
            bottomBar.setBackground(CardGlassBackdrop.plate(
                    res, night, GlassArea.fillOf(res, GlassArea.NAV, mode), null, GlassArea.NAV));
            bottomBar.setPadding(pl, pt, pr, pb);
        }
        if (channelBadgeBox != null) {
            int pl = channelBadgeBox.getPaddingLeft();
            int pt = channelBadgeBox.getPaddingTop();
            int pr = channelBadgeBox.getPaddingRight();
            int pb = channelBadgeBox.getPaddingBottom();
            channelBadgeBox.setBackgroundResource(night
                    ? R.drawable.bg_music_sources_selected_night
                    : R.drawable.bg_music_sources_selected_day);
            channelBadgeBox.setPadding(pl, pt, pr, pb);
        }
    }

    private static void applyActionButtonsChrome(AmbientLightPage page, Button btnDetailAction,
                                                 boolean night, int mode) {
        FrostedPageChrome.styleGlassButtons(page, night,
                R.id.btn_ambient_refresh, R.id.btn_ambient_close);
        if (btnDetailAction == null) {
            return;
        }
        Resources res = page.getResources();
        int pl = btnDetailAction.getPaddingLeft();
        int pt = btnDetailAction.getPaddingTop();
        int pr = btnDetailAction.getPaddingRight();
        int pb = btnDetailAction.getPaddingBottom();
        GradientDrawable border = new GradientDrawable();
        border.setShape(GradientDrawable.RECTANGLE);
        border.setColor(Color.TRANSPARENT);
        border.setStroke(res.getDimensionPixelSize(R.dimen.glass_edge_width),
                GlassArea.edgeColor(res, GlassArea.MAIN, mode));
        border.setCornerRadius(res.getDimension(R.dimen.badge_capsule_radius));
        btnDetailAction.setBackground(border);
        btnDetailAction.setPadding(pl, pt, pr, pb);
        btnDetailAction.setTextColor(res.getColor(
                night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day));
        btnDetailAction.setAlpha(AmbientLightUiState.DISABLED_ALPHA);
    }

    private static void applyLeftSelectionChrome(AmbientLightPage page, View navMaster,
                                                 View barMaster, View navMusicSync,
                                                 View barMusicSync, LinearLayout zonesContainer,
                                                 String selectedKey, boolean night) {
        styleNavRow(page.getResources(), navMaster, barMaster,
                page.findViewById(R.id.tv_ambient_nav_master_title),
                AmbientLightUiState.KEY_MASTER.equals(selectedKey), night);
        styleNavRow(page.getResources(), navMusicSync, barMusicSync,
                page.findViewById(R.id.tv_ambient_nav_music_title),
                AmbientLightUiState.KEY_MUSIC_SYNC.equals(selectedKey), night);
        if (zonesContainer == null) {
            return;
        }
        for (int i = 0; i < zonesContainer.getChildCount(); i++) {
            View child = zonesContainer.getChildAt(i);
            if (child instanceof LinearLayout && child.getTag() instanceof String) {
                LinearLayout row = (LinearLayout) child;
                boolean selected = selectedKey.equals(child.getTag());
                styleNavRow(page.getResources(), row, row.getChildAt(0),
                        row.getChildAt(1), selected, night);
            }
        }
    }

    static int navRowBackgroundRes(boolean selected, boolean night) {
        if (selected) {
            return night ? R.drawable.bg_music_sources_selected_night
                    : R.drawable.bg_music_sources_selected_day;
        }
        return night ? R.drawable.bg_music_library_row_night
                : R.drawable.bg_music_library_row_day;
    }

    static int navRowHeightPx(Resources res) {
        int minPx = res.getDimensionPixelSize(R.dimen.page_row_height);
        int targetPx = (int) (56f * res.getDisplayMetrics().density + 0.5f);
        return Math.max(minPx, targetPx);
    }

    private static void styleNavRow(Resources res, View row, View bar, View label,
                                    boolean selected, boolean night) {
        if (row == null) {
            return;
        }
        int pl = row.getPaddingLeft();
        int pt = row.getPaddingTop();
        int pr = row.getPaddingRight();
        int pb = row.getPaddingBottom();
        row.setMinimumHeight(res.getDimensionPixelSize(R.dimen.page_row_height));
        row.setBackgroundResource(navRowBackgroundRes(selected, night));
        row.setPadding(pl, pt, pr, pb);
        if (bar != null) {
            bar.setBackgroundColor(selected
                    ? res.getColor(night ? R.color.sg_accent_night : R.color.sg_accent_day)
                    : Color.TRANSPARENT);
        }
        if (label instanceof TextView) {
            TextView tv = (TextView) label;
            tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(res.getColor(
                    night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day));
        }
    }

    static void updateSubCardsLayout(LinearLayout cardsRow, View cardObserved,
                                     View cardsGap, View cardPrefs,
                                     boolean stack, int gapPx) {
        if (cardsRow == null || cardObserved == null || cardPrefs == null) {
            return;
        }
        cardsRow.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        updateSubCardParams(cardObserved, stack);
        updateSubCardParams(cardPrefs, stack);
        if (cardsGap != null) {
            updateSubCardGapParams(cardsGap, stack, gapPx);
        }
    }

    private static void updateSubCardParams(View card, boolean stack) {
        int width = stack ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
        float weight = stack ? 0f : 1f;
        ViewGroup.LayoutParams existing = card.getLayoutParams();
        if (existing instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) existing;
            llp.width = width;
            llp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            llp.weight = weight;
            return;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.weight = weight;
        card.setLayoutParams(lp);
    }

    private static void updateSubCardGapParams(View gap, boolean stack, int gapPx) {
        int width = stack ? ViewGroup.LayoutParams.MATCH_PARENT : gapPx;
        int height = stack ? gapPx : 1;
        ViewGroup.LayoutParams existing = gap.getLayoutParams();
        if (existing instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) existing;
            llp.width = width;
            llp.height = height;
            return;
        }
        gap.setLayoutParams(new LinearLayout.LayoutParams(width, height));
    }

    static View buildZoneRow(Context ctx, Resources res, final AmbientZoneId zone,
                             final ZoneClickListener listener) {
        int minHeightPx = res.getDimensionPixelSize(R.dimen.page_row_height);
        int heightPx = navRowHeightPx(res);
        int padH = res.getDimensionPixelSize(R.dimen.card_padding);
        int padV = res.getDimensionPixelSize(R.dimen.card_spacing);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(minHeightPx);
        row.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
        lp.topMargin = res.getDimensionPixelSize(R.dimen.page_row_gap);
        row.setLayoutParams(lp);
        row.setTag(AmbientLightUiState.KEY_ZONE_PREFIX + zone.key);
        row.setClickable(true);
        row.setFocusable(true);
        row.addView(buildZoneBar(ctx, res));
        row.addView(buildZoneLabel(ctx, res, zone.key));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onZoneSelected(zone);
                }
            }
        });
        return row;
    }

    private static View buildZoneBar(Context ctx, Resources res) {
        View bar = new View(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                res.getDimensionPixelSize(R.dimen.music_nav_bar_width),
                ViewGroup.LayoutParams.MATCH_PARENT);
        lp.rightMargin = res.getDimensionPixelSize(R.dimen.card_spacing);
        bar.setLayoutParams(lp);
        return bar;
    }

    private static TextView buildZoneLabel(Context ctx, Resources res, String key) {
        TextView tv = new TextView(ctx);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setSingleLine(true);
        tv.setText(key);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        return tv;
    }

    static void paintStatusDot(View dot, AmbientLightUiState.StatusTone tone) {
        if (dot == null || dot.getContext() == null) {
            return;
        }
        int colorRes;
        switch (tone) {
            case OK:
                colorRes = R.color.sg_status_ok;
                break;
            case WARN:
                colorRes = R.color.sg_status_warn;
                break;
            case DANGER:
                colorRes = R.color.sg_status_danger;
                break;
            case OFFLINE:
            default:
                colorRes = R.color.sg_status_offline;
                break;
        }
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(dot.getResources().getColor(colorRes));
        dot.setBackground(d);
    }
}
