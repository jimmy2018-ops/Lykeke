package com.lykeke.launcher.climate;

/**
 * 空调横向快控条的「操作 → 目标值」换算（纯算术，零 Android 依赖，可 JVM 直验）。
 *
 * 各不相同，若把换算写进 {@link HvacBarCell} / {@link HvacBarView} 的绘制与触摸分支里，
 * 就会出现「点左半与点上方向各写一份减法」的两份真相。因此全部换算只在这里写一次，
 * 界面只认 {@link #OP_*} 与结果。
 *
 * <p><b>操作口径（与派单一致）</b>：
 * <ul>
 *   <li>点一下 = 循环（风量 0→1→…→7→0、吹风模式逐档循环、座椅档位 0→1→2→3→0）；</li>
 *   <li>温度不循环（它是有方向的量）：点左半 / 下方向 = −0.5℃，点右半 / 上方向 / 点一下 = +0.5℃，
 *       越界钳制到契约区间；</li>
 *   <li>方向键上下 = 按档步进（风量 ±1、吹风 ±1、座椅 ±1、温度 ±0.5℃），越界钳制不循环；
 *       上方向加、下方向减，与「上是加、下是减」的直觉一致；</li>
 *   <li>AC 是开关，只有「点一下」一种操作，界面据此只接确认键与触摸。</li>
 * </ul>
 *
 * <p>本类<b>不碰</b> {@link IHvacController}：它只算「目标值是多少」，
 * 由 {@link HvacBarView} 拿去调写入口，与面板里 {@code ClimatePanelWiring} 的分工一致。
 */
public final class HvacBarMath {

    // ---- 格子种类（顺序即条内从左到右的排列，也是焦点遍历顺序） ----

    /** 格子：座椅加热档位。 */
    public static final int KIND_SEAT = 0;
    /** 格子：左（主驾）温度。 */
    public static final int KIND_TEMP_LEFT = 1;
    /** 格子：AC 开关。 */
    public static final int KIND_AC = 2;
    /** 格子：右（副驾）温度。 */
    public static final int KIND_TEMP_RIGHT = 3;
    /** 格子：风量档位。 */
    public static final int KIND_FAN = 4;
    /** 格子：吹风方向。 */
    public static final int KIND_BLOW = 5;

    /** 格子总数。 */
    public static final int COUNT = 6;

    // ---- 操作 ----

    /** 操作：点一下（循环档位 / 切换开关）。 */
    public static final int OP_TAP = 0;
    /** 操作：点左半。 */
    public static final int OP_LEFT = 1;
    /** 操作：点右半。 */
    public static final int OP_RIGHT = 2;
    /** 操作：上方向。 */
    public static final int OP_UP = 3;
    /** 操作：下方向。 */
    public static final int OP_DOWN = 4;

    // ---- 图标代号（绘制侧据此取几何，不引入任何图片资源） ----

    /** 图标：座椅。 */
    public static final int ICON_SEAT = 0;
    /** 图标：温度计。 */
    public static final int ICON_THERMOMETER = 1;
    /** 图标：AC（雪花）。 */
    public static final int ICON_AC = 2;
    /** 图标：风量（扇叶）。 */
    public static final int ICON_FAN = 3;
    /** 图标：吹面。 */
    public static final int ICON_BLOW_FACE = 4;
    /** 图标：吹面 + 吹脚。 */
    public static final int ICON_BLOW_FACE_FEET = 5;
    /** 图标：吹脚。 */
    public static final int ICON_BLOW_FEET = 6;
    /** 图标：吹脚 + 除霜。 */
    public static final int ICON_BLOW_FEET_DEFROST = 7;
    /** 图标：除霜。 */
    public static final int ICON_BLOW_DEFROST = 8;

    /** 温度步进，0.1℃ 整数口径（0.5℃）。 */
    public static final int TEMP_STEP_TENTHS = IHvacController.TEMP_TENTHS_STEP;

    private HvacBarMath() {
    }

    // ---------------- 目标值换算 ----------------

    /**
     * 温度目标值（0.1℃ 整数）。
     *
     * @param op             {@link #OP_*} 之一
     * @param currentTenths  当前温度，0.1℃ 整数
     * @return 钳制到契约区间后的目标值
     */
    public static int tempTarget(int op, int currentTenths) {
        int delta = isUpward(op) ? TEMP_STEP_TENTHS : -TEMP_STEP_TENTHS;
        return clampTenths(currentTenths + delta);
    }

    /**
     * 风量目标值。
     *
     * @param op    {@link #OP_*} 之一
     * @param level 当前档位 0 ~ {@link ClimateState#FAN_MAX}
     * @return 点一下循环；方向键按档步进，越界钳制
     */
    public static int fanTarget(int op, int level) {
        return op == OP_TAP
                ? cycleOf(level, ClimateState.FAN_MAX)
                : stepOf(level, ClimateState.FAN_MIN, ClimateState.FAN_MAX, isUpward(op));
    }

    /**
     * 座椅加热目标值。
     *
     * @param op    {@link #OP_*} 之一
     * @param level 当前档位 0 ~ {@link ClimateState#SEAT_LEVEL_MAX}
     * @return 点一下循环；方向键按档步进，越界钳制
     */
    public static int seatTarget(int op, int level) {
        return op == OP_TAP
                ? cycleOf(level, ClimateState.SEAT_LEVEL_MAX)
                : stepOf(level, ClimateState.SEAT_LEVEL_MIN, ClimateState.SEAT_LEVEL_MAX, isUpward(op));
    }

    /**
     * 吹风方向目标值。
     *
     * @param op   {@link #OP_*} 之一
     * @param mode 当前模式，{@link ClimateState#BLOW_MIN} ~ {@link ClimateState#BLOW_MAX}
     * @return 点一下循环；方向键按档步进，越界钳制
     */
    public static int blowTarget(int op, int mode) {
        return op == OP_TAP
                ? cycleOf(mode, ClimateState.BLOW_MAX)
                : stepOf(mode, ClimateState.BLOW_MIN, ClimateState.BLOW_MAX, isUpward(op));
    }

    /** 点一下是否算「循环」而不是「步进」。 */
    public static boolean isCycleOp(int op) {
        return op == OP_TAP;
    }

    /** 该操作是否让数值变大（点右半 / 下方向 / 点一下）。 */
    public static boolean isUpwardOp(int op) {
        return isUpward(op);
    }

    /**
     * 触摸横坐标落在哪一半：左半返回 {@link #OP_LEFT}，右半返回 {@link #OP_RIGHT}。
     *
     * <p>格子正中是分界，正好让左右两半各占一半，两侧热区都不小于格子的一半——
     * 96dp 的格子下两侧各有 48dp，满足「热区不小于 48dp」。
     *
     * @param tapX     触摸点横坐标（px）
     * @param cellWidth 格子宽度（px）
     */
    public static int halfOf(int tapX, int cellWidth) {
        return tapX * 2 < cellWidth ? OP_LEFT : OP_RIGHT;
    }

    // ---------------- 图标代号 ----------------

    /**
     * 格子种类 → 静态图标代号。
     *
     * <p>吹风格的图标随当前模式变化，不在这里给——由 {@link #blowIcon(int)} 单独算，
     * 免得「种类→图标」这条映射里混进一份随状态变的东西。
     */
    public static int iconOf(int kind) {
        if (kind == KIND_SEAT) {
            return ICON_SEAT;
        }
        if (kind == KIND_AC) {
            return ICON_AC;
        }
        if (kind == KIND_FAN) {
            return ICON_FAN;
        }
        return ICON_THERMOMETER;
    }

    /**
     * 吹风模式 → 图标代号。
     *
     * <p>五种模式各有一套方向箭头：吹面朝侧、吹脚朝下、除霜朝上、两种组合各画两向。
     * 取值域与 {@link ClimateState#BLOW_*} 同源，不另立一套数字。
     */
    public static int blowIcon(int mode) {
        switch (mode) {
            case ClimateState.BLOW_FACE_FEET:
                return ICON_BLOW_FACE_FEET;
            case ClimateState.BLOW_FEET:
                return ICON_BLOW_FEET;
            case ClimateState.BLOW_FEET_DEFROST:
                return ICON_BLOW_FEET_DEFROST;
            case ClimateState.BLOW_DEFROST:
                return ICON_BLOW_DEFROST;
            default:
                return ICON_BLOW_FACE;
        }
    }

    // ---------------- 内部：三个共用小工具 ----------------

    /** 点一下循环：到顶回零。 */
    private static int cycleOf(int value, int max) {
        return value >= max ? 0 : value + 1;
    }

    /** 方向键步进：越界钳制，不循环。 */
    private static int stepOf(int value, int min, int max, boolean upward) {
        return upward ? Math.min(max, value + 1) : Math.max(min, value - 1);
    }

    private static boolean isUpward(int op) {
        return op == OP_RIGHT || op == OP_UP || op == OP_TAP;
    }

    /** 温度钳制到契约区间，与 {@link ClimateState#clampTemp} 同口径。 */
    private static int clampTenths(int tenths) {
        return Math.max(IHvacController.TEMP_TENTHS_MIN,
                Math.min(IHvacController.TEMP_TENTHS_MAX, tenths));
    }
}
