package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <p>收口三张图（微信赞赏 / 支付宝赞赏 / QQ 共助群）的采样加载、自适应磨砂玻璃铺底、
 * 旋钮横向焦点衔接，以及点开放大预览。单独成类以守住 {@code AboutPage} 的 500 行阈值，
 * 并保持与 {@code AboutSecretEntry} 相同的单一职责边界。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包 / {@code R}，不碰 {@code domain} / {@code data}。
 */
final class AboutDonateSection {

    static final int KIND_WECHAT = 0;
    static final int KIND_ALIPAY = 1;
    static final int KIND_QQ = 2;

    private static final int THUMB_MAX_PX = 320;
    private static final int ZOOM_MAX_PX = 960;

    interface OnQrSelectListener {
        void onSelect(int kind, View anchor);
    }

    private static final int[] DRAWABLE_RES = {
            R.drawable.donate_wechat,
            R.drawable.donate_alipay,
            R.drawable.donate_qq,
    };

    private static final int[] TITLE_RES = {
            R.string.about_donate_wechat_title,
            R.string.about_donate_alipay_title,
            R.string.about_donate_qq_title,
    };

    private static final int[] LABEL_RES = {
            R.string.about_donate_wechat_label,
            R.string.about_donate_alipay_label,
            R.string.about_donate_qq_label,
    };

    private static final int[] CARD_IDS = {
            R.id.btn_about_donate_wechat,
            R.id.btn_about_donate_alipay,
            R.id.btn_about_donate_qq,
    };

    private static final int[] IMAGE_IDS = {
            R.id.iv_about_donate_wechat,
            R.id.iv_about_donate_alipay,
            R.id.iv_about_donate_qq,
    };

    private static final int SCROLL_REALIGN_DELAY_MS = 120;
    private static final int SCROLL_REBUILD_DELTA_PX = 8;

    private final View page;
    private final ScrollView listScroll;
    private final View section;
    private final View zoomContainer;
    private final ImageView zoomImage;
    private final TextView zoomTitle;
    private final View zoomBackButton;
    private final Bitmap[] thumbBitmaps = new Bitmap[DRAWABLE_RES.length];
    private Bitmap zoomBitmap;

    private boolean hasSectionSnapshot;
    private boolean lastSectionNight;
    private int lastSectionWidth;
    private int lastSectionHeight;
    private int lastSectionTopOnScreen = Integer.MIN_VALUE;
    private boolean scrollHooked;

    private final Runnable scrollRealignTask = new Runnable() {
        @Override
        public void run() {
            if (section != null && section.getWindowToken() != null) {
                refreshSectionIfNeeded(PageNightMode.isNight(), true);
            }
        }
    };

    private final ViewTreeObserver.OnScrollChangedListener scrollListener =
            new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (section == null || listScroll == null
                            || listScroll.getVisibility() != View.VISIBLE) {
                        return;
                    }
                    boolean night = PageNightMode.isNight();
                    if (!BlurGlassPanel.hasFrostedBackground(section) && isSectionOnScreen()) {
                        refreshSectionIfNeeded(night, true);
                        return;
                    }
                    section.removeCallbacks(scrollRealignTask);
                    section.postDelayed(scrollRealignTask, SCROLL_REALIGN_DELAY_MS);
                }
            };

    private boolean hasZoomSnapshot;
    private boolean lastZoomNight;
    private int lastZoomWidth;
    private int lastZoomHeight;

    private AboutDonateSection(View page) {
        this.page = page;
        this.listScroll = page == null ? null : (ScrollView) page.findViewById(R.id.about_list_scroll);
        this.section = page == null ? null : page.findViewById(R.id.about_section_donate);
        this.zoomContainer = page == null ? null : page.findViewById(R.id.about_qr_zoom_container);
        this.zoomImage = page == null ? null : (ImageView) page.findViewById(R.id.iv_about_qr_zoom);
        this.zoomTitle = page == null ? null : (TextView) page.findViewById(R.id.tv_about_qr_zoom_title);
        this.zoomBackButton = page == null ? null : page.findViewById(R.id.btn_about_qr_back);
    }

    static AboutDonateSection attach(View page, final OnQrSelectListener onSelect,
                                     final Runnable onBack) {
        AboutDonateSection helper = new AboutDonateSection(page);
        if (page == null || page.getContext() == null) {
            return helper;
        }
        helper.bindCards(onSelect);
        helper.bindZoomActions(onBack);
        helper.bindScrollRealign();
        return helper;
    }

    static boolean isValidKind(int kind) {
        return kind >= 0 && kind < DRAWABLE_RES.length;
    }

    static int drawableResOf(int kind) {
        return isValidKind(kind) ? DRAWABLE_RES[kind] : 0;
    }

    static int titleResOf(int kind) {
        return isValidKind(kind) ? TITLE_RES[kind] : 0;
    }

    static int labelResOf(int kind) {
        return isValidKind(kind) ? LABEL_RES[kind] : 0;
    }

    private void bindCards(final OnQrSelectListener onSelect) {
        Resources res = page.getResources();
        View[] cards = new View[CARD_IDS.length];
        for (int i = 0; i < CARD_IDS.length; i++) {
            final int kind = i;
            final View card = page.findViewById(CARD_IDS[i]);
            cards[i] = card;
            ImageView img = (ImageView) page.findViewById(IMAGE_IDS[i]);
            if (img != null) {
                thumbBitmaps[i] = decodeSampled(res, DRAWABLE_RES[i], THUMB_MAX_PX);
                if (thumbBitmaps[i] != null) {
                    img.setImageBitmap(thumbBitmaps[i]);
                } else {
                    img.setImageResource(DRAWABLE_RES[i]);
                }
            }
            if (card != null && onSelect != null) {
                card.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onSelect.onSelect(kind, card);
                    }
                });
            }
        }
        linkHorizontalFocus(cards);
    }

    private static void linkHorizontalFocus(View[] cards) {
        for (int i = 0; i < cards.length; i++) {
            View cur = cards[i];
            if (cur == null) {
                continue;
            }
            if (i > 0 && cards[i - 1] != null) {
                cur.setNextFocusLeftId(cards[i - 1].getId());
            }
            if (i + 1 < cards.length && cards[i + 1] != null) {
                cur.setNextFocusRightId(cards[i + 1].getId());
            }
        }
    }

    private void bindZoomActions(final Runnable onBack) {
        if (onBack == null) {
            return;
        }
        View.OnClickListener backClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBack.run();
            }
        };
        if (zoomBackButton != null) {
            zoomBackButton.setOnClickListener(backClick);
        }
        if (zoomImage != null) {
            zoomImage.setOnClickListener(backClick);
        }
    }

    void applyStyle(boolean night) {
        if (page == null || page.getContext() == null) {
            return;
        }
        InputFillTokens.paintChrome(page.findViewById(R.id.btn_about_close), night);
        InputFillTokens.paintChrome(page.findViewById(R.id.btn_about_back), night);
        applySectionFrosted(night);
        applyZoomFrosted(night);
    }

    private void bindScrollRealign() {
        if (listScroll == null || scrollHooked) {
            return;
        }
        scrollHooked = true;
        listScroll.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
    }

    private boolean isSectionOnScreen() {
        if (section == null || section.getWidth() <= 0 || section.getHeight() <= 0) {
            return false;
        }
        int[] loc = new int[2];
        section.getLocationOnScreen(loc);
        int screenH = section.getResources().getDisplayMetrics().heightPixels;
        return loc[1] < screenH && loc[1] + section.getHeight() > 0;
    }

    private void applySectionFrosted(boolean night) {
        refreshSectionIfNeeded(night, false);
    }

    private void refreshSectionIfNeeded(boolean night, boolean fromScroll) {
        if (section == null) {
            return;
        }
        int w = section.getWidth();
        int h = section.getHeight();
        int[] loc = new int[2];
        section.getLocationOnScreen(loc);
        int top = loc[1];
        boolean sameSizeAndTier = hasSectionSnapshot && lastSectionNight == night
                && lastSectionWidth == w && lastSectionHeight == h;
        if (sameSizeAndTier) {
            boolean needFrosted = !BlurGlassPanel.hasFrostedBackground(section) && isSectionOnScreen();
            boolean movedEnough = fromScroll && isSectionOnScreen()
                    && Math.abs(top - lastSectionTopOnScreen) >= SCROLL_REBUILD_DELTA_PX;
            if (!needFrosted && !movedEnough) {
                return;
            }
        }
        hasSectionSnapshot = true;
        lastSectionNight = night;
        lastSectionWidth = w;
        lastSectionHeight = h;
        lastSectionTopOnScreen = top;

        int pad = PagePanelStyle.panelPaddingPx(section.getResources());
        section.setPadding(pad, pad, pad, pad);
        PagePanelStyle.applySectionGap(section, isFirstSection(section));
        PageTextPalette.apply(section, night);
        LocalTextBackdrop.applyFrostedGlass(section, night, false, null);
        applyCardSelectors(night);
    }

    private static boolean isFirstSection(View section) {
        if (section == null) {
            return false;
        }
        ViewParent parent = section.getParent();
        return parent instanceof ViewGroup && ((ViewGroup) parent).getChildAt(0) == section;
    }

    private void applyCardSelectors(boolean night) {
        int selectorRes = night ? R.drawable.bg_item_selector_night : R.drawable.bg_item_selector;
        for (int cardId : CARD_IDS) {
            View card = page.findViewById(cardId);
            if (card == null) {
                continue;
            }
            int pl = card.getPaddingLeft();
            int pt = card.getPaddingTop();
            int pr = card.getPaddingRight();
            int pb = card.getPaddingBottom();
            card.setBackgroundResource(selectorRes);
            card.setPadding(pl, pt, pr, pb);
        }
    }

    private void applyZoomFrosted(boolean night) {
        if (zoomContainer == null || zoomContainer.getVisibility() != View.VISIBLE) {
            return;
        }
        int w = zoomContainer.getWidth();
        int h = zoomContainer.getHeight();
        if (hasZoomSnapshot && lastZoomNight == night
                && lastZoomWidth == w && lastZoomHeight == h) {
            return;
        }
        hasZoomSnapshot = true;
        lastZoomNight = night;
        lastZoomWidth = w;
        lastZoomHeight = h;

        int pad = PagePanelStyle.panelPaddingPx(zoomContainer.getResources());
        zoomContainer.setPadding(pad, pad, pad, pad);
        PageTextPalette.apply(zoomContainer, night);
        LocalTextBackdrop.applyFrostedGlass(zoomContainer, night, false, null);
        InputFillTokens.paintChrome(zoomBackButton, night);
    }

    void showZoom(int kind, boolean night) {
        if (page == null || page.getContext() == null || !isValidKind(kind)) {
            return;
        }
        if (zoomTitle != null) {
            zoomTitle.setText(TITLE_RES[kind]);
        }
        if (zoomImage != null) {
            releaseZoomBitmap();
            zoomBitmap = decodeSampled(page.getResources(), DRAWABLE_RES[kind], ZOOM_MAX_PX);
            if (zoomBitmap != null) {
                zoomImage.setImageBitmap(zoomBitmap);
            } else {
                zoomImage.setImageResource(DRAWABLE_RES[kind]);
            }
            zoomImage.setContentDescription(page.getContext().getString(TITLE_RES[kind]));
        }
        hasZoomSnapshot = false;
        applyZoomFrosted(night);
        if (zoomBackButton != null) {
            zoomBackButton.requestFocus();
        }
    }

    void releaseZoomBitmap() {
        if (zoomImage != null) {
            zoomImage.setImageDrawable(null);
        }
        if (zoomBitmap != null && !zoomBitmap.isRecycled()) {
            zoomBitmap.recycle();
        }
        zoomBitmap = null;
    }

    void release() {
        if (section != null) {
            section.removeCallbacks(scrollRealignTask);
        }
        if (scrollHooked && listScroll != null) {
            ViewTreeObserver vto = listScroll.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.removeOnScrollChangedListener(scrollListener);
            }
            scrollHooked = false;
        }
        releaseZoomBitmap();
        for (int i = 0; i < thumbBitmaps.length; i++) {
            ImageView img = page == null ? null : (ImageView) page.findViewById(IMAGE_IDS[i]);
            if (img != null) {
                img.setImageDrawable(null);
            }
            if (thumbBitmaps[i] != null && !thumbBitmaps[i].isRecycled()) {
                thumbBitmaps[i].recycle();
            }
            thumbBitmaps[i] = null;
        }
    }

    private static Bitmap decodeSampled(Resources res, int resId, int maxSidePx) {
        if (res == null || resId == 0 || maxSidePx <= 0) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(res, resId, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        while (longest / sample > maxSidePx) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeResource(res, resId, opts);
    }
}
