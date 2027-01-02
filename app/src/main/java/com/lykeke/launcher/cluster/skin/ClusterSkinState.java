package com.lykeke.launcher.cluster.skin;

import com.lykeke.launcher.desktop.CardStateMapper;

import java.util.Locale;

/**
 * 三带式仪表皮肤的不可变数据快照与纯派生逻辑（零 Android 依赖，Builder 构造）。
 *
 * <p>规范化集中在私有构造函数一处完成： Builder 与 {@link #toBuilder()} 产出的实例
 * 满足同一组不变量（speed ≥ 0、battery ∈ {-1,0..100}、lyricProgress ∈ [0,1] 且 NaN→0、
 * 所有单行文本字段非 null）。挡位与电量在顶部开口二选一，挡位优先。
 *
 * <p><b>三带布局新增的一组字段</b>（胎压 / 油量 / 功率 / 时间 / 投屏让位）同样只在这一个构造函数里
 * 规范化，未知档一律用各字段自己的哨兵值（胎压 {@code -1f}、油量 {@code -1}、功率
 * {@link #POWER_UNKNOWN}、时间 {@code ""}），界面层据此画 {@code --}，不猜数。
 */
public final class ClusterSkinState {

    /** 四轮数量（顺序 FL / FR / RL / RR，与 {@link CardStateMapper} 的轮位序一致）。 */
    public static final int TIRE_COUNT = CardStateMapper.TIRE_WHEEL_COUNT;

    /** 胎压未知档：无读数、负值、非有限值、超出合法区间都归到它。 */
    public static final float TIRE_UNKNOWN = -1f;

    /** 油量未知档。 */
    public static final int FUEL_UNKNOWN = -1;

    /** 功率未知档（默认值即未知：本工程没有真实功率通道）。 */
    public static final int POWER_UNKNOWN = Integer.MIN_VALUE;

    /** 合法胎压区间的上界（bar），不含端点；超出即视为坏读数。 */
    private static final float TIRE_MAX_BAR = 10f;

    private static final ClusterSkinState EMPTY = new Builder().build();

    private final float speedKmh;
    private final String gear;
    private final int batteryPercent;
    private final boolean navActive;
    private final String navActionText;
    private final String roadName;
    private final int distanceMeters;
    private final int laneCount;
    private final int recommendedLaneMask;
    private final String laneHint;
    private final String lyricText;
    private final float lyricProgress;
    private final boolean dayMode;
    private final boolean parkedFlag;

    private final float[] tireBars;
    private final int[] tireLevels;
    private final int fuelPercent;
    private final int powerKw;
    private final String clockText;
    private final boolean naviCasting;
    private final boolean musicCasting;

    // 构造期一次性算好的展示串：onDraw 直接取，零 String 拼接分配
    private final String speedText;
    private final String topSlotText;
    private final String distanceText;
    private final String navTitleText;
    private final String laneHintText;
    private final float speedFraction;

    private ClusterSkinState(Builder b) {
        this.speedKmh = cleanSpeed(b.speedKmh);
        this.gear = cleanGear(b.gear);
        this.batteryPercent = clampBattery(b.batteryPercent);
        this.navActive = b.navActive;
        this.navActionText = ClusterSkinText.normalizeSingleLine(b.navActionText);
        this.roadName = ClusterSkinText.normalizeSingleLine(b.roadName);
        this.distanceMeters = clampMeters(b.distanceMeters);
        this.laneCount = Math.max(0, b.laneCount);
        this.recommendedLaneMask = b.recommendedLaneMask;
        this.laneHint = ClusterSkinText.normalizeSingleLine(b.laneHint);
        this.lyricText = ClusterSkinText.normalizeSingleLine(b.lyricText);
        this.lyricProgress = ClusterSkinGeometry.clamp01(b.lyricProgress);
        this.dayMode = b.dayMode;
        this.parkedFlag = b.parked;
        this.tireBars = cleanBars(b);
        this.tireLevels = cleanLevels(b);
        this.fuelPercent = clampPercent(b.fuelPercent, -1);
        this.powerKw = b.powerKw;
        this.clockText = ClusterSkinText.normalizeSingleLine(b.clockText);
        this.naviCasting = b.naviCasting;
        this.musicCasting = b.musicCasting;
        this.speedText = String.valueOf(Math.round(this.speedKmh));
        this.topSlotText = buildTopSlotText(this.gear, this.batteryPercent);
        this.distanceText = formatDistance(this.distanceMeters);
        this.navTitleText = this.roadName.isEmpty() ? this.navActionText : this.roadName;
        this.laneHintText = this.laneHint.isEmpty() ? this.navActionText : this.laneHint;
        this.speedFraction = ClusterSkinGeometry.speedFraction(this.speedKmh);
    }

    public static ClusterSkinState empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    // ---------------- 基础只读访问器 ----------------

    public float getSpeedKmh() {
        return speedKmh;
    }

    /** 挡位可空（未给或空白时为 null，已转大写如 "D" / "P"）。 */
    public String getGear() {
        return gear;
    }

    public boolean hasGear() {
        return gear != null && !gear.isEmpty();
    }

    public int getBatteryPercent() {
        return batteryPercent;
    }

    public boolean hasBattery() {
        return batteryPercent >= 0;
    }

    public boolean isNavActive() {
        return navActive;
    }

    public boolean hasNav() {
        return navActive;
    }

    public String getNavActionText() {
        return navActionText;
    }

    public String getRoadName() {
        return roadName;
    }

    public int getDistanceMeters() {
        return distanceMeters;
    }

    public int getLaneCount() {
        return laneCount;
    }

    public int getRecommendedLaneMask() {
        return recommendedLaneMask;
    }

    public String getLaneHint() {
        return laneHint;
    }

    public String getLyricText() {
        return lyricText;
    }

    public float getLyricProgress() {
        return lyricProgress;
    }

    public boolean isDayMode() {
        return dayMode;
    }

    // ---------------- 三带布局：胎压 / 油量 / 功率 / 时间 ----------------

    /**
     * 取某一轮的胎压（bar）。
     *
     * @param index 0=左前 FL、1=右前 FR、2=左后 RL、3=右后 RR
     * @return 压力值；越界索引、无读数、非有限值或落在 (0,10] 之外时返回 {@link #TIRE_UNKNOWN}
     */
    public float getTirePressureBar(int index) {
        if (index < 0 || index >= tireBars.length) {
            return TIRE_UNKNOWN;
        }
        return tireBars[index];
    }

    /**
     * 取某一轮的胎压分级。
     *
     * @param index 同上
     * @return {@code CardStateMapper.TIRE_NORMAL / TIRE_WARN / TIRE_DANGER}；
     *         越界索引或无读数时为 {@link CardStateMapper#TIRE_OFFLINE}
     */
    public int getTireLevel(int index) {
        if (index < 0 || index >= tireLevels.length) {
            return CardStateMapper.TIRE_OFFLINE;
        }
        return tireLevels[index];
    }

    /** 油量百分比：0..100，未知为 {@link #FUEL_UNKNOWN}。 */
    public int getFuelPercent() {
        return fuelPercent;
    }

    public boolean hasFuel() {
        return fuelPercent >= 0;
    }

    /** 功率（kW），未知为 {@link #POWER_UNKNOWN}。 */
    public int getPowerKw() {
        return powerKw;
    }

    public boolean hasPowerKw() {
        return powerKw != POWER_UNKNOWN;
    }

    /** 左上时间文本 {@code HH:mm}；未给时为 
    /** 左上时间文本 {@code HH:mm}；未给时为 ""（界面不画）。 */
    public String getClockText() {
        return clockText;
    }

    public boolean hasClock() {
        return !clockText.isEmpty();
    }

    // ---------------- 投屏让位（派生可见性） ----------------

    /** 地图此刻是否在投屏（由数据层从副屏歌词层读取）。 */
    public boolean isNaviCasting() {
        return naviCasting;
    }

    /** 音乐 / 歌词此刻是否在投屏。 */
    public boolean isMusicCasting() {
        return musicCasting;
    }

    /** 中央车（车图 + 光晕 + 柔影 + 底部能量波浪）可见 = 地图未投屏。 */
    public boolean isCenterCarVisible() {
        return !naviCasting;
    }

    /** 右侧四胎压区可见 = 音乐未投屏（与地图投屏无关，两项各自独立）。 */
    public boolean isTpmsVisible() {
        return !musicCasting;
    }

    // ---------------- 派生展示与降级真值 ----------------

    /** 停车判定：显式 parked 或车速为 0 或挡位 P（非 P 之外的负值已在构造期归 0）。 */
    public boolean isParked() {
        return parkedFlag || speedKmh <= 0f || "P".equals(gear);
    }

    public String getSpeedText() {
        return speedText;
    }

    public float getSpeedFraction() {
        return speedFraction;
    }

    /** 顶部开口文本：有挡位显挡位，否则有电量显「电量%」，否则空串——二者互斥。 */
    public String getTopSlotText() {
        return topSlotText;
    }

    public boolean isGearInTopSlot() {
        return hasGear();
    }

    public boolean isBatteryInTopSlot() {
        return !hasGear() && hasBattery();
    }

    /** 左侧车道卡可见 = 导航中（无导航整块不挂，不留空玻璃框）。 */
    public boolean isLeftCardVisible() {
        return navActive;
    }

    /** 左侧格阵可见：导航中且车道数 > 0。 */
    public boolean isLaneGridVisible() {
        return navActive && laneCount > 0;
    }

    /** 无车道数据兜底大箭头：仅在导航中且车道数为 0 时出现（区别于无导航隐藏）。 */
    public boolean isLaneArrowFallback() {
        return navActive && laneCount == 0;
    }

    /** 实际画出的车道格数（0~3）。 */
    public int getVisibleLaneCount() {
        return ClusterSkinGeometry.visibleLaneCount(laneCount);
    }

    public boolean hasMoreLanesHint() {
        return ClusterSkinGeometry.hasMoreLanesHint(laneCount);
    }

    public boolean isLaneRecommended(int index) {
        return ClusterSkinGeometry.isLaneRecommended(recommendedLaneMask, index);
    }

    /** 右上导航卡可见 = 导航中（与车道数无关，arrow/路名/距离 卡不依赖车道格）。 */
    public boolean isNavCardVisible() {
        return navActive;
    }

    /** 歌词卡可见：有非空歌词才挂，空歌词整块隐藏。 */
    public boolean isLyricCardVisible() {
        return !lyricText.isEmpty();
    }

    public boolean hasLyric() {
        return !lyricText.isEmpty();
    }

    public String getDistanceText() {
        return distanceText;
    }

    /** 导航卡标题行：优先路名，路名为空退回导航动作提示（均可能为 ""，绝不为 null）。 */
    public String getNavTitleText() {
        return navTitleText;
    }

    /** 车道卡提示行：优先 laneHint，空则退回 navActionText（"" 时不画）。 */
    public String getLaneHintText() {
        return laneHintText;
    }

    private static float cleanSpeed(float v) {
        if (Float.isNaN(v) || v <= 0f) {
            return 0f;
        }
        return Math.min(v, 9999f);
    }

    private static String cleanGear(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.US);
    }

    /** 四轮压力规范化：合法区间 (0,10]，其余（含 NaN / 负数 / 0 / 越界）记未知。 */
    private static float[] cleanBars(Builder b) {
        float[] out = new float[TIRE_COUNT];
        for (int i = 0; i < TIRE_COUNT; i++) {
            float v = b.tireBar(i);
            boolean ok = !Float.isNaN(v) && !Float.isInfinite(v) && v > 0f && v <= TIRE_MAX_BAR;
            out[i] = ok ? v : TIRE_UNKNOWN;
        }
        return out;
    }

    /** 四轮分级：无有效读数一律离线，有读数时只认 CardStateMapper 的四个合法档。 */
    private static int[] cleanLevels(Builder b) {
        int[] out = new int[TIRE_COUNT];
        boolean[] known = new boolean[TIRE_COUNT];
        for (int i = 0; i < TIRE_COUNT; i++) {
            float bar = b.tireBar(i);
            known[i] = !Float.isNaN(bar) && !Float.isInfinite(bar) && bar > 0f
                    && bar <= TIRE_MAX_BAR;
            int level = b.tireLevel(i);
            out[i] = known[i] && isKnownLevel(level) ? level : CardStateMapper.TIRE_OFFLINE;
        }
        return out;
    }

    private static boolean isKnownLevel(int level) {
        return level == CardStateMapper.TIRE_NORMAL || level == CardStateMapper.TIRE_WARN
                || level == CardStateMapper.TIRE_DANGER;
    }

    /** 百分比类字段统一钳制：负值归未知档，超过 100 截到 100。 */
    private static int clampPercent(int v, int unknown) {
        if (v < 0) {
            return unknown;
        }
        return Math.min(v, 100);
    }

    private static int clampBattery(int v) {
        if (v < 0) {
            return -1;
        }
        return Math.min(v, 100);
    }

    private static int clampMeters(int v) {
        return v < 0 ? -1 : v;
    }

    private static String buildTopSlotText(String gearValue, int battery) {
        if (gearValue != null && !gearValue.isEmpty()) {
            return gearValue;
        }
        return battery >= 0 ? battery + "%" : "";
    }

    /** 距离展示：未知（<0）显 "--"，<1000m 显整数米，>=1000m 四舍五入到 0.1km。 */
    public static String formatDistance(int meters) {
        if (meters < 0) {
            return "--";
        }
        if (meters < 1000) {
            return meters + " m";
        }
        long tenths = (meters + 50L) / 100L;
        return (tenths / 10L) + "." + (tenths % 10L) + " km";
    }

    /** 链式 Builder；字段默认值与 {@link ClusterSkinState#empty()} 一致。 */
    public static final class Builder {
        private float speedKmh;
        private String gear;
        private int batteryPercent = -1;
        private boolean navActive;
        private String navActionText = "";
        private String roadName = "";
        private int distanceMeters = -1;
        private int laneCount;
        private int recommendedLaneMask;
        private String laneHint = "";
        private String lyricText = "";
        private float lyricProgress;
        private boolean dayMode = true;
        private boolean parked;

        private final float[] tireBars = new float[TIRE_COUNT];
        private final int[] tireLevels = new int[TIRE_COUNT];
        private int fuelPercent = FUEL_UNKNOWN;
        private int powerKw = POWER_UNKNOWN;
        private String clockText = "";
        private boolean naviCasting;
        private boolean musicCasting;

        public Builder() {
            clearTires();
        }

        private Builder(ClusterSkinState s) {
            this.speedKmh = s.speedKmh;
            this.gear = s.gear;
            this.batteryPercent = s.batteryPercent;
            this.navActive = s.navActive;
            this.navActionText = s.navActionText;
            this.roadName = s.roadName;
            this.distanceMeters = s.distanceMeters;
            this.laneCount = s.laneCount;
            this.recommendedLaneMask = s.recommendedLaneMask;
            this.laneHint = s.laneHint;
            this.lyricText = s.lyricText;
            this.lyricProgress = s.lyricProgress;
            this.dayMode = s.dayMode;
            this.parked = s.parkedFlag;
            System.arraycopy(s.tireBars, 0, this.tireBars, 0, TIRE_COUNT);
            System.arraycopy(s.tireLevels, 0, this.tireLevels, 0, TIRE_COUNT);
            this.fuelPercent = s.fuelPercent;
            this.powerKw = s.powerKw;
            this.clockText = s.clockText;
            this.naviCasting = s.naviCasting;
            this.musicCasting = s.musicCasting;
        }

        private void clearTires() {
            for (int i = 0; i < TIRE_COUNT; i++) {
                tireBars[i] = TIRE_UNKNOWN;
                tireLevels[i] = CardStateMapper.TIRE_OFFLINE;
            }
        }

        private float tireBar(int index) {
            return index >= 0 && index < TIRE_COUNT ? tireBars[index] : TIRE_UNKNOWN;
        }

        private int tireLevel(int index) {
            return index >= 0 && index < TIRE_COUNT ? tireLevels[index] : CardStateMapper.TIRE_OFFLINE;
        }

        /**
         * 一次写入四轮压力（bar），顺序左前 / 右前 / 左后 / 右后。
         * 未知轮位传 {@link #TIRE_UNKNOWN} 或 {@link Float#NaN}。
         */
        public Builder tirePressuresBar(float fl, float fr, float rl, float rr) {
            tireBars[0] = fl;
            tireBars[1] = fr;
            tireBars[2] = rl;
            tireBars[3] = rr;
            return this;
        }

        /** 一次写入四轮分级，取值见 {@code CardStateMapper.TIRE_*}；顺序同上。 */
        public Builder tireLevels(int fl, int fr, int rl, int rr) {
            tireLevels[0] = fl;
            tireLevels[1] = fr;
            tireLevels[2] = rl;
            tireLevels[3] = rr;
            return this;
        }

        /** 油量百分比 0..100；负值表示未知。 */
        public Builder fuelPercent(int v) {
            this.fuelPercent = v;
            return this;
        }

        /** 功率 kW；未知用 {@link #POWER_UNKNOWN}。 */
        public Builder powerKw(int v) {
            this.powerKw = v;
            return this;
        }

        /** 左上时间文本（{@code HH:mm}）；null 当空串。 */
        public Builder clockText(String v) {
            this.clockText = v;
            return this;
        }

        /** 地图是否在投屏（中央车整套让位）。 */
        public Builder naviCasting(boolean v) {
            this.naviCasting = v;
            return this;
        }

        /** 音乐 / 歌词是否在投屏（右侧胎压区让位）。 */
        public Builder musicCasting(boolean v) {
            this.musicCasting = v;
            return this;
        }

        public Builder speedKmh(float v) {
            this.speedKmh = v;
            return this;
        }

        public Builder gear(String v) {
            this.gear = v;
            return this;
        }

        public Builder batteryPercent(int v) {
            this.batteryPercent = v;
            return this;
        }

        public Builder navActive(boolean v) {
            this.navActive = v;
            return this;
        }

        public Builder navActionText(String v) {
            this.navActionText = v;
            return this;
        }

        public Builder roadName(String v) {
            this.roadName = v;
            return this;
        }

        public Builder distanceMeters(int v) {
            this.distanceMeters = v;
            return this;
        }

        public Builder laneCount(int v) {
            this.laneCount = v;
            return this;
        }

        public Builder recommendedLaneMask(int v) {
            this.recommendedLaneMask = v;
            return this;
        }

        public Builder laneHint(String v) {
            this.laneHint = v;
            return this;
        }

        public Builder lyricText(String v) {
            this.lyricText = v;
            return this;
        }

        public Builder lyricProgress(float v) {
            this.lyricProgress = v;
            return this;
        }

        public Builder dayMode(boolean v) {
            this.dayMode = v;
            return this;
        }

        public Builder parked(boolean v) {
            this.parked = v;
            return this;
        }

        public ClusterSkinState build() {
            return new ClusterSkinState(this);
        }
    }
}
