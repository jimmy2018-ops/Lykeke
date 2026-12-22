package com.lykeke.launcher.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>守的是三条不可放宽的底线：
 * <ol>
 *   <li><b>只认 http / https</b>：{@code file} / {@code content} / {@code javascript} /
 *       {@code intent} 一律拒绝。定时任务在后台自动触发，用户看不见，
 *       开一个口子就是一个常驻的自启动入口；</li>
 *   <li><b>必须能真的打开</b>：没有主机名的串（{@code https://}）与 URI 认不出主机的
 *       非 ASCII 域名一并拒绝，宁可让用户改写，也不往闹钟里塞一个必然失败的地址；</li>
 *   <li><b>拒绝要说清原因</b>：编辑页把 {@link UrlRules#describe} 原样弹给用户，
 *       「格式错误」与「协议不允许」是两回事。</li>
 * </ol>
 *
 * <p>纯 JVM：{@code java.net.URI} 是 JDK 自带，不需要任何 Android 运行时。
 */
public class UrlRulesTest {

    // ---------------- 合法 ----------------

    @Test
    public void httpsAndHttpAreAccepted() {
        assertEquals(UrlRules.OK, UrlRules.check("https://www.example.com"));
        assertEquals(UrlRules.OK, UrlRules.check("http://www.example.com"));
        assertTrue(UrlRules.isAllowed("https://www.example.com/a/b?c=1&d=2"));
        assertTrue(UrlRules.isAllowed("http://192.168.1.1:8080/admin"));
        assertTrue(UrlRules.isAllowed("https://example.com/#frag"));
    }

    /** 大小写不敏感：用户手打 HTTP:// 也认。 */
    @Test
    public void schemeIsCaseInsensitive() {
        assertTrue(UrlRules.isAllowed("HTTPS://www.example.com"));
        assertTrue(UrlRules.isAllowedScheme("Http"));
        assertTrue(UrlRules.isAllowedScheme("https"));
    }

    /** 省略协议时补 https（白名单内的协议，不构成口子）。 */
    @Test
    public void missingSchemeIsCompletedWithHttps() {
        assertEquals("https://www.example.com", UrlRules.normalize("www.example.com"));
        assertTrue(UrlRules.isAllowed("www.example.com"));
        assertEquals("https://www.example.com", UrlRules.normalize("  www.example.com  "));
    }

    /**
     *
     * <p>RFC 3986 允许协议名含点，{@code example.com:8080} 会被 URI 解析成
     * 「协议 example.com」。用户只是写了主机 + 端口，应当补 https 放行。
     * 反过来，{@code tel:12345} / {@code data:xxx} 这类含数字的真协议不含点，
     * 不能被误判成 host:port 而放进来。
     */
    @Test
    public void hostWithPortIsNotMistakenForAScheme() {
        assertEquals("https://example.com:8080", UrlRules.normalize("example.com:8080"));
        assertTrue(UrlRules.isAllowed("example.com:8080"));
        assertEquals("https://example.com:8080/a?b=1",
                UrlRules.normalize("example.com:8080/a?b=1"));
        // 反向：不含点的真协议仍然被拒，不会因为「冒号后是数字」蒙混过关
        assertEquals(UrlRules.BAD_SCHEME, UrlRules.check("tel:12345"));
        assertEquals(UrlRules.BAD_SCHEME, UrlRules.check("data:123"));
    }

    // ---------------- 非法协议（安全底线） ----------------

    @Test
    public void dangerousSchemesAreRejected() {
        String[] blocked = {
                "file:///etc/passwd",
                "content://com.android.providers.media/external/audio/1",
                "javascript:alert(1)",
                "intent://scan/#Intent;scheme=zxing;end",
                "data:text/html;base64,PHNjcmlwdD4=",
                "ftp://example.com/x",
                "tel:10086",
                "sms:10086",
        };
        for (String url : blocked) {
            assertEquals("必须拒绝：" + url, UrlRules.BAD_SCHEME, UrlRules.check(url));
            assertFalse(UrlRules.isAllowed(url));
        }
    }

    /** 拒绝理由必须说清是协议问题，而不是含糊的「格式错误」。 */
    @Test
    public void badSchemeReasonMentionsHttp() {
        String reason = UrlRules.describe(UrlRules.BAD_SCHEME);
        assertTrue(reason, reason.contains("http"));
        assertTrue(reason, reason.contains("https"));
    }

    // ---------------- 空与格式错 ----------------

    @Test
    public void emptyInputIsRejected() {
        assertEquals(UrlRules.EMPTY, UrlRules.check(null));
        assertEquals(UrlRules.EMPTY, UrlRules.check(""));
        assertEquals(UrlRules.EMPTY, UrlRules.check("   "));
        assertFalse(UrlRules.isAllowed(""));
        assertFalse(UrlRules.isAllowed(null));
    }

    /** 乱码：无协议、不像主机名，既补不上协议也解析不出主机。 */
    @Test
    public void garbageIsRejected() {
        assertEquals(UrlRules.MALFORMED, UrlRules.check("乱码"));
        assertFalse(UrlRules.isAllowed("乱码"));
        assertEquals(UrlRules.MALFORMED, UrlRules.check("https://a b.com"));
        assertEquals(UrlRules.MALFORMED, UrlRules.check("https://"));
    }
    /**
     * 有协议但没主机：必须单独判出来。
     *
     * <p>{@code http:///path} 会被 {@code URI} 解析成一个「协议对、主机为空」的串，
     * 此时若只看协议就会放行，到点必然跳转失败——所以主机这一项必须单独查。
     * （{@code http://} 这种连解析都过不了的，走 {@link UrlRules#MALFORMED}。）
     */
    @Test
    public void schemeOnlyHasNoHost() {
        assertEquals(UrlRules.NO_HOST, UrlRules.check("http:///path"));
        assertFalse(UrlRules.isAllowed("http:///path"));
        assertEquals(UrlRules.MALFORMED, UrlRules.check("http://"));
    }

    /** 非 ASCII 域名：URI 认不出主机，按「拿不准就拒绝」处理。 */
    @Test
    public void nonAsciiHostIsRejected() {
        assertEquals(UrlRules.NO_HOST, UrlRules.check("https://例子.测试"));
    }

    @Test
    public void tooLongIsRejected() {
        StringBuilder sb = new StringBuilder("https://www.example.com/");
        while (sb.length() <= UrlRules.MAX_LENGTH) {
            sb.append('a');
        }
        assertEquals(UrlRules.TOO_LONG, UrlRules.check(sb.toString()));
    }

    // ---------------- 说明与脱敏 ----------------

    @Test
    public void describeIsHumanReadableForEveryCode() {
        int[] codes = {UrlRules.EMPTY, UrlRules.BAD_SCHEME, UrlRules.MALFORMED,
                UrlRules.NO_HOST, UrlRules.TOO_LONG};
        for (int code : codes) {
            String reason = UrlRules.describe(code);
            assertFalse("码 " + code + " 必须有人话说明", reason.trim().isEmpty());
            assertFalse("不许把 API / SDK 字样漏给用户", reason.contains("API"));
        }
        assertEquals("判定通过不该有提示", "", UrlRules.describe(UrlRules.OK));
    }

    /** 日志只吐主机名：路径与查询串可能带一次性令牌。 */
    @Test
    public void hostOfStripsPathAndQuery() {
        assertEquals("www.example.com",
                UrlRules.hostOf("https://www.example.com/path?token=secret"));
        assertEquals("", UrlRules.hostOf("乱码"));
        assertEquals("example.com", UrlRules.hostOf("example.com/x"));
    }
}
