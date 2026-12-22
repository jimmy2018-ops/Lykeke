package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;
import com.lykeke.launcher.lighting.LightingSnapshot;

/**
 * 820A 车控卡片行文案映射（纯逻辑，零 Android 依赖）。
 *
 * <p>能量 / 仪表里程 / 灯光三行的文案组装集中在这里：卡片视图只渲染，
 * {@link CardStateMapper} 只保留胎压与车辆基础状态那部分，两边都不内联重复拼字符串。
 *
 * <p><b>文案全部在 {@code strings.xml}</b>：本类只做「协议码 → 资源 id」与分项拼接，
 * 不内联任何中文串；文案由 {@link CardTextSource} 取，生产路径包真实资源、
 * 单测路径塞内存实现。改文案与国际化因此只动资源文件，与 Dock 空调文案同一口径。
 * 协议码与资源 id 的对应关系仍写在这里，是唯一一处「厂商码 → 界面文案」的翻译点。
 *
 * <p>所有方法都不返回 null；任一数值不可用（负数）时对应分项显示占位符，
 * 全不可用则整行显示占位符 —— 不编造 0，也不编造「全关」。
 * {@link CardTextSource} 为 null 时退回 ASCII 占位符，不抛异常。
 */
public final class CardRowMapper {

    /** 电池提醒状态码：充电中（厂商 SDK 协议值）。 */
    public static final int BATTERY_CHARGING = 3;

    /** 电池提醒状态码：已充满。 */
    public static final int BATTERY_CHARGE_COMPLETE = 4;

    /** 电池提醒状态码：充电异常。 */
    public static final int BATTERY_CHARGE_ERROR = 5;

    /** 驱动模式：纯电驱动（厂商 SDK 协议值）。 */
    public static final int DRIVE_PURE_ELECTRIC = 2;

    /** 驱动模式：纯油驱动。 */
    public static final int DRIVE_FUEL = 3;

    /** 驱动模式：并联驱动。 */
    public static final int DRIVE_PARALLEL = 4;

    /** 驱动模式：行车充电。 */
    public static final int DRIVE_CHARGING = 7;

    /** 手刹状态码：拉起（厂商 SDK 常量族）。 */
    public static final int HANDBRAKE_LOCK = 2097921;

    /** 手刹状态码：释放。 */
    public static final int HANDBRAKE_RELEASE = 2097922;

    /** 点火档位码：熄火（厂商 SDK 常量族）。 */
    public static final int ACC_OFF = 1;

    /** 点火档位码：附件通电。 */
    public static final int ACC_ON = 2;

    /** 点火档位码：起动中。 */
    public static final int ACC_CRANK = 3;

    /** 点火档位码：运行。 */
    public static final int ACC_RUN = 4;

    private CardRowMapper() {
    }

    // ---------------------------------------------------------------- 能量

    /**
     * 电池行文案：电池提醒状态 + 驱动模式，如「充电中·纯电」。
     *
     * <p>厂商 SDK 没有当前电量百分比方法，本行给的是提醒状态与驱动模式。
     *
     * @param text          文案来源；null 时整行返回占位符
     * @param batteryStatus 电池提醒状态码，-1 表示不可用
     * @param driveMode     驱动模式码，-1 表示不可用
     * @return 复合文案，绝不返回 null
     */
    public static String batteryText(CardTextSource text, int batteryStatus, int driveMode) {
        String status = batteryStatusText(text, batteryStatus);
        String mode = driveModeText(text, driveMode);
        // 两项都不可用时只留一个占位符，不拼成「--·--」
        if (isPlaceholder(text, status) && isPlaceholder(text, mode)) {
            return placeholder(text);
        }
        return joinParts("·", status, mode);
    }

    /**
     * 续航行文案：纯电与纯油续航分开显示，如「纯电 45km · 纯油 320km」。
     *
     * <p>非插混车型两项都不可用，返回占位符；只有一项可用时另一项显示占位符。
     *
     * @param text            文案来源；null 时整行返回占位符
     * @param enduranceByEle  纯电续航 km，负数表示不可用
     * @param enduranceByFuel 纯油续航 km，负数表示不可用
     * @return 复合文案，绝不返回 null
     */
    public static String rangeText(CardTextSource text, int enduranceByEle, int enduranceByFuel) {
        if (enduranceByEle < 0 && enduranceByFuel < 0) {
            return placeholder(text);
        }
        String electric = getString(text, R.string.card_row_range_electric,
                enduranceKm(text, enduranceByEle));
        String fuel = getString(text, R.string.card_row_range_fuel, enduranceKm(text, enduranceByFuel));
        return joinParts(" · ", electric, fuel);
    }

    /** 电池提醒状态码 → 文案；未知码返回占位符，不猜。 */
    private static String batteryStatusText(CardTextSource text, int batteryStatus) {
        switch (batteryStatus) {
            case BATTERY_CHARGING:
                return getString(text, R.string.card_row_battery_charging);
            case BATTERY_CHARGE_COMPLETE:
                return getString(text, R.string.card_row_battery_complete);
            case BATTERY_CHARGE_ERROR:
                return getString(text, R.string.card_row_battery_error);
            default:
                return placeholder(text);
        }
    }

    /** 驱动模式码 → 文案；未知码返回占位符，不猜。 */
    private static String driveModeText(CardTextSource text, int driveMode) {
        switch (driveMode) {
            case DRIVE_PURE_ELECTRIC:
                return getString(text, R.string.card_row_drive_electric);
            case DRIVE_FUEL:
                return getString(text, R.string.card_row_drive_fuel);
            case DRIVE_PARALLEL:
                return getString(text, R.string.card_row_drive_parallel);
            case DRIVE_CHARGING:
                return getString(text, R.string.card_row_drive_charging);
            default:
                return placeholder(text);
        }
    }

    /** 续航单值：不可用显示占位符，可用带单位。 */
    private static String enduranceKm(CardTextSource text, int km) {
        return km < 0 ? placeholder(text) : getString(text, R.string.card_row_distance_km, km);
    }

    // ---------------------------------------------------------------- 仪表里程

    /**
     * 里程行文案：总里程 + 小计里程 + 手刹 + 油量 + 点火档位，如
     * 「总 12345km · 小计 67km · 手刹 · 油 80% · 行驶」。
     *
     * <p>各分项独立降级：读不到的项不出现在文案里；全部读不到返回占位符。
     *
     * @param text            文案来源；null 时整行返回占位符
     * @param totalMileage    总里程 km，负数表示不可用
     * @param tripMileage     小计里程 km，负数表示不可用
     * @param handBrakeStatus 手刹状态码，负数表示不可用
     * @param fuelLevel       油量百分比，负数表示不可用
     * @param accStatus       点火档位码，负数表示不可用
     * @return 复合文案，绝不返回 null
     */
    public static String mileageText(CardTextSource text, long totalMileage, long tripMileage,
                                     int handBrakeStatus, int fuelLevel, int accStatus) {
        String total = totalMileage < 0
                ? null : getString(text, R.string.card_row_total_mileage, totalMileage);
        String trip = tripMileage < 0
                ? null : getString(text, R.string.card_row_trip_mileage, tripMileage);
        String fuel = fuelLevel < 0
                ? null : getString(text, R.string.card_row_fuel_level, clampPercent(fuelLevel));
        String row = joinParts(" · ", total, trip, handBrakeText(text, handBrakeStatus),
                fuel, accText(text, accStatus));
        return row.length() == 0 ? placeholder(text) : row;
    }

    /** 手刹状态码 → 文案；未知码返回 null（该分项不进文案），不猜。 */
    private static String handBrakeText(CardTextSource text, int handBrakeStatus) {
        switch (handBrakeStatus) {
            case HANDBRAKE_LOCK:
                return getString(text, R.string.card_row_handbrake_lock);
            case HANDBRAKE_RELEASE:
                return getString(text, R.string.card_row_handbrake_release);
            default:
                return null;
        }
    }

    /** 点火档位码 → 文案；未知码返回 null（该分项不进文案），不猜。 */
    private static String accText(CardTextSource text, int accStatus) {
        switch (accStatus) {
            case ACC_OFF:
                return getString(text, R.string.card_row_acc_off);
            case ACC_ON:
                return getString(text, R.string.card_row_acc_on);
            case ACC_CRANK:
                return getString(text, R.string.card_row_acc_crank);
            case ACC_RUN:
                return getString(text, R.string.card_row_acc_run);
            default:
                return null;
        }
    }

    /** 百分比钳制到 0~100。 */
    private static int clampPercent(int percent) {
        if (percent < 0) {
            return 0;
        }
        return percent > 100 ? 100 : percent;
    }

    // ---------------------------------------------------------------- 灯光

    /**
     * 灯光行文案：把点亮的灯名连起来，如「近光·远光」；六灯全灭返回「全关」。
     *
     * @param text     文案来源；null 时返回占位符
     * @param snapshot 灯光快照，为 null 时返回占位符（不可用 ≠ 全关，不编造）
     * @return 文案，绝不返回 null
     */
    public static String lightingText(CardTextSource text, LightingSnapshot snapshot) {
        if (snapshot == null) {
            return placeholder(text);
        }
        String row = joinParts("·",
                lampText(text, snapshot.dippedBeamOn, R.string.card_row_lamp_dipped),
                lampText(text, snapshot.mainBeamOn, R.string.card_row_lamp_main),
                lampText(text, snapshot.frontFogOn, R.string.card_row_lamp_front_fog),
                lampText(text, snapshot.rearFogOn, R.string.card_row_lamp_rear_fog),
                lampText(text, snapshot.daytimeRunningOn, R.string.card_row_lamp_daytime),
                lampText(text, snapshot.hazardFlasherOn, R.string.card_row_lamp_hazard));
        return row.length() == 0 ? getString(text, R.string.card_row_lamp_all_off) : row;
    }

    /** 灯亮则返回灯名，不亮返回 null（由 {@link #joinParts} 跳过）。 */
    private static String lampText(CardTextSource text, boolean on, int labelRes) {
        return on ? getString(text, labelRes) : null;
    }

    // ---------------------------------------------------------------- 拼接与取值

    /** 用给定分隔符连接非空分项；全部为 null 时返回空串（由调用方决定怎么降级）。 */
    private static String joinParts(String separator, String... parts) {
        StringBuilder row = new StringBuilder();
        for (String part : parts) {
            if (part == null) {
                continue;
            }
            if (row.length() > 0) {
                row.append(separator);
            }
            row.append(part);
        }
        return row.toString();
    }

    /** 取字符串资源；来源缺失（纯 JVM 单测）时退回占位符，不抛异常。 */
    private static String getString(CardTextSource text, int id, Object... args) {
        if (text == null) {
            return CardStateMapper.PLACEHOLDER;
        }
        return args.length == 0 ? text.get(id) : text.get(id, args);
    }

    /** 占位符；无文案来源时用 ASCII 兜底，保证纯 JVM 单测也拿到非空文案。 */
    private static String placeholder(CardTextSource text) {
        return text == null ? CardStateMapper.PLACEHOLDER : text.get(R.string.card_row_placeholder);
    }

    /** 该分项是否为占位符（用于「两项都不可用只留一个占位符」的判定）。 */
    private static boolean isPlaceholder(CardTextSource text, String value) {
        return placeholder(text).equals(value);
    }
}
