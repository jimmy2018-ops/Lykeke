package com.lykeke.launcher.cloud;

/**
 * WebDAV 路径的拼接、规范化与穿越校验（domain 层纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么这些必须是纯函数</b>：路径拼接是 WebDAV 客户端里唯一「错了会越权」的地方——
 * 拼错一段就可能从 {@code /music} 跑到 {@code /} 甚至跳出根目录。把它做成纯函数，
 * 就能在 JVM 上把穿越用例全部钉死，不必起服务器。
 *
 * <p><b>口径</b>：
 * <ul>
 *   <li>服务器根是 {@code "/"}；进入条目一律以 {@code "/"} 开头；</li>
 *   <li>目录路径<b>不带</b>结尾斜杠（{@code /music/rock} 而不是 {@code /music/rock/}）——
 *       请求时由 {@link #propfindHref} 补上，避免两套形态在缓存键里并存；</li>
 *   <li>{@code .} 段被忽略、{@code ..} 段被消解（越过根的 {@code ..} 按 RFC 3986 丢弃）；
 *       真正的越权守卫是 {@link #isInside}——服务端返回的条目必须落在用户配的根目录下。</li>
 * </ul>
 */
public final class WebDavPath {

    /** 字段/路径分隔用的控制字符（用作指纹拼接分隔，见 CloudFingerprint）。 */
    private static final char SEG = '/';

    private WebDavPath() {
    }

    /**
     * 深链接目标：把当前目录与一个条目名拼成绝对路径（不请求，只算术）。
     *
     * @param dir      当前目录绝对路径（{@code "/"} 或 {@code "/a/b"}）
     * @param childName 条目名（不含 {@code /}）
     * @return 拼好的路径；入参非法时返回 {@code null}
     */
    public static String child(String dir, String childName) {
        if (childName == null || childName.isEmpty()
                || childName.indexOf(SEG) >= 0 || ".".equals(childName) || "..".equals(childName)) {
            return null;
        }
        return normalize(joinRaw(dir, childName));
    }

    /**
     * 上一级目录。
     *
     * @param dir 当前目录
     * @return 父目录；已在根时返回 {@code "/"}；入参非法返回 {@code null}
     */
    public static String parent(String dir) {
        String norm = normalize(dir);
        if (norm == null) {
            return null;
        }
        if ("/".equals(norm) || norm.isEmpty()) {
            return "/";
        }
        int cut = norm.lastIndexOf(SEG);
        return cut <= 0 ? "/" : norm.substring(0, cut);
    }

    /** 是否根目录。 */
    public static boolean isRoot(String dir) {
        return "/".equals(normalize(dir));
    }

    /**
     * 规范化：补前导 {@code /}、消 {@code //}、消 {@code .}、消 {@code ..}、去尾斜杠。
     *
     * <p><b>{@code ..} 越过根怎么处理</b>：按 RFC 3986 §5.2.4 的 remove_dot_segments 口径，
     * 绝对路径上越过根的 {@code ..} <b>不报错，直接丢弃</b>——{@code /a/../../b} 等于 {@code /b}。
     * 返回 null 会逼调用方到处写 null 分支，而这条路是**用户自己输入的服务端路径**，
     * 越不过根就没有威胁。真正的越权守卫是 {@link #isInside(String, String)}
     * （服务端返回的条目必须落在用户配的根目录下），那条才是硬边界。
     *
     * @param raw 原始路径
     * @return 规范化路径；{@code null} / 空串 = {@code "/"}
     */
    public static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "/";
        }
        String[] parts = raw.split("/", -1);
        java.util.List<String> stack = new java.util.ArrayList<String>(parts.length);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!stack.isEmpty()) {
                    stack.remove(stack.size() - 1);
                }
                continue;
            }
            stack.add(part);
        }
        if (stack.isEmpty()) {
            return "/";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 1);
        for (String part : stack) {
            sb.append(SEG).append(part);
        }
        return sb.toString();
    }

    /**
     * 判断 {@code target} 是否落在 {@code base} 之内（含 base 自身）。
     *
     * <p>用于「用户配了根目录，服务端返回的条目必须在这个根下面」这条守卫——
     * 防的是「服务端/中间人把我们带到别的目录」。
     *
     * @param base   允许的根目录
     * @param target 待检路径
     * @return 是否在根内；任一入参非法时返回 false
     */
    public static boolean isInside(String base, String target) {
        // 越权守卫必须 fail-closed：根目录缺失/为空时一律拒绝，绝不因为
        // normalize(null) == "/" 就把「没有根」当成「根是 /、一切都放行」。
        if (base == null || base.isEmpty() || target == null) {
            return false;
        }
        String b = normalize(base);
        String t = normalize(target);
        if (b == null || t == null) {
            return false;
        }
        if ("/".equals(b)) {
            return true;
        }
        return t.equals(b) || t.startsWith(b + SEG);
    }

    /**
     * PROPFIND 请求要用的 href：目录补结尾斜杠（RFC 4918 惯例，多数服务端据此区分集合与文件）。
     *
     * @param dir 目录规范路径
     * @return 以 {@code /} 结尾的路径
     */
    public static String propfindHref(String dir) {
        String norm = normalize(dir);
        if (norm == null) {
            return null;
        }
        return norm.endsWith("/") ? norm : norm + SEG;
    }

    /**
     * 把服务器返回的 href 还原成「规范化路径」。
     *
     * <p>PROPFIND 响应里的 {@code <d:href>} 可能是三种形态，都要认：
     * <ol>
     *   <li>绝对 URL：{@code https://nas.local:5006/music/a.mp3}</li>
     *   <li>绝对路径：{@code /dav/music/a.mp3}</li>
     *   <li>百分号编码：{@code /dav/music/%E5%91%A8%E6%9D%B0%E4%BC%A6.mp3}</li>
     * </ol>
     *
     * @param href  原始 href
     * @param basePath 服务器基准路径（如 {@code /dav}），用于剥前缀；可为空
     * @return 规范化后的路径；无法解析返回 {@code null}
     */
    public static String fromHref(String href, String basePath) {
        if (href == null || href.isEmpty()) {
            return null;
        }
        String s = href.trim();
        int schemeEnd = s.indexOf("://");
        if (schemeEnd > 0) {
            int pathStart = s.indexOf(SEG, schemeEnd + 3);
            s = pathStart < 0 ? "/" : s.substring(pathStart);
        }
        int query = s.indexOf('?');
        if (query >= 0) {
            s = s.substring(0, query);
        }
        int hash = s.indexOf('#');
        if (hash >= 0) {
            s = s.substring(0, hash);
        }
        s = percentDecode(s);
        String base = normalize(basePath);
        if (base != null && !"/".equals(base) && isInside(base, normalize(s))) {
            String stripped = normalize(s).substring(base.length());
            s = stripped.isEmpty() ? "/" : stripped;
        }
        return normalize(s);
    }

    /**
     * 取最后一段作为显示名（已百分号解码）。
     *
     * @param path 规范化路径
     * @return 最后一段；根目录返回 {@code "/"}
     */
    public static String nameOf(String path) {
        String norm = normalize(path);
        if (norm == null || "/".equals(norm)) {
            return "/";
        }
        return norm.substring(norm.lastIndexOf(SEG) + 1);
    }

    /**
     * 百分号解码（UTF-8）。JDK 的 {@code URLDecoder} 会把 {@code +} 解成空格，
     * 这在路径里是**错的**（文件名可以含 {@code +}），所以自己解。
     *
     * @param s 已编码串
     * @return 解码串；非法编码原样返回（不抛异常）
     */
    static String percentDecode(String s) {
        if (s == null || s.indexOf('%') < 0) {
            return s;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = hexOf(s.charAt(i + 1));
                int lo = hexOf(s.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 3;
                    continue;
                }
            }
            byte[] raw = String.valueOf(c).getBytes(java.nio.charset.Charset.forName("UTF-8"));
            out.write(raw, 0, raw.length);
            i++;
        }
        return new String(out.toByteArray(), java.nio.charset.Charset.forName("UTF-8"));
    }

    private static int hexOf(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static String joinRaw(String dir, String childName) {
        String base = normalize(dir);
        if (base == null) {
            return null;
        }
        return "/".equals(base) ? "/" + childName : base + SEG + childName;
    }
}
