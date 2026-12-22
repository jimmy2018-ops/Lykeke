package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.dashboard.LaneCastInfo;
import com.lykeke.launcher.dashboard.NaviCastInfo;

import org.junit.Test;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 仪表投屏反射封装单测（纯 JVM，不加载任何 {@code com.ecarx.*}）。
 *
 * <p>类名可注入：测试里在本包内伪造一套 {@code DimInteraction} / {@code INaviInteraction}
 * 形态的类，用<b>与生产完全相同的反射代码</b>走一遍，锁住五条：
 * <ul>
 *   <li><b>入口降级</b>：{@code create()} 返回 null、{@code getNaviInteraction()} 返回 null、
 *       类不存在 → {@code isSupported() == false}，所有 updateXxx 静默返回、不崩；</li>
 *   <li><b>方法集差异</b>：固件缺某个方法时只有该方法跳过，其它方法照常调用；</li>
 *   <li><b>调用异常</b>：实现类抛 {@code SecurityException} 时被吞掉，不向调用方外抛；</li>
 *   <li><b>载体内容</b>：动态代理把值对象按 getter 名透给 Dim，未知 getter 返 null / 0 不 NPE；</li>
 *   <li><b>车道语义</b>：null / 空数组都推 null（= 清空车道）。</li>
 * </ul>
 */
public class DimCastClientTest {

    /** 假导航交互接口：生产代码只在这个公开接口类上查方法。 */
    public interface FakeNaviInteraction {
        void updateNavigationInfo(INavigationInfo info);

        void updateLaneInfo(ILaneInfo[] lanes);

        void notifyTurnByTurnStarted();

        void notifyTurnByTurnStopped();
    }

    /** 假载体接口：7 个有数据的 getter + 4 个必须兜底的空 getter。 */
    public interface INavigationInfo {
        int getNavigationStatus();

        int getNavigationTurnId();

        String getNavigationTurnSVG();

        String getNextGuidancePointName();

        long getDistanceToNextGuidancePoint();

        long getDistanceToDestination();

        long getETA();

        int getDrivingDirection();

        int getMuteState();

        Object getHighwayExitInfo();

        Object getLaneInfo();
    }

    /** 车道载体接口（调研只观察到 3 个 getter）。 */
    public interface ILaneInfo {
        int getLaneNumber();

        int getLaneBackIconId();

        Object getLaneBackIcon();
    }

    /** 假 DimInteraction：create 返回一个<b>实现</b> FakeNaviInteraction 的对象（与生产一致）。 */
    public static final class FakeDim implements FakeNaviInteraction {
        /** 单线程测试内预置，构造客户端时同步读取。 */
        static Object navi;

        public static FakeDim create(android.content.Context context) {
            return new FakeDim();
        }

        public Object getNaviInteraction() {
            return navi;
        }

        @Override
        public void updateNavigationInfo(INavigationInfo info) {
            delegate().updateNavigationInfo(info);
        }

        @Override
        public void updateLaneInfo(ILaneInfo[] lanes) {
            delegate().updateLaneInfo(lanes);
        }

        @Override
        public void notifyTurnByTurnStarted() {
            delegate().notifyTurnByTurnStarted();
        }

        @Override
        public void notifyTurnByTurnStopped() {
            delegate().notifyTurnByTurnStopped();
        }

        private static FakeNaviInteraction delegate() {
            return (FakeNaviInteraction) navi;
        }
    }

    /** 假 DimInteraction：create 返回 null（无 DIM_MESSAGING 权限时的常态）。 */
    public static final class NullCreateDim {
        public static NullCreateDim create(android.content.Context context) {
            return null;
        }

        public Object getNaviInteraction() {
            return null;
        }
    }

    /** 假 DimInteraction：create 成功但 getNaviInteraction 返回 null。 */
    public static final class NullNaviDim {
        public static NullNaviDim create(android.content.Context context) {
            return new NullNaviDim();
        }

        public Object getNaviInteraction() {
            return null;
        }
    }

    /**
     * 记录调用参数的实现；可配置「抛异常」。
     *
     * <p>同时实现 {@link FakeNaviInteraction} 与 {@link SlimNavi}：后者是「固件缺
     * updateLaneInfo」的形态，反射按 SlimNavi 查方法时要能落到同一实例上。
     */
    private static final class Recorder implements FakeNaviInteraction, SlimNavi {
        final List<String> calls = new ArrayList<String>();
        Object lastInfo;
        Object lastLanes;
        RuntimeException failure;

        @Override
        public void updateNavigationInfo(INavigationInfo info) {
            failIfAsked();
            lastInfo = info;
            calls.add("updateNavigationInfo");
        }

        @Override
        public void updateLaneInfo(ILaneInfo[] lanes) {
            failIfAsked();
            lastLanes = lanes;
            calls.add("updateLaneInfo");
        }

        @Override
        public void notifyTurnByTurnStarted() {
            failIfAsked();
            calls.add("notifyTurnByTurnStarted");
        }

        @Override
        public void notifyTurnByTurnStopped() {
            failIfAsked();
            calls.add("notifyTurnByTurnStopped");
        }

        private void failIfAsked() {
            if (failure != null) {
                throw failure;
            }
        }
    }

    // ---------------- 入口降级 ----------------

    @Test
    public void missingClassesDegradeToUnsupported() {
        DimCastClient client = client("com.absent.DimInteraction", FakeNaviInteraction.class.getName());
        assertFalse(client.isSupported());
    }

    @Test
    public void createReturningNullDegradesToUnsupported() {
        DimCastClient client = client(NullCreateDim.class.getName(), FakeNaviInteraction.class.getName());
        assertFalse(client.isSupported());
    }

    @Test
    public void getNaviInteractionReturningNullDegradesToUnsupported() {
        DimCastClient client = client(NullNaviDim.class.getName(), FakeNaviInteraction.class.getName());
        assertFalse(client.isSupported());
    }

    @Test
    public void unsupportedClientIgnoresEveryUpdate() {
        DimCastClient client = client("com.absent.DimInteraction", FakeNaviInteraction.class.getName());
        // 全部方法都必须静默返回：不抛、不 NPE
        client.updateNavigationInfo(new NaviCastInfo(1, 1, null, "A", 1L, 2L, 3L));
        client.updateNavigationInfo(null);
        client.updateLaneInfo(new LaneCastInfo[]{new LaneCastInfo(1, 1, 0)});
        client.updateLaneInfo(null);
        client.notifyStarted();
        client.notifyStopped();
        client.clear();
        assertFalse(client.isSupported());
    }

    @Test
    public void connectSuccessEnablesClient() {
        assertTrue(newClient(new Recorder()).isSupported());
    }

    // ---------------- 载体内容 ----------------

    @Test
    public void updateNavigationInfoPassesProxyCarryingValues() throws Exception {
        Recorder recorder = new Recorder();
        newClient(recorder).updateNavigationInfo(new NaviCastInfo(
                NaviCastInfo.STATUS_NAVIGATING, 9, null, "学院路", 300L, 1500L, 180L));

        assertEquals(1, recorder.calls.size());
        assertEquals("updateNavigationInfo", recorder.calls.get(0));
        assertEquals(1, intOf(recorder.lastInfo, "getNavigationStatus"));
        assertEquals(9, intOf(recorder.lastInfo, "getNavigationTurnId"));
        assertNull(recorder.lastInfo.getClass().getInterfaces()[0]
                .getMethod("getNavigationTurnSVG").invoke(recorder.lastInfo));
        assertEquals("学院路", recorder.lastInfo.getClass().getInterfaces()[0]
                .getMethod("getNextGuidancePointName").invoke(recorder.lastInfo));
        assertEquals(300L, longOf(recorder.lastInfo, "getDistanceToNextGuidancePoint"));
        assertEquals(1500L, longOf(recorder.lastInfo, "getDistanceToDestination"));
        assertEquals(180L, longOf(recorder.lastInfo, "getETA"));
    }

    @Test
    public void unknownGettersFallBackToDefaults() throws Exception {
        Recorder recorder = new Recorder();
        newClient(recorder).updateNavigationInfo(NaviCastInfo.idle());

        // 方向 / 静音没有数据来源：返 0，不编造
        assertEquals(0, intOf(recorder.lastInfo, "getDrivingDirection"));
        assertEquals(0, intOf(recorder.lastInfo, "getMuteState"));
        // 引用类型 getter 返 null：本工程没有高速出口 / 车道整包数据
        Class<?> infoInterface = recorder.lastInfo.getClass().getInterfaces()[0];
        assertNull(infoInterface.getMethod("getHighwayExitInfo").invoke(recorder.lastInfo));
        assertNull(infoInterface.getMethod("getLaneInfo").invoke(recorder.lastInfo));
    }

    @Test
    public void nullInfoIsTreatedAsIdlePacket() throws Exception {
        Recorder recorder = new Recorder();
        newClient(recorder).updateNavigationInfo(null);

        assertEquals(NaviCastInfo.STATUS_IDLE, intOf(recorder.lastInfo, "getNavigationStatus"));
        assertEquals("", recorder.lastInfo.getClass().getInterfaces()[0]
                .getMethod("getNextGuidancePointName").invoke(recorder.lastInfo));
    }

    // ---------------- 车道 ----------------

    @Test
    public void updateLaneInfoBuildsArrayWithLaneNumbers() throws Exception {
        Recorder recorder = new Recorder();
        newClient(recorder).updateLaneInfo(new LaneCastInfo[]{
                new LaneCastInfo(1, 4, 0), new LaneCastInfo(2, 4, 1)});

        Object lanes = recorder.lastLanes;
        assertTrue(lanes.getClass().isArray());
        assertEquals(2, Array.getLength(lanes));
        Object first = Array.get(lanes, 0);
        assertEquals(1, intOf(first, "getLaneNumber"));
        // 图标 id 属厂商资源，本工程造不出来，返 0 走缺省样式
        assertEquals(0, intOf(first, "getLaneBackIconId"));
        assertNull(first.getClass().getInterfaces()[0].getMethod("getLaneBackIcon").invoke(first));
    }

    @Test
    public void nullOrEmptyLanesClearTheLanes() {
        Recorder recorder = new Recorder();
        DimCastClient client = newClient(recorder);

        client.updateLaneInfo(null);
        assertNull(recorder.lastLanes);
        client.updateLaneInfo(new LaneCastInfo[0]);
        assertNull(recorder.lastLanes);
        assertEquals(2, recorder.calls.size());
    }

    // ---------------- 生命周期与清空 ----------------

    @Test
    public void clearPushesIdleThenClearsLanesThenStops() {
        Recorder recorder = new Recorder();
        newClient(recorder).clear();

        assertEquals(3, recorder.calls.size());
        assertEquals("updateNavigationInfo", recorder.calls.get(0));
        assertEquals("updateLaneInfo", recorder.calls.get(1));
        assertEquals("notifyTurnByTurnStopped", recorder.calls.get(2));
        assertNull(recorder.lastLanes);
    }

    @Test
    public void lifecycleNotificationsReachDim() {
        Recorder recorder = new Recorder();
        DimCastClient client = newClient(recorder);
        client.notifyStarted();
        client.notifyStopped();

        assertEquals("notifyTurnByTurnStarted", recorder.calls.get(0));
        assertEquals("notifyTurnByTurnStopped", recorder.calls.get(1));
    }

    // ---------------- 方法集差异与运行期异常 ----------------

    @Test
    public void missingMethodOnlySkipsThatMethod() {
        // 假接口去掉 updateLaneInfo：等价于固件没有这个方法
        Recorder recorder = new Recorder();
        DimCastClient client = client(FakeDim.class.getName(), SlimNavi.class.getName(), recorder);
        assertTrue(client.isSupported());

        client.updateLaneInfo(new LaneCastInfo[]{new LaneCastInfo(1, 1, 0)});
        client.notifyStarted();
        assertEquals(1, recorder.calls.size());
        assertEquals("notifyTurnByTurnStarted", recorder.calls.get(0));
    }

    @Test
    public void runtimeFailureIsSwallowed() {
        Recorder recorder = new Recorder();
        recorder.failure = new SecurityException("no permission");
        DimCastClient client = newClient(recorder);

        client.updateNavigationInfo(NaviCastInfo.idle());
        client.updateLaneInfo(new LaneCastInfo[]{new LaneCastInfo(1, 1, 0)});
        client.notifyStarted();
        client.notifyStopped();
        client.clear();
        // 失败只记日志，不改变能力判定，也不向调用方抛
        assertTrue(client.isSupported());
    }

    // ---------------- 辅助 ----------------

    /** 不带预置实现的客户端（用于验证入口降级）。 */
    private static DimCastClient client(String dimName, String naviName) {
        return new DimCastClient(null, dimName, naviName,
                INavigationInfo.class.getName(), ILaneInfo.class.getName());
    }

    /** 带预置实现的客户端：反射入口指向本测试内的假类，实现由 recorder 记录。 */
    private static DimCastClient client(String dimName, String naviName, Object navi) {
        FakeDim.navi = navi;
        return client(dimName, naviName);
    }

    /** 连接成功、调用落到 recorder 的客户端。 */
    private static DimCastClient newClient(Recorder recorder) {
        return client(FakeDim.class.getName(), FakeNaviInteraction.class.getName(), recorder);
    }

    private static int intOf(Object target, String getter) throws Exception {
        Method method = target.getClass().getInterfaces()[0].getMethod(getter);
        return ((Number) method.invoke(target)).intValue();
    }

    private static long longOf(Object target, String getter) throws Exception {
        Method method = target.getClass().getInterfaces()[0].getMethod(getter);
        return ((Number) method.invoke(target)).longValue();
    }

    /** 只保留 3 个方法的导航交互接口（缺 updateLaneInfo）。 */
    public interface SlimNavi {
        void updateNavigationInfo(INavigationInfo info);

        void notifyTurnByTurnStarted();

        void notifyTurnByTurnStopped();
    }
}
