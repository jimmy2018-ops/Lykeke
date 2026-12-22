package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.ForegroundYield;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 *
 * <p><b>最重要的一条</b>：{@link ForegroundApp#NOT_AUTHORIZED} /
 * {@link ForegroundApp#UNSUPPORTED} / {@link ForegroundApp#UNKNOWN} 三态
 * <b>一律返回「不隐藏」</b>（派单硬要求「宁可多显示，不可误隐藏」）。
 * 这条单独列一组断言，因为它一旦写反，表现是「用户的 Dock 在某些车上永远不见了」——
 * 最难被用户说清、也最难复现的那类问题。
 */
public class ForegroundYieldTest {

    // ---------------- 1. 命中与不命中 ----------------

    @Test
    public void knownPackageInTheListHides() {
        assertTrue(ForegroundYield.shouldYield(
                ForegroundApp.known("com.example.navi"), set("com.example.navi", "com.video")));
    }

    @Test
    public void knownPackageNotInTheListDoesNotHide() {
        assertFalse(ForegroundYield.shouldYield(
                ForegroundApp.known("com.example.other"), set("com.example.navi")));
    }

    @Test
    public void emptyOrNullListNeverHides() {
        assertFalse("没配过名单就是永不隐藏",
                ForegroundYield.shouldYield(ForegroundApp.known("com.a"), set()));
        assertFalse(ForegroundYield.shouldYield(ForegroundApp.known("com.a"), null));
    }

    @Test
    public void nullProbeNeverHides() {
        assertFalse("探测器没接上时不许隐藏", ForegroundYield.shouldYield(null, set("com.a")));
    }

    // ---------------- 2. 不可知三态一律不隐藏（核心） ----------------

    @Test
    public void notAuthorizedKeepsShowing() {
        assertFalse("没授权时保持显示——用户还没点那个开关，不能先把它藏起来",
                ForegroundYield.shouldYield(ForegroundApp.notAuthorized(), set("com.a")));
    }

    @Test
    public void unsupportedKeepsShowing() {
        assertFalse("本机不支持时保持显示",
                ForegroundYield.shouldYield(ForegroundApp.unsupported(), set("com.a")));
    }

    @Test
    public void unknownKeepsShowing() {
        assertFalse("这一拍没查到保持显示，下一拍再看",
                ForegroundYield.shouldYield(ForegroundApp.unknown(), set("com.a")));
    }

    /** 三态 × 大名单，逐个断言：一条都不能隐藏。 */
    @Test
    public void allThreeCannottellStatesKeepShowingForAnyList() {
        Set<String> bigList = set("com.a", "com.b", "com.c", "com.d");
        ForegroundApp[] unknownStates = {
                ForegroundApp.notAuthorized(), ForegroundApp.unsupported(),
                ForegroundApp.unknown(),
        };
        for (ForegroundApp state : unknownStates) {
            assertFalse("状态 " + state + " 不该隐藏 Dock",
                    ForegroundYield.shouldYield(state, bigList));
        }
    }

    // ---------------- 3. 序列化往返 ----------------

    @Test
    public void parseRoundTripsThroughSerialize() {
        Set<String> original = set("com.example.navi", "com.example.video");
        String raw = ForegroundYield.serialize(original);
        assertEquals(original, ForegroundYield.parse(raw));
    }

    @Test
    public void serializeIsDeterministic() {
        // 同一份名单两次写出的字节必须相同：老车机闪存写入寿命有限，
        // HashSet 的迭代顺序变化不该让用户点两次保存就写两遍盘
        Set<String> first = new HashSet<String>(Arrays.asList("com.b", "com.a", "com.c"));
        Set<String> second = new HashSet<String>(Arrays.asList("com.c", "com.b", "com.a"));
        assertEquals(ForegroundYield.serialize(first), ForegroundYield.serialize(second));
        assertEquals("com.a\ncom.b\ncom.c", ForegroundYield.serialize(first));
    }

    @Test
    public void parseToleratesNullEmptyAndBlankLines() {
        assertEquals(0, ForegroundYield.parse(null).size());
        assertEquals(0, ForegroundYield.parse("").size());
        assertEquals(0, ForegroundYield.parse("   ").size());
        assertEquals(0, ForegroundYield.parse("\n\n\n").size());
    }

    @Test
    public void parseSkipsLinesWithEquals() {
        // 含 '=' 的行是别的表（如 RecentAppHistory 的「包名=毫秒」）串进来的脏数据
        Set<String> parsed = ForegroundYield.parse("com.a=123\ncom.b");
        assertEquals(1, parsed.size());
        assertTrue(parsed.contains("com.b"));
        assertFalse("带等号的行必须丢掉，不能被当成包名", parsed.contains("com.a=123"));
    }

    @Test
    public void parseTrimsWhitespace() {
        Set<String> parsed = ForegroundYield.parse("  com.a  \n\tcom.b\t");
        assertTrue(parsed.contains("com.a"));
        assertTrue(parsed.contains("com.b"));
    }

    @Test
    public void serializeOfEmptyIsEmptyString() {
        assertEquals("", ForegroundYield.serialize(null));
        assertEquals("", ForegroundYield.serialize(set()));
    }

    // ---------------- 4. 勾选 / 取消 / 上限 ----------------

    @Test
    public void toggleAddsAndRemoves() {
        Set<String> afterAdd = ForegroundYield.toggle(set("com.a"), "com.b");
        assertTrue(afterAdd.contains("com.a"));
        assertTrue(afterAdd.contains("com.b"));

        Set<String> afterRemove = ForegroundYield.toggle(afterAdd, "com.a");
        assertFalse("再点一次是取消", afterRemove.contains("com.a"));
        assertTrue(afterRemove.contains("com.b"));
    }

    @Test
    public void toggleIgnoresBlank() {
        Set<String> existing = set("com.a");
        assertEquals(existing, ForegroundYield.toggle(existing, null));
        assertEquals(existing, ForegroundYield.toggle(existing, ""));
        assertEquals(existing, ForegroundYield.toggle(existing, "   "));
    }

    @Test
    public void toggleStopsAtTheLimit() {
        Set<String> full = new HashSet<String>();
        for (int i = 0; i < ForegroundYield.MAX_HIDDEN; i++) {
            full.add("com.app" + i);
        }
        Set<String> afterOverflow = ForegroundYield.toggle(full, "com.oneMore");
        assertEquals("到上限就不再新增", ForegroundYield.MAX_HIDDEN, afterOverflow.size());
        assertFalse(afterOverflow.contains("com.oneMore"));
    }

    @Test
    public void removingStillWorksWhenFull() {
        Set<String> full = new HashSet<String>();
        for (int i = 0; i < ForegroundYield.MAX_HIDDEN; i++) {
            full.add("com.app" + i);
        }
        Set<String> afterRemove = ForegroundYield.toggle(full, "com.app0");
        assertEquals("取消不受上限约束", ForegroundYield.MAX_HIDDEN - 1, afterRemove.size());
    }

    @Test
    public void toggleReturnsAnUnmodifiableView() {
        Set<String> result = ForegroundYield.toggle(null, "com.a");
        assertNotNull(result);
        try {
            result.add("com.injected");
            org.junit.Assert.fail("返回的集合必须不可修改，否则外部能绕过上限");
        } catch (UnsupportedOperationException expected) {
            // 契约如此
        }
    }

    @Test
    public void maxHiddenIsAReasonableNumber() {
        assertTrue("上限太小会让功能变得没用", ForegroundYield.MAX_HIDDEN >= 8);
        assertTrue("上限太大，每拍逐条比对包名就不划算了", ForegroundYield.MAX_HIDDEN <= 32);
    }

    // ---------------- 工具 ----------------

    private static Set<String> set(String... values) {
        return new HashSet<String>(Arrays.asList(values));
    }
}
