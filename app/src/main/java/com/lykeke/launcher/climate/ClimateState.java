package com.lykeke.launcher.climate;

/**
 * 空调面板的不可变状态快照。
 *
 * <p>UI 层只读这一份快照，不直接改字段；所有变更都走
 * {@link IClimateModel} 的 setter，由模型生成新的快照再回调。
 * 因此本类字段全部为 public final，且不提供任何修改入口。
 *
 * <p>温度单位统一为摄氏度，范围 16.0 ~ 30.0，步进 0.5。
 * 风扇档位 0 ~ 7（0 为关闭风量）；座椅档位 0 ~ 3（0 为关闭）。
 *
 * 吹风模式（{@link #blowMode}）。三者与既有 14 个字段<b>同一套构造约定</b>——
 * 全量构造一次性收齐、构造期内统一钳制、{@code final} 不可变、随快照整体落盘，
 * 没有第二份状态。三个字段的取值域与互斥规则见 {@link #of(ClimateState, boolean, boolean, int)}。
 */
public final class ClimateState {

    /** 座椅区域：主驾。 */
    public static final int ZONE_DRIVER = 0;
    /** 座椅区域：副驾。 */
    public static final int ZONE_PASSENGER = 1;

    // ---- 吹风模式取值（与 IHvacController.BLOWING_* 同口径） ----
    // 取值表刻意只在这里定义一次：IHvacController 的那组常量直接引用本类，
    // 不给「同一个档位两个数字」留口子。

    /** 吹面。 */
    public static final int BLOW_FACE = 0;
    /** 吹面 + 吹脚。 */
    public static final int BLOW_FACE_FEET = 1;
    /** 吹脚。 */
    public static final int BLOW_FEET = 2;
    /** 吹脚 + 除霜。 */
    public static final int BLOW_FEET_DEFROST = 3;
    /** 除霜。 */
    public static final int BLOW_DEFROST = 4;
    /** 吹风模式下限。 */
    public static final int BLOW_MIN = BLOW_FACE;
    /** 吹风模式上限。 */
    public static final int BLOW_MAX = BLOW_DEFROST;

    /** 温度下限（摄氏度）。 */
    public static final float TEMP_MIN = 16.0f;
    /** 温度上限（摄氏度）。 */
    public static final float TEMP_MAX = 30.0f;
    /** 温度步进（摄氏度）。 */
    public static final float TEMP_STEP = 0.5f;

    /** 风扇档位下限。 */
    public static final int FAN_MIN = 0;
    /** 风扇档位上限。 */
    public static final int FAN_MAX = 7;

    /** 座椅档位下限。 */
    public static final int SEAT_LEVEL_MIN = 0;
    /** 座椅档位上限。 */
    public static final int SEAT_LEVEL_MAX = 3;

    /** 空调总开关。 */
    public final boolean power;
    /** 主驾温度（摄氏度）。 */
    public final float driverTemp;
    /** 副驾温度（摄氏度）。 */
    public final float passengerTemp;
    /** 风扇档位 0 ~ 7。 */
    public final int fanLevel;
    /** 压缩机（AC）开关。 */
    public final boolean ac;
    /** 自动模式开关。 */
    public final boolean auto;
    /** 双区同步开关：开启时副驾温度跟随主驾。 */
    public final boolean sync;
    /** 循环模式：true 内循环，false 外循环。 */
    public final boolean circulation;
    /** 前除霜开关。 */
    public final boolean defrostFront;
    /** 后除霜开关。 */
    public final boolean defrostRear;
    /** 主驾座椅加热档位 0 ~ 3。 */
    public final int seatHeatDriver;
    /** 副驾座椅加热档位 0 ~ 3。 */
    public final int seatHeatPassenger;
    /** 主驾座椅通风档位 0 ~ 3。 */
    public final int seatVentDriver;
    /** 副驾座椅通风档位 0 ~ 3。 */
    public final int seatVentPassenger;
    /** 节能（ECO）开关。 */
    public final boolean eco;
    /** 最大制冷开关。 */
    public final boolean maxAc;
    /** 吹风模式，取值 {@link #BLOW_MIN} ~ {@link #BLOW_MAX}。 */
    public final int blowMode;

    /**
     * 全量构造快照。
     *
     * <p>构造时统一做一次钳制，保证任何来源造出来的快照都落在合法区间内。
     */
    public ClimateState(boolean power, float driverTemp, float passengerTemp, int fanLevel,
                        boolean ac, boolean auto, boolean sync, boolean circulation,
                        boolean defrostFront, boolean defrostRear,
                        int seatHeatDriver, int seatHeatPassenger,
                        int seatVentDriver, int seatVentPassenger) {
        this(power, driverTemp, passengerTemp, fanLevel, ac, auto, sync, circulation,
                defrostFront, defrostRear, seatHeatDriver, seatHeatPassenger,
                seatVentDriver, seatVentPassenger, false, false, BLOW_FACE);
    }

    /**
     *
     * <p>14 个既有字段那个重载委托到本构造器并把三个新字段置为出厂值，
     * 因此<b>新字段的默认值与既有字段的构造约定完全一致</b>：
     *
     * <p>互斥归一在构造末尾执行一次（{@link #normalize}），任何来源（落盘回读、
     * 车辆信号源、界面写入口）造出来的快照都不会带着互斥组合流出去。
     */
    public ClimateState(boolean power, float driverTemp, float passengerTemp, int fanLevel,
                        boolean ac, boolean auto, boolean sync, boolean circulation,
                        boolean defrostFront, boolean defrostRear,
                        int seatHeatDriver, int seatHeatPassenger,
                        int seatVentDriver, int seatVentPassenger,
                        boolean eco, boolean maxAc, int blowMode) {
        this.power = power;
        this.driverTemp = clampTemp(driverTemp);
        this.passengerTemp = clampTemp(passengerTemp);
        this.fanLevel = clampFan(fanLevel);
        this.ac = ac;
        this.auto = auto;
        this.sync = sync;
        this.circulation = circulation;
        this.defrostFront = defrostFront;
        this.defrostRear = defrostRear;
        this.seatHeatDriver = clampSeatLevel(seatHeatDriver);
        this.seatHeatPassenger = clampSeatLevel(seatHeatPassenger);
        this.seatVentDriver = clampSeatLevel(seatVentDriver);
        this.seatVentPassenger = clampSeatLevel(seatVentPassenger);
        // 互斥规则先算，再落字段：构造器一次成型，不存在「先造出非法态再修」的中间对象
        this.eco = eco && !maxAc;
        this.maxAc = maxAc;
        this.blowMode = maxAc ? BLOW_FACE : clampBlow(blowMode);
    }

    /** 演示态默认值：开机、双区 22.0、风扇 3 档、内循环、节能与最大制冷关、吹面。 */
    public static ClimateState demo() {
        return new ClimateState(true, 22.0f, 22.0f, 3, false, false, false, true,
                false, false, 0, 0, 0, 0, false, false, BLOW_FACE);
    }

    /**
     * 把任意时间组合钳成互斥规则允许的唯一形态。
     *
     * <p><b>互斥规则（本轮自定，写在这里也写在注释里）</b>：
     * <ol>
     *   <li>{@link #eco} 与 {@link #maxAc} <b>互斥</b>：两者同时为真时以
     *       {@link #maxAc} 为准，{@code eco} 被压成 false。理由：最大制冷是「全功率」，
     *       节能是「降功率」，同时亮着只会让用户以为哪一个没生效；而制冷需求是用户
     *       按下那一刻的即时诉求，比省电更急。</li>
     *   <li>{@link #maxAc} 开启期间 {@link #blowMode} 强制为 {@link #BLOW_FACE}：
     *       最大制冷预设就是「迎面大风」，允许它同时报「吹脚 / 除霜」会让面板上
     *       两个控件互相矛盾。<b>关闭最大制冷时吹风模式回到吹面</b>，不恢复打开前的
     *       旧档——恢复旧档需要额外存一份「进入最大制冷前的档位」，那份状态没有第二个
     *       消费者，不值当。</li>
     * </ol>
     *
     * <p>本方法只算钳制结果，不写字段；{@link #of} 用它做一次性重建。
     */
    public static ClimateState of(ClimateState base, boolean eco, boolean maxAc, int blowMode) {
        if (base == null) {
            return demo();
        }
        return new ClimateState(base.power, base.driverTemp, base.passengerTemp, base.fanLevel,
                base.ac, base.auto, base.sync, base.circulation,
                base.defrostFront, base.defrostRear,
                base.seatHeatDriver, base.seatHeatPassenger,
                base.seatVentDriver, base.seatVentPassenger,
                eco, maxAc, blowMode);
    }

    /** 把任意温度钳制到 16.0 ~ 30.0。 */
    public static float clampTemp(float c) {
        if (c < TEMP_MIN) {
            return TEMP_MIN;
        }
        if (c > TEMP_MAX) {
            return TEMP_MAX;
        }
        return c;
    }

    /** 把任意风扇档位钳制到 0 ~ 7。 */
    public static int clampFan(int level) {
        if (level < FAN_MIN) {
            return FAN_MIN;
        }
        if (level > FAN_MAX) {
            return FAN_MAX;
        }
        return level;
    }

    /** 把任意座椅档位钳制到 0 ~ 3。 */
    public static int clampSeatLevel(int level) {
        if (level < SEAT_LEVEL_MIN) {
            return SEAT_LEVEL_MIN;
        }
        if (level > SEAT_LEVEL_MAX) {
            return SEAT_LEVEL_MAX;
        }
        return level;
    }

    /** 把任意吹风模式钳制到 {@link #BLOW_MIN} ~ {@link #BLOW_MAX}。 */
    public static int clampBlow(int mode) {
        if (mode < BLOW_MIN) {
            return BLOW_MIN;
        }
        if (mode > BLOW_MAX) {
            return BLOW_MAX;
        }
        return mode;
    }

    /**
     * 把温度吸附到最近的 0.5 刻度，例如 22.3 → 22.5。
     *
     * <p>两步都做舍入：先按步进取整，再把结果压回一位小数，
     * 避免二进制浮点在 multiply 之后留下 22.499999 这类尾数。
     */
    public static float snapToStep(float c) {
        float clamped = clampTemp(c);
        float stepped = Math.round(clamped / TEMP_STEP) * TEMP_STEP;
        return Math.round(stepped * 10f) / 10f;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ClimateState)) {
            return false;
        }
        ClimateState s = (ClimateState) o;
        return power == s.power
                && driverTemp == s.driverTemp
                && passengerTemp == s.passengerTemp
                && fanLevel == s.fanLevel
                && ac == s.ac
                && auto == s.auto
                && sync == s.sync
                && circulation == s.circulation
                && defrostFront == s.defrostFront
                && defrostRear == s.defrostRear
                && seatHeatDriver == s.seatHeatDriver
                && seatHeatPassenger == s.seatHeatPassenger
                && seatVentDriver == s.seatVentDriver
                && seatVentPassenger == s.seatVentPassenger
                && eco == s.eco
                && maxAc == s.maxAc
                && blowMode == s.blowMode;
    }

    @Override
    public int hashCode() {
        int h = power ? 1 : 0;
        h = h * 31 + Float.floatToIntBits(driverTemp);
        h = h * 31 + Float.floatToIntBits(passengerTemp);
        h = h * 31 + fanLevel;
        h = h * 31 + (ac ? 1 : 0);
        h = h * 31 + (auto ? 1 : 0);
        h = h * 31 + (sync ? 1 : 0);
        h = h * 31 + (circulation ? 1 : 0);
        h = h * 31 + (defrostFront ? 1 : 0);
        h = h * 31 + (defrostRear ? 1 : 0);
        h = h * 31 + seatHeatDriver;
        h = h * 31 + seatHeatPassenger;
        h = h * 31 + seatVentDriver;
        h = h * 31 + seatVentPassenger;
        h = h * 31 + (eco ? 1 : 0);
        h = h * 31 + (maxAc ? 1 : 0);
        h = h * 31 + blowMode;
        return h;
    }

    @Override
    public String toString() {
        return "ClimateState{power=" + power
                + ", driverTemp=" + driverTemp
                + ", passengerTemp=" + passengerTemp
                + ", fanLevel=" + fanLevel
                + ", ac=" + ac
                + ", auto=" + auto
                + ", sync=" + sync
                + ", circulation=" + circulation
                + ", defrostFront=" + defrostFront
                + ", defrostRear=" + defrostRear
                + ", seatHeatDriver=" + seatHeatDriver
                + ", seatHeatPassenger=" + seatHeatPassenger
                + ", seatVentDriver=" + seatVentDriver
                + ", seatVentPassenger=" + seatVentPassenger
                + ", eco=" + eco
                + ", maxAc=" + maxAc
                + ", blowMode=" + blowMode
                + '}';
    }
}
