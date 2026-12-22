package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.HvacPanelManager;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.FrostedFocusCard;

/**
 *
 * <p>与胎压监测卡同一视觉体系：固定矮条横向磨砂玻璃卡片 + 1dp 边线 + 2dp 焦点环，
 * 顶部单行标题与当前座位实时风量（不再把裸字直接压在深色壁纸上），
 * 主体区放自绘车厢气流轮廓；接入 {@link AdaptiveGlassCard} 以共享桌面模糊壁纸。
 */
final class CabinFlowBlock {

    private static final float TITLE_SP = 12f;
    private static final float STATUS_SP = 11f;

    private final LinearLayout root;
    private final LinearLayout headerRow;
    private final TextView titleText;
    private final TextView statusText;
    private final CabinFlowView cabinView;

    private int dayNightMode = DayNightHelper.MODE_DAY;
    private Drawable latestBlurBase;

    private final AdaptiveGlassCard glassCard = new AdaptiveGlassCard() {
        @Override
        public View glassSurface() {
            return root;
        }

        public TextView primaryText() {
            return titleText;
        }

        public TextView secondaryText() {
            return statusText;
        }

        @Override
        public boolean isSoftGlassLook() {
            return true;
        }

        @Override
        public void setBackdrop(int alpha, Drawable blurredBase) {
            latestBlurBase = blurredBase;
            applyFrostedSurface();
        }
    };

    CabinFlowBlock(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        int padH = Math.round(12f * density);
        int padV = Math.round(8f * density);

        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padH, padV, padH, padV);
        root.setAddStatesFromChildren(true);

        headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        titleText = new TextView(context);
        titleText.setText(R.string.cabin_title);
        titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_SP);
        titleText.setTypeface(Typeface.DEFAULT_BOLD);
        titleText.setIncludeFontPadding(false);
        titleText.setSingleLine(true);

        statusText = new TextView(context);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, STATUS_SP);
        statusText.setIncludeFontPadding(false);
        statusText.setSingleLine(true);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        statusText.setGravity(Gravity.END);

        headerRow.addView(titleText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        statusLp.setMarginStart(Math.round(8f * density));
        headerRow.addView(statusText, statusLp);
        headerRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HvacPanelManager.show(root.getContext());
            }
        });

        cabinView = new CabinFlowView(context);
        root.addView(headerRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams viewLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        viewLp.topMargin = Math.round(2f * density);
        root.addView(cabinView, viewLp);

        bindListeners();
        renderStatus();
        applyFrostedSurface();
    }

    private void bindListeners() {
        cabinView.setSeatListener(new CabinFlowView.SeatListener() {
            @Override
            public void onSeatFocused(int seat) {
                renderStatus();
            }

            @Override
            public void onSeatToggled(int seat, boolean active, int fan) {
                renderStatus();
            }

            @Override
            public void onPanelRequested() {
                HvacPanelManager.show(root.getContext());
            }
        });
    }

    View view() {
        return root;
    }

    CabinFlowView cabinView() {
        return cabinView;
    }

    AdaptiveGlassCard glassCard() {
        return glassCard;
    }

    void setDayNightMode(int dayNightMode) {
        this.dayNightMode = dayNightMode;
        cabinView.setDayNightMode(dayNightMode);
        applyFrostedSurface();
    }

    private void applyFrostedSurface() {
        boolean night = DayNightHelper.isNightMode(dayNightMode);
        Resources res = root.getResources();
        if (res != null) {
            int pColor = res.getColor(night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day);
            int sColor = res.getColor(night ? R.color.sg_text_secondary_night : R.color.sg_text_secondary_day);
            titleText.setTextColor(pColor);
            statusText.setTextColor(sColor);
        }
        FrostedFocusCard.apply(root, night, latestBlurBase, new Runnable() {
            @Override
            public void run() {
                if (titleText != null) {
                    cabinView.setAdaptiveInk(titleText.getCurrentTextColor());
                }
            }
        });
    }

    private void renderStatus() {
        Context context = root.getContext();
        if (context == null) {
            return;
        }
        int seat = cabinView.focusedSeat();
        String name = seatLabel(context, seat);
        if (!cabinView.isSeatActive(seat)) {
            statusText.setText(context.getString(R.string.cabin_seat_status_off, name)
                    + " · " + context.getString(R.string.cabin_flow_idle));
            return;
        }
        statusText.setText(context.getString(R.string.cabin_seat_status_on, name,
                cabinView.fanOf(seat)));
    }

    private static String seatLabel(Context context, int seat) {
        int res = seat == CabinGeometry.SEAT_DRIVER ? R.string.cabin_seat_driver
                : seat == CabinGeometry.SEAT_PASSENGER ? R.string.cabin_seat_passenger
                : seat == CabinGeometry.SEAT_REAR_LEFT ? R.string.cabin_seat_rear_left
                : R.string.cabin_seat_rear_right;
        return context.getString(res);
    }
}
