package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.source.JsonFetcher.Reply;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>要钉住三件事：
 * <ol>
 *   <li>先打 {@code /Users/Public}（官方 OpenAPI：No authentication required），
 *       失败才打 {@code /Users}（Requires authentication as user）；</li>
 *   <li>成功之后<b>只取一次</b>——用户 id 在一次会话里不会变，每次播放都取一遍是白花流量；</li>
 *   <li>失败要说得出原因，且失败<b>不写缓存</b>（下次同步还能重试）。</li>
 * </ol>
 */
public class EmbyUsersTest {

    private static final String USER_ID = "e8837bc1-ad67-520e-8cd2-f629e3155721";

    /** 按路径分流回话的假 fetcher。 */
    private static final class PathFetcher implements JsonFetcher {
        final List<String> urls = new ArrayList<String>();
        final JsonFetcher.Reply publicReply;
        final JsonFetcher.Reply privateReply;

        PathFetcher(JsonFetcher.Reply publicReply, JsonFetcher.Reply privateReply) {
            this.publicReply = publicReply;
            this.privateReply = privateReply;
        }

        @Override
        public Reply get(String url, java.util.Map<String, String> headers) {
            urls.add(url);
            return url.indexOf("/Users/Public") >= 0 ? publicReply : privateReply;
        }
    }

    private static SourceConfig emby() {
        return new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096, "me", "pw");
    }

    private static String users(String name, String id) {
        return "[{\"Id\":\"" + id + "\",\"Name\":\"" + name + "\"}]";
    }

    /** 免认证那条能取到：只发一次请求，且是 {@code /Users/Public}。 */
    @Test
    public void publicListSucceedsOnFirstTry() {
        PathFetcher fetcher = new PathFetcher(
                Reply.ok(users("me", USER_ID)), Reply.ok("[{\"Id\":\"other\",\"Name\":\"x\"}]"));
        EmbyUsers users = new EmbyUsers(emby(), fetcher);
        assertEquals(USER_ID, users.resolve());
        assertTrue(users.resolved());
        assertEquals(1, fetcher.urls.size());
        assertTrue(fetcher.urls.get(0).endsWith("/emby/Users/Public"));
        assertEquals("", users.lastError());
    }

    /** Public 失败 → 退到带认证的 {@code /Users}，两次请求。 */
    @Test
    public void fallsBackToAuthenticatedList() {
        PathFetcher fetcher = new PathFetcher(
                Reply.httpError(403, "禁止访问（403）"), Reply.ok(users("me", USER_ID)));
        EmbyUsers users = new EmbyUsers(emby(), fetcher);
        assertEquals(USER_ID, users.resolve());
        assertEquals(2, fetcher.urls.size());
        assertTrue(fetcher.urls.get(0).endsWith("/emby/Users/Public"));
        assertTrue(fetcher.urls.get(1).endsWith("/emby/Users"));
    }

    /** 两条都失败：返回空串、报得出原因、且不写缓存（下次还能重试）。 */
    @Test
    public void bothPathsFailReported() {
        PathFetcher fetcher = new PathFetcher(
                Reply.fail("连接超时（8 秒）"), Reply.fail("连接超时（8 秒）"));
        EmbyUsers users = new EmbyUsers(emby(), fetcher);
        assertEquals("", users.resolve());
        assertFalse(users.resolved());
        assertNull(users.id());
        assertTrue(users.lastError().contains("超时"));
        assertEquals(2, fetcher.urls.size());
    }

    /** 成功之后再不发请求（缓存按来源身份记，播放不再联网）。 */
    @Test
    public void cachedAfterSuccess() {
        PathFetcher fetcher = new PathFetcher(Reply.ok(users("me", USER_ID)), Reply.ok("[]"));
        EmbyUsers users = new EmbyUsers(emby(), fetcher);
        users.resolve();
        users.resolve();
        users.resolve();
        assertEquals(1, fetcher.urls.size());
        assertEquals(1, users.requests());
    }

    /** 服务器回了空列表：算失败，报「没返回用户列表」，不缓存。 */
    @Test
    public void emptyListIsFailure() {
        PathFetcher fetcher = new PathFetcher(Reply.ok("[]"), Reply.ok("[]"));
        EmbyUsers users = new EmbyUsers(emby(), fetcher);
        assertEquals("", users.resolve());
        assertTrue(users.lastError().contains("用户列表"));
        assertFalse(users.resolved());
    }

    /** 地址没填完：不发请求（未配置的来源不产生网络流量）。 */
    @Test
    public void unconfiguredMakesNoRequest() {
        SourceConfig blank = new SourceConfig(SourceKind.EMBY, "空", "", 0, "u", "p");
        PathFetcher fetcher = new PathFetcher(Reply.ok("[]"), Reply.ok("[]"));
        EmbyUsers users = new EmbyUsers(blank, fetcher);
        assertEquals("", users.resolve());
        assertTrue(users.lastError().contains("地址"));
        assertEquals(0, fetcher.urls.size());
    }

    /** 配置里写了用户名时优先取同名的那个（多用户服务器）。 */
    @Test
    public void prefersConfiguredUserName() {
        String list = "[{\"Id\":\"u-owner\",\"Name\":\"admin\"},"
                + "{\"Id\":\"u-family\",\"Name\":\"家人\"}]";
        PathFetcher fetcher = new PathFetcher(Reply.ok(list), Reply.ok("[]"));
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096,
                "家人", "pw");
        EmbyUsers users = new EmbyUsers(config, fetcher);
        assertEquals("u-family", users.resolve());
        assertTrue(users.fromPublicList());
    }

    /**
     * Public 名单里有人但对不上名 → <b>不</b>拿第一个人顶替，继续打带认证的 {@code /Users}。
     *
     * 多用户服务器上常常摆不全。原来按名匹配失败就取第一条，等于用别人的 UserId 去请求——
     * 服务端按那个人的权限放行，播放记录也记到他头上。
     */
    @Test
    public void publicListMismatchFallsThroughToAuthenticatedList() {
        String publics = "[{\"Id\":\"u-guest\",\"Name\":\"guest\"}]";
        String all = "[{\"Id\":\"u-guest\",\"Name\":\"guest\"},"
                + "{\"Id\":\"u-mine\",\"Name\":\"家人\"}]";
        PathFetcher fetcher = new PathFetcher(Reply.ok(publics), Reply.ok(all));
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096,
                "家人", "pw");
        EmbyUsers users = new EmbyUsers(config, fetcher);
        assertEquals("u-mine", users.resolve());
        assertEquals(2, fetcher.urls.size());
        assertTrue(fetcher.urls.get(0).endsWith("/emby/Users/Public"));
        assertTrue(fetcher.urls.get(1).endsWith("/emby/Users"));
        assertFalse(users.fromPublicList());
    }

    /**
     * 两条名单都对不上名（都不唯一）→ 返回空串，报的是「对不上用户名」而不是「没返回列表」。
     *
     * <p>文案必须指向用户能动手的那件事。混成「取不到用户 id」，用户会去改口令，
     * 而真正错的是用户名。
     */
    @Test
    public void mismatchOnBothPathsNamesTheRealCause() {
        String list = "[{\"Id\":\"u1\",\"Name\":\"admin\"},{\"Id\":\"u2\",\"Name\":\"other\"}]";
        PathFetcher fetcher = new PathFetcher(Reply.ok(list), Reply.ok(list));
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096,
                "没这个人", "pw");
        EmbyUsers users = new EmbyUsers(config, fetcher);
        assertEquals("", users.resolve());
        assertFalse(users.resolved());
        assertTrue(users.lastError(), users.lastError().contains("用户名"));
        assertTrue(users.lastError(), users.lastError().contains("没这个人"));
    }

    /**
     * Public 只有一个候选且名字对得上 → 直接用，不再多打一次 {@code /Users}。
     *
     * <p>收紧「取第一条」不能把单用户场景也拖慢：那是最常见的情形。
     */
    @Test
    public void singleCandidateOnPublicIsEnough() {
        PathFetcher fetcher = new PathFetcher(Reply.ok(users("me", USER_ID)), Reply.ok("[]"));
        EmbyUsers users = new EmbyUsers(emby(), fetcher);
        assertEquals(USER_ID, users.resolve());
        assertEquals(1, fetcher.urls.size());
    }

    /**
     * 配置里<b>没填用户名</b>、Public 只有一个候选 → 直接取它（不需要认证那条）。
     */
    @Test
    public void blankUserNameTakesSingleCandidate() {
        PathFetcher fetcher = new PathFetcher(
                Reply.ok(users("whatever", USER_ID)), Reply.ok(users("other", "u-x")));
        SourceConfig config = new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096, "", "pw");
        EmbyUsers users = new EmbyUsers(config, fetcher);
        assertEquals(USER_ID, users.resolve());
        assertEquals(1, fetcher.urls.size());
    }

    /** 构造器要求 fetcher 非空。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullFetcherRejected() {
        new EmbyUsers(emby(), null);
    }
}
