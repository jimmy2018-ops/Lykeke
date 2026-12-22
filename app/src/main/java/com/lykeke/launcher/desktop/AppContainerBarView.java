package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

import static com.lykeke.launcher.R.dimen.app_container_bar_expand_width;
import static com.lykeke.launcher.R.dimen.app_container_bar_header_width;
import static com.lykeke.launcher.R.dimen.app_container_bar_slot_height;
import static com.lykeke.launcher.R.dimen.app_container_bar_slot_min_width;
import static com.lykeke.launcher.R.dimen.app_container_cell_radius;
import static com.lykeke.launcher.R.dimen.app_container_empty_icon_collapsed;
import static com.lykeke.launcher.R.dimen.app_container_expand_glyph;
import static com.lykeke.launcher.R.dimen.app_container_label_gap;
import static com.lykeke.launcher.R.dimen.card_padding;
import static com.lykeke.launcher.R.dimen.card_radius;
import static com.lykeke.launcher.R.dimen.card_spacing;
import static com.lykeke.launcher.R.dimen.dock_segment_divider_width;
import static com.lykeke.launcher.R.dimen.glass_text_shadow_dx;
import static com.lykeke.launcher.R.dimen.glass_text_shadow_dy;
import static com.lykeke.launcher.R.dimen.glass_text_shadow_radius;
import static com.lykeke.launcher.R.dimen.status_dot_size;
import static com.lykeke.launcher.R.dimen.text_card_body;
import static com.lykeke.launcher.R.dimen.text_number_main;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.CardGlassSpecular;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;

import java.util.ArrayList;
import java.util.List;

/**
 * 壁纸模式底部「应用容器条状卡」（方向 B · 闭合态，UI 表现层）。
 *
 * <p>锚定在车控入口条下方、小磁贴行上方，采用 {@link GlassArea#MAIN} 透壁纸液态玻璃；
 * 左侧为不可拆分的「应用 + 计数」头部块与 1dp 分隔线，中段横向铺大图标入口，
 * 右端为「展开」开关格；全面覆盖正常 / 加载 / 空态 / 错误 四态与单轴旋钮焦点流。
 *
 * <p>中段是单行横排：装得下的格子平分一行，装不下的格子按最小格宽排开并横向滚动，
 * 绝不换成两行去挤压图标与名称，也就不会把文字挤出横条。
 */
public class AppContainerBarView extends LinearLayout implements AdaptiveGlassCard {

    private final AppContainerGlyphs glyphs;
    private final LinearLayout headerBox;
    private final TextView titleView;
    private final TextView countView;
    private final View dividerView;
    private final HorizontalScrollView middleScroll;
    private final LinearLayout middleBox;
    private final LinearLayout expandButton;
    private final AppContainerGlyphs.GlyphView expandGlyph;
    private final TextView expandLabel;
    private final TextView expandSubLabel;
    private final int slotHeightPx;

    private final List<AppItem> apps = new ArrayList<AppItem>();
    /** 非单元的文字（空态 / 错误态）墨色通道：跟玻璃面一起刷新。 */
    private final List<AppContainerSlotCell.InkTarget> stateInkTargets =
            new ArrayList<AppContainerSlotCell.InkTarget>();
    private int state = AppContainerContract.STATE_LOADING;
    private String selectedPackage;
    private int flyMode = DayNightHelper.MODE_DAY;
    private int glassAlpha = GlassArea.MAX_FILL_ALPHA;
    private Drawable blurredBase;
    private int lastMiddleWidth;
    private int currentInk = 0;
    private int currentMutedInk = 0;

    private Runnable expandRequested;
    private AppContainerSlotCell.OnCellClickListener appClickListener;
    private AppContainerSlotCell.OnCellLongClickListener appLongClickListener;
    private Runnable refreshRequested;
    private AppContainerChrome.HostBridge hostBridge;

    public AppContainerBarView(Context context) {
        this(context, null);
    }

    public AppContainerBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        Resources res = context.getResources();
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        setContentDescription(res.getString(R.string.app_container_bar_desc));

        this.slotHeightPx = res.getDimensionPixelSize(app_container_bar_slot_height);
        this.glyphs = new AppContainerGlyphs(context);

        headerBox = AppContainerChrome.buildHeaderBox(context, this::triggerExpand);
        titleView = (TextView) headerBox.getChildAt(0);
        countView = (TextView) headerBox.getChildAt(1);
        addView(headerBox, new LayoutParams(
                res.getDimensionPixelSize(app_container_bar_header_width),
                LayoutParams.MATCH_PARENT));

        dividerView = new View(context);
        LayoutParams divLp = new LayoutParams(
                res.getDimensionPixelSize(dock_segment_divider_width),
                LayoutParams.MATCH_PARENT);
        int divInset = res.getDimensionPixelSize(card_spacing);
        divLp.topMargin = divInset;
        divLp.bottomMargin = divInset;
        addView(dividerView, divLp);

        middleScroll = buildMiddleScroll(context, res);
        middleBox = (LinearLayout) middleScroll.getChildAt(0);
        LayoutParams midLp = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        int gap = res.getDimensionPixelSize(card_spacing);
        midLp.leftMargin = gap;
        midLp.rightMargin = gap;
        addView(middleScroll, midLp);

        expandButton = AppContainerChrome.buildExpandButton(
                context, glyphs, currentInk, this::triggerExpand);
        expandGlyph = (AppContainerGlyphs.GlyphView) expandButton.getChildAt(0);
        expandLabel = (TextView) expandButton.getChildAt(1);
        expandSubLabel = (TextView) expandButton.getChildAt(2);
        addView(expandButton, new LayoutParams(
                res.getDimensionPixelSize(app_container_bar_expand_width),
                slotHeightPx));

        rebuildChrome();
        renderMiddle();
    }

    /**
     * 中段单行横排：外层横向滚动容器 + 内层等高的一排格子。
     *
     * <p>滚动容器只要 {@code MATCH_PARENT} 高，高度被横条钉死为单行，
     * 所以内容再多也只会横向排开，不会把格子压矮或换行。
     */
    private HorizontalScrollView buildMiddleScroll(Context context, Resources res) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        return scroll;
    }

    /** 壁纸玻璃上的文字一律带阴影兜底（§17 玻璃与文字），字阶按规范档给。 */
    private void styleText(TextView view, Resources res, int sizeRes) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(sizeRes));
        view.setShadowLayer(res.getDimension(glass_text_shadow_radius),
                res.getDimension(glass_text_shadow_dx),
                res.getDimension(glass_text_shadow_dy),
                ContextCompat.getColor(getContext(), R.color.wallpaper_text_shadow));
    }

    /** 设置已装应用快照：非空进正常态，空或 null 进空态。 */
    public void setApps(List<AppItem> items) {
        apps.clear();
        if (items != null) {
            apps.addAll(items);
        }
        state = apps.isEmpty() ? AppContainerContract.STATE_EMPTY : AppContainerContract.STATE_CONTENT;
        updateHeaderCount();
        renderMiddle();
        refreshInk();
    }

    /** 切换至加载骨架态。 */
    public void showLoading() {
        state = AppContainerContract.STATE_LOADING;
        updateHeaderCount();
        renderMiddle();
        refreshInk();
    }

    /** 切换至错误提示态。 */
    public void showError() {
        state = AppContainerContract.STATE_ERROR;
        updateHeaderCount();
        renderMiddle();
        refreshInk();
    }

    /** 更新最近选中包名高亮。 */
    public void setSelectedPackage(String packageName) {
        this.selectedPackage = packageName;
        for (int i = 0; i < middleBox.getChildCount(); i++) {
            View child = middleBox.getChildAt(i);
            if (child instanceof AppContainerSlotCell) {
                AppContainerSlotCell cell = (AppContainerSlotCell) child;
                AppItem item = cell.item();
                cell.setSelectedState(item != null && packageName != null
                        && packageName.equals(item.getPackageName()));
            }
        }
    }

    void setOnExpandRequested(Runnable r) {
        this.expandRequested = r;
    }

    void setOnAppClickListener(AppContainerSlotCell.OnCellClickListener l) {
        this.appClickListener = l;
    }

    void setOnAppLongClickListener(AppContainerSlotCell.OnCellLongClickListener l) {
        this.appLongClickListener = l;
    }

    void setOnRefreshRequested(Runnable r) {
        this.refreshRequested = r;
    }

    void setHostBridge(AppContainerChrome.HostBridge bridge) {
        this.hostBridge = bridge;
    }

    /**
     * 切换日夜档：先把墨色定下来再重建界面，免得新搭的空态 / 错误态串进上一档的字色。
     */
    void setDayNightMode(int mode) {
        if (this.flyMode != mode) {
            this.flyMode = mode;
        }
        updateInk();
        rebuildChrome();
        updateChildrenMode();
        renderMiddle();
    }

    void setSoftGlassLook(int mode) {
        setDayNightMode(mode);
    }

    /** 收起展开态后将焦点还回「展开」钮或可见首格。 */
    void restoreFocusAfterCollapse() {
        if (expandButton.getVisibility() == VISIBLE && expandButton.isFocusable()) {
            expandButton.requestFocus();
            return;
        }
        if (middleBox.getChildCount() > 0 && middleBox.getChildAt(0).isFocusable()) {
            middleBox.getChildAt(0).requestFocus();
        }
    }

    int state() {
        return state;
    }

    View expandButtonView() {
        return expandButton;
    }

    @Override
    public boolean isSoftGlassLook() {
        return true;
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        int clamped = CardGlassSpecular.clampFillForArea(alpha, GlassArea.MAIN);
        if (this.glassAlpha == clamped && this.blurredBase == blurredBase) {
            return;
        }
        this.glassAlpha = clamped;
        this.blurredBase = blurredBase;
        rebuildChrome();
        refreshInk();
    }

    @Override
    public View glassSurface() {
        return this;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int midW = middleScroll.getWidth();
        if (midW > 0 && midW != lastMiddleWidth) {
            lastMiddleWidth = midW;
            post(this::renderMiddle);
        }
        if (changed) {
            refreshInk();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
            View focused = findFocus();
            if (focused instanceof AppContainerSlotCell && ((AppContainerSlotCell) focused).item() != null) {
                if (appLongClickListener != null) {
                    appLongClickListener.onCellLongClick(((AppContainerSlotCell) focused).item());
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /**
     * 闭合态方向键：只在横条内部走。
     *
     * <p>中间格不会穿透到壁纸模式底层，行首 / 行尾停在原处，焦点永远握在闭合态容器自己手里。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return moveFocus(-1);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return moveFocus(1);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 单轴焦点步进：按可见顺序在当前格与「展开」钮之间前后移动。 */
    private boolean moveFocus(int step) {
        View focused = findFocus();
        List<View> chain = focusChain();
        if (chain.isEmpty()) {
            return true;
        }
        int index = chain.indexOf(focused);
        if (index < 0) {
            chain.get(0).requestFocus();
            return true;
        }
        int next = Math.max(0, Math.min(chain.size() - 1, index + step));
        View target = chain.get(next);
        if (target != focused && target.requestFocus()) {
            scrollFocusedIntoRow(target);
        }
        return true;
    }

    /** 中段是横向滚动容器：焦点格要一直落在视口里，否则旋钮走进看不见的格子。 */
    private void scrollFocusedIntoRow(View target) {
        if (target != middleBox && middleBox.indexOfChild(target) >= 0) {
            AppContainerChrome.scrollRowToChild(middleBox, target);
        }
    }

    /** 当前可见可获焦的单元顺序：中段各格 + 右端「展开」钮。 */
    private List<View> focusChain() {
        List<View> chain = new ArrayList<View>();
        for (int i = 0; i < middleBox.getChildCount(); i++) {
            View child = middleBox.getChildAt(i);
            if (child.getVisibility() == VISIBLE && child.isFocusable()) {
                chain.add(child);
            }
        }
        if (expandButton.getVisibility() == VISIBLE && expandButton.isFocusable()) {
            chain.add(expandButton);
        }
        return chain;
    }

    private void updateHeaderCount() {
        if (state == AppContainerContract.STATE_CONTENT || state == AppContainerContract.STATE_EMPTY) {
            countView.setText(String.valueOf(apps.size()));
        } else {
            countView.setText(R.string.app_container_count_unknown);
        }
    }

    private void renderMiddle() {
        middleBox.removeAllViews();
        stateInkTargets.clear();
        middleScroll.scrollTo(0, 0);
        if (state == AppContainerContract.STATE_LOADING) {
            expandButton.setVisibility(GONE);
            renderSkeletons();
        } else if (state == AppContainerContract.STATE_EMPTY) {
            expandButton.setVisibility(GONE);
            renderEmptyRow();
        } else if (state == AppContainerContract.STATE_ERROR) {
            expandButton.setVisibility(GONE);
            renderErrorRow();
        } else {
            expandButton.setVisibility(VISIBLE);
            renderContentSlots();
        }
        updateExpandBadge();
        applyInkToChildren();
    }

    private void renderSkeletons() {
        Resources res = getResources();
        int gap = res.getDimensionPixelSize(card_spacing);
        int slotW = skeletonSlotWidth(res, gap);
        for (int i = 0; i < AppContainerPagerMath.SKELETON_BAR_COUNT; i++) {
            View block = new View(getContext());
            block.setBackground(AppContainerChrome.skeletonDrawable(res, flyMode));
            LayoutParams lp = new LayoutParams(slotW, slotHeightPx);
            if (i > 0) {
                lp.leftMargin = gap;
            }
            middleBox.addView(block, lp);
        }
    }

    /** 骨架块与卡片格同一套宽度算式：装得少就平分，装得多就滚动。 */
    private int skeletonSlotWidth(Resources res, int gap) {
        AppContainerChrome.CollapsedRowMetrics metrics = rowMetrics(res, gap);
        return AppContainerChrome.collapsedSlotWidth(
                middleScroll.getWidth(), AppContainerPagerMath.SKELETON_BAR_COUNT, metrics);
    }

    private void renderEmptyRow() {
        LinearLayout row = AppContainerChrome.buildEmptyRow(
                getContext(), glyphs, stateInkTargets, flyMode, currentInk, slotHeightPx);
        row.setOnClickListener(v -> triggerRefresh());
        middleBox.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, slotHeightPx));
    }

    private void renderErrorRow() {
        LinearLayout row = AppContainerChrome.buildErrorRow(
                getContext(), stateInkTargets, flyMode, slotHeightPx);
        row.getChildAt(2).setOnClickListener(v -> triggerRefresh());
        middleBox.addView(row, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /**
     * 正常态横排：格数不超过上限时平分一行，超过时按最小格宽整行横向滚动。
     *
     * <p>每格宽由 {@link AppContainerChrome#collapsedSlotWidth} 定，格子本身不再吃权重，
     * 因此无论多少款应用，横条都只有一行、图标与名称永远完整。
     */
    private void renderContentSlots() {
        Resources res = getResources();
        int gap = res.getDimensionPixelSize(card_spacing);
        int minW = res.getDimensionPixelSize(app_container_bar_slot_min_width);
        int availW = middleScroll.getWidth();
        int showCount = apps.size();
        AppContainerChrome.CollapsedRowMetrics metrics =
                new AppContainerChrome.CollapsedRowMetrics(minW, gap);
        int slotW = AppContainerChrome.collapsedSlotWidth(availW, showCount, metrics);
        boolean scrolls = AppContainerChrome.collapsedRowScrolls(availW, showCount, metrics);

        for (int i = 0; i < showCount; i++) {
            AppItem item = apps.get(i);
            AppContainerSlotCell cell = new AppContainerSlotCell(getContext(), false);
            AppIcons.Slot resolved = AppIcons.resolve(getContext(), item.getPackageName());
            boolean sel = selectedPackage != null && selectedPackage.equals(item.getPackageName());
            cell.setFlyMode(flyMode);
            cell.setInkColor(currentInk);
            cell.setRowEdgeInset(scrolls && (i == 0 || i == showCount - 1));
            cell.bind(item, resolved.icon(), resolved.installed(), sel);
            cell.setOnCellClickListener(clicked -> {
                if (appClickListener != null) {
                    appClickListener.onCellClick(clicked);
                }
            });
            cell.setOnCellLongClickListener(clicked -> {
                if (appLongClickListener != null) {
                    appLongClickListener.onCellLongClick(clicked);
                }
            });
            LayoutParams lp = new LayoutParams(slotW, slotHeightPx);
            if (i > 0) {
                lp.leftMargin = gap;
            }
            middleBox.addView(cell, lp);
        }
    }

    /** 闭合态横排的宽度口径：空态 / 错误态走屏幕宽，正常态走中段实得宽。 */
    private AppContainerChrome.CollapsedRowMetrics rowMetrics(Resources res, int gap) {
        int minW = res.getDimensionPixelSize(app_container_bar_slot_min_width);
        return new AppContainerChrome.CollapsedRowMetrics(minW, gap);
    }

    private void updateExpandBadge() {
        if (state != AppContainerContract.STATE_CONTENT) {
            expandSubLabel.setVisibility(GONE);
            return;
        }
        int visible = middleBox.getChildCount();
        if (apps.size() > visible) {
            expandSubLabel.setText(getContext().getString(R.string.app_container_expand_all, apps.size()));
            expandSubLabel.setVisibility(VISIBLE);
        } else {
            expandSubLabel.setVisibility(GONE);
        }
    }

    private void rebuildChrome() {
        Resources res = getResources();
        float radius = res.getDimension(card_radius);
        boolean night = SoftGlassScheme.night(flyMode);
        setBackground(CardGlassBackdrop.buildLiquidPanelDrawable(
                this, res, night, GlassArea.MAIN, glassAlpha, radius, blurredBase));
        int hPad = res.getDimensionPixelSize(card_spacing);
        setPadding(hPad, 0, hPad, 0);
        dividerView.setBackgroundColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_DIVIDER, flyMode));
        float cellRadius = res.getDimension(app_container_cell_radius);
        expandButton.setBackground(AppContainerChrome.interactiveCellBackground(
                res, flyMode, cellRadius, false));
        FocusBreathMotion.setFocusColor(expandButton, SoftGlassCardLook.focusColor(res, flyMode));
    }

    private void updateChildrenMode() {
        for (int i = 0; i < middleBox.getChildCount(); i++) {
            View child = middleBox.getChildAt(i);
            if (child instanceof AppContainerSlotCell) {
                ((AppContainerSlotCell) child).setFlyMode(flyMode);
            }
        }
    }

    /** 按当前玻璃面算一次墨色（不动界面）。 */
    private void updateInk() {
        Resources res = getResources();
        this.currentInk = AppContainerChrome.adaptivePrimaryInk(this, res, flyMode, glassAlpha);
        this.currentMutedInk = AppContainerChrome.adaptiveMutedInk(res, currentInk);
    }

    private void refreshInk() {
        updateInk();
        titleView.setTextColor(currentInk);
        countView.setTextColor(currentInk);
        expandLabel.setTextColor(currentInk);
        expandSubLabel.setTextColor(currentMutedInk);
        expandGlyph.setGlyphColor(currentInk);
        applyInkToChildren();
    }

    /** 把当前墨色铺到所有子项：单元、空态 / 错误态文字与图标。 */
    private void applyInkToChildren() {
        for (int i = 0; i < middleBox.getChildCount(); i++) {
            View child = middleBox.getChildAt(i);
            if (child instanceof AppContainerSlotCell) {
                ((AppContainerSlotCell) child).setInkColor(currentInk);
            } else if (child instanceof AppContainerGlyphs.GlyphView) {
                ((AppContainerGlyphs.GlyphView) child).setGlyphColor(currentInk);
            }
        }
        for (AppContainerSlotCell.InkTarget target : stateInkTargets) {
            target.setInkColor(currentInk);
        }
    }

    private void triggerExpand() {
        if (expandRequested != null) {
            expandRequested.run();
        }
    }

    private void triggerRefresh() {
        if (refreshRequested != null) {
            refreshRequested.run();
        }
    }
}
