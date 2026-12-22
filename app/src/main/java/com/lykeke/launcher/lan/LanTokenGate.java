package com.lykeke.launcher.lan;

import java.util.Random;

/**
 * 局域网传输的一次性口令（domain 层，纯 Java，零 android import）。
 *
 * <p><b>为什么要有它</b>：{@link LanTransferServer} 收文件、列清单、下载、<b>删除</b>四条路由
 * 原先只靠「同一 WiFi」隔离。收件目录里是用户自己拷进车机的文件，删除是不可撤销的破坏性动作，
 *
 * <p><b>口令放在路径前缀，不用 Cookie 也不用请求头</b>：{@code /t/<token>/}。
 * 手机浏览器打开的就是带前缀的那个地址，页面内所有链接与 fetch 一律写<b>相对路径</b>，
 * 前缀自动被浏览器带下去。若改成给每个 {@code href} 手拼 token，漏一处就破一个洞；
 * 相对路径的写法把「漏一处」这件事在结构上排除掉了。
 *
 * <p><b>每次服务启动重新生成</b>，不落盘：口令只活在本次会话里，停服再开旧书签自然失效。
 * 这是有意的——它是「本次打开」的凭证，不是设备身份。
 *
 * <p><b>比较必须常量时间</b>：逐字符异或后累积，不在任何一个字节不同时提前返回。
 * 提前返回会给攻击者一个按字节试错的计时侧信道；口令只有 {@value #TOKEN_LENGTH} 位，
 * 白送一个字节一位的进度实在没必要。
 *
 * <p><b>本类零 android import</b>，因此可以在 JVM 单测里把字符集、长度、比较、前缀解析
 * 与补斜杠判定逐条钉死，不需要模拟器。
 */
public final class LanTokenGate {

    /** 口令长度：8 位小写字母 + 数字，够挡住同网段的随手猜测，又能塞进路径不碍眼。 */
    static final int TOKEN_LENGTH = 8;

    /** 口令字符集：去掉易混的 0/O、1/l/I，用户肉眼抄写时不至于抄错一个字符。 */
    static final String ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";

    /** 令牌前缀的第一段：{@code /t/<token>/} 里的 {@code /t/}。 */
    static final String PREFIX_HEAD = "/t/";

    /** 空口令：服务尚未生成口令时的状态，任何比较都只能是 false。 */
    static final String EMPTY = "";

    private LanTokenGate() {
    }

    /**
     * 生成一个新口令。
     *
     * <p>全工程只允许这一处生成口令——{@link LanTransferServer} 在 {@code start()} 里调它，
     * 别处一律拿现成的那一份，免得出现两份随机逻辑各生成一份、页面显示的和校验用的不是同一个。
     *
     * @param random 随机源，测试可注入固定种子的 {@link Random}
     * @return {@value #TOKEN_LENGTH} 位口令，字符全部落在 {@link #ALPHABET} 内
     */
    public static String newToken(Random random) {
        Random source = random == null ? new Random() : random;
        StringBuilder sb = new StringBuilder(TOKEN_LENGTH);
        for (int i = 0; i < TOKEN_LENGTH; i++) {
            sb.append(ALPHABET.charAt(source.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /**
     * 常量时间比较两个口令。
     *
     * <p>逐字符异或累积，长度不等时也照样把短的一侧按 0 补齐走完，<b>不提前返回</b>。
     * 复杂度固定为 {@code max(len(a), len(b))}，与「第几位对不上」无关。
     *
     * @param expected  服务端当前口令；null / 空串时永远不通过
     * @param presented 请求带来的口令；null / 空串时永远不通过
     * @return 两者逐字节相同且非空
     */
    public static boolean matches(String expected, String presented) {
        if (expected == null || presented == null
                || expected.isEmpty() || presented.isEmpty()) {
            return false;
        }
        int diff = expected.length() ^ presented.length();
        int len = Math.max(expected.length(), presented.length());
        for (int i = 0; i < len; i++) {
            char a = i < expected.length() ? expected.charAt(i) : 0;
            char b = i < presented.length() ? presented.charAt(i) : 0;
            diff |= a ^ b;
        }
        return diff == 0;
    }

    /**
     * 口令对应的路径前缀。
     *
     * @param token 口令；null / 空串返回 {@code null}（没有口令就没有前缀）
     * @return {@code /t/<token>/}，恒以斜杠结尾
     */
    public static String prefixOf(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        return PREFIX_HEAD + token + "/";
    }

    /**
     * 把请求路径里的前缀剥掉，得到真正的路由。
     *
     * <p>例：口令 {@code abcd2345} 时，{@code /t/abcd2345/list} → {@code /list}，
     * {@code /t/abcd2345/} → {@code /}。<b>口令不对、前缀不全、整段缺失一律返回 null</b>，
     * 调用方据此回 403——这里不做任何「差不多就放行」的容错。
     *
     * @param path  请求路径（不含查询串）
     * @param token 服务端当前口令
     * @return 去掉前缀后的路由（以 {@code /} 开头）；无有效前缀返回 null
     */
    public static String routeOf(String path, String token) {
        String prefix = prefixOf(token);
        if (path == null || prefix == null || !path.startsWith(prefix)) {
            return null;
        }
        String rest = path.substring(prefix.length() - 1);      // 保留前缀末尾那根斜杠
        return rest.isEmpty() ? "/" : rest;
    }

    /**
     * 判断是否是「前缀对但少了结尾斜杠」的地址，需要 302 补斜杠。
     *
     * <p>手机浏览器地址栏里手敲 {@code /t/<token>} 是常态，不补斜杠的话页面里的相对路径
     * 会解析成 {@code /t/list}（前缀被吃掉一段），整页按钮全 403。补斜杠只补这一种情况：
     * 前缀完全正确、后面一个字符都不多。
     *
     * @param path  请求路径（不含查询串）
     * @param token 服务端当前口令
     * @return 该 302 到 {@code /t/<token>/} 时返回补好的地址；否则 null
     */
    public static String redirectOf(String path, String token) {
        String prefix = prefixOf(token);
        if (path == null || prefix == null) {
            return null;
        }
        String withoutSlash = prefix.substring(0, prefix.length() - 1);
        return withoutSlash.equals(path) ? prefix : null;
    }
}
