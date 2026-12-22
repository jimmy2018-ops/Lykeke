package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 仪表投屏<b>开关出口</b>单测（纯 JVM，不加载任何 {@code com.ecarx.*} / {@code android.cevt.*}）。
 *
 * <p>类名可注入——与 {@code DimCastClientTest} 同一套接缝：本包里伪造一套
 * {@code DimInteraction} / {@code DimSupportManager} 形态的类，用<b>与生产完全相同的反射代码</b>
 * 走一遍。进口一（{@code setPresentationToDimSwitch}）与出口二
 * （{@code getNavigationManager().updateNavigationAppState}）各造一个可以「成功 / 抛异常 /
 * 返回 null」的假对象，就能把那套组合规则逐条钉住。
 *
 * <p>锁住六条（对应本轮验收 2 / 3 / 4）：
 * <ol>
 *   <li>{@code create()} 之后有 {@code connect()} 就调一次——这是本轮补的那句；</li>
 *   <li>出口一成功、出口二失败 → true；</li>
 *   <li>出口一失败、出口二成功 → true；</li>
 *   <li>两条都失败 → false（不许无条件 return true）；</li>
 *   <li>{@code !on && 当前没开} → true（短路，不做无谓调用）；</li>
 *   <li>{@code canSetPresentation()} 与 {@code isSupported()} 各自独立。</li>
 * </ol>
 */
public class DimPresentationSwitchTest {

    /** 假导航交互接口：只保留「能不能推数据」这条腿需要的几个方法。 */
    public interface FakeNaviInteraction {
        void updateNavigationInfo(Object info);
    }

    /** 假出口二导航管理器：{@code updateNavigationAppState} 是实例方法。 */
    public static final class FakeNavManager {
        /** 单线程测试内预置：true 时调用成功，false 时抛异常。 */
        static boolean succeed = true;

        /** 记录每次被拨的方向。 */
        static final List<Boolean> calls = new ArrayList<Boolean>();

        public void updateNavigationAppState(boolean on) {
            calls.add(Boolean.valueOf(on));
            if (!succeed) {
                throw new SecurityException("no dim support permission");
            }
        }
    }

    /**
     * 假 {@code DimSupportManager}：{@code getNavigationManager()} 是<b>静态</b>方法。
     *
     * <p>预置 {@code manager} 为 null 就等价于「拿不到管理器」。
     */
    public static final class FakeSupport {
        static Object manager = new FakeNavManager();

        public static Object getNavigationManager() {
            return manager;
        }
    }

    /** 只有出口二的环境：{@code DimInteraction} 连 {@code setPresentationToDimSwitch} 都没有。 */
    public static final class AdaptOnlyDim {
        public static AdaptOnlyDim create(android.content.Context context) {
            return new AdaptOnlyDim();
        }

        public Object getNaviInteraction() {
            return null;
        }
    }

    /**
     * 出口一 / 出口二两条都齐的 {@code DimInteraction}。
     *
     * <p>{@code connect()} 与 {@code setPresentationToDimSwitch} 都在这里——生产代码是反射调的，
     * 所以这里只声明成同名同签名的方法即可。
     */
    public static final class FullDim implements FakeNaviInteraction {
        /** 单线程测试内预置。 */
        static Object navi;

        static boolean presentationSucceed = true;
        static boolean connectSucceed = true;
        static int connectCalls;
        static final List<Object[]> presentationCalls = new ArrayList<Object[]>();

        static void reset() {
            navi = new FakeNaviSurface();
            presentationSucceed = true;
            connectSucceed = true;
            connectCalls = 0;
            presentationCalls.clear();
            FakeNavManager.succeed = true;
            FakeNavManager.calls.clear();
            FakeSupport.manager = new FakeNavManager();
        }

        public static FullDim create(android.content.Context context) {
            return new FullDim();
        }

        public void connect() {
            connectCalls++;
            if (!connectSucceed) {
                throw new SecurityException("connect rejected");
            }
        }

        public Object getNaviInteraction() {
            return navi;
        }

        public void setPresentationToDimSwitch(int slot, String pkg, String cls, boolean on) {
            presentationCalls.add(new Object[]{Integer.valueOf(slot), pkg, cls, Boolean.valueOf(on)});
            if (!presentationSucceed) {
                throw new IllegalStateException("dim refused");
            }
        }

        @Override
        public void updateNavigationInfo(Object info) {
            // 推数据方向与本轮无关，只保证接口可实例化
        }
    }

    /** {@code getNaviInteraction()} 的非 null 返回值：只要不是 null 就行。 */
    public static final class FakeNaviSurface {
    }

    // ---------------- ① connect() 真的被调 ----------------

    @Test
    public void connectIsInvokedOnceRightAfterCreate() {
        FullDim.reset();

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());

        assertEquals("create() 之后必须调一次 connect()", 1, FullDim.connectCalls);
        assertTrue(client.isSupported());
    }

    /**
     * {@code connect()} 抛异常不许拖垮「能不能推数据」——它只是少一条出口。
     */
    @Test
    public void failingConnectDoesNotBreakDataSupport() {
        FullDim.reset();
        FullDim.connectSucceed = false;

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());

        assertEquals(1, FullDim.connectCalls);
        assertTrue("连接失败只少一条出口，不影响推数据", client.isSupported());
        assertTrue("开关走的是另外两条出口，仍然可用", client.canSetPresentation());
    }

    // ---------------- ③④ 两条出口的组合规则 ----------------
    @Test
    public void dimOutletAloneSucceeds() {
        FullDim.reset();
        FakeSupport.manager = null;              // 出口二：拿不到管理器 ⇒ 失败

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertTrue("出口一成功即整体成功", client.setPresentation(true));
        assertEquals(1, FullDim.presentationCalls.size());
    }

    @Test
    public void adaptOutletAloneSucceeds() {
        FullDim.reset();
        FullDim.presentationSucceed = false;     // 出口一：调用抛异常 ⇒ 失败

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertTrue("出口二成功即整体成功", client.setPresentation(true));
        assertEquals("出口二确实被拨了一次", 1, FakeNavManager.calls.size());
        assertEquals(Boolean.TRUE, FakeNavManager.calls.get(0));
    }

    @Test
    public void bothOutletsFailingMeansFalse() {
        FullDim.reset();
        FullDim.presentationSucceed = false;
        FakeSupport.manager = null;

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertFalse("两条出口都失败就必须返回 false", client.setPresentation(true));
    }

    @Test
    public void oneFailingOutletDoesNotStopTheOther() {
        FullDim.reset();
        FullDim.presentationSucceed = false;     // 出口一抛异常

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        client.setPresentation(true);

        // 出口一失败之后，出口二仍然被调用了 —— 逐出口各自兜底，不是 try 住整段
        assertEquals(1, FakeNavManager.calls.size());
    }

    /** 出口二里 {@code updateNavigationAppState} 自己抛异常：第二层失败也要兜住。 */
    @Test
    public void adaptManagerThrowingIsSwallowed() {
        FullDim.reset();
        FullDim.presentationSucceed = false;
        FakeNavManager.succeed = false;

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertFalse(client.setPresentation(true));
    }

    // ---------------- ⑤ 短路 ----------------

    /**
     * 「本来就没开 → 关」直接成功，且<b>一次调用都不发</b>。
     *
     * <p>参考实现里的短路写法是 {@code if (!on && !active) return true;}。
     * 短路不做的意义：车上熄火重启后进程是新的，用户按一下「关」，不该为此去拨一次
     * 可能失败的 binder。
     */
    @Test
    public void stoppingWhatWasNeverStartedShortCircuits() {
        FullDim.reset();
        FullDim.presentationSucceed = false;     // 真去拨就会失败
        FakeSupport.manager = null;

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertTrue("本来没开，关也算成功", client.setPresentation(false));
        assertTrue("短路时一次出口都不许调", FullDim.presentationCalls.isEmpty());
        assertTrue(FakeNavManager.calls.isEmpty());
    }

    /**
     * 开成功之后「关」不再短路：必须真的拨回去。
     */
    @Test
    public void stoppingAfterARealStartDoesCallTheOutlets() {
        FullDim.reset();

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertTrue(client.setPresentation(true));
        int afterOpen = FullDim.presentationCalls.size();

        assertTrue(client.setPresentation(false));
        assertEquals("开成功后再关必须真拨", afterOpen + 1, FullDim.presentationCalls.size());
        assertEquals(Boolean.FALSE,
                FullDim.presentationCalls.get(FullDim.presentationCalls.size() - 1)[3]);
    }

    /**
     * 开失败之后仍然不许短路：那次「开」没做成，所以「关」还是要走真实出口。
     *
     * <p>这条防的是「失败也把 active 置真」这类实现——那会让后续的「关」基于假状态短路。
     */
    @Test
    public void failedStartDoesNotMakeALaterStopShortCircuit() {
        FullDim.reset();
        FullDim.presentationSucceed = false;
        FakeSupport.manager = null;

        DimCastClient client = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertFalse(client.setPresentation(true));
        assertEquals("那次『开』真的拨过一次（只是失败了）", 1, FullDim.presentationCalls.size());

        // 关：active 仍是 false ⇒ 短路成 true，因此不新增调用
        assertTrue(client.setPresentation(false));
        assertEquals("失败的开不该留下 active=true，所以这次关走的是短路",
                1, FullDim.presentationCalls.size());
    }

    // ---------------- ⑥ 两个判据互相独立 ----------------

    /**
     * {@code canSetPresentation()} 与 {@code isSupported()} 的各种真假组合。
     *
     * <p>四个组合里本环境能造出三个，逐个断言——尤其「能开不能推」这一格：
     * 它证明两个判据不是同一个东西的两种写法。
     */
    @Test
    public void canSetAndIsSupportedAreIndependent() {
        // ① 能推 + 能开
        FullDim.reset();
        DimCastClient both = client(FullDim.class.getName(), FakeSupport.class.getName(),
                FakeNaviInteraction.class.getName());
        assertTrue(both.isSupported());
        assertTrue(both.canSetPresentation());

        // ② 能开 + 不能推（getNaviInteraction 拿不到）
        FullDim.reset();
        DimCastClient switchOnly = client(AdaptOnlyDim.class.getName(),
                FakeSupport.class.getName(), FakeNaviInteraction.class.getName());
        assertFalse("推不了数据", switchOnly.isSupported());
        assertTrue("但能开关", switchOnly.canSetPresentation());

        // ③ 都不能：入口类不存在 ⇒ 连 {@code DimInteraction} 实例都拿不到，出口一没有；
        //    出口二类也不存在 ⇒ 两条腿都没有
        DimCastClient neither = new DimCastClient(null, "com.absent.DimInteraction",
                FakeNaviInteraction.class.getName(), FakePresentationInfo.class.getName(),
                FakeLaneInfo.class.getName(), "com.absent.DimSupportManager");
        assertFalse(neither.isSupported());
        assertFalse(neither.canSetPresentation());
    }

    /**
     * 出口二类不存在 + 出口一方法不存在 ⇒ 开关能力为 false，但推数据仍可为真。
     *
     * <p>这是「只读客户端」的形态：能往仪表推数据，却拨不动画面。
     */
    @Test
    public void readonlyClientCanStillPushButCannotSwitch() {
        DimCastClient client = client(NaviOnlyDim.class.getName(),
                "com.absent.DimSupportManager", FakeNaviInteraction.class.getName());

        assertTrue(client.isSupported());
        assertFalse("两条出口都没有，不许说能开关", client.canSetPresentation());
        assertFalse("拨不动时必须如实返回 false", client.setPresentation(true));
    }

    /** 只提供 {@code getNaviInteraction} 的假 DimInteraction：连 {@code connect()} 都没有。 */
    public static final class NaviOnlyDim {
        public static NaviOnlyDim create(android.content.Context context) {
            return new NaviOnlyDim();
        }

        public Object getNaviInteraction() {
            return new FakeNaviSurface();
        }
    }

    /** 载体接口占位（本测试不关心载体内容，只为让构造器能传类名）。 */
    public interface FakePresentationInfo {
    }

    /** 车道载体接口占位。 */
    public interface FakeLaneInfo {
    }

    // ---------------- 辅助 ----------------

    private static DimCastClient client(String dimName, String supportName, String naviName) {
        return new DimCastClient(null, dimName, naviName,
                FakePresentationInfo.class.getName(), FakeLaneInfo.class.getName(), supportName);
    }
}
