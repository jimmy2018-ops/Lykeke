package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link UpdateChecker} 的纯函数单测：版本比较、GitHub Releases 响应解析。
 *
 * <p>不联网、不起线程、不依赖 Android 框架：只调静态方法。网络与主线程回调的接线
 * 在 {@link UpdateManagerTest} 用假检查器覆盖。
 */
public class UpdateCheckerTest {

    /** 贴近真实 GitHub latest 响应：assets 里先放一个非 apk 资产，apk 资产带 sha256 digest。 */
    private static final String RELEASE_JSON = "{"
            + "\"tag_name\":\"v0.3.0\","
            + "\"name\":\"0.3.0 内测\","
            + "\"body\":\"- 修复蓝牙断连\\n- 新增歌词源\","
            + "\"published_at\":\"2024-05-06T07:08:09Z\","
            + "\"assets\":["
            + "{\"name\":\"source.zip\",\"size\":100,"
            + "\"browser_download_url\":\"https://example.com/source.zip\"},"
            + "{\"name\":\"lynkco-tool-0.3.0.apk\",\"size\":1234567,"
            + "\"digest\":\"sha256:9f2c8e1d4b6a0c3e5f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6\","
            + "\"browser_download_url\":\"https://example.com/lynkco-tool-0.3.0.apk\"}"
            + "]}";

    // ---------------- 版本比较 ----------------

    @Test
    public void newerVersionComparesGreater() {
        assertTrue(UpdateChecker.compareVersions("0.2.0", "0.1.0") > 0);
        assertTrue(UpdateChecker.compareVersions("0.1.1", "0.1.0") > 0);
        assertTrue(UpdateChecker.compareVersions("1.0.0", "0.9.9") > 0);
    }

    @Test
    public void olderVersionComparesLess() {
        assertTrue(UpdateChecker.compareVersions("0.1.0", "0.2.0") < 0);
        assertTrue(UpdateChecker.compareVersions("0.2.0", "0.2.1") < 0);
    }

    @Test
    public void comparisonIsNumericNotLexicographic() {
        // 字符串比较会把 "0.10.0" 判成比 "0.9.0" 旧，这里必须按数值比
        assertTrue(UpdateChecker.compareVersions("0.10.0", "0.9.0") > 0);
        assertTrue(UpdateChecker.compareVersions("1.2.10", "1.2.9") > 0);
    }

    @Test
    public void missingSegmentsCountAsZero() {
        assertEquals(0, UpdateChecker.compareVersions("0.2", "0.2.0"));
        assertEquals(0, UpdateChecker.compareVersions("0.2.0.0", "0.2"));
        assertTrue(UpdateChecker.compareVersions("0.2.1", "0.2") > 0);
    }

    @Test
    public void vPrefixAndWhitespaceAreIgnored() {
        assertEquals(0, UpdateChecker.compareVersions("v0.2.0", "0.2.0"));
        assertEquals(0, UpdateChecker.compareVersions(" V1.0 ", "1.0"));
        assertTrue(UpdateChecker.compareVersions("v0.3.0", "0.2.9") > 0);
    }

    @Test
    public void buildMetadataIsIgnored() {
        assertEquals(0, UpdateChecker.compareVersions("1.0.0+2024", "1.0.0"));
        assertEquals(0, UpdateChecker.compareVersions("1.0.0+a", "1.0.0+b"));
    }

    @Test
    public void prereleaseIsOlderThanRelease() {
        assertTrue(UpdateChecker.compareVersions("1.0.0-beta", "1.0.0") < 0);
        assertTrue(UpdateChecker.compareVersions("1.0.0", "1.0.0-rc1") > 0);
        // 数字段不同时，数字段优先
        assertTrue(UpdateChecker.compareVersions("1.0.1-beta", "1.0.0") > 0);
    }

    @Test
    public void emptyOrNullIsTreatedAsZero() {
        assertEquals(0, UpdateChecker.compareVersions(null, ""));
        assertTrue(UpdateChecker.compareVersions("0.0.1", null) > 0);
        assertEquals(0, UpdateChecker.compareVersions("v", "0"));
    }

    @Test
    public void malformedLongNumberDoesNotOverflow() {
        // 超过 long 的畸形版本段不能抛异常，按饱和值比
        assertTrue(UpdateChecker.compareVersions("1.999999999999999999999", "1.2") > 0);
        assertTrue(UpdateChecker.compareVersions("1", "1.999999999999999999999") < 0);
    }

    @Test
    public void normalizeStripsPrefixAndSpaces() {
        assertEquals("0.2.0", UpdateChecker.normalizeVersion("v0.2.0"));
        assertEquals("0.2.0", UpdateChecker.normalizeVersion("  V0.2.0  "));
        assertEquals("0.2.0", UpdateChecker.normalizeVersion("0.2.0"));
        assertEquals("", UpdateChecker.normalizeVersion(null));
        assertEquals("version2", UpdateChecker.normalizeVersion("version2"));
    }

    // ---------------- 响应解析 ----------------

    @Test
    public void parseReadsTagNotesAndApkAsset() {
        UpdateInfo info = UpdateChecker.parse(RELEASE_JSON);

        assertNotNull(info);
        assertEquals("0.3.0", info.versionName);
        assertEquals("https://example.com/lynkco-tool-0.3.0.apk", info.downloadUrl);
        assertEquals(1234567L, info.sizeBytes);
        assertTrue(info.hasDownload());
        assertTrue(info.releaseNotes.contains("修复蓝牙断连"));
        assertEquals("2024-05-06", info.publishedDate());
    }


    @Test
    public void parseKeepsSha256DigestWithItsPrefix() {
        UpdateInfo info = UpdateChecker.parse(RELEASE_JSON);

        assertNotNull(info);
        assertEquals("sha256 摘要必须原样透传，不能像旧实现那样丢掉",
                "sha256:9f2c8e1d4b6a0c3e5f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6",
                info.digest);
        assertTrue("能解析出来才算可用摘要", info.hasUsableDigest());
    }

    @Test
    public void parseKeepsMd5DigestToo() {
        String json = "{\"tag_name\":\"0.6.0\",\"assets\":[{\"name\":\"a.apk\",\"size\":10,"
                + "\"digest\":\"md5:900150983cd24fb0d6963f7d28e17f72\","
                + "\"browser_download_url\":\"https://example.com/a.apk\"}]}";

        UpdateInfo info = UpdateChecker.parse(json);

        assertNotNull(info);
        assertEquals("md5 老清单要继续兼容", "md5:900150983cd24fb0d6963f7d28e17f72", info.digest);
        assertTrue(info.hasUsableDigest());
    }

    @Test
    public void parseNormalizesEqualsSeparatorToColon() {
        String json = "{\"tag_name\":\"0.6.1\",\"assets\":[{\"name\":\"a.apk\",\"size\":10,"
                + "\"digest\":\"sha256 = ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789\","
                + "\"browser_download_url\":\"https://example.com/a.apk\"}]}";

        UpdateInfo info = UpdateChecker.parse(json);

        assertNotNull(info);
        assertTrue("等号写法要归一成冒号写法", info.digest.startsWith("sha256:"));
    }

    @Test
    public void parseKeepsUnknownAlgorithmSoIntegrityCanRejectIt() {
        String json = "{\"tag_name\":\"0.7.0\",\"assets\":[{\"name\":\"a.apk\",\"size\":10,"
                + "\"digest\":\"sha512:abcdef\","
                + "\"browser_download_url\":\"https://example.com/a.apk\"}]}";

        UpdateInfo info = UpdateChecker.parse(json);

        assertNotNull(info);
        assertEquals("不认识也要原样带出来，让 ApkIntegrity 判「格式不支持」",
                "sha512:abcdef", info.digest);
        assertFalse("认不出来就不算可用摘要", info.hasUsableDigest());
    }

    @Test
    public void parseWithoutDigestYieldsEmptyAndUnusable() {
        String json = "{\"tag_name\":\"0.8.0\",\"assets\":[{\"name\":\"a.apk\",\"size\":10,"
                + "\"browser_download_url\":\"https://example.com/a.apk\"}]}";

        UpdateInfo info = UpdateChecker.parse(json);

        assertNotNull(info);
        assertEquals("", info.digest);
        assertFalse("没摘要就是不可用，下载阶段会被拦下", info.hasUsableDigest());
    }

    // ---------------- 仓库地址来自 BuildConfig，不写死在源码里 ----------------

    @Test
    public void repositoryEndpointIsNotHardcodedInSource() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/update/UpdateChecker.java");
        assertFalse("源码里不许再出现硬编码的占位账号",
                source.contains("GITHUB_OWNER = \"user\""));
        assertTrue("地址必须来自 BuildConfig 注入",
                source.contains("buildConfigString"));
        assertTrue("未配置要有判据", source.contains("endpointConfigured"));
    }

    @Test
    public void endpointConfiguredMatchesTheConstants() {
        assertEquals(!UpdateChecker.GITHUB_OWNER.isEmpty()
                        && !UpdateChecker.GITHUB_REPO.isEmpty(),
                UpdateChecker.endpointConfigured());
    }

    @Test
    public void apiUrlIsEmptyWhenNotConfigured() {
        if (!UpdateChecker.endpointConfigured()) {
            assertEquals("未配置时不能拼出请求地址", "", UpdateChecker.apiUrl());
        } else {
            assertTrue(UpdateChecker.apiUrl().startsWith("https://api.github.com/repos/"));
            assertTrue(UpdateChecker.apiUrl().endsWith("/releases/latest"));
            assertFalse("不许拼进一个空洞的 // 分隔", UpdateChecker.apiUrl().contains("//releases"));
        }
    }

    /** 读工程内文本文件（相对工程根，测试时 cwd 是 app/，故向上找一层）。 */
    private static String read(String relativePath) throws Exception {
        java.io.File direct = new java.io.File(relativePath);
        if (!direct.isFile()) {
            direct = new java.io.File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        byte[] bytes = new byte[(int) direct.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(direct);
        try {
            assertEquals("整份读进来", bytes.length, in.read(bytes));
        } finally {
            in.close();
        }
        return new String(bytes, "UTF-8");
    }

    @Test
    public void parseWithoutApkAssetStillReportsVersion() {
        String json = "{\"tag_name\":\"0.4.0\",\"body\":\"\","
                + "\"assets\":[{\"name\":\"notes.txt\",\"size\":10,"
                + "\"browser_download_url\":\"https://example.com/notes.txt\"}]}";

        UpdateInfo info = UpdateChecker.parse(json);

        assertNotNull(info);
        assertEquals("0.4.0", info.versionName);
        assertFalse("没有 apk 资产时不该给出下载地址", info.hasDownload());
        assertEquals("", info.downloadUrl);
    }

    @Test
    public void parseWithoutAssetsFieldIsTolerated() {
        UpdateInfo info = UpdateChecker.parse("{\"tag_name\":\"v1.0.0\"}");

        assertNotNull(info);
        assertEquals("1.0.0", info.versionName);
        assertFalse(info.hasDownload());
        assertEquals("", info.releaseNotes);
        assertEquals(0L, info.sizeBytes);
    }

    @Test
    public void parseRejectsUnusablePayloads() {
        assertNull("非法 JSON", UpdateChecker.parse("{not json"));
        assertNull("空响应", UpdateChecker.parse(""));
        assertNull("null 响应", UpdateChecker.parse(null));
        assertNull("不是对象", UpdateChecker.parse("[1,2,3]"));
        assertNull("缺 tag_name", UpdateChecker.parse("{\"body\":\"说明\"}"));
        assertNull("tag_name 为空", UpdateChecker.parse("{\"tag_name\":\"  \"}"));
    }

    @Test
    public void parseToleratesWrongFieldTypes() {
        String json = "{\"tag_name\":\"0.5.0\",\"body\":null,\"published_at\":123,"
                + "\"assets\":\"不是数组\"}";

        UpdateInfo info = UpdateChecker.parse(json);

        assertNotNull(info);
        assertEquals("0.5.0", info.versionName);
        assertEquals("", info.releaseNotes);
        assertFalse(info.hasDownload());
    }

    // ---------------- 值对象 ----------------

    @Test
    public void publishedDateKeepsOnlyTheDayPart() {
        UpdateInfo info = new UpdateInfo("1.0.0", "https://example.com/a.apk",
                "说明", "2024-05-06T07:08:09Z", 10);

        assertEquals("2024-05-06", info.publishedDate());
        assertEquals("版本 1.0.0", info.toString());
        assertTrue(info.hasDownload());
    }

    @Test
    public void shortPublishedAtIsUsedAsIs() {
        assertEquals("2024", new UpdateInfo("1.0.0", "", "", "2024", 0).publishedDate());
    }

    @Test
    public void nullFieldsBecomeEmptyStrings() {
        UpdateInfo info = new UpdateInfo(null, null, null, null, -5L);

        assertEquals("", info.versionName);
        assertEquals("", info.downloadUrl);
        assertEquals("", info.releaseNotes);
        assertEquals("", info.publishedAt);
        assertEquals("", info.publishedDate());
        assertEquals(0L, info.sizeBytes);
        assertFalse(info.hasDownload());
    }
}
