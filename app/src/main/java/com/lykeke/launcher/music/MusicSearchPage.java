package com.lykeke.launcher.music;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedFocusCard;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;
import com.lykeke.launcher.ui.InputFillTokens;
import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.ThemedSpinner;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 在线音乐搜索页（{@code PageOverlay} 承载）。
 *
 * <p>整页与结果行统一走液态玻璃：页玻璃由 {@link PageGlassBinder} 铺（模糊 + 折射 + 1dp 发丝边
 * + 顶高光），结果行玻璃由 {@link FrostedFocusCard} 铺（圆角、发丝边、高光与按压/焦点态）。
 * 页与行再叠一层基于模糊壁纸的自适应磨砂压面（暗处不加厚、亮散景局部加厚），
 * 所有压在玻璃上的字色都在 {@link #refreshGlassContent()} 最后一步按 {@link GlassTextInk}
 * 实测最不利面亮度挑墨，次/弱字对比不足 4.5 自动升主字，不被 {@code applyFrostedInk} 覆盖。
 */
public class MusicSearchPage extends LinearLayout {

    private static final long REFRESH_DEBOUNCE_MS = 100L;

    private final PageGlassBinder glass;
    private final MusicGlassTints.Ref pageTint = new MusicGlassTints.Ref();
    private final MusicGlassTints.Ref lyricTint = new MusicGlassTints.Ref();
    private final Map<View, MusicGlassTints.Ref> rowTints =
            new WeakHashMap<View, MusicGlassTints.Ref>();
    private boolean contentRefreshPosted;
    private View.OnLayoutChangeListener spinnerLayoutListener;
    private View.OnLayoutChangeListener pageLayoutListener;
    private ViewTreeObserver.OnScrollChangedListener scrollListener;
    private ViewTreeObserver scrollObserver;

    private final Runnable contentRefreshTask = new Runnable() {
        @Override
        public void run() {
            contentRefreshPosted = false;
            refreshGlassContent();
        }
    };

    public MusicSearchPage(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_music_search, this, true);
        glass = new PageGlassBinder(this, R.id.music_search_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        refreshGlassContent();
                    }
                });
        glass.bind();
        linkFocusChain();
        watchDynamicRows();
        watchScrollAndLayout();
        refreshGlassContent();
    }

    /** 关页摘监听与待执行任务，防泄漏。 */
    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(contentRefreshTask);
        contentRefreshPosted = false;
        if (spinnerLayoutListener != null) {
            Spinner source = (Spinner) findViewById(R.id.spSource);
            if (source != null) {
                source.removeOnLayoutChangeListener(spinnerLayoutListener);
            }
            spinnerLayoutListener = null;
        }
        if (pageLayoutListener != null) {
            removeOnLayoutChangeListener(pageLayoutListener);
            pageLayoutListener = null;
        }
        if (scrollListener != null && scrollObserver != null && scrollObserver.isAlive()) {
            scrollObserver.removeOnScrollChangedListener(scrollListener);
        }
        scrollListener = null;
        scrollObserver = null;
        rowTints.clear();
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    /** 方向键链只在「输入框 / 下拉 / 搜索」三站闭合，避免方向键掉进结果区空转。 */
    private void linkFocusChain() {
        FocusChain.link(this, findViewById(R.id.etKeyword), findViewById(R.id.btnSearch));
    }

    /** 动态增删结果行 / 歌词行时合并成一次刷新（helper 回调之外的双保险）。 */
    private void watchDynamicRows() {
        attachHierarchyWatcher((ViewGroup) findViewById(R.id.lyricSongs));
        attachHierarchyWatcher((ViewGroup) findViewById(R.id.lyricLines));
        Spinner source = (Spinner) findViewById(R.id.spSource);
        if (source != null) {
            spinnerLayoutListener = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    applySpinnerInk(v, PageNightMode.isNight());
                }
            };
            source.addOnLayoutChangeListener(spinnerLayoutListener);
        }
    }

    /** ScrollView 内滚动后行与歌词屏幕位置变化：停稳后重铺行压面并重算墨水面亮度。 */
    private void watchScrollAndLayout() {
        scrollListener = new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                scheduleContentRefresh();
            }
        };
        scrollObserver = getViewTreeObserver();
        scrollObserver.addOnScrollChangedListener(scrollListener);
        pageLayoutListener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                scheduleContentRefresh();
            }
        };
        addOnLayoutChangeListener(pageLayoutListener);
    }

    private void attachHierarchyWatcher(ViewGroup box) {
        if (box == null) {
            return;
        }
        box.setOnHierarchyChangeListener(new OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {
                scheduleContentRefresh();
            }

            @Override
            public void onChildViewRemoved(View parent, View child) {
                scheduleContentRefresh();
            }
        });
    }

    private void scheduleContentRefresh() {
        removeCallbacks(contentRefreshTask);
        contentRefreshPosted = true;
        postDelayed(contentRefreshTask, REFRESH_DEBOUNCE_MS);
    }

    /**
     * 本页玻璃样式唯一集中入口：先控件底、页压面、行玻璃与行压面，最后统一刷自适应墨色。
     */
    public void refreshGlassContent() {
        boolean night = PageNightMode.isNight();
        styleControls(night);
        MusicGlassTints.applyPageTint(this, pageTint, night);
        styleSongRows(night);
        styleLyricGlass(night);
        applyGlassInk(night);
    }

    private void styleLyricGlass(boolean night) {
        final View panel = findViewById(R.id.lyricGlassPanel);
        if (panel == null) {
            return;
        }
        ViewGroup lyricBox = (ViewGroup) findViewById(R.id.lyricLines);
        boolean hasContent = tvOf(R.id.tvLyricTitle).getVisibility() == View.VISIBLE
                || (lyricBox != null && lyricBox.getChildCount() > 0);
        panel.setVisibility(hasContent ? View.VISIBLE : View.GONE);
        if (!hasContent || MusicGlassTints.isCurrent(panel, lyricTint, night, true)) {
            return;
        }
        FrostedFocusCard.apply(panel, night, null, new Runnable() {
            @Override
            public void run() {
                applyLyricGlassNow(panel);
            }
        });
    }

    private void applyLyricGlassNow(View panel) {
        boolean night = PageNightMode.isNight();
        MusicGlassTints.applyRowTint(panel, lyricTint, night);
        applyLyricInk(night, GlassTextInk.glassLayers(getResources(), night, GlassArea.MAIN));
        panel.invalidate();
    }

    /** 按钮、输入框、来源下拉与下拉弹层的玻璃底（不动 padding，不动 enabled 状态）。 */
    private void styleControls(boolean night) {
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btnSearch), night, false);
        setGlassInputBackground(findViewById(R.id.etKeyword), night);
        View source = findViewById(R.id.spSource);
        if (source instanceof Spinner) {
            setGlassInputBackground(source, night);
            styleSpinner(((Spinner) source), night);
        }
    }

    private void styleSpinner(Spinner spinner, boolean night) {
        if (spinner.getAdapter() instanceof ThemedSpinner.Adapter) {
            ((ThemedSpinner.Adapter) spinner.getAdapter()).applyMode(night ? 1 : 0);
        }
        // 弹层背景与行文字成对：夜间 input 深底配浅字；日间浅冰蓝玻璃底配 ThemedSpinner 深字，对比 ≥15:1。
        if (night) {
            spinner.setPopupBackgroundResource(InputFillTokens.fillFor(true));
        } else {
            float density = getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.rgb(192, 246, 250));
            bg.setCornerRadius(8f * density);
            bg.setStroke(Math.max(1, Math.round(density)), Color.argb(36, 0, 0, 0));
            spinner.setPopupBackgroundDrawable(bg);
        }
    }

    private void setGlassInputBackground(View field, boolean night) {
        if (field == null) {
            return;
        }
        int l = field.getPaddingLeft();
        int t = field.getPaddingTop();
        int r = field.getPaddingRight();
        int b = field.getPaddingBottom();
        field.setBackgroundResource(night
                ? R.drawable.bg_music_sources_input_night
                : R.drawable.bg_music_sources_input_day);
        field.setPadding(l, t, r, b);
    }

    /** 结果行统一挂 FrostedFocusCard 玻璃行底（位置/档位不变时幂等复用，不重复重铺）。 */
    private void styleSongRows(boolean night) {
        ViewGroup songBox = (ViewGroup) findViewById(R.id.lyricSongs);
        if (songBox == null) {
            return;
        }
        for (int i = 0; i < songBox.getChildCount(); i++) {
            final View row = songBox.getChildAt(i);
            if (MusicGlassTints.isCurrent(row, refForRow(row), night, true)) {
                continue;
            }
            FrostedFocusCard.apply(row, night, null, new Runnable() {
                @Override
                public void run() {
                    applyRowGlassNow(row);
                }
            });
        }
    }

    private void applyRowGlassNow(View row) {
        boolean night = PageNightMode.isNight();
        MusicGlassTints.applyRowTint(row, refForRow(row), night);
        applyRowInk(row, night);
        row.invalidate();
    }

    private MusicGlassTints.Ref refForRow(View row) {
        MusicGlassTints.Ref ref = rowTints.get(row);
        if (ref == null) {
            ref = new MusicGlassTints.Ref();
            rowTints.put(row, ref);
        }
        return ref;
    }

    /** 所有玻璃面上的文字收口：全部走 GlassTextInk，任何自适应之后不再改字色。 */
    private void applyGlassInk(boolean night) {
        Resources res = getResources();
        int[] pageLayers = GlassTextInk.glassLayers(res, night, GlassArea.MAIN);
        MusicGlassTints.applyTintInk(this, pageTint, tvOf(R.id.tvSearchTitle), night, true, pageLayers);
        MusicGlassTints.applyTintInk(this, pageTint, tvOf(R.id.tvSearchIntro), night, false, pageLayers);
        MusicGlassTints.applyTintInk(this, pageTint, tvOf(R.id.tvStatus), night, false, pageLayers);
        applyLyricInk(night, pageLayers);
        ViewGroup songBox = (ViewGroup) findViewById(R.id.lyricSongs);
        if (songBox != null) {
            for (int i = 0; i < songBox.getChildCount(); i++) {
                applyRowInk(songBox.getChildAt(i), night);
            }
        }
        applyControlInk(night);
    }

    private TextView tvOf(int id) {
        return (TextView) findViewById(id);
    }

    private void applyLyricInk(boolean night, int[] pageLayers) {
        View panel = findViewById(R.id.lyricGlassPanel);
        View surface = panel != null ? panel : this;
        MusicGlassTints.Ref ref = panel != null ? lyricTint : pageTint;
        MusicGlassTints.applyTintInk(surface, ref, tvOf(R.id.tvLyricTitle), night, true, pageLayers);
        ViewGroup lyricBox = (ViewGroup) findViewById(R.id.lyricLines);
        if (lyricBox == null) {
            return;
        }
        for (int i = 0; i < lyricBox.getChildCount(); i++) {
            View child = lyricBox.getChildAt(i);
            if (child instanceof TextView) {
                MusicGlassTints.applyTintInk(surface, ref, (TextView) child, night, true, pageLayers);
            }
        }
    }

    private void applyControlInk(boolean night) {
        Resources res = this.getResources();
        int[] controlLayers = GlassTextInk.glassLayers(res, night, GlassArea.MAIN, GlassArea.NAV);
        View search = findViewById(R.id.btnSearch);
        if (search instanceof TextView) {
            TextView btn = (TextView) search;
            btn.setTextColor(MusicGlassTints.controlInk(this, pageTint, search, btn,
                    night, true, controlLayers));
        }
        View keyword = findViewById(R.id.etKeyword);
        if (keyword instanceof EditText) {
            EditText field = (EditText) keyword;
            field.setTextColor(MusicGlassTints.controlInk(this, pageTint, field, field,
                    night, true, controlLayers));
            field.setHintTextColor(MusicGlassTints.controlInk(this, pageTint, field, field,
                    night, false, controlLayers));
        }
        View source = findViewById(R.id.spSource);
        if (source instanceof Spinner) {
            applySpinnerInk(source, night);
        }
    }

    private void applySpinnerInk(View spinnerView, boolean night) {
        if (!(spinnerView instanceof Spinner)) {
            return;
        }
        View selected = ((Spinner) spinnerView).getSelectedView();
        if (selected != null) {
            int[] layers = GlassTextInk.glassLayers(spinnerView.getResources(),
                    night, GlassArea.MAIN, GlassArea.NAV);
            applySpinnerInkRecursive(spinnerView, selected, night, layers);
        }
    }

    private void applySpinnerInkRecursive(View control, View node, boolean night, int[] layers) {
        if (node instanceof TextView) {
            TextView tv = (TextView) node;
            tv.setTextColor(MusicGlassTints.controlInk(this, pageTint, control, tv,
                    night, true, layers));
        } else if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                applySpinnerInkRecursive(control, group.getChildAt(i), night, layers);
            }
        }
    }

    /** 行字色以行自身 tint 合成面（行玻璃 + 行压面）算最不利面亮度，未铺成时走层序兜底。 */
    private void applyRowInk(View row, boolean night) {
        if (row == null) {
            return;
        }
        int[] rowLayers = GlassTextInk.glassLayers(getResources(), night,
                GlassArea.MAIN, GlassArea.MAIN);
        MusicGlassTints.Ref ref = refForRow(row);
        int[] ids = {R.id.tvTitle, R.id.tvRank, R.id.tvArtist, R.id.tvDuration, R.id.tvSource};
        for (int id : ids) {
            MusicGlassTints.applyTintInk(row, ref, (TextView) row.findViewById(id),
                    night, true, rowLayers);
        }
    }
}
