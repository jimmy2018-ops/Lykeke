package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinText} 单行规范化与省略号收口单测（JVM 纯 Java 假字宽）。
 */
public class ClusterSkinTextTest {

    private static final float CHAR_W = 10f;

    private static final ClusterSkinText.WidthMeasurer FIXED_WIDTH =
            new ClusterSkinText.WidthMeasurer() {
                @Override
                public float measure(String text, int start, int end) {
                    return (end - start) * CHAR_W;
                }
            };

    @Test
    public void textThatFitsReturnsOriginalInstanceUnchanged() {
        String clean = "Keep right";
        String out = ClusterSkinText.ellipsize(clean, 100f, FIXED_WIDTH);
        assertSame(clean, out);
        assertEquals("km/h", ClusterSkinText.normalizeSingleLine("km/h"));
    }

    @Test
    public void overflowingTextGetsEllipsisAndStaysWithinBudget() {
        String raw = "abcdefghijklmnopqrst"; // 20 字符 = 200px
        String out = ClusterSkinText.ellipsize(raw, 105f, FIXED_WIDTH);
        assertEquals("abcdefghi…", out); // 9*10 + 10 = 100 <= 105，10 个字符会到 110 > 105
        assertTrue(FIXED_WIDTH.measure(out, 0, out.length()) <= 105f);

        String exact = ClusterSkinText.ellipsize(raw, 110f, FIXED_WIDTH);
        assertEquals("abcdefghij…", exact);
        assertEquals(110f, FIXED_WIDTH.measure(exact, 0, exact.length()), 0f);
    }

    @Test
    public void newlineTabAndCrCollapseToSingleSpacesAndTrim() {
        assertEquals("a b c", ClusterSkinText.normalizeSingleLine("  a\n\t b\r\nc  "));
        assertEquals("a b", ClusterSkinText.normalizeSingleLine("\r\na\u000B\f\tb\n"));
        assertEquals("单行 lyrics 保持", ClusterSkinText.normalizeSingleLine("单行 lyrics 保持"));
        assertEquals("", ClusterSkinText.normalizeSingleLine("   \n\t  "));
        assertEquals("a b", ClusterSkinText.normalizeSingleLine("a\u00A0b"));
    }

    @Test
    public void nullAndNonPositiveWidthAndNullMeasurerReturnEmpty() {
        assertEquals("", ClusterSkinText.normalizeSingleLine(null));
        assertEquals("", ClusterSkinText.ellipsize(null, 100f, FIXED_WIDTH));
        assertEquals("", ClusterSkinText.ellipsize("", 100f, FIXED_WIDTH));
        assertEquals("", ClusterSkinText.ellipsize("abc", 0f, FIXED_WIDTH));
        assertEquals("", ClusterSkinText.ellipsize("abc", -10f, FIXED_WIDTH));
        assertEquals("", ClusterSkinText.ellipsize("abc", Float.NaN, FIXED_WIDTH));
        assertEquals("", ClusterSkinText.ellipsize("abc", 100f, null));
    }

    @Test
    public void tinyBudgetNarrowerThanEllipsisNeverDrawsHalfCharacter() {
        assertEquals("", ClusterSkinText.ellipsize("abcdef", 9.9f, FIXED_WIDTH));
        assertEquals(ClusterSkinText.ELLIPSIS, ClusterSkinText.ellipsize("abcdef", 10f, FIXED_WIDTH));
        assertEquals("…", ClusterSkinText.ellipsize("abcdef", 19f, FIXED_WIDTH));
        assertEquals("a…", ClusterSkinText.ellipsize("abcdef", 20f, FIXED_WIDTH));
    }
}
