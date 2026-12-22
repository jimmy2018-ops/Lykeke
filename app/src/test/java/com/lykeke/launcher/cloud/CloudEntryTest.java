package com.lykeke.launcher.cloud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 云盘条目判定、缓存淘汰与来源三态的单测。
 */
public class CloudEntryTest {

    // ---------------- 扩展名与类型 ----------------

    @Test
    public void audioExtensionsAreRecognised() {
        String[] audio = {"a.mp3", "b.M4A", "c.aac", "d.flac", "e.wav", "f.ogg", "g.opus"};
        for (String name : audio) {
            assertEquals("应判为音频：" + name,
                    CloudEntry.KIND_AUDIO, CloudMediaKind.kindOfFile(name));
        }
    }

    @Test
    public void unsupportedFormatsAreOther() {
        String[] other = {"a.ape", "b.wma", "c.dsf", "d.m3u", "e.m3u8", "f.txt", "g.flac.download"};
        for (String name : other) {
            assertEquals("应判为不可播：" + name,
                    CloudEntry.KIND_OTHER, CloudMediaKind.kindOfFile(name));
        }
    }

    @Test
    public void extensionEdgeCases() {
        assertEquals("mp3", CloudMediaKind.extensionOf("A.MP3"));
        assertEquals("", CloudMediaKind.extensionOf("noext"));
        assertEquals("", CloudMediaKind.extensionOf(".hidden"));
        assertEquals("", CloudMediaKind.extensionOf("trailing."));
        assertEquals("", CloudMediaKind.extensionOf(null));
    }

    // ---------------- 排序 ----------------

    @Test
    public void dirsComeFirstThenNameCaseInsensitive() {
        List<CloudEntry> raw = new ArrayList<CloudEntry>();
        raw.add(new CloudEntry("/z.mp3", "z.mp3", CloudEntry.KIND_AUDIO, 1L, 0L));
        raw.add(new CloudEntry("/Beta", "Beta", CloudEntry.KIND_DIR, 0L, 0L));
        raw.add(new CloudEntry("/a.mp3", "a.mp3", CloudEntry.KIND_AUDIO, 1L, 0L));
        raw.add(new CloudEntry("/alpha", "alpha", CloudEntry.KIND_DIR, 0L, 0L));
        List<CloudEntry> sorted = CloudMediaKind.sorted(raw);
        assertEquals("alpha", sorted.get(0).name);
        assertEquals("Beta", sorted.get(1).name);
        assertEquals("a.mp3", sorted.get(2).name);
        assertEquals("z.mp3", sorted.get(3).name);
    }

    @Test
    public void sortingNullIsSafe() {
        assertTrue(CloudMediaKind.sorted(null).isEmpty());
    }

    // ---------------- 大小文本 ----------------

    @Test
    public void sizeTextFormatsTwoTiers() {
        assertEquals("--", new CloudEntry("/a", "a", CloudEntry.KIND_AUDIO, 0L, 0L).sizeText());
        assertEquals("1 KB", new CloudEntry("/a", "a", CloudEntry.KIND_AUDIO, 1024L, 0L).sizeText());
        assertEquals("5.0 MB",
                new CloudEntry("/a", "a", CloudEntry.KIND_AUDIO, 5L * 1024L * 1024L, 0L).sizeText());
        assertEquals("3.5 MB",
                new CloudEntry("/a", "a", CloudEntry.KIND_AUDIO,
                        3L * 1024L * 1024L + 512L * 1024L, 0L).sizeText());
    }

    @Test
    public void negativeSizeMeansUnknown() {
        CloudEntry entry = new CloudEntry("/a", "a", CloudEntry.KIND_AUDIO, -5L, -1L);
        assertEquals(0L, entry.sizeBytes);
        assertEquals(0L, entry.modifiedMs);
        assertEquals("--", entry.sizeText());
    }

    // ---------------- 缓存淘汰（纯函数） ----------------

    @Test
    public void evictionRemovesOldestFirst() throws Exception {
        List<CloudFileCache.Entry> entries = new ArrayList<CloudFileCache.Entry>();
        entries.add(entry("old.mp3", 40L, 1000L));
        entries.add(entry("mid.mp3", 40L, 2000L));
        entries.add(entry("new.mp3", 40L, 3000L));
        List<String> victims = CloudFileCache.planEviction(entries, 80L);
        assertEquals(Arrays.asList("old.mp3"), victims);
    }

    @Test
    public void evictionClearsWhenLimitIsZero() {
        List<CloudFileCache.Entry> entries = new ArrayList<CloudFileCache.Entry>();
        entries.add(entry("a.mp3", 10L, 1L));
        entries.add(entry("b.mp3", 10L, 2L));
        assertEquals(2, CloudFileCache.planEviction(entries, 0L).size());
    }

    @Test
    public void evictionKeepsEverythingUnderLimit() {
        List<CloudFileCache.Entry> entries = new ArrayList<CloudFileCache.Entry>();
        entries.add(entry("a.mp3", 10L, 1L));
        entries.add(entry("b.mp3", 10L, 2L));
        assertTrue(CloudFileCache.planEviction(entries, 1000L).isEmpty());
    }

    @Test
    public void evictionHandlesEmptyAndNull() {
        assertTrue(CloudFileCache.planEviction(null, 100L).isEmpty());
        assertTrue(CloudFileCache.planEviction(Collections.<CloudFileCache.Entry>emptyList(), 100L).isEmpty());
    }

    @Test
    public void cacheFileNameIsStableAndKeepsExtension() {
        String first = CloudFileCache.fileNameOf("/music/周杰伦 - 稻香.mp3");
        String second = CloudFileCache.fileNameOf("/music/周杰伦 - 稻香.mp3");
        assertEquals("同一路径必须同一文件名", first, second);
        assertTrue("必须保留扩展名：" + first, first.endsWith(".mp3"));
        assertTrue("去掉扩展名后是 32 位十六进制",
                first.substring(0, first.length() - 4).matches("[0-9a-f]{32}"));
    }

    @Test
    public void cacheFileNameDiffersPerPath() {
        assertFalse(CloudFileCache.fileNameOf("/music/a.mp3")
                .equals(CloudFileCache.fileNameOf("/music/b.mp3")));
    }

    @Test
    public void cacheFileNameHandlesNoExtension() {
        String name = CloudFileCache.fileNameOf("/music/noext");
        assertTrue("没有扩展名时给 .audio：" + name, name.endsWith(".audio"));
        assertNull(CloudFileCache.fileNameOf(""));
        assertNull(CloudFileCache.fileNameOf(null));
    }

    private static CloudFileCache.Entry entry(String name, long size, long modified) {
        return new CloudFileCache.Entry(name, size, modified);
    }

    // ---------------- 来源态 ----------------

    @Test
    public void onlyCloudNeedsNetwork() {
        assertTrue(CloudPlaySource.CLOUD.needsNetwork());
        assertFalse(CloudPlaySource.LOCAL.needsNetwork());
    }

    @Test
    public void bluetoothTokenIsNotResurrected() {
        // 必须回落成本地（与未知 token 同一口径），绝不能还原出一个造不出来的态
        assertEquals("已删除的来源必须回落本地",
                CloudPlaySource.LOCAL, CloudPlaySource.fromToken("bluetooth"));
        assertEquals("枚举里是本地、云盘、收音机三种",
                3, CloudPlaySource.values().length);
    }

    @Test
    public void fromTokenRoundTripsAndFallsBackToLocal() {
        for (CloudPlaySource source : CloudPlaySource.values()) {
            assertEquals(source, CloudPlaySource.fromToken(source.token));
        }
        assertEquals("未知 token 必须回落本地（老配置零迁移）",
                CloudPlaySource.LOCAL, CloudPlaySource.fromToken("nonsense"));
        assertEquals(CloudPlaySource.LOCAL, CloudPlaySource.fromToken(null));
        assertEquals(CloudPlaySource.LOCAL, CloudPlaySource.fromToken(""));
    }

    @Test
    public void switchToCloudIsBlockedWhenUnavailable() {
        assertEquals("云盘不可用时点云盘片必须留在当前态",
                CloudPlaySource.LOCAL,
                CloudPlaySource.resolve(CloudPlaySource.CLOUD, CloudPlaySource.LOCAL, false));
        assertEquals("已在云盘态时也不会被踢走",
                CloudPlaySource.CLOUD,
                CloudPlaySource.resolve(CloudPlaySource.CLOUD, CloudPlaySource.CLOUD, false));
    }

    @Test
    public void switchToCloudSucceedsWhenAvailable() {
        assertEquals(CloudPlaySource.CLOUD,
                CloudPlaySource.resolve(CloudPlaySource.CLOUD, CloudPlaySource.LOCAL, true));
    }

    @Test
    public void otherSwitchesAreAlwaysAllowed() {
        assertEquals(CloudPlaySource.LOCAL,
                CloudPlaySource.resolve(CloudPlaySource.LOCAL, CloudPlaySource.CLOUD, false));
        assertEquals(CloudPlaySource.CLOUD,
                CloudPlaySource.resolve(CloudPlaySource.CLOUD, CloudPlaySource.CLOUD, true));
    }

    @Test
    public void resolveHandlesNullRequests() {
        assertEquals(CloudPlaySource.CLOUD,
                CloudPlaySource.resolve(null, CloudPlaySource.CLOUD, true));
        assertEquals(CloudPlaySource.LOCAL, CloudPlaySource.resolve(null, null, true));
    }

    @Test
    public void unavailableHintDiffersByConfigState() {
        assertEquals("还没配置云盘地址，请先到设置里填写",
                CloudPlaySource.unavailableHint(false));
        assertEquals("云盘连不上，已留在当前来源",
                CloudPlaySource.unavailableHint(true));
    }

    // ---------------- 配置对象 ----------------

    @Test
    public void configNormalizesRootAndLimit() {
        CloudConfig config = new CloudConfig("https://nas/dav", "u", "/music/", false, 200);
        assertEquals("/music", config.rootPath);
        assertTrue(config.isConfigured());
        assertFalse(config.isAnonymous());
    }

    @Test
    public void emptyConfigIsNotConfigured() {
        assertFalse(CloudConfig.EMPTY.isConfigured());
        assertTrue(CloudConfig.EMPTY.isAnonymous());
        assertEquals("/", CloudConfig.EMPTY.rootPath);
    }

    @Test
    public void cacheLimitIsSanitized() {
        assertEquals(0, CloudConfig.sanitizeLimit(-1));
        assertEquals(0, CloudConfig.sanitizeLimit(0));
        assertEquals(200, CloudConfig.sanitizeLimit(200));
        // 上限钳到 4096 MB（车机闪存撑不住更大）
        assertEquals(4096, CloudConfig.sanitizeLimit(99999));
    }

    @Test
    public void configNeverPrintsUserName() {
        CloudConfig config = new CloudConfig("https://nas/dav", "alice", "/", false, 200);
        String text = config.toString();
        assertFalse("日志脱敏：toString 不许带用户名", text.contains("alice"));
        assertTrue(text.contains("https://nas/dav"));
    }

    @Test
    public void withRootPathKeepsOtherFields() {
        CloudConfig base = new CloudConfig("https://nas/dav", "u", "/", true, 500);
        CloudConfig moved = base.withRootPath("/music");
        assertEquals("/music", moved.rootPath);
        assertEquals(base.baseUrl, moved.baseUrl);
        assertEquals(base.userName, moved.userName);
        assertEquals(base.allowPlainHttp, moved.allowPlainHttp);
        assertEquals(base.cacheLimitMb, moved.cacheLimitMb);
    }

    // ---------------- 错误码 ----------------

    @Test
    public void httpStatusMapsToErrorCodes() {
        assertEquals(CloudError.NONE, CloudError.fromHttpStatus(200));
        assertEquals(CloudError.NONE, CloudError.fromHttpStatus(207));
        assertEquals(CloudError.UNAUTHORIZED, CloudError.fromHttpStatus(401));
        assertEquals(CloudError.UNAUTHORIZED, CloudError.fromHttpStatus(403));
        assertEquals(CloudError.NOT_FOUND, CloudError.fromHttpStatus(404));
        assertEquals(CloudError.NOT_WEBDAV, CloudError.fromHttpStatus(405));
        assertEquals(CloudError.NOT_WEBDAV, CloudError.fromHttpStatus(501));
        assertEquals(CloudError.TIMEOUT, CloudError.fromHttpStatus(408));
        assertEquals(CloudError.SERVER_ERROR, CloudError.fromHttpStatus(500));
    }

    @Test
    public void everyErrorHasHumanMessage() {
        int[] codes = {
                CloudError.NOT_CONFIGURED, CloudError.BAD_URL, CloudError.UNREACHABLE,
                CloudError.TLS_FAILED, CloudError.UNAUTHORIZED, CloudError.NOT_FOUND,
                CloudError.NOT_WEBDAV, CloudError.SERVER_ERROR, CloudError.TIMEOUT,
                CloudError.BAD_RESPONSE, CloudError.TOO_MANY, CloudError.BAD_CREDENTIAL,
                CloudError.STORAGE, CloudError.PLAYBACK, CloudError.UNKNOWN
        };
        for (int code : codes) {
            String message = new CloudError(code, "").message();
            assertFalse("错误码 " + code + " 必须有一句人话", message.isEmpty());
        }
        assertTrue(new CloudError(CloudError.NONE, "").message().isEmpty());
    }

    @Test
    public void authProblemsAndRetryableAreClassified() {
        assertTrue(new CloudError(CloudError.UNAUTHORIZED, "").isAuthProblem());
        assertTrue(new CloudError(CloudError.BAD_CREDENTIAL, "").isAuthProblem());
        assertFalse(new CloudError(CloudError.NOT_FOUND, "").isAuthProblem());
        assertTrue(new CloudError(CloudError.TIMEOUT, "").isRetryable());
        assertTrue(new CloudError(CloudError.UNREACHABLE, "").isRetryable());
        assertFalse(new CloudError(CloudError.BAD_URL, "").isRetryable());
    }

    @Test
    public void okOnlyForNoneCode() {
        assertTrue(CloudError.none().ok());
        assertFalse(new CloudError(CloudError.NOT_FOUND, "").ok());
    }

    // ---------------- HTTP 日期 ----------------

    @Test
    public void parsesAllThreeHttpDateFormats() {
        long expected = 784111777000L;      // 1994-11-06T08:49:37Z
        assertEquals(expected, WebDavHttpDate.parse("Sun, 06 Nov 1994 08:49:37 GMT"));
        assertEquals(expected, WebDavHttpDate.parse("Sunday, 06-Nov-94 08:49:37 GMT"));
        assertEquals(expected, WebDavHttpDate.parse("Sun Nov  6 08:49:37 1994"));
    }

    @Test
    public void badDateGivesZero() {
        assertEquals(0L, WebDavHttpDate.parse(null));
        assertEquals(0L, WebDavHttpDate.parse(""));
        assertEquals(0L, WebDavHttpDate.parse("nonsense"));
        assertEquals(0L, WebDavHttpDate.parse("2026-11-05T10:00:00Z"));
    }

    @Test
    public void leapYearIsHandled() {
        long mar1 = WebDavHttpDate.parse("Thu, 01 Mar 2024 00:00:00 GMT");
        long feb29 = WebDavHttpDate.parse("Thu, 29 Feb 2024 00:00:00 GMT");
        assertEquals("2024 是闰年，2/29 存在且比 3/1 早一天",
                86400000L, mar1 - feb29);
    }
}
