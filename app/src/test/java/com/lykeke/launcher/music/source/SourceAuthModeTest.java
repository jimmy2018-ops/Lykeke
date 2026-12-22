package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>每条断言都对着官方文档</b>（{@code https://www.subsonic.org/pages/api.jsp}，
 * 本轮实读）：
 * <ul>
 *   <li>参数表：「{@code p} · The password, either in clear text or hex-encoded with a
 *       {@code "enc:"} prefix.」；</li>
 *   <li>Authentication 一节的两个样例：{@code p=sesame} 与 {@code p=enc:736573616d65}；</li>
 *   <li>「{@code *}) Either p or both t and s must be specified.」——两档互斥；</li>
 *   <li>错误码「41 · Token authentication not supported for LDAP users.」；</li>
 *   <li>令牌算法「token = md5(password + salt)」「Treat the strings as UTF-8 encoded」。</li>
 * </ul>
 *
 * <p><b>本类钉死的两条红线</b>：①密码档只发 {@code enc:} 形态，<b>明文 {@code p=} 永远不出现</b>；
 * ②密码档不带 {@code t}/{@code s}（否则服务端按哪一套判都说不清）。
 */
public class SourceAuthModeTest {

    /** 固定盐：只在本测试里替换掉随机盐，让令牌档 URL 可以逐字断言。 */
    private static final String SALT = "1a2b3c4d";

    private static SourceConfig subsonic(String password, SourceConfig.AuthMode mode) {
        return new SourceConfig(SourceKind.SUBSONIC, "家里NAS", "192.168.1.2", 4040,
                "joe", password, mode);
    }

    private static SourceConfig token() {
        return subsonic("sesame", SourceConfig.AuthMode.TOKEN);
    }

    private static SourceConfig password() {
        return subsonic("sesame", SourceConfig.AuthMode.PASSWORD);
    }

    /** 把随机盐换成固定盐，供令牌档逐字断言。 */
    private static String withFixedSalt(String url) {
        int start = url.indexOf("&s=");
        if (start < 0) {
            return url;
        }
        String salt = url.substring(start + 3);
        salt = salt.substring(0, salt.indexOf('&'));
        return url.replace("&s=" + salt, "&s=" + SALT)
                .replace("&t=" + SourceUrl.subsonicToken("sesame", salt),
                        "&t=" + SourceUrl.subsonicToken("sesame", SALT));
    }

    // ---------------- hex() ----------------

    /**
     * 官方样例逐字复现：密码 {@code sesame} → {@code 736573616d65}。
     *
     * <p>这条是整轮认证改动的锚点。官方写的是 {@code p=enc:736573616d65}，
     * 我们拼出来必须一个字符都不差，否则服务端解出的密码就不是 {@code sesame}。
     */
    @Test
    public void hexMatchesOfficialSample() {
        assertEquals("736573616d65", SourceUrl.hex("sesame"));
    }

    /** 小写十六进制（官方令牌一节要求「using lower case characters for the hex values」）。 */
    @Test
    public void hexIsLowerCase() {
        // 'A' = 0x41、'F' = 0x46：十六进制里出现 A~F 时必须是 a~f
        assertEquals("4146", SourceUrl.hex("AF"));
        assertEquals("0a", SourceUrl.hex("\n"));
    }

    /** 中文密码按 UTF-8 逐字节编码（「家」= E5 AE B6）。 */
    @Test
    public void hexEncodesUtf8() {
        assertEquals("e5aeb6", SourceUrl.hex("家"));
    }

    /** 空串与 {@code null} 都得到空串（不抛、也不产出 {@code enc:} 这样的半截凭据）。 */
    @Test
    public void hexHandlesEmpty() {
        assertEquals("", SourceUrl.hex(""));
        assertEquals("", SourceUrl.hex(null));
    }

    /** 非 ASCII 符号不被当成控制字符吞掉（emoji 是 4 字节）。 */
    @Test
    public void hexEncodesSupplementaryChar() {
        assertEquals("f09f8eb5", SourceUrl.hex("\uD83C\uDFB5"));
    }

    // ---------------- 令牌档（现状不变） ----------------

    /**
     * 令牌档整串形态：
     * <pre>
     * http://192.168.1.2:4040/rest/ping?u=joe&amp;t=…&amp;s=1a2b3c4d&amp;v=1.16.1&amp;c=LynkCo&amp;f=json
     * </pre>
     */
    @Test
    public void tokenModePutsTokenAndSalt() {
        String url = withFixedSalt(SourceUrl.ping(token()));
        assertEquals("http://192.168.1.2:4040/rest/ping?u=joe"
                + "&t=" + SourceUrl.subsonicToken("sesame", SALT) + "&s=" + SALT
                + "&v=" + SourceUrl.SUBSONIC_API_VERSION
                + "&c=" + SourceUrl.CLIENT_NAME + "&f=json", url);
    }

    /** 令牌档里不出现 {@code p=}（两档互斥，同时带两套凭据服务端会挑一个，行为不可控）。 */
    @Test
    public void tokenModeHasNoPasswordParam() {
        assertFalse(SourceUrl.ping(token()).contains("&p="));
    }

    // ---------------- 密码档（本轮新增） ----------------

    /**
     * 密码档整串形态：{@code p=enc:<hex>}，且<b>不带</b> {@code t}/{@code s}。
     *
     * <p>样例：
     * <pre>
     * http://192.168.1.2:4040/rest/ping?u=joe&amp;p=enc:736573616d65&amp;v=1.16.1&amp;c=LynkCo&amp;f=json
     * </pre>
     */
    @Test
    public void passwordModeUsesEncHex() {
        String url = SourceUrl.ping(password());
        assertEquals("http://192.168.1.2:4040/rest/ping?u=joe&p=enc:736573616d65"
                + "&v=" + SourceUrl.SUBSONIC_API_VERSION
                + "&c=" + SourceUrl.CLIENT_NAME + "&f=json", url);
    }

    /** 密码档里 <b>没有</b> {@code t} / {@code s}（互斥；见官方「Either p or both t and s」）。 */
    @Test
    public void passwordModeHasNoTokenOrSalt() {
        String url = SourceUrl.ping(password());
        assertFalse(url.contains("&t="));
        assertFalse(url.contains("&s="));
    }

    /** 密码档里<b>绝不出现明文密码</b>（本轮红线）。 */
    @Test
    public void passwordModeNeverSendsCleartext() {
        String url = SourceUrl.ping(password());
        assertFalse("明文密码不该出现在 URL 里", url.contains("sesame"));
        assertTrue(url.contains("p=enc:"));
    }

    /** 流地址也按档分流：密码档的 {@code /rest/stream} 同样带 {@code enc:}。 */
    @Test
    public void streamFollowsAuthMode() {
        String url = SourceUrl.subsonicStream(password(), "al1");
        assertTrue(url.startsWith("http://192.168.1.2:4040/rest/stream?u=joe&p=enc:736573616d65&"));
        assertFalse(url.contains("&t="));
        assertTrue(url.endsWith("&id=al1&maxBitRate=0&format=raw"));
    }

    /** 列表接口也按档分流（{@code getAlbumList2}）。 */
    @Test
    public void apiFollowsAuthMode() {
        String url = SourceUrl.subsonicApi(password(), "getAlbumList2", null);
        assertTrue(url.contains("&p=enc:736573616d65&"));
        assertFalse(url.contains("&t="));
    }

    /** 中文密码在密码档里同样按 UTF-8 编码（不出现百分号转义的原文）。 */
    @Test
    public void passwordModeEncodesChinesePassword() {
        String url = SourceUrl.ping(subsonic("家", SourceConfig.AuthMode.PASSWORD));
        assertTrue(url.contains("&p=enc:e5aeb6&"));
    }

    /** 空密码：两档都不带任何凭据段（匿名访问只要 u/v/c/f）。 */
    @Test
    public void blankPasswordDropsCredentialInBothModes() {
        String byToken = SourceUrl.ping(subsonic("", SourceConfig.AuthMode.TOKEN));
        String byPassword = SourceUrl.ping(subsonic("", SourceConfig.AuthMode.PASSWORD));
        assertFalse(byToken.contains("&t="));
        assertFalse(byToken.contains("&p="));
        assertFalse(byPassword.contains("&t="));
        assertFalse("空密码不该拼出 enc: 半截", byPassword.contains("&p="));
        assertEquals(byToken, byPassword);          // 空密码时两档逐字相同
    }

    /** 密码里带 {@code &} / {@code =} 也不会切断查询串（hex 本身安全，但转义路径照走一遍）。 */
    @Test
    public void passwordWithSpecialCharsIsSafe() {
        String url = SourceUrl.ping(subsonic("a&b=c", SourceConfig.AuthMode.PASSWORD));
        assertTrue(url.contains("&p=enc:6126623d63&"));
        assertFalse(url.contains("a&b=c"));
    }

    // ---------------- 选档落盘往返 ----------------

    /** 枚举落盘 token 稳定（改显示名不影响落盘）。 */
    @Test
    public void authModeTokensAreStable() {
        assertEquals("token", SourceConfig.AuthMode.TOKEN.id());
        assertEquals("password", SourceConfig.AuthMode.PASSWORD.id());
    }

    /** 缺失 / 空 / 不认识的 auth 一律回落 TOKEN（老配置零迁移）。 */
    @Test
    public void unknownAuthFallsBackToToken() {
        assertEquals(SourceConfig.AuthMode.TOKEN, SourceConfig.AuthMode.parse(null));
        assertEquals(SourceConfig.AuthMode.TOKEN, SourceConfig.AuthMode.parse(""));
        assertEquals(SourceConfig.AuthMode.TOKEN, SourceConfig.AuthMode.parse("   "));
        assertEquals(SourceConfig.AuthMode.TOKEN, SourceConfig.AuthMode.parse("apikey"));
    }

    /** 大小写与首尾空白都认。 */
    @Test
    public void authModeParseIsCaseInsensitive() {
        assertEquals(SourceConfig.AuthMode.PASSWORD, SourceConfig.AuthMode.parse("PASSWORD"));
        assertEquals(SourceConfig.AuthMode.PASSWORD, SourceConfig.AuthMode.parse(" password "));
    }

    /** 选档落盘往返：存进去什么、读回来就是什么。 */
    @Test
    public void authModeSurvivesRoundTrip() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        assertTrue(store.add(password()));
        assertEquals(SourceConfig.AuthMode.PASSWORD, new SourceStore(media).all().get(0).authMode());
    }

    /** 落盘串里真有 {@code "auth":"password"} 这一项（不是只活在内存在）。 */
    @Test
    public void authModeIsPersisted() {
        FakeSourceStore media = new FakeSourceStore();
        new SourceStore(media).add(password());
        assertTrue(media.raw(SourceStore.KEY).contains("\"auth\":\"password\""));
    }

    /** 令牌档也写出 {@code "auth":"token"}（省略键与「值是默认」是两件事）。 */
    @Test
    public void tokenModeIsPersistedToo() {
        FakeSourceStore media = new FakeSourceStore();
        new SourceStore(media).add(token());
        assertTrue(media.raw(SourceStore.KEY).contains("\"auth\":\"token\""));
    }

    @Test
    public void legacyConfigWithoutAuthIsToken() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, "{\"version\":1,\"sources\":[{\"kind\":\"subsonic\","
                + "\"name\":\"老配置\",\"address\":\"nas.local\",\"port\":4040,"
                + "\"user\":\"me\",\"secret\":\"oldPlain\"}]}");
        SourceConfig read = new SourceStore(media).all().get(0);
        assertEquals(SourceConfig.AuthMode.TOKEN, read.authMode());
        assertEquals("oldPlain", read.password());
    }

    /** 换档位：造新对象、原来那个不动。 */
    @Test
    public void withAuthModeReturnsNewObject() {
        SourceConfig original = token();
        SourceConfig changed = original.withAuthMode(SourceConfig.AuthMode.PASSWORD);
        assertEquals(SourceConfig.AuthMode.TOKEN, original.authMode());
        assertEquals(SourceConfig.AuthMode.PASSWORD, changed.authMode());
        assertNotEquals(original, changed);
        assertEquals(original.password(), changed.password());   // 换档不丢密码
        assertEquals(original.identity(), changed.identity());   // 换档不算另一台服务器
    }

    /** 换成本档返回自己（不做无意义的复制）。 */
    @Test
    public void withSameAuthModeReturnsSelf() {
        SourceConfig config = token();
        assertTrue(config == config.withAuthMode(SourceConfig.AuthMode.TOKEN));
    }
    /** {@code null} 档位等于令牌档（不造出一个「不认证」的第三态）。 */
    @Test
    public void nullAuthModeMeansToken() {
        assertEquals(SourceConfig.AuthMode.TOKEN,
                subsonic("pw", null).authMode());
        assertEquals(SourceConfig.AuthMode.TOKEN,
                password().withAuthMode(null).authMode());
    }

    /** 换密码保留档位；换名字也保留档位。 */
    @Test
    public void passwordAndNameChangeKeepMode() {
        SourceConfig config = password();
        assertEquals(SourceConfig.AuthMode.PASSWORD, config.withPassword("n").authMode());
        assertEquals(SourceConfig.AuthMode.PASSWORD, config.renamed("新名").authMode());
    }

    /** {@code toString} 带档位、不带密码（它进日志）。 */
    @Test
    public void toStringMentionsModeButNotPassword() {
        String text = password().toString();
        assertTrue(text.contains("password"));
        assertFalse(text.contains("sesame"));
        assertFalse(token().toString().contains("sesame"));
    }

    /** 改档位会触发一次落盘（不是「内容没变」被幂等挡掉）。 */
    @Test
    public void changingModeIsWrittenToDisk() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        store.add(token());
        int writes = media.writes();
        assertTrue(store.update(token().withAuthMode(SourceConfig.AuthMode.PASSWORD)));
        assertEquals(writes + 1, media.writes());
    }
}
