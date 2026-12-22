package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.CardChrome;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.FrostedFocusCard;
import com.lykeke.launcher.ui.PagePanelStyle;

import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>保留原有数据源（{@link TireHost} / {@link CardStateMapper}）与状态口径，
 * 视觉重构为矮条横向磨砂玻璃卡片：中央自绘俯视领克车型轮廓与四角胎块，
 * 两侧对应标出右前 / 左前 / 右后 / 左后实时读数与单位；点击卡片进胎压设置，
 * 点击右上单位角标切换 bar / psi，方向键 / 旋钮可获焦并透出清晰焦点环。
 */
public class TireCardView extends LinearLayout implements AdaptiveGlassCard {

    private static final float MAX_BAR_DISPLAY = 9.99f;

    private TextView tvTitle;
    private TextView tvStatus;
    private TextView tvUnit;
    private TextView tvHint;
    private LynkTireCarView carView;

    // 轮位索引顺序同 CardStateMapper：0=FL, 1=FR, 2=RL, 3=RR
    private final TextView[] cornerLabels = new TextView[CardStateMapper.TIRE_WHEEL_COUNT];
    private final TextView[] cornerValues = new TextView[CardStateMapper.TIRE_WHEEL_COUNT];
    private final TextView[] cornerUnits = new TextView[CardStateMapper.TIRE_WHEEL_COUNT];

    private View contentRoot;
    private CardChrome chrome;
    private Drawable latestBlurBase;
    private GradientDrawable badgeBg;

    private float[] pressuresBar;
    private int[] levels;
    private int unit = CardStateMapper.UNIT_BAR;
    private boolean day = true;
    private long pressedAt;

    private Runnable onUnitSwitch;
    private Runnable onOpenSettings;

    public TireCardView(Context context) {
        this(context, null);
    }

    public TireCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.view_tire_card, this, true);
        contentRoot = findViewById(R.id.card_tire_content);
        chrome = CardChrome.of(contentRoot);
        setFocusable(true);
        setFocusableInTouchMode(false);
        bindCornerViews();
        bindCardInteractions();
        applyPalette();
        refresh();
    }

    private void bindCornerViews() {
        tvTitle = findViewById(R.id.tv_tire_title);
        tvStatus = findViewById(R.id.tv_tire_status);
        tvUnit = findViewById(R.id.tv_tire_unit);
        tvHint = findViewById(R.id.tv_tire_hint);
        carView = findViewById(R.id.lynk_tire_car);

        cornerLabels[0] = findViewById(R.id.tv_tire_label_fl);
        cornerLabels[1] = findViewById(R.id.tv_tire_label_fr);
        cornerLabels[2] = findViewById(R.id.tv_tire_label_rl);
        cornerLabels[3] = findViewById(R.id.tv_tire_label_rr);

        cornerValues[0] = findViewById(R.id.tv_tire_val_fl);
        cornerValues[1] = findViewById(R.id.tv_tire_val_fr);
        cornerValues[2] = findViewById(R.id.tv_tire_val_rl);
        cornerValues[3] = findViewById(R.id.tv_tire_val_rr);

        cornerUnits[0] = findViewById(R.id.tv_tire_unit_fl);
        cornerUnits[1] = findViewById(R.id.tv_tire_unit_fr);
        cornerUnits[2] = findViewById(R.id.tv_tire_unit_rl);
        cornerUnits[3] = findViewById(R.id.tv_tire_unit_rr);
    }

    private void bindCardInteractions() {
        if (tvUnit != null) {
            tvUnit.setFocusable(false);
            tvUnit.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestUnitSwitch();
                }
            });
        }
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean shortTap = pressedAt == 0L
                        || (SystemClock.elapsedRealtime() - pressedAt
                        < ViewConfiguration.getLongPressTimeout());
                pressedAt = 0L;
                if (shortTap) {
                    notifyOpenSettings();
                }
            }
        });
        CardPressFeedback.attach(this, new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    pressedAt = SystemClock.elapsedRealtime();
                }
                return false;
            }
        });
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxH = getResources().getDimensionPixelSize(R.dimen.tire_card_compact_height);
        int hMode = MeasureSpec.getMode(heightMeasureSpec);
        int hSize = MeasureSpec.getSize(heightMeasureSpec);
        if (hMode == MeasureSpec.AT_MOST || hMode == MeasureSpec.EXACTLY) {
            heightMeasureSpec = MeasureSpec.makeMeasureSpec(Math.min(hSize, maxH), MeasureSpec.EXACTLY);
        } else {
            heightMeasureSpec = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    void requestUnitSwitch() {
        if (onUnitSwitch != null) {
            onUnitSwitch.run();
        } else {
            int next = unit == CardStateMapper.UNIT_BAR
                    ? CardStateMapper.UNIT_PSI : CardStateMapper.UNIT_BAR;
            setUnit(next);
        }
    }

    private void notifyOpenSettings() {
        if (onOpenSettings != null) {
            onOpenSettings.run();
        }
    }

    /** 设置单位切换回调。 */
    public void setOnUnitSwitch(Runnable action) {
        this.onUnitSwitch = action;
    }

    /** 设置点击整卡进入胎压设置的回调。 */
    public void setOnOpenSettingsListener(Runnable action) {
        this.onOpenSettings = action;
    }

    /** 刷新四轮胎压数据与单位（0=FL, 1=FR, 2=RL, 3=RR）。 */
    public void setTireData(float[] pressuresBar, int[] levels, int unit) {
        this.pressuresBar = pressuresBar == null ? null : pressuresBar.clone();
        this.levels = levels == null ? null : levels.clone();
        this.unit = unit;
        refresh();
    }

    /** 切换显示单位（bar / psi）。 */
    public void setUnit(int unit) {
        if (this.unit == unit) {
            return;
        }
        this.unit = unit;
        refresh();
    }

    /** 切换日/夜模式。 */
    public void setDayNightMode(int dayNightMode) {
        boolean next = DayNightHelper.isDayMode(dayNightMode);
        if (this.day == next) {
            return;
        }
        this.day = next;
        applyPalette();
        refresh();
    }

    /** 接入纯黑白自适应外观。 */
    public void setSoftGlassLook(int mode) {
        chrome.setSoftGlassLook(mode);
        applyPalette();
    }

    private void applyPalette() {
        boolean night = !day;
        chrome.setNight(!day);
        PagePanelStyle.applyGlassBackground(contentRoot, !day);
        if (carView != null) {
            carView.setNight(night);
        }
        int titleColor = day ? R.color.text_primary_light : R.color.fg_night;
        applyColor(tvTitle, titleColor);
        applyColor(tvUnit, titleColor);
        for (TextView v : cornerValues) {
            applyColor(v, titleColor);
        }
        for (TextView u : cornerUnits) {
            applyColor(u, titleColor);
        }
        applyStatusBadge(CardStateMapper.worstTireStatus(statuses()));
        FrostedFocusCard.apply(contentRoot, night, latestBlurBase, this::refreshAdaptiveColors);
    }

    private void refreshAdaptiveColors() {
        boolean night = !day;
        Resources res = getResources();
        if (res == null || contentRoot == null) {
            return;
        }
        int secondaryInk = res.getColor(
                day ? R.color.sg_text_secondary_day : R.color.sg_text_secondary_night);
        int primaryInk = res.getColor(
                day ? R.color.sg_text_primary_day : R.color.sg_text_primary_night);
        applySafeInk(tvTitle, night, primaryInk);
        applySafeInk(tvUnit, night, primaryInk);
        int[] statuses = statuses();
        int summary = CardStateMapper.worstTireStatus(statuses);
        if (summary == CardStateMapper.TIRE_OFFLINE || summary == CardStateMapper.TIRE_NORMAL) {
            applySafeInk(tvStatus, night, primaryInk);
        }
        for (TextView label : cornerLabels) {
            applySafeInk(label, night, secondaryInk);
        }
        for (int i = 0; i < CardStateMapper.TIRE_WHEEL_COUNT; i++) {
            TextView valView = cornerValues[i];
            if (valView != null) {
                int st = statuses[i];
                if (st == CardStateMapper.TIRE_WARN) {
                    applySafeInk(valView, night, res.getColor(R.color.sg_status_warn));
                } else if (st == CardStateMapper.TIRE_DANGER) {
                    applySafeInk(valView, night, res.getColor(R.color.sg_status_danger));
                } else {
                    applySafeInk(valView, night, primaryInk);
                }
            }
            applySafeInk(cornerUnits[i], night, primaryInk);
        }
    }

    private void applySafeInk(TextView view, boolean night, int candidate) {
        if (view != null) {
            view.setTextColor(BlurGlassPanel.contrastSafeColor(
                    contentRoot, view, night, candidate));
        }
    }

    @Override
    public View glassSurface() {
        return contentRoot != null ? contentRoot : this;
    }

    public TextView primaryText() {
        return tvTitle;
    }

    /** 供亮度自适应协调器读取卡内主文本视图。 */
    public List<TextView> primaryTexts() {
        return Arrays.asList(
                tvTitle, tvUnit,
                cornerValues[0], cornerValues[1], cornerValues[2], cornerValues[3],
                cornerUnits[0], cornerUnits[1], cornerUnits[2], cornerUnits[3]);
    }

    public TextView secondaryText() {
        return tvHint;
    }

    /** 返回四角轮位名视图列表。 */
    public List<TextView> wheelNames() {
        return Arrays.asList(cornerLabels[0], cornerLabels[1], cornerLabels[2], cornerLabels[3]);
    }

    @Override
    public boolean isSoftGlassLook() {
        return chrome.isSoftGlassLook();
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        this.latestBlurBase = blurredBase;
        chrome.setBackdrop(alpha, blurredBase);
        FrostedFocusCard.apply(contentRoot, !day, blurredBase, this::refreshAdaptiveColors);
    }

    private void refresh() {
        String unitLabel = CardStateMapper.unitLabel(unit);
        if (tvUnit != null) {
            tvUnit.setText(unitLabel);
        }
        int[] statuses = statuses();
        int summary = CardStateMapper.worstTireStatus(statuses);
        applyStatusBadge(summary);
        if (carView != null) {
            carView.setWheelStatuses(statuses[0], statuses[1], statuses[2], statuses[3]);
        }
        applyCornerReadouts(statuses, unitLabel);
        refreshAdaptiveColors();
    }

    private void applyCornerReadouts(int[] statuses, String unitLabel) {
        for (int i = 0; i < CardStateMapper.TIRE_WHEEL_COUNT; i++) {
            int st = statuses[i];
            boolean hasData = pressuresBar != null && i < pressuresBar.length
                    && st != CardStateMapper.TIRE_OFFLINE
                    && pressuresBar[i] > 0f && pressuresBar[i] <= MAX_BAR_DISPLAY;
            String valText = hasData
                    ? CardStateMapper.formatPressure(pressuresBar[i], unit)
                    : "--";
            if (cornerValues[i] != null) {
                cornerValues[i].setText(valText);
            }
            if (cornerUnits[i] != null) {
                cornerUnits[i].setText(unitLabel);
                cornerUnits[i].setVisibility(hasData ? VISIBLE : GONE);
            }
        }
    }

    /** 保留外部协调器加载态接口（紧凑布局直接展示实时或离线读数）。 */
    public void setLoading(boolean loading) {
        if (!loading) {
            refresh();
        }
    }

    private void applyStatusBadge(int status) {
        if (tvStatus == null) {
            return;
        }
        tvStatus.setText(CardStateMapper.tireStatusText(textSource(), status));
        tvStatus.setTextColor(getResources().getColor(
                day ? R.color.text_primary_light : R.color.fg_night));
        int badgeColor = getResources().getColor(CardStateMapper.tireStatusBadgeRes(status));
        if (status == CardStateMapper.TIRE_OFFLINE || status == CardStateMapper.TIRE_NORMAL) {
            tvStatus.setBackground(null);
            return;
        }
        if (badgeBg == null) {
            badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(getResources().getDimension(R.dimen.card_radius) * 0.5f);
        }
        badgeBg.setColor(badgeColor);
        tvStatus.setBackground(badgeBg);
    }

    private int[] statuses() {
        int[] out = new int[CardStateMapper.TIRE_WHEEL_COUNT];
        for (int i = 0; i < out.length; i++) {
            out[i] = levels != null && i < levels.length ? levels[i] : CardStateMapper.TIRE_OFFLINE;
        }
        return out;
    }

    /** 当前单位常量。 */
    public int getUnit() {
        return unit;
    }

    private void applyColor(TextView view, int colorRes) {
        if (view != null) {
            view.setTextColor(getResources().getColor(colorRes));
        }
    }

    private CardTextSource textSource() {
        return CardTextSource.of(getResources());
    }
}
