package com.lykeke.launcher.cloud;

import java.util.ArrayList;
import java.util.List;

/**
 * WebDAV {@code PROPFIND} 响应的解析器（domain 层纯函数，零 {@code android.*}，零第三方依赖）。
 *
 * <p><b>为什么手写扫描器，而不是 {@code XmlPullParser} / DOM</b>：
 * <ol>
 *   <li><b>可 JVM 单测</b>：{@code org.xmlpull.v1.*} 在 android.jar 里是桩，
 *       本工程单测跑在纯 JVM 上（{@code unitTests.returnDefaultValues = true}），
 *       拿它写解析器就写不出真测试——本项目红线是「禁止假单测」；</li>
 *   <li><b>XXE 结构性免疫</b>：手写扫描器<b>根本没有</b>实体展开这一步。
 *       遇到 {@code <!DOCTYPE … [ <!ENTITY xxe SYSTEM "file:///…"> ]>} 整段跳过，
 *       遇到 {@code &xxe;} 只认五个预定义实体与数字字符引用，其余原样留字面量。
 *       「不实现」比「关开关」更难写错；</li>
 *   <li><b>内存与条目数无关</b>：一遍扫过去，只保留当前 {@code <response>} 的四个字段，
 *       不建树。</li>
 * </ol>
 *
 * <p><b>不抛异常</b>：任何结构错误都退化成「已解析出来的部分」，由调用方按空目录处理。
 * 一个坏响应不该让整个音乐页崩掉。
 */
public final class WebDavPropfind {

    /** 一条解析结果（解析完由调用方转 {@link CloudEntry}）。 */
    public static final class Item {
        public final String href;
        public final boolean collection;
        public final long contentLength;
        public final long lastModifiedMs;

        Item(String href, boolean collection, long contentLength, long lastModifiedMs) {
            this.href = href;
            this.collection = collection;
            this.contentLength = contentLength;
            this.lastModifiedMs = lastModifiedMs;
        }
    }

    private WebDavPropfind() {
    }

    /**
     * 解析 PROPFIND 响应正文。
     *
     * @param xml      响应正文；null / 空串返回空表
     * @param maxItems 最多解析多少条；≤0 用 {@link CloudMediaKind#MAX_ENTRIES}
     * @return 条目表，永不返回 null
     */
    public static List<Item> parse(String xml, int maxItems) {
        if (xml == null || xml.isEmpty()) {
            return new ArrayList<Item>();
        }
        int limit = maxItems > 0 ? maxItems : CloudMediaKind.MAX_ENTRIES;
        return new Scanner(limit).run(xml);
    }

    /**
     * 一遍扫描器：把「切文本 / 切标签」两件事分开，主循环只看下一个 {@code <} 在哪。
     *
     * <p>拆成独立类而不是继续堆在 {@link #parse} 里，是因为标签分支（处理指令 /
     * 注释 / DOCTYPE / 开标签 / 闭标签 / 自闭合）一多，单方法圈复杂度就撞
     * {@code 项目约定.md} §2 的「≤10」门槛，而门槛不是形式主义：分支一多就漏分支。
     */
    private static final class Scanner {
        private final List<Item> out = new ArrayList<Item>();
        private final int limit;
        private final State state = new State();

        Scanner(int limit) {
            this.limit = limit;
        }

        List<Item> run(String xml) {
            int len = xml.length();
            int i = 0;
            while (i < len) {
                int next = xml.charAt(i) == '<' ? i : indexOrEnd(xml, '<', i);
                appendTextBefore(xml, i, next);
                if (next >= len) {
                    break;                   // 没有更多标签了
                }
                int close = xml.indexOf('>', next);
                if (close < 0) {
                    break;                   // 标签没闭合：按已解析出来的部分收工
                }
                i = handleTag(xml, next, close);
                if (state.finished(out, limit)) {
                    break;
                }
            }
            return out;
        }

        /** 只在 {@code <response>} 内累积文本，其余位置整段跳过（不建树、不占内存）。 */
        private void appendTextBefore(String xml, int from, int to) {
            if (to <= from || !state.insideResponse()) {
                return;
            }
            state.appendText(decode(xml.substring(from, to)));
        }

        /**
         * 处理一个标签，返回下一个扫描位置。
         *
         * @param start {@code <} 的下标
         * @param close {@code >} 的下标
         */
        private int handleTag(String xml, int start, int close) {
            String raw = xml.substring(start + 1, close);
            if (raw.startsWith("?") || raw.startsWith("!")) {
                // 处理指令 / 注释 / DOCTYPE（含内部子集）：整段跳过，绝不展开实体
                return skipDeclaration(xml, start, close);
            }
            if (raw.startsWith("/")) {
                state.close(localName(raw.substring(1)));
                return close + 1;
            }
            boolean selfClosing = raw.endsWith("/");
            String body = selfClosing ? raw.substring(0, raw.length() - 1) : raw;
            String name = localName(firstToken(body));
            state.open(name);
            if (selfClosing) {
                state.close(name);
            }
            return close + 1;
        }

        private static int indexOrEnd(String xml, char target, int from) {
            int found = xml.indexOf(target, from);
            return found < 0 ? xml.length() : found;
        }
    }

    /** 宽容的 long 解析：非法串返回 0（不是抛异常）。 */
    static long parseLong(String text) {
        if (text == null || text.isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 只在 {@code <response>} 内累积字段，出去时产出一条。 */
    private static final class State {
        final List<String> stack = new ArrayList<String>(8);
        int responseDepth = -1;
        String href;
        boolean collection;
        long length;
        long modified;
        StringBuilder text;

        void open(String name) {
            stack.add(name);
            if ("response".equalsIgnoreCase(name) && responseDepth < 0) {
                responseDepth = stack.size();
                href = null;
                collection = false;
                length = 0L;
                modified = 0L;
            } else if (responseDepth > 0 && "collection".equalsIgnoreCase(name)) {
                collection = true;
            }
        }

        void close(String name) {
            int depth = depthOf(name);
            if (depth <= 0) {
                return;
            }
            String captured = text == null ? null : text.toString();
            text = null;
            if (responseDepth > 0) {
                if ("href".equalsIgnoreCase(name) && href == null) {
                    href = captured == null ? "" : captured.trim();
                } else if ("getcontentlength".equalsIgnoreCase(name)) {
                    length = parseLong(captured);
                } else if ("getlastmodified".equalsIgnoreCase(name)) {
                    modified = WebDavHttpDate.parse(captured);
                }
            }
            while (stack.size() >= depth) {
                stack.remove(stack.size() - 1);
            }
            if ("response".equalsIgnoreCase(name) && responseDepth == depth) {
                responseDepth = -1;
            }
        }

        int depthOf(String name) {
            for (int i = stack.size() - 1; i >= 0; i--) {
                if (name.equalsIgnoreCase(stack.get(i))) {
                    return i + 1;
                }
            }
            return 0;
        }

        /** 当前是否在某个 {@code <response>} 里面（只有这里面的文本才值得一提）。 */
        boolean insideResponse() {
            return responseDepth > 0;
        }

        void appendText(String chunk) {
            if (chunk == null || chunk.isEmpty() || responseDepth <= 0) {
                return;
            }
            if (text == null) {
                text = new StringBuilder(chunk.length() + 8);
            }
            text.append(chunk);
        }

        /**
         * 每处理完一个标签就判断一次：刚关掉一个 {@code response} 且拿到了 href，就产出一条。
         *
         * @return true 表示已达上限，调用方应立即停止解析
         */
        boolean finished(List<Item> out, int limit) {
            if (responseDepth > 0 || href == null || href.isEmpty()) {
                return false;
            }
            out.add(new Item(href, collection, length, modified));
            href = null;
            collection = false;
            length = 0L;
            modified = 0L;
            return out.size() >= limit;
        }
    }

    /** 跳过 {@code <?…?>} / {@code <!--…-->} / {@code <!DOCTYPE … [ … ]>} 整段。 */
    private static int skipDeclaration(String xml, int start, int gtIndex) {
        if (xml.startsWith("<!--", start)) {
            int end = xml.indexOf("-->", start + 4);
            return end < 0 ? xml.length() : end + 3;
        }
        String head = xml.substring(start, Math.min(start + 9, xml.length())).toUpperCase(java.util.Locale.ROOT);
        if (head.startsWith("<!DOCTYPE")) {
            int bracket = xml.indexOf('[', start);
            if (bracket >= 0 && bracket < gtIndex) {
                int end = xml.indexOf("]>", bracket);
                return end < 0 ? xml.length() : end + 2;
            }
        }
        return gtIndex + 1;
    }

    /** 取第一个空白前的 token（标签名或标签名 + 属性起始）。 */
    private static String firstToken(String s) {
        int i = 0;
        while (i < s.length() && !Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return s.substring(0, i);
    }

    /** 剥掉 {@code ns:} 前缀，返回本地名（{@code D:href} → {@code href}）。 */
    private static String localName(String raw) {
        String s = raw == null ? "" : raw.trim();
        int colon = s.indexOf(':');
        return colon >= 0 ? s.substring(colon + 1) : s;
    }

    /**
     * 解码 XML 文本。
     *
     * <p><b>只认五个预定义实体与数字字符引用</b>，其余 {@code &xxx;} 原样保留字面量——
     * 这就是 XXE 防线：即便响应里出现 {@code &xxe;}，我们也不会去读 {@code file:///}。
     */
    static String decode(String text) {
        if (text == null || text.indexOf('&') < 0) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c != '&') {
                sb.append(c);
                i++;
                continue;
            }
            int semi = text.indexOf(';', i + 1);
            if (semi < 0 || semi - i > 10) {
                sb.append(c);
                i++;
                continue;
            }
            String entity = text.substring(i + 1, semi);
            String decoded = predefined(entity);
            if (decoded == null) {
                sb.append(c);
                i++;
                continue;
            }
            sb.append(decoded);
            i = semi + 1;
        }
        return sb.toString();
    }

    private static String predefined(String entity) {
        if ("amp".equals(entity)) {
            return "&";
        }
        if ("lt".equals(entity)) {
            return "<";
        }
        if ("gt".equals(entity)) {
            return ">";
        }
        if ("quot".equals(entity)) {
            return "\"";
        }
        if ("apos".equals(entity)) {
            return "'";
        }
        if (entity.startsWith("#")) {
            try {
                int cp = entity.startsWith("#x") || entity.startsWith("#X")
                        ? Integer.parseInt(entity.substring(2), 16)
                        : Integer.parseInt(entity.substring(1), 10);
                return new String(Character.toChars(cp));
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }
}
