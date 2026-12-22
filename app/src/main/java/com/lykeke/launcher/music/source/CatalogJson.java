package com.lykeke.launcher.music.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 极简 JSON 读取器（纯 Java，零 {@code android.*}、零第三方库）。
 *
 * <p><b>为什么不直接用 gson 或 {@code org.json}</b>：
 * <ul>
 *   <li>{@code org.json} 是 Android 平台自带的，但它在单元测试里只是 {@code android.jar}
 *       里的空壳——本项目 {@code testOptions.unitTests.returnDefaultValues = true} 让它返回
 *       {@code null}/0，于是「解析逻辑」在 JVM 上根本跑不起来，只能靠真机手点；</li>
 *   <li>gson 虽然是既有依赖，但协议层要的只是「按路径取字段」这几件事，为它多绕一层
 *       {@code JsonElement} 类型判断反而更啰嗦，而且解析耗时与内存都由 gson 决定
 *       （老车机上 2 MB 响应解析成 DOM 的峰值要可控）。</li>
 * </ul>
 * 所以自带一个三百行的递归下降解析器：只做「读」，不做「写复杂结构」（写只用到
 * {@link #quote(String)} 转义字符串，供 {@link SourceStore} 落盘用）。
 *
 * <p><b>容错口径</b>：
 * <ul>
 *   <li>坏 JSON（截断 / 少逗号 / 非法转义 / 控制字符）→ {@link #parse} 返回 {@code null}，
 *       <b>不抛</b>。调用方看到 {@code null} 就当「空列表」，与「服务器返回 200 但内容是
 *       HTML 登录页」同一种处理；</li>
 *   <li>嵌套深度超过 {@link #MAX_DEPTH} → 同样返回 {@code null}。深层嵌套只会出现在
 *       恶意 / 损坏的响应里，而递归下降在 Dalvik 上每层栈都不小，老车机的线程栈只有
 *       几百 KB，宁可当场拒掉也不冒 {@code StackOverflowError} 的险；</li>
 *   <li>单次输入超过 {@link #MAX_BYTES} 字符 → 返回 {@code null}，与网络层 2 MB 上限同一口径
 *       （这里再挡一道，是因为解析器也可能被单测 / 别处直接喂进来）。</li>
 * </ul>
 *
 * <p><b>数值一律按字符串保留</b>：Emby 的 {@code RunTimeTicks} 是 100 纳秒单位，
 * 专辑时长动辄十位数，超出 {@code int}；Subsonic 的 {@code size} 也是字节数。
 * 统一留成文本、要时再 {@link Node#longValue(long)} 转，避免中途精度丢失。
 *
 * <p><b>对象成员按插入顺序保存</b>：{@link Node#names()} 的顺序就是响应里的顺序，
 * 不另建 HashMap——一份响应里的键通常不到十个，线性查比装箱哈希更快也更省内存。
 */
public final class CatalogJson {

    /** 允许的嵌套深度上限。 */
    public static final int MAX_DEPTH = 32;
    /** 允许的输入字符数上限（与网络层 2 MB 上限同一量级）。 */
    public static final int MAX_BYTES = 2 * 1024 * 1024;

    private final String text;
    private int pos;

    private CatalogJson(String text) {
        this.text = text;
    }

    /**
     * 解析一段 JSON 文本。
     *
     * @param raw 原始文本；{@code null} / 空白 / 超长 / 坏 JSON 一律返回 {@code null}
     * @return 根节点（对象或数组）；解析失败返回 {@code null}
     */
    public static Node parse(String raw) {
        if (raw == null) {
            return null;
        }
        String body = stripBom(raw);
        if (body.trim().isEmpty() || body.length() > MAX_BYTES) {
            return null;
        }
        CatalogJson reader = new CatalogJson(body);
        try {
            reader.skipSpace();
            Node root = reader.value(0);
            reader.skipSpace();
            // 尾部还有非空白内容 = 不是单个完整文档（例如两个 JSON 拼在一起）
            return reader.pos == body.length() ? root : null;
        } catch (Broken broken) {
            return null;
        }
    }

    /**
     * 解析并直接取一个对象型子节点。
     *
     * @param raw 原始文本
     * @return 根对象；根不是对象或解析失败返回 {@code null}
     */
    public static Node parseObject(String raw) {
        Node root = parse(raw);
        return root != null && root.isObject() ? root : null;
    }

    /** 去掉 UTF-8 BOM（部分服务器会带）。 */
    private static String stripBom(String raw) {
        return !raw.isEmpty() && raw.charAt(0) == '\uFEFF' ? raw.substring(1) : raw;
    }

    // ---------------- 递归下降 ----------------

    private Node value(int depth) {
        if (depth > MAX_DEPTH) {
            throw new Broken();
        }
        char c = peek();
        if (c == '{') {
            return object(depth);
        }
        if (c == '[') {
            return array(depth);
        }
        if (c == '"') {
            return Node.text(string());
        }
        if (c == 't') {
            literal("true");
            return Node.bool(true);
        }
        if (c == 'f') {
            literal("false");
            return Node.bool(false);
        }
        if (c == 'n') {
            literal("null");
            return Node.NULL;
        }
        return number();
    }

    private Node object(int depth) {
        pos++;                              // '{'
        Node node = Node.object();
        skipSpace();
        if (peek() == '}') {
            pos++;
            return node;
        }
        while (true) {
            skipSpace();
            if (peek() != '"') {
                throw new Broken();
            }
            String key = string();
            skipSpace();
            expect(':');
            skipSpace();
            node.add(key, value(depth + 1));
            skipSpace();
            char c = peek();
            pos++;
            if (c == '}') {
                return node;
            }
            if (c != ',') {
                throw new Broken();
            }
        }
    }

    private Node array(int depth) {
        pos++;                              // '['
        Node node = Node.array();
        skipSpace();
        if (peek() == ']') {
            pos++;
            return node;
        }
        while (true) {
            skipSpace();
            node.add(null, value(depth + 1));
            skipSpace();
            char c = peek();
            pos++;
            if (c == ']') {
                return node;
            }
            if (c != ',') {
                throw new Broken();
            }
        }
    }

    /** 读一个带引号的字符串（含各类反斜杠转义与 unicode 代理对）。 */
    private String string() {
        pos++;                              // 开引号
        StringBuilder sb = new StringBuilder(16);
        while (true) {
            char c = next();
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\') {
                sb.append(escape());
            } else if (c < 0x20) {
                throw new Broken();         // 未转义的控制字符不是合法 JSON
            } else {
                sb.append(c);
            }
        }
    }

    /** 处理反斜杠后的转义序列。 */
    private char escape() {
        char c = next();
        switch (c) {
            case '"':
                return '"';
            case '\\':
                return '\\';
            case '/':
                return '/';
            case 'b':
                return '\b';
            case 'f':
                return '\f';
            case 'n':
                return '\n';
            case 'r':
                return '\r';
            case 't':
                return '\t';
            case 'u':
                return unicode();
            default:
                throw new Broken();
        }
    }

    /**
     * 读一个反斜杠 + u + 四位十六进制的转义，返回对应字符。
     *
     * <p>代理对（U+10000 以上，如 emoji）按两个 char 原样拼接——Java 字符串本身就按
     * UTF-16 存代理对，不需要额外合并。
     */
    private char unicode() {
        int value = 0;
        for (int k = 0; k < 4; k++) {
            char c = next();
            int digit = Character.digit(c, 16);
            if (digit < 0) {
                throw new Broken();
            }
            value = value * 16 + digit;
        }
        return (char) value;
    }

    /**
     * 数字：保留原始文本，语法按 RFC 8259 校验（拒绝前导 {@code +}、前导零、缺小数位）。
     *
     * <p>为什么不能只判断「能 toString 成数字」：{@code Integer.parseInt("+1")} 是成功的，
     * 但 {@code +1} 不是合法 JSON。放过去等于让损坏的响应被当成正常数据。
     */
    private Node number() {
        int start = pos;
        if (peek() == '-') {
            pos++;
        }
        while (pos < text.length() && isNumberChar(text.charAt(pos))) {
            pos++;
        }
        if (pos == start) {
            throw new Broken();
        }
        String raw = text.substring(start, pos);
        if (!isNumber(raw)) {
            throw new Broken();
        }
        return Node.number(raw);
    }

    private static boolean isNumberChar(char c) {
        return (c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-';
    }

    /** 严格校验：{@code -?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?}。 */
    private static boolean isNumber(String raw) {
        int index = 0;
        int length = raw.length();
        if (index < length && raw.charAt(index) == '-') {
            index++;
        }
        index = skipDigits(raw, index, length, true);
        if (index < 0) {
            return false;
        }
        if (index < length && raw.charAt(index) == '.') {
            index = skipDigits(raw, index + 1, length, false);
            if (index < 0) {
                return false;
            }
        }
        if (index < length && (raw.charAt(index) == 'e' || raw.charAt(index) == 'E')) {
            index++;
            if (index < length && (raw.charAt(index) == '+' || raw.charAt(index) == '-')) {
                index++;
            }
            index = skipDigits(raw, index, length, false);
            if (index < 0) {
                return false;
            }
        }
        return index == length;
    }

    /**
     * 跳过一个数字段。
     *
     * @param allowZero  是否允许单个 {@code 0} 作为这一段（整数部分允许，小数部分不限制零）
     * @return 跳过的结束下标；不合法返回 -1
     */
    private static int skipDigits(String raw, int index, int length, boolean allowZero) {
        if (index >= length) {
            return -1;
        }
        if (allowZero && raw.charAt(index) == '0') {
            return index + 1;                   // 单独一个 0 合法；0 后面再跟数字就是前导零，交给外层判失败
        }
        int start = index;
        while (index < length && raw.charAt(index) >= '0' && raw.charAt(index) <= '9') {
            index++;
        }
        return index > start ? index : -1;
    }

    private void literal(String word) {
        if (!text.startsWith(word, pos)) {
            throw new Broken();
        }
        pos += word.length();
    }

    private void expect(char want) {
        if (peek() != want) {
            throw new Broken();
        }
        pos++;
    }

    private char peek() {
        if (pos >= text.length()) {
            throw new Broken();             // 截断的响应：取不到下一个字符
        }
        return text.charAt(pos);
    }

    private char next() {
        char c = peek();
        pos++;
        return c;
    }

    private void skipSpace() {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                return;
            }
            pos++;
        }
    }

    /**
     * 解析失败信号：内部用异常跳到 {@link #parse} 的 catch，不暴露给调用方。
     *
     * <p>用无参构造：{@code RuntimeException(String, Throwable, boolean, boolean)} 那个重载
     * 在 Android 上是 API 24 才有的，API 19 车机上会 {@code NoSuchMethodError}。
     * 失败路径不关心堆栈，也不该为它生成堆栈。
     */
    private static final class Broken extends RuntimeException {
        private static final long serialVersionUID = 1L;

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;                    // 控制流异常，不付建栈的代价
        }
    }

    // ---------------- 写出（只用于落盘） ----------------

    /**
     * 把一段文本转成带引号的 JSON 字符串字面量。
     *
     * <p>{@code null} 写成 {@code null}（字面量）；控制字符与引号 / 反斜杠按 JSON 规范转义。
     * 不做 {@code \\u} 全量转义：中文按 UTF-8 原样写出，读起来仍是可读的配置。
     *
     * @param raw 原文
     * @return 可直接拼进 JSON 的字面量
     */
    public static String quote(String raw) {
        if (raw == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 2);
        sb.append('"');
        for (int k = 0; k < raw.length(); k++) {
            char c = raw.charAt(k);
            appendEscaped(sb, c);
        }
        sb.append('"');
        return sb.toString();
    }

    private static void appendEscaped(StringBuilder sb, char c) {
        if (c == '"' || c == '\\') {
            sb.append('\\').append(c);
        } else if (c == '\n') {
            sb.append("\\n");
        } else if (c == '\r') {
            sb.append("\\r");
        } else if (c == '\t') {
            sb.append("\\t");
        } else if (c < 0x20) {
            sb.append("\\u");
            String hex = Integer.toHexString(c);
            for (int pad = hex.length(); pad < 4; pad++) {
                sb.append('0');
            }
            sb.append(hex);
        } else {
            sb.append(c);
        }
    }

    // ---------------- 节点 ----------------

    /**
     * JSON 节点（对象 / 数组 / 字符串 / 数字 / 布尔 / null 共用一种类型）。
     *
     * <p>这样做不是为了「通用」，而是为了<b>少写七个子类</b>：协议层只读不写、
     * 且永远知道自己在哪一层找什么类型，用 {@code isXxx()} 判一下就够了。
     */
    public static final class Node {

        /** JSON 的 {@code null} 字面量（与「取不到这个键」区分开）。 */
        public static final Node NULL = new Node(Kind.NULL);

        private enum Kind { OBJECT, ARRAY, TEXT, NUMBER, BOOL, NULL }

        private final Kind kind;
        /** 对象成员名（数组 / 标量为空表）。 */
        private List<String> names;
        /** 对象成员值 / 数组元素。 */
        private List<Node> values;
        private String text;

        private Node(Kind kind) {
            this.kind = kind;
        }

        static Node object() {
            Node node = new Node(Kind.OBJECT);
            node.names = new ArrayList<String>(4);
            node.values = new ArrayList<Node>(4);
            return node;
        }

        static Node array() {
            Node node = new Node(Kind.ARRAY);
            node.values = new ArrayList<Node>(8);
            return node;
        }

        static Node text(String value) {
            Node node = new Node(Kind.TEXT);
            node.text = value;
            return node;
        }

        static Node number(String raw) {
            Node node = new Node(Kind.NUMBER);
            node.text = raw;
            return node;
        }

        static Node bool(boolean value) {
            Node node = new Node(Kind.BOOL);
            node.text = value ? "true" : "false";
            return node;
        }

        private void add(String name, Node value) {
            if (names != null) {
                names.add(name);                // 数组没有成员名，names 为 null
            }
            values.add(value);
        }

        /** 是否是 JSON 对象。 */
        public boolean isObject() {
            return kind == Kind.OBJECT;
        }

        /** 是否是 JSON 数组。 */
        public boolean isArray() {
            return kind == Kind.ARRAY;
        }

        /** 是否是 JSON {@code null} 字面量。 */
        public boolean isNull() {
            return kind == Kind.NULL;
        }

        /** 是否是标量（字符串 / 数字 / 布尔）。 */
        public boolean isScalar() {
            return kind == Kind.TEXT || kind == Kind.NUMBER || kind == Kind.BOOL;
        }

        /** 数组元素个数；非数组返回 0。 */
        public int size() {
            return values == null ? 0 : values.size();
        }

        /** 对象成员名（按响应里的顺序）；非对象返回空表。 */
        public List<String> names() {
            return names == null ? Collections.<String>emptyList() : Collections.unmodifiableList(names);
        }

        /**
         * 取对象成员。
         *
         * @param name 键名
         * @return 成员节点；不存在 / 非对象 / {@code name} 为 null 时返回 {@code null}
         */
        public Node get(String name) {
            if (kind != Kind.OBJECT || name == null) {
                return null;
            }
            for (int k = 0; k < names.size(); k++) {
                if (name.equals(names.get(k))) {
                    return values.get(k);
                }
            }
            return null;
        }

        /**
         * 取数组元素。
         *
         * @param index 下标
         * @return 元素；越界 / 非数组返回 {@code null}
         */
        public Node at(int index) {
            if (kind != Kind.ARRAY || index < 0 || index >= values.size()) {
                return null;
            }
            return values.get(index);
        }

        /**
         * 取子对象。
         *
         * @param name 键名
         * @return 子对象；不存在或类型不符返回 {@code null}
         */
        public Node child(String name) {
            Node node = get(name);
            return node != null && node.isObject() ? node : null;
        }

        /**
         * 取子数组。
         *
         * @param name 键名
         * @return 子数组；不存在或类型不符返回 {@code null}
         */
        public Node children(String name) {
            Node node = get(name);
            return node != null && node.isArray() ? node : null;
        }

        /**
         * 取字符串值。
         *
         * @param name 键名
         * @return 文本；不存在 / {@code null} / 对象或数组一律返回空串
         */
        public String string(String name) {
            Node node = get(name);
            return node == null ? "" : node.asText();
        }

        /** 本节点的文本形态；对象与数组返回空串，{@code null} 字面量返回空串。 */
        public String asText() {
            return text == null ? "" : text;
        }

        /**
         * 本节点的长整型值。
         *
         * @param defValue 取不到时用的值
         * @return 数值；非数字 / 空 / 溢出时返回 {@code defValue}
         */
        public long longValue(long defValue) {
            String raw = asText().trim();
            if (raw.isEmpty()) {
                return defValue;
            }
            try {
                return Long.parseLong(raw);
            } catch (NumberFormatException e) {
                return parseDecimal(raw, defValue);
            }
        }

        /** 小数形态（{@code 12.7} / {@code 1e3}）退化为 double 再截断。 */
        private static long parseDecimal(String raw, long defValue) {
            try {
                return (long) Double.parseDouble(raw);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }

        /**
         * 取数值型成员。
         *
         * @param name     键名
         * @param defValue 取不到时的值
         * @return 数值
         */
        public long longValue(String name, long defValue) {
            Node node = get(name);
            return node == null ? defValue : node.longValue(defValue);
        }

        /** 取布尔成员；非布尔按「假」处理（协议里这两个词只有字面量 true/false）。 */
        public boolean bool(String name) {
            return "true".equalsIgnoreCase(string(name));
        }
    }
}
