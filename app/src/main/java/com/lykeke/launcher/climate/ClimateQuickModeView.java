package com.lykeke.launcher.climate;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.theme.ThemeColors;

import java.util.List;

/**
 *
 * <p>上半铺 7 个预设，下半是 3 个自定义槽的「存入 / 调出」。
 *
 * <p><b>不另写预设值</b>：预设按钮由 {@link ClimatePresets} 常量表动态铺开，
 * 界面只负责取名字与下发；下发一律走 {@link ClimateQuickMode}，
 * 而它又走 {@link IHvacController} 的既有写通路，<b>不新增指令通道</b>。
 *
 * <p>自定义槽的「调出」在空槽时置灰，不假装能调；空调能力不可用时整块置灰并写原因。
 *
 * <p>无触摸屏：预设与槽位按钮都可获焦，方向键在它们之间移动，确认键触发一次动作。
 */
public class ClimateQuickModeView extends LinearLayout implements IHvacController.HvacListener {

    private IHvacController controller;
    private ClimateQuickMode quickMode;

    private TextView hint;
    private LinearLayout presetContainer;
    private Button[] slotSave = new Button[ClimatePresets.CUSTOM_SLOT_COUNT];
    private Button[] slotRecall = new Button[ClimatePresets.CUSTOM_SLOT_COUNT];

    /**
     * @param context    宿主 Context
     * @param controller 空调写入口；为 null 时取进程内单例
     */
    public ClimateQuickModeView(Context context, IHvacController controller) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.view_climate_quick_mode, this, true);
        this.controller = controller != null ? controller : HvacController.getInstance(context);
        this.quickMode = new ClimateQuickMode(this.controller, store(context));
        collectViews();
        buildPresets();
        wireSlots();
        if (this.controller != null) {
            this.controller.addListener(this);
        }
        render();
    }

    /** 槽位落盘口：走 domain 层的设置存取，不 import 数据层。 */
    private static ISettingsStore store(Context context) {
        return context == null ? null : SettingsStores.get(context);
    }

    private void collectViews() {
        hint = (TextView) findViewById(R.id.tvQuickHint);
        presetContainer = (LinearLayout) findViewById(R.id.llQuickPresets);
        slotSave[0] = (Button) findViewById(R.id.btnQuickSlot0Save);
        slotRecall[0] = (Button) findViewById(R.id.btnQuickSlot0Recall);
        slotSave[1] = (Button) findViewById(R.id.btnQuickSlot1Save);
        slotRecall[1] = (Button) findViewById(R.id.btnQuickSlot1Recall);
        slotSave[2] = (Button) findViewById(R.id.btnQuickSlot2Save);
        slotRecall[2] = (Button) findViewById(R.id.btnQuickSlot2Recall);
    }

    /** 按常量表铺 7 个预设按钮；名字取预设自带的资源 id，值不在这里另写。 */
    private void buildPresets() {
        List<ClimatePreset> presets = ClimatePresets.all();
        for (int i = 0; i < presets.size(); i++) {
            final int index = i;
            Button button = new Button(getContext());
            button.setText(getContext().getString(presets.get(i).nameRes()));
            button.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (quickMode != null) {
                        quickMode.applyPreset(index);
                    }
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, buttonHeight());
            params.bottomMargin = gapTight();
            presetContainer.addView(button, params);
        }
    }

    private void wireSlots() {
        for (int slot = 0; slot < slotSave.length; slot++) {
            final int index = slot;
            Button save = slotSave[slot];
            Button recall = slotRecall[slot];
            save.setText(slotSaveText(index));
            recall.setText(slotRecallText(index));
            save.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (quickMode != null) {
                        quickMode.saveCurrentSlot(index);
                    }
                }
            });
            recall.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (quickMode != null) {
                        quickMode.recallSlot(index);
                    }
                }
            });
        }
    }

    private String slotSaveText(int slot) {
        return getContext().getString(R.string.hvac_quick_slot, slot + 1)
                + "·" + getContext().getString(R.string.hvac_quick_save);
    }

    private String slotRecallText(int slot) {
        return getContext().getString(R.string.hvac_quick_slot, slot + 1)
                + "·" + getContext().getString(R.string.hvac_quick_recall);
    }

    /**
     * 日夜主题：标题、预设与槽位文字随档取色。
     *
     * 改前这里只改字色、底不动——于是这些按钮的底一直停在 XML 里的
     * {@code @drawable/input}（深底），日间档是深底压深字。
     * 预设按钮与槽位按钮都是普通动作（不是开关），所以拿
     * {@link ClimatePanelButtons.Role#ACTION}——当档底 + 当档主文字。
     */
    public void setTheme(ThemeColors colors) {
        if (colors == null) {
            return;
        }
        hint.setTextColor(colors.textSecondary());
        for (int i = 0; i < slotSave.length; i++) {
            ClimatePanelButtons.paint(slotSave[i], ClimatePanelButtons.Role.ACTION, false);
            ClimatePanelButtons.paint(slotRecall[i], ClimatePanelButtons.Role.ACTION, false);
        }
        for (int i = 0; i < presetContainer.getChildCount(); i++) {
            ClimatePanelButtons.paint((Button) presetContainer.getChildAt(i),
                    ClimatePanelButtons.Role.ACTION, false);
        }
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
        int tier = controller.getTier();
        boolean enabled = tier != IHvacController.TIER_UNSUPPORTED;
        hint.setText(enabled ? "" : getContext().getString(R.string.hvac_quick_unavailable,
                controller.unavailableReason()));
        hint.setVisibility(enabled ? GONE : VISIBLE);
        setEnabledForAll(presetContainer, enabled);
        for (int i = 0; i < slotSave.length; i++) {
            slotSave[i].setEnabled(enabled);
            slotRecall[i].setEnabled(enabled && hasSlot(i));
        }
        setAlpha(enabled ? 1f : 0.5f);
    }

    private boolean hasSlot(int slot) {
        return quickMode != null && quickMode.hasSlot(slot);
    }

    private static void setEnabledForAll(ViewGroup view, boolean enabled) {
        for (int i = 0; i < view.getChildCount(); i++) {
            view.getChildAt(i).setEnabled(enabled);
        }
    }

    private int buttonHeight() {
        return getResources().getDimensionPixelSize(R.dimen.hvac_key_height);
    }

    private int gapTight() {
        return getResources().getDimensionPixelSize(R.dimen.hvac_gap_tight);
    }
}
