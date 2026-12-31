package com.lykeke.launcher.music.source.js;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;

import org.junit.Test;

/**
 * {@link JsSourceProtocol} 的协议口径。
 *
 * <p>这一层是最容易悄悄错的地方：字段名差一个字母，脚本就会报「歌曲缺少平台标识」，
 * 而界面上只会显示「没给出可播地址」，看不出是宿主拼错了。
 */
public class JsSourceProtocolTest {

    private static Song song() {
        Song song = new Song();
        song.id = "003OUlho2HcRHC";
        song.title = "测试歌曲";
        song.artist = "测试歌手";
        song.album = "测试专辑";
        song.durationSec = 245;
        song.provider = Source.QQ;
        return song;
    }

    /** 三个平台各自读的字段都要有：腾讯 songmid、网易 id、酷狗 hash。 */
    @Test
    public void musicInfoCarriesEveryPlatformIdField() {
        String info = JsSourceProtocol.musicInfoOf(song(), "tx");
        assertEquals("003OUlho2HcRHC", JsSourceProtocol.fieldOf(info, "songmid"));
        assertEquals("003OUlho2HcRHC", JsSourceProtocol.fieldOf(info, "songId"));
        assertEquals("003OUlho2HcRHC", JsSourceProtocol.fieldOf(info, "hash"));
        assertEquals("003OUlho2HcRHC", JsSourceProtocol.fieldOf(info, "id"));
        assertEquals("测试歌曲", JsSourceProtocol.fieldOf(info, "name"));
        assertEquals("测试歌手", JsSourceProtocol.fieldOf(info, "singer"));
        assertEquals("测试专辑", JsSourceProtocol.fieldOf(info, "albumName"));
        assertEquals("4:05", JsSourceProtocol.fieldOf(info, "interval"));
    }

    /** 空字段不能写进去：脚本用「字段是否存在」判平台，写入空串会骗过它。 */
    @Test
    public void musicInfoSkipsBlankFields() {
        Song blank = new Song();
        blank.provider = Source.NETEASE;
        String info = JsSourceProtocol.musicInfoOf(blank, "wy");
        assertFalse(info.contains("\"songmid\""));
        assertFalse(info.contains("\"name\""));
        assertFalse(info.contains("\"interval\""));
    }

    @Test
    public void requestEventMatchesScriptContract() {
        String info = JsSourceProtocol.musicInfoOf(song(), "tx");
        String event = JsSourceProtocol.requestEventOf("tx", "flac", info);
        assertEquals("musicUrl", JsSourceProtocol.fieldOf(event, "action"));
        assertEquals("tx", JsSourceProtocol.fieldOf(event, "source"));
        assertEquals("flac", JsSourceProtocol.fieldOf(event, "type"));
        assertTrue(event.contains("\"musicInfo\":{"));
    }

    /** 音质传空时必须给默认值，脚本拿到空 type 会直接抛错。 */
    @Test
    public void blankQualityFallsBackToDefault() {
        String event = JsSourceProtocol.requestEventOf("tx", "  ", "{}");
        assertEquals(JsSourceProtocol.DEFAULT_QUALITY,
                JsSourceProtocol.fieldOf(event, "type"));
    }

    @Test
    public void platformMappingCoversThreeSources() {
        assertEquals("tx", JsSourceProtocol.platformOf(Source.QQ));
        assertEquals("wy", JsSourceProtocol.platformOf(Source.NETEASE));
        assertEquals("kg", JsSourceProtocol.platformOf(Source.KUGOU));
        assertEquals(null, JsSourceProtocol.platformOf(null));
    }

    /** 脚本的三种成功回话都必须认。 */
    @Test
    public void parseStreamUrlAcceptsBareQuotedAndObject() {
        assertEquals("https://a.test/x.mp3",
                JsSourceProtocol.parseStreamUrl("https://a.test/x.mp3"));
        assertEquals("https://a.test/x.mp3",
                JsSourceProtocol.parseStreamUrl("\"https://a.test/x.mp3\""));
        assertEquals("https://a.test/x.mp3",
                JsSourceProtocol.parseStreamUrl("{\"url\":\"https://a.test/x.mp3\"}"));
    }

    /** 非 http(s)、超长、错误信息都不能被当成播放地址。 */
    @Test
    public void parseStreamUrlRejectsNonPlayable() {
        assertEquals("", JsSourceProtocol.parseStreamUrl(""));
        assertEquals("", JsSourceProtocol.parseStreamUrl("file:///sdcard/x.mp3"));
        assertEquals("", JsSourceProtocol.parseStreamUrl("{\"error\":\"拒绝\"}"));
        assertEquals("", JsSourceProtocol.parseStreamUrl("javascript:alert(1)"));
        StringBuilder huge = new StringBuilder("https://a.test/");
        while (huge.length() < 2100) {
            huge.append('x');
        }
        assertEquals("", JsSourceProtocol.parseStreamUrl(huge.toString()));
    }

    @Test
    public void errorTextPrefersScriptMessage() {
        assertEquals("没有可用音源",
                JsSourceProtocol.errorTextOf("{\"error\":\"没有可用音源\"}"));
        assertFalse(JsSourceProtocol.errorTextOf("不是 JSON").isEmpty());
        assertFalse(JsSourceProtocol.errorTextOf(null).isEmpty());
    }

    @Test
    public void isSuccessTracksParseResult() {
        assertTrue(JsSourceProtocol.isSuccess("https://a.test/x.mp3"));
        assertFalse(JsSourceProtocol.isSuccess("{\"error\":\"x\"}"));
    }

    /** 秒数 → {@code mm:ss}；个位数秒要补零，否则脚本算时长会差。 */
    @Test
    public void intervalFormatPadsSeconds() {
        assertEquals("4:05", JsSourceProtocol.formatInterval(245));
        assertEquals("0:09", JsSourceProtocol.formatInterval(9));
        assertEquals("10:00", JsSourceProtocol.formatInterval(600));
        assertEquals("", JsSourceProtocol.formatInterval(0));
        assertEquals("", JsSourceProtocol.formatInterval(-1));
    }
}
