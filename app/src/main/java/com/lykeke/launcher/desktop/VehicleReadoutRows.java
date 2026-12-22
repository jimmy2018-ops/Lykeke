package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 * 车辆状态卡的八项读数行（挡位 / 手刹 / 车门 / 续航 / 电量 / 里程 / 灯光 / 海拔）。
 *
 * <p>§9.2 第 1 条：字号放大到 16sp 后一行排不下这么多项，<b>不许缩字号也不许删信息</b>，
 * 所以本类按实测高度自己决定列数——放得下就一列，放不下就两列。
 * 列数只在 {@link #onMeasure} 里算一处，行的内容不重复。
 *
 * 与车门 / 里程一样是「这台车现在怎么样」的一项，因此进车辆状态卡这一张
 * （派单 §2.3 的「车辆模式的一张卡」那一档）。
 * 无数据时显示「—」（**不是 0 米**）——占位符由数据层的
 * {@code AltitudeFormatter} 给出，界面不自己写字符串。
 *
 * <p>只做排布与渲染：文案由 {@link VehicleCardView} 按 token 灌进
 * {@link #valueOf(String)}，本类不读数据、不落盘、不判系统版本。
 */
final class VehicleReadoutRows extends LinearLayout {

    /** 读数行 token：车辆状态卡用它取回对应读数视图。 */
    static final String ROW_GEAR = "gear";
    static final String ROW_HANDBRAKE = "handbrake";
    static final String ROW_DOOR = "door";
    static final String ROW_RANGE = "range";
    static final String ROW_BATTERY = "battery";
    static final String ROW_MILEAGE = "mileage";
    static final String ROW_LIGHTS = "lights";
    static final String ROW_ALTITUDE = "altitude";

    /** 八行的 token 与标签资源，顺序即显示顺序（一项都不许少）。 */
    private static final String[] ROW_KEYS = {
            ROW_GEAR, ROW_HANDBRAKE, ROW_DOOR, ROW_RANGE, ROW_BATTERY, ROW_MILEAGE, ROW_LIGHTS,
            ROW_ALTITUDE,
    };
    private static final int[] ROW_LABELS = {
            R.string.vehicle_row_gear, R.string.vehicle_row_handbrake, R.string.vehicle_row_door,
            R.string.vehicle_row_range, R.string.vehicle_row_battery, R.string.vehicle_row_mileage,
            R.string.vehicle_row_lights, R.string.vehicle_row_altitude,
    };

    /** 一行读数的最小高度（dp）：适配紧凑底排卡高度（4 行 × 22dp 装满 148dp 卡片）。 */
    private static final int ROW_MIN_HEIGHT_DP = 22;

    /** 行间分隔线高度（dp）。 */
    private static final int ROW_DIVIDER_DP = 1;

    /** 两列之间的横向留白（dp）。 */
    private static final int COLUMN_GAP_DP = 12;

    private final TextView[] values = new TextView[ROW_KEYS.length];
    private final TextView[] labels = new TextView[ROW_KEYS.length];

    /** 当前列数：构造时按单列铺，measure 后按可用高度收敛。 */
    private int columns = 1;

    /** 读数与标签颜色<b>值</b>（ARGB），日夜切换时整组换。 */
    private int valueColor = 0;
    private int labelColor = 0;

    VehicleReadoutRows(Context context) {
        super(context);
        setOrientation(HORIZONTAL);     // 列并排；每列内部再纵向铺行
        setFocusable(false);            // 读数只读，焦点落在整张卡上
        // 出厂色：从既有令牌解成 ARGB，与 setColors 之后的口径一致（字段存的是颜色值）
        valueColor = context.getResources().getColor(R.color.text_primary_light);
        labelColor = context.getResources().getColor(R.color.text_secondary_light);
        buildColumns(1);
    }

    /** 取某一行读数视图；token 未知返回 null（调用方判空跳过）。 */
    TextView valueOf(String key) {
        for (int i = 0; i < ROW_KEYS.length; i++) {
            if (ROW_KEYS[i].equals(key)) {
                return values[i];
            }
        }
        return null;
    }

    /**
     * 设置读数与标签配色（日夜切换时由卡片调一次，整组一起换）。
     *
     * {@code VehicleCardView} 传的是 {@code strongColor()} / {@code secondaryColor()}
     * 这类<b>已解好的颜色值</b>。原先本方法把它们存进名为 {@code *ColorRes} 的字段、
     * 再交给 {@code getResources().getColor(...)} 当资源 id 解析——
     * 设备上必抛 {@code Resources$NotFoundException}，是「只在真机/切档时崩」的隐雷。
     *
     * @param valueColor 读数颜色（ARGB）
     * @param labelColor 标签颜色（ARGB）
     */
    void setColors(int valueColor, int labelColor) {
        this.valueColor = valueColor;
        this.labelColor = labelColor;
        for (int i = 0; i < ROW_KEYS.length; i++) {
            if (values[i] != null) {
                values[i].setTextColor(valueColor);
            }
            if (labels[i] != null) {
                labels[i].setTextColor(labelColor);
            }
        }
    }

    /**
     * 按可用高度决定列数并重排。
     *
     * <p>单列所需高度 = 七行最小高度之和 + 六条分隔线；放不下就切两列。
     * 只在列数真的变化时重建，避免每帧 measure 都 addView。
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int available = MeasureSpec.getSize(heightMeasureSpec);
        int wanted = (available > 0 && available < singleColumnHeight()) ? 2 : 1;
        if (wanted != columns) {
            buildColumns(wanted);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /** 单列放下七行需要的总高度（px）。 */
    private int singleColumnHeight() {
        return dp(ROW_MIN_HEIGHT_DP) * ROW_KEYS.length
                + dp(ROW_DIVIDER_DP) * (ROW_KEYS.length - 1);
    }

    /** 按列数重建：每列一个纵向容器，行按顺序轮流铺满，七项一项不落。 */
    private void buildColumns(int columnCount) {
        columns = columnCount;
        removeAllViews();
        int perColumn = (ROW_KEYS.length + columnCount - 1) / columnCount;
        for (int col = 0; col < columnCount; col++) {
            LinearLayout column = new LinearLayout(getContext());
            column.setOrientation(VERTICAL);
            column.setFocusable(false);
            LayoutParams columnParams = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            columnParams.rightMargin = col < columnCount - 1 ? dp(COLUMN_GAP_DP) : 0;
            addView(column, columnParams);
            addRows(column, col * perColumn, Math.min(ROW_KEYS.length, (col + 1) * perColumn));
        }
    }

    /** 往一列里铺 [start, end) 的行，行间夹一条分隔线。 */
    private void addRows(LinearLayout column, int start, int end) {
        for (int i = start; i < end; i++) {
            if (i > start) {
                column.addView(buildDivider(), new LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_DIVIDER_DP)));
            }
            column.addView(buildRow(i));
        }
    }

    /** 一行读数：左标签 16sp 次级色，右读数 16sp 主色。 */
    private LinearLayout buildRow(int index) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(false);
        row.setMinimumHeight(dp(ROW_MIN_HEIGHT_DP));

        TextView label = new TextView(getContext());
        label.setText(ROW_LABELS[index]);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        label.setTextColor(labelColor);
        row.addView(label, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(getContext());
        value.setText(CardStateMapper.PLACEHOLDER);
        value.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        value.setTextColor(valueColor);
        value.setGravity(Gravity.END);
        value.setSingleLine(true);
        row.addView(value, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f));

        labels[index] = label;
        values[index] = value;
        return row;
    }

    private View buildDivider() {
        View divider = new View(getContext());
        divider.setBackgroundColor(getResources().getColor(R.color.divider));
        divider.setFocusable(false);
        return divider;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
