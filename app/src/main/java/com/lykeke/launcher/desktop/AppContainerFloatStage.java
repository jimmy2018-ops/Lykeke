package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassCardLook;

import java.util.ArrayList;
import java.util.List;

/**
 * 「应用容器卡片」展开浮卡的内容舞台与底部页码条（UI 表现层）。
 *
 * <p>承载顶栏、分隔线、左右翻页槽、正常态 {@code 4 × 2} 疏排应用网格、加载态 {@code 4 × 2}
 * 骨架块、空态、错误态与纯黑白胶囊页码指示器；保持容器职责单一并满足单文件 ≤500 行门槛。
 */
final class AppContainerFloatStage {

    final FrameLayout stageFrame;
    final LinearLayout indicatorRow;
    final LinearLayout headerRow;
    final TextView titleView;
    final TextView countView;
    final LinearLayout collapseButton;
    final AppContainerGlyphs.GlyphView collapseGlyph;
    final TextView collapseLabel;
    final View dividerView;
    final FrameLayout prevButton;
    final AppContainerGlyphs.GlyphView prevGlyph;
    final FrameLayout nextButton;
    final AppContainerGlyphs.GlyphView nextGlyph;

    private final Context context;
    private final AppContainerGlyphs glyphs;
    private final LinearLayout gridContainer;
    private final LinearLayout skeletonContainer;
    private final LinearLayout statusContainer;
    private final LinearLayout dotsContainer;
    private final TextView pageTextView;
    final AppContainerSlotCell[] cells =
            new AppContainerSlotCell[AppContainerPagerMath.PAGE_CAPACITY];
    /** 状态页（空 / 错误）文字与主操作钮：随玻璃面一起刷新墨色。 */
    private final List<TextView> statusInkTexts = new ArrayList<TextView>();
    /** 其中走弱化档的那几行（空态副标题），其余按主墨色刷。 */
    private final List<TextView> statusMutedTexts = new ArrayList<TextView>();
    private TextView statusActionView;

    AppContainerFloatStage(Context context, AppContainerGlyphs glyphs,
                           int initialInk,
                           AppContainerSlotCell.OnCellClickListener clickListener,
                           AppContainerSlotCell.OnCellLongClickListener longClickListener,
                           Runnable onCollapse,
                           Runnable onPrevPage,
                           Runnable onNextPage) {
        this.context = context;
        this.glyphs = glyphs;
        Resources res = context.getResources();

        headerRow = buildHeader(res, initialInk, onCollapse);
        titleView = (TextView) headerRow.getChildAt(0);
        countView = (TextView) headerRow.getChildAt(1);
        collapseButton = (LinearLayout) headerRow.getChildAt(3);
        collapseGlyph = (AppContainerGlyphs.GlyphView) collapseButton.getChildAt(0);
        collapseLabel = (TextView) collapseButton.getChildAt(1);
        dividerView = buildDivider(res);
        prevButton = buildPageArrowButton(res, true, initialInk, onPrevPage);
        prevGlyph = (AppContainerGlyphs.GlyphView) prevButton.getChildAt(0);
        nextButton = buildPageArrowButton(res, false, initialInk, onNextPage);
        nextGlyph = (AppContainerGlyphs.GlyphView) nextButton.getChildAt(0);

        stageFrame = new FrameLayout(context);
        stageFrame.setClipChildren(false);
        stageFrame.setClipToPadding(false);
        gridContainer = buildGridContainer(res, clickListener, longClickListener);
        skeletonContainer = buildSkeletonContainer(res);
        statusContainer = new LinearLayout(context);
        statusContainer.setOrientation(LinearLayout.VERTICAL);
        statusContainer.setGravity(Gravity.CENTER);
        stageFrame.addView(gridContainer, matchParent());
        stageFrame.addView(skeletonContainer, matchParent());
        stageFrame.addView(statusContainer, matchParent());

        indicatorRow = buildIndicatorRow(res, onNextPage);
        dotsContainer = (LinearLayout) indicatorRow.getChildAt(0);
        pageTextView = (TextView) indicatorRow.getChildAt(1);
    }

    private LinearLayout buildHeader(Resources res, int initialInk, Runnable onCollapse) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int hPad = res.getDimensionPixelSize(R.dimen.card_padding);
        bar.setPadding(hPad, 0, hPad, 0);

        TextView title = new TextView(context);
        title.setText(R.string.app_container_all_title);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_title));
        applyTextShadow(title);
        bar.addView(title);

        TextView count = new TextView(context);
        count.setText(R.string.app_container_count_unknown);
        count.setSingleLine(true);
        count.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        applyTextShadow(count);
        bar.addView(count);

        bar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(buildCollapseButton(res, initialInk, onCollapse), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                res.getDimensionPixelSize(R.dimen.app_container_float_header_height)));
        return bar;
    }

    private LinearLayout buildCollapseButton(Resources res, int initialInk, Runnable onCollapse) {
        LinearLayout collapse = new LinearLayout(context);
        collapse.setOrientation(LinearLayout.HORIZONTAL);
        collapse.setGravity(Gravity.CENTER);
        collapse.setFocusable(true);
        collapse.setClickable(true);
        collapse.setContentDescription(res.getString(R.string.app_container_collapse));
        collapse.setOnClickListener(v -> {
            if (onCollapse != null) onCollapse.run();
        });
        int btnPad = res.getDimensionPixelSize(R.dimen.card_padding);
        collapse.setPadding(btnPad, 0, btnPad, 0);

        int iconSide = res.getDimensionPixelSize(R.dimen.app_container_collapse_glyph);
        collapse.addView(new AppContainerGlyphs.GlyphView(
                context, glyphs, AppContainerGlyphs.Kind.COLLAPSE_DOWN, initialInk),
                new LinearLayout.LayoutParams(iconSide, iconSide));

        TextView label = new TextView(context);
        label.setText(R.string.app_container_collapse);
        label.setSingleLine(true);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        applyTextShadow(label);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lblLp.leftMargin = res.getDimensionPixelSize(R.dimen.app_container_label_gap);
        collapse.addView(label, lblLp);

        FocusBreathMotion.bind(collapse, res.getDimension(R.dimen.app_container_cell_radius));
        CardPressFeedback.attach(collapse);
        return collapse;
    }

    private View buildDivider(Resources res) {
        View v = new View(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                res.getDimensionPixelSize(R.dimen.dock_segment_divider_width));
        int hPad = res.getDimensionPixelSize(R.dimen.card_padding);
        lp.leftMargin = hPad;
        lp.rightMargin = hPad;
        v.setLayoutParams(lp);
        return v;
    }

    private FrameLayout buildPageArrowButton(Resources res, boolean prev, int initialInk, Runnable action) {
        FrameLayout btn = new FrameLayout(context);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setContentDescription(res.getString(prev
                ? R.string.app_container_page_prev : R.string.app_container_page_next));
        btn.setOnClickListener(v -> {
            if (action != null) action.run();
        });
        int iconSide = res.getDimensionPixelSize(R.dimen.app_container_page_btn_width);
        btn.addView(new AppContainerGlyphs.GlyphView(context, glyphs,
                prev ? AppContainerGlyphs.Kind.PAGE_PREV : AppContainerGlyphs.Kind.PAGE_NEXT,
                initialInk), new FrameLayout.LayoutParams(iconSide, iconSide, Gravity.CENTER));
        FocusBreathMotion.bind(btn, res.getDimension(R.dimen.app_container_cell_radius));
        CardPressFeedback.attach(btn);
        return btn;
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout buildGridContainer(Resources res,
                                            AppContainerSlotCell.OnCellClickListener clickListener,
                                            AppContainerSlotCell.OnCellLongClickListener longClickListener) {
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        int gap = res.getDimensionPixelSize(R.dimen.sg_dialog_gap);
        for (int r = 0; r < AppContainerPagerMath.PAGE_ROWS; r++) {
            LinearLayout row = buildGridRow(res, r, gap, clickListener, longClickListener);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rowLp.topMargin = gap;
            grid.addView(row, rowLp);
        }
        return grid;
    }

    private LinearLayout buildGridRow(Resources res, int r, int gap,
                                      AppContainerSlotCell.OnCellClickListener clickListener,
                                      AppContainerSlotCell.OnCellLongClickListener longClickListener) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (int c = 0; c < AppContainerPagerMath.PAGE_COLUMNS; c++) {
            int idx = r * AppContainerPagerMath.PAGE_COLUMNS + c;
            AppContainerSlotCell cell = new AppContainerSlotCell(context, true);
            cell.setOnCellClickListener(clickListener);
            cell.setOnCellLongClickListener(longClickListener);
            cells[idx] = cell;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (c > 0) lp.leftMargin = gap;
            row.addView(cell, lp);
        }
        return row;
    }

    private LinearLayout buildSkeletonContainer(Resources res) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int gap = res.getDimensionPixelSize(R.dimen.sg_dialog_gap);
        for (int r = 0; r < AppContainerPagerMath.PAGE_ROWS; r++) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < AppContainerPagerMath.PAGE_COLUMNS; c++) {
                View block = new View(context);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) lp.leftMargin = gap;
                row.addView(block, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rowLp.topMargin = gap;
            wrap.addView(row, rowLp);
        }
        return wrap;
    }

    private LinearLayout buildIndicatorRow(Resources res, Runnable onPageAdvance) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setOnClickListener(v -> {
            if (onPageAdvance != null) onPageAdvance.run();
        });
        LinearLayout dots = new LinearLayout(context);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(dots);

        TextView pageTv = new TextView(context);
        pageTv.setSingleLine(true);
        pageTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = res.getDimensionPixelSize(R.dimen.card_padding);
        row.addView(pageTv, lp);
        return row;
    }

    void showMode(int state) {
        gridContainer.setVisibility(state == AppContainerContract.STATE_CONTENT ? View.VISIBLE : View.GONE);
        skeletonContainer.setVisibility(state == AppContainerContract.STATE_LOADING ? View.VISIBLE : View.GONE);
        boolean isStatus = state == AppContainerContract.STATE_EMPTY
                || state == AppContainerContract.STATE_ERROR;
        statusContainer.setVisibility(isStatus ? View.VISIBLE : View.GONE);
        indicatorRow.setVisibility(state == AppContainerContract.STATE_CONTENT ? View.VISIBLE : View.GONE);
    }

    void renderPageItems(List<AppItem> apps, int currentPage, String selectedPkg,
                         int flyMode, int currentInk) {
        int start = currentPage * AppContainerPagerMath.PAGE_CAPACITY;
        for (int i = 0; i < AppContainerPagerMath.PAGE_CAPACITY; i++) {
            int global = start + i;
            if (global < apps.size()) {
                AppItem item = apps.get(global);
                AppIcons.Slot resolved = AppIcons.resolve(context, item.getPackageName());
                boolean sel = selectedPkg != null && selectedPkg.equals(item.getPackageName());
                cells[i].setFlyMode(flyMode);
                cells[i].setInkColor(currentInk);
                cells[i].bind(item, resolved.icon(), resolved.installed(), sel);
            } else {
                cells[i].bind(null, null, true, false);
            }
        }
    }

    void renderIndicator(int currentPage, int totalPages, int flyMode) {
        dotsContainer.removeAllViews();
        Resources res = context.getResources();
        int dotH = res.getDimensionPixelSize(R.dimen.app_container_dot_size);
        int activeW = res.getDimensionPixelSize(R.dimen.app_container_dot_active_width);
        int gap = res.getDimensionPixelSize(R.dimen.app_container_dot_gap);
        for (int i = 0; i < totalPages; i++) {
            View dot = new View(context);
            dot.setBackground(AppContainerChrome.pageDotDrawable(res, flyMode, i == currentPage));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    i == currentPage ? activeW : dotH, dotH);
            if (i > 0) lp.leftMargin = gap;
            dotsContainer.addView(dot, lp);
        }
        pageTextView.setText(context.getString(
                R.string.app_container_page_indicator, currentPage + 1, totalPages));
    }

    void renderStatusBody(boolean error, int flyMode, int ink, int mutedInk, Runnable onRefresh) {
        statusContainer.removeAllViews();
        statusInkTexts.clear();
        statusMutedTexts.clear();
        Resources res = context.getResources();
        int iconSide = res.getDimensionPixelSize(R.dimen.app_container_empty_icon_expanded);
        AppContainerGlyphs.Kind kind = error
                ? AppContainerGlyphs.Kind.ERROR_WARN : AppContainerGlyphs.Kind.EMPTY_BOX_PLUS;
        statusContainer.addView(new AppContainerGlyphs.GlyphView(context, glyphs, kind, ink),
                new LinearLayout.LayoutParams(iconSide, iconSide));

        TextView title = buildStatusTitle(res, error, ink);
        statusInkTexts.add(title);
        statusContainer.addView(title, title.getLayoutParams());
        if (!error) {
            TextView sub = buildStatusSubtitle(res, mutedInk);
            statusInkTexts.add(sub);
            statusMutedTexts.add(sub);
            statusContainer.addView(sub, sub.getLayoutParams());
        }
        TextView actionBtn = buildStatusAction(res, error, flyMode, ink, onRefresh);
        statusActionView = actionBtn;
        statusInkTexts.add(actionBtn);
        statusContainer.addView(actionBtn, actionBtn.getLayoutParams());
    }

    private TextView buildStatusTitle(Resources res, boolean error, int ink) {
        TextView title = new TextView(context);
        title.setText(error ? R.string.app_container_error_msg : R.string.app_container_empty_title);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(ink);
        applyTextShadow(title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(
                error ? R.dimen.text_card_body : R.dimen.text_card_title));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = res.getDimensionPixelSize(R.dimen.card_spacing);
        title.setLayoutParams(lp);
        return title;
    }

    private TextView buildStatusSubtitle(Resources res, int mutedInk) {
        TextView sub = new TextView(context);
        sub.setText(R.string.app_container_empty_hint);
        sub.setGravity(Gravity.CENTER);
        sub.setTextColor(mutedInk);
        applyTextShadow(sub);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = res.getDimensionPixelSize(R.dimen.app_container_label_gap);
        sub.setLayoutParams(lp);
        return sub;
    }

    private TextView buildStatusAction(Resources res, boolean error, int flyMode,
                                         int ink, Runnable onRefresh) {
        TextView btn = new TextView(context);
        btn.setText(error ? R.string.app_container_retry : R.string.app_container_rescan);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setTextColor(ink);
        applyTextShadow(btn);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        float radius = res.getDimension(R.dimen.app_container_cell_radius);
        btn.setBackground(AppContainerChrome.interactiveCellBackground(res, flyMode, radius, true));
        FocusBreathMotion.bind(btn, radius);
        FocusBreathMotion.setFocusColor(btn, SoftGlassCardLook.focusColor(res, flyMode));
        CardPressFeedback.attach(btn);
        int hPad = res.getDimensionPixelSize(R.dimen.card_padding) * 2;
        btn.setPadding(hPad, 0, hPad, 0);
        btn.setOnClickListener(v -> {
            if (onRefresh != null) onRefresh.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                res.getDimensionPixelSize(R.dimen.page_row_height));
        lp.topMargin = res.getDimensionPixelSize(R.dimen.card_padding);
        btn.setLayoutParams(lp);
        return btn;
    }

    void refreshSkeletons(Resources res, int flyMode) {
        Drawable sk = AppContainerChrome.skeletonDrawable(res, flyMode);
        for (int r = 0; r < skeletonContainer.getChildCount(); r++) {
            LinearLayout row = (LinearLayout) skeletonContainer.getChildAt(r);
            for (int c = 0; c < row.getChildCount(); c++) {
                row.getChildAt(c).setBackground(sk);
            }
        }
    }

    void refreshInk(int ink, int muted) {
        pageTextView.setTextColor(muted);
        for (AppContainerSlotCell cell : cells) {
            cell.setInkColor(ink);
        }
        refreshStatusInk(ink, muted);
    }

    /**
     * 状态页文字（空 / 错误态）的墨色刷新：这几行字不在单元里，自己一条换墨通道。
     */
    void refreshStatusInk(int ink, int muted) {
        for (int i = 0; i < statusInkTexts.size(); i++) {
            TextView tv = statusInkTexts.get(i);
            tv.setTextColor(statusMutedTexts.contains(tv) ? muted : ink);
        }
        for (int i = 0; i < statusContainer.getChildCount(); i++) {
            View child = statusContainer.getChildAt(i);
            if (child instanceof AppContainerGlyphs.GlyphView) {
                ((AppContainerGlyphs.GlyphView) child).setGlyphColor(ink);
            }
        }
    }

    /** 空 / 错误态的主操作钮（重试 / 重新扫描）；尚未搭出时为 null。 */
    View statusAction() {
        return statusActionView;
    }

    /** 玻璃面文字阴影：半径 / 偏移走 dimens，颜色一律 wallpaper_text_shadow。 */
    private void applyTextShadow(TextView view) {
        Resources res = context.getResources();
        view.setShadowLayer(res.getDimension(R.dimen.glass_text_shadow_radius),
                res.getDimension(R.dimen.glass_text_shadow_dx),
                res.getDimension(R.dimen.glass_text_shadow_dy),
                ContextCompat.getColor(context, R.color.wallpaper_text_shadow));
    }

    void setFlyMode(int mode) {
        for (AppContainerSlotCell cell : cells) {
            cell.setFlyMode(mode);
        }
    }

    void setSelectedPackage(String packageName) {
        for (AppContainerSlotCell cell : cells) {
            AppItem item = cell.item();
            cell.setSelectedState(item != null && packageName != null
                    && packageName.equals(item.getPackageName()));
        }
    }

    boolean focusStatusAction() {
        if (statusContainer.getChildCount() > 0) {
            View last = statusContainer.getChildAt(statusContainer.getChildCount() - 1);
            return last.isFocusable() && last.requestFocus();
        }
        return false;
    }

    /** @return true 表示真把焦点放到了该格上 */
    boolean focusCellAt(int index) {
        if (index < 0 || index >= cells.length) {
            return false;
        }
        if (cells[index].getVisibility() != View.VISIBLE || !cells[index].isFocusable()) {
            return false;
        }
        return cells[index].requestFocus();
    }

    int indexOfCell(View view) {
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == view) return i;
        }
        return -1;
    }
}
