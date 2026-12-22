package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;

import org.junit.Before;
import org.junit.Test;

/**
 * 自动发现解析器单测（纯 JVM，不加载任何厂商 jar）。
 *
 * <p>接缝是包私有的 {@link VendorApiResolver#probe(String[], android.content.Context)}：
 * 它收「类名数组」，于是开发机上也能把候选表换成自造的假类，把三条真会出错的路径走一遍——
 * <b>命中序号</b>、<b>命中即短路</b>、<b>全不通返回 null 且不抛</b>。
 * 生产签名 {@code resolveVehicleApi(Context)} 一个字都不为测试放宽。
 *
 * <p>假类是本文件里的静态嵌套类，形状照 SDK 的 {@code VehicleAPI.get(Context)}，
 * 类名、包名、实现全部本工程自写，不是厂商代码。
 */
public class VendorApiResolverTest {

    /** 生产候选表里全是真厂商类名，开发机上必然一个都加载不到。 */
    private static final String[] NO_SUCH_CLASSES = {
            "no.such.pkg.FirstVehicleApi",
            "no.such.pkg.SecondVehicleApi",
    };

    private Context context;

    @Before
    public void setUp() {
        ProbeLog.reset();
        VendorApiResolver.resetForTest();
        VendorApiResolver.probeRuns = 0;
        // ContextWrapper(null) 只是占位：假类不读上下文，断言只看「传进来的就是它」
        context = new ContextWrapper(null);
    }

    // ---- 全不通 ----

    @Test
    public void allCandidatesMissingReturnsNone() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(NO_SUCH_CLASSES, context);

        assertSame("全不通必须是那个单例 NONE，不是又一个空壳对象", VendorApiResolver.Hit.NONE, hit);
        assertEquals(-1, hit.index);
        assertNull(hit.className);
        assertNull(hit.instance);
    }

    @Test
    public void probeWithNullArrayDoesNotThrow() {
        assertSame(VendorApiResolver.Hit.NONE, VendorApiResolver.probe(null, context));
    }

    @Test
    public void probeWithNullContextDoesNotThrow() {
        assertSame("没有上下文就不下结论，也不该抛 NPE",
                VendorApiResolver.Hit.NONE, VendorApiResolver.probe(NO_SUCH_CLASSES, null));
    }

    @Test
    public void emptyCandidateTableReturnsNone() {
        assertSame(VendorApiResolver.Hit.NONE,
                VendorApiResolver.probe(new String[0], context));
    }

    @Test
    public void resolveOnThisMachineReturnsNullWithoutThrowing() {
        // 走真候选表 + 真生产入口：工程不打包厂商 jar，四候选必然全不通
        assertNull(VendorApiResolver.resolveVehicleApi(context));
    }

    @Test
    public void cacheMakesSecondResolveSkipProbing() {
        VendorApiResolver.resolveVehicleApi(context);
        VendorApiResolver.resolveVehicleApi(context);
        VendorApiResolver.resolveVehicleApi(context);

        assertEquals("缓存生效：三次取用只该探一次", 1, VendorApiResolver.probeRuns);
    }

    @Test
    public void resolveWithNullContextReturnsNull() {
        assertNull(VendorApiResolver.resolveVehicleApi(null));
    }

    // ---- 命中 ----

    @Test
    public void hitReportsIndexAndClassName() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(
                new String[]{"no.such.pkg.FirstVehicleApi", WorkingApi.class.getName()}, context);

        assertEquals("跳过不通的第一条，命中的是第二条", 1, hit.index);
        assertEquals(WorkingApi.class.getName(), hit.className);
        assertTrue("拿回来的必须是工厂造的那个实例", hit.instance instanceof WorkingApi);
    }

    @Test
    public void firstHitWins() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(
                new String[]{WorkingApi.class.getName(), NullApi.class.getName()}, context);

        assertEquals(0, hit.index);
        assertTrue(hit.instance instanceof WorkingApi);
    }

    @Test
    public void shortCircuitsAfterFirstHit() {
        VendorApiResolver.probe(
                new String[]{GateFirstApi.class.getName(), GateSecondApi.class.getName()}, context);

        assertEquals("命中第 1 个后第 2 个连工厂都不该被调，否则 820A 白付三条候选开销",
                0, ProbeLog.gateSecondCalls);
    }

    @Test
    public void keepsTryingWhenTheFirstOneIsNotFirst() {
        VendorApiResolver.probe(
                new String[]{GateSecondApi.class.getName(), GateFirstApi.class.getName()}, context);

        assertEquals("把同一个类排到第 1 位就必须被调到——证明上一条的 0 不是恒真",
                1, ProbeLog.gateSecondCalls);
    }

    // ---- 三条判据各自能单独否掉一个候选 ----

    @Test
    public void factoryReturningNullIsSkipped() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(
                new String[]{NullApi.class.getName(), WorkingApi.class.getName()}, context);

        assertEquals("类在但 get() 返回 null ＝ SDK 没就绪，不算命中", 1, hit.index);
        assertEquals("null 工厂确实被调过一次", 1, ProbeLog.nullFactoryCalls);
    }

    @Test
    public void factoryThrowingIsSkipped() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(
                new String[]{ThrowingApi.class.getName(), WorkingApi.class.getName()}, context);

        assertEquals("反射抛异常（如无平台签名）一律算这条不通，绝不外抛", 1, hit.index);
        assertEquals(1, ProbeLog.throwingFactoryCalls);
    }

    @Test
    public void classWithoutGetMethodIsSkipped() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(
                new String[]{NoFactoryApi.class.getName(), WorkingApi.class.getName()}, context);

        assertEquals("只有无参 get() 不算，签名必须对得上 get(Context)", 1, hit.index);
    }

    @Test
    public void nonStaticFactoryIsSkipped() {
        VendorApiResolver.Hit hit = VendorApiResolver.probe(
                new String[]{NotStaticApi.class.getName(), WorkingApi.class.getName()}, context);

        assertEquals("非静态 get() 用 null 接收者调用会抛，算这条不通", 1, hit.index);
    }

    // ---- 入参与缓存 ----

    @Test
    public void contextIsHandedToTheFactory() {
        VendorApiResolver.probe(new String[]{WorkingApi.class.getName()}, context);

        assertSame("工厂必须收到调用方那个 Context，不能换成别处拿的", context,
                WorkingApi.lastContext);
    }

    @Test
    public void everyCandidateIsTriedWhenNoneWorks() {
        VendorApiResolver.probe(new String[]{
                NullApi.class.getName(),
                NoFactoryApi.class.getName(),
                WorkingApi.class.getName()}, context);

        assertSame("前两条都不通，必须一路试到第三条", context, WorkingApi.lastContext);
    }

    @Test
    public void resetForTestDropsCacheSoNextResolveReprobes() {
        VendorApiResolver.resolveVehicleApi(context);
        assertEquals(1, VendorApiResolver.probeRuns);

        VendorApiResolver.resetForTest();
        // 再探一次不抛、结论不变：本机没有厂商 SDK
        assertNull(VendorApiResolver.resolveVehicleApi(context));

        assertEquals("重置必须真的丢掉旧结论，下次重新走候选表", 2, VendorApiResolver.probeRuns);
    }

    @Test
    public void resetForTestIsIdempotent() {
        VendorApiResolver.resetForTest();
        VendorApiResolver.resetForTest();

        // 清两次不抛即可；重置后仍能正常探测
        VendorApiResolver.resolveVehicleApi(context);
        assertEquals(1, VendorApiResolver.probeRuns);
    }


    @Test
    public void resolvedReadersAgreeWithTheHitTheyCameFrom() {
        // 开发机上四条真候选必然全不通，命中路径只能靠注入：这条用例守的正是
        // 「诊断页显示的序号」与「信号源实际拿到的实例」来自同一次探测
        VendorApiResolver.Hit hit = new VendorApiResolver.Hit(new WorkingApi(), 2, "a.Fake.VehicleAPI");
        VendorApiResolver.installForTest(hit);

        assertEquals("序号必须与命中结果一致", 2, VendorApiResolver.resolvedIndex(context));
        assertEquals("类名必须与命中结果一致", "a.Fake.VehicleAPI",
                VendorApiResolver.resolvedClassName(context));
        assertSame("实例也必须还是同一个：三个值同源，不能出现显示第 2 个、用的是别的实例",
                hit.instance, VendorApiResolver.resolveVehicleApi(context));
    }

    @Test
    public void resolvedReadersReturnNothingWhenAllCandidatesAreMissing() {
        // 不注入，走真候选表：本机没有厂商 SDK，四条都不通
        assertEquals(-1, VendorApiResolver.resolvedIndex(context));
        assertNull(VendorApiResolver.resolvedClassName(context));
    }

    @Test
    public void resolvedReadersDoNotCacheWhenContextIsNull() {
        assertNull(VendorApiResolver.resolveVehicleApi(null));
        assertEquals("没有上下文就不下结论", -1, VendorApiResolver.resolvedIndex(null));
        assertNull(VendorApiResolver.resolvedClassName(null));

        assertEquals("null 上下文不许写缓存，否则一次误调用就把「全不通」钉死", 0,
                VendorApiResolver.probeRuns);

        // 给上上下文后才真正探一次：证明上面的 0 不是「反正永远不探」的恒真断言
        VendorApiResolver.resolveVehicleApi(context);
        assertEquals(1, VendorApiResolver.probeRuns);
    }

    @Test
    public void resolvedReadersShareOneProbeWithResolve() {
        VendorApiResolver.resolveVehicleApi(context);
        VendorApiResolver.resolvedIndex(context);
        VendorApiResolver.resolvedClassName(context);

        assertEquals("三个读法共用同一份缓存，只该探一次", 1, VendorApiResolver.probeRuns);
    }

    @Test
    public void hitOfHandsBackAllThreeValuesAtOnce() {
        VendorApiResolver.Hit installed = new VendorApiResolver.Hit(new WorkingApi(), 1, "b.Fake.VehicleAPI");
        VendorApiResolver.installForTest(installed);

        assertSame("装配根要一次拿全三件套，不能分三次问", installed,
                VendorApiResolver.hitOf(context));
    }

    @Test
    public void hitOfNeverCachesOnNullContext() {
        assertSame(VendorApiResolver.Hit.NONE, VendorApiResolver.hitOf(null));
        assertEquals(0, VendorApiResolver.probeRuns);
    }

    // ---- 打点：静态计数，用例之间由 @Before 归零 ----

    /** 假类的加载与调用打点。用例之间由 {@code @Before} 归零。 */
    static final class ProbeLog {
        static int gateSecondCalls;
        static int nullFactoryCalls;
        static int throwingFactoryCalls;

        private ProbeLog() {
        }

        static void reset() {
            gateSecondCalls = 0;
            nullFactoryCalls = 0;
            throwingFactoryCalls = 0;
            WorkingApi.lastContext = null;
        }
    }

    // ---- 假厂商 SDK：形状对齐 VehicleAPI.get(Context)，实现是本工程自写的 ----

    /** 正常 SDK：静态工厂返回实例。 */
    public static final class WorkingApi {

        static Context lastContext;

        private WorkingApi() {
        }

        public static WorkingApi get(Context context) {
            lastContext = context;
            return new WorkingApi();
        }
    }

    /** 类在但工厂返回 null：SDK 装了没就绪。 */
    public static final class NullApi {

        private NullApi() {
        }

        public static NullApi get(Context context) {
            ProbeLog.nullFactoryCalls++;
            return null;
        }
    }

    /** 工厂直接抛（模拟无平台签名）。 */
    public static final class ThrowingApi {

        private ThrowingApi() {
        }

        public static ThrowingApi get(Context context) {
            ProbeLog.throwingFactoryCalls++;
            throw new SecurityException("no platform signature");
        }
    }

    /** 只有无参 get()，签名对不上。 */
    public static final class NoFactoryApi {

        private NoFactoryApi() {
        }

        public static NoFactoryApi get() {
            return new NoFactoryApi();
        }
    }

    /** get(Context) 是实例方法，用 null 接收者调必抛。 */
    public static final class NotStaticApi {

        public NotStaticApi get(Context context) {
            return this;
        }
    }

    /**
     * 短路专用第 1 条：工厂成功。只被两个短路用例引用。
     */
    public static final class GateFirstApi {

        private GateFirstApi() {
        }

        public static GateFirstApi get(Context context) {
            return new GateFirstApi();
        }
    }

    /**
     * 短路专用第 2 条：工厂被调即打点。
     *
     * <p>为什么另造一对类而不是复用 {@link WorkingApi}：打点必须在<b>工厂里</b>，
     * 不能在静态初始化块里——类一经 {@code Class.forName} 就初始化，而
     * {@code Class.forName} 恰恰是短路要省掉的那一步，拿它计数分不清
     * 「没加载」与「加载了没调工厂」。计在工厂入口，0 就精确等于「这一条根本没碰」。
     */
    public static final class GateSecondApi {

        private GateSecondApi() {
        }

        public static GateSecondApi get(Context context) {
            ProbeLog.gateSecondCalls++;
            return new GateSecondApi();
        }
    }
}
