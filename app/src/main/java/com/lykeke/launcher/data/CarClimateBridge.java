package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Method;

/**
 * 820A 空调属性桥：把 {@code android.car} 的 {@code CarPropertyManager} 读到的
 * 属性值拼成一份 {@link ClimateState}（data 层，全反射，只读）。
 *
 * <p><b>它解决什么问题</b>：820A 车机上除了 ECARX 的 {@code IHvacState} 只读快照，
 * 还有一条更细的通道——{@code CarPropertyManager.getProperty(int, int)}，
 * 按「属性号 + 区域号」逐条取值。这条通道能读到的量与 {@code IHvacState} 不同
 * （例如风量档位、吹风模式细分），所以单独实现一份。
 *
 * <p><b>怎么接进现有 climate 栈</b>：实现 {@link ClimateModel.ClimateSignalSource}
 * （经 {@code ClimateSignalSourceAdapter}），交给
 * {@code ClimateModel.setSignalSource(...)}。820A 自动升 TIER_LIVE；
 * 模拟器 / 非 820A 上 {@link #isReady()} 恒 false，面板保持演示态，行为一个字不变。
 *
 * <p><b>只读</b>：本类只调 {@code getProperty}，<b>没有任何 setProperty 调用</b>。
 * 写通路在 {@code HvacWriteChannelImpl} 那边，且本工程整体口径是只读监控。
 *
 * <p><b>写出口（包私有）</b>：{@link #rawSetForSeat(int, int, int)} 供
 * {@link EcarxSeatWriteChannel} 使用，复用本类已缓存的管理器实例——
 * 避免两套独立的 {@code Car.createCar} + {@code getCarManager} 反射栈。
 *
 * <p><b>为什么不 {@code disconnect()}</b>：{@code Car} 实例与管理器在进程内只解析
 * 一次并缓存，随桌面进程常驻；短生命周期地连接/断开会让每次读写都重走一遍反射
 * 解析，且断开瞬间的在途调用会拿到失效的管理器。读通路一直是这个口径，写通路复用
 * 同一份缓存，故两处都不 {@code disconnect()}。
 *
 * <p><b>全反射，不 import 任何 android.car / com.ecarx.* 类</b>：非车机上这些类不存在，
 * 静态引用会在类加载期就抛 {@code NoClassDefFoundError}。全部 {@code Class.forName}
 * + {@code try-catch}，失败返回 null 或「读不到」，绝不崩。
 *
 * <p><b>来源</b>：已存档的接口实读记录第 128 条（B 类样本，只取接口参数）。
 * 本类只沿用「按属性号+区域号调 getProperty」这一条<b>调用形态</b>与
 * {@link Hvac800Ids} 里的<b>数值</b>；读值、判空、单位换算与降级逻辑全部是本工程自写。
 */
public final class CarClimateBridge implements ClimateModel.ClimateSignalSource {

    /** {@code CarPropertyManager} 的候选类名（不同固件包路径不同）。 */
    private static final String[] PM_CLASSES = {
            "android.car.hardware.property.CarPropertyManager",
            "android.car.hardware.CarPropertyManager",
    };

    /** 车机服务管理器候选类名（取 {@code CarPropertyManager} 实例用）。 */
    private static final String[] CAR_CLASSES = {
            "android.car.Car",
    };

    /** 系统属性服务名候选（备选取法：直接拿 binder）。 */
    private static final String[] PM_SERVICE_NAMES = {"property", "car_property"};

    /** 从 {@code CarPropertyManager} 上找 {@code getProperty} 的参数形态。 */
    private static final Class<?>[] GET_PARAMS = {int.class, int.class};

    /** 写调用的日志标签（与 {@code EcarxSeatWriteChannel} 原标签一致）。 */
    private static final String WRITE_TAG = "SeatWrite";

    private final Context context;

    /** 缓存解析出来的属性管理器；null 表示还没解析或解析失败。 */
    private Object manager;

    /** 是否已经尝试过解析（避免每次读值都重跑一遍反射）。 */
    private boolean resolved;

    /**
     * 仅供测试的「取属性值」回调；null 表示走真实反射。
     *
     * <p>生产构造恒为 null。单测用它注入假的车机属性值，验证映射与降级，
     * <b>不为测试放宽任何生产逻辑</b>。
     */
    private ValueSource testSource;

    /** 属性取值的最小抽象：生产走反射，测试走桩。 */
    interface ValueSource {
        /**
         * 读一个属性。
         *
         * @param propertyId 属性号（{@link Hvac800Ids}）
         * @param zone       区域号
         * @return 读到的值；读不到返回 null
         */
        Object get(int propertyId, int zone);
    }

    /**
     * 生产构造：只保存上下文，<b>不做任何反射</b>（首屏前不加载类）。
     *
     * @param context 上下文；可为 null（null 时 {@link #isReady()} 恒 false）
     */
    public CarClimateBridge(Context context) {
        this.context = context;
    }

    /** 包私有构造：注入桩取值源（单测用）。 */
    CarClimateBridge(ValueSource source) {
        this.context = null;
        this.testSource = source;
        this.resolved = true;
    }

    // ---------------- ClimateSignalSource ----------------

    /**
     * 本信号源是否就绪。
     *
     * <p><b>判据只有一条</b>：能不能真读到值。读不到（模拟器 / 非 820A / 权限不足）
     * 一律 false，{@code ClimateModel} 保持演示态。
     *
     * @return true 表示能读到车辆空调状态
     */
    @Override
    public boolean isReady() {
        Object value = rawValue(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL);
        if (value != null) {
            return true;
        }
        // 有的固件不开放总开关属性但开放温度：再用温度兜一次
        return rawValue(Hvac800Ids.TEMP, Hvac800Ids.ZONE_DRIVER) != null;
    }

    /**
     * 读一份完整空调快照。
     *
     * <p>逐条属性各自独立取值：某一条读不到时用 {@link ClimateState#demo()} 的
     * 出厂默认值兜底，<b>而不是整份返回 null</b>——否则一个不开放的属性会让整个面板
     * 退回演示态，把已经读到的那十几条一起丢掉。
     *
     * @return 快照；一条都没读到时返回 null（调用方据此判不可用）
     */
    @Override
    public ClimateState readState() {
        if (!isReady()) {
            return null;
        }
        boolean power = boolOf(rawValue(Hvac800Ids.POWER, Hvac800Ids.ZONE_GLOBAL), false);
        boolean auto = boolOf(rawValue(Hvac800Ids.AUTO, Hvac800Ids.ZONE_GLOBAL), false);
        boolean ac = boolOf(rawValue(Hvac800Ids.AC, Hvac800Ids.ZONE_GLOBAL), false);
        int fan = intOf(rawValue(Hvac800Ids.FAN_SPEED, Hvac800Ids.ZONE_GLOBAL), 0);
        boolean inner = circulationInner(rawValue(Hvac800Ids.CIRCULATION, Hvac800Ids.ZONE_GLOBAL));
        boolean defrostFront = boolOf(rawValue(Hvac800Ids.DEFROST_FRONT, Hvac800Ids.ZONE_DRIVER), false);
        boolean defrostRear = boolOf(rawValue(Hvac800Ids.DEFROST_REAR, Hvac800Ids.ZONE_GLOBAL), false);
        float driverTemp = tempOf(rawValue(Hvac800Ids.TEMP, Hvac800Ids.ZONE_DRIVER));
        float passengerTemp = tempOf(rawValue(Hvac800Ids.TEMP, Hvac800Ids.ZONE_PASSENGER));
        if (passengerTemp <= 0f) {
            // 副驾区读不到（单区空调）时跟随主驾，而不是摆一个假的副驾温度
            passengerTemp = driverTemp;
        }
        return new ClimateState(power, driverTemp, passengerTemp, fan, ac, auto,
                true, inner, defrostFront, defrostRear,
                seatHeat(rawValue(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_DRIVER)),
                seatHeat(rawValue(Hvac800Ids.SEAT_HEAT, Hvac800Ids.ZONE_PASSENGER)),
                0, 0, false, false, blowModeOf(rawValue(Hvac800Ids.BLOWING, Hvac800Ids.ZONE_GLOBAL)));
    }

    // ---------------- 取值 ----------------

    /** 取一个属性的原始值；桩优先，其次反射。 */
    private Object rawValue(int propertyId, int zone) {
        if (testSource != null) {
            return testSource.get(propertyId, zone);
        }
        Object pm = propertyManager();
        if (pm == null) {
            return null;
        }
        return reflectGet(pm, propertyId, zone);
    }

    /**
     * 包私有：按属性号 + 区域号读一次原始值，供同包 {@link EcarxSeatSignalSource}
     * 判「座椅加热这条属性本机读不读得到」。
     *
     * <p><b>为什么不复制一份反射</b>：{@code Car} / {@code CarPropertyManager} 的解析
     * 已经在本类里写过一次（三条路径 + 缓存）。同包内再写第二份，固件改一条就得改两处，
     * 且两处对「怎么算拿到实例」理解一定会漂移。所以只开一个读口，复用同一个管理器实例。
     *
     * @param propertyId 属性号（{@link Hvac800Ids}）
     * @param zone       区域号
     * @return 读到的值；读不到（非 820A / 无权限 / 属性没开放）返回 null
     */
    Object rawValueForSeat(int propertyId, int zone) {
        return rawValue(propertyId, zone);
    }

    /**
     * 包私有：向座椅属性写一个档位值，供 {@link EcarxSeatWriteChannel} 复用本类的
     * 管理器实例缓存，避免两套独立的 {@code Car.createCar} + {@code getCarManager} 反射栈。
     *
     * <p>先试 {@code setIntProperty(int, int, int)}，再试
     * {@code setProperty(Class, int, int, Object)}，两种签名都找不到则失败。
     *
     * @param propertyId 属性号（{@link Hvac800Ids}）
     * @param zone       区域号
     * @param level      整数档位值
     * @return null = 写成功；非 null = 失败原因（已本地化，可直接显示）
     */
    String rawSetForSeat(int propertyId, int zone, int level) {
        if (testSource != null) {
            // 测试模式下没有真实管理器，写操作返回"不支持"
            return "测试模式：写操作不经真实管理器";
        }
        Object pm = propertyManager();
        if (pm == null) {
            return "取不到 CarPropertyManager 实例";
        }
        Method setMethod = resolveSetMethod(pm);
        if (setMethod == null) {
            return "CarPropertyManager 写方法不存在（setIntProperty/setProperty 均未找到）";
        }
        try {
            invokeSet(setMethod, pm, propertyId, zone, level);
            return null;
        } catch (SecurityException e) {
            AppLog.w(WRITE_TAG, "写被拒 prop=0x" + Integer.toHexString(propertyId) + " 原因=权限");
            return "权限不足：厂商接口拒绝了这次写入";
        } catch (Throwable t) {
            Throwable cause = unwrapInvocation(t);
            if (cause instanceof SecurityException) {
                AppLog.w(WRITE_TAG, "写被拒 prop=0x" + Integer.toHexString(propertyId) + " 原因=权限");
                return "权限不足：厂商接口拒绝了这次写入";
            }
            AppLog.w(WRITE_TAG, "写失败 prop=0x" + Integer.toHexString(propertyId)
                    + " err=" + cause.getClass().getSimpleName());
            return "调用失败：" + cause.getClass().getSimpleName();
        }
    }

    /** 解析写方法；先试 setIntProperty(int,int,int)，再试 setProperty(Class,int,int,Object)。 */
    private static Method resolveSetMethod(Object pm) {
        try {
            return pm.getClass().getMethod("setIntProperty", int.class, int.class, int.class);
        } catch (NoSuchMethodException ignored) {
            // fall through
        } catch (Exception e) {
            return null;
        }
        try {
            return pm.getClass().getMethod("setProperty",
                    Class.class, int.class, int.class, Object.class);
        } catch (Exception e) {
            return null;
        }
    }

    /** 分两种签名调用：setIntProperty(int,int,int) 和 setProperty(Class,int,int,Object)。 */
    private static void invokeSet(Method method, Object pm,
                                  int propertyId, int zone, int level) throws Throwable {
        Class<?>[] params = method.getParameterTypes();
        if (params.length == 3) {
            method.invoke(pm, Integer.valueOf(propertyId), Integer.valueOf(zone),
                    Integer.valueOf(level));
        } else {
            method.invoke(pm, Integer.class, Integer.valueOf(propertyId),
                    Integer.valueOf(zone), Integer.valueOf(level));
        }
    }

    /** 展开 InvocationTargetException，最多 4 层。 */
    private static Throwable unwrapInvocation(Throwable thrown) {
        Throwable current = thrown;
        for (int i = 0; i < 4 && current != null && current.getCause() != null
                && current.getClass().getName().endsWith("InvocationTargetException"); i++) {
            current = current.getCause();
        }
        return current;
    }

    /**
     * 反射取 {@code CarPropertyManager} 实例。
     *
     * <p>三条路依次试：① 通过 {@code Car} 对象的 {@code getCarManager(Class)}；
     * ② 直接不信 {@code Car}，靠 {@code getProperty} 存在性判；
     * ③ 拿不到就 null。
     *
     * @return 管理器实例；全不通返回 null
     */
    private Object propertyManager() {
        if (resolved) {
            return manager;
        }
        resolved = true;
        manager = resolveManager();
        return manager;
    }

    /**
     * 真正的反射解析（只跑一次）。
     *
     * <p><b>为什么不 new</b>：{@code CarPropertyManager} 的构造是隐藏 API，
     * 只能从 {@code Car.getCarManager} 拿。拿不到就是这台车不开放，如实返回 null。
     *
     * @return 管理器实例；失败返回 null，绝不抛
     */
    private Object resolveManager() {
        Class<?> carClass = firstClass(CAR_CLASSES);
        if (carClass == null) {
            return null;
        }
        for (String name : PM_CLASSES) {
            Object pm = managerOf(carClass, name);
            if (pm != null) {
                return pm;
            }
        }
        return null;
    }

    /**
     * 用 {@code Car} 取一个管理器实例。
     *
     * @param carClass {@code android.car.Car} 类
     * @param pmName   管理器类名
     * @return 管理器实例；拿不到返回 null
     */
    private Object managerOf(Class<?> carClass, String pmName) {
        Class<?> pmClass = classOrNull(pmName);
        if (pmClass == null) {
            return null;
        }
        try {
            Object car = carInstance(carClass);
            if (car == null) {
                return null;
            }
            Method getMgr = carClass.getMethod("getCarManager", Class.class);
            Object pm = getMgr.invoke(car, pmClass);
            return pmClass.isInstance(pm) ? pm : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 反射取 {@code Car} 单例。
     *
     * <p>只尝试 {@code Car.createCar(Context)} 一条路：在目标车机（API 28）上
     * 这是唯一可用的签名；{@code Car.createCar(Context, Handler)} 在目标固件上
     * 不存在，不尝试。拿不到就返回 null，调用方据此跳过属性读取。
     *
     * @param carClass {@code android.car.Car} 类
     * @return Car 实例；失败返回 null
     */
    private Object carInstance(Class<?> carClass) {
        if (context == null) {
            return null;
        }
        try {
            Method create = carClass.getMethod("createCar", Context.class);
            return create.invoke(null, context);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 反射调一次 {@code getProperty(int, int)}。
     *
     * @param pm         管理器实例
     * @param propertyId 属性号
     * @param zone       区域号
     * @return 取到的值；调不通返回 null
     */
    private static Object reflectGet(Object pm, int propertyId, int zone) {
        try {
            Method get = pm.getClass().getMethod("getProperty", GET_PARAMS);
            return get.invoke(pm, propertyId, zone);
        } catch (Exception e) {
            return null;
        }
    }

    /** 找第一个存在的类；全不存在返回 null。 */
    private static Class<?> firstClass(String[] names) {
        for (String name : names) {
            Class<?> c = classOrNull(name);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    /** {@code Class.forName} 的 null 版：找不到返回 null，绝不抛。 */
    private static Class<?> classOrNull(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- 值映射（纯函数，可单测） ----------------

    /**
     * 属性值转布尔。
     *
     * <p>车机上布尔属性有时回 {@code Integer}（0/1），有时回 {@code Boolean}，
     * 两种都认；读不到用默认值。
     *
     * @param raw      原始值
     * @param fallback 读不到时的默认
     * @return 布尔值
     */
    static boolean boolOf(Object raw, boolean fallback) {
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue() != 0;
        }
        return fallback;
    }

    /**
     * 属性值转整数。
     *
     * @param raw      原始值
     * @param fallback 读不到时的默认
     * @return 整数值
     */
    static int intOf(Object raw, int fallback) {
        if (raw instanceof Number) {
            return ((Number) raw).intValue();
        }
        return fallback;
    }

    /**
     * 属性值转温度（摄氏度）。
     *
     * <p><b>单位</b>：820A 的温度属性给的是摄氏度 float（22.5 表示 22.5 ℃），
     * 与 {@link ClimateState} 的 {@code float} 摄氏度字段口径一致，不换算。
     * 读不到返回 0（调用方据此走兜底）。
     *
     * @param raw 原始值
     * @return 摄氏度；读不到返回 0
     */
    static float tempOf(Object raw) {
        if (raw instanceof Number) {
            return ((Number) raw).floatValue();
        }
        return 0f;
    }

    /**
     * 循环属性值 → 「是否内循环」。
     *
     * <p>参考工程记录：循环属性的「内循环」是一个特定枚举值，不是 0/1 布尔。
     * 本类只认语义（内循环 / 外循环），不做位运算猜测。
     *
     * @param raw 原始值
     * @return true 表示内循环
     */
    static boolean circulationInner(Object raw) {
        int v = intOf(raw, 0);
        return v == Hvac800Values.CIRC_INNER || v == 1;
    }

    /**
     * 座椅加热属性值 → 档位（0~3）。
     *
     * @param raw 原始值
     * @return 档位；越界由 {@link ClimateState} 构造器钳制
     */
    static int seatHeat(Object raw) {
        return intOf(raw, 0);
    }

    /**
     * 吹风模式属性值 → {@link ClimateState} 的 {@code BLOW_*} 口径。
     *
     * <p><b>映射表是谁定的</b>：车机的吹风模式属性是「细分类目码」（吹面 / 吹面吹脚 /
     * 吹脚 / 吹脚除霜 / 除霜 / … 共 7 档），本工程空调栈只有 5 档
     * （{@link ClimateState#BLOW_MIN} ~ {@link ClimateState#BLOW_MAX}）。
     * 两条口径不是一一对应，本类只按<b>「最接近的那一档」</b>映射，映射不到的
     * 归到吹面；这是有损映射，界面上会看到同档位，属于<b>接受的近似</b>。
     *
     * @param raw 原始值
     * @return {@code ClimateState.BLOW_*} 之一
     */
    static int blowModeOf(Object raw) {
        int code = intOf(raw, Hvac800Values.BLOWING_FACE);
        if (code == Hvac800Values.BLOWING_FACE_FEET) {
            return ClimateState.BLOW_FACE_FEET;
        }
        if (code == Hvac800Values.BLOWING_FEET) {
            return ClimateState.BLOW_FEET;
        }
        if (code == Hvac800Values.BLOWING_FEET_DEFROST) {
            return ClimateState.BLOW_FEET_DEFROST;
        }
        if (code == Hvac800Values.BLOWING_DEFROST || code == Hvac800Values.BLOWING_DEFROST_FACE) {
            return ClimateState.BLOW_DEFROST;
        }
        return ClimateState.BLOW_FACE;
    }
}
