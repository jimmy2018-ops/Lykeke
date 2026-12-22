package com.lykeke.launcher.dlna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link DidlLite} 单测：结构、转义、时长格式、可选字段。
 */
public class DidlLiteTest {

    private static DidlLite.Track track(String title, String artist, String album,
                                        String uri, String mime, long seconds) {
        return new DidlLite.Track(title, artist, album, uri, mime, seconds);
    }

    @Test
    public void renderContainsNamespacesAndClass() {
        String xml = DidlLite.render(track("歌", null, null, "http://x/a.mp3", "audio/mpeg", 0));
        assertTrue(xml.startsWith("<DIDL-Lite xmlns:dc=\"http://purl.org/dc/elements/1.1/\" "));
        assertTrue(xml.contains("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" "));
        assertTrue(xml.contains("xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\">"));
        assertTrue(xml.contains("<upnp:class>object.item.audioItem.musicTrack</upnp:class>"));
        assertTrue(xml.endsWith("</item></DIDL-Lite>"));
    }

    @Test
    public void renderIncludesTitleArtistAlbum() {
        String xml = DidlLite.render(track("标题", "艺术家", "专辑", "http://x/a.mp3",
                "audio/mpeg", 0));
        assertTrue(xml.contains("<dc:title>标题</dc:title>"));
        assertTrue(xml.contains("<dc:creator>艺术家</dc:creator>"));
        assertTrue(xml.contains("<upnp:album>专辑</upnp:album>"));
    }

    @Test
    public void renderEscapesAllFiveSpecialChars() {
        String xml = DidlLite.render(track("A & B <C> \"D\" 'E'", null, null,
                "http://x/a?b=1&c=2", "audio/mpeg", 0));
        assertTrue(xml.contains("<dc:title>A &amp; B &lt;C&gt; &quot;D&quot; &apos;E&apos;</dc:title>"));
        assertTrue(xml.contains("http://x/a?b=1&amp;c=2"));
    }

    @Test
    public void renderOmitsBlankArtistAndAlbum() {
        String xml = DidlLite.render(track("歌", "  ", "", "http://x/a.mp3", "audio/mpeg", 0));
        assertFalse(xml.contains("<dc:creator>"));
        assertFalse(xml.contains("<upnp:album>"));
    }

    @Test
    public void renderIncludesDurationWhenPositive() {
        String xml = DidlLite.render(track("歌", null, null, "http://x/a.mp3", "audio/mpeg", 184));
        assertTrue(xml.contains("duration=\"00:03:04\""));
    }

    @Test
    public void renderOmitsDurationWhenZero() {
        String xml = DidlLite.render(track("歌", null, null, "http://x/a.mp3", "audio/mpeg", 0));
        assertFalse(xml.contains("duration="));
    }

    @Test
    public void renderResUsesProtocolInfoAndUri() {
        String xml = DidlLite.render(track("歌", null, null, "http://192.168.1.5:8000/m?t=1",
                "audio/flac", 0));
        assertTrue(xml.contains("<res protocolInfo=\"http-get:*:audio/flac:*\">"));
        assertTrue(xml.contains(">http://192.168.1.5:8000/m?t=1</res>"));
    }

    @Test
    public void renderUsesDefaultMimeWhenBlank() {
        String xml = DidlLite.render(track("歌", null, null, "http://x/a", "", 0));
        assertTrue(xml.contains("http-get:*:audio/mpeg:*"));
    }

    @Test
    public void formatDurationPadsAndHandlesHours() {
        assertEquals("00:00:00", DidlLite.formatDuration(0));
        assertEquals("00:01:05", DidlLite.formatDuration(65));
        assertEquals("01:01:01", DidlLite.formatDuration(3661));
        assertEquals("00:00:00", DidlLite.formatDuration(-10));
    }

    @Test
    public void renderWithChineseAndEmojiDoesNotThrow() {
        String xml = DidlLite.render(track("歌🎵名", "艺🎤术家", "专💿辑", "http://x/a",
                "audio/mpeg", 1));
        assertTrue(xml.contains("歌🎵名"));
        assertTrue(xml.contains("艺🎤术家"));
    }

    @Test
    public void withUriReplacesOnlyUri() {
        DidlLite.Track original = track("歌", "艺术家", "专辑", "http://old", "audio/mpeg", 10);
        DidlLite.Track replaced = original.withUri("http://new");
        assertEquals("http://new", replaced.uri());
        assertEquals("歌", replaced.title());
        assertEquals("艺术家", replaced.artist());
        assertEquals("专辑", replaced.album());
        assertEquals(10L, replaced.durationSeconds());
    }

    @Test
    public void renderNullTrackReturnsEmpty() {
        assertEquals("", DidlLite.render(null));
    }
}
