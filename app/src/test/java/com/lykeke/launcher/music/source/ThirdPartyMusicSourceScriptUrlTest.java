package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ThirdPartyMusicSource#isScriptUrl}：两种音源的判据。
 *
 * <p>判错的两种代价都很具体：把脚本当 JSON 去解析，用户看到「配置里没有可用音源」；
 * 把 JSON 当脚本去跑，QuickJS 里直接语法错，用户等满超时。
 */
public class ThirdPartyMusicSourceScriptUrlTest {

    @Test
    public void plainJsUrlIsScript() {
        assertTrue(ThirdPartyMusicSource.isScriptUrl("https://x.test/source.js"));
        assertTrue(ThirdPartyMusicSource.isScriptUrl("http://x.test/a/b/c.js"));
    }

    /** 带版本号是最常见的形态，判错就会误走 JSON 分支。 */
    @Test
    public void jsUrlWithQueryOrFragmentIsStillScript() {
        assertTrue(ThirdPartyMusicSource.isScriptUrl("https://x.test/source.js?v=2"));
        assertTrue(ThirdPartyMusicSource.isScriptUrl("https://x.test/source.js#top"));
        assertTrue(ThirdPartyMusicSource.isScriptUrl("https://x.test/source.JS"));
    }

    @Test
    public void jsonConfigIsNotScript() {
        assertFalse(ThirdPartyMusicSource.isScriptUrl("https://x.test/config.json"));
        assertFalse(ThirdPartyMusicSource.isScriptUrl("https://x.test/api/config"));
        assertFalse(ThirdPartyMusicSource.isScriptUrl("https://x.test/js?file=source"));
    }

    /** 非 http(s) 一律不算，避免把本地路径当网络脚本。 */
    @Test
    public void nonHttpIsNeverScript() {
        assertFalse(ThirdPartyMusicSource.isScriptUrl("file:///sdcard/source.js"));
        assertFalse(ThirdPartyMusicSource.isScriptUrl("/sdcard/source.js"));
        assertFalse(ThirdPartyMusicSource.isScriptUrl(""));
        assertFalse(ThirdPartyMusicSource.isScriptUrl(null));
    }
}
