package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * 球与桌宠共用一个服务，Android 6+ 新装默认没有「显示在其他应用上层」，
 * 服务静默自杀。判据必须能把三档分开，否则界面会一边显示「已开启」
 * 一边屏上什么都没有。
 */
public class FloatBallAccessTest {

    // ---------------- 1. 三档判定 ----------------

    @Test
    public void noPermissionAndEnabledIsBlocked() {
        assertEquals("开着但没授权 = 球画不出来，必须给出路",
                FloatBallAccess.MODE_BLOCKED, FloatBallAccess.modeOf(false, true));
    }

    @Test
    public void permissionAndEnabledIsOn() {
        assertEquals(FloatBallAccess.MODE_ON, FloatBallAccess.modeOf(true, true));
    }

    @Test
    public void userDisabledIsAlwaysOff() {
        assertEquals("用户显式关掉就是关掉，有授权也不催",
                FloatBallAccess.MODE_OFF, FloatBallAccess.modeOf(true, false));
        assertEquals(FloatBallAccess.MODE_OFF, FloatBallAccess.modeOf(false, false));
    }

    /**
     * 未授权必须优先于「开关开着」：两个条件同时成立时，用户真正看到的是「球不在屏上」，
     * 判成 ON 等于对他说谎。
     */
    @Test
    public void blockedWinsOverEnabled() {
        assertNotEquals(FloatBallAccess.MODE_ON, FloatBallAccess.modeOf(false, true));
    }

    /** 三档两两不同：任何两档撞值都会让界面文案对不上状态。 */
    @Test
    public void threeModesAreDistinct() {
        assertNotEquals(FloatBallAccess.MODE_BLOCKED, FloatBallAccess.MODE_ON);
        assertNotEquals(FloatBallAccess.MODE_BLOCKED, FloatBallAccess.MODE_OFF);
        assertNotEquals(FloatBallAccess.MODE_ON, FloatBallAccess.MODE_OFF);
    }

    // ---------------- 2. 文案三档各自不同 ----------------

    /** 按钮动词必须跟着档走：未授权是「去授权」，开着是「关闭」，关着是「打开」。 */
    @Test
    public void actionLabelFollowsTheMode() {
        int grant = FloatBallAccess.actionLabelRes(FloatBallAccess.MODE_BLOCKED);
        int off = FloatBallAccess.actionLabelRes(FloatBallAccess.MODE_ON);
        int on = FloatBallAccess.actionLabelRes(FloatBallAccess.MODE_OFF);
        assertTrue("未授权那一档必须有动作文案", grant != 0);
        assertTrue(on != 0);
        assertTrue(off != 0);
        assertNotEquals("「去授权」与「关闭」不能是同一句", grant, off);
        assertNotEquals("「关闭」与「打开」不能是同一句", off, on);
        assertNotEquals(grant, on);
    }

    /** 越界的档位按「关着」处理：不给崩、不给空文案。 */
    @Test
    public void unknownModeFallsBackToTheCloseBranch() {
        int on = FloatBallAccess.actionLabelRes(FloatBallAccess.MODE_OFF);
        assertEquals(on, FloatBallAccess.actionLabelRes(99));
        assertEquals(on, FloatBallAccess.actionLabelRes(-1));
    }

    /**
     * 未授权那一档的状态行分两种：本机有授权页 → 让用户点按钮；
     * 固件裁掉了 → 直接给手动路径。给死按钮比不给按钮更糟。
     */
    @Test
    public void blockedStateTextDependsOnWhetherThePageExists() {
        int withPage = FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_BLOCKED, true);
        int noPage = FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_BLOCKED, false);
        assertTrue(withPage != 0);
        assertTrue(noPage != 0);
        assertNotEquals("「去授权」与「手动路径」必须是两句不同的话", withPage, noPage);
    }

    /** 有授权 / 关着那两档不看授权页在不在——那句状态与页面无关。 */
    @Test
    public void onAndOffStatesIgnoreThePageAvailability() {
        assertEquals(FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_ON, true),
                FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_ON, false));
        assertEquals(FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_OFF, true),
                FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_OFF, false));
    }

    /** 三档状态行两两不同：用户靠这一行判断「球为什么不在」。 */
    @Test
    public void stateTextsAreDistinctPerMode() {
        int on = FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_ON, true);
        int off = FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_OFF, true);
        int blocked = FloatBallAccess.stateLabelRes(FloatBallAccess.MODE_BLOCKED, true);
        assertNotEquals(on, off);
        assertNotEquals(on, blocked);
        assertNotEquals(off, blocked);
    }

    // ---------------- 3. 提示文案 ----------------

    /** 提示只在「未授权」那一档给出那句话；其余档位拿到的是「已开启」而不是警告。 */
    @Test
    public void hintTextIsOnlyForTheBlockedMode() {
        int blocked = FloatBallAccess.hintMessageRes(FloatBallAccess.MODE_BLOCKED);
        assertTrue(blocked != 0);
        assertNotEquals("有授权时不该再喊「需要权限」",
                blocked, FloatBallAccess.hintMessageRes(FloatBallAccess.MODE_ON));
    }

    /** 类必须无状态：全部静态方法，没有任何实例字段（判定可在纯 JVM 里逐档验）。 */
    @Test
    public void judgeIsStateless() {
        assertEquals("工具类不该可实例化", 1, FloatBallAccess.class.getDeclaredConstructors().length);
        assertTrue(java.lang.reflect.Modifier.isPrivate(
                FloatBallAccess.class.getDeclaredConstructors()[0].getModifiers()));
    }
}
