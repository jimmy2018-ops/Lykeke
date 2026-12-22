package com.lykeke.launcher.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link WidgetBindingCodec} 单测：落盘串三段式编解码与「坏条目只丢一条」策略。
 *
 * <p>为什么这条策略必须钉死：熄火断电最容易写出半条记录，
 * 丢一条的代价是少一块小部件，丢整张的代价是用户重挂一遍——两者不对等。
 */
public class WidgetBindingCodecTest {

    private static final String PKG = "com.android.deskclock";
    private static final String CLS = "com.android.alarmclock.AnalogAppWidgetProvider";

    // ---------------- 1. 编码 ----------------

    @Test
    public void encodeSingleInstance() {
        assertEquals("3:" + PKG + ":" + CLS,
                WidgetBindingCodec.encode(list(new WidgetInstance(3, PKG, CLS))));
    }

    @Test
    public void encodeKeepsOrderAndSeparatesWithComma() {
        String raw = WidgetBindingCodec.encode(list(
                new WidgetInstance(3, PKG, CLS),
                new WidgetInstance(7, "com.android.calendar", "com.android.calendar.Widget")));
        assertEquals("3:" + PKG + ":" + CLS + ",7:com.android.calendar:com.android.calendar.Widget",
                raw);
    }

    @Test
    public void encodeNullAndEmptyGiveEmptyString() {
        assertEquals("", WidgetBindingCodec.encode(null));
        assertEquals("", WidgetBindingCodec.encode(list()));
    }

    @Test
    public void encodeSkipsInvalidInstances() {
        // 绑定号为负 / 包名为空：一律不写进落盘串，免得重启后拿它去建视图
        assertEquals("", WidgetBindingCodec.encode(list(new WidgetInstance(-1, PKG, CLS),
                new WidgetInstance(4, "", CLS))));
    }

    // ---------------- 2. 解码 ----------------

    @Test
    public void decodeRoundTrips() {
        WidgetInstance one = new WidgetInstance(3, PKG, CLS);
        assertEquals(list(one), WidgetBindingCodec.decode(WidgetBindingCodec.encode(list(one))));
    }

    @Test
    public void decodeNullAndEmptyGiveEmptyList() {
        assertTrue(WidgetBindingCodec.decode(null).isEmpty());
        assertTrue(WidgetBindingCodec.decode("").isEmpty());
    }

    @Test
    public void decodeDropsOnlyBrokenEntries() {
        // 中间一条坏（段数不对），两侧的好条目都必须留下来
        String raw = "3:" + PKG + ":" + CLS + ",broken,9:com.android.calendar:com.android.calendar.Widget";
        assertEquals("坏条目单条丢弃，好条目照旧恢复", 2, WidgetBindingCodec.decode(raw).size());
    }

    @Test
    public void decodeRejectsBadWidgetIds() {
        assertTrue("非数字绑定号判坏", WidgetBindingCodec.decode("x:" + PKG + ":" + CLS).isEmpty());
        assertTrue("负数绑定号判坏", WidgetBindingCodec.decode("-5:" + PKG + ":" + CLS).isEmpty());
        assertTrue("空绑定号判坏", WidgetBindingCodec.decode(":" + PKG + ":" + CLS).isEmpty());
    }

    @Test
    public void decodeRejectsEmptyProviderFields() {
        assertTrue("包名为空判坏", WidgetBindingCodec.decode("3::" + CLS).isEmpty());
        assertTrue("类名为空判坏", WidgetBindingCodec.decode("3:" + PKG + ":").isEmpty());
    }

    @Test
    public void decodeRejectsWrongFieldCount() {
        assertTrue("两段判坏", WidgetBindingCodec.decode("3:" + PKG).isEmpty());
        assertTrue("四段判坏", WidgetBindingCodec.decode("3:" + PKG + ":" + CLS + ":extra").isEmpty());
    }

    @Test
    public void decodeDeduplicates() {
        String one = "3:" + PKG + ":" + CLS;
        assertEquals("同一条实例写两遍只认一条", 1,
                WidgetBindingCodec.decode(one + "," + one).size());
    }

    @Test
    public void decodeResultIsUnmodifiable() {
        try {
            WidgetBindingCodec.decode("3:" + PKG + ":" + CLS).add(new WidgetInstance(9, "a", "b"));
            org.junit.Assert.fail("解码结果必须是不可修改的");
        } catch (UnsupportedOperationException expected) {
            // 期望：调用方只能看，不能改
        }
    }

    // ---------------- 3. 值对象 ----------------

    @Test
    public void providerIdentityIsPackagePlusClass() {
        WidgetProvider one = new WidgetProvider(PKG, CLS, "模拟表盘");
        assertEquals(PKG + "/" + CLS, one.key());
        assertEquals(one, new WidgetProvider(PKG, CLS, "另一个名字"));
        assertEquals("同名同包同类的 hash 必须一致", one.hashCode(),
                new WidgetProvider(PKG, CLS, "").hashCode());
        assertNotEquals("类名不同就是两个小部件",
                one, new WidgetProvider(PKG, CLS + "2", "模拟表盘"));
    }

    @Test
    public void providerDisplayNameFallsBackToPackage() {
        assertEquals("没有显示名时回落包名，绝不给空行",
                PKG, new WidgetProvider(PKG, CLS, "").displayName());
        assertEquals("模拟表盘", new WidgetProvider(PKG, CLS, "模拟表盘").displayName());
    }

    @Test
    public void instanceValidityRequiresIdAndProvider() {
        assertTrue(new WidgetInstance(3, PKG, CLS).isValid());
        assertFalse("负绑定号非法", new WidgetInstance(-1, PKG, CLS).isValid());
        assertFalse("包名为空非法", new WidgetInstance(3, "", CLS).isValid());
        assertFalse("类名为空非法", new WidgetInstance(3, PKG, "").isValid());
    }

    @Test
    public void instanceProviderKeyMatchesProviderKey() {
        assertEquals(new WidgetProvider(PKG, CLS, "").key(),
                new WidgetInstance(3, PKG, CLS).providerKey());
    }

    private static java.util.List<WidgetInstance> list(WidgetInstance... items) {
        java.util.List<WidgetInstance> result = new java.util.ArrayList<WidgetInstance>();
        for (WidgetInstance item : items) {
            result.add(item);
        }
        return result;
    }
}
