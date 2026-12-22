package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioResult;
import com.lykeke.launcher.radio.RadioStation;

import java.util.Collections;
import java.util.List;

/**
 * 收音机站点列表（UI 表现层，自绘，零新增颜色 / drawable 令牌）。
 *
 * <p><b>它显示什么</b>：三张表各一页——搜到的台（码 14）、收藏的台（码 15）、
 * 带名字的台（码 16）。顶部三个切换格，下面是一列可聚焦的台。
 * 点一个台就切到它的波段并设它的频率。
 *
 * <p><b>为什么不用 {@code ListView} / {@code RecyclerView}</b>（与
 * {@code cloud/CloudListView} 同一口径）：
 * <ol>
 *   <li>{@code RecyclerView} 要额外依赖，本工程只引了 core/appcompat/multidex；</li>
 *   <li>{@code ListView} 的焦点行为在车机 ROM 上不可预测（拿不到「方向键到行尾再按」
 *       那条链）；</li>
 *   <li>站点表上限 {@link com.lykeke.launcher.radio.RadioStations#MAX_STATIONS} 条，
 *       一次全建也不至于爆内存——台表不是目录，几百条已经是满频段了。</li>
 * </ol>
 *
 * <p><b>方向键全通路</b>：每个条目 {@code focusable + focusableInTouchMode}，
 * 上下键在条目间移动（Android 焦点树自然完成），左右键交给宿主。
 * 空表不是一块空白：显示一句「这张表是空的」并说明为什么空（没扫过 / 没收藏过）。
 */
final class RadioStationList extends LinearLayout {

    /** 行高（dp）：车规触控区 ≥44dp。 */
    private static final int ROW_HEIGHT_DP = 44;
    /** 行间距（dp）。 */
    private static final int ROW_GAP_DP = 4;
    /** 切换格高（dp）。 */
    private static final int TAB_HEIGHT_DP = 40;
    /** 列表最小高（dp）：至少露出两行半，看得出这里能滚。 */
    private static final int MIN_HEIGHT_DP = 120;
    /** 行字号（sp）。 */
    private static final float ROW_SP = 14f;
    /** 切换格字号（sp）。 */
    private static final float TAB_SP = 13f;

    /** 三张表的切换格文案（逐行对应 {@link RadioHost#LIST_SCAN} 等三个码）。 */
    private static final int[] TAB_LABELS = {
            R.string.music_radio_list_scan,
            R.string.music_radio_list_collection,
            R.string.music_radio_list_named
    };

    private final LinearLayout tabs;
    private final LinearLayout rows;
    private final TextView status;
    private RadioHost host;
    private int kind = RadioHost.LIST_SCAN;
    private List<RadioStation> stations = Collections.emptyList();

    RadioStationList(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setMinimumHeight(dp(MIN_HEIGHT_DP));

        tabs = new LinearLayout(context);
        tabs.setOrientation(HORIZONTAL);
        tabs.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        for (int i = 0; i < TAB_LABELS.length; i++) {
            tabs.addView(buildTab(context, i), tabParams(i));
        }
        addView(tabs, new LayoutParams(LayoutParams.MATCH_PARENT, dp(TAB_HEIGHT_DP)));

        status = new TextView(context);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, TAB_SP);
        status.setTextColor(getResources().getColor(R.color.muted_fg));
        status.setPadding(dp(8), dp(ROW_GAP_DP), dp(8), dp(ROW_GAP_DP));
        addView(status);

        rows = new LinearLayout(context);
        rows.setOrientation(VERTICAL);
        rows.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        ScrollView scroller = new ScrollView(context);
        scroller.setFillViewport(false);
        scroller.addView(rows, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));
        addView(scroller, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    /** 挂上数据出口并读一次当前那张表。 */
    void bind(RadioHost newHost) {
        this.host = newHost;
        reload();
    }

    /**
     * 重新读当前那张表并重铺。
     *
     * <p>每次操作后都重读，不本地增量维护：收藏 / 扫描的结果在车机那边，
     * 本工程本地改一份只会与真值分叉（原车桌面也能改收藏）。
     */
    void reload() {
        RadioHost current = host;
        if (current == null) {
            return;
        }
        stations = RadioAvailability.canControl(current.level())
                ? current.stations(kind) : Collections.<RadioStation>emptyList();
        renderRows();
        renderStatus(current);
        syncTabs();
    }

    /**
     * 当前显示的是哪张表。
     *
     * @return {@link RadioHost#LIST_SCAN} / {@link RadioHost#LIST_COLLECTION} /
     *         {@link RadioHost#LIST_NAMED}
     */
    int kind() {
        return kind;
    }

    /** 当前表里的条目（只读快照，单测与无障碍用）。 */
    List<RadioStation> stations() {
        return Collections.unmodifiableList(stations);
    }

    /** 把焦点交给第一行；空表时交给切换格。 */
    boolean focusFirst() {
        for (int i = 0; i < rows.getChildCount(); i++) {
            if (rows.getChildAt(i).requestFocus()) {
                return true;
            }
        }
        for (int i = 0; i < tabs.getChildCount(); i++) {
            if (tabs.getChildAt(i).isFocusable() && tabs.getChildAt(i).requestFocus()) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 内部 ----------------

    /** 造一个切换格；点它就把 {@link #kind} 切过去并重读。 */
    private TextView buildTab(Context context, final int index) {
        TextView tab = new TextView(context);
        tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, TAB_SP);
        tab.setTextColor(getResources().getColor(R.color.fg));
        tab.setGravity(Gravity.CENTER);
        tab.setText(TAB_LABELS[index]);
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                switchTo(index);
            }
        });
        return tab;
    }

    /** 切换格参数：等宽平分。 */
    private LayoutParams tabParams(int index) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = index == 0 ? 0 : dp(ROW_GAP_DP);
        return lp;
    }

    /** 切到第 index 张表（与 {@link #TAB_LABELS} 逐行对应）。 */
    private void switchTo(int index) {
        if (index < 0 || index >= TAB_LABELS.length || index == kind) {
            return;
        }
        kind = index;
        reload();
    }

    /** 铺条目行。 */
    private void renderRows() {
        rows.removeAllViews();
        for (int i = 0; i < stations.size(); i++) {
            rows.addView(buildRow(stations.get(i)), rowParams(i));
        }
    }

    /** 造一行台；点它就去听那个台。 */
    private TextView buildRow(final RadioStation station) {
        TextView row = new TextView(getContext());
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, ROW_SP);
        row.setTextColor(getResources().getColor(R.color.fg));
        row.setBackgroundResource(R.drawable.bg_chip_normal);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), 0, dp(12), 0);
        row.setText(station.label());
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackgroundResource(hasFocus
                        ? R.drawable.bg_chip_selected : R.drawable.bg_chip_normal);
            }
        });
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                tuneTo(station);
            }
        });
        return row;
    }

    /** 行参数：间距 4dp，最后一行的间距也留着（滚到底不至于贴边）。 */
    private LayoutParams rowParams(int index) {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP));
        lp.topMargin = index == 0 ? 0 : dp(ROW_GAP_DP);
        return lp;
    }

    /** 点一个台：交给宿主去切波段 + 设频率，回来后重读一张表。 */
    private void tuneTo(RadioStation station) {
        RadioHost current = host;
        if (current == null || station == null) {
            return;
        }
        RadioResult result = current.tuneTo(station);
        if (result != null && !result.ok) {
            toast(getContext().getString(R.string.music_radio_failed, result.reason));
            return;
        }
        reload();
    }

    /** 状态行：空表说明为什么空，可用性不对也说清是哪一档。 */
    private void renderStatus(RadioHost current) {
        if (!RadioAvailability.canControl(current.level())) {
            status.setText(RadioAvailability.hintOf(current.level()));
            return;
        }
        if (!stations.isEmpty()) {
            status.setText(getContext().getString(R.string.music_radio_list_count,
                    Integer.valueOf(stations.size())));
            return;
        }
        status.setText(emptyHint());
    }

    /** 空表时的那一句（按表分，三张表空的原因不一样）。 */
    private String emptyHint() {
        int res = kind == RadioHost.LIST_COLLECTION ? R.string.music_radio_list_empty_collection
                : kind == RadioHost.LIST_NAMED ? R.string.music_radio_list_empty_named
                : R.string.music_radio_list_empty_scan;
        return getContext().getString(res);
    }

    /** 切换格的选中态与可用态。 */
    private void syncTabs() {
        boolean usable = host != null && RadioAvailability.canControl(host.level());
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            tab.setBackgroundResource(i == kind
                    ? R.drawable.bg_chip_selected : R.drawable.bg_chip_normal);
            tab.setEnabled(usable);
            tab.setAlpha(usable ? 1f : 0.45f);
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
