package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * {@link CoverSearch} 记忆表键单测（P0-1）。
 *
 * <p>只测纯逻辑：键的归一化与去重口径。真正联网的 {@code search()} 需要外网，
 * 归在真机验证，不在 JVM 单测里跑。
 */
public class CoverSearchTest {

    @Before
    public void setUp() {
        CoverSearch.clearMemo();
    }

    @Test
    public void memoKeyJoinsTitleAndArtist() {
        String key = CoverSearch.memoKey("海阔天空", "Beyond");
        assertTrue("键里要有歌名", key.contains("|"));
        assertTrue(key.startsWith("海阔天空"));
    }

    @Test
    public void memoKeyIsEmptyWithoutTitle() {
        assertEquals("没歌名就无从查起", "", CoverSearch.memoKey(null, "Beyond"));
        assertEquals("", CoverSearch.memoKey("", "Beyond"));
        assertEquals("", CoverSearch.memoKey("   ", "Beyond"));
    }

    @Test
    public void memoKeyIgnoresArtistWhenMissing() {
        assertEquals("歌手未知时按空歌手建键，与 null 同键",
                CoverSearch.memoKey("海阔天空", null), CoverSearch.memoKey("海阔天空", ""));
    }

    @Test
    public void memoKeyNormalizesCaseAndWidth() {
        assertEquals("大小写与全半角归一化后同键",
                CoverSearch.memoKey("Hello", "Adele"), CoverSearch.memoKey("hello", "adele"));
    }

    @Test
    public void memoKeyDiffersForDifferentSongs() {
        assertNotEquals(CoverSearch.memoKey("Hello", "Adele"),
                CoverSearch.memoKey("Hello", "Someone"));
        assertNotEquals(CoverSearch.memoKey("Hello", "Adele"),
                CoverSearch.memoKey("Rolling", "Adele"));
    }

    @Test
    public void resolveWithBlankTitleCallsBackWithEmptyImmediately() {
        final String[] got = {null};
        CoverSearch.resolve(null, "Adele", new CoverSearch.Callback() {
            @Override
            public void onResolved(String coverUrl) {
                got[0] = coverUrl;
            }
        });
        assertEquals("没歌名不必起线程，直接回空串", "", got[0]);
    }

    @Test
    public void resolveToleratesNullCallback() {
        CoverSearch.resolve("", "Adele", null);   // 不抛异常即通过
    }
}
