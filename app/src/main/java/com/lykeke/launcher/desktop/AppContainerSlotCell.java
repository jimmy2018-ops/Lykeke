package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassCardLook;

/**
 * 应用容器内的单个应用单元视图（UI 表现层）：复用于闭合态横条（40dp）与展开态疏排格（50dp）。
 *
 * <p>图标经 {@link AppIconPlate} 统一绘制（本应用 {@code com.lykeke.launcher} 不衬白边），
 * 未安装条目压暗至 {@code 0.42f}，选中态在 {@link AppIconPlate} 外扩 2dp 画 1.5dp 纯黑白描边
 * 并叠 {@code sg_accent_soft_*} 底色，焦点态外围叠 2dp 墨环 + 2dp 反向晕带。
 *
 * <p>焦点环画在内容外侧，所以内边距按「四周都要留出焦点环 + 晕带」的尺寸取；
 * 闭合态横条格子多到横向滚动时，行首 / 行尾会多让一份位置，免得第一格与最后一格的
 * 外描边被横条的裁边剪掉。
 */
final class AppContainerSlotCell extends LinearLayout {

    /** 图标板外扩 2dp 绘制选中框时的圆角比例（与 AppIconPlate 一致）。 */
    private static final float ICON_CORNER_RATIO = 0.24f;
    private static final float MISSING_ALPHA = 0.42f;
    private static final String OWN_PACKAGE = "com.lykeke.launcher";

    interface OnCellClickListener {
        void onCellClick(AppItem item);
    }

    interface OnCellLongClickListener {
        void onCellLongClick(AppItem item);
    }

    /**
     * 横条里的空态 / 错误态文字：墨色随玻璃面自适应。
     *
     * <p>它们不是单元，没有自己的 bind 通道，因此只暴露「换墨色」这一个入口。
     */
    static final class InkTarget {
        private final TextView view;

        InkTarget(TextView view) {
            this.view = view;
        }

        void setInkColor(int ink) {
            view.setTextColor(ink);
        }
    }
    private final FrameLayout iconFrame;
    private final ImageView iconView;
    private final TextView labelView;
    private final AppIconPlate plate;
    private final int iconSizePx;
    private final float cornerRadiusPx;
    private final int ringPadPx;
    private final int insetNormalPx;
    private final int insetScrollEdgePx;

    private AppItem item;
    private boolean installed = true;
    private boolean selected;
    private boolean rowEdgeInset;
    private int flyMode = DayNightHelper.MODE_DAY;
    private OnCellClickListener clickListener;
    private OnCellLongClickListener longClickListener;

    /**
     * @param expandedStyle true 走展开态疏排格尺寸，false 走闭合态横条尺寸
     */
    AppContainerSlotCell(Context context, boolean expandedStyle) {
        super(context);
        Resources res = context.getResources();
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        // 焦点环与晕带画在内容边界之外，横条横向滚动时由父级裁边，因此内边距必须让得出来
        setClipChildren(false);
        setClipToPadding(false);

        iconSizePx = res.getDimensionPixelSize(expandedStyle
                ? R.dimen.app_icon_size : R.dimen.app_container_bar_icon_size);
        cornerRadiusPx = res.getDimension(expandedStyle
                ? R.dimen.card_radius : R.dimen.app_container_cell_radius);
        ringPadPx = Math.max(1, Math.round(res.getDimension(R.dimen.glass_focus_width)));
        insetNormalPx = res.getDimensionPixelSize(expandedStyle
                ? R.dimen.app_container_cell_inset_expanded
                : R.dimen.app_container_cell_inset);
        insetScrollEdgePx = res.getDimensionPixelSize(R.dimen.app_container_cell_scroll_edge);

        iconFrame = new FrameLayout(context);
        int frameSide = iconSizePx + ringPadPx * 2;
        addView(iconFrame, new LayoutParams(frameSide, frameSide));

        plate = new AppIconPlate(context);
        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setImageDrawable(plate);
        iconFrame.addView(iconView, new FrameLayout.LayoutParams(
                iconSizePx, iconSizePx, Gravity.CENTER));

        labelView = buildLabelView(context, res, expandedStyle);
        addView(labelView, labelView.getLayoutParams());

        applyPadding();
        bindInteractions();
    }

    private TextView buildLabelView(Context context, Resources res, boolean expandedStyle) {
        TextView tv = new TextView(context);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_body));
        if (expandedStyle) {
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        tv.setShadowLayer(res.getDimension(R.dimen.glass_text_shadow_radius),
                res.getDimension(R.dimen.glass_text_shadow_dx),
                res.getDimension(R.dimen.glass_text_shadow_dy),
                ContextCompat.getColor(context, R.color.wallpaper_text_shadow));
        LayoutParams textLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        textLp.topMargin = res.getDimensionPixelSize(expandedStyle
                ? R.dimen.app_container_label_gap_expanded : R.dimen.app_container_label_gap);
        tv.setLayoutParams(textLp);
        return tv;
    }

    private void bindInteractions() {
        setOnClickListener(v -> {
            if (item != null && clickListener != null) clickListener.onCellClick(item);
        });
        setOnLongClickListener(v -> {
            if (item != null && longClickListener != null) {
                longClickListener.onCellLongClick(item);
                return true;
            }
            return false;
        });
        FocusBreathMotion.bind(this, cornerRadiusPx);
        CardPressFeedback.attach(this);
        applyChrome();
    }

    void bind(AppItem item, Drawable icon, boolean installed, boolean selected) {
        this.item = item;
        this.installed = installed;
        this.selected = selected;
        if (item == null) {
            setVisibility(INVISIBLE);
            setFocusable(false);
            setClickable(false);
            return;
        }
        setVisibility(VISIBLE);
        setFocusable(true);
        setClickable(true);
        String label = item.getLabel() != null ? item.getLabel() : item.getPackageName();
        labelView.setText(label);
        setContentDescription(label);
        plate.setIcon(icon, OWN_PACKAGE.equals(item.getPackageName()));
        setAlpha(installed ? 1f : MISSING_ALPHA);
        applyChrome();
    }

    void setSelectedState(boolean selected) {
        if (this.selected != selected) {
            this.selected = selected;
            applyChrome();
        }
    }

    void setFlyMode(int mode) {
        if (this.flyMode != mode) {
            this.flyMode = mode;
            applyChrome();
        }
    }

    void setInkColor(int inkColor) {
        labelView.setTextColor(inkColor);
    }

    /**
     * 横条滚动时给首尾格多让一点位置：焦点环外描边在行首 / 行尾不会被裁掉。
     */
    void setRowEdgeInset(boolean rowEdge) {
        if (this.rowEdgeInset != rowEdge) {
            this.rowEdgeInset = rowEdge;
            applyPadding();
        }
    }

    AppItem item() {
        return item;
    }

    void setOnCellClickListener(OnCellClickListener l) {
        this.clickListener = l;
    }

    void setOnCellLongClickListener(OnCellLongClickListener l) {
        this.longClickListener = l;
    }

    private void applyPadding() {
        int h = insetNormalPx;
        int v = insetNormalPx;
        if (rowEdgeInset) {
            h = insetNormalPx + insetScrollEdgePx;
        }
        setPadding(h, v, h, v);
    }

    private void applyChrome() {
        Resources res = getResources();
        setBackground(AppContainerChrome.interactiveCellBackground(
                res, flyMode, cornerRadiusPx, selected));
        FocusBreathMotion.setFocusColor(this, SoftGlassCardLook.focusColor(res, flyMode));
        if (selected) {
            float ringRadius = (iconSizePx + ringPadPx * 2) * ICON_CORNER_RATIO;
            iconFrame.setBackground(AppContainerChrome.selectedIconRing(res, flyMode, ringRadius));
        } else {
            iconFrame.setBackground(null);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        FocusBreathMotion.unbind(this);
        super.onDetachedFromWindow();
    }
}
