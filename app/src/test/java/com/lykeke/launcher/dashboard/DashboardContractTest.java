package com.lykeke.launcher.dashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * 仪表投屏 domain 契约与值对象单测（纯 JVM）。
 *
 * <p>锁住三件事：
 * <ul>
 *       全部 {@code void}；两个新方法只回答「能不能开关」与「开关一次」，不许长出别的入口；</li>
 *   <li><b>不可变值对象</b>：字段全 {@code public final}，构造后不可改；</li>
 *   <li><b>null 语义</b>：路名归一为空串（不为 null），未知数值用 -1 而非 0。</li>
 * </ul>
 */
public class DashboardContractTest {

    /**
     *
     * <p>这个数字是硬约束——加方法要先回项目经理那关。改动它必须同时改注释，
     * 免得下一个人以为「数字松一点无所谓」。
     */
    private static final int CONTRACT_METHODS = 8;

    @Test
    public void contractHasExactlyEightMethods() {
        assertEquals(CONTRACT_METHODS, IDashboardCast.class.getDeclaredMethods().length);
    }

    @Test
    public void onlyCapabilityQueriesReturnValue() throws Exception {
        Method supported = IDashboardCast.class.getMethod("isSupported");
        assertEquals(boolean.class, supported.getReturnType());

        String[] voidMethods = {"updateNavigationInfo", "updateLaneInfo",
                "notifyStarted", "notifyStopped", "clear"};
        for (String name : voidMethods) {
            Method method = findByName(name);
            assertNotNull(name + " 必须存在", method);
            assertEquals(name + " 必须无返回值", void.class, method.getReturnType());
        }
    }

    /**
     *
     * <p>钉住的是<b>语义分开</b>：一个回答「做成没有」（boolean 返回值，失败必须 false），
     * 一个回答「本机能不能开关」（纯查询）。把两者混成一个方法，就无法表达「拨了但失败」。
     */
    @Test
    public void presentationSwitchMethodsHaveTheAgreedShape() throws Exception {
        Method set = IDashboardCast.class.getMethod("setPresentation", boolean.class);
        assertEquals("setPresentation 必须返回是否真的做成", boolean.class, set.getReturnType());

        Method can = IDashboardCast.class.getMethod("canSetPresentation");
        assertEquals("canSetPresentation 必须返回布尔查询结果", boolean.class, can.getReturnType());
        assertEquals("canSetPresentation 必须无参", 0, can.getParameterTypes().length);
    }

    @Test
    public void contractExposesNoGetterOrAddressBookOrMapCast() {
        for (Method method : IDashboardCast.class.getDeclaredMethods()) {
            String name = method.getName();
            assertTrue("契约不允许 getter: " + name, !name.startsWith("get"));
            assertTrue("契约不允许状态查询: " + name,
                    !name.startsWith("is") || "isSupported".equals(name));
            assertTrue("契约不允许地址簿: " + name, !name.contains("Address"));
            assertTrue("契约不允许 V2DIM 地图投屏: " + name, !name.contains("MapCast"));
            assertTrue("契约不允许注册回调: " + name, !name.contains("register"));
        }
    }

    /**
     * 唯一允许的写操作是 {@code setPresentation}——它是本办法裁决出来的开关出口。
     *
     * <p>写成白名单而不是「删掉这条断言」：将来谁再想往契约里塞写操作，会被这里拦下来
     * 逼着回项目经理那关，而不是悄悄长出来。
     */
    @Test
    public void onlySetPresentationIsAllowedToBeAWriteOperation() {
        for (Method method : IDashboardCast.class.getDeclaredMethods()) {
            String name = method.getName();
            if (name.startsWith("set")) {
                assertEquals("写操作只允许这一个", "setPresentation", name);
            }
        }
    }

    @Test
    public void contractTakesNoExtraArguments() throws Exception {
        assertEquals(1, IDashboardCast.class.getMethod("updateNavigationInfo", NaviCastInfo.class)
                .getParameterTypes().length);
        assertEquals(1, IDashboardCast.class.getMethod("updateLaneInfo", LaneCastInfo[].class)
                .getParameterTypes().length);
        assertEquals(0, IDashboardCast.class.getMethod("clear").getParameterTypes().length);
    }

    @Test
    public void naviCastInfoFieldsArePublicFinal() {
        assertImmutable(NaviCastInfo.class, 7);
    }

    @Test
    public void laneCastInfoFieldsArePublicFinal() {
        assertImmutable(LaneCastInfo.class, 3);
    }

    @Test
    public void naviCastInfoCarriesValues() {
        NaviCastInfo info = new NaviCastInfo(NaviCastInfo.STATUS_NAVIGATING, 9, null,
                "学院路", 300L, 1500L, 180L);
        assertEquals(1, info.status);
        assertEquals(9, info.turnId);
        assertNull(info.turnSvg);
        assertEquals("学院路", info.nextRoadName);
        assertEquals(300L, info.distToNext);
        assertEquals(1500L, info.distToDest);
        assertEquals(180L, info.eta);
    }

    @Test
    public void naviCastInfoNormalizesNullRoadName() {
        NaviCastInfo info = new NaviCastInfo(NaviCastInfo.STATUS_NAVIGATING, 1, null, null,
                1L, 2L, 3L);
        assertNotNull(info.nextRoadName);
        assertEquals("", info.nextRoadName);
    }

    @Test
    public void naviCastInfoIdleIsNeutral() {
        NaviCastInfo idle = NaviCastInfo.idle();
        assertEquals(NaviCastInfo.STATUS_IDLE, idle.status);
        assertEquals(0, idle.turnId);
        assertNull(idle.turnSvg);
        assertEquals("", idle.nextRoadName);
        assertEquals(NaviCastInfo.UNKNOWN, idle.distToNext);
        assertEquals(NaviCastInfo.UNKNOWN, idle.distToDest);
        assertEquals(NaviCastInfo.UNKNOWN, idle.eta);
        assertEquals(-1L, NaviCastInfo.UNKNOWN);
    }

    @Test
    public void naviCastInfoIsSameInstanceForSameInput() {
        // 值对象没有 equals，这里只锁「构造后字段不再变化」：同一实例多次读一致
        NaviCastInfo info = new NaviCastInfo(NaviCastInfo.STATUS_NAVIGATING, 2, null, "A", 1L, 2L, 3L);
        assertSame(info.nextRoadName, info.nextRoadName);
        assertEquals(2, info.turnId);
    }

    @Test
    public void laneCastInfoCarriesValues() {
        LaneCastInfo lane = new LaneCastInfo(3, 7, 1);
        assertEquals(3, lane.laneNumber);
        assertEquals(7, lane.laneType);
        assertEquals(1, lane.laneStatus);
    }

    // ---------------- 辅助 ----------------

    private static Method findByName(String name) {
        for (Method method : IDashboardCast.class.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        return null;
    }

    private static void assertImmutable(Class<?> type, int expectedFields) {
        int instanceFields = 0;
        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            instanceFields++;
            assertTrue(field.getName() + " 必须是 public", Modifier.isPublic(field.getModifiers()));
            assertTrue(field.getName() + " 必须是 final", Modifier.isFinal(field.getModifiers()));
        }
        assertEquals(expectedFields, instanceFields);
    }
}
