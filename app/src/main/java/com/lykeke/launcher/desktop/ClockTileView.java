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
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 迷你时钟小磁贴（{@code clock}，1×1 档）。
 *
 * <p>只渲染时间与日期两个文案，文案由 {@link WallpaperModeView} 统一格式化后灌进来——
 * 桌面上那块大字时间和这块小磁贴必须同一份格式，不在两处各写一遍。
 *
 * <p>本类不读时钟、不读配置、不落盘、不联网，也没有自己的定时器：壁纸模式的 30 秒
 * ticker 刷新大字时间时顺手刷新这里。文案全部自绘，不引用任何外部图标或位图。
 *
 * <p>配色跟随桌面日夜档：卡片底与两行文字都走日夜双值。
 */
public class ClockTileView extends LinearLayout implements AdaptiveGlassCard {

    private static final int PADDING_DP = 10;

    private boolean flyLook;

    private final TextView timeView;

    private final TextView dateView;

    /** 当前是否日间档，默认与桌面出厂浅色档一致。 */
    private boolean day = true;

    public ClockTileView(Context context) {
        this(context, null);
    }

    public ClockTileView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        int pad = Math.round(PADDING_DP * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        // 纯展示磁贴：没有可执行动作，因此不占焦点落点。
        // 让它可获焦会在方向键遍历里多出一个「按确认键什么也不会发生」的空档，
        // 也会改变 Dock 与磁贴的既有落点顺序。
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        timeView = newText(R.dimen.text_number_main, true);
        dateView = newText(R.dimen.text_card_body, false);
        addView(timeView);
        addView(dateView);
        setDayNightMode(DayNightHelper.MODE_DAY);   // 出厂档与桌面浅色档一致，日夜切换由宿主推下来
        setClock("00:00", "—");
    }

    /**
     * 刷新时间与日期文案。
     *
     * @param time 已格式化的时间（如 {@code 08:15}）
     * @param date 已格式化的日期（如 {@code 3月7日 周五}）
     */
    public void setClock(String time, String date) {
        timeView.setText(time == null ? "" : time);
        dateView.setText(date == null ? "" : date);
    }

    /**
     * 日夜主题切换：日间档浅色底 + 深字，夜间档深色底 + 浅字。
     *
     * <p>本磁贴自带底色，连底一起换；底色与文字色都在这一处落，别处不再各改一半。</p>
     */
    public void setDayNightMode(int dayNightMode) {
        day = DayNightHelper.isDayMode(dayNightMode);
        if (flyLook) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        applyPalette();
        setBackgroundResource(day
                ? R.drawable.bg_card_light_selector : R.drawable.bg_card_night_selector);
        // 玻璃只盖一层背景：开关关或本机不能模糊时零动作，回到上面那张日夜选择器
        PagePanelStyle.applyGlassBackground(this, !day);
    }

    /** 唯一的日夜上色点：两行文字都在这里换，背景由 {@link #setDayNightMode(int)} 单独负责。 */
    private void applyPalette() {
        timeView.setTextColor(getResources().getColor(
                day ? R.color.text_primary_light : R.color.fg_night));
        dateView.setTextColor(getResources().getColor(
                day ? R.color.text_muted_light : R.color.muted_fg_night));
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
        timeView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        dateView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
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
     * @return 时间视图（这块磁贴上最大的一处读数）
     */
    public TextView primaryText() {
        return timeView;
    }

    /**
     *
     * <p>弱文字档（{@code sg_text_muted_*}）是按白底调的；照片壁纸上卡片底是中灰，
     * 那一档压上去低于次文字的 3.0 门槛（实测 2.61:1）。
     * 登记给 {@link CardBackdropHost}，由宿主按可读性底线兜底。
     *
     * @return 日期视图
     */
    public TextView secondaryText() {
        return dateView;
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

    /** 建文本行：字号取 dimens 字号档，颜色统一交给 {@link #applyPalette()}。 */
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
