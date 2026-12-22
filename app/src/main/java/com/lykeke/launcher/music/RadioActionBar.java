package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioResult;

/**
 * 收音机操作条（UI 表现层，一排可聚焦的动作格）。
 *
 * <p><b>它装什么</b>：读数面板只管「波段 / 频率 / 状态」三行与旋钮调频，剩下的动作
 * ——搜上一台、搜下一台、全频段扫描、停止、收藏、跳到已存台——都长在这一条上。
 *
 * <p><b>为什么做成一条可聚焦的格子而不是塞进读数面板</b>：读数面板要独占方向键
 * （旋钮的全部入口），再往里塞六格按键就会出现「上下键到底是调频还是移焦点」的歧义。
 * 拆开以后两件事各有各的焦点域：旋钮在面板上调频，按 Tab / 长按下键跳到本条上选动作。
 *
 * <p><b>两套输入都通</b>：每一格都是 {@code clickable + focusable}，触摸点得到、
 * 方向键移得到、确认键按得下去；每格高度 48dp（车规 ≥44dp）。
 *
 * <p><b>零新增颜色 / drawable</b>：沿用 {@code bg_chip_normal} / {@code bg_chip_selected}
 * 与 {@code fg} 三档既有令牌（{@code 项目约定.md} §3 红线）。
 */
final class RadioActionBar extends LinearLayout {

    /** 单个动作格高（dp）：车规触控区 ≥44dp。 */
    private static final int CELL_HEIGHT_DP = 48;
    /** 格间距（dp）：8 的倍数。 */
    private static final int CELL_GAP_DP = 8;
    /** 格内左右留白（dp）。 */
    private static final int CELL_PAD_DP = 12;
    /** 格子文字字号（sp）。 */
    private static final float CELL_SP = 14f;

    /** 动作码：与 {@link #ACTIONS} 逐行对应。 */
    private static final int ACT_SEEK_PREV = 0;
    private static final int ACT_SEEK_NEXT = 1;
    private static final int ACT_SCAN = 2;
    private static final int ACT_STOP = 3;
    private static final int ACT_NEXT_STATION = 4;
    private static final int ACT_TOGGLE_COLLECTION = 5;

    /**
     * 动作全表：动作码 <b>逐行对应</b>下面的文案表。
     *
     * <p>写成两条平行数组而不是六个各写一遍的 {@code addView}：加一个动作只改两行，
     * 也不会出现「按钮建了但监听忘了挂」那种半成品。两条错位由
     * {@code RadioActionBarTest.everyActionHasItsOwnLabel} 兜底。
     */
    private static final int[] ACTIONS = {
            ACT_SEEK_PREV, ACT_SEEK_NEXT, ACT_SCAN,
            ACT_STOP, ACT_NEXT_STATION, ACT_TOGGLE_COLLECTION
    };

    private RadioHost host;

    private boolean connecting;

    RadioActionBar(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setPadding(0, 0, 0, 0);
        for (int action : ACTIONS) {
            addCell(context, action);
        }
    }

    /** 挂上动作出口。 */
    void bind(RadioHost newHost) {
        this.host = newHost;
        applyEnabledState();
    }

    /**
     * 按可用性等级整条置灰。
     *
     * <p>不逐格判：收音机没连上时这六个动作<b>一个都发不出去</b>，逐格置灰只是把
     * 同一件事说六遍。整条一起关，用户看到的就是「这一块现在用不了」。
     */
    void applyEnabledState() {
        boolean usable = !connecting && host != null
                && RadioAvailability.canControl(host.level());
        for (int i = 0; i < getChildCount(); i++) {
            View cell = getChildAt(i);
            cell.setEnabled(usable);
            cell.setFocusable(usable);
            // 焦点而不触发点击（见 MusicLibraryNavRail）。禁用态由 setEnabled 管。
            cell.setAlpha(usable ? 1f : 0.45f);
        }
    }

    /**
     *
     * <p>与 {@link #applyEnabledState()} 分开记一个字段：连接中等级必然是
     * {@code LEVEL_IDLE}，而「绑不上」也是 IDLE，光看等级分不出「还在等」与
     * 「等过了没成」。等待期按下去只会得到「收音机未连接」六个提示，
     * 不如整条置灰——用户看到的是「正在连接，先别按」。
     *
     * @param value true 表示连接中
     */
    void setConnecting(boolean value) {
        this.connecting = value;
        applyEnabledState();
    }

    /**
     * 把焦点交给第一格；整条不可用时返回 false。
     *
     * @return 是否真的拿到了焦点
     */
    boolean focusFirst() {
        for (int i = 0; i < getChildCount(); i++) {
            View cell = getChildAt(i);
            if (cell.isFocusable() && cell.requestFocus()) {
                return true;
            }
        }
        return false;
    }

    /** 造一格并挂上它的动作。 */
    private void addCell(Context context, final int action) {
        TextView cell = new TextView(context);
        cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, CELL_SP);
        cell.setTextColor(getResources().getColor(R.color.fg));
        cell.setBackgroundResource(R.drawable.bg_chip_normal);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(CELL_PAD_DP), 0, dp(CELL_PAD_DP), 0);
        cell.setText(labelOf(action));
        cell.setClickable(true);
        cell.setFocusable(true);
        // 触摸模式下没有按下态可看，至少要有一个"选中"的视觉反馈，
        // 否则旋钮移到哪一格用户看不出来（bg_chip_selected 是既有令牌）。
        cell.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackgroundResource(hasFocus
                        ? R.drawable.bg_chip_selected : R.drawable.bg_chip_normal);
            }
        });
        cell.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                perform(action);
            }
        });
        LayoutParams lp = new LayoutParams(0, dp(CELL_HEIGHT_DP), 1f);
        lp.leftMargin = getChildCount() == 0 ? 0 : dp(CELL_GAP_DP);
        addView(cell, lp);
    }

    /** 动作码 → 文案资源。 */
    private String labelOf(int action) {
        return getContext().getString(labelResOf(action));
    }

    /** 动作码 → 文案资源 id（单测直接对着这张表验「每一格都有名字」）。 */
    static int labelResOf(int action) {
        switch (action) {
            case ACT_SEEK_PREV:
                return R.string.music_radio_seek_prev;
            case ACT_SEEK_NEXT:
                return R.string.music_radio_seek_next;
            case ACT_SCAN:
                return R.string.music_radio_scan;
            case ACT_STOP:
                return R.string.music_radio_stop;
            case ACT_NEXT_STATION:
                return R.string.music_radio_next_station;
            case ACT_TOGGLE_COLLECTION:
                return R.string.music_radio_collect;
            default:
                return R.string.music_radio_stop;
        }
    }

    /** 动作全表的副本（单测用；外部改不到）。 */
    static int[] actions() {
        return ACTIONS.clone();
    }

    /** 执行一格的动作；结果统一在这里收。 */
    private void perform(int action) {
        RadioHost current = host;
        if (current == null || !RadioAvailability.canControl(current.level())) {
            return;
        }
        apply(resultOf(current, action));
    }

    /** 动作码 → 一次协议调用（每一步都过 {@link RadioHost}，本类不 import 会话）。 */
    private RadioResult resultOf(RadioHost current, int action) {
        switch (action) {
            case ACT_SEEK_PREV:
                return current.seek(-1);
            case ACT_SEEK_NEXT:
                return current.seek(1);
            case ACT_SCAN:
                return current.scan();
            case ACT_STOP:
                return current.stopSeekOrScan();
            case ACT_NEXT_STATION:
                return current.nextStation(1);
            default:
                return current.toggleCollection();
        }
    }

    /** 收一次结果：失败弹一句人话（含车机那边给的具体原因）。 */
    private void apply(RadioResult result) {
        if (result != null && !result.ok) {
            toast(getContext().getString(R.string.music_radio_failed, result.reason));
        }
    }

    /** dp → px（四舍五入）。 */
    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }

    /** 提示一句；Toast 在窗口令牌失效时会抛，不带上层一起崩。 */
    private void toast(String text) {
        try {
            Toast.makeText(getContext(), text, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // 静默：提示失败不影响操作本身
        }
    }
}
