package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.domain.RecentTaskEntry;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 *
 * <p>守三件事：<b>身份只认包名</b>（同一应用被打开两次仍是同一条，时间戳不参与相等）；
 * <b>空包名在构造期就被拒</b>（实现选的是抛 {@link IllegalArgumentException}，
 * 因为空包名既显示不出名字也打不开，属调用方的编程错误，不该悄悄进历史）；
 * <b>{@code lastActiveMs == 0} 语义是「未知」而不是「1970 年」</b>（不编造时刻）。
 */
public class RecentTaskEntryTest {

    // ---------------- 值不可变 ----------------

    /**
     * 不可变：两个字段都是 {@code final}，且全类没有 setter。
     *
     * <p>这条不是形式主义——列表里存的是同一个对象，谁改一下时间戳就会在不通知任何人的
     * 情况下改掉已经渲染出去的行。
     */
    @Test
    public void fieldsAreFinalAndThereIsNoSetter() {
        int instanceFields = 0;
        for (Field field : RecentTaskEntry.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            instanceFields++;
            assertTrue("字段必须 final 才叫不可变：" + field.getName(),
                    Modifier.isFinal(field.getModifiers()));
        }
        assertEquals("身份 + 时刻两个字段，多一个就多一份要同步的状态", 2, instanceFields);
        for (java.lang.reflect.Method method : RecentTaskEntry.class.getDeclaredMethods()) {
            assertFalse("不许有 setter：" + method.getName(),
                    method.getName().startsWith("set"));
        }
    }

    // ---------------- getter 与字段一致 ----------------

    @Test
    public void gettersReturnExactlyTheConstructorArguments() {
        RecentTaskEntry entry = new RecentTaskEntry("com.example.app", 1700000000123L);
        assertEquals("com.example.app", entry.getPackageName());
        assertEquals(1700000000123L, entry.getLastActiveMs());
        assertEquals("公开字段与 getter 必须是同一份数据", entry.packageName, entry.getPackageName());
        assertEquals(entry.lastActiveMs, entry.getLastActiveMs());
    }

    @Test
    public void packageNameIsTrimmedOnConstruction() {
        RecentTaskEntry entry = new RecentTaskEntry("  com.example.app  ", 5L);
        assertEquals("两侧空白必须去掉，否则等于用同一应用记出两条", "com.example.app",
                entry.getPackageName());
    }

    // ---------------- equals / hashCode 只按包名 ----------------

    @Test
    public void equalityAndHashAreDecidedByPackageNameOnly() {
        RecentTaskEntry a = new RecentTaskEntry("com.example.app", 1L);
        RecentTaskEntry b = new RecentTaskEntry("com.example.app", 2L);
        assertEquals("同一应用不同时刻仍是同一条", a, b);
        assertEquals("hashCode 必须与 equals 同口径", a.hashCode(), b.hashCode());

        RecentTaskEntry other = new RecentTaskEntry("com.example.other", 1L);
        assertNotEquals("不同应用必须不相等", a, other);
        assertNotEquals(a.hashCode(), other.hashCode());
    }

    /** 派单点名的用例：同包名不同时间戳，{@code equals} 仍为 true。 */
    @Test
    public void samePackageWithDifferentTimestampsIsStillEqual() {
        RecentTaskEntry morning = new RecentTaskEntry("com.example.app", 1_000L);
        RecentTaskEntry evening = new RecentTaskEntry("com.example.app", 9_999_999L);
        assertTrue(morning.equals(evening));
        assertTrue(evening.equals(morning));
        assertEquals(morning.hashCode(), evening.hashCode());
        assertEquals("相等不代表时间戳一样，各自仍能读到自己的值", 1_000L, morning.getLastActiveMs());
        assertEquals(9_999_999L, evening.getLastActiveMs());
    }

    @Test
    public void equalityIsReflexiveAndRejectsForeignTypes() {
        RecentTaskEntry entry = new RecentTaskEntry("com.a", 0L);
        assertTrue(entry.equals(entry));
        assertFalse(entry.equals(null));
        assertFalse("不是同类对象不许相等", entry.equals("com.a"));
        assertFalse(entry.equals(new RecentTaskEntry("com.b", 0L)));
    }

    // ---------------- 空包名拒绝 ----------------

    /**
     * 空包名：构造期抛 {@link IllegalArgumentException}（实现择一，此处写明）。
     *
     * <p>不返回 null、也不静默改成空串：调用方传空包名一定是上游逻辑错了，
     * 悄悄收下会让一条打不开的幽灵条目常驻列表，而且永远没人知道是哪写的。
     */
    @Test
    public void blankPackageNameIsRejectedAtConstruction() {
        assertRejected(null);
        assertRejected("");
        assertRejected("   ");
        assertRejected("\t\n ");
    }

    private static void assertRejected(String packageName) {
        try {
            new RecentTaskEntry(packageName, 1L);
            fail("空包名必须被拒：" + packageName);
        } catch (IllegalArgumentException expected) {
            // 契约如此：构造期拒绝，不返回 null 也不存半成品
        }
    }

    // ---------------- lastActiveMs == 0 的语义 ----------------

    @Test
    public void zeroTimestampMeansUnknownRatherThanEpoch() {
        RecentTaskEntry unknown = new RecentTaskEntry("com.a", RecentTaskEntry.UNKNOWN_TIME);
        assertEquals("未知时刻的常量就是 0", 0L, RecentTaskEntry.UNKNOWN_TIME);
        assertEquals(0L, unknown.getLastActiveMs());
        assertFalse("0 表示未知，不能说成「有时间」", unknown.hasTime());

        RecentTaskEntry known = new RecentTaskEntry("com.a", 1L);
        assertTrue("非 0 才是有时间", known.hasTime());
    }

    @Test
    public void negativeTimestampIsKeptVerbatimAsAnUnknownClock() {
        // 时钟回拨理论上仍是非负数；真的传了负数也不拦、不改成 0，
        // 本类不替调用方猜时刻——「有值就原样存」比「悄悄归一」更难误导人
        RecentTaskEntry entry = new RecentTaskEntry("com.a", -5L);
        assertEquals(-5L, entry.getLastActiveMs());
    }

    @Test
    public void toStringIsStableEnoughForLogs() {
        RecentTaskEntry entry = new RecentTaskEntry("com.example.app", 42L);
        assertEquals("com.example.app@42", entry.toString());
    }
}
