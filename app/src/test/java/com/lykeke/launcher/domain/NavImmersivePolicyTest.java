package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 *
 * <p><b>为什么这些断言值得写</b>：这个串会被写进<b>系统级全局设置</b>。
 * 拼错一个字符，后果不是「功能不生效」，而是 {@code '*'} 与「一条都不命中」互换——
 * 前者是系统导航栏在所有应用里消失。所以每一条边界都钉死：
 * 空名单 / 两个包名 / 脏项 / 重复项 / 下标 / 与别块共存。
 */
public class NavImmersivePolicyTest {

    // ---------------- 1. 核心三种形态 ----------------

    @Test
    public void emptyListMeansEverywhere() {
        assertEquals("空名单 = 所有应用里都隐藏", "*",
                NavImmersivePolicy.valueOf((Set<String>) null));
        assertEquals("immersive.navigation=*",
                NavImmersivePolicy.NAVIGATION_MASK);
        assertEquals("immersive.navigation=*",
                NavImmersivePolicy.buildNavigationEntry(Collections.<String>emptySet()));
    }

    @Test
    public void twoPackagesAreJoinedByCommaWithoutSpaces() {
        Set<String> two = new LinkedHashSet<String>(Arrays.asList("com.navi", "com.video"));
        assertEquals("com.navi,com.video", NavImmersivePolicy.valueOf(two));
        assertEquals("immersive.navigation=com.navi,com.video",
                NavImmersivePolicy.buildNavigationEntry(two));
    }

    @Test
    public void orderIsNormalisedSoTheSameListAlwaysProducesTheSameBytes() {
        Set<String> a = new LinkedHashSet<String>(Arrays.asList("com.video", "com.navi"));
        Set<String> b = new LinkedHashSet<String>(Arrays.asList("com.navi", "com.video"));
        assertEquals("同一份名单两次拼出的字节必须完全相同，否则会白写一次闪存",
                NavImmersivePolicy.valueOf(a), NavImmersivePolicy.valueOf(b));
    }

    // ---------------- 2. 脏数据 ----------------

    @Test
    public void whitespaceAndBlankEntriesAreCleaned() {
        Set<String> dirty = new HashSet<String>(
                Arrays.asList("  com.navi  ", "", "   ", null, "com.video"));
        assertEquals("com.navi,com.video", NavImmersivePolicy.valueOf(dirty));
    }

    @Test
    public void duplicatesCollapse() {
        Set<String> dup = new LinkedHashSet<String>(
                Arrays.asList("com.navi", "com.navi ", " com.navi"));
        assertEquals("com.navi", NavImmersivePolicy.valueOf(dup));
    }

    @Test
    public void wildcardIsNotAValidPackageName() {
        assertFalse("'*' 不是包名：它的语义只允许由「名单为空」表达",
                NavImmersivePolicy.isPackageName("*"));
        assertEquals("名单里只有 '*' 时当作没命中，不许拼出全隐藏",
                "", NavImmersivePolicy.valueOf(Collections.singleton("*")));
    }

    @Test
    public void invalidPackageNamesAreDropped() {
        assertFalse(NavImmersivePolicy.isPackageName(null));
        assertFalse(NavImmersivePolicy.isPackageName(""));
        assertFalse(NavImmersivePolicy.isPackageName("com"));            // 没有点
        assertFalse(NavImmersivePolicy.isPackageName("com."));           // 尾点是点
        assertFalse(NavImmersivePolicy.isPackageName(".com"));           // 首点是点
        assertFalse(NavImmersivePolicy.isPackageName("com.导航"));        // 非 ASCII
        assertFalse(NavImmersivePolicy.isPackageName("com.a b"));        // 空格
        assertFalse(NavImmersivePolicy.isPackageName("com.a,b"));        // 逗号是分隔符
        assertFalse(NavImmersivePolicy.isPackageName("com.a:b"));        // 冒号是分隔符
        assertTrue(NavImmersivePolicy.isPackageName("com.navi"));
        assertTrue(NavImmersivePolicy.isPackageName("com.lucky_01.app"));
    }

    @Test
    public void dirtyOnlyListProducesNothingRatherThanHideEverywhere() {
        Set<String> dirtyOnly = new HashSet<String>(Arrays.asList("bad name", "*", ""));
        assertEquals("名单有内容但一条都不合法 → 空串（不要写这个键），"
                        + "绝不许退化成 '*'",
                "", NavImmersivePolicy.buildNavigationEntry(dirtyOnly));
    }

    @Test
    public void listIsClampedToTheSameCapAsThePicker() {
        Set<String> many = new LinkedHashSet<String>();
        for (int i = 0; i < 40; i++) {
            many.add("com.pkg" + (char) ('a' + i % 26) + ".app" + i);
        }
        assertEquals("超过上限要夹到 ForegroundYield.MAX_HIDDEN 条（长串在部分固件上会被截断）",
                ForegroundYield.MAX_HIDDEN, NavImmersivePolicy.clean(many).size());
        int commas = 0;
        String value = NavImmersivePolicy.valueOf(many);
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == ',') {
                commas++;
            }
        }
        assertEquals(ForegroundYield.MAX_HIDDEN - 1, commas);
    }

    // ---------------- 3. 与其他块共存 ----------------

    @Test
    public void ourEntryIsFoundEvenWhenOtherBlocksExist() {
        String policy = "immersive.status=com.navi:immersive.navigation=*:";
        assertEquals("*", NavImmersivePolicy.valueOf(policy, NavImmersivePolicy.KEY_NAVIGATION));
        assertEquals("com.navi",
                NavImmersivePolicy.valueOf(policy, NavImmersivePolicy.KEY_STATUS));
        assertNull("没有的键返回 null，不许猜成空串",
                NavImmersivePolicy.valueOf(policy, "immersive.none"));
    }

    @Test
    public void replacingOurEntryKeepsTheOtherBlocks() {
        String policy = "immersive.status=com.navi:immersive.navigation=com.old:";
        String next = NavImmersivePolicy.replaceInto(policy,
                NavImmersivePolicy.KEY_NAVIGATION, "com.new");
        assertEquals("别块必须原样留着——这个键可能还有别人在写",
                "immersive.status=com.navi:immersive.navigation=com.new:",
                next);
    }

    @Test
    public void removingOurEntryOnly() {
        String policy = "immersive.navigation=*:immersive.status=com.navi:";
        assertEquals("删我们那一条时别块一条都不许动",
                "immersive.status=com.navi:",
                NavImmersivePolicy.replaceInto(policy,
                        NavImmersivePolicy.KEY_NAVIGATION, null));
    }

    @Test
    public void removingTheLastEntryYieldsNullSoTheKeyIsDeletedNotBlanked() {
        assertNull("一条不剩时要删键（写 null），不能留一个空串在系统设置里",
                NavImmersivePolicy.replaceInto("immersive.navigation=*:",
                        NavImmersivePolicy.KEY_NAVIGATION, null));
        assertNull(NavImmersivePolicy.replaceInto(null,
                NavImmersivePolicy.KEY_NAVIGATION, null));
        assertEquals("原本就没有这个键、我们又要写 → 只有我们那一条",
                "immersive.navigation=*:",
                NavImmersivePolicy.replaceInto(null,
                        NavImmersivePolicy.KEY_NAVIGATION, "*"));
    }

    @Test
    public void everyWrittenBlockCarriesItsTerminator() {
        String written = NavImmersivePolicy.replaceInto(null,
                NavImmersivePolicy.KEY_NAVIGATION, NavImmersivePolicy.WILDCARD);
        assertEquals("写出去的每一块都要自带结尾冒号：部分解析器会跳过没有分隔符的末块",
                "immersive.navigation=*:", written);
    }

    @Test
    public void theStatusBarHalfCanBeAddedWithoutTouchingTheNavEntry() {
        String navOnly = NavImmersivePolicy.replaceInto(null,
                NavImmersivePolicy.KEY_NAVIGATION, NavImmersivePolicy.WILDCARD);
        String withStatus = NavImmersivePolicy.replaceInto(navOnly,
                NavImmersivePolicy.KEY_STATUS, "com.navi");
        assertEquals("本轮不写状态栏，但扩展点必须现成可用：再 replaceInto 一次即可",
                "immersive.navigation=*:immersive.status=com.navi:", withStatus);
        assertEquals("再写导航那一条也不能把状态栏那一条冲掉",
                "immersive.navigation=com.video:",
                NavImmersivePolicy.replaceInto(withStatus,
                        NavImmersivePolicy.KEY_NAVIGATION, "com.video")
                        .replace("immersive.status=com.navi:", ""));
    }

    @Test
    public void maskContainsReadsTheKeyNotTheWholeString() {
        assertTrue(NavImmersivePolicy.maskContains("immersive.navigation=*:",
                NavImmersivePolicy.KEY_NAVIGATION));
        assertTrue("别块在前也要认得出我们那一条",
                NavImmersivePolicy.maskContains(
                        "immersive.status=x:immersive.navigation=a,b:",
                        NavImmersivePolicy.KEY_NAVIGATION));
        assertFalse(NavImmersivePolicy.maskContains(null,
                NavImmersivePolicy.KEY_NAVIGATION));
        assertFalse(NavImmersivePolicy.maskContains("immersive.status=x:",
                NavImmersivePolicy.KEY_NAVIGATION));
        assertFalse("前缀相同但键不同的不算命中（immersive.navigationExtra=）",
                NavImmersivePolicy.maskContains("immersive.navigationExtra=*:",
                        NavImmersivePolicy.KEY_NAVIGATION));
    }

    @Test
    public void unknownKeyYieldsEmptyInsteadOfGarbage() {
        assertEquals("", NavImmersivePolicy.buildEntry("", null));
        assertEquals("", NavImmersivePolicy.buildEntry((String) null, null));
    }
}
