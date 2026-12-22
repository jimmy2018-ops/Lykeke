package com.lykeke.launcher.climate;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.theme.ThemeColors;

/**
 *
 * <p>一屏放两件事：加热 / 通风档位记忆三槽、自动调温开关（实验性）。
 *
 * <p><b>没有「座椅位置记忆」与「舒适进入」</b>：这两条都要座椅前后 / 靠背 / 坐垫位置通道，
 * 本工程的车辆信号里只有四路加热 / 通风档位，拿不到位置就做不出来——
 *
 * <p><b>拿不到信号就置灰并写原因</b>：加热通风记忆看座椅信号、自动调温看车外温度信号，
 * 两者分别向自己的控制器问可用性与原因，<b>不假装能点、不拿演示值冒充成功</b>。
 *
 * <p>所有写动作都走各自的业务控制器，最终落到 {@link IHvacController} 的既有出口，
 * 界面自己不存状态、不算目标值。
 *
 * <p><b>节拍随视图走</b>：进屏时若开关原本就开着，{@link AutoTempController#start()}
 * 起节拍；离屏 {@link AutoTempController#stop()} 停掉——
 * 一个关掉的页面不该继续替用户调温。
 */
public class ClimateExtrasView extends LinearLayout implements IHvacController.HvacListener {

    private IHvacController controller;
    private SeatMemoryStore seatMemory;
    private AutoTempController autoTemp;

    private static final float ENABLED_BUTTON_ALPHA = 1.0f;
    private static final float DISABLED_BUTTON_ALPHA = 0.45f;

    private TextView seatMemoryReason;
    private TextView hint;
    private final Button[] seatSave = new Button[SeatMemoryStore.SLOT_COUNT];
    private final Button[] seatRecall = new Button[SeatMemoryStore.SLOT_COUNT];
    private Button autoTempButton;

    /**
     * @param context    宿主 Context
     * @param controller 空调写入口；为 null 时取进程内单例
     */
    public ClimateExtrasView(Context context, IHvacController controller) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.view_climate_extras, this, true);
        this.controller = controller != null ? controller : HvacController.getInstance(context);
        ISettingsStore store = store(context);
        // 本批次没有可注入的真实信号通道，两个控制器一律按「拿不到」装配——界面据此置灰。
        this.seatMemory = new SeatMemoryStore(this.controller, SeatSignalSource.UNAVAILABLE, store);
        this.autoTemp = new AutoTempController(this.controller,
                OutsideTempSignalSource.UNAVAILABLE, store);
        collectViews();
        wire();
        if (this.controller != null) {
            this.controller.addListener(this);
        }
        // 开关原本就开着：进屏即起节拍，否则「开着但永远不调」。
        this.autoTemp.start();
        render();
    }

    /** 落盘口：走 domain 层的设置存取，不 import 数据层。 */
    private static ISettingsStore store(Context context) {
        return context == null ? null : SettingsStores.get(context);
    }

    /**
     * 注入座椅信号源（加热通风记忆用）。
     *
     * {@code EcarxSeatSignalSource}；非 820A 时注入 UNAVAILABLE 哨兵，界面置灰。
     */
    public void setSeatSignalSource(SeatSignalSource source) {
        seatMemory.setSignalSource(source);
    }

    /**
     *
     * <p>写通路开了才允许存取记忆；外部调用方取 {@link com.lykeke.launcher.domain.VehicleSignalSources#seatWriteChannel()}
     * 拿到正确实现后注入。装配点在宿主 Activity / Fragment，不在本 View 构造里。
     */
    public void setSeatWriteChannel(ISeatWriteChannel channel) {
        seatMemory.setSeatWriteChannel(channel);
        render();
    }

    /** 注入车外温度信号源（自动调温）。 */
    public void setOutsideTempSource(OutsideTempSignalSource source) {
        autoTemp.setSignalSource(source);
    }

    private void collectViews() {
        seatMemoryReason = (TextView) findViewById(R.id.tvSeatMemoryReason);
        hint = (TextView) findViewById(R.id.tvExtrasHint);
        seatSave[0] = (Button) findViewById(R.id.btnSeatSlot0Save);
        seatRecall[0] = (Button) findViewById(R.id.btnSeatSlot0Recall);
        seatSave[1] = (Button) findViewById(R.id.btnSeatSlot1Save);
        seatRecall[1] = (Button) findViewById(R.id.btnSeatSlot1Recall);
        seatSave[2] = (Button) findViewById(R.id.btnSeatSlot2Save);
        seatRecall[2] = (Button) findViewById(R.id.btnSeatSlot2Recall);
        autoTempButton = (Button) findViewById(R.id.btnAutoTemp);
    }

    private void wire() {
        for (int slot = 0; slot < seatSave.length; slot++) {
            final int index = slot;
            seatSave[slot].setText(slotSaveText(index));
            seatRecall[slot].setText(slotRecallText(index));
            seatSave[slot].setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (seatMemory != null) {
                        seatMemory.saveCurrent(index);
                    }
                }
            });
            seatRecall[slot].setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (seatMemory != null) {
                        seatMemory.recall(index);
                    }
                }
            });
        }
        autoTempButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (autoTemp != null) {
                    autoTemp.setEnabled(!autoTemp.isEnabled());
                }
            }
        });
    }

    private String slotSaveText(int slot) {
        return slotName(slot) + "·" + getContext().getString(R.string.hvac_quick_save);
    }

    private String slotRecallText(int slot) {
        return slotName(slot) + "·" + getContext().getString(R.string.hvac_quick_recall);
    }

    private String slotName(int slot) {
        return getContext().getString(R.string.hvac_quick_slot, slot + 1);
    }

    /**
     * 日夜主题：按钮文字随档取色。
     *
     * 改前这里只改字色、底不动——这些按钮的底一直停在 XML 里的
     * {@code @drawable/input}（深底），日间档是深底压深字。
     *
     * <p><b>为什么自动调温那一枚交给 {@link #render()} 刷</b>：它是<b>开关</b>，
     * 开 / 关两态由 {@code autoTemp.isEnabled()} 决定——而那个值
     * {@code setTheme} 手里没有。与其在 {@code setTheme} 里猜一份状态，
     * 不如直接让 {@code render()} 重刷（它本来就会把这一枚刷对）。
     * 于是切档时 {@code setTheme} 先刷普通动作按钮，随后 {@code render()}
     * 把开关那一枚按真实状态刷上——底与字仍然只出自同一条路径。
     */
    public void setTheme(ThemeColors colors) {
        if (colors == null) {
            return;
        }
        if (seatMemoryReason != null) {
            seatMemoryReason.setTextColor(colors.textSecondary());
        }
        hint.setTextColor(colors.textSecondary());
        for (int i = 0; i < seatSave.length; i++) {
            ClimatePanelButtons.paint(seatSave[i], ClimatePanelButtons.Role.ACTION, false);
            ClimatePanelButtons.paint(seatRecall[i], ClimatePanelButtons.Role.ACTION, false);
        }
        render();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (controller != null) {
            controller.removeListener(this);
        }
        if (autoTemp != null) {
            autoTemp.stop();
        }
    }

    @Override
    public void onHvacChanged() {
        render();
    }

    private void render() {
        boolean seatAvailable = seatMemory != null && seatMemory.isAvailable();
        boolean autoAvailable = autoTemp != null && autoTemp.isAvailable();

        for (int i = 0; i < seatSave.length; i++) {
            boolean recallEnabled = seatAvailable && hasSeatSlot(i);
            applyButtonState(seatSave[i], seatAvailable);
            applyButtonState(seatRecall[i], recallEnabled);
        }
        boolean autoOn = autoAvailable && autoTemp != null && autoTemp.isEnabled();
        autoTempButton.setText(autoOn ? R.string.hvac_extras_turn_off : R.string.hvac_extras_turn_on);
        paintToggle(autoTempButton, autoOn);
        applyButtonState(autoTempButton, autoAvailable);

        renderSeatReason(seatAvailable);
        String note = unavailableNote(autoAvailable);
        hint.setText(note);
        hint.setVisibility(note.isEmpty() ? GONE : VISIBLE);
    }

    private static void applyButtonState(Button button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? ENABLED_BUTTON_ALPHA : DISABLED_BUTTON_ALPHA);
    }

    private void renderSeatReason(boolean seatOk) {
        if (seatMemoryReason == null) {
            return;
        }
        if (seatOk) {
            seatMemoryReason.setText("");
            seatMemoryReason.setVisibility(GONE);
            return;
        }
        String reason = seatMemory == null ? "" : seatMemory.unavailableReason();
        seatMemoryReason.setText(getContext().getString(R.string.hvac_seat_memory_unsupported, reason));
        seatMemoryReason.setVisibility(VISIBLE);
    }

    private boolean hasSeatSlot(int slot) {
        return seatMemory != null && seatMemory.hasSlot(slot);
    }

    /** 汇总自动调温不可用原因；可用时返回空串。 */
    private String unavailableNote(boolean autoOk) {
        StringBuilder sb = new StringBuilder();
        appendReason(sb, !autoOk, autoTemp == null ? "" : autoTemp.unavailableReason(),
                R.string.hvac_auto_temp_unavailable);
        return sb.toString();
    }

    private void appendReason(StringBuilder sb, boolean missing, String reason, int formatRes) {
        if (!missing) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('\n');
        }
        sb.append(getContext().getString(formatRes, reason));
    }

    /** 开关按钮的显式态：亮底 = 开，暗底 = 关，颜色全部走既有资源。 */
    private void paintToggle(Button button, boolean on) {
        ClimatePanelButtons.paint(button, ClimatePanelButtons.Role.TOGGLE, on);
    }
}
