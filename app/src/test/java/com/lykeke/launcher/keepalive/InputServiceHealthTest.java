package com.lykeke.launcher.keepalive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>测的是「不是默认桌面时该收手」</b>：这一条是差距表 #155 的核心缺口——
 * 保活编排原来一路假设自己是默认桌面，用户没设成默认桌面时照样拉常驻服务、
 * 照样排自检闹钟，换来的只是一颗天天亮着却什么也没保住的通知。
 * 四条组合（默认桌面 × 用户开关）全部在这里逐条断言。
 */
public class InputServiceHealthTest {

    // ---------------- 1. 开机自启编排 ----------------

    /** 只有「是默认桌面 + 用户开着」才做开机自启那套编排。 */
    @Test
    public void keepAliveNeedsBothDefaultHomeAndUserSwitch() {
        assertTrue(InputServiceHealth.shouldKeepAlive(true, true));
        assertFalse("不是默认桌面：系统开机根本不会拉本应用", InputServiceHealth.shouldKeepAlive(false, true));
        assertFalse("用户关掉了：开关优先", InputServiceHealth.shouldKeepAlive(true, false));
        assertFalse(InputServiceHealth.shouldKeepAlive(false, false));
    }

    /** 常驻服务只看用户开关（不是默认桌面时用户仍可能想要悬浮球 / Dock）。 */
    @Test
    public void residentServiceFollowsUserSwitchOnly() {
        assertTrue(InputServiceHealth.shouldStartResident(true));
        assertFalse(InputServiceHealth.shouldStartResident(false));
    }

    // ---------------- 2. 服务状态折算 ----------------

    /** 授权 + 已连上 = 健康。 */
    @Test
    public void authorizedAndConnectedIsHealthy() {
        assertEquals(InputServiceHealth.HEALTHY, InputServiceHealth.stateOf(true, true));
    }

    /** 授权了但还没连上 = 等待绑定（不是失败）。 */
    @Test
    public void authorizedButDisconnectedIsPending() {
        assertEquals(InputServiceHealth.PENDING, InputServiceHealth.stateOf(true, false));
    }

    /** 没授权：无论连没连上都是「没授权」（连上但没授权在平台上不存在，按最坏算）。 */
    @Test
    public void unauthorizedIsNotAuthorized() {
        assertEquals(InputServiceHealth.NOT_AUTHORIZED, InputServiceHealth.stateOf(false, false));
        assertEquals(InputServiceHealth.NOT_AUTHORIZED, InputServiceHealth.stateOf(false, true));
    }

    // ---------------- 3. 汇总 ----------------

    /** 全部健康才算健康。 */
    @Test
    public void allHealthyIsRequired() {
        assertTrue(InputServiceHealth.inputServicesHealthy(new int[]{InputServiceHealth.HEALTHY,
                InputServiceHealth.HEALTHY}));
        assertFalse(InputServiceHealth.inputServicesHealthy(new int[]{InputServiceHealth.HEALTHY,
                InputServiceHealth.PENDING}));
    }

    /** 空表不算健康（没有健康的对象，别报绿）。 */
    @Test
    public void emptyIsNotHealthy() {
        assertFalse(InputServiceHealth.inputServicesHealthy(null));
        assertFalse(InputServiceHealth.inputServicesHealthy(new int[0]));
    }

    /** 最差档：未知排在最后（不知道不等于坏，但也不能算健康）。 */
    @Test
    public void worstOfPicksTheMostSevereState() {
        assertEquals(InputServiceHealth.HEALTHY, InputServiceHealth.worstOf(
                new int[]{InputServiceHealth.HEALTHY, InputServiceHealth.HEALTHY}));
        assertEquals(InputServiceHealth.PENDING, InputServiceHealth.worstOf(
                new int[]{InputServiceHealth.HEALTHY, InputServiceHealth.PENDING}));
        assertEquals(InputServiceHealth.NOT_AUTHORIZED, InputServiceHealth.worstOf(
                new int[]{InputServiceHealth.PENDING, InputServiceHealth.NOT_AUTHORIZED}));
        assertEquals(InputServiceHealth.UNKNOWN, InputServiceHealth.worstOf(
                new int[]{InputServiceHealth.NOT_AUTHORIZED, InputServiceHealth.UNKNOWN}));
    }

    /** 空表 / null 视为未知。 */
    @Test
    public void worstOfEmptyIsUnknown() {
        assertEquals(InputServiceHealth.UNKNOWN, InputServiceHealth.worstOf(null));
        assertEquals(InputServiceHealth.UNKNOWN, InputServiceHealth.worstOf(new int[0]));
    }

    /** 非法状态码按未知处理。 */
    @Test
    public void invalidStateCodesAreUnknown() {
        assertEquals(InputServiceHealth.UNKNOWN, InputServiceHealth.worstOf(new int[]{99}));
        assertFalse(InputServiceHealth.inputServicesHealthy(new int[]{99}));
    }

    // ---------------- 4. 复检节拍 ----------------

    /** 健康时 5 分钟复检，不健康时 1 分钟（坏掉的东西要尽快被发现）。 */
    @Test
    public void checkIntervalDependsOnHealth() {
        assertEquals(InputServiceHealth.HEALTHY_INTERVAL_MS,
                InputServiceHealth.nextCheckDelayMs(true));
        assertEquals(InputServiceHealth.UNHEALTHY_INTERVAL_MS,
                InputServiceHealth.nextCheckDelayMs(false));
        assertTrue("不健康的复检必须更频繁",
                InputServiceHealth.UNHEALTHY_INTERVAL_MS < InputServiceHealth.HEALTHY_INTERVAL_MS);
    }

    // ---------------- 5. 文案 ----------------

    /** 四档各有一句人话，互不相同。 */
    @Test
    public void describeIsDistinctPerState() {
        String healthy = InputServiceHealth.describe(InputServiceHealth.HEALTHY);
        String pending = InputServiceHealth.describe(InputServiceHealth.PENDING);
        String unauthorized = InputServiceHealth.describe(InputServiceHealth.NOT_AUTHORIZED);
        String unknown = InputServiceHealth.describe(InputServiceHealth.UNKNOWN);
        assertFalse(healthy.isEmpty());
        assertFalse(healthy.equals(pending));
        assertFalse(pending.equals(unauthorized));
        assertFalse(unauthorized.equals(unknown));
    }

    /** 非法状态码的文案与「判不出来」同档。 */
    @Test
    public void invalidStateDescribesAsUnknown() {
        assertEquals(InputServiceHealth.describe(InputServiceHealth.UNKNOWN),
                InputServiceHealth.describe(1234));
    }
}
