package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.cloud.ExoPlayback;

import org.junit.Test;

/**
 *
 * <p><b>本类的每条断言都对着官方文档的原文</b>，不靠记忆：
 * <ul>
 *   <li>Subsonic：{@code https://www.subsonic.org/pages/api.jsp} 的 {@code stream} 一节；
 *       「{@code /rest/stream}」「{@code id} required」「{@code format=raw} 不转码」
 *       「Returns binary data on success」；</li>
 *   <li>Emby：{@code https://dev.emby.media/doc/restapi/Audio-Streaming.html}；
 *       legacy「{@code /Audio/{Id}/stream}」与别名「{@code /Audio/{Id}/stream.{Container}}」、
 *       「Generally, it is recommend to use a url with a file extension…」、
 *       「Item Id and MediaSourceId are the only required parameters」、
 *       「To direct stream an audio file, simply use the static=true parameter」、
 *       Universal 那条的 {@code UserId} / {@code DeviceId} / {@code MaxStreamingBitrate} /
 *       {@code PlaySessionId} 是 required；</li>
 *   <li>Emby 的用户列表：{@code https://swagger.emby.media/openapi.json} 里
 *       {@code /Users}（array&lt;UserDto&gt;，Requires authentication as user）、
 *       {@code /Users/Public}（No authentication required）；
 *       而 {@code BaseItemDto} 的 138 个属性里<b>没有</b> {@code UserId}
 *       （{@code UserItemDataDto} 也只有 {@code ItemId}），故用户 id 必须另取。</li>
 * </ul>
 *
 * <p>样例 URL 逐字写在 {@link #subsonicStreamExactShape} 与
 * {@link #embyStreamWithSuffixExactShape} 里，用「整串相等」而不是「contains」，
 * 这样拼错任何一个参数名、顺序或分隔符都会当场红。
 */
public class SourceStreamTest {

    /** 固定盐：只在本测试里替换掉随机盐，让 URL 可以逐字断言。 */
    private static final String SALT = "1a2b3c4d";

    private static SourceConfig subsonic() {
        return new SourceConfig(SourceKind.SUBSONIC, "家里NAS", "192.168.1.2", 4040, "me", "pw");
    }

    private static SourceConfig navidrome() {
        return new SourceConfig(SourceKind.NAVIDROME, "nav", "nas.local", 0, "me", "pw");
    }

    private static SourceConfig emby() {
        return new SourceConfig(SourceKind.EMBY, "EMBY", "192.168.1.3", 8096, "me", "pw");
    }

    private static final String USER_ID = "e8837bc1-ad67-520e-8cd2-f629e3155721";

    /** 把随机盐换成固定盐（只为可断言，不改被测逻辑的分支）。 */
    private static String withFixedSalt(String url) {
        String salt = url.substring(url.indexOf("&s=") + 3);
        salt = salt.substring(0, salt.indexOf('&'));
        return url.replace("&s=" + salt, "&s=" + SALT)
                .replace("&t=" + SourceUrl.subsonicToken("pw", salt),
                        "&t=" + SourceUrl.subsonicToken("pw", SALT));
    }

    // ---------------- Subsonic / Navidrome 流地址 ----------------

    /**
     * 整串形态：{@code /rest/stream} + 认证段 + {@code &id=} + {@code &maxBitRate=0&format=raw}。
     *
     * <p>样例（盐固定成 {@code 1a2b3c4d}）：
     * <pre>
     * http://192.168.1.2:4040/rest/stream?u=me&t=…&s=1a2b3c4d
     *     &v=1.16.1&c=LynkCo&f=json&id=al1&maxBitRate=0&format=raw
     * </pre>
     */
    @Test
    public void subsonicStreamExactShape() {
        String url = withFixedSalt(SourceUrl.subsonicStream(subsonic(), "al1"));
        assertEquals("http://192.168.1.2:4040/rest/stream?u=me"
                + "&t=" + SourceUrl.subsonicToken("pw", SALT) + "&s=" + SALT
                + "&v=" + SourceUrl.SUBSONIC_API_VERSION
                + "&c=" + SourceUrl.CLIENT_NAME
                + "&f=json&id=al1&maxBitRate=0&format=raw", url);
    }

    /** Navidrome 走同一条：{@code /rest/stream}，端口用 4533。 */
    @Test
    public void navidromeUsesSameStreamPath() {
        String url = SourceUrl.subsonicStream(navidrome(), "tr-1");
        assertTrue(url.startsWith("http://nas.local:4533/rest/stream?"));
        assertTrue(url.endsWith("&id=tr-1&maxBitRate=0&format=raw"));
    }

    /** {@code id} 里的空格与 {@code &} 必须转义，否则查询串被切断、服务端拿到错的 id。 */
    @Test
    public void subsonicStreamEscapesTrackId() {
        String url = SourceUrl.subsonicStream(subsonic(), "al 1&x=2");
        assertTrue(url.endsWith("&id=al%201%26x%3D2&maxBitRate=0&format=raw"));
    }

    /** 中文 id 按 UTF-8 逐字节百分号编码。 */
    @Test
    public void subsonicStreamEscapesChineseId() {
        assertTrue(SourceUrl.subsonicStream(subsonic(), "家").contains("&id=%E5%AE%B6&"));
    }

    /** {@code id} 前后空白被去掉（服务端 id 不含空白，粘贴来的会带）。 */
    @Test
    public void subsonicStreamTrimsId() {
        assertTrue(SourceUrl.subsonicStream(subsonic(), "  al1  ").contains("&id=al1&"));
    }

    /** 空 id 返回空串（拿不到 id 就取不到流，不发坏请求）。 */
    @Test
    public void subsonicStreamEmptyId() {
        assertEquals("", SourceUrl.subsonicStream(subsonic(), ""));
        assertEquals("", SourceUrl.subsonicStream(subsonic(), "   "));
        assertEquals("", SourceUrl.subsonicStream(subsonic(), null));
    }

    /** 地址没填时不拼地址（未配置的来源不该产生任何 URL）。 */
    @Test
    public void subsonicStreamUnconfigured() {
        SourceConfig blank = new SourceConfig(SourceKind.SUBSONIC, "空", "", 0, "u", "p");
        assertEquals("", SourceUrl.subsonicStream(blank, "al1"));
        assertEquals("", SourceUrl.subsonicStream(null, "al1"));
    }

    /** 明文密码一个字都不进流地址。 */
    @Test
    public void subsonicStreamNeverSendsPlaintextPassword() {
        String url = SourceUrl.subsonicStream(
                new SourceConfig(SourceKind.SUBSONIC, "n", "nas", 0, "me", "TopSecret"), "al1");
        assertTrue(url.indexOf("TopSecret") < 0);
        assertTrue(url.indexOf("&t=") > 0);
        assertTrue(url.indexOf("&s=") > 0);
    }

    /** 没填密码时只带 {@code u}，不带 {@code t}/{@code s}（匿名服务器）。 */
    @Test
    public void subsonicStreamWithoutPasswordOmitsToken() {
        String url = SourceUrl.subsonicStream(
                new SourceConfig(SourceKind.SUBSONIC, "n", "nas", 0, "me", ""), "al1");
        assertTrue(url.indexOf("&t=") < 0);
        assertTrue(url.indexOf("&s=") < 0);
        assertTrue(url.contains("?u=me&v="));
    }

    /** https 来源拼出 https（反向代理 / 公网 NAS 走这条）。 */
    @Test
    public void subsonicStreamKeepsHttps() {
        String url = SourceUrl.subsonicStream(
                new SourceConfig(SourceKind.SUBSONIC, "n", "https://home.example.com/music", 0, "u", "p"),
                "al1");
        assertTrue(url.startsWith("https://home.example.com:4040/music/rest/stream?"));
    }

    /** 带子路径的来源：{@code /music} 前缀保留在 {@code /rest/stream} 之前。 */
    @Test
    public void subsonicStreamKeepsSubPath() {
        String url = SourceUrl.subsonicStream(
                new SourceConfig(SourceKind.SUBSONIC, "n", "nas.local/music", 0, "u", "p"), "al1");
        assertTrue(url.contains("/music/rest/stream?"));
    }

    /** 每次调用都换一个盐（同一首歌连点两次，令牌不同，不会被判重放）。 */
    @Test
    public void subsonicStreamSaltChangesPerCall() {
        String first = SourceUrl.subsonicStream(subsonic(), "al1");
        String second = SourceUrl.subsonicStream(subsonic(), "al1");
        assertFalse(saltOf(first).equals(saltOf(second)));
    }

    // ---------------- Emby 流地址 ----------------

    /**
     * 整串形态（带扩展名，官方推荐的那条）：
     * <pre>
     * http://192.168.1.3:8096/emby/Audio/a1b2/stream.mp3
     *     ?UserId=e8837bc1-…&amp;DeviceId=…&amp;MaxStreamingBitrate=140000000
     *     &amp;PlaySessionId=100-1&amp;Static=true
     * </pre>
     * {@code DeviceId} 由 {@link SourceUrl#deviceId} 给（配置身份键的 md5 前 16 位），
     * 这里就地算出期望值，不写死——换了哈希算法测试会跟着红，而不是悄悄对不上。
     */
    @Test
    public void embyStreamWithSuffixExactShape() {
        SourceConfig config = emby();
        String url = SourceUrl.embyStream(config, "a1b2", USER_ID, "100-1", "mp3");
        assertEquals("http://192.168.1.3:8096/emby/Audio/a1b2/stream.mp3"
                + "?UserId=" + USER_ID
                + "&DeviceId=" + SourceUrl.deviceId(config)
                + "&MaxStreamingBitrate=" + SourceUrl.EMBY_MAX_BITRATE
                + "&PlaySessionId=100-1&Static=true", url);
    }

    /** 拿不到后缀时退回不带扩展名的 {@code /stream}（官方 base url）。 */
    @Test
    public void embyStreamWithoutSuffix() {
        String url = SourceUrl.embyStream(emby(), "a1b2", USER_ID, "100-1", "");
        assertTrue(url.contains("/emby/Audio/a1b2/stream?UserId="));
        assertTrue(url.indexOf("/stream.") < 0);
    }

    /** 后缀大写 / 带点 / 含非法字符一律拦下（服务端只认自己那几种别名）。 */
    @Test
    public void embyStreamRejectsBadSuffix() {
        assertEquals("mp3", SourceUrl.safeSuffix("MP3"));
        assertEquals("flac", SourceUrl.safeSuffix(" flac "));
        assertEquals("", SourceUrl.safeSuffix(".mp3"));
        assertEquals("", SourceUrl.safeSuffix("海豚音"));
        assertEquals("", SourceUrl.safeSuffix("a/b"));
        assertEquals("", SourceUrl.safeSuffix("toolongsuffix"));
        assertEquals("", SourceUrl.safeSuffix(null));
        assertTrue(SourceUrl.embyStream(emby(), "a1", USER_ID, "1-1", "海豚音")
                .contains("/stream?UserId="));
    }

    /** 缺 {@code UserId} 返回空串——不带它请求必然 401，那种失败表现成「点了没反应」。 */
    @Test
    public void embyStreamWithoutUserIdIsEmpty() {
        assertEquals("", SourceUrl.embyStream(emby(), "a1b2", "", "100-1", "mp3"));
        assertEquals("", SourceUrl.embyStream(emby(), "a1b2", "   ", "100-1", "mp3"));
        assertEquals("", SourceUrl.embyStream(emby(), "a1b2", null, "100-1", "mp3"));
    }

    /** 缺 {@code PlaySessionId} 也返回空串（官方标 required）。 */
    @Test
    public void embyStreamWithoutPlaySessionIdIsEmpty() {
        assertEquals("", SourceUrl.embyStream(emby(), "a1b2", USER_ID, "", "mp3"));
        assertEquals("", SourceUrl.embyStream(emby(), "a1b2", USER_ID, null, "mp3"));
    }

    /** 缺 itemId / 地址没填都不拼地址。 */
    @Test
    public void embyStreamWithoutIdOrConfigIsEmpty() {
        assertEquals("", SourceUrl.embyStream(emby(), "", USER_ID, "1-1", "mp3"));
        SourceConfig blank = new SourceConfig(SourceKind.EMBY, "空", "", 0, "u", "p");
        assertEquals("", SourceUrl.embyStream(blank, "a1", USER_ID, "1-1", "mp3"));
        assertEquals("", SourceUrl.embyStream(null, "a1", USER_ID, "1-1", "mp3"));
    }

    /** itemId 与 UserId 里的特殊字符都被转义。 */
    @Test
    public void embyStreamEscapesIds() {
        String url = SourceUrl.embyStream(emby(), "a 1&x", "u ser&1", "1-1", "");
        assertTrue(url.contains("/emby/Audio/a%201%26x/stream?UserId=u%20ser%261"));
    }

    /** 每个流地址的 {@code PlaySessionId} 都不同（官方：unique value per stream URL）。 */
    @Test
    public void embyStreamPlaySessionIsFreshPerCall() {
        String first = SourceUrl.embyStream(emby(), "a1", USER_ID,
                SourceUrl.newPlaySessionId(), "mp3");
        String second = SourceUrl.embyStream(emby(), "a1", USER_ID,
                SourceUrl.newPlaySessionId(), "mp3");
        assertFalse(sessionOf(first).equals(sessionOf(second)));
    }

    /** 不带 {@code TranscodingProtocol=hls}——本轮只走 progressive（派单 §2.6）。 */
    @Test
    public void embyStreamStaysProgressive() {
        String url = SourceUrl.embyStream(emby(), "a1", USER_ID, "1-1", "mp3");
        assertTrue(url.indexOf("TranscodingProtocol") < 0);
        assertTrue(url.indexOf("hls") < 0);
    }

    // ---------------- PlaySessionId ----------------

    /** 格式：{@code 毫秒时间戳-自增序号}，两段都是纯数字。 */
    @Test
    public void playSessionIdFormat() {
        String id = SourceUrl.newPlaySessionId();
        int dash = id.indexOf('-');
        assertTrue("必须含分隔符：" + id, dash > 0);
        String stamp = id.substring(0, dash);
        String seq = id.substring(dash + 1);
        assertTrue("时间戳必须是数字：" + id, allDigits(stamp));
        assertTrue("序号必须是数字：" + id, allDigits(seq));
        assertEquals(13, stamp.length());            // 毫秒时间戳恒定 13 位（到 2286 年）
    }

    /** 唯一性：连发 1000 个（同一毫秒内）不重样。 */
    @Test
    public void playSessionIdIsUnique() {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (int k = 0; k < 1000; k++) {
            assertTrue("重复：" + k, seen.add(SourceUrl.newPlaySessionId()));
        }
        assertEquals(1000, seen.size());
    }

    // ---------------- Emby 用户 id ----------------

    /** {@code /emby/Users} 的地址形态（Public 与带认证两条）。 */
    @Test
    public void embyUsersUrlShape() {
        assertEquals("http://192.168.1.3:8096/emby/Users/Public",
                SourceUrl.embyUsers(emby(), true));
        assertEquals("http://192.168.1.3:8096/emby/Users", SourceUrl.embyUsers(emby(), false));
        assertEquals("", SourceUrl.embyUsers(new SourceConfig(SourceKind.EMBY, "空", "", 0, "u", "p"),
                true));
    }

    /** 顶部数组形态（{@code /Users} 的 200 响应就是 {@code array<UserDto>}）。 */
    @Test
    public void embyUserIdFromArray() {
        String json = "[{\"Id\":\"u1\",\"Name\":\"me\"},{\"Id\":\"u2\",\"Name\":\"other\"}]";
        assertEquals("u1", SourceUrl.embyUserId(json, "me"));
        assertEquals("u2", SourceUrl.embyUserId(json, "OTHER"));   // 名字大小写不敏感
    }

    /** {@code {"Items":[…]}} 形态也认（部分版本 / 代理包了一层）。 */
    @Test
    public void embyUserIdFromItemsWrapper() {
        assertEquals("u9", SourceUrl.embyUserId("{\"Items\":[{\"Id\":\"u9\",\"Name\":\"a\"}]}", ""));
    }

    /**
     * 名单里只有一个带 {@code Id} 的候选、且<b>配置里没写用户名</b>时直接取它。
     *
     * 原实现在多用户服务器上名对不上也取第一条，等于拿别人的身份去请求，
     * 服务端按<b>那个人的</b>权限放行。
     */
    @Test
    public void embyUserIdTakesOnlyCandidateWhenNoNameConfigured() {
        assertEquals("u9", SourceUrl.embyUserId("[{\"Id\":\"u9\",\"Name\":\"a\"}]", ""));
        assertEquals("u9", SourceUrl.embyUserId("[{\"Id\":\"u9\",\"Name\":\"a\"}]", "  "));
        assertEquals("u9", SourceUrl.embyUserId("[{\"Id\":\"u9\",\"Name\":\"a\"}]", null));
        // 没有 Id 的条目不算候选
        assertEquals("u2", SourceUrl.embyUserId(
                "[{\"Name\":\"无名\"},{\"Id\":\"u2\",\"Name\":\"b\"}]", ""));
    }

    /**
     * <b>写了用户名就必须真匹配上</b>：名对不上时返回空串，绝不拿唯一候选或第一个人顶替。
     *
     * <p>取错人的后果不是「最坏播别人的库」那么轻：{@code UserId} 是服务端做权限判定
     * 与播放记录归属的身份。用别人的 id 请求，要么越权放行了本不该给这台车听的内容，
     * 要么按他的权限被 403 拒掉（用户以为是自己密码错），播放记录也记到别人头上。
     */
    @Test
    public void embyUserIdNeverGuessesWhenNameGiven() {
        assertEquals("", SourceUrl.embyUserId("[{\"Id\":\"u9\",\"Name\":\"a\"}]", "没这个人"));
        String list = "[{\"Id\":\"u1\",\"Name\":\"admin\"},{\"Id\":\"u2\",\"Name\":\"family\"}]";
        assertEquals("", SourceUrl.embyUserId(list, "没这个人"));
        assertEquals("", SourceUrl.embyUserId(list, ""));
        // 名字对得上时照常返回
        assertEquals("u1", SourceUrl.embyUserId(list, "admin"));
        assertEquals("u2", SourceUrl.embyUserId(list, "FAMILY"));
        assertEquals("u1", SourceUrl.embyUserId("[{\"Id\":\"u1\",\"Name\":\"Admin\"}]", "admin"));
    }

    /** {@code hasUsers} 区分「名单为空」与「名单有人但对不上名」。 */
    @Test
    public void hasUsersSeparatesEmptyFromMismatch() {
        assertTrue(SourceUrl.hasUsers("[{\"Id\":\"u1\",\"Name\":\"a\"}]"));
        assertTrue(SourceUrl.hasUsers("{\"Items\":[{\"Id\":\"u1\"}]}"));
        assertFalse(SourceUrl.hasUsers("[]"));
        assertFalse(SourceUrl.hasUsers("{\"Items\":[]}"));
        assertFalse(SourceUrl.hasUsers("[{\"Name\":\"no-id\"}]"));
        assertFalse(SourceUrl.hasUsers(""));
        assertFalse(SourceUrl.hasUsers(null));
        assertFalse(SourceUrl.hasUsers("["));
    }

    /** 坏 JSON / 空表 / 没有 Id 都返回空串，不抛。 */
    @Test
    public void embyUserIdBadInput() {
        assertEquals("", SourceUrl.embyUserId(null, "me"));
        assertEquals("", SourceUrl.embyUserId("", "me"));
        assertEquals("", SourceUrl.embyUserId("[", "me"));
        assertEquals("", SourceUrl.embyUserId("[]", "me"));
        assertEquals("", SourceUrl.embyUserId("[{\"Name\":\"x\"}]", "me"));
        assertEquals("", SourceUrl.embyUserId("{\"Items\":[]}", "me"));
    }

    // ---------------- Emby 流请求头 ----------------

    /** 流头带认证、不带 {@code Accept: application/json}（要的是字节流不是 JSON）。 */
    @Test
    public void embyStreamHeadersDropJsonAccept() {
        SourceConfig config = emby();
        java.util.Map<String, String> headers = SourceUrl.embyStreamHeaders(config);
        assertEquals("Basic bWU6cHc=", headers.get("Authorization"));      // me:pw
        assertTrue(headers.get("X-Emby-Authorization").contains("DeviceId=\""));
        assertNull(headers.get("Accept"));
        // 只是从上一份副本里删键，不要反过来污染 embyHeaders 的返回表
        assertNotNull(SourceUrl.embyHeaders(config).get("Accept"));
    }

    /** {@code null} 配置不抛。 */
    @Test
    public void embyStreamHeadersNullSafe() {
        assertTrue(SourceUrl.embyStreamHeaders(null).isEmpty());
    }

    // ---------------- playable ----------------

    /** Subsonic：url 有、headers 为 null（凭据在查询串里）、label 是曲名。 */
    @Test
    public void playableForSubsonic() {
        RemoteTrack track = new RemoteTrack("al1", "夜曲", "歌手", "专辑", 200000L, 1024L,
                "a/b.mp3", "mp3", "家里NAS");
        ExoPlayback.Source source = SourcePlayable.playable(subsonic(), track);
        assertNotNull(source);
        assertTrue(source.remoteUrl.contains("/rest/stream?"));
        assertTrue(source.remoteUrl.endsWith("&id=al1&maxBitRate=0&format=raw"));
        assertNull(source.headers);
        assertNull(source.localFile);
        assertEquals("夜曲", source.label);
        assertTrue(source.isValid());
    }

    /** Navidrome 与 Subsonic 同一条路。 */
    @Test
    public void playableForNavidrome() {
        RemoteTrack track = new RemoteTrack("t1", "曲", "", "", 0, 0, "", "", "nav");
        ExoPlayback.Source source = SourcePlayable.playable(navidrome(), track);
        assertNotNull(source);
        assertTrue(source.remoteUrl.startsWith("http://nas.local:4533/rest/stream?"));
    }

    /** Emby：url 有扩展名，带认证头，且 {@code UserId} 来自曲目上回填的值。 */
    @Test
    public void playableForEmby() {
        RemoteTrack track = new RemoteTrack("a1", "曲", "", "", 0, 0, "/m/a.mp3", "mp3", "EMBY",
                USER_ID);
        ExoPlayback.Source source = SourcePlayable.playable(emby(), track);
        assertNotNull(source);
        assertTrue(source.remoteUrl.contains("/emby/Audio/a1/stream.mp3?UserId=" + USER_ID));
        assertNotNull(source.headers);
        assertEquals("Basic bWU6cHc=", source.headers.get("Authorization"));
        assertEquals("曲", source.label);
    }

    /** Emby 缺 userId：返回 null，且 {@link SourcePlayable#explain} 说得出原因。 */
    @Test
    public void playableForEmbyWithoutUserId() {
        RemoteTrack track = new RemoteTrack("a1", "曲", "", "", 0, 0, "", "mp3", "EMBY");
        assertNull(SourcePlayable.playable(emby(), track));
        assertTrue(SourcePlayable.explain(emby(), track).contains("用户 id"));
    }

    /** 地址没填完 / 配置为 null：返回 null 并给出原因。 */
    @Test
    public void playableWhenConfigIncomplete() {
        RemoteTrack track = new RemoteTrack("al1", "曲", "", "", 0, 0, "", "", "空");
        SourceConfig blank = new SourceConfig(SourceKind.SUBSONIC, "空", "", 0, "u", "p");
        assertNull(SourcePlayable.playable(blank, track));
        assertTrue(SourcePlayable.explain(blank, track).contains("地址没填完"));
        assertNull(SourcePlayable.playable(null, track));
        assertFalse(SourcePlayable.explain(null, track).isEmpty());
    }

    /**
     * 地址非空但认不出主机名（例如只粘了 {@code http://}）：也要说得出原因。
     *
     * 于是 {@code playable} 返回 {@code null}、{@code explain} 返回空串——
     * 界面会当成「本来能播」，点下去一点反应都没有，正是本轮要消灭的那种现象。
     */
    @Test
    public void playableWhenHostUnrecognizable() {
        RemoteTrack track = new RemoteTrack("al1", "曲", "", "", 0, 0, "", "", "怪地址");
        for (String bad : new String[]{"http://", "https://", "/music", "   "}) {
            SourceConfig config = new SourceConfig(SourceKind.SUBSONIC, "怪地址", bad, 0, "u", "p");
            assertNull("应拼不出地址：" + bad, SourcePlayable.playable(config, track));
            assertFalse("必须说得出原因：" + bad, SourcePlayable.explain(config, track).isEmpty());
        }
    }

    /**
     * {@code playable} 与 {@code explain} 的结论必须一致。
     *
     * <p>「能播」= {@code explain} 空串；两者分叉就是「说能播其实放不了」或反过来。
     */
    @Test
    public void playableAndExplainNeverDisagree() {
        SourceConfig[] configs = {
                subsonic(),
                emby(),
                new SourceConfig(SourceKind.SUBSONIC, "空", "", 0, "u", "p"),
                new SourceConfig(SourceKind.SUBSONIC, "怪", "http://", 0, "u", "p"),
                null,
        };
        RemoteTrack withId = new RemoteTrack("x1", "曲", "", "", 0, 0, "", "mp3", "家里NAS", USER_ID);
        RemoteTrack noId = new RemoteTrack("", "曲", "", "", 0, 0, "", "", "家里NAS", USER_ID);
        for (SourceConfig config : configs) {
            for (RemoteTrack track : new RemoteTrack[]{withId, noId, null}) {
                boolean playable = SourcePlayable.playable(config, track) != null;
                boolean explained = !SourcePlayable.explain(config, track).isEmpty();
                assertEquals("playable=" + playable + " 但 explain 说 "
                        + explained, playable, !explained);
            }
        }
    }

    /** 曲目 id 为空 / 曲目为 null：返回 null 并给出原因。 */
    @Test
    public void playableWhenTrackHasNoId() {
        RemoteTrack noId = new RemoteTrack("", "曲", "", "", 0, 0, "", "", "家里NAS");
        assertNull(SourcePlayable.playable(subsonic(), noId));
        assertTrue(SourcePlayable.explain(subsonic(), noId).contains("没有服务器 id"));
        assertNull(SourcePlayable.playable(subsonic(), null));
        assertFalse(SourcePlayable.explain(subsonic(), null).isEmpty());
    }

    /** 能播时 {@code explain} 返回空串（两个方法不会给出矛盾结论）。 */
    @Test
    public void explainIsEmptyWhenPlayable() {
        RemoteTrack track = new RemoteTrack("al1", "曲", "", "", 0, 0, "", "", "家里NAS");
        assertEquals("", SourcePlayable.explain(subsonic(), track));
        assertNotNull(SourcePlayable.playable(subsonic(), track));
    }

    // ---------------- RemoteTrack.userId ----------------

    /** 老构造器（9 参）保持可用，userId 为 null——Subsonic 恒走这条。 */
    @Test
    public void remoteTrackWithoutUserId() {
        RemoteTrack track = new RemoteTrack("1", "t", "a", "b", 0, 0, "", "", "NAS");
        assertNull(track.userId);
        assertNotNull(SourcePlayable.playable(subsonic(), track));
    }

    /** {@code withUserId} 复制一份带 id 的，不改原对象。 */
    @Test
    public void remoteTrackWithUserIdCopies() {
        RemoteTrack original = new RemoteTrack("1", "t", "a", "b", 0, 0, "", "mp3", "EMBY");
        RemoteTrack named = original.withUserId(" u1 ");
        assertEquals("u1", named.userId);
        assertNull(original.userId);
        assertEquals(original.id, named.id);
        assertEquals(original.title, named.title);
        assertEquals(original.key(), named.key());          // 身份键不含 userId
    }

    /** {@code withUserId(null / 空白)} 原样返回同一个对象（不做无意义复制）。 */
    @Test
    public void remoteTrackWithUserIdIsNoOpWhenBlank() {
        RemoteTrack original = new RemoteTrack("1", "t", "", "", 0, 0, "", "", "EMBY");
        assertTrue(original == original.withUserId(null));
        assertTrue(original == original.withUserId("  "));
    }

    // ---------------- 工具 ----------------

    private static boolean allDigits(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int k = 0; k < text.length(); k++) {
            if (text.charAt(k) < '0' || text.charAt(k) > '9') {
                return false;
            }
        }
        return true;
    }

    private static String saltOf(String url) {
        String tail = url.substring(url.indexOf("&s=") + 3);
        return tail.substring(0, tail.indexOf('&'));
    }

    private static String sessionOf(String url) {
        String tail = url.substring(url.indexOf("PlaySessionId=") + 14);
        return tail.substring(0, tail.indexOf('&'));
    }
}
