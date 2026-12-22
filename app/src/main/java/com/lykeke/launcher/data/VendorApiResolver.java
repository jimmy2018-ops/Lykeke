package com.lykeke.launcher.data;

import android.content.Context;

import java.lang.reflect.Method;

/**
 * 厂商车控 SDK 自动发现（data 层）：逐个试 {@link VendorApiCandidates} 里的候选类，
 * 返回第一个「调得通」的实例。
 *
 * <p><b>为什么需要它</b>：以前四处各写一遍 {@code Class.forName("com.ecarx.sdk.vehicle.VehicleAPI")}，
 * 类名写死。遇到类名不同的车机（吉利老车机、没见过的新车型）探测直接判 false，
 * 整块车控信号显示占位符——<b>明明车机能读，我们读不到</b>。本类把「试哪个类」变成数据驱动的循环。
 *
 * <p><b>为什么在 data 层</b>：它要 {@code Class.forName}（碰系统），属平台适配职责。
 * 业务层 {@code CapabilityGate} 不碰反射，只问 {@code IPlatformProbe} 要布尔结果——这条既有红线不动。
 *
 * <p><b>「调通」的三重判据（全过才算命中）</b>：
 * <ol>
 *   <li>{@code Class.forName(name)} 成功——类在；</li>
 *   <li>有 {@code public static get(Context)} 方法——SDK 的公开工厂在；</li>
 *   <li>{@code invoke} 返回<b>非 null</b>——真拿到了实例，而不是「SDK 装了但没就绪」。</li>
 * </ol>
 * 只过第 1 条不够：类存在但 {@code get()} 返回 null 时，后面的读数一样会失败。
 *
 * <p><b>短路</b>：候选 1 命中就停，不试 2/3/4。820A 车机走这里，零额外开销。
 *
 * <p><b>零副作用</b>：只做类加载与一次工厂调用，不加载原生库、不连服务、不发广播、不写盘，
 * 也不做落盘缓存（探测 &lt; 1ms，为它加磁盘 IO 与失效判据属过度设计，见架构文档 §1.3）。
 *
 * <p><b>绝不抛异常</b>：所有反射一律 {@code try-catch (Throwable)}，失败即视为该候选不通。
 *
 * <p><b>诊断可读</b>：{@link #resolvedIndex(Context)} 与 {@link #resolvedClassName(Context)}
 * 把「命中的是第几个候选」暴露给接口侦察页，供用户自查「这台车机走的是哪条路」。
 * 两个读法与 {@link #resolveVehicleApi(Context)} 共用同一份缓存，因此三者必然同源；
 * 显示用，不参与任何业务判定（业务只看实例非 null 与否）。
 *
 * <p><b>不 import 任何厂商 SDK 类</b>，全字符串 + 反射，
 * 非上述车机上 {@code Class.forName} 抛异常即跳过，不会 ClassNotFoundError。
 */
public final class VendorApiResolver {

    /** 探测结果缓存：探过一次之后只读；null 表示还没探过。 */
    private static volatile Hit cached;

    /**
     * 真正跑过候选表的次数（包私有，仅供单测）。
     *
     * <p>它守的是两条生产不变量：缓存生效后<b>只探一次</b>；{@link #resetForTest()}
     * 之后<b>确实会重探</b>。没有这个计数，「只探一次」就只是一句注释。
     */
    static int probeRuns;

    private VendorApiResolver() {
    }

    /**
     * 逐个试候选类，返回第一个能调通 {@code get(Context)} 的实例。
     *
     * <p>探测只做一次：首次调用算出结果并缓存，之后直接读缓存（含「全不通」这个结果，
     * 免得每个信号源构造时都重试四遍）。
     *
     * @param context 上下文；为 null 时直接返回 null 且<b>不缓存</b>
     *                ——「没给上下文」不是车机的结论，不能把缓存写成失败
     * @return SDK 单例实例；全候选不通返回 null，绝不抛异常
     */
    public static Object resolveVehicleApi(Context context) {
        return snapshot(context).instance;
    }

    /**
     * 命中的是第几个候选（0-based）；全不通或还没探过返回 {@code -1}。仅供诊断页显示。
     *
     * <p><b>与 {@link #resolveVehicleApi(Context)} 读的是同一份结果</b>：三个值
     * （instance / index / className）都从同一个 {@link Hit} 里取，不存在
     * 「显示命中第 2 个、实际用的是第 1 个实例」。
     *
     * <p>本方法<b>不触发新的探测以外的动作</b>：没探过就探一次（与取实例同一条路），
     * 探过就直接读缓存（含「全不通」这个结论）。
     *
     * @param context 上下文；为 null 时返回 {@code -1} 且<b>不缓存</b>
     * @return 命中序号；全不通 / 无上下文 {@code -1}
     */
    public static int resolvedIndex(Context context) {
        return snapshot(context).index;
    }

    /**
     * 命中的类名；全不通或还没探过返回 null。仅供诊断页显示。
     *
     * <p>与 {@link #resolvedIndex(Context)} 同源：同一次探测的三个值一起读出。
     *
     * @param context 上下文；为 null 时返回 null 且<b>不缓存</b>
     * @return 命中的候选类名；全不通 / 无上下文 null
     */
    public static String resolvedClassName(Context context) {
        return snapshot(context).className;
    }

    /**
     * 取当前探测结果，三个公开读法共用这一个入口。
     *
     * <p>{@code context == null} 时给 {@link Hit#NONE} 而不是探测：不写缓存的判据只留在这里一处，
     * 三个读法就不会出现「取实例不缓存、读序号却缓存了」这种各写一遍的分歧。
     */
    private static Hit snapshot(Context context) {
        return context == null ? Hit.NONE : current(context);
    }

    /**
     * 一次取出探测结果的三件套（instance / index / className），供装配根与诊断页共用。
     *
     * <p><b>为什么要有它</b>：调用方如果先问 {@link #resolveVehicleApi(Context)} 再问
     * {@link #resolvedIndex(Context)}，就是两次独立取值；一旦将来缓存失效或探测被重置，
     * 两次之间可能夹进一次新探测，出现「可用为真、序号却是 -1」。
     * 本方法把三个值从同一个 {@link Hit} 里一次拿全，这种分歧在类型上就不可能发生。
     *
     * <p>与三个单值读法同源：都是 {@link #snapshot(Context)} 那一条路。
     *
     * <p><b>包私有</b>：{@code Hit} 本身是包私有的结果单元，只给同包的
     * {@code PlatformProbeImpl} 装配时用。公开成 {@code public} 就等于把一个包私有类型
     * 摆进公开签名——外部调用方拿得到它却读不了字段。外部要「三件套」请走
     * {@code domain/IPlatformProbe} 上那三个只读方法。
     *
     * @param context 上下文；为 null 时返回 {@link Hit#NONE} 且<b>不缓存</b>
     * @return 探测结果，永不为 null
     */
    static Hit hitOf(Context context) {
        return snapshot(context);
    }

    /** 单测入口：清掉缓存，让下一次探测重新走一遍候选表（与既有 PlatformProbes 同范式）。 */
    static void resetForTest() {
        cached = null;
    }

    /**
     * 单测入口：把一份探测结果直接装进缓存。
     *
     * <p>开发机上四条候选必然全不通，没有这个入口就测不到「命中」那条路——
     * 而「命中后显示值与命中值同源」恰恰是诊断页唯一的正确性依据。
     */
    static void installForTest(Hit hit) {
        cached = hit;
    }

    /**
     * 取当前探测结果（没有就探一次）。
     *
     * <p>双检锁而非整体 synchronized：稳态下（探过一次之后）每个信号源构造都只读一个
     * volatile 字段，不进锁、不加开销。本方法只由 {@link #resolveVehicleApi(Context)}
     * 在已挡掉 null 之后调用，因此这里不必再判一次 null。
     */
    private static Hit current(Context context) {
        Hit local = cached;
        if (local != null) {
            return local;
        }
        synchronized (VendorApiResolver.class) {
            if (cached == null) {
                probeRuns++;
                cached = probe(VendorApiCandidates.vehicleApiClassNames(), context);
            }
            return cached;
        }
    }

    /**
     * 按给定顺序逐个试候选，返回第一个命中的结果；全不通返回 {@link Hit#NONE}。
     *
     * <p>包私有：生产侧只由 {@link #current(Context)} 用正式候选表调用；
     * 单测可注入自造类名，从而在开发机上也能覆盖「命中」「短路」「全不通」三条路径。
     * 顺序即优先级，命中即返回，后面的候选连 {@code Class.forName} 都不会执行。
     *
     * @param classNames 候选类名，按优先级排列
     * @param context    上下文，null 时返回 {@link Hit#NONE}
     * @return 命中结果，永不为 null
     */
    static Hit probe(String[] classNames, Context context) {
        if (classNames == null || context == null) {
            return Hit.NONE;
        }
        for (int i = 0; i < classNames.length; i++) {
            Object instance = tryCreate(classNames[i], context);
            if (instance != null) {
                return new Hit(instance, i, classNames[i]);
            }
        }
        return Hit.NONE;
    }

    /**
     * 试一个候选：三重判据全过返回实例，任一不过返回 null（不抛异常）。
     *
     * <p>判据落在这三行上：{@code Class.forName} 是加载，{@code getMethod("get", Context.class)}
     * 找的是 public 且签名对得上的工厂方法，{@code invoke(null, …)} 用 null 作接收者
     * ——非静态方法会在这里抛 {@code NullPointerException}，于是「必须 static」也被这行兜住。
     */
    private static Object tryCreate(String className, Context context) {
        try {
            Class<?> apiClass = Class.forName(className);
            Method factory = apiClass.getMethod("get", Context.class);
            return factory.invoke(null, context);
        } catch (Throwable t) {
            // 类不存在 / 无签名 / 无此方法 / SDK 未就绪，都归为「这条候选不通」
            return null;
        }
    }

    /**
     * 一次探测的结果：命中序号 + 类名 + 实例。
     *
     * <p>三个值必须一起原子地读：诊断页显示的「第 N 个候选」和信号源拿到的实例
     * 若来自两次不同的探测，就会出现「显示命中第 2 个，实际用的是第 1 个实例」。
     */
    static final class Hit {

        /** 全候选不通。 */
        static final Hit NONE = new Hit(null, -1, null);

        final Object instance;
        final int index;
        final String className;

        Hit(Object instance, int index, String className) {
            this.instance = instance;
            this.index = index;
            this.className = className;
        }
    }
}
