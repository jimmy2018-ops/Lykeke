package com.lykeke.launcher.cluster.skin;

import java.util.Locale;

/**
 * 三带式仪表皮肤的不可变数据快照与纯派生逻辑（零 Android 依赖，Builder 构造）。
 *
 * <p>规范化集中在私有构造函数一处完成： Builder 与 {@link #toBuilder()} 产出的实例
 * 满足同一组不变量（speed ≥ 0、battery ∈ {-1,0..100}、lyricProgress ∈ [0,1] 且 NaN→0、
 * 所有单行文本字段非 null）。挡位与电量在顶部开口二选一，挡位优先。
 */
public final class ClusterSkinState {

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

        public Builder() {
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
