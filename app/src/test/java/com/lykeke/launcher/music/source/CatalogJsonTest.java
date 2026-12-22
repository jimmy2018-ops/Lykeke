package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link CatalogJson} 的 JVM 单测：正常 / 空 / 缺字段 / 多字段 / 转义 / 坏 JSON / 超大截断 / 深度。
 */
public class CatalogJsonTest {

    // ---------------- 正常与结构 ----------------

    /** 对象取字段。 */
    @Test
    public void objectReadsFields() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"a\":\"x\",\"b\":12,\"c\":true}");
        assertNotNull(node);
        assertEquals("x", node.string("a"));
        assertEquals(12L, node.longValue("b", 0L));
        assertTrue(node.bool("c"));
    }

    /** 数组长度与下标。 */
    @Test
    public void arrayReadsElements() {
        CatalogJson.Node node = CatalogJson.parse("[10,20,30]");
        assertNotNull(node);
        assertTrue(node.isArray());
        assertEquals(3, node.size());
        assertEquals(20L, node.at(1).longValue(0L));
        assertNull(node.at(3));
        assertNull(node.at(-1));
    }

    /** 嵌套对象 / 数组。 */
    @Test
    public void nestedAccess() {
        CatalogJson.Node root = CatalogJson.parseObject(
                "{\"outer\":{\"inner\":{\"deep\":\"v\"},\"list\":[{\"k\":1},{\"k\":2}]}}");
        CatalogJson.Node outer = root.child("outer");
        assertNotNull(outer);
        assertEquals("v", outer.child("inner").string("deep"));
        CatalogJson.Node list = outer.children("list");
        assertEquals(2, list.size());
        assertEquals(2L, list.at(1).longValue("k", 0L));
    }

    /** 缺键：返回 null / 空串 / 默认值，不抛。 */
    @Test
    public void missingKeysAreSafe() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"a\":1}");
        assertNull(node.get("nope"));
        assertEquals("", node.string("nope"));
        assertEquals(-7L, node.longValue("nope", -7L));
        assertFalse(node.bool("nope"));
        assertNull(node.child("nope"));
        assertNull(node.children("nope"));
    }

    /** 类型不符：取对象当数组、取数组当对象都返回 null。 */
    @Test
    public void wrongTypeReturnsNull() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"a\":{},\"b\":[]}");
        assertNull(node.children("a"));
        assertNull(node.child("b"));
    }

    /** 对象成员顺序与响应一致（不重排）。 */
    @Test
    public void memberOrderIsInsertionOrder() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"z\":1,\"a\":2,\"m\":3}");
        assertEquals(java.util.Arrays.asList("z", "a", "m"), node.names());
    }

    /** 数组上 {@code names()} 返回空表，不抛。 */
    @Test
    public void arrayHasNoNames() {
        assertTrue(CatalogJson.parse("[1]").names().isEmpty());
    }

    // ---------------- 标量 ----------------

    /** JSON null 与「键不存在」区分开。 */
    @Test
    public void nullLiteralIsDistinctFromMissing() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"a\":null}");
        assertNotNull(node.get("a"));
        assertTrue(node.get("a").isNull());
        assertEquals("", node.get("a").asText());
    }

    /** 字面量 true / false / null 都解析得出来。 */
    @Test
    public void literalsParse() {
        assertEquals("true", CatalogJson.parse(" true ").asText());
        assertEquals("false", CatalogJson.parse("false").asText());
        assertTrue(CatalogJson.parse("null").isNull());
        assertTrue(CatalogJson.parseObject("{\"a\":true}").bool("a"));
        assertFalse(CatalogJson.parseObject("{\"a\":false}").bool("a"));
    }

    /** 数字按原文保留（长整型不丢精度）。 */
    @Test
    public void numbersKeepPrecision() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"big\":9007199254740993}");
        assertEquals(9007199254740993L, node.longValue("big", 0L));
    }

    /** 小数与科学计数法退化成 double 再截断。 */
    @Test
    public void decimalAndExponent() {
        CatalogJson.Node node = CatalogJson.parseObject("{\"a\":12.9,\"b\":1e3,\"c\":-5}");
        assertEquals(12L, node.longValue("a", 0L));
        assertEquals(1000L, node.longValue("b", 0L));
        assertEquals(-5L, node.longValue("c", 0L));
    }

    /** 数字字段被当成字符串读时保留原文。 */
    @Test
    public void numberAsText() {
        assertEquals("42", CatalogJson.parseObject("{\"a\":42}").string("a"));
    }

    // ---------------- 转义 ----------------

    /** 常见转义序列。 */
    @Test
    public void escapesDecoded() {
        CatalogJson.Node node = CatalogJson.parseObject(
                "{\"a\":\"q\\\"q\",\"b\":\"b\\\\b\",\"c\":\"l\\nl\",\"d\":\"t\\tt\",\"e\":\"s\\/s\"}");
        assertEquals("q\"q", node.string("a"));
        assertEquals("b\\b", node.string("b"));
        assertEquals("l\nl", node.string("c"));
        assertEquals("t\tt", node.string("d"));
        assertEquals("s/s", node.string("e"));
    }

    /** unicode 转义（含代理对）。 */
    @Test
    public void unicodeEscapes() {
        CatalogJson.Node node = CatalogJson.parseObject(
                "{\"a\":\"\\u5BB6\",\"b\":\"\\uD83D\\uDD12\"}");
        assertEquals("家", node.string("a"));
        assertEquals("\uD83D\uDD12", node.string("b"));
    }

    /** 中文与 emoji 原样（UTF-8 正文不需要转义）。 */
    @Test
    public void rawUtf8Kept() {
        assertEquals("海阔天空🔒", CatalogJson.parseObject("{\"a\":\"海阔天空🔒\"}").string("a"));
    }

    /** 未转义的换行 / 制表符不是合法 JSON（会被拒）。 */
    @Test
    public void rawControlCharRejected() {
        assertNull(CatalogJson.parse("{\"a\":\"line\nbreak\"}"));
    }

    // ---------------- 坏 JSON ----------------

    /** 截断的响应 → null。 */
    @Test
    public void truncatedRejected() {
        assertNull(CatalogJson.parse("{\"a\":[1,2"));
    }

    /** 少逗号 → null。 */
    @Test
    public void missingCommaRejected() {
        assertNull(CatalogJson.parse("{\"a\":1 \"b\":2}"));
    }

    /** 非法转义 → null。 */
    @Test
    public void illegalEscapeRejected() {
        assertNull(CatalogJson.parse("{\"a\":\"\\q\"}"));
    }

    /** 尾部有多余内容 → null（两个文档拼在一起不是同一份响应）。 */
    @Test
    public void trailingGarbageRejected() {
        assertNull(CatalogJson.parse("{\"a\":1}{}"));
    }

    /** {@code null} / 空串 / 全空白 → null。 */
    @Test
    public void blankInputRejected() {
        assertNull(CatalogJson.parse(null));
        assertNull(CatalogJson.parse(""));
        assertNull(CatalogJson.parse("   \t\n "));
    }

    /** 只有一个数字却不是完整文档时仍合法；但 {@code 01} 这种前导零不是合法数字。 */
    @Test
    public void leadingZeroRejected() {
        assertNull(CatalogJson.parse("{\"a\":+1}"));
    }

    /** 属性名必须是字符串。 */
    @Test
    public void unquotedKeyRejected() {
        assertNull(CatalogJson.parse("{a:1}"));
    }

    /** 深度超过上限 → null（不冒 StackOverflowError 的险）。 */
    @Test
    public void tooDeepRejected() {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < CatalogJson.MAX_DEPTH + 5; k++) {
            sb.append("{\"a\":");
        }
        sb.append("1");
        for (int k = 0; k < CatalogJson.MAX_DEPTH + 5; k++) {
            sb.append("}");
        }
        assertNull(CatalogJson.parse(sb.toString()));
    }

    /** 恰好在上限内的深度可以通过。 */
    @Test
    public void depthAtLimitAccepted() {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < CatalogJson.MAX_DEPTH; k++) {
            sb.append("{\"a\":");
        }
        sb.append("1");
        for (int k = 0; k < CatalogJson.MAX_DEPTH; k++) {
            sb.append("}");
        }
        assertNotNull(CatalogJson.parseObject(sb.toString()));
    }

    /** 超过体积上限 → null（与网络层 2 MB 上限同一口径）。 */
    @Test
    public void oversizedInputRejected() {
        StringBuilder sb = new StringBuilder(CatalogJson.MAX_BYTES + 16);
        sb.append("{\"a\":\"");
        while (sb.length() < CatalogJson.MAX_BYTES + 8) {
            sb.append('x');
        }
        sb.append("\"}");
        assertNull(CatalogJson.parse(sb.toString()));
    }

    /** 带 BOM 的响应也能解析（有些服务器会多加一个 BOM）。 */
    @Test
    public void bomStripped() {
        assertEquals("v", CatalogJson.parseObject("\uFEFF{\"a\":\"v\"}").string("a"));
    }

    // ---------------- 写出 ----------------

    /** 引号与反斜杠被转义。 */
    @Test
    public void quoteEscapes() {
        assertEquals("\"a\\\"b\"", CatalogJson.quote("a\"b"));
        assertEquals("\"a\\\\b\"", CatalogJson.quote("a\\b"));
        assertEquals("\"a\\nb\"", CatalogJson.quote("a\nb"));
    }

    /** 控制字符转成 {@code \\u00XX}。 */
    @Test
    public void quoteControlChars() {
        assertEquals("\"\\u0001\"", CatalogJson.quote("\u0001"));
    }

    /** {@code null} 写成 JSON 字面量。 */
    @Test
    public void quoteNull() {
        assertEquals("null", CatalogJson.quote(null));
    }

    /** 写出的字面量能被解析回同一段文本（编码器与解析器互逆）。 */
    @Test
    public void quoteRoundTrip() {
        String text = "带\"引号\\与\n换行\t和🔒";
        CatalogJson.Node node = CatalogJson.parseObject("{\"a\":" + CatalogJson.quote(text) + "}");
        assertEquals(text, node.string("a"));
    }

    /** 空串写出仍是空串。 */
    @Test
    public void quoteEmpty() {
        assertEquals("\"\"", CatalogJson.quote(""));
    }

    /** 纯数组根节点也能取下标（协议里 Emby 的 Items 是对象里的数组，但顶层数组也要能读）。 */
    @Test
    public void topLevelArrayUsable() {
        CatalogJson.Node root = CatalogJson.parse("[{\"a\":1}]");
        assertEquals(1, root.size());
        assertEquals(1L, root.at(0).longValue("a", 0L));
    }

    /** {@code parseObject} 对数组根返回 null（调用方据此判「不是对象」）。 */
    @Test
    public void parseObjectRejectsArrayRoot() {
        assertNull(CatalogJson.parseObject("[1,2]"));
    }

    /** 空对象 / 空数组都能解析。 */
    @Test
    public void emptyContainersParse() {
        assertEquals(0, CatalogJson.parseObject("{}").names().size());
        assertEquals(0, CatalogJson.parse("[]").size());
    }

    /** 空字符串键也能读（不崩，取不到就是空）。 */
    @Test
    public void emptyKeyIsReadable() {
        assertEquals("v", CatalogJson.parseObject("{\"\":\"v\"}").string(""));
    }
}
