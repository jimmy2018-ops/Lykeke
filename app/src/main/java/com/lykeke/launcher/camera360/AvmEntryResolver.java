package com.lykeke.launcher.camera360;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么要有这个类</b>：改之前同一套「先找包、找不到就发广播」写了两遍——
 * 启动期探测在 {@code data/KeyActionProbes.camera360Ready}，执行在
 * {@link Camera360Controller#launchAvmCamera}。两份判据必然漂移（事实上已经漂移：
 * 探测那侧把包名当主判据，执行那侧 {@code catch} 之后无条件 {@code return true}）。
 * 现在两边都只调 {@link #resolveFor(Context)}，<b>同样的逻辑只写一处</b>。
 *
 * <p><b>判据顺序（本轮的核心改动）</b>：
 * <ol>
 *   <li><b>协议层（主判据）</b>：{@code OPEN_AVM} 广播有没有<b>本应用以外</b>的接收方。
 *       这一条不写死任何包名——任何厂商、任何包名，只要实现了这套协议就能被认出来；</li>
 *   <li><b>线索层（附加线索）</b>：{@link Camera360Controller#AVM_PACKAGES} 里有没有包
 *       能直接拉起。只在固件不发 / 不接广播、只认启动 Intent 时才是唯一的路。</li>
 * </ol>
 *
 * <p><b>为什么协议必须排在前面</b>：包名是「猜谁会实现」，协议是「谁真的声明了实现」。
 * 前者换一台车就得再加一个包名，永远追不上；后者是厂商自己注册的接收方，系统能直接回答。
 * 反过来把包名当主判据，就会出现「列表里写得有、按下去没反应」。
 *
 * <p><b>不靠包名模糊匹配</b>：{@code contains("avm")} 这类做法是另一种写死，
 * {@code com.foo.roundview} 也可能命中，用户已经明确否掉这条路。
 *
 * <p><b>可单测</b>：所有查询都收在 {@link AvmEnv} 这一个最小依赖面后面，
 * 单测喂假环境即可覆盖「只有广播 / 只有包名 / 都有 / 都无」四种组合，
 * 不必去造 {@code PackageManager} 的替身（它有 95 个抽象方法，造不出来）。
 */
public final class AvmEntryResolver {

    /**
     * 判据需要问外界的三件事，最小依赖面。
     *
     * <p>生产实现见 {@link #envFor(Context)}；单测直接喂桩，JVM 上不碰真机。
     */
    public interface AvmEnv {

        /**
         * @param packageName 候选包名
         * @return 该包的启动入口；没装或没有入口时返回 null
         */
        Intent launchIntentOf(String packageName);

        /**
         * @param action 广播 action
         * @return 声明的接收方清单；查询失败时空列表或 null 都按「查不到」处理
         */
        List<ResolveInfo> receiversOf(String action);

        /** 本应用包名，用于把「自己接自己」的接收方排除掉。 */
        String selfPackage();
    }

    /**
     * 单测注入点（与本工程 {@code PlatformProbes.resetForTest} / {@code CapabilityGate.forTest}
     * 同一范式）：默认 null 表示走 {@link #envFor(Context)}。
     *
     * <p><b>为什么需要它</b>：要证明「探测与执行共用同一判据」，最硬的证据是让两边
     * 命中<b>同一个</b>假环境，然后核对两边的查询次数一模一样。而
     * {@code PackageManager} 在 JVM 上是桩且带 95 个抽象方法，无法造替身——
     * 只能在这一层换掉判据的数据来源。注入点只有一个，用完归还（见 {@link #resetForTest()}）。
     */
    private static volatile AvmEnv testEnv;

    private AvmEntryResolver() {
    }

    /**
     * 判据的<b>唯一入口</b>：探测侧（{@code data/KeyActionProbes}）与执行侧
     * （{@link Camera360Controller#launchAvmCamera}）都只调这一个方法。
     *
     * <p>做成一个方法而不是让两边各自拼 {@code envFor(Context) + resolve(env)}：
     * 拼接点只要有两处，就迟早有人只改一处（比如某处忘了传 selfPackage，
     *
     * @param context 任意 Context；null 时得到 {@link AvmEntry#none()}
     * @return 永不为 null
     */
    public static AvmEntry resolveFor(Context context) {
        AvmEnv injected = testEnv;
        return injected != null ? resolve(injected) : resolve(envFor(context));
    }

    /**
     * 走一遍判据，给出「此刻怎么打开 360 环视」。
     *
     * @param env 判据的三个外部查询；null 时返回 {@link AvmEntry#none()}
     * @return 永不为 null；两条路都不通时是 {@link AvmEntry#none()}
     */
    public static AvmEntry resolve(AvmEnv env) {
        if (env == null) {
            return AvmEntry.none();
        }
        if (hasExternalReceiver(env.receiversOf(Camera360Controller.ACTION_OPEN_AVM),
                env.selfPackage())) {
            return AvmEntry.broadcast();
        }
        return firstLaunchable(env);
    }

    /**
     * 线索层：按 {@link Camera360Controller#AVM_PACKAGES} 顺序找第一个能拉起的包。
     *
     * <p>单个包的查询失败不影响后面的候选（部分固件对不认识的主界面查询抛
     * {@code SecurityException} / {@code NameNotFoundException}）。
     */
    private static AvmEntry firstLaunchable(AvmEnv env) {
        for (String pkg : Camera360Controller.AVM_PACKAGES) {
            Intent intent;
            try {
                intent = env.launchIntentOf(pkg);
            } catch (RuntimeException ignored) {
                continue;
            }
            if (intent != null) {
                return AvmEntry.launch(pkg, intent);
            }
        }
        return AvmEntry.none();
    }

    /**
     * 接收方清单里有没有<b>本应用以外</b>的组件。
     *
     * 只要有人在本工程 manifest 里注册了同名 action，{@code queryBroadcastReceivers}
     * 就会命中<b>我们自己</b>，于是「本机有组件接这条广播」永远为真——那不是探测，是自问自答。
     *
     * <p>全工程「外部接收方」的判断只有这一处实现：{@code data/KeyActionProbes} 查高德广播时
     * 也调它，避免两份过滤规则各写一遍。
     *
     * @param receivers   {@code queryBroadcastReceivers} 的原始返回，允许 null
     * @param selfPackage 本应用包名；null 时只按「包名非空」过滤
     * @return 至少有一个外部接收方
     */
    public static boolean hasExternalReceiver(List<ResolveInfo> receivers, String selfPackage) {
        if (receivers == null) {
            return false;
        }
        for (ResolveInfo info : receivers) {
            if (info == null) {
                continue;
            }
            String owner = ownerOf(info);
            if (owner == null || owner.equals(selfPackage)) {
                continue;
            }
            return true;
        }
        return false;
    }

    /**
     * 单测注入：让接下来的判据都走 {@code env}。
     *
     * <p>与 {@code domain/PlatformProbes.resetForTest} / {@code domain/CapabilityGate.forTest}
     * 同一范式：一个明确命名的测试接缝，生产代码从不调用它。
     *
     * @param env 假环境；null 等价于 {@link #resetForTest()}
     */
    public static void setEnvForTest(AvmEnv env) {
        testEnv = env;
    }

    /** 单测收尾：归还生产实现。忘了调会让后面所有用例都走假环境。 */
    public static void resetForTest() {
        testEnv = null;
    }

    /** 接收方所属包名；拿不到的条目按「不是外部接收方」处理。 */
    private static String ownerOf(ResolveInfo info) {
        if (info.activityInfo != null) {
            return info.activityInfo.packageName;
        }
        return info.serviceInfo != null ? info.serviceInfo.packageName : null;
    }

    /**
     * 生产环境适配：把 {@link Context} 收成 {@link AvmEnv}。
     *
     * <p>查询失败一律降级成「查不到」，绝不抛给调用方：探测发生在启动期，
     * 一条包管理器异常不该让首屏起不来。
     *
     * @param context 任意 Context；null 时得到一个永远查不到的环境
     */
    public static AvmEnv envFor(final Context context) {
        final PackageManager pm = safePackageManager(context);
        final String self = safeSelfPackage(context);
        return new AvmEnv() {
            @Override
            public Intent launchIntentOf(String packageName) {
                if (pm == null) {
                    return null;
                }
                try {
                    return pm.getLaunchIntentForPackage(packageName);
                } catch (RuntimeException e) {
                    return null;
                }
            }

            @Override
            public List<ResolveInfo> receiversOf(String action) {
                if (pm == null) {
                    return Collections.emptyList();
                }
                try {
                    return pm.queryBroadcastReceivers(new Intent(action), 0);
                } catch (RuntimeException e) {
                    return Collections.emptyList();
                }
            }

            @Override
            public String selfPackage() {
                return self;
            }
        };
    }

    /** 取 PackageManager；Context 为 null、服务缺失或抛异常都返回 null（按「查不到」处理）。 */
    private static PackageManager safePackageManager(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return context.getPackageManager();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 本应用包名；取不到返回 null（此时过滤退化成「只排除空包名」，不影响主判据）。 */
    private static String safeSelfPackage(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return context.getPackageName();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
