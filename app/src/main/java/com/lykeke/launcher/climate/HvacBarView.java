package com.lykeke.launcher.climate;

import android.content.Context;
import android.content.res.Resources;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.Locale;

/**
 *
 * <p>形态对齐原装底栏：一排六格大图标 —— 座椅 / 左温 / AC / 右温 / 风量 / 吹风方向，
 * 每格 {@code @dimen/hvac_bar_cell}（96dp）见方。它<b>不是</b>整屏面板：
 * 高度只有一格，宽度贴合内容居中，浮在 Dock 之上。
 *
 * <p><b>职责边界</b>：
 * <ul>
 *   <li>不保存任何业务状态——温度 / 风量 / AC / 吹风全由 {@link IHvacController}
 *       （{@link HvacController} → {@link ClimateModel}）扮演单一真相源，本类只读快照；</li>
 *   <li>不自己算目标值——{@link HvacBarMath} 一处算完，本类只把结果送进写入口；</li>
 *   <li>不判系统版本 / 能力——能不能下发统一问 {@link IHvacController#getTier()} 与
 *       {@link IHvacController#partAvailable(int)}，与整屏面板同一套判据。</li>
 * </ul>
 *
 * <p><b>不可用就置灰并写明原因</b>：整机不支持空调时六格全灰、读屏读
 * {@link IHvacController#unavailableReason()}；吹风方向另外受两件事约束——
 * 厂商写方法不在位（{@link IHvacController#partAvailable(int)}）与最大制冷锁死吹面。
 * 三种情况分别把对应原因写进 {@code contentDescription}，<b>不假装能切</b>。
 *
 * <p><b>无触摸屏</b>：格子按创建顺序即焦点遍历顺序，左右键在六格间移动，
 * 上下键改值、确认键等同点一下。长按（触摸）或车厢视图里的空调块打开整屏「详细设置」。
 */
public final class HvacBarView extends LinearLayout implements HvacBarCell.Listener {

    /** 用户摸过条子的回调：宿主据此重置自动消失定时。 */
    public interface OnUserInteraction {

        /** 条内发生了一次用户操作。 */
        void onUserInteraction();
    }

    /** 想看「详细设置」（整屏面板）的回调。 */
    public interface OnDetailRequested {

        /** 用户在条上要求打开整屏面板。 */
        void onDetailRequested();
    }

    /** 长按判定时长（毫秒）：与系统 ViewConfiguration 的长按档同量级。 */
    private static final long LONG_PRESS_MS = 500L;

    /** 六格的种类，顺序即条内从左到右、也是焦点遍历顺序。 */
    private static final int[] KINDS = {
            HvacBarMath.KIND_SEAT,
            HvacBarMath.KIND_TEMP_LEFT,
            HvacBarMath.KIND_AC,
            HvacBarMath.KIND_TEMP_RIGHT,
            HvacBarMath.KIND_FAN,
            HvacBarMath.KIND_BLOW,
    };

    private final IHvacController controller;

    /** 下标 = 格子种类（{@link HvacBarMath#KIND_*}），不是创建顺序。 */
    private final HvacBarCell[] cells = new HvacBarCell[HvacBarMath.COUNT];

    private ThemeColors colors = ThemeColors.nightColors();

    private OnUserInteraction interaction;
    private OnDetailRequested detailRequested;

    /** 基础能力是否可用，每次渲染重算（能力门可能随授权变化）。 */
    private boolean usable;

    private long downAt;
    private boolean longPressHandled;

    /** 模型变更 → 重画；只注册一次，随视图存活。 */
    private final IHvacController.HvacListener listener = new IHvacController.HvacListener() {
        @Override
        public void onHvacChanged() {
            refresh();
        }
    };

    /**
     * @param context    宿主 Context
     * @param controller 空调写入口；为 null 时取进程内单例（生产恒走非空）
     */
    public HvacBarView(Context context, IHvacController controller) {
        super(context);
        this.controller = controller != null ? controller : HvacController.getInstance(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        // 旧底是 bg_nav_bar（#CC131824，80% 不透明的深蓝黑）：既不中性也不近透明，
        // 日间档下它还在白底桌面上压出一块深蓝——与「白天模式就是白」直接冲突。
        // 档位在 setSoftGlassLook(mode) 里定，未判定按日间（冷启动第一帧是白的）。
        setBackgroundResource(SoftGlassScheme.hvacBarRes(PageNightMode.mode()));
        int padding = getResources().getDimensionPixelSize(R.dimen.hvac_bar_padding);
        setPadding(padding, padding, padding, padding);
        applyTheme(PageNightMode.mode());
        buildCells();
        this.controller.addListener(listener);
    }

    /** 用户操作回调；为 null 时宿主不重置定时。 */
    public void setOnUserInteraction(OnUserInteraction callback) {
        this.interaction = callback;
    }

    /** 详细设置回调；为 null 时长按不做事。 */
    public void setOnDetailRequested(OnDetailRequested callback) {
        this.detailRequested = callback;
    }

    /** 重画一遍：模型回调与宿主主动刷新都走这里。 */
    public void refresh() {
        ClimateState state = controller.getState();
        usable = controller.getTier() != IHvacController.TIER_UNSUPPORTED;
        renderTemp(HvacBarMath.KIND_TEMP_LEFT, controller.getTempDriver());
        renderTemp(HvacBarMath.KIND_TEMP_RIGHT, controller.getTempPassenger());
        renderAc(state);
        renderFan(state);
        renderSeat(state);
        renderBlow(state);
        applyTemperatureMode(state);
    }

    /**
     *
     * <p><b>判据</b>：{@code maxAc}（最大制冷）→ 冷；{@code ac}（压缩机关）且设定温度
     * 低于环境温度 → 冷；设定温度高于环境温度 → 暖；空调没开 → 中性。
     *
     * <p><b>为什么要有这一档</b>：车机驾驶员看的是「冷风还是暖风」这件事本身。
     * 数字 22.5° 看不出冷热，颜色一看就知道。
     *
     * @param state 空调状态快照；为 null 时按中性处理
     */
    private void applyTemperatureMode(ClimateState state) {
        int mode = HvacBarCell.TEMP_NEUTRAL;
        if (state != null && state.power && state.ac) {
            // 压缩机开着但设定温度偏高 → 那是在制热；低 → 制冷。
            // 判据用「设定温度 vs 22℃ 的车内舒适点」：车机拿不到环境温度，
            // 22℃ 是乘员舱的通用舒适点，比拿一个编出来的环境温度可靠。
            float target = controller.getTempDriver() / 10f;
            if (state.maxAc || target <= COMFORT_TEMP_C) {
                mode = HvacBarCell.TEMP_COLD;
            } else {
                mode = HvacBarCell.TEMP_WARM;
            }
        }
        cellOf(HvacBarMath.KIND_TEMP_LEFT).setTemperatureMode(mode);
        cellOf(HvacBarMath.KIND_TEMP_RIGHT).setTemperatureMode(mode);
    }

    /**
     * 车内舒适温度（℃）：高于它算制热、低于等于它算制冷。
     *
     * <p>车机拿不到环境温度（没有那个传感器），用乘员舱的通用舒适点作分界。
     * 这一条只决定<b>颜色</b>，不影响任何下发动作——真正写下去的仍是用户选的温度。
     */
    private static final float COMFORT_TEMP_C = 22f;

    // ---------------- 装配 ----------------

    /** 建六格：每格 96dp 见方，格间留 {@code hvac_bar_gap}，宽度由内容决定。 */
    private void buildCells() {
        int size = getResources().getDimensionPixelSize(R.dimen.hvac_bar_cell);
        int gap = getResources().getDimensionPixelSize(R.dimen.hvac_bar_gap);
        for (int i = 0; i < KINDS.length; i++) {
            HvacBarCell cell = new HvacBarCell(getContext(), KINDS[i]);
            cell.bind(this);
            cell.setTheme(colors);
            LayoutParams params = new LayoutParams(size, size);
            params.leftMargin = i == 0 ? 0 : gap;
            cells[KINDS[i]] = cell;
            addView(cell, params);
        }
    }

    /** 按当前日夜档同步回落 ThemeColors（不把日间强锁在夜间黑底上）。 */
    private void applyTheme(int mode) {
        boolean night = SoftGlassScheme.night(mode);
        ThemeColors base = night ? ThemeColors.nightColors() : ThemeColors.dayColors();
        ThemeApplier applier = ThemeApplier.getInstance();
        ThemeColors live = applier != null ? applier.currentColors() : null;
        int accent = live != null ? live.accent() : base.accent();
        colors = new ThemeColors(accent, base.background(), base.surface(), accent,
                base.textPrimary(), base.textSecondary());
    }

    /**
     * 切到 柔和玻璃 液态玻璃外观：NAV 区 6 层液态玻璃条底 + 格内轻质感 + 逐格自适应墨色。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        applyTheme(mode);
        setBackgroundResource(SoftGlassScheme.hvacBarRes(mode));
        for (int i = 0; i < KINDS.length; i++) {
            cells[KINDS[i]].setTheme(colors);
            cells[KINDS[i]].setSoftGlassLook(mode);
        }
        final boolean night = SoftGlassScheme.night(mode);
        BlurGlassPanel.applyLiquidArea(this, night, GlassArea.NAV, false,
                new Runnable() {
                    @Override
                    public void run() {
                        updateAdaptiveCellInks(night);
                    }
                });
        refresh();
    }

    private void updateAdaptiveCellInks(boolean night) {
        Resources res = getResources();
        int[] navAndCell = GlassTextInk.glassLayers(res, night, GlassArea.NAV, GlassArea.MAIN);
        int[] navOnly = GlassTextInk.glassLayers(res, night, GlassArea.NAV);
        int[] primary = GlassTextInk.primaryCandidates(res);
        int[] muted = GlassTextInk.mutedCandidates(res);
        int[] origin = new int[2];
        for (int i = 0; i < KINDS.length; i++) {
            HvacBarCell cell = cells[KINDS[i]];
            int[] textRect = cellTextRect(cell, origin);
            double surface = BackdropLuminance.stackedSurfaceOf(cell, navAndCell, textRect);
            int neutral = Double.isNaN(surface) ? (night ? primary[1] : primary[0])
                    : GlassTextInk.inkForSurface(surface, primary[0], primary[1]);
            double disabledSurface = BackdropLuminance.stackedSurfaceOf(cell, navOnly, textRect);
            int disabled = Double.isNaN(disabledSurface) ? (night ? muted[1] : muted[0])
                    : GlassTextInk.mutedInkForSurface(disabledSurface,
                            muted[0], muted[1], primary[0], primary[1]);
            cell.setAdaptiveInks(neutral, disabled);
        }
    }

    /** 采样单格下半区数值所在矩形（与图标区高低分离，避免上亮下暗时拉偏数值墨色）。 */
    private static int[] cellTextRect(HvacBarCell cell, int[] origin) {
        if (cell == null || cell.getWidth() <= 0 || cell.getHeight() <= 0) {
            return null;
        }
        cell.getLocationOnScreen(origin);
        int w = cell.getWidth();
        int h = cell.getHeight();
        return new int[]{
                origin[0] + Math.round(w * 0.10f),
                origin[1] + Math.round(h * 0.56f),
                origin[0] + Math.round(w * 0.90f),
                origin[1] + Math.round(h * 0.88f)
        };
    }

    // ---------------- 渲染 ----------------

    /** 温度格：数值 + 「主驾 / 副驾」朗读全文。 */
    private void renderTemp(int kind, int tenths) {
        String value = String.format(Locale.US, "%.1f°", tenths / 10f);
        int spokenRes = kind == HvacBarMath.KIND_TEMP_LEFT
                ? R.string.dock_cell_temp_spoken : R.string.hvac_bar_temp_right_spoken;
        cellOf(kind).render(value, usable, getContext().getString(spokenRes, value));
    }

    /** AC 格：开 / 关两个字，配雪花图标。 */
    private void renderAc(ClimateState state) {
        String value = getContext().getString(
                state.ac ? R.string.hvac_bar_on : R.string.hvac_bar_off);
        cellOf(HvacBarMath.KIND_AC).render(value, usable,
                getContext().getString(R.string.hvac_bar_ac_spoken, value));
    }

    /** 风量格：档位数字；点一下循环、方向键步进。 */
    private void renderFan(ClimateState state) {
        cellOf(HvacBarMath.KIND_FAN).render(String.valueOf(state.fanLevel), usable,
                getContext().getString(R.string.dock_cell_fan_spoken, state.fanLevel));
    }

    /** 座椅格：主驾加热档位 0~3；四座椅细分仍在整屏面板里。 */
    private void renderSeat(ClimateState state) {
        cellOf(HvacBarMath.KIND_SEAT).render(String.valueOf(state.seatHeatDriver), usable,
                getContext().getString(R.string.hvac_bar_seat_spoken, state.seatHeatDriver));
    }

    /**
     * 吹风格：模式名 + 方向箭头图标。
     *
     * <p>可用性三条判据缺一不可，不可用时把原因原样写进 contentDescription：
     * 整机不支持 → 能力门原因；厂商写方法不在位 → {@link IHvacController#partReason(int)}；
     * 最大制冷期间 → 锁死说明。三种原因都不编，全部来自 domain 层。
     */
    private void renderBlow(ClimateState state) {
        HvacBarCell cell = cellOf(HvacBarMath.KIND_BLOW);
        cell.setBlowMode(state.blowMode);
        String label = getContext().getString(ClimatePanelWiring.blowingLabelRes(state.blowMode));
        boolean canWrite = usable && controller.partAvailable(IHvacController.PART_BLOW);
        boolean locked = state.maxAc;
        String reason = "";
        if (!usable) {
            reason = controller.unavailableReason();
        } else if (!canWrite) {
            reason = controller.partReason(IHvacController.PART_BLOW);
        } else if (locked) {
            reason = getContext().getString(R.string.hvac_part_locked_by_max_ac);
        }
        boolean enabled = canWrite && !locked;
        String spoken = enabled
                ? getContext().getString(R.string.hvac_blowing_mode, label)
                : getContext().getString(R.string.hvac_bar_blow_unavailable, reason);
        cell.render(label, enabled, spoken);
    }

    private HvacBarCell cellOf(int kind) {
        return cells[kind];
    }

    // ---------------- 操作分发 ----------------

    @Override
    public void onCellAction(int kind, int op) {
        if (!usable) {
            return;
        }
        ClimateState state = controller.getState();
        switch (kind) {
            case HvacBarMath.KIND_SEAT:
                controller.setSeatHeat(ClimateState.ZONE_DRIVER,
                        HvacBarMath.seatTarget(op, state.seatHeatDriver));
                break;
            case HvacBarMath.KIND_TEMP_LEFT:
                controller.setTempDriver(HvacBarMath.tempTarget(op, controller.getTempDriver()));
                break;
            case HvacBarMath.KIND_TEMP_RIGHT:
                controller.setTempPassenger(HvacBarMath.tempTarget(op, controller.getTempPassenger()));
                break;
            case HvacBarMath.KIND_AC:
                if (HvacBarMath.isCycleOp(op)) {
                    controller.toggleAc();
                }
                break;
            case HvacBarMath.KIND_FAN:
                controller.setFanSpeed(HvacBarMath.fanTarget(op, state.fanLevel));
                break;
            case HvacBarMath.KIND_BLOW:
                if (blowWritable(state)) {
                    controller.setBlowingMode(HvacBarMath.blowTarget(op, state.blowMode));
                }
                break;
            default:
                return;
        }
        notifyInteraction();
    }

    /** 吹风格此刻能不能真写：与 {@link #renderBlow} 同一组判据，只在一处定义。 */
    private boolean blowWritable(ClimateState state) {
        return usable && controller.partAvailable(IHvacController.PART_BLOW) && !state.maxAc;
    }

    private void notifyInteraction() {
        if (interaction != null) {
            interaction.onUserInteraction();
        }
    }

    // ---------------- 长按 → 详细设置 ----------------

    /**
     * 长按整条打开整屏面板（「详细设置」）。触摸用户没有别的入口，
     * 而条子本身没有「返回 / 更多」位，所以长按是最不占地方的出口。
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downAt = ev.getEventTime();
                longPressHandled = false;
                return super.dispatchTouchEvent(ev);
            case MotionEvent.ACTION_MOVE:
                if (!longPressHandled && ev.getEventTime() - downAt >= LONG_PRESS_MS) {
                    longPressHandled = true;
                    requestDetail();
                    return true;
                }
                return longPressHandled || super.dispatchTouchEvent(ev);
            case MotionEvent.ACTION_UP:
                return longPressHandled || super.dispatchTouchEvent(ev);
            case MotionEvent.ACTION_CANCEL:
                longPressHandled = false;
                return super.dispatchTouchEvent(ev);
            default:
                return super.dispatchTouchEvent(ev);
        }
    }

    private void requestDetail() {
        if (detailRequested != null) {
            detailRequested.onDetailRequested();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        controller.removeListener(listener);
    }
}