package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.motion.OverlayRevealMotion;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;

import java.util.ArrayList;
import java.util.List;

/**
 * 壁纸模式「应用容器卡片」（方向 B · 展开态疏排分页浮卡，UI 表现层）。
 *
 * <p>居中偏下浮于壁纸之上，固定走 {@link GlassArea#MAIN} 上限 {@code 0x40} 液态玻璃；
 * 背后铺 70% 遮罩并由宿主暂隐重叠大卡以杜绝双层玻璃重影。内部委托 {@link AppContainerFloatStage}
 * 承载 {@code 4 × 2} 疏排网格与四态内容，本类主责开合动画、分页控制与旋钮焦点闭环。
 */
final class AppContainerFloatCardView extends FrameLayout {

    private static final float SWIPE_TURN_DP = 48f;
    private static final float DISABLED_ALPHA = 0.35f;

    private final View scrimView;
    private final LinearLayout panelCard;
    private final AppContainerFloatStage stage;
    private final List<AppItem> apps = new ArrayList<AppItem>();

    private int state = AppContainerContract.STATE_LOADING;
    private int currentPage;
    private String selectedPackage;
    private int flyMode = DayNightHelper.MODE_DAY;
    private int currentInk;
    private int currentMutedInk;
    private int lastHostWidth;
    private int lastHostHeight;
    private int topSafeInsetPx;
    private float swipeDownX;
    private AlertDialog actionDialog;

    private Runnable collapseRequested;
    private AppContainerContract.ActionListener actionListener;

    AppContainerFloatCardView(Context context) {
        super(context);
        Resources res = context.getResources();
        setVisibility(GONE);
        setClipChildren(false);
        setClipToPadding(false);
        AppContainerGlyphs glyphs = new AppContainerGlyphs(context);
        this.currentInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, flyMode);
        this.currentMutedInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, flyMode);

        scrimView = buildScrim(context);
        panelCard = buildPanelCard(context, res);
        stage = new AppContainerFloatStage(context, glyphs, currentInk,
                this::onAppClicked, this::showActionMenu,
                this::triggerCollapse,
                () -> turnPage(-1, false, 0),
                () -> turnPage(1, false, 0));

        panelCard.addView(stage.headerRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                res.getDimensionPixelSize(R.dimen.app_container_float_header_height)));
        panelCard.addView(stage.dividerView, stage.dividerView.getLayoutParams());
        panelCard.addView(buildBodyRow(context, res), buildBodyLp(res));
        panelCard.addView(stage.indicatorRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                res.getDimensionPixelSize(R.dimen.app_container_page_indicator_height)));

        applyChrome();
        renderState();
    }

    private View buildScrim(Context context) {
        View v = new View(context);
        v.setClickable(true);
        v.setFocusable(false);
        v.setOnClickListener(view -> triggerCollapse());
        addView(v, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return v;
    }

    private LinearLayout buildPanelCard(Context context, Resources res) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setClickable(true);
        LayoutParams lp = new LayoutParams(
                LayoutParams.MATCH_PARENT,
                res.getDimensionPixelSize(R.dimen.app_container_float_height));
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = res.getDimensionPixelSize(R.dimen.app_container_float_bottom_margin);
        addView(card, lp);
        return card;
    }

    private LinearLayout buildBodyRow(Context context, Resources res) {
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.addView(stage.prevButton, buildArrowLp(res));
        body.addView(stage.stageFrame, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        body.addView(stage.nextButton, buildArrowLp(res));
        return body;
    }

    private static LinearLayout.LayoutParams buildBodyLp(Resources res) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = res.getDimensionPixelSize(R.dimen.card_spacing);
        return lp;
    }

    private static LinearLayout.LayoutParams buildArrowLp(Resources res) {
        return new LinearLayout.LayoutParams(
                res.getDimensionPixelSize(R.dimen.app_container_page_btn_width),
                res.getDimensionPixelSize(R.dimen.app_container_grid_cell_min_height));
    }

    void setTopSafeInsetPx(int px) {
        if (this.topSafeInsetPx != px) {
            this.topSafeInsetPx = Math.max(0, px);
            updatePanelBounds(getWidth(), getHeight());
        }
    }

    void setApps(List<AppItem> items) {
        apps.clear();
        if (items != null) apps.addAll(items);
        state = apps.isEmpty() ? AppContainerContract.STATE_EMPTY : AppContainerContract.STATE_CONTENT;
        currentPage = AppContainerPagerMath.clampPage(currentPage, totalPages());
        renderState();
        refreshInk();
    }

    void showLoading() {
        state = AppContainerContract.STATE_LOADING;
        renderState();
        refreshInk();
    }

    void showError() {
        state = AppContainerContract.STATE_ERROR;
        renderState();
        refreshInk();
    }

    void setSelectedPackage(String packageName) {
        this.selectedPackage = packageName;
        stage.setSelectedPackage(packageName);
    }

    void setDayNightMode(int mode) {
        this.flyMode = mode;
        applyChrome();
        stage.setFlyMode(mode);
        renderState();
        refreshInk();
    }

    void setOnCollapseRequested(Runnable r) {
        this.collapseRequested = r;
    }

    void setActionListener(AppContainerContract.ActionListener listener) {
        this.actionListener = listener;
    }

    void show() {
        currentPage = AppContainerPagerMath.clampPage(currentPage, totalPages());
        preLayoutPanelWidth();
        OverlayRevealMotion.reveal(this, scrimView, panelCard);
        applyChrome();
        refreshInk();
        post(this::focusInitialTarget);
    }

    void hide(Runnable afterHidden) {
        dismissActionMenu();
        OverlayRevealMotion.conceal(this, scrimView, panelCard, afterHidden);
    }

    boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    void dismissActionMenu() {
        if (actionDialog != null) {
            actionDialog.dismiss();
            actionDialog = null;
        }
    }

    void showActionMenu(final AppItem item) {
        if (item == null) return;
        dismissActionMenu();
        String[] labels = new String[AppActionMenu.count()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = getContext().getString(AppActionMenu.labelResAt(i));
        }
        actionDialog = new AlertDialog.Builder(getContext())
                .setTitle(item.getLabel())
                .setItems(labels, (DialogInterface dialog, int which) ->
                        dispatchMenuAction(item, AppActionMenu.actionOf(which)))
                .create();
        actionDialog.show();
    }

    int currentPage() {
        return currentPage;
    }

    int state() {
        return state;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != lastHostWidth || h != lastHostHeight) {
            lastHostWidth = w;
            lastHostHeight = h;
            updatePanelBounds(w, h);
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (changed && isShowing()) {
            applyChrome();
            refreshInk();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            swipeDownX = ev.getX();
        } else if (ev.getActionMasked() == MotionEvent.ACTION_MOVE
                && state == AppContainerContract.STATE_CONTENT && totalPages() > 1) {
            float minDx = SWIPE_TURN_DP * getResources().getDisplayMetrics().density;
            if (Math.abs(ev.getX() - swipeDownX) > minDx) return true;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_UP
                && state == AppContainerContract.STATE_CONTENT && totalPages() > 1) {
            float dx = ev.getX() - swipeDownX;
            float minDx = SWIPE_TURN_DP * getResources().getDisplayMetrics().density;
            if (Math.abs(dx) > minDx) {
                turnPage(dx < 0 ? 1 : -1, false, 0);
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK) {
            triggerCollapse();
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            return handleMenuKey();
        }
        if (isDpadDirection(code) && handleDpadMove(code)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleMenuKey() {
        View focused = findFocus();
        if (focused instanceof AppContainerSlotCell && ((AppContainerSlotCell) focused).item() != null) {
            showActionMenu(((AppContainerSlotCell) focused).item());
            return true;
        }
        return false;
    }

    private boolean handleDpadMove(int keyCode) {
        View focused = findFocus();
        if (state != AppContainerContract.STATE_CONTENT) {
            return handleStatusDpad(keyCode, focused);
        }
        if (focused == stage.collapseButton) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) focusInitialTarget();
            return true;
        }
        if (focused == stage.prevButton || focused == stage.nextButton) {
            return handleArrowButtonDpad(keyCode, focused == stage.prevButton);
        }
        int cellIdx = stage.indexOfCell(focused);
        if (cellIdx >= 0) {
            return handleGridCellDpad(keyCode, cellIdx);
        }
        return false;
    }

    /**
     * 空态 / 错误态 / 加载态的方向键：只在「主操作钮 ↔ 收起钮」两站折返。
     *
     * <p>这两态没有网格也没有翻页钮，放任系统自己找下一个焦点会直接穿透到壁纸模式底层，
     * 所以一律由浮卡自己把焦点夹在浮卡内部；主操作钮尚未搭出来时统一落在收起钮上。
     */
    private boolean handleStatusDpad(int keyCode, View focused) {
        boolean onPrimary = focused == stage.statusAction();
        AppContainerPagerMath.FocusMove move =
                AppContainerPagerMath.nextInStatus(keyCode, onPrimary);
        if (move.kind == AppContainerPagerMath.MOVE_CELL && stage.focusStatusAction()) {
            return true;
        }
        stage.collapseButton.requestFocus();
        return true;
    }

    /**
     * 翻页钮上的方向键：上回网格首格，左右在可用翻页钮之间折返，
     * 都不可用时回到网格，绝不让焦点从浮卡边缘漏到壁纸模式。
     */
    private boolean handleArrowButtonDpad(int keyCode, boolean onPrev) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (!stage.focusCellAt(0)) stage.collapseButton.requestFocus();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return true;
        }
        View other = onPrev ? stage.nextButton : stage.prevButton;
        if (other.isFocusable() && other.isEnabled()) {
            other.requestFocus();
        } else if (!stage.focusCellAt(0)) {
            stage.collapseButton.requestFocus();
        }
        return true;
    }

    private boolean handleGridCellDpad(int keyCode, int cellIdx) {
        int pages = totalPages();
        int onPage = AppContainerPagerMath.pageItemCount(apps.size(), currentPage);
        AppContainerPagerMath.FocusMove move = AppContainerPagerMath.nextInGrid(
                keyCode, currentPage, cellIdx, pages, onPage);
        if (move.kind == AppContainerPagerMath.MOVE_COLLAPSE) {
            stage.collapseButton.requestFocus();
        } else if (move.kind == AppContainerPagerMath.MOVE_PREV_BTN) {
            stage.prevButton.requestFocus();
        } else if (move.kind == AppContainerPagerMath.MOVE_NEXT_BTN) {
            stage.nextButton.requestFocus();
        } else if (move.kind == AppContainerPagerMath.MOVE_CELL) {
            if (move.page != currentPage) {
                turnPage(move.page - currentPage, true, move.indexInPage);
            } else {
                stage.focusCellAt(move.indexInPage);
            }
        }
        return true;
    }

    private void updatePanelBounds(int w, int h) {
        if (w <= 0 || h <= 0) return;
        Resources res = getResources();
        LayoutParams lp = (LayoutParams) panelCard.getLayoutParams();
        lp.width = AppContainerPagerMath.floatPanelWidthFor(
                w, res.getDisplayMetrics().widthPixels);
        lp.height = AppContainerPagerMath.floatPanelHeight(
                h, topSafeInsetPx, lp.bottomMargin,
                res.getDimensionPixelSize(R.dimen.app_container_float_height));
        panelCard.setLayoutParams(lp);
    }

    /**
     * 展开前就把浮卡宽度定下来：宿主还没完成一次测量时也要按屏宽捎出 84%，
     * 否则首帧会先铺满整屏再跳到 84%（§17 浮卡宽度）。
     */
    private void preLayoutPanelWidth() {
        int w = getWidth() > 0
                ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        LayoutParams lp = (LayoutParams) panelCard.getLayoutParams();
        int target = AppContainerPagerMath.floatPanelWidthFor(w, w);
        if (lp.width != target) {
            lp.width = target;
            panelCard.setLayoutParams(lp);
        }
    }

    private void renderState() {
        updateHeaderCount();
        stage.showMode(state);
        if (state == AppContainerContract.STATE_CONTENT) {
            stage.renderPageItems(apps, currentPage, selectedPackage, flyMode, currentInk);
            renderPageButtons();
            stage.renderIndicator(currentPage, totalPages(), flyMode);
        } else {
            stage.prevButton.setVisibility(GONE);
            stage.nextButton.setVisibility(GONE);
            if (state == AppContainerContract.STATE_EMPTY || state == AppContainerContract.STATE_ERROR) {
                stage.renderStatusBody(state == AppContainerContract.STATE_ERROR,
                        flyMode, currentInk, currentMutedInk, this::triggerRefresh);
            }
        }
    }
    private void updateHeaderCount() {
        if (state == AppContainerContract.STATE_CONTENT || state == AppContainerContract.STATE_EMPTY) {
            stage.countView.setText(getContext().getString(
                    R.string.app_container_count_separator, apps.size()));
        } else {
            stage.countView.setText("");
        }
    }

    private void renderPageButtons() {
        int pages = totalPages();
        boolean multi = pages > 1;
        stage.prevButton.setVisibility(multi ? VISIBLE : INVISIBLE);
        stage.nextButton.setVisibility(multi ? VISIBLE : INVISIBLE);
        stage.prevButton.setEnabled(multi && currentPage > 0);
        stage.nextButton.setEnabled(multi && currentPage < pages - 1);
        stage.prevButton.setFocusable(stage.prevButton.isEnabled());
        stage.nextButton.setFocusable(stage.nextButton.isEnabled());
        stage.prevButton.setAlpha(stage.prevButton.isEnabled() ? 1f : DISABLED_ALPHA);
        stage.nextButton.setAlpha(stage.nextButton.isEnabled() ? 1f : DISABLED_ALPHA);
    }

    private void applyChrome() {
        Resources res = getResources();
        boolean night = SoftGlassScheme.night(flyMode);
        scrimView.setBackgroundColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_SCRIM, flyMode));
        Drawable blurBase = BackdropLuminance.blurredBaseOf(panelCard);
        panelCard.setBackground(CardGlassBackdrop.buildLiquidPanelDrawable(
                panelCard, res, night, GlassArea.MAIN, GlassArea.MAX_FILL_ALPHA,
                res.getDimension(R.dimen.card_radius), blurBase));
        stage.dividerView.setBackgroundColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_DIVIDER, flyMode));
        float btnRadius = res.getDimension(R.dimen.app_container_cell_radius);
        stage.collapseButton.setBackground(
                AppContainerChrome.interactiveCellBackground(res, flyMode, btnRadius, false));
        stage.prevButton.setBackground(
                AppContainerChrome.interactiveCellBackground(res, flyMode, btnRadius, false));
        stage.nextButton.setBackground(
                AppContainerChrome.interactiveCellBackground(res, flyMode, btnRadius, false));
        int ringColor = SoftGlassCardLook.focusColor(res, flyMode);
        FocusBreathMotion.setFocusColor(stage.collapseButton, ringColor);
        FocusBreathMotion.setFocusColor(stage.prevButton, ringColor);
        FocusBreathMotion.setFocusColor(stage.nextButton, ringColor);
        stage.refreshSkeletons(res, flyMode);
    }

    private void refreshInk() {
        Resources res = getResources();
        int ink = AppContainerChrome.adaptivePrimaryInk(
                panelCard, res, flyMode, GlassArea.MAX_FILL_ALPHA);
        int muted = AppContainerChrome.adaptiveMutedInk(res, ink);
        this.currentInk = ink;
        this.currentMutedInk = muted;
        stage.titleView.setTextColor(ink);
        stage.countView.setTextColor(muted);
        stage.collapseLabel.setTextColor(ink);
        stage.collapseGlyph.setGlyphColor(ink);
        stage.prevGlyph.setGlyphColor(ink);
        stage.nextGlyph.setGlyphColor(ink);
        stage.refreshInk(ink, muted);
        stage.refreshStatusInk(ink, muted);
    }

    private void turnPage(int delta, boolean focusCell, int preferredIdx) {
        int pages = totalPages();
        int next = AppContainerPagerMath.clampPage(currentPage + delta, pages);
        if (next == currentPage) return;
        currentPage = next;
        stage.renderPageItems(apps, currentPage, selectedPackage, flyMode, currentInk);
        renderPageButtons();
        stage.renderIndicator(currentPage, pages, flyMode);
        if (focusCell) {
            int onPage = AppContainerPagerMath.pageItemCount(apps.size(), currentPage);
            stage.focusCellAt(Math.max(0, Math.min(preferredIdx, onPage - 1)));
        }
    }

    private void focusInitialTarget() {
        if (state == AppContainerContract.STATE_CONTENT) {
            stage.focusCellAt(0);
            return;
        }
        if ((state == AppContainerContract.STATE_EMPTY || state == AppContainerContract.STATE_ERROR)
                && stage.focusStatusAction()) {
            return;
        }
        stage.collapseButton.requestFocus();
    }

    private int totalPages() {
        return AppContainerPagerMath.pageCount(apps.size());
    }

    private void onAppClicked(AppItem item) {
        if (actionListener != null && item != null) actionListener.onAppActivated(item);
    }

    private void dispatchMenuAction(AppItem item, int action) {
        if (actionListener == null || item == null) return;
        if (action == AppActionMenu.ACTION_INFO) {
            actionListener.onAppInfoRequested(item);
        } else if (action == AppActionMenu.ACTION_RENAME) {
            actionListener.onAppRenameRequested(item);
        } else if (action == AppActionMenu.ACTION_UNINSTALL) {
            actionListener.onAppUninstallRequested(item);
        }
    }

    private void triggerCollapse() {
        if (collapseRequested != null) collapseRequested.run();
    }

    private void triggerRefresh() {
        if (actionListener != null) actionListener.onRefreshRequested();
    }

    private static boolean isDpadDirection(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
    }
}
