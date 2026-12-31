package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.source.ThirdPartyMusicSource;

import org.junit.Test;

/** 第三方源 URL 落盘与校验规则（不发网络、不碰 Android JSONObject）。 */
public class ThirdPartyMusicSourceTest {

    @Test
    public void saveAndGetUrl_roundTripAndTrim() {
        FakeKeyValueStore store = new FakeKeyValueStore();
        assertEquals("", ThirdPartyMusicSource.getUrl(store));
        assertTrue(ThirdPartyMusicSource.saveUrl(store, "  https://example.com/a.json  "));
        assertEquals("https://example.com/a.json", ThirdPartyMusicSource.getUrl(store));
        assertTrue(ThirdPartyMusicSource.saveUrl(store, "http://192.168.1.10:8080/cfg"));
        assertEquals("http://192.168.1.10:8080/cfg", ThirdPartyMusicSource.getUrl(store));
    }

    @Test
    public void saveUrl_rejectsBadInputWithoutOverwriting() {
        FakeKeyValueStore store = new FakeKeyValueStore();
        assertTrue(ThirdPartyMusicSource.saveUrl(store, "https://example.com/ok.json"));
        assertFalse(ThirdPartyMusicSource.saveUrl(store, ""));
        assertFalse(ThirdPartyMusicSource.saveUrl(store, "   "));
        assertFalse(ThirdPartyMusicSource.saveUrl(store, "ftp://example.com/a.json"));
        assertFalse(ThirdPartyMusicSource.saveUrl(store, null));
        StringBuilder longUrl = new StringBuilder("http://example.com/");
        for (int i = 0; i < 300; i++) {
            longUrl.append("abcdefgh");
        }
        assertFalse(ThirdPartyMusicSource.saveUrl(store, longUrl.toString()));
        assertEquals("https://example.com/ok.json", ThirdPartyMusicSource.getUrl(store));
    }
}
