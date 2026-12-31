package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.source.ThirdPartyRequestBuilder;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 第三方音源请求构建规则：占位符替换与逐值编码。
 *
 * <p>纯 JVM：不碰 org.json、不碰网络、不碰 Android。
 */
public class ThirdPartyRequestBuilderTest {

    private static final String TITLE = "海阔天空 (Live) & 现场";

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Map<String, String> values() {
        return ThirdPartyRequestBuilder.valuesFor("228908", TITLE, "Beyond", "320k");
    }

    @Test
    public void songNamePlaceholderInParams_isUrlEncoded() {
        ThirdPartyRequestBuilder b = new ThirdPartyRequestBuilder(
                "https://oiapi.net/api/Kuwo", params("msg", "{songName} {singer}", "n", "1", "br", "7"));
        String url = b.buildGetUrl(values());
        assertEquals("https://oiapi.net/api/Kuwo"
                        + "?msg=%E6%B5%B7%E9%98%94%E5%A4%A9%E7%A9%BA+%28Live%29+%26+%E7%8E%B0%E5%9C%BA+Beyond"
                        + "&n=1&br=7",
                url);
    }

    @Test
    public void placeholdersCoverAllDocumentedNames() {
        String api = "https://host/p?mid={mid}&songmid={songmid}&songId={songId}"
                + "&q={quality}&songName={songName}&title={title}&singer={singer}";
        String url = new ThirdPartyRequestBuilder(api, null).buildGetUrl(values());
        assertEquals("https://host/p?mid=228908&songmid=228908&songId=228908"
                + "&q=320k&songName=%E6%B5%B7%E9%98%94%E5%A4%A9%E7%A9%BA+%28Live%29+%26+%E7%8E%B0%E5%9C%BA"
                + "&title=%E6%B5%B7%E9%98%94%E5%A4%A9%E7%A9%BA+%28Live%29+%26+%E7%8E%B0%E5%9C%BA"
                + "&singer=Beyond", url);
    }

    @Test
    public void schemeAndHostAreNotEncoded() {
        String url = new ThirdPartyRequestBuilder("https://host/路径/{mid}", null)
                .buildGetUrl(values());
        // 只有替换值被编码：写死的路径段原样保留，:// 不会被转义成 %3A%2F%2F
        assertEquals("https://host/路径/228908", url);
    }

    @Test
    public void unknownPlaceholderInApiUrl_fails() {
        assertNull(new ThirdPartyRequestBuilder("https://host/p?x={unknownId}", null)
                .buildGetUrl(values()));
    }

    @Test
    public void existingQueryInApiUrl_isExtendedWithAmpersand() {
        String url = new ThirdPartyRequestBuilder("https://host/p?a=1", params("msg", "{mid}"))
                .buildGetUrl(values());
        assertEquals("https://host/p?a=1&msg=228908", url);
    }

    @Test
    public void noParams_returnsApiUrlUntouched() {
        assertEquals("https://host/p?x=1",
                new ThirdPartyRequestBuilder("https://host/p?x=1", null).buildGetUrl(values()));
    }

    @Test
    public void postBodyReplacesAndEncodes() {
        ThirdPartyRequestBuilder b = new ThirdPartyRequestBuilder("https://host/p",
                params("name", "{songName}", "singer", "{singer}", "br", "320"));
        String body = b.buildEncodedBody(values());
        assertTrue(body.startsWith("name=%E6%B5%B7%E9%98%94%E5%A4%A9%E7%A9%BA"));
        assertTrue(body.contains("&singer=Beyond"));
        assertTrue(body.endsWith("&br=320"));
        assertFalse(body.contains("{"));
    }

    @Test
    public void resolveWithoutEncoding_keepsOriginalText() {
        assertEquals("海阔天空 (Live) & 现场 Beyond",
                ThirdPartyRequestBuilder.resolve("{songName} {singer}", values()));
        assertEquals("", ThirdPartyRequestBuilder.resolve(null, values()));
    }

    @Test
    public void nonAsciiKeepsPercentEncodedNotRaw() {
        String url = new ThirdPartyRequestBuilder("https://host/p", params("msg", "晴天"))
                .buildGetUrl(values());
        assertEquals("https://host/p?msg=%E6%99%B4%E5%A4%A9", url);
    }
}
