package com.lykeke.launcher.data;

import java.lang.reflect.Method;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link VendorWriteProbe}（判「能不能写」）与
 * {@code HvacWriteChannelImpl}（真写）都要「按字段找方法」和「把整数变成签名要求的类型」。
 * 这两段逻辑各写一遍的话，一处改了另一处没改就会出现「探测说 setPower(boolean) 在、
 * 真写时按 int 去找」这种自相矛盾。收在这里，两处调同一份。
 *
 * <p><b>温度的单位换算也只在这里做一次</b>：跨层契约说 0.1 ℃ 整数（225 表示 22.5 ℃），
 * 而厂商写方法的 {@code float} 形参口径是摄氏度。{@link #argumentFor} 因此必须
 * <b>先 ÷10 再装箱</b>（225 → 22.5f）。不换算的后果不是「报错」，是<b>22.5 ℃ 被下发成 225 ℃</b>
 * ——真改车的温度，且车内不会有任何提示。两个调用点都走本方法，也就不存在
 * 「探测按一种口径、真写按另一种口径」的可能。
 *
 * <p><b>零状态、零 Android 依赖</b>：只有 {@code java.lang.reflect}，因此可在 JVM 单测里
 * 用本文件里的假类逐格钉住；也没有任何缓存——缓存只是探测器的事，真写每次都要重新找
 * （探测那次用的字段可能与本此不同）。
 *
 * <p><b>绝不抛异常</b>：类不在、方法签名对不上、字段越界，一律返回 null，
 * 由调用方翻成人话。
 */
public final class VendorWriteMethod {

    /** 0.1 ℃ 整数 → 摄氏度的除数。 */
    private static final float TENTHS_PER_CELSIUS = 10f;

    private VendorWriteMethod() {
    }

    /**
     * 在一个候选类里找某字段的写方法。
     *
     * <p>{@code getMethod} 只找 public 方法，找不到抛 {@code NoSuchMethodException}
     * ——正好等价于「这个候选名不存在」，于是方法名候选表可以逐条试而不必先枚举成员。
     *
     * @param className 候选类名；null 返回 null
     * @param field     字段编号，{@code HvacWrite.FIELD_*} 之一
     * @return 命中；类不在、字段越界或无此方法返回 null
     */
    public static Method find(String className, int field) {
        if (className == null) {
            return null;
        }
        try {
            Class<?> apiClass = Class.forName(className);
            String[] names = VendorApiCandidates.writeMethodNames(field);
            for (int i = 0; i < names.length; i++) {
                Method found = tryGet(apiClass, names[i],
                        paramClass(VendorApiCandidates.writeParamKind(field, i)));
                if (found != null) {
                    return found;
                }
            }
            return null;
        } catch (Throwable t) {
            // 类不存在 / 类初始化失败：这条候选整条不通
            return null;
        }
    }

    /**
     * 把契约里的一次写转成方法签名要求的实参（温度在此时完成 ÷10 换算）。
     *
     * <p>反射的 {@code invoke} 不做隐式装箱转换：形参是 {@code float} 时传 {@code Integer}
     * 会抛 {@code IllegalArgumentException}，且那个异常还会被包进
     * {@code InvocationTargetException}，报出来是一句看不懂的类名。类型因此由签名自己说了算。
     *
     * <p><b>float 形参为什么一定 ÷10</b>：{@code HvacWrite} 的值口径是 0.1 ℃ 整数
     * （见 {@code HvacWrite#FIELD_TEMP_DRIVER}），而 {@code KIND_FLOAT} 的候选方法按摄氏度取名
     * （见 {@link VendorApiCandidates#KIND_FLOAT}）。两者之间差 10 倍，换算点只放在这里。
     * 非温度字段不会命中 {@code KIND_FLOAT}（风量 / 吹风模式是档位整数），所以这条换算
     * 不会误伤档位量——{@link VendorApiCandidates} 的参数类型表已经把这一点定死了。
     *
     * @param method 目标方法
     * @param write  一次写：字段编号 + 契约口径的值（布尔量 1 / 0，温度 0.1 ℃，其余为档位）
     * @return {@code Float} / {@code Boolean} / {@code Integer}，与方法唯一的形参对得上
     */
    public static Object argumentFor(Method method, IHvacWriteChannel.HvacWrite write) {
        int value = write == null ? 0 : write.value();
        int field = write == null ? 0 : write.field();
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 1) {
            return Integer.valueOf(value);
        }
        if (params[0] == float.class || params[0] == Float.class) {
            return Float.valueOf(celsius(value, field));
        }
        if (params[0] == boolean.class || params[0] == Boolean.class) {
            return Boolean.valueOf(value != 0);
        }
        return Integer.valueOf(value);
    }

    /**
     * 契约口径的整数 → 摄氏度浮点（温度字段才除 10，其余字段原样返回）。
     *
     * @param value 契约口径整数值
     * @param field 字段编号
     * @return 摄氏度数值
     */
    static float celsius(int value, int field) {
        return isTempField(field) ? value / TENTHS_PER_CELSIUS : (float) value;
    }

    /** 是否温度字段（0.1 ℃ 口径）。 */
    static boolean isTempField(int field) {
        return field == IHvacWriteChannel.HvacWrite.FIELD_TEMP_DRIVER
                || field == IHvacWriteChannel.HvacWrite.FIELD_TEMP_PASSENGER;
    }

    /**
     * 剥掉反射外壳，拿到业务侧真正抛的那个异常。
     *
     * <p><b>为什么必须有这一步</b>：{@code Method.invoke} 会把被调方法抛的任何异常包进
     * {@code InvocationTargetException}。不剥壳的话，厂商接口抛的 {@code SecurityException}
     * 在 {@code catch (SecurityException)} 里根本接不住，用户看到的是
     * 「调用失败：InvocationTargetException」——既看不出是权限问题，也没法据此决定下一步。
     *
     * @param thrown 反射层抛出的异常；null 原样返回
     * @return 业务侧的真实异常；没有 cause 时原样返回
     */
    public static Throwable unwrap(Throwable thrown) {
        Throwable current = thrown;
        // Method.invoke 只包一层；循环是防实现被再包一次，最多剥 4 层
        for (int i = 0; i < 4 && current != null && current.getCause() != null
                && current.getClass().getName().endsWith("InvocationTargetException"); i++) {
            current = current.getCause();
        }
        return current;
    }

    /** 取一个方法；没有就返回 null，不抛（单条候选内部的降级）。 */
    private static Method tryGet(Class<?> apiClass, String name, Class<?> param) {
        try {
            return apiClass.getMethod(name, param);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 参数类型代号 → 反射用的 {@code Class}。 */
    private static Class<?> paramClass(int kind) {
        if (kind == VendorApiCandidates.KIND_FLOAT) {
            return float.class;
        }
        if (kind == VendorApiCandidates.KIND_BOOLEAN) {
            return boolean.class;
        }
        return int.class;
    }
}
