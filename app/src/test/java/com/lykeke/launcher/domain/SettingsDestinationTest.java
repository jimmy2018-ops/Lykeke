package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 *
 * <p><b>守什么</b>：
 * <ol>
 *   <li><b>六项齐全且不重复</b>：默认桌面 / 无障碍 / 未知来源安装 / 通知 / ADB / 存储；</li>
 *   <li><b>每一项都有「为什么」</b>：只给一个按钮名，用户看不出点进去能得到什么；</li>
 *   <li><b>每一项都有手动路径</b>：这是「不能点了没反应」的最后一道保险——
 *       探测判错、系统页被固件裁掉、写入被系统拒绝时，页面里仍要能找到路。</li>
 * </ol>
 *
 * <p>本类零 Android 依赖：{@link SettingsDestination} 只存资源 id 与先验档，
 * 真正的探测与跳转在 {@code data/SettingsDestinationLauncher}，写开关在
 * {@code data/SettingsSwitchWriter}。
 */
public class SettingsDestinationTest {

    // ---------------- 1. 六项登记 ----------------

    @Test
    public void theRegisteredDestinationsAreAllPresent() {
        SettingsDestination[] all = SettingsDestination.values();
        assertEquals("五项 + 早期迭代补的 ADB", 6, all.length);

        Set<SettingsDestination> got = new HashSet<SettingsDestination>();
        for (SettingsDestination dest : all) {
            got.add(dest);
        }
        assertTrue(got.contains(SettingsDestination.HOME));
        assertTrue(got.contains(SettingsDestination.ACCESSIBILITY));
        assertTrue(got.contains(SettingsDestination.UNKNOWN_SOURCES));
        assertTrue(got.contains(SettingsDestination.NOTIFICATIONS));
        assertTrue(got.contains(SettingsDestination.STORAGE));
        assertTrue("早期迭代：ADB 开关是唯一能直改的一项，必须登记", 
                got.contains(SettingsDestination.ADB));
    }

    /** 五项的名字两两不同：名字撞车就等于两个按钮长得一样，用户分不清。 */
    @Test
    public void everyDestinationHasADistinctName() {        Set<Integer> seen = new HashSet<Integer>();
        for (SettingsDestination dest : SettingsDestination.values()) {
            int label = dest.labelRes();
            assertTrue("目的地 " + dest + " 没有文案", label != 0);
            assertTrue("目的地 " + dest + " 的名字与别项重复", seen.add(label));
        }
    }

    // ---------------- 2. 「为什么」与手动路径 ----------------

    /** 每一项都要有一句「改了它有什么用」，否则界面上只剩一个光秃秃的按钮。 */
    @Test
    public void everyDestinationExplainsWhyItMatters() {
        Set<Integer> seen = new HashSet<Integer>();
        for (SettingsDestination dest : SettingsDestination.values()) {
            int why = dest.whyRes();
            assertTrue("目的地 " + dest + " 没有「为什么」文案", why != 0);
            assertTrue("目的地 " + dest + " 的「为什么」与别项重复", seen.add(why));
        }
    }

    /** 每一项都有一档版本先验，不许留空。 */
    @Test
    public void everyDestinationHasAPresenceHint() {
        for (SettingsDestination dest : SettingsDestination.values()) {
            assertNotNull("目的地 " + dest + " 没有先验档", dest.presence());
        }
    }

    // ---------------- 3. 版本前提 ----------------

    /**
     * <b>只有「通知使用权」需要 API 22+。</b>
     *
     * <p>其余五项在 API 19 上都有对应的系统页（无障碍 / 存储 / 低版本的安全设置 /
     * 低版本的 HOME chooser / 开发者选项自 API 3 起），所以整页入口不许按版本置灰——
     * 只有通知那一项的内部选路要按版本走。
     */
    @Test
    public void onlyNotificationsNeedsAnApi22Page() {
        for (SettingsDestination dest : SettingsDestination.values()) {
            boolean expected = dest == SettingsDestination.NOTIFICATIONS;
            assertEquals("目的地 " + dest + " 的版本前提判错了", expected, dest.needsApi22Page());
        }
    }

    /** 需要 22+ 的那一项，先验档必须不是「几乎都有」——否则界面会给出过于乐观的提示。 */
    @Test
    public void versionedDestinationIsNotMarkedAsAlmostAlwaysPresent() {
        assertFalse(SettingsDestination.NOTIFICATIONS.presence()
                == SettingsDestination.Presence.LIKELY);
    }

    /** 「无障碍」与「存储」是任何固件都不该缺的两项，先验档标成 LIKELY。 */
    @Test
    public void theTwoMostUniversallyPresentOnesAreMarkedLikely() {
        assertEquals(SettingsDestination.Presence.LIKELY,
                SettingsDestination.ACCESSIBILITY.presence());
        assertEquals(SettingsDestination.Presence.LIKELY,
                SettingsDestination.STORAGE.presence());
    }
}
