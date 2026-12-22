package com.lykeke.launcher.climate;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.theme.ThemeColors;

/**
 *
 * <p>紧凑档：只显示「开关 / 温度 ± / 风量档位」，不带温度旋钮、不带出风动效，
 * 供桌面小卡片位置使用。
 *
 * <p><b>不另写一套控制逻辑</b>：温度与风量的步进复用 {@link HvacBarMath} 的唯一换算，
 * 写入一律走 {@link IHvacController} 的既有通路，与整屏面板、横向快控条是同一个
 * 单一真相源。本类只做「读快照 → 刷界面」与「把一次操作折成一次写」。
 *
 * <p><b>不可用就置灰并写原因</b>：能力门不可用时整块置灰并显示
 * {@link IHvacController#unavailableReason()}；演示态在标题后加「演示数据」角标，
 * 不拿假数值当真实数据。
 *
 * <p>无触摸屏：三个 +/− 按钮与总开关都可获焦，方向键走完「移动焦点 + 改值 + 确认」。
 */
public class MiniClimateView extends LinearLayout implements IHvacController.HvacListener {

    private IHvacController controller;

    private TextView title;
    private TextView hint;
    private Button power;
    private Button tempMinus;
    private Button tempPlus;
    private Button fanMinus;
    private Button fanPlus;
    private TextView tempValue;
    private TextView fanValue;

    /**
     * @param context    宿主 Context
     * @param controller 空调写入口；为 null 时取进程内单例
     */
    public MiniClimateView(Context context, IHvacController controller) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.view_mini_climate, this, true);
        this.controller = controller != null ? controller : HvacController.getInstance(context);
        collectViews();
        wire();
        if (this.controller != null) {
            this.controller.addListener(this);
        }
        render();
    }

    private void collectViews() {
        title = (TextView) findViewById(R.id.tvMiniClimateTitle);
        hint = (TextView) findViewById(R.id.tvMiniClimateHint);
        power = (Button) findViewById(R.id.btnMiniPower);
        tempMinus = (Button) findViewById(R.id.btnMiniTempMinus);
        tempPlus = (Button) findViewById(R.id.btnMiniTempPlus);
        fanMinus = (Button) findViewById(R.id.btnMiniFanMinus);
        fanPlus = (Button) findViewById(R.id.btnMiniFanPlus);
        tempValue = (TextView) findViewById(R.id.tvMiniTemp);
        fanValue = (TextView) findViewById(R.id.tvMiniFan);
    }

    /** 把一次界面操作折成一次空调写；换算只认 {@link HvacBarMath}。 */
    private void wire() {
        power.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setPower(!controller.getState().power);
            }
        });
        tempMinus.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setTempDriver(HvacBarMath.tempTarget(HvacBarMath.OP_DOWN,
                        controller.getTempDriver()));
            }
        });
        tempPlus.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setTempDriver(HvacBarMath.tempTarget(HvacBarMath.OP_UP,
                        controller.getTempDriver()));
            }
        });
        fanMinus.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setFanSpeed(HvacBarMath.fanTarget(HvacBarMath.OP_DOWN,
                        controller.getState().fanLevel));
            }
        });
        fanPlus.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setFanSpeed(HvacBarMath.fanTarget(HvacBarMath.OP_UP,
                        controller.getState().fanLevel));
            }
        });
    }

    /** 日夜主题：标题与读数随档取色，不硬编码配色。 */
    public void setTheme(ThemeColors colors) {
        if (colors == null) {
            return;
        }
        title.setTextColor(colors.textPrimary());
        tempValue.setTextColor(colors.textPrimary());
        fanValue.setTextColor(colors.textPrimary());
        hint.setTextColor(colors.textSecondary());
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onHvacChanged() {
        render();
    }

    private void render() {
        if (controller == null) {
            return;
        }
        ClimateState state = controller.getState();
        int tier = controller.getTier();
        boolean enabled = tier != IHvacController.TIER_UNSUPPORTED;
        boolean demo = tier == IHvacController.TIER_DEMO;

        String base = getContext().getString(R.string.hvac_mini_title);
        title.setText(demo ? base + " · " + getContext().getString(R.string.hvac_demo_badge) : base);
        hint.setText(enabled
                ? getContext().getString(R.string.hvac_demo_hint)
                : getContext().getString(R.string.hvac_mini_unavailable,
                        controller.unavailableReason()));
        hint.setVisibility(enabled ? (demo ? VISIBLE : GONE) : VISIBLE);

        paintPower(state.power);
        tempValue.setText(getContext().getString(R.string.hvac_temp_value,
                controller.getTempDriver() / 10f));
        fanValue.setText(getContext().getString(R.string.hvac_fan_value, state.fanLevel));
        applyEnabled(enabled);
    }

    /**
     * 总开关的显式态：亮底 = 开，暗底 = 关，颜色走既有资源。
     *
     * 改前这里自己写死「亮底 {@code btn_primary} + 深墨字 / 深底 {@code input} + 浅字」，
     * 底与字各写一半，且<b>关态的底永远停在夜间档</b>（{@code input} 深底），
     * 日间档就留下一块深色小方块压在浅底上。与面板那一侧是同一个毛病，
     * 同一轮一并收口。
     */
    private void paintPower(boolean on) {
        power.setText(on ? R.string.hvac_power_turn_off : R.string.hvac_power_turn_on);
        ClimatePanelButtons.paint(power, ClimatePanelButtons.Role.TOGGLE, on);
    }

    /** 能力缺失时整块置灰，但控件仍保留，原因写在底部说明里。 */
    private void applyEnabled(boolean enabled) {
        View[] views = {power, tempMinus, tempPlus, fanMinus, fanPlus};
        for (int i = 0; i < views.length; i++) {
            views[i].setEnabled(enabled);
        }
        setAlpha(enabled ? 1f : 0.5f);
    }
}
