package com.lykeke.launcher.data;

import android.content.Context;
import android.content.pm.PackageManager;

import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Method;

/**
 *
 * <p><b>它解决什么问题</b>：读通路（{@link VendorApiResolver}）早就通了，写通路整条是空的
 * ——{@code climate/HvacController} 的十几个写方法只改本地 model。本类按四步逐个验：
 * <ol>
 *   <li>{@code Class.forName(候选类)} —— 类在不在；</li>
 *   <li>{@code getMethod(写方法名, 参数类型)} —— 写方法在不在；</li>
 *   <li>{@code PackageManager.checkPermission(签名权限)} —— 静态判权限；</li>
 *   <li>真调一次<b>最小安全写</b>，{@code catch} 住运行时异常 —— 运行时判。</li>
 * </ol>
 *
 * <p><b>第 ④ 步默认关闭，且只能由用户在诊断页主动触发</b>。第 ①②③ 步是纯静态探测
 * （类加载 / 方法查找 / 权限查询），无任何副作用，任何时候跑都安全。
 * 第 ④ 步会真的碰一次车上的空调，因此：
 * <ul>
 *   <li>必须由调用方显式传 {@code allowLiveWrite = true} 才执行；</li>
 *   <li><b>下发的值由调用方给，且必须是当前值</b>（写回原值 = 无变化），
 *       幂等、可回滚——本类绝不自己编一个新值；</li>
 *   <li>本类没有定时器也没有广播接收者，因此不可能在启动、行驶中、
 *       用户不可见时自动发生。</li>
 * </ul>
 *
 * <p><b>为什么在 data 层</b>：反射、{@code PackageManager}、方法调用都算碰系统，
 * 属平台适配职责。{@code climate/} 只认 {@link IHvacWriteChannel}，自己不写一行反射；
 * {@code ui/} 只调 {@link #probe(Context, IHvacWriteChannel.HvacWrite, boolean)}
 * 并把结论摆出来。
 *
 * <p><b>写通路口径比静态口径严一档</b>：{@link #isOpen()} <b>只认</b>「第 ④ 步真调过且没抛」。
 * 静态三步全过也只算「未验证」——签名叫得应，不等于调得动。
 *
 * <p><b>绝不抛异常</b>：所有反射与权限查询一律 {@code try-catch (Throwable)}，
 * 失败即视为这一步不过，返回一条人话原因。
 *
 * <p><b>可测性</b>：四步的全部外部依赖（候选类表 / 权限 / 取实例）都从
 * {@link #run} 的入参进来，生产侧由 {@link #probe} 传真实现，单测传假实现。
 * 生产签名一个字都不为测试放宽。
 *
 * <p><b>两级缓存</b>：静态三步（{@link #probeStatic}）可缓存——页面一打开就能跑；
 * 第 ④ 步真调（{@link #probeLive}）另存一份，用户确认前恒为空。
 * 两份分开是必须的：共用一个字段的话，页面打开时写进去的「静态通过」
 * 会让用户点确认后读到缓存、第 ④ 步永远跑不到。
 */
public final class VendorWriteProbe {

    /** 日志 tag。只写字段名与结论，不写任何车辆标识（见项目约定 §3.2）。 */
    private static final String TAG = "HvacWriteProbe";

    /** 静态三步的探测结果缓存：探过一次只读；null 表示还没探过。 */
    private static volatile Verdict cached;

    /**
     * 第 ④ 步真调的结果：只有用户在诊断页确认后才会有值，一次会话只真调一次。
     *
     * <p>与 {@link #cached} 分开是必须的：共用一个字段的话，页面打开时写进去的
     * 「静态通过」会让用户点确认后直接读到缓存，第 ④ 步永远跑不到。
     *
     * <p><b>失败也缓存，是本轮有意为之</b>（不是漏写）：一旦第 ④ 步真调过并失败
     * （权限不足 / 调用抛异常 / 取不到实例），本次会话内<b>不再重试</b>。
     * 理由有三条，都指向同一个方向——宁可少测一次，也不要反复碰车：
     * <ol>
     *   <li>失败原因（权限没给、SDK 没就绪）在同一个进程生命周期里几乎不会变，
     *       重试基本只是把同一句失败再念一遍；</li>
     *   <li>每次真调都<b>真的碰到了车上那一次写</b>，重试是拿用户的空调当试验台；</li>
     *   <li>没有失败缓存的话，用户连点两下确认就会连写两次——这条比前两条更硬。</li>
     * </ol>
     * <b>代价也写清楚</b>：SDK 未就绪时探一次失败后，本会话不能再试（要重试得重启应用，
     * 重启即「停车熄火后再说」，与安全方向一致）。这条是取舍，不是缺陷；
     * 若将来要放开，唯一可接受的改法是「只对 NO_INSTANCE 这一类放开、且加冷却时间」，
     * 不许无脑去掉缓存。
     */
    private static volatile Verdict liveVerdict;

    /**
     * 真正跑过探测的次数（包私有，仅供单测）。
     *
     * <p>守两条不变量：静态缓存生效后<b>只探一次</b>；{@link #resetForTest()} 之后
     * <b>确实会重探</b>。没有这个计数，「只探一次」就只是一句注释。
     */
    static int probeRuns;

    private VendorWriteProbe() {
    }

    // ---------------- 生产入口 ----------------

    /**
     * 四步探测（分级缓存）。
     *
     * <p>{@code allowLiveWrite = false} 时只跑静态三步并缓存；{@code true} 时<b>绕过</b>
     * 静态缓存直接跑完四步，把结果装进 {@link #liveVerdict}。
     *
     * @param context        上下文；null 时直接返回否决结果且<b>不缓存</b>
     *                       ——「没给上下文」不是车机的结论，不能把缓存写成失败
     * @param write          探测用的一次写：字段 + <b>该字段的当前值</b>（写回原值等于无变化）
     * @param allowLiveWrite 是否允许第 ④ 步；false 只做静态三步。true 还必须
     *                       <b>同时满足驻车确证</b>（见 {@link ParkingState}），行驶中或未知一律拒绝
     * @return 判定结果，永不为 null
     */
    public static Verdict probe(Context context, IHvacWriteChannel.HvacWrite write,
                                boolean allowLiveWrite) {
        if (context == null) {
            return Verdict.NO_CONTEXT;
        }
        return allowLiveWrite ? probeLive(context, write) : probeStatic(context, write);
    }

    /** 静态三步：可缓存，纯只读。 */
    private static Verdict probeStatic(Context context, IHvacWriteChannel.HvacWrite write) {
        Verdict local = cached;
        if (local != null) {
            return local;
        }
        synchronized (VendorWriteProbe.class) {
            if (cached == null) {
                probeRuns++;
                cached = run(VendorApiCandidates.vehicleApiClassNames(), write, false, false,
                        permissionCheck(context), instanceSource(context));
                AppLog.w(TAG, "静态探测 字段=" + nameOf(write)
                        + " 停在 " + cached.stageName());
            }
            return cached;
        }
    }

    /**
     * 四步全跑（含第 ④ 步）：一次会话只真调一次。
     *
     * <p><b>失败也进缓存</b>：见 {@link #liveVerdict} 的类注释——同一会话内不重试是
     * 有意为之（用 {@link #resetForTest()} 之外没有任何途径清掉它）。
     *
     * <p>驻车确证在<b>进 run 之前</b>取：{@code allowLiveWrite && ParkingState.isParkedConfirmed()}
     * 一个表达式就说清「用户要求了<b>且</b>车停着」，少一个分支就少一次写错的机会。
     */
    private static Verdict probeLive(Context context, IHvacWriteChannel.HvacWrite write) {
        Verdict local = liveVerdict;
        if (local != null) {
            return local;
        }
        synchronized (VendorWriteProbe.class) {
            if (liveVerdict == null) {
                probeRuns++;
                liveVerdict = run(VendorApiCandidates.vehicleApiClassNames(), write, true,
                        ParkingState.isParkedConfirmed(),
                        permissionCheck(context), instanceSource(context));
                AppLog.w(TAG, "真写探测 字段=" + nameOf(write)
                        + " 停在 " + liveVerdict.stageName());
            }
            return liveVerdict;
        }
    }

    /**
     * 写通路此刻是否已开启：只认「第 ④ 步真调过且没抛」。
     *
     * @return true 表示可以真下发
     */
    public static boolean isOpen() {
        Verdict local = liveVerdict;
        return local != null && local.liveVerified && local.methodName != null;
    }

    /**
     * 命中的写方法名；未命中或还没探过返回 null。仅供诊断页显示。
     *
     * @return 方法名或 null
     */
    public static String methodName() {
        Verdict local = current();
        return local == null ? null : local.methodName;
    }

    /**
     * 命中的候选类名；未命中或还没探过返回 null。
     *
     * <p>与读探测器的 {@code resolvedClassName} 同口径（都答「本机走的哪条路」），
     * 但<b>刻意不复用它的值</b>：写方法与读实例可能来自不同候选
     * （有些车机读得到、写不了），两者混成一个字段就是第二份真相。
     *
     * @return 类名或 null
     */
    public static String resolvedClassName() {
        Verdict local = current();
        return local == null ? null : local.className;
    }

    /**
     * 最近一次探测的失败原因（人话中文）；通过、或还没探过返回空串。
     *
     * <p>「还没探过」返回空串而不是 {@link Verdict#NO_CONTEXT} 的那句话：
     * 空串是「没有原因可报」，与「有原因但原因是没上下文」必须分得开——
     * 否则调用方一启动就会把一句「没有上下文」当成本机的探测结论显示出去。
     *
     * @return 原因，永不为 null
     */
    public static String reason() {
        Verdict live = liveVerdict;
        if (live != null) {
            return live.reason;
        }
        Verdict local = cached;
        return local == null ? "" : local.reason;
    }

    /** 当前该报哪一份结论：真调过就报真调那份，否则报静态那份；都没探过返回 null。 */
    private static Verdict current() {
        Verdict live = liveVerdict;
        return live != null ? live : cached;
    }

    /** 单测入口：两级缓存一起清掉，让下一次探测重新走一遍（与 {@code VendorApiResolver.resetForTest} 同范式）。 */
    static void resetForTest() {
        cached = null;
        liveVerdict = null;
    }

    /** 单测入口：把一份静态判定直接装进缓存，避免单测依赖开发机上必然不存在的厂商类。 */
    static void installForTest(Verdict verdict) {
        cached = verdict;
    }

    /** 单测入口：装一份真调结论（{@link #isOpen()} 只认这个来源）。 */
    static void installLiveForTest(Verdict verdict) {
        liveVerdict = verdict;
    }

    // ---------------- 四步（依赖全部从入参进来） ----------------

    /**
     * 真的走四步，任何一步不过立刻返回。
     *
     * <p>顺序是契约：类 → 方法 → 权限 → 真调。权限放在真调之前，是因为权限不过时
     * 真调<b>必然</b>抛，多一次调用只是白白碰一次车控接口。
     *
     * @param classNames     候选类名，按优先级；第一条命中即停
     * @param write          字段 + 当前值
     * @param allowLiveWrite 是否允许执行第 ④ 步。false 时只做静态三步，
     *                       结论恒为「未验证」
     * @param parked         是否<b>确证</b>在驻车（见 {@link ParkingState}）。
     *                       行驶中或未知一律拒绝第 ④ 步——宁可测不出
     * @param permission     静态权限判定
     * @param instances      取 SDK 实例
     * @return 判定，永不为 null
     */
    static Verdict run(String[] classNames, IHvacWriteChannel.HvacWrite write,
                       boolean allowLiveWrite, boolean parked, PermissionCheck permission,
                       InstanceSource instances) {
        if (write == null || !write.isKnownField()) {
            return Verdict.reject(Stage.BAD_REQUEST, "写请求不合法：字段编号不认识");
        }
        Method method = null;
        String className = null;
        for (int i = 0; classNames != null && i < classNames.length; i++) {
            method = findMethod(classNames[i], write.field());
            if (method != null) {
                className = classNames[i];
                break;
            }
        }
        if (method == null) {
            return Verdict.reject(Stage.NO_METHOD, "找不到写方法：" + write.fieldName());
        }
        if (permission == null || !permission.granted()) {
            return Verdict.reject(Stage.NO_PERMISSION, className, method.getName(),
                    "权限不足：本机没有写车控所需的厂商签名权限");
        }
        if (!allowLiveWrite) {
            return Verdict.reject(Stage.STATIC_ONLY, className, method.getName(),
                    "写方法在、权限也过了，还没人点过「测试写能力」");
        }
        if (!parked) {
            return Verdict.reject(Stage.NOT_PARKED, className, method.getName(),
                    "不能真写：没有确证在驻车（档位未知同样按行驶处理）");
        }
        return liveTry(className, method, write, instances);
    }

    /**
     * 在一个候选类里找某字段的写方法（实现收在 {@link VendorWriteMethod}，与真写侧同一份）。
     *
     * @return 命中；类不在或无此方法返回 null
     */
    static Method findMethod(String className, int field) {
        return VendorWriteMethod.find(className, field);
    }

    /**
     * 第 ④ 步：用调用方给的当前值真调一次。
     *
     * <p><b>为什么只认当前值</b>：写回原值在车控语义上等于「无变化」，
     * 因此这一步幂等、可回滚、随时能重来。绝不在这里试边界值或下一个档位。
     *
     * <p><b>实例复用</b>：与六个读信号源同一个 SDK 实例，不另建第二条工厂调用。
     */
    private static Verdict liveTry(String className, Method method,
                                   IHvacWriteChannel.HvacWrite write, InstanceSource instances) {
        Object api = instances == null ? null : instances.vehicleApi();
        if (api == null) {
            return Verdict.reject(Stage.NO_INSTANCE, className, method.getName(),
                    "取不到车控实例：SDK 装了但没就绪");
        }
        try {
            method.invoke(api, VendorWriteMethod.argumentFor(method, write));
            return Verdict.pass(className, method.getName());
        } catch (SecurityException e) {
            return Verdict.reject(Stage.SECURITY, className, method.getName(),
                    "权限不足：厂商接口拒绝了这次调用");
        } catch (Throwable t) {
            Throwable cause = VendorWriteMethod.unwrap(t);
            if (cause instanceof SecurityException) {
                return Verdict.reject(Stage.SECURITY, className, method.getName(),
                        "权限不足：厂商接口拒绝了这次调用");
            }
            return Verdict.reject(Stage.CALL_FAILED, className, method.getName(),
                    "调用失败：" + cause.getClass().getSimpleName());
        }
    }

    // ---------------- 生产依赖 ----------------

    /** 静态判权限（生产实现）：任一候选权限名被授予即通过。 */
    private static PermissionCheck permissionCheck(final Context context) {
        return new PermissionCheck() {
            @Override
            public boolean granted() {
                return anyPermissionGranted(context);
            }
        };
    }

    /**
     * 逐个试候选权限名，任一 {@code GRANTED} 即通过。
     *
     * <p>用 {@code PackageManager.checkPermission} 而不是 {@code checkSelfPermission}：
     * 后者 API 23+ 才有，本项目下限是 API 19。
     *
     * <p>猜错权限名的后果是「写通路一直判不可用」，也就是<b>本轮之前的状态</b>，不会更差
     * ——这是候选表策略与读通路完全一致的地方。
     */
    private static boolean anyPermissionGranted(Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return false;
            }
            String packageName = context.getPackageName();
            for (String name : VendorApiCandidates.writePermissionNames()) {
                if (pm.checkPermission(name, packageName) == PackageManager.PERMISSION_GRANTED) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 取 SDK 实例（生产实现）：与读信号源同一个实例。 */
    private static InstanceSource instanceSource(final Context context) {
        return new InstanceSource() {
            @Override
            public Object vehicleApi() {
                return VendorApiResolver.resolveVehicleApi(context);
            }
        };
    }

    /** 字段人话名（诊断日志用）；未知给「未知字段」。 */
    private static String nameOf(IHvacWriteChannel.HvacWrite write) {
        return write == null ? "未知字段" : write.fieldName();
    }

    // ---------------- 依赖契约（单测从这里注入） ----------------

    /** 静态判权限。生产实现问 {@code PackageManager}，单测给假答案。 */
    interface PermissionCheck {
        /** @return true 表示写车控所需的厂商权限已被授予 */
        boolean granted();
    }

    /** 取车控 SDK 实例。生产实现复用读通路，单测给一个假 SDK 对象。 */
    interface InstanceSource {
        /** @return SDK 实例；拿不到返回 null */
        Object vehicleApi();
    }

    /**
     * 四步走到哪一步就停了。
     *
     * <p><b>公开</b>：诊断页在 {@code ui} 包，要按这一档决定回述哪句话。
     * 本枚举只描述「卡在哪一步」，不含任何判定逻辑，公开它不会让外部绕过探测。
     */
    public enum Stage {
        /** 写请求本身不合法（字段编号不认识）。 */
        BAD_REQUEST,
        /** 类不在，或类里没有那个写方法。 */
        NO_METHOD,
        /** 权限查询没过。 */
        NO_PERMISSION,
        /** 三项静态判据全过，但没有用户主动要求真调。 */
        STATIC_ONLY,
        /** 请求真调，但没有确证在驻车。 */
        NOT_PARKED,
        /** 取不到 SDK 实例。 */
        NO_INSTANCE,
        /** 真调抛了 {@code SecurityException}。 */
        SECURITY,
        /** 真调抛了别的异常。 */
        CALL_FAILED,
        /** 四步全过。 */
        PASSED,
        /** 没有上下文，不下结论。 */
        NO_CONTEXT
    }

    /**
     * 一次探测的完整判定（不可变值对象）。
     *
     * <p>四个值必须一起读：诊断页显示的「命中哪个类 / 哪个方法」与实际取用的那两个
     * 若来自两次不同探测，就会出现「显示命中甲、实际调的是乙」。
     *
     * <p><b>公开</b>：{@code ui} 层的诊断页要读 {@link #stage} 与 {@link #reason} 来措辞。
     * 构造器仍私有，外部造不出一个「通过」的判定——唯一能造出它的是本类的四步探测。
     */
    public static final class Verdict {

        /** 没有上下文：不下结论，也不缓存。 */
        static final Verdict NO_CONTEXT = new Verdict(Stage.NO_CONTEXT, null, null,
                "没有上下文，无法探测写能力", false);

        /** 停在哪一步。 */
        public final Stage stage;
        /** 命中的候选类名；未命中为 null。 */
        public final String className;
        /** 命中的写方法名；未命中为 null。 */
        public final String methodName;
        /** 人话原因；通过时为空串。 */
        public final String reason;
        /** 是否「第 ④ 步真调过且没抛」。 */
        public final boolean liveVerified;

        private Verdict(Stage stage, String className, String methodName, String reason,
                        boolean liveVerified) {
            this.stage = stage;
            this.className = className;
            this.methodName = methodName;
            this.reason = reason == null ? "" : reason;
            this.liveVerified = liveVerified;
        }

        /** 四步全过：写通路开启。 */
        static Verdict pass(String className, String methodName) {
            return new Verdict(Stage.PASSED, className, methodName, "", true);
        }

        /** 停在某一步（还没真调，或真调失败）。 */
        static Verdict reject(Stage stage, String className, String methodName, String reason) {
            return new Verdict(stage, className, methodName, reason, false);
        }

        /** 连候选类都没走到（请求本身不合法）。 */
        static Verdict reject(Stage stage, String reason) {
            return new Verdict(stage, null, null, reason, false);
        }

        /** 停在第几步，日志与单测用。 */
        String stageName() {
            return stage.name();
        }
    }
}
