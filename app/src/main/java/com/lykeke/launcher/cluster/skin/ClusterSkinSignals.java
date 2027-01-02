package com.lykeke.launcher.cluster.skin;

import com.lykeke.launcher.desktop.CardStateMapper;

/**
 * 皮肤的数据合并台账（纯逻辑，零 Android 依赖，可 JVM 单测）。
 *
 * <p><b>要解决什么</b>：皮肤的画面来自五路互不相干的信号——车速 / 挡位 / 电量、
 * 导航引导、车道、歌词、日夜档。它们各自在各自的回调里到达，谁都不该替谁决定别人的字段：
 * 车速回调不该把刚到的导航路名清掉，日夜广播也不该顺手把歌词抹了。
 * 若让每一路自己去 {@code ClusterSkinState.builder()} 从零拼一份，
 * 后果一定是「谁后到谁的字段在，其余全空」，界面上表现为卡片反复闪没。
 *
 * <p><b>所以本类只做一件事：按路记账，合成一份 {@link ClusterSkinState}</b>。
 * 每次某一路更新，调用它的 {@code setXxx}，再 {@link #build()} 取整帧。
 * 台账本身不持有任何 Android 对象、不起线程、不读时钟，可逐格单测。
 *
 * <p><b>降级真值</b>（本轮验收口径，逐条有据）：
 * <ul>
 *   <li><b>车速 = 0</b>：本工程<b>没有</b>车速信号源（{@code EcarxMileageSignalSource} 类头
 *       明写「车速不取」、{@code GearDrivingState} 与 {@code DrivingState} 也写明
 *       「本工程没有车速信号源」）。因此 {@link #setSpeedKmh} 生产路径从不被调用，
 *       台账里的值恒为出厂 {@code 0f}，中环弧停在 0（刻度与底弧照画）——
 *       这是「如实没有」，不是「读到了 0」。</li>
 *   <li><b>挡位 = 未知（null）</b>：可读的公开口是 {@code data/ParkingState#lastGear()}，
 *       它由 {@code camera360/CarSignalReceiver} 在原车档位广播到达时写入；
 *       没收到广播就是 {@code null}（{@code GEAR_UNKNOWN}），顶部开口因此留空、不猜。</li>
 *   <li><b>电量百分比 = -1</b>：{@code energy/EnergySnapshot} 类头明写
 *       「820A 厂商车控 SDK 没有『当前电量百分比』方法」，快照里只有电池提醒<b>状态码</b>
 *       与驱动模式码，两者都不是百分比。所以生产路径不给 {@code batteryPercent}，
 *       台账保持 -1，顶部开口在有挡位时优先显挡位、否则留空。</li>
 *   <li><b>导航 / 车道 / 日夜 / 歌词</b>：四路都有现成公开口，见 {@code ClusterSkinDataBinder}。</li>
 * </ul>
 *
 * <p>「-1 / null / 0」三个降级值都是 {@link ClusterSkinState} 自己定义的未知档，
 * 本类不再发明第二套未知语义（那会让界面层要判两遍）。
 */
public final class ClusterSkinSignals {

    /** 电量百分比未知（与 {@link ClusterSkinState.Builder#batteryPercent} 的 -1 同一档）。 */
    public static final int BATTERY_UNKNOWN = -1;

    /**
     * 车道推荐掩码的一位「推荐」标记：与 {@code IAmapBridge.GuideListener#onDriveWayUpdate}
     * 的 {@code laneStatus} 约定一致（1 表示推荐）。
     */
    public static final int LANE_RECOMMENDED = 1;

    private float speedKmh;
    private String gear;
    private int batteryPercent = BATTERY_UNKNOWN;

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

    private float[] tireBars = unknownBars();
    private int[] tireLevels = offlineLevels();
    private int fuelPercent = ClusterSkinState.FUEL_UNKNOWN;
    private int powerKw = ClusterSkinState.POWER_UNKNOWN;
    private String clockText = "";
    private boolean naviCasting;
    private boolean musicCasting;

    // ---------------- 车况 ----------------

    /**
     * 写入车速。
     *
     * <p>生产路径<b>不调用</b>本方法（本工程没有车速源，见类头的降级真值）。
     * 留在这里是为了：单测能验「车速进门真的会把弧推起来」，以及将来真出现车速源时
     * 只加一处接线、不动本类与视图。
     *
     * @param speedKmh 车速，负值 / NaN 由 {@link ClusterSkinState} 构造期归 0
     */
    public void setSpeedKmh(float speedKmh) {
        this.speedKmh = speedKmh;
    }

    /** 写入挡位；null / 空白表示未知（顶部开口留空，不猜）。 */
    public void setGear(String gear) {
        this.gear = gear;
    }

    /**
     * 写入电量百分比。
     *
     * @param percent 0~100；负值取 {@link #BATTERY_UNKNOWN}（本工程常态，见类头）
     */
    public void setBatteryPercent(int percent) {
        this.batteryPercent = percent < 0 ? BATTERY_UNKNOWN : percent;
    }

    // ---------------- 导航与车道 ----------------

    /**
     * 写入导航引导。
     *
     * <p>{@code active=false} 表示导航结束：导航卡与左车道卡整块不挂（不留空玻璃框），
     * 路名 / 距离 / 车道同时清空，避免下一次导航开始时先闪一帧旧数据。
     *
     * @param active     是否在导航中
     * @param curRoad    当前路名
     * @param distanceMeters 到下一引导点的剩余距离（米）；{@code <0} 表示未知
     */
    public void setGuide(boolean active, String curRoad, int distanceMeters) {
        this.navActive = active;
        if (!active) {
            this.roadName = "";
            this.navActionText = "";
            this.distanceMeters = -1;
            this.laneCount = 0;
            this.recommendedLaneMask = 0;
            this.laneHint = "";
            return;
        }
        this.roadName = curRoad == null ? "" : curRoad;
        this.distanceMeters = distanceMeters;
    }

    /**
     * 写入车道。
     *
     * @param laneCount 车道总数；{@code <=0} 表示本帧没有车道数据（界面画兜底大箭头）
     * @param laneStatus 各车道推荐状态数组，元素 {@link #LANE_RECOMMENDED} 表示推荐；
     *                   null 或比 laneCount 短时按「不推荐」补齐
     */
    public void setLanes(int laneCount, int[] laneStatus) {
        int count = Math.max(0, laneCount);
        this.laneCount = count;
        this.recommendedLaneMask = maskOf(count, laneStatus);
    }

    /** 车道提示行（如「靠左」「直行」）；空串表示为空，界面回退到导航动作文案。 */
    public void setLaneHint(String laneHint) {
        this.laneHint = laneHint == null ? "" : laneHint;
    }

    /**
     * 导航动作文案（如「左转」），车道卡与导航卡的第二顺位回退文案。
     *
     * <p>本工程现成的公开桥只给 {@code iconType}（转向图标码）与路名，
     * <b>没有</b>「把图标码翻成中文动作」的公开映射表；因此生产路径写空串，
     * 界面就退回路名，不自己编一套图标码到文案的翻译。
     */
    public void setNavActionText(String navActionText) {
        this.navActionText = navActionText == null ? "" : navActionText;
    }

    // ---------------- 歌词 ----------------

    /**
     * 写入歌词行与进度。
     *
     * @param text     当前行；null / 空串表示没有歌词（歌词卡整块隐藏）
     * @param progress 本行擦除进度 0~1
     */
    public void setLyric(String text, float progress) {
        this.lyricText = text == null ? "" : text;
        this.lyricProgress = progress;
    }

    /** 当前歌词行（合成投屏让位判据时用）；没有歌词为空串。 */
    public String peekLyricText() {
        return lyricText;
    }

    // ---------------- 日夜 ----------------

    /** 日夜档：true 日间 / false 夜间。 */
    public void setDayMode(boolean dayMode) {
        this.dayMode = dayMode;
    }

    // ---------------- 胎压 / 油量 / 功率 / 时间 ----------------

    /**
     * 写入四轮压力与分级。
     *
     * <p>顺序固定为左前 / 右前 / 左后 / 右后，与 {@code tire/ITireModel} 的读数顺序一致，
     * 不在这里做任何重排——重排一次就会出现「左右互换」这种最难看出的错误。
     * 坏读数（NaN / 负数 / 超界）由 {@link ClusterSkinState} 构造期统一归未知档。
     */
    public void setTires(float[] pressures, int[] levels) {
        float[] bars = unknownBars();
        int[] grades = offlineLevels();
        if (pressures != null) {
            for (int i = 0; i < bars.length && i < pressures.length; i++) {
                bars[i] = pressures[i];
            }
        }
        if (levels != null) {
            for (int i = 0; i < grades.length && i < levels.length; i++) {
                grades[i] = levels[i];
            }
        }
        this.tireBars = bars;
        this.tireLevels = grades;
    }

    /** 写入油量百分比；负值取未知档。 */
    public void setFuelPercent(int percent) {
        this.fuelPercent = percent < 0 ? ClusterSkinState.FUEL_UNKNOWN : Math.min(percent, 100);
    }

    /** 写入功率 kW；未知传 {@link ClusterSkinState#POWER_UNKNOWN}。 */
    public void setPowerKw(int kw) {
        this.powerKw = kw;
    }

    /** 写入左上时间（{@code HH:mm}）；null 当空串。 */
    public void setClockText(String text) {
        this.clockText = text == null ? "" : text;
    }

    /** 地图投屏状态（决定中央车整套是否让位）。 */
    public void setNaviCasting(boolean casting) {
        this.naviCasting = casting;
    }

    /** 音乐 / 歌词投屏状态（决定右侧胎压区是否让位）。 */
    public void setMusicCasting(boolean casting) {
        this.musicCasting = casting;
    }

    // ---------------- 合成与清理 ----------------

    /**
     * 合成整帧快照。
     *
     * <p>每次都新建一个 {@link ClusterSkinState}：它是不可变值对象，
     * 让视图拿到的那一帧与台账后续变动脱钩，不会有「画着画着状态被别人改了」。
     *
     * @return 当前全部信号合成的快照，永不为 null
     */
    public ClusterSkinState build() {
        return ClusterSkinState.builder()
                .speedKmh(speedKmh)
                .gear(gear)
                .batteryPercent(batteryPercent)
                .navActive(navActive)
                .navActionText(navActionText)
                .roadName(roadName)
                .distanceMeters(distanceMeters)
                .laneCount(laneCount)
                .recommendedLaneMask(recommendedLaneMask)
                .laneHint(laneHint)
                .lyricText(lyricText)
                .lyricProgress(lyricProgress)
                .dayMode(dayMode)
                .tirePressuresBar(tireBars[0], tireBars[1], tireBars[2], tireBars[3])
                .tireLevels(tireLevels[0], tireLevels[1], tireLevels[2], tireLevels[3])
                .fuelPercent(fuelPercent)
                .powerKw(powerKw)
                .clockText(clockText)
                .naviCasting(naviCasting)
                .musicCasting(musicCasting)
                .build();
    }

    /**
     * 清回出厂档：除日夜档外全部归零（日夜档由宿主从既有 DayNight 源重取，不在这里猜）。
     *
     * <p>show→hide 时调：下一次 show 必须从空台账开始，
     * 否则上一次的行车数据会以「一帧陈旧画面」的形式先闪出来。
     */
    public void reset() {
        speedKmh = 0f;
        gear = null;
        batteryPercent = BATTERY_UNKNOWN;
        navActive = false;
        navActionText = "";
        roadName = "";
        distanceMeters = -1;
        laneCount = 0;
        recommendedLaneMask = 0;
        laneHint = "";
        lyricText = "";
        lyricProgress = 0f;
        tireBars = unknownBars();
        tireLevels = offlineLevels();
        fuelPercent = ClusterSkinState.FUEL_UNKNOWN;
        powerKw = ClusterSkinState.POWER_UNKNOWN;
        clockText = "";
        naviCasting = false;
        musicCasting = false;
    }

    private static float[] unknownBars() {
        float[] bars = new float[ClusterSkinState.TIRE_COUNT];
        for (int i = 0; i < bars.length; i++) {
            bars[i] = ClusterSkinState.TIRE_UNKNOWN;
        }
        return bars;
    }

    private static int[] offlineLevels() {
        int[] levels = new int[ClusterSkinState.TIRE_COUNT];
        for (int i = 0; i < levels.length; i++) {
            levels[i] = CardStateMapper.TIRE_OFFLINE;
        }
        return levels;
    }

    /**
     * 车道推荐数组 → 推荐掩码。
     *
     * <p>纯函数、零分配（不 new 集合），{@code onLaneUpdate} 每帧都会走到。
     *
     * @param count      车道总数
     * @param laneStatus 推荐状态数组；可为 null
     * @return 位掩码，bit i 对应从左数第 i 条车道
     */
    static int maskOf(int count, int[] laneStatus) {
        if (laneStatus == null || count <= 0) {
            return 0;
        }
        int mask = 0;
        int n = Math.min(Math.min(count, laneStatus.length), 31);
        for (int i = 0; i < n; i++) {
            if (laneStatus[i] == LANE_RECOMMENDED) {
                mask |= 1 << i;
            }
        }
        return mask;
    }
}
