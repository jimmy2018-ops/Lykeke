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
import com.lykeke.launcher.energy.EnergySnapshot;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 能量小磁贴（{@code energy}，1×1 档，照 {@link ClockTileView} 的范式）。
 *
 * <p>三行：标题 + 电池状态 / 驱动模式 + 续航。数据由 {@link EnergyHost} 推
 * {@link EnergySnapshot} 进来——本类不连厂商车控、不读配置、不落盘、不起线程。
 *
 * <p><b>不写「电量 80%」</b>：820A 厂商车控 SDK 没有当前电量百分比方法
 * （见 {@code energy/EnergySnapshot} 类注释与架构文档 §0.3），
 * {@link EnergySnapshot#batteryStatus} 是<b>提醒状态码</b>不是百分比。
 * 本卡因此只显示状态与驱动模式，读数照 {@link CardRowMapper} 既有口径拼装。
 *
 * <p><b>不可用显示占位符</b>：{@link EnergySnapshot#UNKNOWN}（-1）表示读不到，
 * 显示 {@code --}，<b>绝不显示 0</b>。非插混车型的续航三项恒为 UNKNOWN，两行因此都是占位符。
 *
 * <p>配色跟随桌面日夜档，与迷你时钟同一套日夜双值。
 */
public class EnergyTileView extends LinearLayout implements AdaptiveGlassCard {

    private static final int PADDING_DP = 10;

    private boolean flyLook;

    private final TextView titleView;

    private final TextView statusView;

    private final TextView rangeView;

    /** 当前是否日间档，默认与桌面出厂浅色档一致。 */
    private boolean day = true;

    public EnergyTileView(Context context) {
        this(context, null);
    }

    public EnergyTileView(Context context, AttributeSet attrs) {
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
        statusView = newText(R.dimen.text_card_body, true);
        rangeView = newText(R.dimen.text_card_body, false);
        titleView.setText(R.string.tile_energy_title);
        addView(titleView);
        addView(statusView);
        addView(rangeView);
        setDayNightMode(DayNightHelper.MODE_DAY);
        updateEnergy(null);
    }

    /**
     * 推送一份能量快照。
     *
     * @param snapshot 能量状态摘要；null 视为「读不到」，两行读数都显示占位符
     */
    public void updateEnergy(EnergySnapshot snapshot) {
        String placeholder = getResources().getString(R.string.card_row_placeholder);
        statusView.setText(snapshot == null ? placeholder
                : statusText(snapshot.batteryStatus, snapshot.driveMode));
        rangeView.setText(rangeText(snapshot, placeholder));
    }

    /** 电池状态 + 驱动模式；未知码不退化成 0，落到占位符。 */
    private String statusText(int batteryStatus, int driveMode) {
        String text = CardRowMapper.batteryText(textSource(), batteryStatus, driveMode);
        return text.isEmpty() ? getResources().getString(R.string.card_row_placeholder) : text;
    }

    /** 续航行；非插混车型两项都不可用，直接给占位符，不拼「--·--」。 */
    private String rangeText(EnergySnapshot snapshot, String placeholder) {
        if (snapshot == null || (snapshot.enduranceByEle < 0 && snapshot.enduranceByFuel < 0)) {
            return placeholder;
        }
        return CardRowMapper.rangeText(textSource(),
                snapshot.enduranceByEle, snapshot.enduranceByFuel);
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
        statusView.setTextColor(getResources().getColor(
                day ? R.color.text_primary_light : R.color.fg_night));
        rangeView.setTextColor(getResources().getColor(
                day ? R.color.text_muted_light : R.color.muted_fg_night));
        setBackgroundResource(day
                ? R.drawable.bg_tile_light_selector : R.drawable.bg_tile_night_selector);
        // 玻璃只盖一层背景：开关关或本机不能模糊时零动作，回到上面那张日夜选择器
        PagePanelStyle.applyGlassBackground(this, !day);
    }

    /** 生产路径用包内资源取文案（与车辆卡片同一来源）。 */
    private CardTextSource textSource() {
        return CardTextSource.of(getResources());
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
        statusView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        rangeView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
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
     * @return 状态视图（这块磁贴上最大的一处读数）
     */
    public TextView primaryText() {
        return statusView;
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
