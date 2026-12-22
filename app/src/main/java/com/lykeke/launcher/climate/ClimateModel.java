package com.lykeke.launcher.climate;

import android.content.Context;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 空调面板界面状态机（domain 层）。
 *
 * <p>只维护界面状态与本地记忆：每次变更立即通过 {@link StorageRepository}
 * 的 commit() 同步落盘，防止老车机熄火瞬间断电丢失配置。
 *
 * <p>无真实数据源时为演示态（界面可点、有本地记忆），接口不变。
 * 探测到公开只读通道后，由 data 层调用 {@link #setSignalSource(ClimateSignalSource)}
 * 注入真实值；未注入时内部持有 Noop 源，行为与演示态完全一致。
 *
 * <p>分层红线：本类属于 domain 层，不碰 SharedPreferences。唯一的 Context 入口
 * {@link #getInstance(Context)} 只用于自取 {@link StorageRepository}，
 * 与 DriveModeController / TaskScheduler 的同名工厂保持一致，UI 层不再自己 new 存储源。
 */
public class ClimateModel implements IClimateModel {

    /** 落盘 key：整包序列化后的空调状态。 */
    public static final String KEY_CLIMATE_SNAPSHOT = "climate_snapshot";

    private static final String FIELD_SEP = ";";
    private static final String KV_SEP = "=";
    private static final String KV_POWER = "p";
    private static final String KV_DRIVER_TEMP = "dt";
    private static final String KV_PASSENGER_TEMP = "pt";
    private static final String KV_FAN = "f";
    private static final String KV_AC = "ac";
    private static final String KV_AUTO = "au";
    private static final String KV_SYNC = "sy";
    private static final String KV_CIRCULATION = "ci";
    private static final String KV_DEFROST_FRONT = "df";
    private static final String KV_DEFROST_REAR = "dr";
    private static final String KV_SEAT_HEAT_DRIVER = "hd";
    private static final String KV_SEAT_HEAT_PASSENGER = "hp";
    private static final String KV_SEAT_VENT_DRIVER = "vd";
    private static final String KV_SEAT_VENT_PASSENGER = "vp";
    private static final String KV_ECO = "ec";
    private static final String KV_MAX_AC = "ma";
    private static final String KV_BLOW = "bm";

    /**
     *
     * <p>用「下限」而不是「精确条数」：老版本写下的 14 字段串必须还能读，
     * 否则一次升级就把用户的空调记忆清零（熄火断电后回到演示值）。
     * 新增的三个字段缺失时各自走默认值，见 {@link #deserialize}。
     */
    private static final int LEGACY_FIELD_COUNT = 14;

    private static volatile ClimateModel instance;

    private final StorageRepository storage;
    private final List<ClimateListener> listeners = new CopyOnWriteArrayList<ClimateListener>();

    /** 数据源注入点；默认 Noop，即演示态。 */
    private volatile ClimateSignalSource signalSource = NO_SIGNAL_SOURCE;
    /** 当前快照，字段不可变；volatile 保证跨线程读可见性。 */
    private volatile ClimateState state;

    public ClimateModel(StorageRepository storage) {
        this.storage = storage;
        this.state = load();
    }

    /** 无存储时的演示态构造。 */
    public ClimateModel() {
        this(null);
    }

    /**
     * 进程内单例：从 Context 自取存储源，保证空调配置在多个入口间是同一份状态。
     *
     * @param context 为空时退化为纯演示态（不落盘）
     */
    public static ClimateModel getInstance(Context context) {
        if (instance == null) {
            synchronized (ClimateModel.class) {
                if (instance == null) {
                    instance = new ClimateModel(context != null
                            ? StorageRepository.getInstance(context) : null);
                }
            }
        }
        return instance;
    }

    /**
     * 当前是否演示态。
     *
     * {@code EcarxClimateSignalSource} 在非 820A 车机上虽然被注入（对象非空）、
     * 却处处 {@code readState() → null}，界面照旧显示 {@link ClimateState#demo()} 的
     * 假温度，而本方法回答 false → {@link HvacController#getTier()} 升到
     * {@code TIER_LIVE} → 演示角标不显示。<b>用户看到假温度而界面不说它是假的。</b>
     *
     * <p>现在的判定是「这个源能不能真给值」两条都要满足：
     * <ol>
     *   <li>对象存在且不是 {@link #NO_SIGNAL_SOURCE} 哨兵；</li>
     *   <li>它自报 {@link ClimateSignalSource#isReady()} —— 厂商通道拿不到实例就是没就绪。</li>
     * </ol>
     * 判定只在本方法一处，界面（{@code ClimatePanelView}）不重复判空。
     */
    @Override
    public boolean isDemoMode() {
        ClimateSignalSource source = signalSource;
        return source == null || source == NO_SIGNAL_SOURCE || !source.isReady();
    }

    @Override
    public ClimateState getState() {
        return state;
    }

    @Override
    public void setPower(boolean on) {
        if (on == state.power) {
            return;
        }
        commit(copy(state, on, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setDriverTemp(float c) {
        commit(copy(state, state.power, ClimateState.snapToStep(c), state.passengerTemp,
                state.fanLevel, state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setPassengerTemp(float c) {
        commit(copy(state, state.power, state.driverTemp, ClimateState.snapToStep(c),
                state.fanLevel, state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setFanLevel(int level) {
        int clamped = ClimateState.clampFan(level);
        if (clamped == state.fanLevel) {
            return;
        }
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, clamped,
                state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setAc(boolean on) {
        if (on == state.ac) {
            return;
        }
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                on, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setAuto(boolean on) {
        if (on == state.auto) {
            return;
        }
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, on, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setSync(boolean on) {
        if (on == state.sync) {
            return;
        }
        // 同步开启时副驾立刻跟随主驾，这一步由 rebuild 统一补齐
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, on, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setCirculation(boolean inner) {
        if (inner == state.circulation) {
            return;
        }
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, state.sync, inner,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setDefrostFront(boolean on) {
        if (on == state.defrostFront) {
            return;
        }
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, state.sync, state.circulation,
                on, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setDefrostRear(boolean on) {
        if (on == state.defrostRear) {
            return;
        }
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, on,
                state.seatHeatDriver, state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setSeatHeat(int zone, int level) {
        int clamped = ClimateState.clampSeatLevel(level);
        if (clamped == seatHeatAt(zone)) {
            return;
        }
        boolean passenger = zone == ClimateState.ZONE_PASSENGER;
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                passenger ? state.seatHeatDriver : clamped,
                passenger ? clamped : state.seatHeatPassenger,
                state.seatVentDriver, state.seatVentPassenger));
    }

    @Override
    public void setSeatVent(int zone, int level) {
        int clamped = ClimateState.clampSeatLevel(level);
        if (clamped == seatVentAt(zone)) {
            return;
        }
        boolean passenger = zone == ClimateState.ZONE_PASSENGER;
        commit(copy(state, state.power, state.driverTemp, state.passengerTemp, state.fanLevel,
                state.ac, state.auto, state.sync, state.circulation,
                state.defrostFront, state.defrostRear,
                state.seatHeatDriver, state.seatHeatPassenger,
                passenger ? state.seatVentDriver : clamped,
                passenger ? clamped : state.seatVentPassenger));
    }

    @Override
    public void setEco(boolean on) {
        if (on == state.eco) {
            return;
        }
        // 互斥归一只在 ClimateState 构造器里做一次；这里只管「用户点了什么」
        commit(ClimateState.of(state, on, on ? false : state.maxAc, state.blowMode));
    }

    @Override
    public void setMaxAc(boolean on) {
        if (on == state.maxAc) {
            return;
        }
        commit(ClimateState.of(state, on ? false : state.eco, on, state.blowMode));
    }

    @Override
    public void setBlowMode(int mode) {
        int clamped = ClimateState.clampBlow(mode);
        if (clamped == state.blowMode) {
            return;
        }
        commit(ClimateState.of(state, state.eco, state.maxAc, clamped));
    }

    @Override
    public void addListener(ClimateListener l) {
        if (l == null) {
            return;
        }
        listeners.add(l);
        // 新注册者立刻拿到当前快照
        l.onClimateChanged(state);
    }

    /**
     * 移除监听。
     *
     * <p>契约只要求 addListener，但页面销毁时必须能摘掉自己，
     * 否则横屏页面反复重建会漏回调。
     */
    public void removeListener(ClimateListener l) {
        if (l != null) {
            listeners.remove(l);
        }
    }

    /**
     * 注入车辆信号源（data 层 VehicleSignalSource 用）。
     *
     * <p>注入后立即拉一次真实值覆盖演示值；传 null 视为回到 Noop 演示态。
     * {@link IClimateModel} 接口不因此变化。
     */
    public void setSignalSource(ClimateSignalSource source) {
        signalSource = source != null ? source : NO_SIGNAL_SOURCE;
        ClimateState real = signalSource.readState();
        if (real != null) {
            commit(real);
        }
    }

    /** 当前数据源，供上层判断是否实据态。 */
    public ClimateSignalSource getSignalSource() {
        return signalSource;
    }

    /** 主驾座椅加热当前档位；非法 zone 视为主驾。 */
    private int seatHeatAt(int zone) {
        return zone == ClimateState.ZONE_PASSENGER ? state.seatHeatPassenger : state.seatHeatDriver;
    }

    /** 主驾座椅通风当前档位；非法 zone 视为主驾。 */
    private int seatVentAt(int zone) {
        return zone == ClimateState.ZONE_PASSENGER ? state.seatVentPassenger : state.seatVentDriver;
    }

    // ---------- 内部：落盘与回调 ----------

    /** 落盘 + 更新内存快照 + 广播；storage 为空（纯演示）时只更新内存。 */
    private void commit(ClimateState next) {
        ClimateState effective = rebuild(next);
        state = effective;
        if (storage != null) {
            storage.putString(KEY_CLIMATE_SNAPSHOT, serialize(effective));
        }
        for (ClimateListener l : listeners) {
            l.onClimateChanged(effective);
        }
    }

    /** 同步开关开启时，副驾温度永远跟随主驾。 */
    private static ClimateState rebuild(ClimateState s) {
        if (s.sync && s.driverTemp != s.passengerTemp) {
            return copy(s, s.power, s.driverTemp, s.driverTemp, s.fanLevel,
                    s.ac, s.auto, s.sync, s.circulation,
                    s.defrostFront, s.defrostRear,
                    s.seatHeatDriver, s.seatHeatPassenger,
                    s.seatVentDriver, s.seatVentPassenger);
        }
        return s;
    }

    /**
     * 以一份既有快照为底，只改 14 个旧字段，三个新字段（节能 / 最大制冷 / 吹风模式）原样带过。
     *
     * <p><b>为什么必须有这一步</b>：旧 setter 都是「整份快照重建」，调用 14 参构造器。
     * {@code new ClimateState(14 个参数)}，那么<b>调一次风量就会把节能、最大制冷、
     * 吹风模式一起打回出厂值</b>——用户设好的档位悄无声息地没了，而且是那种
     * 「下次再点一下才看得出来」的丢状态。收在这一个方法里，11 处调用点都只改一次。
     */
    private static ClimateState copy(ClimateState s, boolean power, float driverTemp,
                                     float passengerTemp, int fanLevel,
                                     boolean ac, boolean auto, boolean sync, boolean circulation,
                                     boolean defrostFront, boolean defrostRear,
                                     int seatHeatDriver, int seatHeatPassenger,
                                     int seatVentDriver, int seatVentPassenger) {
        return new ClimateState(power, driverTemp, passengerTemp, fanLevel, ac, auto, sync,
                circulation, defrostFront, defrostRear,
                seatHeatDriver, seatHeatPassenger, seatVentDriver, seatVentPassenger,
                s.eco, s.maxAc, s.blowMode);
    }

    // ---------- 内部：序列化 ----------

    private ClimateState load() {
        if (storage == null) {
            return ClimateState.demo();
        }
        String raw = storage.getString(KEY_CLIMATE_SNAPSHOT, null);
        ClimateState parsed = raw == null || raw.isEmpty() ? null : deserialize(raw);
        return parsed != null ? parsed : ClimateState.demo();
    }

    /** 序列化成紧凑 key=value 串，避免引入额外依赖。 */
    private static String serialize(ClimateState s) {
        StringBuilder sb = new StringBuilder(96);
        appendFlag(sb, KV_POWER, s.power);
        appendTemp(sb, KV_DRIVER_TEMP, s.driverTemp);
        appendTemp(sb, KV_PASSENGER_TEMP, s.passengerTemp);
        appendNum(sb, KV_FAN, s.fanLevel);
        appendFlag(sb, KV_AC, s.ac);
        appendFlag(sb, KV_AUTO, s.auto);
        appendFlag(sb, KV_SYNC, s.sync);
        appendFlag(sb, KV_CIRCULATION, s.circulation);
        appendFlag(sb, KV_DEFROST_FRONT, s.defrostFront);
        appendFlag(sb, KV_DEFROST_REAR, s.defrostRear);
        appendNum(sb, KV_SEAT_HEAT_DRIVER, s.seatHeatDriver);
        appendNum(sb, KV_SEAT_HEAT_PASSENGER, s.seatHeatPassenger);
        appendNum(sb, KV_SEAT_VENT_DRIVER, s.seatVentDriver);
        appendNum(sb, KV_SEAT_VENT_PASSENGER, s.seatVentPassenger);
        appendFlag(sb, KV_ECO, s.eco);
        appendFlag(sb, KV_MAX_AC, s.maxAc);
        appendNum(sb, KV_BLOW, s.blowMode);
        return sb.toString();
    }

    private static void appendFlag(StringBuilder sb, String key, boolean value) {
        appendKey(sb, key);
        sb.append(value ? 1 : 0);
    }

    /**
     * 温度字段存「半步数」整数，例如 22.0 → 44、22.5 → 45。
     *
     * <p>不用 {@code sb.append(float)}：float 的文本表示受 locale 影响，
     * 个别 locale 下会输出逗号小数点，反序列化会静默失败。
     */
    private static void appendTemp(StringBuilder sb, String key, float value) {
        appendKey(sb, key);
        sb.append(tempToHalfSteps(value));
    }

    /** 摄氏度 → 半步数整数；22.0 → 44。 */
    private static int tempToHalfSteps(float value) {
        return Math.round(value / ClimateState.TEMP_STEP);
    }

    private static void appendNum(StringBuilder sb, String key, int value) {
        appendKey(sb, key);
        sb.append(value);
    }

    private static void appendKey(StringBuilder sb, String key) {
        if (sb.length() > 0) {
            sb.append(FIELD_SEP);
        }
        sb.append(key).append(KV_SEP);
    }

    /**
     * 反序列化；字段数不足 {@link #LEGACY_FIELD_COUNT} 时返回 null，由调用方回落到演示态。
     *
     * {@code ec/ma/bm} 三个 key，缺失时各自走默认值（节能关、最大制冷关、吹面），
     * 老用户的空调记忆一条不丢。多出来的字段（未来的版本）同样不影响本版本读取。
     */
    private static ClimateState deserialize(String raw) {
        // -1 保留尾部空串，避免损坏数据少算字段
        String[] parts = raw.split(FIELD_SEP, -1);
        if (parts.length < LEGACY_FIELD_COUNT) {
            return null;
        }
        return new ClimateState(
                flagOf(parts, KV_POWER, false),
                tempOf(parts, KV_DRIVER_TEMP, ClimateState.TEMP_MIN),
                tempOf(parts, KV_PASSENGER_TEMP, ClimateState.TEMP_MIN),
                (int) numberOf(parts, KV_FAN, ClimateState.FAN_MIN),
                flagOf(parts, KV_AC, false),
                flagOf(parts, KV_AUTO, false),
                flagOf(parts, KV_SYNC, false),
                flagOf(parts, KV_CIRCULATION, false),
                flagOf(parts, KV_DEFROST_FRONT, false),
                flagOf(parts, KV_DEFROST_REAR, false),
                (int) numberOf(parts, KV_SEAT_HEAT_DRIVER, 0),
                (int) numberOf(parts, KV_SEAT_HEAT_PASSENGER, 0),
                (int) numberOf(parts, KV_SEAT_VENT_DRIVER, 0),
                (int) numberOf(parts, KV_SEAT_VENT_PASSENGER, 0),
                flagOf(parts, KV_ECO, false),
                flagOf(parts, KV_MAX_AC, false),
                (int) numberOf(parts, KV_BLOW, ClimateState.BLOW_FACE));
    }

    /**
     * 温度字段：落盘存「半步数」整数（22.0 → 44，22.5 → 45）。
     *
     * <p>不存浮点文本，绕开 Float.toString 的区域设置不稳定问题
     * （某些 locale 下 22.0f 会输出 "22,0"，反序列化会静默失败回落 16 度）。
     */
    private static float tempOf(String[] parts, String key, float def) {
        return halfStepsToTemp(numberOf(parts, key, Float.NaN), def);
    }

    /** 半步数 → 摄氏度；输入为 NaN 或越界时回落默认值。 */
    private static float halfStepsToTemp(float halfSteps, float def) {
        if (Float.isNaN(halfSteps)) {
            return def;
        }
        int steps = Math.round(halfSteps);
        return ClimateState.clampTemp(steps * ClimateState.TEMP_STEP);
    }

    /** 取 "key=value" 中的值；找不到或损坏时返回 null。 */
    private static String valueOf(String[] parts, String key) {
        String prefix = key + KV_SEP;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] != null && parts[i].startsWith(prefix)) {
                return parts[i].substring(prefix.length());
            }
        }
        return null;
    }

    private static boolean flagOf(String[] parts, String key, boolean def) {
        String v = valueOf(parts, key);
        return v == null ? def : "1".equals(v);
    }

    private static float numberOf(String[] parts, String key, float def) {
        String v = valueOf(parts, key);
        if (v == null) {
            return def;
        }
        try {
            return Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * 车辆信号源注入点。
     *
     * <p>只读公开通道，返回 null 表示拿不到值（保持演示态）。
     * 本批次不接任何厂商 SDK，仅预留 Noop 通道。
     */
    public interface ClimateSignalSource {
        /** @return 真实状态快照，拿不到返回 null */
        ClimateState readState();

        /**
         * 这个源在本机是否真的可用（厂商通道拿到实例、权限齐备）。
         *
         * 只在「对象能构造出来但本机其实读不到值」的实现里覆写成真实探测
         * （{@code EcarxClimateSignalSource} 覆写成「厂商 SDK 实例是否拿到」）。
         *
         * <p>为什么单独立一个方法而不是让模型自己试读一次：构造期试读会把
         * 一台非 820A 车机的反射失败代价压到启动路径上，而「有没有实例」是
         * 一次判空就能答的事实。判定消费方只有 {@link ClimateModel#isDemoMode()} 一处。
         */
        default boolean isReady() {
            return true;
        }
    }

    /** 无数据源时的占位源：永远读不到值，模型停留在演示态。 */
    public static final ClimateSignalSource NO_SIGNAL_SOURCE = new ClimateSignalSource() {
        @Override
        public ClimateState readState() {
            return null;
        }

        /** 哨兵自身永远不就绪；与 {@link ClimateModel#isDemoMode()} 的身份判断双保险。 */
        @Override
        public boolean isReady() {
            return false;
        }
    };
}
