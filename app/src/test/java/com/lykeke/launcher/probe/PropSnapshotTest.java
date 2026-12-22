package com.lykeke.launcher.probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 *
 * <p><b>为什么能这么测</b>：解析与 exec 是分开的——真 {@code exec} 在
 * {@code data/GetpropSource}，本类只测 {@link PropSnapshot} 这份纯函数，
 * 因此不需要 Robolectric、不 new View、不碰设备。
 *
 * <p>守四件事：①正常行解析得对；②畸形行（空行、截断、日志混入）整行丢弃而不是猜；
 * ③值里的 {@code ]: [} 不被二次切分；④落盘文本能被原样读回来（往返一致）。
 */
public class PropSnapshotTest {

    // ---------------- 1. 正常解析 ----------------

    @Test
    public void parsesTwoPropertiesFromTypicalOutput() {
        String raw = "[ro.build.version.sdk]: [34]\n[ro.product.model]: [CS11]\n";
        PropSnapshot snapshot = PropSnapshot.parse(1000L, raw);
        assertEquals(2, snapshot.size());
        assertEquals("34", snapshot.properties().get("ro.build.version.sdk"));
        assertEquals("CS11", snapshot.properties().get("ro.product.model"));
    }

    /** 末行没有换行符也必须解析到（子进程输出常常不带收尾换行）。 */
    @Test
    public void parsesLastLineWithoutTrailingNewline() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[a]: [1]\n[b]: [2]");
        assertEquals(2, snapshot.size());
        assertEquals("2", snapshot.properties().get("b"));
    }

    /** 空值合法：{@code [key]: []} 表示属性存在但没值。 */
    @Test
    public void keepsEmptyValueAsEmptyString() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[ro.empty]: []\n");
        assertEquals("", snapshot.properties().get("ro.empty"));
    }

    /** 值里再出现 {@code ]: [} 时只按第一个切分，后面原样保留。 */
    @Test
    public void valueContainingTheSeparatorIsKeptVerbatim() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[k]: [a]: [b]\n");
        assertEquals("a]: [b", snapshot.properties().get("k"));
    }

    /** 值里带空格、冒号、斜杠都不动。 */
    @Test
    public void valueWithSpacesAndColonsIsPreserved() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[persist.k]: [a b:c/d]\n");
        assertEquals("a b:c/d", snapshot.properties().get("persist.k"));
    }

    // ---------------- 2. 畸形行 ----------------

    @Test
    public void malformedLinesAreDroppedInsteadOfGuessed() {
        String raw = "\n不是属性行\n[key-without-value]\n[good]: [1]\n";
        PropSnapshot snapshot = PropSnapshot.parse(1L, raw);
        assertEquals(1, snapshot.size());
        assertTrue(snapshot.properties().containsKey("good"));
    }

    /** 截断的末行（只有 {@code [key]: } 没有收尾 {@code ]}）整行丢弃。 */
    @Test
    public void truncatedTailLineIsDropped() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[ok]: [1]\n[broken]: [2");
        assertEquals(1, snapshot.size());
        assertFalse(snapshot.properties().containsKey("broken"));
    }

    @Test
    public void nullOutputYieldsEmptySnapshot() {
        PropSnapshot snapshot = PropSnapshot.parse(7L, null);
        assertNotNull(snapshot);
        assertEquals(0, snapshot.size());
        assertEquals(7L, snapshot.capturedAtMs());
        assertTrue(snapshot.properties().isEmpty());
    }

    @Test
    public void emptyOutputYieldsEmptySnapshot() {
        assertEquals(0, PropSnapshot.parse(0L, "").size());
    }

    /** 同一键出现两次：后者覆盖前者（真实输出里不会出现，但解析器不许抛）。 */
    @Test
    public void duplicateKeyKeepsTheLastValue() {
        PropSnapshot snapshot = PropSnapshot.parse(1L, "[k]: [old]\n[k]: [new]\n");
        assertEquals(1, snapshot.size());
        assertEquals("new", snapshot.properties().get("k"));
    }

    // ---------------- 3. 键值单行判定 ----------------

    @Test
    public void keyOfReturnsNullForNonPropertyLines() {
        assertNull(PropSnapshot.keyOf(""));
        assertNull(PropSnapshot.keyOf(null));
        assertNull(PropSnapshot.keyOf("plain text"));
        assertNull(PropSnapshot.keyOf("[no value]"));
        assertNull(PropSnapshot.keyOf("[]: []"));
    }

    @Test
    public void keyOfAndValueOfAgreeOnAValidLine() {
        assertEquals("k", PropSnapshot.keyOf("[k]: [v]"));
        assertEquals("v", PropSnapshot.valueOf("[k]: [v]"));
        assertEquals("", PropSnapshot.valueOf("plain text"));
    }

    // ---------------- 4. 落盘往返 ----------------

    @Test
    public void diskTextRoundTripsThroughParse() {
        Map<String, String> props = new LinkedHashMap<String, String>();
        props.put("b.key", "2");
        props.put("a.key", "1");
        PropSnapshot original = PropSnapshot.parse(4242L, "");
        PropSnapshot built = PropSnapshot.parse(4242L, toRaw(props));
        String disk = PropSnapshot.toDiskText(built);
        PropSnapshot back = PropSnapshot.parse(PropSnapshot.capturedAtOf(disk), disk);
        assertEquals(4242L, PropSnapshot.capturedAtOf(disk));
        assertEquals(built.properties(), back.properties());
        assertEquals(0, original.size());
    }

    /** 落盘文本按 key 升序，两次写同一份数据字节相同（可直接 diff 文件）。 */
    @Test
    public void diskTextIsKeySortedAndStable() {
        Map<String, String> props = new LinkedHashMap<String, String>();
        props.put("z", "1");
        props.put("a", "2");
        IProbeSnapshot snapshot = PropSnapshot.parse(9L, toRaw(props));
        String first = PropSnapshot.toDiskText(snapshot);
        String second = PropSnapshot.toDiskText(snapshot);
        assertEquals(first, second);
        assertTrue(first.indexOf("[a]: [2]") < first.indexOf("[z]: [1]"));
        assertTrue(first.startsWith(PropSnapshot.HEADER_PREFIX));
    }

    @Test
    public void capturedAtOfReturnsZeroWhenHeaderMissingOrBroken() {
        assertEquals(0L, PropSnapshot.capturedAtOf(null));
        assertEquals(0L, PropSnapshot.capturedAtOf("[k]: [v]\n"));
        assertEquals(0L, PropSnapshot.capturedAtOf(PropSnapshot.HEADER_PREFIX + "abc\n"));
        assertEquals(0L, PropSnapshot.toDiskText(null).length());
    }

    /** 落盘文本里的头不会被当成属性行。 */
    @Test
    public void headerLineIsNotParsedAsAProperty() {
        String disk = PropSnapshot.toDiskText(PropSnapshot.parse(55L, "[k]: [v]\n"));
        PropSnapshot back = PropSnapshot.parse(PropSnapshot.capturedAtOf(disk), disk);
        assertEquals(1, back.size());
        assertNull(back.properties().get(PropSnapshot.HEADER_PREFIX.trim()));
    }

    /** 拼出 {@code getprop} 样式文本的小工具（测试内自用，不进主源码）。 */
    private static String toRaw(Map<String, String> props) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : props.entrySet()) {
            sb.append('[').append(entry.getKey()).append("]: [")
                    .append(entry.getValue()).append("]\n");
        }
        return sb.toString();
    }
}
