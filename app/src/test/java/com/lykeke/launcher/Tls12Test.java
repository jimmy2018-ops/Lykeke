package com.lykeke.launcher.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;




import org.junit.Test;

/**
 * TLS 1.2 启用逻辑测试。
 *
 * <p>这是 API 19 上最关键的一段逻辑：平台支持 TLS 1.2 但默认不启用，
 * 协议列表的补全必须正确，否则所有 HTTPS 请求都会握手失败。
 */
public class Tls12Test {

    @Test
    public void addsTls12WhenSupportedButNotEnabled() {
        String[] supported = {"SSLv3", "TLSv1", "TLSv1.1", "TLSv1.2"};
        String[] enabled = {"TLSv1"};
        String[] out = Tls12.enableTls12IfSupported(supported, enabled);
        assertNotNull(out);
        assertTrue(contains(out, "TLSv1.2"));
        assertTrue(contains(out, "TLSv1.1"));
    }

    @Test
    public void prefersTls13OverTls12() {
        String[] supported = {"TLSv1", "TLSv1.2", "TLSv1.3"};
        String[] out = Tls12.enableTls12IfSupported(supported, new String[]{"TLSv1"});
        assertNotNull(out);
        // TLS 1.3 应排在 TLS 1.2 之前
        int i13 = indexOf(out, "TLSv1.3");
        int i12 = indexOf(out, "TLSv1.2");
        assertTrue(i13 >= 0 && i12 >= 0 && i13 < i12);
    }

    @Test
    public void returnsNullWhenTls12Unsupported() {
        // API 17/18 的平台只有 SSLv3 + TLSv1，补全无意义
        String[] supported = {"SSLv3", "TLSv1"};
        assertNull(Tls12.enableTls12IfSupported(supported, new String[]{"TLSv1"}));
    }

    @Test
    public void returnsNullWhenAlreadyEnabled() {
        String[] supported = {"TLSv1", "TLSv1.2"};
        String[] enabled = {"TLSv1", "TLSv1.2"};
        assertNull(Tls12.enableTls12IfSupported(supported, enabled));
    }

    @Test
    public void handlesNullInputs() {
        assertNull(Tls12.enableTls12IfSupported(null, new String[]{"TLSv1"}));
        assertNull(Tls12.enableTls12IfSupported(new String[]{"TLSv1.2"}, null));
    }

    @Test
    public void stripsJsonpWrapper() {
        assertEquals("{\"a\":1}", Http.firstJsonCallback("callback({\"a\":1})"));
        assertEquals("{\"a\":1}", Http.firstJsonCallback("{\"a\":1}"));
        // 嵌套括号不应截断
        assertEquals("{\"a\":\"x)y\"}", Http.firstJsonCallback("cb({\"a\":\"x)y\"})"));
    }

    /**
     * 回归：歌名里带括号时不能当成 JSONP 裁剪。
     * 网易云搜索结果含 "海阔天空(Live)"，旧实现按首个 "(" 截断会把整个响应切成碎片。
     */
    @Test
    public void keepsBracketsInsidePlainJson() {
        String body = "{\"result\":{\"songs\":[{\"name\":\"海阔天空(Live)\",\"id\":123}]}}";
        assertEquals(body, Http.firstJsonCallback(body));
        String spaced = "{\"result\":{\"songs\":[{\"name\":\"海阔天空 (Live)\"}]}}";
        assertEquals(spaced, Http.firstJsonCallback(spaced));
        // 数组开头的 JSON 同样不受影响
        assertEquals("[1,2]", Http.firstJsonCallback("[1,2]"));
    }

    @Test
    public void decodesGbkWhenUtf8Fails() {
        // "中文" 的 GBK 字节
        byte[] gbk = {(byte) 0xD6, (byte) 0xD0, (byte) 0xCE, (byte) 0xC4};
        assertEquals("中文", Http.decode(gbk));
        assertEquals("plain", Http.decode("plain".getBytes()));
    }

    private static boolean contains(String[] arr, String v) {
        return indexOf(arr, v) >= 0;
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(v)) {
                return i;
            }
        }
        return -1;
    }
}
