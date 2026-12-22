package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.mileage.MileageSnapshot;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 里程小磁贴（{@code mileage}，1×1 档，照 {@link ClockTileView} 的范式）。
 *
 * <p>三行：标题 + 总里程 + 小计里程。数据由 {@link MileageHost} 推
 * {@link MileageSnapshot} 进来——本类不连 OBD、不读配置、不落盘、不起线程，
 * 也不认识信号源，只认这一个不可变值对象。
 *
 * <p><b>不可用显示占位符</b>：{@link MileageSnapshot} 的数值字段用
 * {@link MileageSnapshot#UNKNOWN}（-1）表示读不到，本类照 {@link CardRowMapper}
 * 的既有占位口径显示 {@code --}，<b>绝不把 UNKNOWN 显示成 0</b>——
 * 「总里程 0km」是一辆新车，「--」是这台车机读不到，两件事不能混。
 *
 * <p>配色跟随桌面日夜档，与迷你时钟同一套日夜双值；漏换一块会在切换时留一块花卡。
 */
public class MileageTileView extends LinearLayout implements AdaptiveGlassCard {

    private static final int PADDING_DP = 10;

    private boolean flyLook;

    private final TextView titleView;

    private final TextView totalView;

    private final TextView tripView;

    /** 当前是否日间档，默认与桌面出厂浅色档一致。 */
    private boolean day = true;

    public MileageTileView(Context context) {
        this(context, null);
    }

    public MileageTileView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        int pad = Math.round(PADDING_DP * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        // 磁贴是焦点落点：旋钮要能停在它上面（与三块大卡一致）。
        // 焦点描边走 bg_tile_*_selector 的 2dp 聚焦档，1dp 在 1×1 小格上看不清焦点在哪。
        setFocusable(true);
        setFocusableInTouchMode(true);
        titleView = newText(R.dimen.text_card_body, false);
        totalView = newText(R.dimen.text_card_body, true);
        tripView = newText(R.dimen.text_card_body, false);
        titleView.setText(R.string.tile_mileage_title);
        addView(titleView);
        addView(totalView);
        addView(tripView);
        setDayNightMode(DayNightHelper.MODE_DAY);
        updateMileage(null);
    }

    /**
     * 推送一份里程快照。
     *
     * @param snapshot 仪表里程摘要；null 视为「读不到」，两行读数都显示占位符
     */
    public void updateMileage(MileageSnapshot snapshot) {
        totalView.setText(kmText(R.string.card_row_total_mileage,
                snapshot == null ? MileageSnapshot.UNKNOWN : snapshot.totalMileage));
        tripView.setText(kmText(R.string.card_row_trip_mileage,
                snapshot == null ? MileageSnapshot.UNKNOWN : snapshot.tripMileage));
    }

    /**
     * 日夜主题切换：日间档浅色底 + 深字，夜间档深色底 + 浅字。
     *
     * <p>底色与文字色都在这一处落，别处不再各改一半。
     */
    public void setDayNightMode(int dayNightMode) {
        day = DayNightHelper.isDayMode(dayNightMode);
        if (flyLook) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        titleView.setTextColor(getResources().getColor(
                day ? R.color.text_secondary_light : R.color.fg_secondary_night));
        totalView.setTextColor(getResources().getColor(
                day ? R.color.text_primary_light : R.color.fg_night));
        tripView.setTextColor(getResources().getColor(
                day ? R.color.text_muted_light : R.color.muted_fg_night));
        setBackgroundResource(day
                ? R.drawable.bg_tile_light_selector : R.drawable.bg_tile_night_selector);
        // 玻璃只盖一层背景：开关关或本机不能模糊时零动作，回到上面那张日夜选择器
        PagePanelStyle.applyGlassBackground(this, !day);
    }

    /** 里程分项：{@link MileageSnapshot#UNKNOWN} 显示占位符，其余带单位（文案走资源）。 */
    private String kmText(int labelRes, long km) {
        return km < 0
                ? getResources().getString(R.string.card_row_placeholder)
                : getResources().getString(labelRes, km);
    }

    /**
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        flyLook = true;
        setBackgroundResource(SoftGlassScheme.cardGlassRes(mode));
        PagePanelStyle.markSoftGlassSurface(this);
        Resources res = getResources();
        titleView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        totalView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        tripView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
    }

    /**
     *
     * <p>小磁贴的底就刷在它自己身上（没有内容根），因此返回 {@code this}。
     *
     * @return 卡片底所在的视图
     */
    public View glassSurface() {
        return this;
    }

    /**
     *
     * @return 总里程视图（这块磁贴上最大的一处读数）
     */
    public TextView primaryText() {
        return totalView;
    }

    private int backdropAlpha = CardBackdropOpacity.ALPHA_PLAIN;

    private Drawable blurredBase;

    @Override
    public boolean isSoftGlassLook() {
        return flyLook;
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (!flyLook) {
            return;   // 非 柔和玻璃 外观的底是既有浅 / 深选择器，本轮的自适应不碰它
        }
        if (this.backdropAlpha == alpha && java.util.Objects.equals(this.blurredBase, blurredBase)) {
            return;
        }
        this.backdropAlpha = alpha;
        this.blurredBase = blurredBase;
        setBackground(CardGlassBackdrop.build(getResources(), !day, alpha, blurredBase));
    }

    /** 建文本行：字号取 dimens 字号档，颜色统一交给 {@link #setDayNightMode(int)}。 */
    private TextView newText(int textSizeDimen, boolean bold) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(textSizeDimen));
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        if (bold) {
            view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return view;
    }
}
