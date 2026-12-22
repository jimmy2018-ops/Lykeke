package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.energy.EnergySnapshot;
import com.lykeke.launcher.lighting.LightingSnapshot;
import com.lykeke.launcher.mileage.MileageSnapshot;
import com.lykeke.launcher.motion.NumberRollMotion;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardChrome;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 车辆状态卡片视图。
 *
 * <p>只负责渲染与回调：身份行 / 信号行 / 挡位 / 手刹 / 车门 / 续航 / 电量 / 里程 / 灯光。
 * 文本映射全部委托 {@link CardStateMapper}，自身不发网络请求、不读 SharedPreferences、
 * 不调用任何探测类。无数据显示「--」，拿不到车辆信号时显示「本固件未开放车辆信号」，
 * 禁止编造数值。</p>
 *
 * <p>七项读数的行排布在 {@link VehicleReadoutRows}：字号放大到 16sp 后一行放不下，
 * 由它按实测高度自己切一列 / 两列——本类只管把文案按 token 灌进去，一项都不删。</p>
 *
 * <p>数据由 domain 层的 {@code VehicleSignalBinder} 探测后经
 * {@link #setIdentityText} / {@link #showSignalAvailable} / {@link #showSignalUnavailable}
 * 推进来；本类不反向查询绑定器，避免 UI 直连数据层。</p>
 *
 * <p>配色跟随桌面日夜档：卡片底、行标签与读数走日夜双值；信号行另有状态色
 * （可用绿 / 未开放橙），那是功能色，两档共用。</p>
 */
public class VehicleCardView extends LinearLayout implements AdaptiveGlassCard {

    /** 拿不到车辆信号时的如实提示。 */
    public static final String NO_SIGNAL_TEXT = "本固件未开放车辆信号";

    /** 身份不可读时的提示。 */
    public static final String NO_IDENTITY_TEXT = "车辆身份不可读";

    /** 探测进行中的提示。 */
    public static final String PROBING_TEXT = "正在读取车辆信息…";

    /** 信号行状态：muted（探测/清空）/ available（可用 accent）/ unavailable（未开放 warn）。 */
    private static final int SIGNAL_MUTED = 0;
    private static final int SIGNAL_AVAILABLE = 1;
    private static final int SIGNAL_UNAVAILABLE = 2;

    private TextView tvTitle;
    private TextView tvIdentity;
    private TextView tvSignal;
    private VehicleReadoutRows readoutRows;
    /** inflate 进来的根布局：卡片背景与选中描边设在它身上（焦点在它上，外层收不到焦点态）。 */
    private View contentRoot;
    private CardChrome chrome;

    /** 当前是否日间档，默认与桌面出厂浅色档一致。 */
    private boolean day = true;
    private boolean identityHasContent = false;   // 身份行最近是否有内容（决定用 strong / muted）
    private int signalState = SIGNAL_MUTED;        // 信号行最近状态（决定 muted / accent / warn）

    public VehicleCardView(Context context) {
        super(context);
        init(context);
    }

    public VehicleCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_vehicle_card, this, true);
        contentRoot = getChildAt(0);
        chrome = CardChrome.of(contentRoot);      // 早期迭代：卡片底只缓存一份，切档不重建
        tvTitle = findViewById(R.id.tv_vehicle_title);
        tvIdentity = findViewById(R.id.tv_vehicle_identity);
        tvSignal = findViewById(R.id.tv_vehicle_signal);
        readoutRows = buildReadoutRows(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
        CardPressFeedback.attach(this);           // 21+ 水波纹 / 19~20 强调色闪烁，不抢事件
        applyPalette();
        clear();
    }

    /** 七项读数容器：XML 里只留一个空容器，行由本类按 token 建出来。 */
    private VehicleReadoutRows buildReadoutRows(Context context) {
        LinearLayout host = findViewById(R.id.ll_vehicle_rows);
        VehicleReadoutRows rows = new VehicleReadoutRows(context);
        if (host != null) {
            host.addView(rows, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        return rows;
    }

    /**
     * 显示脱敏后的车辆身份。
     *
     * @param identity 已由 domain 层脱敏的文本；null 或空串显示「车辆身份不可读」
     */
    public void setIdentityText(String identity) {
        boolean empty = identity == null || identity.trim().isEmpty();
        identityHasContent = !empty;
        setText(tvIdentity, empty ? NO_IDENTITY_TEXT : identity);
        setTextColor(tvIdentity, empty ? mutedColor() : strongColor());
    }

    /** 探测进行中：身份与信号行都给等待提示，不预填任何假数据。 */
    public void showProbing() {
        identityHasContent = false;
        signalState = SIGNAL_MUTED;
        setText(tvIdentity, PROBING_TEXT);
        setTextColor(tvIdentity, mutedColor());
        setText(tvSignal, PROBING_TEXT);
        setTextColor(tvSignal, mutedColor());
    }

    /**
     * 探测到车辆信号通道：显示来源说明。
     *
     * @param source 来源描述，由 domain 层按探测结果生成；null 或空串时只显示「车辆信号可用」
     */
    public void showSignalAvailable(String source) {
        signalState = SIGNAL_AVAILABLE;
        boolean empty = source == null || source.trim().isEmpty();
        setText(tvSignal, empty ? "车辆信号可用" : source);
        setTextColor(tvSignal, signalColor());
    }

    /** 没探测到车辆信号通道：如实显示未开放，不回落演示值。 */
    public void showSignalUnavailable() {
        signalState = SIGNAL_UNAVAILABLE;
        setText(tvSignal, NO_SIGNAL_TEXT);
        setTextColor(tvSignal, signalColor());
    }

    /**
     * 推入车门/车窗复合摘要到车门行（车门+车窗合并进同一行）。
     *
     * <p>数据由 {@code DoorHost} 轮询信号源后按主线程推进来；本方法只渲染，不持源、不轮询。
     *
     * @param summary 已由 {@link CardStateMapper#doorSummaryText} 组装的复合文案，非空
     */
    public void setDoorSummary(String summary) {
        if (summary != null) {
            setRow(VehicleReadoutRows.ROW_DOOR, summary);
        }
    }

    /**
     * 推入能量快照到电池行与续航行。
     *
     * <p>数据由 {@code EnergyHost} 轮询信号源后按主线程推进来；本方法只渲染，
     * 不持源、不轮询、不调任何车控接口。
     *
     * @param snapshot 能量快照，非 null
     */
    public void setEnergy(EnergySnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        setRow(VehicleReadoutRows.ROW_BATTERY,
                CardStateMapper.batteryText(textSource(), snapshot.batteryStatus, snapshot.driveMode));
        setRow(VehicleReadoutRows.ROW_RANGE,
                CardStateMapper.rangeText(textSource(), snapshot.enduranceByEle, snapshot.enduranceByFuel));
    }

    /**
     * 推入仪表里程快照到里程行。
     *
     * @param snapshot 里程快照，非 null
     */
    public void setMileage(MileageSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        TextView view = rowView(VehicleReadoutRows.ROW_MILEAGE);
        if (view == null) {
            return;
        }
        view.setTextColor(getResources().getColor(strongColor()));   // 先定色再滚：滚动期间本体靠透明让位
        NumberRollMotion.setValue(view, CardStateMapper.mileageText(textSource(),
                snapshot.totalMileage, snapshot.tripMileage, snapshot.handBrakeStatus,
                snapshot.fuelLevel, snapshot.accStatus));
    }

    /**
     * 推入灯光快照到灯光行。
     *
     * @param snapshot 灯光快照，非 null（不可用时 Host 不推，卡片保持占位符）
     */
    public void setLighting(LightingSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        setRow(VehicleReadoutRows.ROW_LIGHTS, CardStateMapper.lightingText(textSource(), snapshot));
    }

    /** 全部回到无数据态：身份行与信号行也回到占位符，等待绑定结果。 */
    public void clear() {
        identityHasContent = false;
        signalState = SIGNAL_MUTED;
        setText(tvIdentity, CardStateMapper.PLACEHOLDER);
        setTextColor(tvIdentity, mutedColor());
        setText(tvSignal, CardStateMapper.PLACEHOLDER);
        setTextColor(tvSignal, mutedColor());
        setRow(VehicleReadoutRows.ROW_GEAR, CardStateMapper.PLACEHOLDER);
        setRow(VehicleReadoutRows.ROW_HANDBRAKE, CardStateMapper.PLACEHOLDER);
        setRow(VehicleReadoutRows.ROW_DOOR, CardStateMapper.PLACEHOLDER);
        setRow(VehicleReadoutRows.ROW_RANGE, CardStateMapper.PLACEHOLDER);
        setRow(VehicleReadoutRows.ROW_BATTERY, CardStateMapper.PLACEHOLDER);
        setRow(VehicleReadoutRows.ROW_MILEAGE, CardStateMapper.PLACEHOLDER);
        setRow(VehicleReadoutRows.ROW_LIGHTS, CardStateMapper.PLACEHOLDER);
    }

    /**
     * 日夜主题切换：日间档浅色底 + 深字，夜间档深色底 + 浅字。
     *
     * <p>信号行的「可用 / 未开放」状态色属功能色，两档共用，这里不覆盖。</p>
     */
    public void setDayNightMode(int dayNightMode) {
        boolean next = DayNightHelper.isDayMode(dayNightMode);
        if (next == day) {
            return;                    // 档没变：整条上色链一次都不走
        }
        day = next;
        if (chrome != null && chrome.isSoftGlassLook()) {
            setSoftGlassLook(day ? DayNightHelper.MODE_DAY : DayNightHelper.MODE_NIGHT);
            return;
        }
        applyPalette();
    }

    /** 唯一的日夜上色点：卡片底、标题、行标签与读数都在这里换，避免两处各写一遍。 */
    private void applyPalette() {
        if (chrome != null && chrome.isSoftGlassLook()) {
            if (chrome != null) {
                chrome.setNight(!day);
            }
            return;
        }
        if (chrome != null) {
            chrome.setNight(!day);                 // 只换引用，不重建 drawable
        }
        PagePanelStyle.applyGlassBackground(contentRoot, !day);   // 玻璃只盖一层背景，开关关时零动作
        applyColor(tvTitle, strongColor());
        applyColor(tvIdentity, identityHasContent ? strongColor() : mutedColor());
        applyColor(tvSignal, signalColor());
        if (readoutRows != null) {
            readoutRows.setColors(strongColor(), secondaryColor());
        }
    }

    /** 主文字色：日间深字 / 夜间浅字。 */
    private int strongColor() {
        return day ? R.color.text_primary_light : R.color.fg_night;
    }

    /** 次级文字色：日间次级灰 / 夜间次级浅灰。 */
    private int secondaryColor() {
        return day ? R.color.text_secondary_light : R.color.fg_secondary_night;
    }

    /** 弱化文字色：日间弱灰 / 夜间弱灰。 */
    private int mutedColor() {
        return day ? R.color.text_muted_light : R.color.muted_fg_night;
    }


    /**
     * 切到 柔和玻璃 外观：近透明玻璃底 + 柔和玻璃 三档文字 + 柔和玻璃 强调色（按档）。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        SoftGlassCardLook.applySoftGlassLook(contentRoot, chrome, mode);
        Resources res = getResources();
        SoftGlassCardLook.applyText(tvTitle, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvIdentity, res, identityHasContent
                ? SoftGlassScheme.ROLE_TEXT_PRIMARY : SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        SoftGlassCardLook.applyText(tvSignal, res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        if (readoutRows != null) {
            // 读数行收的是**颜色值（ARGB）**，不是资源 id——
            // 它内部直接 setTextColor(值)，传资源 id 会把它当成一个
            // 近乎透明的深色整数画上去（实拍读数呈紫蓝色）。
            // 于是读数行拿到的颜色是「一个随意的 16 位整数」当 ARGB 用——
            // 实拍「挡位 / 手刹 / 车门…」标签与读数全是紫蓝色（(95,93,161) 一类），
            // 违反 §1.4「全站只有墨色 + 状态四色」。
            // 改法：传 SoftGlassScheme.color(...)（已解成 ARGB 的那一支），
            // 与 setDayNightMode 那条老路（strongColor / secondaryColor）同一口径。
            readoutRows.setColors(
                    SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode),
                    SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /**
     *
     * @return 卡片底所在的视图；布局缺件时返回 null
     */
    public View glassSurface() {
        return contentRoot;
    }

    /**
     *
     * @return 标题视图；布局缺件时返回 null
     */
    public TextView primaryText() {
        return tvTitle;
    }

    @Override
    public boolean isSoftGlassLook() {
        return chrome != null && chrome.isSoftGlassLook();
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (chrome != null) {
            chrome.setBackdrop(alpha, blurredBase);
        }
        post(this::applyAdaptBodyInkNow);
    }

    private void applyAdaptBodyInkNow() {
        if (tvTitle == null) {
            return;
        }
        int valueInk = tvTitle.getCurrentTextColor();
        Resources res = getResources();
        int lightInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 1);
        int labelInk = valueInk == lightInk
                ? lightInk
                : SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 0);
        if (tvIdentity != null) {
            tvIdentity.setTextColor(valueInk);
        }
        if (tvSignal != null) {
            tvSignal.setTextColor(labelInk);
        }
        if (readoutRows != null) {
            readoutRows.setColors(valueInk, labelInk);
        }
    }

    /**
     * 信号行功能色：按最近状态重放（accent=可用 / warn=未开放 / muted=探测或清空）。
     *
     * {@code accent #22C55E} 只有 1.36:1、{@code warn #F59E0B} 只有 2.60:1，作为状态
     * 文字读不出来；日间一律换深一档的 {@code accent_day} / {@code warn_day}。
     */
    private int signalColor() {
        switch (signalState) {
            case SIGNAL_AVAILABLE:
                return day ? R.color.accent_day : R.color.accent;
            case SIGNAL_UNAVAILABLE:
                return day ? R.color.warn_day : R.color.warn;
            default:
                return mutedColor();
        }
    }

    /** 按 token 取读数视图；行容器缺失时返回 null，调用方跳过。 */
    private TextView rowView(String key) {
        return readoutRows == null ? null : readoutRows.valueOf(key);
    }

    /** 写一行读数并定成主文字色（占位符也照写，不编数据）。 */
    private void setRow(String key, String text) {
        TextView view = rowView(key);
        if (view != null) {
            view.setText(text);
            view.setTextColor(getResources().getColor(strongColor()));
        }
    }

    private void setText(TextView view, String text) {
        if (view != null) {
            view.setText(text);
        }
    }

    private void setTextColor(TextView view, int colorRes) {
        if (view != null) {
            view.setTextColor(getResources().getColor(colorRes));
        }
    }

    /** 空视图跳过，避免布局缺件时空指针。 */
    private void applyColor(TextView view, int colorRes) {
        setTextColor(view, colorRes);
    }

    /** 卡片文案来源：包一层本视图的资源表，映射类因此不依赖 Android 框架。 */
    private CardTextSource textSource() {
        return CardTextSource.of(getResources());
    }

    /**
     *
     * <p><b>无数据显示「—」，绝不显示「0 米」</b>：0 米是「海平面」这一个具体事实，
     * 而「还没定到位」是另一件事。陆地上绝大多数地方不是 0 米，
     * 把「不知道」显示成 0 米等于向用户报了一个错数。
     * 格式化在数据层做（{@code AltitudeFormatter}），本类只贴它给的那一串。
     *
     * <p><b>为什么这行不归 {@link #clear()} 管</b>：前七行都来自车辆信号
     * （探测失败就回到占位符），而海拔来自 GPS——它有自己的无数据态（「—」），
     * 与车辆信号那套占位符（「--」）不是同一件事。
     *
     * @param reading 海拔读数；null 视为「读不到」
     */
    public void setAltitude(com.lykeke.launcher.altitude.AltitudeReading reading) {
        TextView view = rowView(VehicleReadoutRows.ROW_ALTITUDE);
        if (view == null) {
            return;
        }
        view.setText(com.lykeke.launcher.altitude.AltitudeFormatter.format(reading));
        view.setTextColor(getResources().getColor(strongColor()));
    }

}
