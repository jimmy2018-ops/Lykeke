package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link SourceSync} 的 JVM 单测：用假 fetcher 验成功 / 超时 / 401 / 500 / 超大 / 取消。
 *
 * <p>本类不联网：{@link JsonFetcher} 的每个用例都用一个「按脚本回话」的假实现。
 * 这样「401 该说哪句话」「一个来源坏了会不会带垮其余的」这些规则才能在毫秒级验证。
 */
public class SourceSyncTest {

    private static SourceConfig subsonic() {
        return new SourceConfig(SourceKind.SUBSONIC, "NAS", "nas.local", 4040, "me", "pw");
    }

    private static SourceConfig emby() {
        return new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096, "me", "pw");
    }

    /**
     * 按脚本回话的假 fetcher：记录收到的地址，按顺序返回预设回复。
     *
     * {@code /Items} 还会取一次用户 id（拼流地址必填）。若让它也吃脚本，每个既有用例都得
     * 多塞一条回复，而它们本来断言的是「曲库请求发了几次」。所以这里把两类请求分开记：
     * {@code urls} 只收目录请求（既有断言照旧成立），{@code userUrls} 收用户 id 请求。
     */
    private static final class ScriptedFetcher implements JsonFetcher {
        final List<String> urls = new ArrayList<String>();
        final List<String> userUrls = new ArrayList<String>();
        final List<Reply> replies;
        int index;
        /** 用户 id 接口的回复；默认给一份单用户列表。 */
        Reply usersReply = Reply.ok(EMBY_USERS);

        ScriptedFetcher(Reply... replies) {
            this.replies = java.util.Arrays.asList(replies);
        }

        @Override
        public Reply get(String url, java.util.Map<String, String> headers) {
            if (url.indexOf("/emby/Users") >= 0) {
                userUrls.add(url);
                return usersReply;
            }
            urls.add(url);
            Reply reply = replies.get(Math.min(index, replies.size() - 1));
            index++;
            return reply;
        }
    }

    private static final String ALBUM_WITH_SONGS = "{\"subsonic-response\":{\"status\":\"ok\","
            + "\"album\":{\"song\":[{\"id\":\"s1\",\"title\":\"一\"},{\"id\":\"s2\",\"title\":\"二\"}]}}}";
    private static final String ALBUM_LIST_ONLY = "{\"subsonic-response\":{\"status\":\"ok\","
            + "\"albumList2\":{\"album\":[{\"id\":\"al1\"}]}}}";
    private static final String EMBY_ITEMS = "{\"Items\":[{\"Id\":\"a1\",\"Name\":\"甲\","
            + "\"Type\":\"Audio\"},{\"Id\":\"a2\",\"Name\":\"乙\",\"Type\":\"Audio\"}]}";

    /**
     *
     * <p>形状来自官方 OpenAPI：{@code /Users/Public} 的 200 是 {@code array<UserDto>}。
     */
    private static final String EMBY_USERS = "[{\"Id\":\"u1\",\"Name\":\"me\"}]";

    // ---------------- 成功 ----------------

    /** Emby：一次请求就拿到列表。 */
    @Test
    public void embySingleRequestSucceeds() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertTrue(result.hasTracks());
        assertEquals(2, result.size());
        assertFalse(result.hasErrors());
        assertEquals(1, fetcher.urls.size());
        assertTrue(fetcher.urls.get(0).contains("/emby/Items"));
    }

    /** Subsonic：先取专辑列表，再逐个专辑取曲目。 */
    @Test
    public void subsonicWalksAlbumsThenSongs() {
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.ok(ALBUM_LIST_ONLY),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(subsonic()));
        assertEquals(2, result.size());
        assertFalse(result.hasErrors());
        assertEquals(2, fetcher.urls.size());
        assertTrue(fetcher.urls.get(0).contains("getAlbumList2"));
        assertTrue(fetcher.urls.get(1).contains("getAlbum"));
        assertTrue(fetcher.urls.get(1).contains("id=al1"));
    }

    /** Subsonic：专辑列表里已内联曲目时不再逐专辑取（省请求）。 */
    @Test
    public void subsonicInlineSongsSkipAlbumWalk() {
        String inline = "{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{\"album\":["
                + "{\"id\":\"al1\",\"song\":[{\"id\":\"s1\",\"title\":\"内联\"}]}]}}}";
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(inline));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(subsonic()));
        assertEquals(1, result.size());
        assertEquals(1, fetcher.urls.size());
    }

    /** 多个来源：曲目合在一起，来源标签各归各的。 */
    @Test
    public void multipleSourcesMerged() {
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.ok(EMBY_ITEMS),
                JsonFetcher.Reply.ok(ALBUM_LIST_ONLY),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        SourceSync.Result result = new SourceSync(fetcher)
                .sync(java.util.Arrays.asList(emby(), subsonic()));
        assertEquals(4, result.size());
        assertEquals("EMBY", result.tracks.get(0).sourceLabel);
        assertEquals("NAS", result.tracks.get(2).sourceLabel);
    }

    /** 空清单：不发任何请求，返回空结果。 */
    @Test
    public void emptyConfigsMakeNoRequests() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        SourceSync sync = new SourceSync(fetcher);
        SourceSync.Result result = sync.sync(null);
        assertEquals(0, result.size());
        assertEquals(0, sync.requests());
        assertEquals(0, sync.sync(java.util.Collections.<SourceConfig>emptyList()).size());
        assertEquals(0, fetcher.urls.size());
    }

    /** 地址没填的来源被跳过（不发请求）。 */
    @Test
    public void unconfiguredSourceSkipped() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        SourceConfig blank = new SourceConfig(SourceKind.EMBY, "空", "", 0, "u", "p");
        assertEquals(0, new SourceSync(fetcher).sync(java.util.Arrays.asList(blank)).size());
        assertEquals(0, fetcher.urls.size());
    }

    // ---------------- 失败 ----------------

    /** 401：报认证失败，不是「没有歌」。 */
    @Test
    public void unauthorizedReported() {
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.httpError(401, "认证失败（401），请检查用户名和密码"));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertEquals(0, result.size());
        assertTrue(result.hasErrors());
        assertTrue(result.firstError().contains("认证失败"));
    }

    /** 500：报服务器出错。 */
    @Test
    public void serverErrorReported() {
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.httpError(500, "服务器出错（500）"));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertTrue(result.firstError().contains("服务器出错"));
    }

    /** 超时：按网络层给的那句话报出来，不抛。 */
    @Test
    public void timeoutReported() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.fail("连接超时（8 秒）"));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertTrue(result.firstError().contains("超时"));
    }

    /** 一个来源失败不带垮另一个。 */
    @Test
    public void oneFailureDoesNotStopOthers() {
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.httpError(401, "认证失败（401）"),
                JsonFetcher.Reply.ok(ALBUM_LIST_ONLY),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        SourceSync.Result result = new SourceSync(fetcher)
                .sync(java.util.Arrays.asList(emby(), subsonic()));
        assertEquals(2, result.size());
        assertTrue(result.hasErrors());
        assertEquals("NAS", result.tracks.get(0).sourceLabel);
    }

    /** 单个专辑取失败：其余专辑的曲目照收。 */
    @Test
    public void failedAlbumKeepsOtherAlbums() {
        String twoAlbums = "{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{\"album\":["
                + "{\"id\":\"al1\"},{\"id\":\"al2\"}]}}}";
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.ok(twoAlbums),
                JsonFetcher.Reply.httpError(404, "地址不存在（404）"),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(subsonic()));
        assertEquals(2, result.size());
        assertTrue(result.hasErrors());
    }

    /** 服务端 status=failed：那句 message 被带出来。 */
    @Test
    public void subsonicFailedStatusSurfaced() {
        String failed = "{\"subsonic-response\":{\"status\":\"failed\","
                + "\"error\":{\"code\":40,\"message\":\"Wrong password\"}}}";
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(failed));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(subsonic()));
        assertTrue(result.firstError().contains("Wrong password"));
    }

    /** 返回的不是 JSON（登录页 HTML）：报一句可读的原因。 */
    @Test
    public void nonJsonBodyReported() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok("<html/>"));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertTrue(result.hasErrors());
        assertFalse(result.firstError().isEmpty());
    }

    /** 超大响应被截断后解析失败：报错而不是崩溃。 */
    @Test
    public void truncatedHugeBodyReported() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"Items\":[");
        for (int k = 0; k < 60000; k++) {
            sb.append("{\"Id\":\"a").append(k).append("\"},");
        }
        String cut = sb.substring(0, Math.min(sb.length(), CatalogJson.MAX_BYTES + 10));
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(cut));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertTrue(result.hasErrors());
        assertEquals(0, result.size());
    }

    // ---------------- 取消 ----------------

    /** 取消后不再发请求。 */
    @Test
    public void cancelStopsFurtherRequests() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        SourceSync sync = new SourceSync(fetcher);
        sync.cancel();
        SourceSync.Result result = sync.sync(java.util.Arrays.asList(emby(), subsonic()));
        assertEquals(0, result.size());
        assertTrue(result.cancelled);
        assertEquals(0, fetcher.urls.size());
    }

    /** 取消发生在专辑遍历中途：已取的曲目保留，后续不再发请求。 */
    @Test
    public void cancelDuringAlbumWalk() {
        String manyAlbums = "{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{\"album\":["
                + "{\"id\":\"al1\"},{\"id\":\"al2\"},{\"id\":\"al3\"}]}}}";
        final SourceSync[] holder = new SourceSync[1];
        final ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.ok(manyAlbums),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        holder[0] = new SourceSync(new JsonFetcher() {
            @Override
            public Reply get(String url, java.util.Map<String, String> headers) {
                Reply reply = fetcher.get(url, headers);
                if (fetcher.urls.size() >= 2) {
                    holder[0].cancel();         // 第二个请求回来之后立刻取消
                }
                return reply;
            }
        });
        SourceSync.Result result = holder[0].sync(java.util.Arrays.asList(subsonic()));
        assertTrue(result.cancelled);
        assertEquals(2, result.size());          // 只收到第一个专辑的两首
        assertEquals(2, fetcher.urls.size());
    }

    /** 取消标记可重复置位，无副作用。 */
    @Test
    public void cancelIsIdempotent() {
        SourceSync sync = new SourceSync(new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS)));
        sync.cancel();
        sync.cancel();
        assertTrue(sync.cancelled());
    }

    // ---------------- 异步 ----------------

    /** syncAsync 在给定执行器上跑，并回调结果。 */
    @Test
    public void syncAsyncDeliversResult() {
        final ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        final List<SourceSync.Result> got = new ArrayList<SourceSync.Result>();
        SourceSync sync = new SourceSync(fetcher);
        sync.syncAsync(java.util.Arrays.asList(emby()), new SourceSync.Executor() {
            @Override
            public void execute(Runnable task) {
                task.run();                      // 同步执行：本用例要确定结果
            }
        }, new SourceSync.Callback() {
            @Override
            public void onResult(SourceSync.Result result) {
                got.add(result);
            }
        });
        assertEquals(1, got.size());
        assertEquals(2, got.get(0).size());
    }

    /** 回调为 null 时不抛（只拉不报的预热路径）。 */
    @Test
    public void syncAsyncWithoutCallback() {
        SourceSync sync = new SourceSync(new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS)));
        sync.syncAsync(java.util.Arrays.asList(emby()), new SourceSync.Executor() {
            @Override
            public void execute(Runnable task) {
                task.run();
            }
        }, null);
        assertEquals(1, sync.requests());
    }

    /** 构造器要求 fetcher 非空。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullFetcherRejected() {
        new SourceSync(null);
    }

    /** 空执行器也被拒（否则任务静默丢失）。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullExecutorRejected() {
        new SourceSync(new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS)))
                .syncAsync(java.util.Collections.<SourceConfig>emptyList(), null, null);
    }

    /** 同一来源的同一首只收一次（服务端重复返回时不重复画）。 */
    @Test
    public void duplicateTracksDeduped() {
        String twice = "{\"Items\":[{\"Id\":\"a1\",\"Name\":\"甲\",\"Type\":\"Audio\"},"
                + "{\"Id\":\"a1\",\"Name\":\"甲\",\"Type\":\"Audio\"}]}";
        SourceSync.Result result = new SourceSync(new ScriptedFetcher(JsonFetcher.Reply.ok(twice)))
                .sync(java.util.Arrays.asList(emby()));
        assertEquals(1, result.size());
    }

    /** 专辑遍历有上限（不会因为服务端说有一万个专辑就发一万个请求）。 */
    @Test
    public void albumWalkIsBounded() {
        StringBuilder sb = new StringBuilder("{\"subsonic-response\":{\"status\":\"ok\",\"albumList2\":{\"album\":[");
        int albums = SourceSync.MAX_ALBUMS + 5;
        for (int k = 0; k < albums; k++) {
            if (k > 0) {
                sb.append(',');
            }
            sb.append("{\"id\":\"al").append(k).append("\"}");
        }
        sb.append("]}}}");
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.ok(sb.toString()), JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        new SourceSync(fetcher).sync(java.util.Arrays.asList(subsonic()));
        assertEquals(1 + SourceSync.MAX_ALBUMS, fetcher.urls.size());
    }


    /**
     * Emby 曲目回填了用户 id——这是「点下去能出声」的前提。
     *
     * <p>依据：官方 OpenAPI 里 {@code BaseItemDto}（{@code /Items} 的元素类型）的 138 个
     * 属性中没有 {@code UserId}，{@code UserItemDataDto} 也只有 {@code ItemId}；
     * 而 {@code /Audio/{Id}/stream} 的 {@code UserId} 是 Universal 那条的必填项。
     */
    @Test
    public void embyTracksCarryUserId() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertEquals(2, result.size());
        assertEquals("u1", result.tracks.get(0).userId);
        assertEquals("u1", result.tracks.get(1).userId);
        assertFalse(result.hasErrors());
    }

    /** 先试免认证的 {@code /Users/Public}，成功就不再打需要认证的 {@code /Users}。 */
    @Test
    public void embyPrefersPublicUserList() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertEquals(1, fetcher.userUrls.size());
        assertTrue(fetcher.userUrls.get(0).endsWith("/emby/Users/Public"));
    }

    /** {@code /Users/Public} 失败时退回 {@code /Users}。 */
    @Test
    public void embyFallsBackToAuthenticatedUserList() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        final int[] calls = {0};
        JsonFetcher twoStep = new JsonFetcher() {
            @Override
            public Reply get(String url, java.util.Map<String, String> headers) {
                if (url.indexOf("/emby/Users/Public") >= 0) {
                    calls[0]++;
                    return Reply.httpError(401, "需要认证（401）");
                }
                if (url.indexOf("/emby/Users") >= 0) {
                    calls[0]++;
                    return Reply.ok(EMBY_USERS);
                }
                return fetcher.get(url, headers);
            }
        };
        SourceSync.Result result = new SourceSync(twoStep).sync(java.util.Arrays.asList(emby()));
        assertEquals("u1", result.tracks.get(0).userId);
        assertEquals(2, calls[0]);
    }

    /** 用户 id 取不到：曲目照样返回（能显示），但报一条说清楚为什么播不了的错误。 */
    @Test
    public void embyWithoutUserIdReportsButKeepsTracks() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        fetcher.usersReply = JsonFetcher.Reply.httpError(401, "认证失败（401）");
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(emby()));
        assertEquals(2, result.size());
        assertNull(result.tracks.get(0).userId);
        assertTrue(result.hasErrors());
        assertTrue(result.firstError().contains("用户 id"));
    }

    /** 用户 id 只取一次：同一个来源第二次同步不再发用户请求。 */
    @Test
    public void embyUserIdFetchedOnce() {
        ScriptedFetcher fetcher = new ScriptedFetcher(JsonFetcher.Reply.ok(EMBY_ITEMS));
        SourceSync sync = new SourceSync(fetcher);
        sync.sync(java.util.Arrays.asList(emby()));
        sync.sync(java.util.Arrays.asList(emby()));
        assertEquals(1, fetcher.userUrls.size());
    }

    /** Subsonic 不需要用户 id：一次用户请求都不发（它没有这个概念）。 */
    @Test
    public void subsonicMakesNoUserRequest() {
        ScriptedFetcher fetcher = new ScriptedFetcher(
                JsonFetcher.Reply.ok(ALBUM_LIST_ONLY),
                JsonFetcher.Reply.ok(ALBUM_WITH_SONGS));
        SourceSync.Result result = new SourceSync(fetcher).sync(java.util.Arrays.asList(subsonic()));
        assertTrue(fetcher.userUrls.isEmpty());
        assertNull(result.tracks.get(0).userId);
    }
}
