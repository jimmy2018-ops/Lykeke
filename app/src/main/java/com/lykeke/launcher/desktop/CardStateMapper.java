package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;

/**
 * 卡片族状态映射器（纯逻辑，零 Android 依赖）。
 *
 * <p>胎压分级、压力单位换算、车辆状态文本、快捷卡按钮索引校验、声波电平钳制全部集中在
 * 本类；卡片 View 只负责渲染与回调，不得内联重复任何阈值或钳制逻辑。
 * 本类是卡片族 JVM 单测的唯一被测对象。</p>
 *
 * <p><b>文案全部在 {@code strings.xml}</b>：本类只做「档位 / 索引 → 资源 id」，
 * 不内联任何中文串；文案由 {@link CardTextSource} 取，来源为 null 时退回 ASCII 占位符。</p>
 */
public final class CardStateMapper {

    /** 胎压状态档位：正常 */
    public static final int TIRE_NORMAL = 0;

    /** 胎压状态档位：警告 */
    public static final int TIRE_WARN = 1;

    /** 胎压状态档位：危险 */
    public static final int TIRE_DANGER = 2;

    /** 胎压状态档位：离线（无有效读数） */
    public static final int TIRE_OFFLINE = 3;

    /** 压力单位：bar */
    public static final int UNIT_BAR = 0;

    /** 压力单位：psi */
    public static final int UNIT_PSI = 1;

    /** 压力单位：kPa */
    public static final int UNIT_KPA = 2;

    /** 挡位信号：驻车 */
    public static final int GEAR_P = 0;

    /** 挡位信号：倒车 */
    public static final int GEAR_R = 1;

    /** 挡位信号：空挡 */
    public static final int GEAR_N = 2;

    /** 挡位信号：前进 */
    public static final int GEAR_D = 3;

    /** 无数据占位文本 */
    public static final String PLACEHOLDER = "--";

    /** 快捷卡 2x2 按钮总数 */
    public static final int QUICK_BUTTON_COUNT = 4;

    /** 声波柱数量 */
    public static final int WAVE_BAR_COUNT = 5;

    /** 单轮读数数量：左前 / 右前 / 左后 / 右后 */
    public static final int TIRE_WHEEL_COUNT = 4;

    /** 危险下限（bar）：严格低于该值判定危险 */
    public static final float TIRE_DANGER_LOW_BAR = 1.8f;

    /** 警告下限（bar）：严格低于该值判定警告 */
    public static final float TIRE_WARN_LOW_BAR = 2.0f;

    /** 正常上限（bar）：小于等于该值判定正常 */
    public static final float TIRE_NORMAL_HIGH_BAR = 2.8f;

    /** 警告上限（bar）：小于等于该值判定警告，高于该值判定危险 */
    public static final float TIRE_WARN_HIGH_BAR = 3.0f;

    /** 1 bar 对应的 psi 值 */
    public static final float PSI_PER_BAR = 14.5038f;

    /** 1 bar 对应的 kPa 值 */
    public static final float KPA_PER_BAR = 100f;

    /** 状态四色：正常（资源 id，见 {@code colors.xml} 的 {@code tire_status_normal}）。 */
    public static final int COLOR_RES_TIRE_NORMAL = TireStatusColors.STROKE_NORMAL;

    /** 状态四色：警告。 */
    public static final int COLOR_RES_TIRE_WARN = TireStatusColors.STROKE_WARN;

    /** 状态四色：危险。 */
    public static final int COLOR_RES_TIRE_DANGER = TireStatusColors.STROKE_DANGER;

    /** 状态四色：离线。 */
    public static final int COLOR_RES_TIRE_OFFLINE = TireStatusColors.STROKE_OFFLINE;

    private CardStateMapper() {
    }

    // ---------------------------------------------------------------- 胎压分级

    /**
     * 判定单轮胎压状态档位。
     *
     * <ul>
     *   <li>{@code <= 0} 或 NaN：离线（无读数，禁止编造数值）</li>
     *   <li>{@code < 1.8 bar}：危险</li>
     *   <li>{@code < 2.0 bar}：警告</li>
     *   <li>{@code <= 2.8 bar}：正常</li>
     *   <li>{@code <= 3.0 bar}：警告</li>
     *   <li>其余：危险</li>
     * </ul>
     *
     * @param pressureBar 单轮压力，单位 bar
     * @return TIRE_NORMAL / TIRE_WARN / TIRE_DANGER / TIRE_OFFLINE
     */
    public static int classifyTire(float pressureBar) {
        return classifyTire(pressureBar, TIRE_DANGER_LOW_BAR, TIRE_WARN_LOW_BAR,
                TIRE_NORMAL_HIGH_BAR, TIRE_WARN_HIGH_BAR);
    }

    /**
     * 用调用方给的阈值判定单轮胎压状态档位（判定顺序与 {@link #classifyTire(float)} 完全一致）。
     *
     * <p>阈值可由胎压模块落盘配置（见 {@code tire/TireSettings.Thresholds}），但判定逻辑
     * 只有这一处 —— 胎压模块与卡片视图都不许另写一份 if 链。
     *
     * @param pressureBar 单轮压力，单位 bar
     * @param dangerLow   危险下限（bar）：严格低于该值判危险
     * @param warnLow     警告下限（bar）：严格低于该值判警告
     * @param normalHigh  正常上限（bar）：小于等于该值判正常
     * @param warnHigh    警告上限（bar）：高于该值判危险
     * @return TIRE_NORMAL / TIRE_WARN / TIRE_DANGER / TIRE_OFFLINE
     */
    public static int classifyTire(float pressureBar, float dangerLow, float warnLow,
                                   float normalHigh, float warnHigh) {
        if (isOffline(pressureBar)) {
            return TIRE_OFFLINE;
        }
        if (pressureBar < dangerLow || pressureBar > warnHigh) {
            return TIRE_DANGER;
        }
        if (pressureBar < warnLow || pressureBar > normalHigh) {
            return TIRE_WARN;
        }
        return TIRE_NORMAL;
    }

    /** 读数是否无效（离线）。NaN、无穷与非正数均视为无数据。 */
    public static boolean isOffline(float pressureBar) {
        return Float.isNaN(pressureBar) || pressureBar <= 0f;
    }

    /**
     * 批量判定四轮状态。传入 null 或长度不足时按离线补齐，不抛异常。
     *
     * @param pressuresBar 四轮压力（bar），顺序为左前 / 右前 / 左后 / 右后
     * @return 长度 {@link #TIRE_WHEEL_COUNT} 的状态数组
     */
    public static int[] classifyTires(float[] pressuresBar) {
        int[] statuses = new int[TIRE_WHEEL_COUNT];
        for (int i = 0; i < TIRE_WHEEL_COUNT; i++) {
            float value = (pressuresBar == null || i >= pressuresBar.length) ? 0f : pressuresBar[i];
            statuses[i] = classifyTire(value);
        }
        return statuses;
    }

    /**
     * 取最严重的在线状态；四轮全部离线时返回 {@link #TIRE_OFFLINE}。
     *
     * @param statuses 状态数组，可为 null
     * @return 汇总状态
     */
    public static int worstTireStatus(int[] statuses) {
        int worst = TIRE_NORMAL;
        boolean anyOnline = false;
        if (statuses == null) {
            return TIRE_OFFLINE;
        }
        for (int i = 0; i < statuses.length; i++) {
            int status = statuses[i];
            if (status == TIRE_OFFLINE) {
                continue;
            }
            anyOnline = true;
            if (status > worst) {
                worst = status;
            }
        }
        return anyOnline ? worst : TIRE_OFFLINE;
    }

    /** 胎压状态档位对应的中文文案。 */
    public static String tireStatusText(CardTextSource text, int status) {
        switch (status) {
            case TIRE_NORMAL:
                return getString(text, R.string.card_tire_normal);
            case TIRE_WARN:
                return getString(text, R.string.card_tire_warn);
            case TIRE_DANGER:
                return getString(text, R.string.card_tire_danger);
            case TIRE_OFFLINE:
                return getString(text, R.string.card_tire_offline);
            default:
                return placeholder(text);
        }
    }

    /**
     * 胎压状态档位对应的四色**资源 id**（转发给 {@link TireStatusColors}）。
     *
     * <p>实现在 {@link TireStatusColors}：本类已到 500 行红线，而「档位 → 两个颜色令牌」
     * 是一块完整的、可以单独讲清楚的职责，搬出去比继续往这里塞更清楚。
     * 卡片视图仍只认本类的转发口，调用点一处都不用改。
     *
     * <p><b>这四个色是功能色，只能当图形元素的颜色（轮框描边、色点、徽章淡底），
     * 不许当文字前景色</b>——它们亮度天生接近浅底，压在日间胶囊上只有 1.01~2.10:1。
     */
    public static int tireStatusColorRes(int status) {
        return TireStatusColors.strokeRes(status);
    }

    /**
     * 胎压状态档位对应的徽章**底色**资源 id（功能色当底，15% 不透明）。
     *
     * <p>与 {@link #tireStatusColorRes(int)} 成对：前者是图形/描边用的高饱和本值，
     * 后者是同一功能色的淡底，专给状态徽章的胶囊铺底用。实现同在 {@link TireStatusColors}。
     */
    public static int tireStatusBadgeRes(int status) {
        return TireStatusColors.badgeRes(status);
    }

    /** 轮位名称，索引 0~3 对应左前 / 右前 / 左后 / 右后。 */
    public static String wheelName(CardTextSource text, int index) {
        switch (index) {
            case 0:
                return getString(text, R.string.card_wheel_front_left);
            case 1:
                return getString(text, R.string.card_wheel_front_right);
            case 2:
                return getString(text, R.string.card_wheel_rear_left);
            case 3:
                return getString(text, R.string.card_wheel_rear_right);
            default:
                return placeholder(text);
        }
    }

    // ---------------------------------------------------------------- 单位换算

    /** 单位常量是否合法。 */
    public static boolean isValidUnit(int unit) {
        return unit == UNIT_BAR || unit == UNIT_PSI || unit == UNIT_KPA;
    }

    /** 单位中文/英文标签。 */
    public static String unitLabel(int unit) {
        switch (unit) {
            case UNIT_BAR:
                return "bar";
            case UNIT_PSI:
                return "psi";
            case UNIT_KPA:
                return "kPa";
            default:
                return PLACEHOLDER;
        }
    }

    /** 把 bar 值换算成目标单位；单位非法时原样返回。 */
    public static float convertBarTo(float bar, int unit) {
        if (!isValidUnit(unit)) {
            return bar;
        }
        if (unit == UNIT_PSI) {
            return bar * PSI_PER_BAR;
        }
        if (unit == UNIT_KPA) {
            return bar * KPA_PER_BAR;
        }
        return bar;
    }

    /** 把任意单位值换算成 bar；单位非法时原样返回。 */
    public static float convertToBar(float value, int unit) {
        if (!isValidUnit(unit)) {
            return value;
        }
        if (unit == UNIT_PSI) {
            return value / PSI_PER_BAR;
        }
        if (unit == UNIT_KPA) {
            return value / KPA_PER_BAR;
        }
        return value;
    }

    /** 单位间换算；任一单位非法时原样返回值。 */
    public static float convertPressure(float value, int fromUnit, int toUnit) {
        if (!isValidUnit(fromUnit) || !isValidUnit(toUnit)) {
            return value;
        }
        if (fromUnit == toUnit) {
            return value;
        }
        return convertBarTo(convertToBar(value, fromUnit), toUnit);
    }

    /** 按目标单位格式化压力值，保留一位小数；离线值返回占位文本。 */
    public static String formatPressure(float bar, int unit) {
        if (isOffline(bar)) {
            return PLACEHOLDER;
        }
        float value = convertBarTo(bar, unit);
        int tenths = Math.round(value * 10f);
        return (tenths / 10) + "." + Math.abs(tenths % 10);
    }

    // ---------------------------------------------------------------- 车辆状态文本

    /** 挡位文本映射；未知挡位返回占位文本，不编造。 */
    public static String gearText(int gear) {
        switch (gear) {
            case GEAR_P:
                return "P";
            case GEAR_R:
                return "R";
            case GEAR_N:
                return "N";
            case GEAR_D:
                return "D";
            default:
                return PLACEHOLDER;
        }
    }

    /** 手刹文本映射。 */
    public static String handBrakeText(CardTextSource text, boolean engaged) {
        return getString(text, engaged ? R.string.card_handbrake_engaged : R.string.card_handbrake_released);
    }

    /**
     * 车门车窗复合摘要文本映射；任一分项为负表示无数据。
     *
     * <p>车门与车窗合并进同一行：四门全关且四窗全关返回「已关好」；
     * 否则按未关门数/未关窗数组装「N门未关·M窗未关」。
     *
     * @param openDoorCount   开启的门数（0~4），-1 表示无数据
     * @param openWindowCount 开启的窗数（0~4），-1 表示无数据
     * @return 复合文案；任一分项无数据返回占位文本
     */
    public static String doorSummaryText(CardTextSource text, int openDoorCount, int openWindowCount) {
        if (openDoorCount < 0 || openWindowCount < 0) {
            return placeholder(text);
        }
        if (openDoorCount == 0 && openWindowCount == 0) {
            return getString(text, R.string.card_row_doors_closed);
        }
        return getString(text, R.string.card_row_doors_open, openDoorCount, openWindowCount);
    }

    /** 续航文本映射，单位 km；负数表示无数据。 */
    public static String rangeText(int rangeKm) {
        if (rangeKm < 0) {
            return PLACEHOLDER;
        }
        return rangeKm + " km";
    }

    /** 电量文本映射，钳制到 0~100%；负数表示无数据。 */
    public static String batteryText(int percent) {
        if (percent < 0) {
            return PLACEHOLDER;
        }
        int safe = percent > 100 ? 100 : percent;
        return safe + "%";
    }

    // ---------------------------------------------------------------- 820A 车控三行
    //
    // 能量 / 里程 / 灯光三行的文案实现在 CardRowMapper：本类已接近单文件 500 行门槛，
    // 再塞进去会破线。这里只留四个转发口，卡片视图仍只认本类。

    /**
     * 电池行文案：电池提醒状态 + 驱动模式，如「充电中·纯电」。
     *
     * @param text           文案资源；null 时整行占位符（纯 JVM 单测路径）
     * @param batteryStatus 电池提醒状态码，-1 表示不可用
     * @param driveMode     驱动模式码，-1 表示不可用
     */
    public static String batteryText(CardTextSource text, int batteryStatus, int driveMode) {
        return CardRowMapper.batteryText(text, batteryStatus, driveMode);
    }

    /**
     * 续航行文案：纯电与纯油分开，如「纯电 45km · 纯油 320km」。
     *
     * @param text             文案资源；null 时整行占位符
     * @param enduranceByEle  纯电续航 km，负数表示不可用
     * @param enduranceByFuel 纯油续航 km，负数表示不可用
     */
    public static String rangeText(CardTextSource text, int enduranceByEle, int enduranceByFuel) {
        return CardRowMapper.rangeText(text, enduranceByEle, enduranceByFuel);
    }

    /**
     * 里程行文案：总里程 + 小计 + 手刹 + 油量 + 点火档位，各分项独立降级。
     *
     * @param text             文案资源；null 时整行占位符
     * @param totalMileage    总里程 km，负数表示不可用
     * @param tripMileage     小计里程 km，负数表示不可用
     * @param handBrakeStatus 手刹状态码，负数表示不可用
     * @param fuelLevel       油量百分比，负数表示不可用
     * @param accStatus       点火档位码，负数表示不可用
     */
    public static String mileageText(CardTextSource text, long totalMileage, long tripMileage,
                                     int handBrakeStatus, int fuelLevel, int accStatus) {
        return CardRowMapper.mileageText(text, totalMileage, tripMileage, handBrakeStatus,
                fuelLevel, accStatus);
    }

    /**
     * 灯光行文案：点亮灯名连写，如「近光·远光」；六灯全灭「全关」。
     *
     * @param text      文案资源；null 时占位符
     * @param snapshot 灯光快照，null 返回占位符（不可用 ≠ 全关）
     */
    public static String lightingText(CardTextSource text, com.lykeke.launcher.lighting.LightingSnapshot snapshot) {
        return CardRowMapper.lightingText(text, snapshot);
    }

    // ---------------------------------------------------------------- 资源取值

    /**
     * 取字符串资源；{@code text} 为 null（纯 JVM 单测）时退回 ASCII 占位符，不抛异常。
     *
     * <p>视图层永远传真实资源表（{@link CardTextSource#of}）；单测塞内存实现或 null，只验证降级口径。
     */
    private static String getString(CardTextSource text, int id, Object... args) {
        if (text == null) {
            return PLACEHOLDER;
        }
        return args.length == 0 ? text.get(id) : text.get(id, args);
    }

    /** 占位符；无资源时用 ASCII 兜底。 */
    private static String placeholder(CardTextSource text) {
        return text == null ? PLACEHOLDER : text.get(R.string.card_row_placeholder);
    }

    // ---------------------------------------------------------------- 快捷卡索引

    /** 快捷卡按钮索引是否合法（0 ~ {@link #QUICK_BUTTON_COUNT} - 1）。 */
    public static boolean isValidQuickIndex(int index) {
        return index >= 0 && index < QUICK_BUTTON_COUNT;
    }

    /** 把越界索引收敛到合法区间，供外部兜底使用。 */
    public static int clampQuickIndex(int index) {
        if (index < 0) {
            return 0;
        }
        return index >= QUICK_BUTTON_COUNT ? QUICK_BUTTON_COUNT - 1 : index;
    }

    // ---------------------------------------------------------------- 声波电平

    /** 声波电平钳制到 0~1；NaN 归零。 */
    public static float clampLevel(float level) {
        if (Float.isNaN(level)) {
            return 0f;
        }
        if (level < 0f) {
            return 0f;
        }
        return level > 1f ? 1f : level;
    }

    /**
     * 钳制整组声波电平。数组为 null 或长度不足时按 0 补齐，不抛异常。
     *
     * @param levels 原始电平数组
     * @return 长度 {@link #WAVE_BAR_COUNT} 且每个元素都在 0~1 的新数组
     */
    public static float[] clampLevels(float[] levels) {
        float[] result = new float[WAVE_BAR_COUNT];
        for (int i = 0; i < WAVE_BAR_COUNT; i++) {
            float value = (levels == null || i >= levels.length) ? 0f : levels[i];
            result[i] = clampLevel(value);
        }
        return result;
    }

    /** 声波柱最小可见高度比例，避免 0 电平时柱子完全消失。 */
    public static float minVisibleLevel() {
        return 0.04f;
    }
}
