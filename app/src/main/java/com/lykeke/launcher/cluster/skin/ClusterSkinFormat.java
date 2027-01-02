package com.lykeke.launcher.cluster.skin;

import com.lykeke.launcher.desktop.CardStateMapper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 「三带新能源」纯 Java 文案格式化与动态布局计算（零 Android 依赖，可在纯 JVM 单测直接跑）。
 *
 * <p>所有会产生字符串拼接或格式化的入口（{@link #powerText}、{@link #percentText}、
 * {@link #tireValueText}、{@link #formatClockHm}）只在渲染协调器的非绘制同步阶段调用并缓存；
 * 字符串拼接结果绝不放进 {@code draw*} 方法。
 */
public final class ClusterSkinFormat {

    /** 转向箭头种类下标（与顶部导航带四个预建 Path 下标一致）：0=右(默认)、1=左、2=直行、3=掉头。 */
    public static final int TURN_RIGHT = 0;
    public static final int TURN_LEFT = 1;
    public static final int TURN_STRAIGHT = 2;
    public static final int TURN_UTURN = 3;

    /** 胎压数值取色槽位：0=ink（含 OFFLINE 离线 --）、1=警示橙、2=危险红。 */
    public static final int COLOR_SLOT_INK = 0;
    public static final int COLOR_SLOT_WARN = 1;
    public static final int COLOR_SLOT_DANGER = 2;

    /** 功率表满量程（kW）与零点左右各半轨道的逻辑像素半跨距（225 - 92 = 133）。 */
    public static final float POWER_FULL_SCALE_KW = 150f;
    public static final float POWER_ZERO_X = 225f;
    public static final float POWER_HALF_SPAN = 133f;
    public static final float POWER_LEFT_END_X = POWER_ZERO_X - POWER_HALF_SPAN;
    public static final float POWER_RIGHT_END_X = POWER_ZERO_X + POWER_HALF_SPAN;

    /** 顶部导航动态排布锚点（对齐附章 §C：默认单位 x=922、道路 x=966、文字右界 1446）。 */
    public static final float NAV_DISTANCE_X = 836f;
    public static final float NAV_UNIT_ANCHOR_X = 922f;
    public static final float NAV_ROAD_ANCHOR_X = 966f;
    public static final float NAV_TEXT_MAX_RIGHT = 1446f;
    public static final float NAV_NUM_TO_UNIT_GAP = 18f;
    public static final float NAV_UNIT_TO_ROAD_GAP = 20f;

    private static final String SUFFIX_KM = " km";
    private static final String SUFFIX_M = " m";
    private static final String UNIT_KM = "km";
    private static final String UNIT_M = "\u7c73";
    private static final String UNKNOWN_DASH = "--";
    private static final String UNKNOWN_KW = "-- kW";
    private static final String UNKNOWN_PCT = "--%";
    private static final String ELLIPSIS_DASH_EMPTY = "";

    private static final String KEY_UTURN = "\u6389\u5934";
    private static final String KEY_LEFT = "\u5de6";
    private static final String KEY_RIGHT = "\u53f3";
    private static final String KEY_STRAIGHT = "\u76f4\u884c";

    private ClusterSkinFormat() {
    }

    /** 转向文案 → 预建箭头下标；优先级：掉头 > 左 > 右 > 直行 > 默认向右；null/空串向右。 */
    public static int turnKind(String action) {
        if (action == null || action.isEmpty()) {
            return TURN_RIGHT;
        }
        if (action.contains(KEY_UTURN)) {
            return TURN_UTURN;
        }
        if (action.contains(KEY_LEFT)) {
            return TURN_LEFT;
        }
        if (action.contains(KEY_RIGHT)) {
            return TURN_RIGHT;
        }
        if (action.contains(KEY_STRAIGHT)) {
            return TURN_STRAIGHT;
        }
        return TURN_RIGHT;
    }

    /** 距离数值部分：去掉结尾的 " m" 或 " km"（不在绘制期重复拼 "m"）；无后缀原样返回。 */
    public static String distanceNumber(String distanceText) {
        if (distanceText == null || distanceText.isEmpty()) {
            return UNKNOWN_DASH;
        }
        if (distanceText.endsWith(SUFFIX_KM)) {
            String num = distanceText.substring(0, distanceText.length() - SUFFIX_KM.length());
            return num.isEmpty() ? UNKNOWN_DASH : num;
        }
        if (distanceText.endsWith(SUFFIX_M)) {
            String num = distanceText.substring(0, distanceText.length() - SUFFIX_M.length());
            return num.isEmpty() ? UNKNOWN_DASH : num;
        }
        return distanceText;
    }

    /** 距离单位：以 " km" 结尾返回 "km"，以 " m" 结尾返回中文米单位，其余（如 "--"）返回 ""。 */
    public static String distanceUnit(String distanceText) {
        if (distanceText == null) {
            return ELLIPSIS_DASH_EMPTY;
        }
        if (distanceText.endsWith(SUFFIX_KM)) {
            return UNIT_KM;
        }
        if (distanceText.endsWith(SUFFIX_M)) {
            return UNIT_M;
        }
        return ELLIPSIS_DASH_EMPTY;
    }

    /** 单位左缘 x：默认锚点 922；数字较宽（单位会压回数字）时向右推到数字右缘 + 间隙。 */
    public static float navUnitX(float numAdvance) {
        float pushX = NAV_DISTANCE_X + Math.max(0f, numAdvance) + NAV_NUM_TO_UNIT_GAP;
        return Math.max(NAV_UNIT_ANCHOR_X, pushX);
    }

    /** 道路左缘 x：默认锚点 966；单位（或其占位）向右挤时紧跟单位右缘 + 间隙，并保证在右界内。 */
    public static float navRoadX(float unitX, float unitAdvance, boolean hasUnit) {
        float tail = unitX + (hasUnit ? Math.max(0f, unitAdvance) : 0f) + NAV_UNIT_TO_ROAD_GAP;
        float roadX = Math.max(NAV_ROAD_ANCHOR_X, tail);
        return Math.min(Math.max(NAV_ROAD_ANCHOR_X, roadX), NAV_TEXT_MAX_RIGHT);
    }

    /** 道路文字最大可用宽：右界固定为 1446，确保椭圆化后的字形不越出台阶薄底。 */
    public static float navRoadMaxWidth(float roadX) {
        return Math.max(0f, NAV_TEXT_MAX_RIGHT - roadX);
    }

    /** 有读数且有功率数值时是否画蓝色功率条（未知不画，0 kW 不画，与零刻线重叠的零长条省略）。 */
    public static boolean shouldDrawPowerBar(boolean hasPowerKw, int powerKw) {
        return hasPowerKw && powerKw != 0;
    }

    /** 功率归一比例：未知为 0，其余按 150 kW 满量程收敛到 [-1, 1]。 */
    public static float powerFraction(boolean hasPowerKw, int powerKw) {
        if (!hasPowerKw) {
            return 0f;
        }
        return clampSigned(powerKw / POWER_FULL_SCALE_KW);
    }

    /** 功率条末端 x：正功率向右伸出 225，负功率向左伸出 225；输入越界/NaN 收敛到轨道两端。 */
    public static float powerBarEndX(float fraction) {
        return POWER_ZERO_X + POWER_HALF_SPAN * clampSigned(fraction);
    }

    /** 功率文案：未知 "-- kW"（中间带空格），正功率补 "+" 号，0 为 "0 kW"。 */
    public static String powerText(boolean hasPowerKw, int powerKw) {
        if (!hasPowerKw) {
            return UNKNOWN_KW;
        }
        return powerKw > 0 ? "+" + powerKw + " kW" : powerKw + " kW";
    }

    /** 百分比填充比例：未知为 0，有值按 [0,100] 截断。 */
    public static float percentFraction(boolean hasValue, int percent) {
        return hasValue ? ClusterSkinGeometry.clamp01(percent / 100f) : 0f;
    }

    /** 百分比文案：未知 "--%"，其余为整数百分比。 */
    public static String percentText(boolean hasValue, int percent) {
        return hasValue ? percent + "%" : UNKNOWN_PCT;
    }

    /** 细轨道填充右端 x（轨道左端固定，宽 × 比例）；未知时恰等于 left（宽 0）。 */
    public static float filledRight(float left, float width, boolean hasValue, int percent) {
        return left + Math.max(0f, width) * percentFraction(hasValue, percent);
    }

    /** 胎压读数合法性：须在 (0, 10] 且非 NaN、非正负无穷。 */
    public static boolean isValidTireBar(float bar) {
        return bar > 0f && bar <= 10f && !Float.isNaN(bar) && !Float.isInfinite(bar);
    }

    /** 胎压数值文案：合法按 Locale.US 保留一位小数（如 "2.5"、"2.0"），非法/离线一律 "--"。 */
    public static String tireValueText(float bar) {
        return isValidTireBar(bar) ? String.format(Locale.US, "%.1f", bar) : UNKNOWN_DASH;
    }

    /** 胎压数值取色槽位：仅 TIRE_WARN/TIRE_DANGER 换警示色；OFFLINE（显示 "--"）保持 ink。 */
    public static int tireColorSlot(int level) {
        if (level == CardStateMapper.TIRE_WARN) {
            return COLOR_SLOT_WARN;
        }
        if (level == CardStateMapper.TIRE_DANGER) {
            return COLOR_SLOT_DANGER;
        }
        return COLOR_SLOT_INK;
    }

    /** 挡位选中下标：hasGear 且 P/R/N/D（忽略大小写、容忍首尾空白）时返回 0..3，否则 -1（不画红框）。 */
    public static int selectedGearIndex(boolean hasGear, String gear) {
        if (!hasGear || gear == null) {
            return -1;
        }
        String g = gear.trim();
        if ("P".equalsIgnoreCase(g)) {
            return 0;
        }
        if ("R".equalsIgnoreCase(g)) {
            return 1;
        }
        if ("N".equalsIgnoreCase(g)) {
            return 2;
        }
        if ("D".equalsIgnoreCase(g)) {
            return 3;
        }
        return -1;
    }

    /** 预分配复用的系统时钟文案：按指定时区输出 24 小时制 HH:mm（只在分钟桶变化时调用）。 */
    public static String formatClockHm(long epochMillis, TimeZone zone) {
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.US);
        format.setTimeZone(zone == null ? TimeZone.getDefault() : zone);
        return format.format(new Date(epochMillis));
    }

    /** 本地分钟桶：同一分钟内复用缓存字符串，避免每帧格式化日期（纯除法，兼容 API 19）。 */
    public static long clockMinuteBucket(long epochMillis) {
        long q = epochMillis / 60000L;
        return (epochMillis < 0L && epochMillis % 60000L != 0L) ? q - 1L : q;
    }

    /** 淡入系数乘到已有 paint alpha 上（截断 [0,255]，fade 越界或 NaN 经 clamp01 收敛）。 */
    public static int scaledAlpha(int baseAlpha, float fade) {
        int scaled = Math.round(baseAlpha * ClusterSkinGeometry.clamp01(fade));
        if (scaled < 0) {
            return 0;
        }
        return Math.min(255, scaled);
    }

    /**
     * 预烘焙径向光晕/阴影位图的像素 alpha：椭圆归一化坐标 (dxNorm, dyNorm) 在原点恰为
     * maxAlpha，向外按 smoothstep(1-r) 单调衰减，r>=1 的边缘严格为 0。
     */
    public static int radialGlowAlpha(int maxAlpha, float dxNorm, float dyNorm) {
        float r2 = dxNorm * dxNorm + dyNorm * dyNorm;
        if (r2 >= 1f) {
            return 0;
        }
        float u = 1f - (float) Math.sqrt(Math.max(0f, r2));
        float smooth = u * u * (3f - 2f * u);
        return Math.round(maxAlpha * smooth);
    }

    private static float clampSigned(float value) {
        if (Float.isNaN(value)) {
            return 0f;
        }
        if (value < -1f) {
            return -1f;
        }
        return value > 1f ? 1f : value;
    }
}
