package com.lykeke.launcher.probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

/**
 *
 * <p>本类专测解析的最底层——单行切分与过滤判定，是 {@link PropSnapshotTest} 的补充：
 * 那边测「整段输出 → 快照」，这边测「一行 → 键 + 值」。红线同前：
 * 不 exec、不 new View、不碰任何设备。
 */
public class GetpropParseTest {

    // ---------------- 1. 单行切分 ----------------

    @Test
    public void splitsTypicalLine() {
        assertEquals("ro.build.version.sdk", PropSnapshot.keyOf("[ro.build.version.sdk]: [34]"));
        assertEquals("34", PropSnapshot.valueOf("[ro.build.version.sdk]: [34]"));
    }

    @Test
    public void splitsLineWithEmptyValue() {
        assertEquals("k", PropSnapshot.keyOf("[k]: []"));
        assertEquals("", PropSnapshot.valueOf("[k]: []"));
    }

    /** 键里允许点、短横线、下划线（真实属性名都长这样）。 */
    @Test
    public void keyAllowsDotsDashesAndUnderscores() {
        assertEquals("persist.vendor.car_360-enabled",
                PropSnapshot.keyOf("[persist.vendor.car_360-enabled]: [1]"));
    }

    /** 值保持原样：多段方括号、中文、空格都不改写。 */
    @Test
    public void valueIsKeptByteForByte() {
        assertEquals("中文 值 带 空格",
                PropSnapshot.valueOf("[k]: [中文 值 带 空格]"));
        assertEquals("[1]:[2]", PropSnapshot.valueOf("[k]: [[1]:[2]]"));
    }

    // ---------------- 2. 非法行 ----------------

    @Test
    public void rejectsLinesThatDoNotStartWithBracket() {
        assertNull(PropSnapshot.keyOf("ro.build.version.sdk]: [34]"));
        assertNull(PropSnapshot.keyOf("  [k]: [v]"));
    }

    @Test
    public void rejectsLinesWithoutClosingBracket() {
        assertNull(PropSnapshot.keyOf("[k]: [v"));
        assertEquals("", PropSnapshot.valueOf("[k]: [v"));
    }

    @Test
    public void rejectsEmptyLinesAndNull() {
        assertNull(PropSnapshot.keyOf(""));
        assertNull(PropSnapshot.keyOf(null));
        assertEquals("", PropSnapshot.valueOf(""));
        assertEquals("", PropSnapshot.valueOf(null));
    }

    /** 空键（{@code []: [v]}）不是合法属性，切分点落在 0 位上，判为非法。 */
    @Test
    public void rejectsEmptyKey() {
        assertNull(PropSnapshot.keyOf("[]: [v]"));
    }

    /** 一整行没有分隔符（只有 {@code [abc]}）不算属性行。 */
    @Test
    public void rejectsLineWithoutSeparator() {
        assertNull(PropSnapshot.keyOf("[abc]"));
    }

    // ---------------- 3. 关键字过滤 ----------------

    @Test
    public void matchesFindsKeywordInKeyOrValueIgnoringCase() {
        assertTrue(PropSnapshot.matches("ro.product.model", "CS11", "model"));
        assertTrue(PropSnapshot.matches("ro.product.model", "CS11", "cs11"));
        assertFalse(PropSnapshot.matches("ro.product.model", "CS11", "gear"));
    }

    @Test
    public void blankKeywordMatchesEverything() {
        assertTrue(PropSnapshot.matches("k", "v", null));
        assertTrue(PropSnapshot.matches("k", "v", ""));
        assertTrue(PropSnapshot.matches(null, null, ""));
    }

    @Test
    public void nullKeyOrValueDoesNotThrowDuringMatch() {
        assertFalse(PropSnapshot.matches(null, null, "x"));
        assertTrue(PropSnapshot.matches(null, "abc", "abc"));
    }

    // ---------------- 4. 整段解析的边界 ----------------

    /** 只有换行没有内容的输出：解析出 0 条，不崩。 */
    @Test
    public void newlineOnlyOutputParsesToEmptyMap() {
        Map<String, String> props = PropSnapshot.parse(1L, "\n\n\n").properties();
        assertNotNull(props);
        assertTrue(props.isEmpty());
    }

    /** CRLF 输出（个别 ROM 会）不把 {@code \r} 带进值里：{@code \r} 不是行首也不是行尾标记，保守丢弃该行。 */
    @Test
    public void carriageReturnLineIsHandledWithoutThrowing() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[k]: [v]\r\n[ok]: [1]\n");
        assertNotNull(snapshot);
        assertTrue(snapshot.size() <= 2);
        assertEquals("1", snapshot.properties().get("ok"));
    }
}
