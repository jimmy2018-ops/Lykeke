package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.energy.EnergySnapshot;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * 820A 能量信号源（data 层，拉模型 + PHEV 回调混合）。
 *
 * <p>取值链：{@code VehicleAPI.get(ctx).getNewEnergy()} 拿 INewEnergy，再分两路：
 * <ul>
 *   <li>电池提醒状态、驱动模式：直接 getter 拉取，每次轮询都读；</li>
 *   <li>纯电/纯油续航：厂商 SDK 没有直接 getter，只能注册 PHEV 行驶信息回调，
 *       在回调里缓存最新对象，轮询时读缓存（见架构文档 §3.5）。</li>
 * </ul>
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>，全反射（防非 820A 车机 ClassNotFoundError）。
 * 反射失败只让对应字段保持 -1，其他字段照常推送，不编造数值。
 *
 * <p><b>只读监控</b>：本类只调 getter 与 register/unregister 回调，
 * 不触碰任何 setter（目标电量点位、AVAS、充电指令等一律不调）。
 *
 * <p><b>生命周期</b>：回调句柄由车机系统层持有，{@link #release()} 必须解注册，
 * 否则整机运行期间泄漏。注册与释放共用一把锁，闭合「检查未注册 → 注册」与
 * 「检查已注册 → 解注册」交叠导致回调遗留在远端的窗口。
 */
public final class EcarxEnergySignalSource implements EnergySignalSource {

    private static final String REASON_OK = "";
    private static final String REASON_READ_FAILED = "820A 能量信息读取失败";

    /** 厂商回调方法名（注册 / 解注册 / 行驶信息回调）。 */
    private static final String CALLBACK_REGISTER = "registerPHEVListener";
    private static final String CALLBACK_UNREGISTER = "unregisterPHEVListener";
    private static final String CALLBACK_DRIVING_INFO = "onDrivingInfoUpdate";

    /** 厂商车控 SDK 单例；反射持有，可为 null（SDK 未就绪）。 */
    private final Object vehicleApi;

    /** 注册块与 {@link #release()} 互斥锁：两者都改 listener 状态，必须串行。 */
    private final Object listenerLock = new Object();

    private volatile String reason = REASON_OK;

    /** 回调里缓存的最新行驶信息对象；未回调过为 null（续航三项保持 -1）。 */
    private volatile Object cachedDrivingInfo;

    /** 以下四个字段只在 listenerLock 内读写。 */
    private Object phev;
    private Object phevListener;
    private boolean listenerRegistered;
    private boolean released;

    public EcarxEnergySignalSource(Context context) {
        this.vehicleApi = VehicleApiReflect.reflectGetVehicleApi(context);
    }

    @Override
    public String reason() {
        return reason == null ? REASON_OK : reason;
    }

    @Override
    public EnergySnapshot readSnapshot() {
        if (vehicleApi == null) {
            return null;
        }
        try {
            Object newEnergy = reflectCall(vehicleApi, "getNewEnergy");
            if (newEnergy == null) {
                reason = REASON_READ_FAILED;
                return null;
            }
            ensurePhevListener(newEnergy);
            int batteryStatus = readBatteryStatus(newEnergy);
            int driveMode = readDriveMode(newEnergy);
            reason = REASON_OK;
            return buildSnapshot(batteryStatus, driveMode, cachedDrivingInfo);
        } catch (Throwable t) {
            reason = REASON_READ_FAILED;
            return null;
        }
    }

    /**
     * 解注册 PHEV 行驶信息回调（幂等）。
     *
     * <p>与注册块同锁：置位 released 后，并发进入的注册块复查该标志即不再注册，
     * 保证本方法返回后远端不残留回调。
     */
    @Override
    public void release() {
        synchronized (listenerLock) {
            if (released) {
                return;
            }
            released = true;
            cachedDrivingInfo = null;
            if (listenerRegistered && phev != null && phevListener != null) {
                try {
                    Method unregister = findSingleArgMethod(phev, CALLBACK_UNREGISTER);
                    if (unregister != null) {
                        unregister.invoke(phev, phevListener);
                    }
                } catch (Throwable ignored) {
                    // SDK 层解注册失败无害：本端已置位，后续不再注册
                }
            }
            listenerRegistered = false;
            phevListener = null;
            phev = null;
        }
    }

    // ---- 取值（每字段独立降级，读不到填 -1）----

    /** 电池提醒状态码；读不到返回 -1。注意这是状态码，不是电量百分比。 */
    private static int readBatteryStatus(Object newEnergy) {
        Object value = reflectCall(newEnergy, "getCurrentBatteryStatus");
        return toInt(value);
    }

    /** 驱动模式：getIEpt().getEptState().getEptActualMode()；任一级断链返回 -1。 */
    private static int readDriveMode(Object newEnergy) {
        Object ept = reflectCall(newEnergy, "getIEpt");
        if (ept == null) {
            return EnergySnapshot.UNKNOWN;
        }
        Object eptState = reflectCall(ept, "getEptState");
        if (eptState == null) {
            return EnergySnapshot.UNKNOWN;
        }
        return toInt(reflectCall(eptState, "getEptActualMode"));
    }

    /**
     * 用缓存行驶信息组快照；续航三项逐字段降级，读不到即为 -1。
     *
     * <p>没有行驶信息（非插混车型 / 回调从未触发）走两参构造，续航三项固定不可用；
     * 拿到行驶信息则走五参构造，单个字段读失败只影响该字段，不牵连其他字段。
     */
    private static EnergySnapshot buildSnapshot(int batteryStatus, int driveMode, Object drivingInfo) {
        if (drivingInfo == null) {
            return new EnergySnapshot(batteryStatus, driveMode);
        }
        return new EnergySnapshot(batteryStatus, driveMode,
                toInt(reflectCall(drivingInfo, "getEnduranceMileageByEle")),
                toInt(reflectCall(drivingInfo, "getEnduranceMileageByFuel")),
                toFloat(reflectCall(drivingInfo, "getEleEnduranceMileagePercentage")));
    }

    // ---- PHEV 回调注册 ----

    /**
     * 首次读取时注册一次 PHEV 行驶信息回调；已注册或已释放则直接返回。
     *
     * <p>注册失败（SDK 无该方法 / 代理不被接受）不抛异常，续航三项保持 -1，
     * 电池状态与驱动模式不受影响。
     */
    private void ensurePhevListener(Object newEnergy) {
        synchronized (listenerLock) {
            if (released || listenerRegistered) {
                return;
            }
            Object target = reflectCall(newEnergy, "getPHEV");
            if (target == null) {
                return;                                  // 非插混车型，无回调可注册
            }
            Method register = findSingleArgMethod(target, CALLBACK_REGISTER);
            if (register == null) {
                return;
            }
            Object listener = createListenerProxy(register.getParameterTypes()[0]);
            if (listener == null) {
                return;
            }
            try {
                register.setAccessible(true);
                register.invoke(target, listener);
                phev = target;
                phevListener = listener;
                listenerRegistered = true;
            } catch (Throwable ignored) {
                // 注册失败：续航降级为不可用，其余字段照常
            }
        }
    }

    /**
     * 为厂商回调接口生成动态代理：行驶信息回调里缓存对象，其余方法给安全的默认值。
     *
     * @param listenerType 注册方法的入参类型（厂商回调接口）
     * @return 代理实例；接口不可代理时返回 null
     */
    private Object createListenerProxy(Class<?> listenerType) {
        try {
            return Proxy.newProxyInstance(listenerType.getClassLoader(),
                    new Class<?>[]{listenerType}, new ListenerHandler());
        } catch (Throwable t) {
            return null;
        }
    }

    /** 回调处理：只关心行驶信息，其它回调按返回类型给默认值，避免拖垮厂商线程。 */
    private final class ListenerHandler implements InvocationHandler {

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if (CALLBACK_DRIVING_INFO.equals(name)) {
                if (args != null && args.length > 0) {
                    cachedDrivingInfo = args[0];
                }
                return null;
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            }
            if ("equals".equals(name)) {
                return Boolean.valueOf(args != null && args.length == 1 && proxy == args[0]);
            }
            if ("toString".equals(name)) {
                return "EcarxPhevListener";
            }
            return defaultValue(method.getReturnType());
        }
    }

    /**
     * 代理兜底返回值：按声明的返回类型给零值。
     *
     * <p>必须逐类型给，不能一律给 Integer —— 代理方法返回类型不符会抛 ClassCastException，
     * 把异常抛回厂商回调线程。
     */
    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == float.class) {
            return Float.valueOf(0f);
        }
        if (type == double.class) {
            return Double.valueOf(0d);
        }
        if (type == byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (type == short.class) {
            return Short.valueOf((short) 0);
        }
        if (type == char.class) {
            return Character.valueOf('\0');
        }
        return Integer.valueOf(0);
    }

    // ---- 反射辅助（全部 try-catch，失败返回 null，绝不外抛）----

    /** 反射调无参方法；目标为 null、方法缺失、调用抛异常一律返回 null。 */
    private static Object reflectCall(Object target, String name) {
        try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 找目标上名为 name 且只有一个参数的方法（厂商回调注册/解注册用）；找不到返回 null。 */
    private static Method findSingleArgMethod(Object target, String name) {
        try {
            Method[] methods = target.getClass().getMethods();
            for (int i = 0; i < methods.length; i++) {
                Method method = methods[i];
                if (name.equals(method.getName()) && method.getParameterTypes().length == 1) {
                    return method;
                }
            }
        } catch (Throwable ignored) {
            // 反射枚举失败等同「没有这个方法」
        }
        return null;
    }

    /** 反射结果转 int：null 或非数值返回 -1（先判空再取值，防拆箱 NPE）。 */
    private static int toInt(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : EnergySnapshot.UNKNOWN;
    }

    /** 反射结果转 float：null 或非数值返回 -1。 */
    private static float toFloat(Object value) {
        return value instanceof Number ? ((Number) value).floatValue() : EnergySnapshot.UNKNOWN;
    }
}
