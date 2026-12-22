package com.lykeke.launcher.data;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * 820A 车机能力探测：{@code com.ecarx.xui.adaptapi.*} 类名清单 + 方法签名探查
 * （data 层，纯反射，只读）。
 *
 * <p><b>它解决什么问题</b>：820A 车机到底开放了哪些车机能力，没有文档、没有统一答案
 * ——同一家 OEM 的不同固件版本删这删那。本类把「该问哪些类」收敛成一张清单，
 * 逐个 {@code Class.forName} 探在不在，并把公开方法列出来。这才是<b>事实</b>，
 * 比在代码里写死「820A 有 TBox」可靠。
 *
 * <p><b>只读：只看类在不在、方法叫什么</b>——不调用任何 setter、不发广播、不写任何状态。
 * 唯一会调的是无参 getter（方法名 {@code get*} / {@code is*} 且<b>参数为空</b>），
 * 且仅在「实例已经拿到」时才调；拿不到实例就只报类在不在。
 *
 * <p><b>为什么只试类名与签名、不 new 实例</b>：这些类都是厂商 SDK 入口，
 * 构造多为包私有、需要 {@code Context} 或系统权限；猜构造方法就会把探测拖成
 * 「猜错了也没人知道」。类在不在是一条硬事实，先用它。
 *
 * <p><b>来源</b>：已存档的接口实读记录第 128 条（B 类样本，只取接口参数）。
 * 三个候选类名是<b>接口事实</b>（车机上有这些类名），参考工程的方法体、探针实现与
 * 中文说明一行未取。
 *
 * <p><b>分层</b>：不 import 任何 {@code android.*} 或厂商类，纯 JVM 可测。
 */
public final class CarCapabilityProbe {

    /** 车联网模块（通常带 GNSS 接收机，也是车机定位的真来源）。 */
    public static final String CLS_TBOX = "com.ecarx.xui.adaptapi.tbox.TBox";

    /** 车辆信息接口（适配 API 的车辆基础能力）。 */
    public static final String CLS_CAR_INFO = "com.ecarx.xui.adaptapi.car.base.ICarInfo";

    /** 车辆对象（适配 API 的车辆能力入口）。 */
    public static final String CLS_CAR = "com.ecarx.xui.adaptapi.car.Car";

    /**
     * 探测清单，按「从最具体能力到最泛入口」排序。
     *
     * <p>顺序不影响结论（每条独立探），但报告里按实力强弱排，读的人先看到真能用的。
     */
    public static final String[] ADAPTAPI_CLASSES = {CLS_TBOX, CLS_CAR_INFO, CLS_CAR};

    private CarCapabilityProbe() {
    }

    /**
     * 一条探测结果。
     *
     * <p>{@code present} 与 {@code methodCount} 是两条独立事实：
     * 类在不在是一件事，公开方法有几个是另一件事（在，但一个方法都没有 = 空壳）。
     */
    public static final class Finding {
        /** 探测的类名。 */
        public final String className;
        /** 类名是否可加载。 */
        public final boolean present;
        /** 公开方法数；类不在时为 0。 */
        public final int methodCount;
        /** 公开方法名摘要（最多 {@link #METHOD_SUMMARY_CAP} 条）；类不在时为空串。 */
        public final String methodSummary;

        Finding(String className, boolean present, int methodCount, String methodSummary) {
            this.className = className;
            this.present = present;
            this.methodCount = methodCount;
            this.methodSummary = methodSummary;
        }
    }

    /** 方法摘要里最多列几条（防止把日志撑爆，口径同参考诊断的段长上限）。 */
    static final int METHOD_SUMMARY_CAP = 24;

    /**
     * 探一遍清单，返回逐条结果。
     *
     * @return 结果数组，长度恒等于 {@link #ADAPTAPI_CLASSES}；无一不可加载时也照样返回每条的 false
     */
    public static Finding[] probeAll() {
        Finding[] out = new Finding[ADAPTAPI_CLASSES.length];
        for (int i = 0; i < ADAPTAPI_CLASSES.length; i++) {
            out[i] = probeOne(ADAPTAPI_CLASSES[i]);
        }
        return out;
    }

    /**
     * 探一个类。
     *
     * @param className 完全限定类名
     * @return 探测结果；类不可加载时 {@code present=false}
     */
    static Finding probeOne(String className) {
        Class<?> cls = loadOrNull(className);
        if (cls == null) {
            return new Finding(className, false, 0, "");
        }
        Method[] methods = methodsOrEmpty(cls);
        return new Finding(className, true, methods.length, summarize(methods));
    }

    /**
     * 是否至少有一个 adaptapi 类可加载。
     *
     * <p>给「这台车机是不是 820A」这一问用的粗判据：<b>不是它单独能定档</b>
     * （档位归 {@code CapabilityGate}），只是让诊断页与日志有一句实话说。
     *
     * @return true 表示清单里至少一条类存在
     */
    public static boolean anyPresent() {
        for (String name : ADAPTAPI_CLASSES) {
            if (loadOrNull(name) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把公开方法签名拼成一行摘要（只读，不调任何方法）。
     *
     * @param methods 方法数组
     * @return 摘要；空数组返回空串
     */
    static String summarize(Method[] methods) {
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (Method m : methods) {
            if (!isPublicGetter(m)) {
                continue;
            }
            if (shown >= METHOD_SUMMARY_CAP) {
                sb.append("...");
                break;
            }
            if (shown > 0) {
                sb.append(',');
            }
            sb.append(m.getName()).append(':').append(m.getReturnType().getSimpleName());
            shown++;
        }
        return sb.toString();
    }

    /**
     * 是否「公开取数方法」（无参 {@code get*} / {@code is*} 且非静态）。
     *
     * <p>只列这种：静态方法调它多半要权限，setter 更不能碰，
     * 带参方法要猜参数 —— 猜错就是错。
     *
     * @param m 方法
     * @return true 表示是只读取数方法
     */
    private static boolean isPublicGetter(Method m) {
        if (m == null) {
            return false;
        }
        if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) {
            return false;
        }
        if (m.getParameterTypes().length != 0) {
            return false;
        }
        String name = m.getName();
        return name.startsWith("get") || name.startsWith("is");
    }

    /** {@code Class.forName} 的 null 版：类不在或加载失败一律 null，绝不抛。 */
    private static Class<?> loadOrNull(String className) {
        try {
            return Class.forName(className);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取公开方法；取不到返回空数组（不抛 {@code SecurityException}）。 */
    private static Method[] methodsOrEmpty(Class<?> cls) {
        try {
            Method[] m = cls.getMethods();
            return m != null ? m : new Method[0];
        } catch (Throwable t) {
            return new Method[0];
        }
    }
}
