package com.lykeke.launcher.dockoverlay;

import com.lykeke.launcher.climate.ClimateState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 悬浮 Dock 展开态「车控读数」该显示哪几格、文字怎么拼（业务领域层，纯 Java）。
 *
 * <p><b>本类零 {@code android.*} import</b>（连 {@code R} 都不引），因此能在 JVM 单测里
 * 逐条钉死规则：演示态不显示、空调关着不显示、座椅加热 0 档不出现。
 * 它只依赖 {@link ClimateState}——那是空调快照的不可变值对象，本身也是纯 Java。
 *
 * <p><b>本项目红线：绝不显示假数据</b>。所以 {@code demo == true}（没有接入任何真实车辆
 * 信号源）时返回<b>空表</b>，界面据此整段 {@code GONE}：不占位、不留空壳、不显示「--」，
 * 也不显示演示态的 22 度 / 3 档。宁可没有这一段，也不能让用户以为车真的给了读数。
 *
 * <p><b>三格固定顺序</b>：主驾温度 → 风量 → 座椅加热（仅档位 &gt; 0 时追加）。副驾温度、
 * 吹风模式、两个除霜都放不下一行，那些在完整面板 {@code climate/ClimatePanelView} 里。
 *
 * <p><b>文字口径</b>：温度一位小数、去掉末尾 {@code .0}（{@code 23.0 → "23°"}，
 * {@code 23.5 → "23.5°"}）；风量 {@code "风 3"}（0 档也照写 {@code "风 0"}，因为面板关风
 * 也是有效读数）；座椅 {@code "座 2"}。每一格另给一句 {@link Cell#spoken}，供无障碍朗读
 * 与日志使用——文案为本项目自拟。
 */
public final class DockOverlayClimateSpec {

    /** 一行最多几格：温度、风量、座椅加热。 */
    public static final int MAX_CELLS = 3;

    /** 一段读数：屏幕上的短文本 + 一句人话（无障碍 / 日志）。 */
    public static final class Cell {

        /** 屏幕上的短文本，例如 {@code "23.5°"} / {@code "风 3"} / {@code "座 2"}。 */
        public final String text;

        /** 无障碍与日志用的完整说法，例如 {@code "主驾温度 23.5 度"}。 */
        public final String spoken;

        Cell(String text, String spoken) {
            this.text = text;
            this.spoken = spoken;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private DockOverlayClimateSpec() {
    }

    /**
     * 该显示哪几格。
     *
     * @param state 气候快照；null 视为「拿不到读数」
     * @param demo  true 表示演示态（没有真实信号源）
     * @return 空表表示整段不显示；否则顺序固定为 [温度, 风量, 座椅加热(可缺)]
     */
    public static List<Cell> cells(ClimateState state, boolean demo) {
        if (demo || state == null || !state.power) {
            return Collections.<Cell>emptyList();
        }
        List<Cell> out = new ArrayList<Cell>(MAX_CELLS);
        out.add(new Cell(tempText(state.driverTemp),
                "主驾温度 " + tempNumber(state.driverTemp) + " 度"));
        out.add(new Cell(fanText(state.fanLevel), "风量 " + state.fanLevel + " 档"));
        if (state.seatHeatDriver > 0) {
            out.add(new Cell(seatText(state.seatHeatDriver),
                    "主驾座椅加热 " + state.seatHeatDriver + " 档"));
        }
        return out;
    }

    /**
     * 温度文本：{@code 23.0 → "23°"}、{@code 23.5 → "23.5°"}。
     *
     * <p>{@code NaN} 与越界值一律先钳到 {@link ClimateState#TEMP_MIN}~{@link ClimateState#TEMP_MAX}：
     * 拿一个坏读数去画界面本来就是错的，钳到区间端点至少不会画出 {@code "NaN°"} 这种字。
     *
     * @param celsius 摄氏度，允许任意脏值
     * @return 带度数符号的一位小数文本
     */
    public static String tempText(float celsius) {
        return tempNumber(celsius) + "°";
    }

    /**
     * 风量文本：{@code "风 3"}；0 档照写 {@code "风 0"}（面板关风也是有效读数）。
     *
     * @param level 档位，越界按 {@link ClimateState#clampFan(int)} 钳制
     */
    public static String fanText(int level) {
        return "风 " + ClimateState.clampFan(level);
    }

    /**
     * 座椅加热文本：{@code "座 2"}。
     *
     * @param level 档位，越界按 {@link ClimateState#clampSeatLevel(int)} 钳制
     */
    public static String seatText(int level) {
        return "座 " + ClimateState.clampSeatLevel(level);
    }

    /** 温度数字部分：一位小数，整数不写 {@code .0}。先钳制再按十分位四舍五入。 */
    private static String tempNumber(float celsius) {
        int tenths = Math.round(clampTemp(celsius) * 10f);
        int whole = tenths / 10;
        int frac = tenths % 10;
        return frac == 0 ? String.valueOf(whole) : whole + "." + frac;
    }

    /** 把任意温度钳进合法区间；{@code NaN} 按下限算（读数坏了，不猜它想表达多少度）。 */
    private static float clampTemp(float celsius) {
        if (Float.isNaN(celsius) || celsius < ClimateState.TEMP_MIN) {
            return ClimateState.TEMP_MIN;
        }
        return celsius > ClimateState.TEMP_MAX ? ClimateState.TEMP_MAX : celsius;
    }
}
