package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>官方依据</b>（{@code https://www.subsonic.org/pages/api.jsp}，本轮实读）：
 * <ul>
 *   <li>{@code ping}：「Used to test connectivity with the server. Takes no extra parameters.
 *       Returns an empty {@code <subsonic-response>} element on success.」；</li>
 *   <li>错误码 40 / 41 / 50 / 60 / 70 的原文见 {@link SourceProbe#subsonicCodeText}；</li>
 *   <li>失败形态是 HTTP 200 + 正文 {@code status="failed"} + {@code <error code message/>}。</li>
 * </ul>
 *
 * <p>Emby 一侧打 {@code /emby/System/Info}：响应里带 {@code ServerName} / {@code Version}。
 */
public class SourceProbeTest {

    private static SourceConfig subsonic() {
        return new SourceConfig(SourceKind.SUBSONIC, "家里NAS", "192.168.1.2", 4040, "joe", "pw");
    }

    private static SourceConfig emby() {
        return new SourceConfig(SourceKind.EMBY, "EMBY", "192.168.1.3", 8096, "me", "pw");
    }

    /** 官方 {@code ping} 成功时的正文（JSON 形态，空 {@code subsonic-response}）。 */
    private static final String PING_OK =
            "{\"subsonic-response\":{\"status\":\"ok\",\"version\":\"1.16.1\"}}";

    /** 失败正文：HTTP 200 + {@code status=failed} + 一个 error 对象。 */
    private static String failed(int code, String message) {
        return "{\"subsonic-response\":{\"status\":\"failed\",\"version\":\"1.16.1\","
                + "\"error\":{\"code\":" + code + ",\"message\":\"" + message + "\"}}}";
    }

    // ---------------- 地址拼装 ----------------

    /** Subsonic 打 {@code /rest/ping}，带完整认证段与 {@code f=json}。 */
    @Test
    public void pingBuildsSubsonicRestPing() {
        String url = SourceUrl.ping(subsonic());
        assertTrue(url.startsWith("http://192.168.1.2:4040/rest/ping?u=joe&t="));
        assertTrue(url.endsWith("&v=" + SourceUrl.SUBSONIC_API_VERSION
                + "&c=" + SourceUrl.CLIENT_NAME + "&f=json"));
    }

    /** 密码档的 ping 用 {@code p=enc:}（第二档的测试连接同样要能过）。 */
    @Test
    public void pingFollowsPasswordAuthMode() {
        String url = SourceUrl.ping(subsonic().withAuthMode(SourceConfig.AuthMode.PASSWORD));
        assertTrue(url.contains("&p=enc:7077&"));       // "pw" → 70 77
        assertFalse(url.contains("&t="));
    }

    /** Emby 打 {@code /emby/System/Info}，且不带任何查询串。 */
    @Test
    public void pingBuildsEmbySystemInfo() {
        assertEquals("http://192.168.1.3:8096/emby/System/Info", SourceUrl.ping(emby()));
    }

    /** Emby 的探测要带认证头；Subsonic 不带（凭据在查询串里）。 */
    @Test
    public void pingHeadersOnlyForEmby() {
        assertTrue(SourceUrl.pingHeaders(subsonic()).isEmpty());
        assertTrue(SourceUrl.pingHeaders(null).isEmpty());
        assertTrue(SourceUrl.pingHeaders(emby()).containsKey("Authorization"));
    }

    /** 地址没填完时 {@code ping} 返回空串（不拼出半截地址去打网络）。 */
    @Test
    public void pingIsEmptyForBlankAddress() {
        assertEquals("", SourceUrl.ping(null));
        assertEquals("", SourceUrl.ping(SourceConfig.blank(SourceKind.SUBSONIC)));
    }

    // ---------------- 解析：成功 ----------------

    /** 官方成功形态：{@code status=ok} → 连通，并把服务器版本带出来。 */
    @Test
    public void parseOkReportsServerVersion() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(), JsonFetcher.Reply.ok(PING_OK));
        assertTrue(result.ok());
        assertEquals(0, result.code());
        assertTrue(result.message().contains("1.16.1"));
    }

    /** 没有 {@code version} 时也算连通（老服务端可能不带这个字段）。 */
    @Test
    public void parseOkWithoutVersion() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok("{\"subsonic-response\":{\"status\":\"ok\"}}"));
        assertTrue(result.ok());
        assertEquals("", result.message());
    }

    /** Emby 的成功形态：{@code ServerName} + {@code Version}。 */
    @Test
    public void parseEmbyOk() {
        SourceProbe.Result result = SourceProbe.parse(emby(), JsonFetcher.Reply.ok(
                "{\"ServerName\":\"客厅NAS\",\"Version\":\"4.8.3.0\",\"Id\":\"abc\"}"));
        assertTrue(result.ok());
        assertTrue(result.message().contains("客厅NAS"));
        assertTrue(result.message().contains("4.8.3.0"));
    }

    /** Emby 只有 {@code Id} 也算连通（说明对面确实是这台服务器）。 */
    @Test
    public void parseEmbyOkWithIdOnly() {
        assertTrue(SourceProbe.parse(emby(), JsonFetcher.Reply.ok("{\"Id\":\"abc\"}")).ok());
    }

    // ---------------- 解析：Subsonic 错误码 ----------------

    /** 40 =「Wrong username or password」，翻成「用户名或密码不对」。 */
    @Test
    public void code40IsBadCredentials() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok(failed(40, "Wrong username or password")));
        assertFalse(result.ok());
        assertEquals(40, result.code());
        assertTrue(result.message().contains("用户名或密码不对"));
        assertTrue(result.message().contains("Wrong username or password"));
    }

    /**
     * 41 =「Token authentication not supported for LDAP users」——<b>本轮第二档认证存在的理由</b>。
     *
     * <p>提示必须指向「把认证方式换成密码档」这个动作，否则用户看到 41 只能干瞪眼。
     */
    @Test
    public void code41TellsUserToSwitchToPasswordMode() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(), JsonFetcher.Reply.ok(
                failed(41, "Token authentication not supported for LDAP users.")));
        assertFalse(result.ok());
        assertEquals(41, result.code());
        assertTrue(result.message().contains("LDAP"));
        assertTrue(result.message().contains("密码"));
    }

    /** 50 =「User is not authorized for the given operation」。 */
    @Test
    public void code50IsForbidden() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok(failed(50, "User is not authorized")));
        assertFalse(result.ok());
        assertEquals(50, result.code());
        assertTrue(result.message().contains("权限"));
    }

    /** 60 = 服务器试用期结束（与本应用无关，提示要说清是服务端自己的事）。 */
    @Test
    public void code60IsTrialOver() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok(failed(60, "trial over")));
        assertFalse(result.ok());
        assertEquals(60, result.code());
        assertTrue(result.message().contains("试用期"));
    }

    /** 70 = 找不到（码表里有，也翻）。 */
    @Test
    public void code70IsNotFound() {
        assertTrue(SourceProbe.subsonicCodeText(70).contains("找不到"));
    }

    /** 码表之外的错误码：不编造含义，只带服务端原话。 */
    @Test
    public void unknownCodeKeepsServerMessage() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok(failed(99, "something odd")));
        assertFalse(result.ok());
        assertEquals(99, result.code());
        assertEquals("something odd", result.message());
    }

    /**
     * {@code status:failed} 但<b>没有</b> {@code error} 节点：不说「通用错误」（那是把
     * 「我看不懂」说成「服务器自己出错了」），只说「拒绝了，没给原因」。
     */
    @Test
    public void failureWithoutErrorNode() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok("{\"subsonic-response\":{\"status\":\"failed\"}}"));
        assertFalse(result.ok());
        assertEquals(0, result.code());
        assertTrue(result.message().contains("拒绝"));
        assertTrue(result.message().contains("没给"));
    }

    /** 正文不是 Subsonic 响应（例如地址指到了路由器首页）：说清「回的不是」。 */
    @Test
    public void nonSubsonicBodyIsRejected() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(), JsonFetcher.Reply.ok("<html>"));
        assertFalse(result.ok());
        assertTrue(result.message().contains("Subsonic"));
    }

    /** Emby 回了别的东西（不是那三个字段之一）：同样说清。 */
    @Test
    public void nonEmbyBodyIsRejected() {
        SourceProbe.Result result = SourceProbe.parse(emby(),
                JsonFetcher.Reply.ok("{\"status\":\"ok\"}"));
        assertFalse(result.ok());
        assertTrue(result.message().contains("Emby"));
    }

    // ---------------- 解析：网络层失败 ----------------

    /** 网络层失败（超时）：原话带出，不再加一层「连接失败」。 */
    @Test
    public void networkFailureKeepsReason() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.fail("连接超时（8 秒）"));
        assertFalse(result.ok());
        assertEquals("连接超时（8 秒）", result.message());
    }

    /** HTTP 401：补一句「用户名或密码不对」（Emby 走真 HTTP 码，这一档最常撞）。 */
    @Test
    public void http401ExplainsCredentials() {
        SourceProbe.Result result = SourceProbe.parse(emby(),
                JsonFetcher.Reply.httpError(401, "Unauthorized"));
        assertFalse(result.ok());
        assertTrue(result.message().contains("401"));
        assertTrue(result.message().contains("密码"));
    }

    /** HTTP 404：多半是路径前缀不对。 */
    @Test
    public void http404ExplainsPath() {
        SourceProbe.Result result = SourceProbe.parse(emby(),
                JsonFetcher.Reply.httpError(404, "Not Found"));
        assertTrue(result.message().contains("路径"));
    }

    /** 响应为 {@code null}（调用方没拿到回执）：给一句可执行的话，不抛。 */
    @Test
    public void nullReplyIsReported() {
        SourceProbe.Result result = SourceProbe.parse(subsonic(), null);
        assertFalse(result.ok());
        assertTrue(result.message().contains("地址"));
    }

    /** 空配置（地址没填）：说「没填完」，不假装连过。 */
    @Test
    public void nullConfigIsReported() {
        SourceProbe.Result result = SourceProbe.parse(null, JsonFetcher.Reply.ok(PING_OK));
        assertFalse(result.ok());
        assertTrue(result.message().contains("配置"));
    }

    /** 空正文（服务器回了 200 但一个字都没有）。 */
    @Test
    public void emptyBodyIsRejected() {
        assertFalse(SourceProbe.parse(subsonic(), JsonFetcher.Reply.ok("")).ok());
    }

    /** {@code toString} 不会露出密码（它可能被顺手打进日志）。 */
    @Test
    public void resultToStringIsSafe() {
        assertFalse(SourceProbe.parse(subsonic(),
                JsonFetcher.Reply.ok(PING_OK)).toString().contains("pw"));
    }
}
