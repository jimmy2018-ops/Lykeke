package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SourceUrl} 的 JVM 单测：地址解析、端口缺省、https、转义、两种认证形态。
 *
 * <p>这些用例对应「填错一个字就连不上、而界面上看不出为什么」的那些点：
 * 端口该不该补、{@code http://} 写不写、中文路径要不要转义、密码里的 {@code &} 会不会
 * 把查询串切断。
 */
public class SourceUrlTest {

    private static SourceConfig subsonic(String address, int port, String user, String password) {
        return new SourceConfig(SourceKind.SUBSONIC, "家里NAS", address, port, user, password);
    }

    // ---------------- 地址解析 ----------------

    /** 只写 IP：端口按类型默认值补。 */
    @Test
    public void bareHostUsesDefaultPort() {
        SourceUrl.Endpoint endpoint = SourceUrl.endpoint(subsonic("192.168.1.2", 0, "u", "p"));
        assertEquals("192.168.1.2", endpoint.host);
        assertEquals(4040, endpoint.port);
        assertEquals(false, endpoint.https);
        assertEquals("", endpoint.path);
    }

    /** Navidrome 的默认端口是 4533，不是 Subsonic 的 4040。 */
    @Test
    public void navidromeHasItsOwnDefaultPort() {
        SourceConfig config = new SourceConfig(SourceKind.NAVIDROME, "nas", "nas.local", 0, "u", "p");
        assertEquals(4533, SourceUrl.endpoint(config).port);
    }

    /** 地址里写的端口优先于默认值。 */
    @Test
    public void explicitPortWins() {
        assertEquals(8321, SourceUrl.endpoint(subsonic("nas.local:8321", 0, "u", "p")).port);
    }

    /** 配置里单独填的端口优先于地址里的默认值。 */
    @Test
    public void configPortWins() {
        assertEquals(9000, SourceUrl.endpoint(subsonic("nas.local", 9000, "u", "p")).port);
    }

    /** https 前缀被识别。 */
    @Test
    public void httpsSchemeDetected() {
        SourceUrl.Endpoint endpoint = SourceUrl.endpoint(subsonic("https://nas.example.com", 0, "u", "p"));
        assertTrue(endpoint.https);
        assertEquals("nas.example.com", endpoint.host);
        assertEquals(4040, endpoint.port);
    }

    /** http 前缀不会把 https 误判成 true。 */
    @Test
    public void httpSchemeIsNotHttps() {
        SourceUrl.Endpoint endpoint = SourceUrl.endpoint(subsonic("http://nas.local", 0, "u", "p"));
        assertEquals(false, endpoint.https);
    }

    /** 路径前缀保留（反向代理常把服务挂在 /music 下）。 */
    @Test
    public void pathPrefixKept() {
        SourceUrl.Endpoint endpoint = SourceUrl.endpoint(
                subsonic("https://home.example.com/music/", 0, "u", "p"));
        assertEquals("/music", endpoint.path);
        assertEquals("https://home.example.com:4040/music", SourceUrl.base(subsonic("https://home.example.com/music/", 0, "u", "p")));
    }

    /** IPv6 的方括号里含冒号，不能被当成端口分隔符。 */
    @Test
    public void ipv6HostKeepsBrackets() {
        SourceUrl.Endpoint endpoint = SourceUrl.endpoint(subsonic("[fe80::1]:8096", 0, "u", "p"));
        assertEquals("[fe80::1]", endpoint.host);
        assertEquals(8096, endpoint.port);
    }

    /** IPv6 不带端口时用默认值。 */
    @Test
    public void ipv6WithoutPortUsesDefault() {
        assertEquals(4040, SourceUrl.endpoint(subsonic("[::1]", 0, "u", "p")).port);
    }

    /** 端口越界（>65535）回落默认值，不会拼出一个非法 URL。 */
    @Test
    public void outOfRangePortFallsBack() {
        assertEquals(4040, SourceUrl.endpoint(subsonic("nas.local:70000", 0, "u", "p")).port);
    }

    /** 端口是空串（{@code nas.local:}）也回落默认值。 */
    @Test
    public void emptyPortFallsBack() {
        assertEquals(4040, SourceUrl.endpoint(subsonic("nas.local:", 0, "u", "p")).port);
    }

    /** 地址为空时没有任何端点。 */
    @Test
    public void emptyAddressHasNoEndpoint() {
        assertEquals(null, SourceUrl.endpoint(subsonic("", 0, "u", "p")));
    }

    /** 粘贴了一条带查询串的完整地址：问号之后的部分（凭据）丢掉，站点根仍是对的。 */
    @Test
    public void queryStringIsDropped() {
        SourceConfig config = subsonic("http://nas.local:4040?u=a&p=b", 0, "u", "p");
        assertEquals("http://nas.local:4040", SourceUrl.base(config));
    }

    /** 路径前缀不会被当作查询串丢掉（反向代理把服务挂在 /music 下时它是有效前缀）。 */
    @Test
    public void pathKeptWhenQueryRemoved() {
        SourceConfig config = subsonic("http://nas.local:4040/music?token=abc", 0, "u", "p");
        assertEquals("http://nas.local:4040/music", SourceUrl.base(config));
    }

    /** 地址大小写不影响解析（scheme 大小写不敏感）。 */
    @Test
    public void schemeIsCaseInsensitive() {
        assertTrue(SourceUrl.endpoint(subsonic("HTTPS://nas.local", 0, "u", "p")).https);
    }

    // ---------------- 转义 ----------------

    /** 中文与空格按 UTF-8 逐字节编码，空格是 %20 而不是 +。 */
    @Test
    public void encodeUsesPercentTwentyForSpace() {
        assertEquals("a%20b", SourceUrl.encode("a b"));
        assertEquals("A%20B", SourceUrl.encode("A B"));
    }

    /** 保留字符全部编码（{@code &} 必须编码，否则会把查询串切断）。 */
    @Test
    public void encodeReservedCharacters() {
        assertEquals("%26", SourceUrl.encode("&"));
        assertEquals("%3D", SourceUrl.encode("="));
        assertEquals("%2F", SourceUrl.encode("/"));
        assertEquals("%3F", SourceUrl.encode("?"));
        assertEquals("%23", SourceUrl.encode("#"));
        assertEquals("%2B", SourceUrl.encode("+"));
    }

    /** 未保留字符不编码（RFC 3986 §2.3）。 */
    @Test
    public void encodeLeavesUnreservedAlone() {
        assertEquals("Az09-._~", SourceUrl.encode("Az09-._~"));
    }

    /** 中文编码成大写十六进制的 UTF-8 字节。 */
    @Test
    public void encodeChinese() {
        assertEquals("%E5%AE%B6", SourceUrl.encode("家"));
    }

    /** {@code null} 与空串都编码成空串。 */
    @Test
    public void encodeNullIsEmpty() {
        assertEquals("", SourceUrl.encode(null));
        assertEquals("", SourceUrl.encode(""));
    }

    // ---------------- Subsonic ----------------

    /** 基本形态：/rest/<方法>.view + 固定参数。 */
    @Test
    public void subsonicApiShape() {
        String url = SourceUrl.subsonicApi(subsonic("192.168.1.2", 4040, "me", "pw"),
                "getAlbumList2", null);
        assertTrue(url.startsWith("http://192.168.1.2:4040/rest/getAlbumList2.view?u=me"));
        assertTrue(url.contains("&v=" + SourceUrl.SUBSONIC_API_VERSION));
        assertTrue(url.contains("&c=" + SourceUrl.CLIENT_NAME));
        assertTrue(url.contains("&f=json"));
    }

    /** 密码不出现在 URL 里：只有令牌 {@code t} 与盐 {@code s}。 */
    @Test
    public void subsonicNeverSendsPlaintextPassword() {
        String url = SourceUrl.subsonicApi(subsonic("nas", 0, "me", "TopSecret"), "ping", null);
        assertTrue(url.indexOf("TopSecret") < 0);
        assertTrue(url.indexOf("&t=") > 0);
        assertTrue(url.indexOf("&s=") > 0);
    }

    /** 令牌是 md5(密码 + 盐) 的 32 位小写十六进制。 */
    @Test
    public void subsonicTokenIsMd5OfPasswordPlusSalt() {
        String token = SourceUrl.subsonicToken("password", "abcdefgh");
        assertEquals(32, token.length());
        assertEquals(token.toLowerCase(java.util.Locale.US), token);
        // md5("passwordabcdefgh") = 04cf1ad341ea8e51d7bb314424276c38（外部算出，钉住算法口径）
        assertEquals("04cf1ad341ea8e51d7bb314424276c38", token);
        assertEquals(token, SourceUrl.subsonicToken("password", "abcdefgh"));
        assertTrue(!token.equals(SourceUrl.subsonicToken("password", "12345678")));
    }

    /** 空密码时只带 {@code u}，不带 {@code t}/{@code s}（匿名服务器）。 */
    @Test
    public void subsonicWithoutPasswordOmitsToken() {
        String url = SourceUrl.subsonicApi(subsonic("nas", 0, "", ""), "ping", null);
        assertTrue(url.indexOf("&t=") < 0);
        assertTrue(url.indexOf("&s=") < 0);
        assertTrue(url.indexOf("?u=&v=") > 0);
    }

    /** 额外参数被转义并拼在后面。 */
    @Test
    public void extraParamsAreEncoded() {
        java.util.Map<String, String> params = new java.util.LinkedHashMap<String, String>();
        params.put("id", "al 1&x");
        String url = SourceUrl.subsonicApi(subsonic("nas", 0, "u", "p"), "getAlbum", params);
        assertTrue(url.endsWith("&id=al%201%26x"));
    }

    /** 配置不完整时返回空串（调用方据此报「地址没填完」，而不是发一个坏请求）。 */
    @Test
    public void subsonicApiEmptyWhenNotConfigured() {
        assertEquals("", SourceUrl.subsonicApi(subsonic("", 0, "u", "p"), "ping", null));
        assertEquals("", SourceUrl.subsonicApi(subsonic("nas", 0, "u", "p"), "", null));
    }

    /** 端口没写时用默认端口拼进 URL。 */
    @Test
    public void subsonicApiUsesDefaultPort() {
        assertTrue(SourceUrl.base(subsonic("nas", 0, "u", "p")).endsWith(":4040"));
    }

    /** 盐长度为 8 个十六进制字符（Subsonic 要求至少 6）。 */
    @Test
    public void saltHasFixedLength() {
        String salt = SourceUrl.randomSalt();
        assertEquals(SourceUrl.SALT_LENGTH, salt.length());
        for (int k = 0; k < salt.length(); k++) {
            assertTrue(Character.digit(salt.charAt(k), 16) >= 0);
        }
    }

    // ---------------- Emby ----------------

    /** Emby 的列表地址形态（/emby/Items + 音频过滤 + 时长字段）。 */
    @Test
    public void embyItemsShape() {
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "emby", "192.168.1.3", 0, "u", "p");
        String url = SourceUrl.embyItems(config, 100);
        assertEquals("http://192.168.1.3:8096/emby/Items?Recursive=true&IncludeItemTypes=Audio"
                + "&Fields=RunTimeTicks&SortBy=SortName&SortOrder=Ascending&Limit=100", url);
    }

    /** limit <= 0 时不带 Limit 参数。 */
    @Test
    public void embyItemsWithoutLimit() {
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "emby", "nas", 0, "u", "p");
        assertTrue(SourceUrl.embyItems(config, 0).indexOf("&Limit=") < 0);
    }

    /** Emby 的认证头：Basic + X-Emby-Authorization。 */
    @Test
    public void embyHeadersCarryBasicAuth() {
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "emby", "nas", 0, "user", "pass");
        java.util.Map<String, String> headers = SourceUrl.embyHeaders(config);
        // base64("user:pass") = dXNlcjpwYXNz
        assertEquals("Basic dXNlcjpwYXNz", headers.get("Authorization"));
        assertTrue(headers.get("X-Emby-Authorization").contains("Client=\"Lykeke\""));
        assertEquals("application/json", headers.get("Accept"));
    }

    /** 用户名为空时不发 Authorization（匿名服务器）。 */
    @Test
    public void embyHeadersWithoutUserOmitAuthorization() {
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "emby", "nas", 0, "", "");
        assertEquals(null, SourceUrl.embyHeaders(config).get("Authorization"));
    }

    /** 头里也不能出现明文密码——Basic 是 base64，不是明文。 */
    @Test
    public void embyHeaderIsNotPlaintext() {
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "emby", "nas", 0, "u", "TopSecret");
        String header = SourceUrl.embyHeaders(config).get("Authorization");
        assertTrue(header.indexOf("TopSecret") < 0);
    }

    /** 设备标识稳定且长度固定（每次冷启动都一样，服务端不会堆幽灵设备）。 */
    @Test
    public void embyDeviceIdIsStable() {
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "emby", "nas", 0, "u", "p");
        String first = SourceUrl.deviceId(config);
        assertEquals(16, first.length());
        assertEquals(first, SourceUrl.deviceId(config));
        assertTrue(!first.equals(SourceUrl.deviceId(
                new SourceConfig(SourceKind.EMBY, "emby", "other", 0, "u", "p"))));
    }

    /** 空配置的 deviceId 不抛。 */
    @Test
    public void embyDeviceIdNullSafe() {
        assertEquals("0000000000000000", SourceUrl.deviceId(null));
    }

    /** Base64 的补齐分支（长度 1 / 2 的余数各走一次）。 */
    @Test
    public void base64Padding() {
        assertEquals("", SourceUrl.base64(new byte[0]));
        assertEquals("YQ==", SourceUrl.base64(new byte[] {'a'}));
        assertEquals("YWI=", SourceUrl.base64(new byte[] {'a', 'b'}));
        assertEquals("YWJj", SourceUrl.base64(new byte[] {'a', 'b', 'c'}));
    }

    /** 中文路径前缀进 URL 时按原样写（路径不是查询值，不做百分号编码）。 */
    @Test
    public void baseKeepsPathAsIs() {
        SourceConfig config = subsonic("nas.local/音乐库", 0, "u", "p");
        assertEquals("http://nas.local:4040/音乐库", SourceUrl.base(config));
    }

    /** 尾斜杠被去掉，不会拼出 {@code //rest/}。 */
    @Test
    public void trailingSlashesTrimmed() {
        SourceConfig config = subsonic("nas.local/music///", 0, "u", "p");
        assertEquals("http://nas.local:4040/music", SourceUrl.base(config));
    }
}
