package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>守的是绝对时间这件事</b>：{@code <a,b,0>} 里的 {@code a} 是
 * <b>相对本行起点</b>的偏移，而 {@link LyricWord#startMs} 的口径是绝对毫秒
 * （与 {@link LyricLine#timeMs} 同一时间轴）。
 * 换算漏了或换算错了，渲染侧就会拿「本行的偏移」去跟「整首歌的位置」比——
 * 唱到第二行时，第一行的字就会整片亮起来。
 *
 * <p>另外守一条：<b>一行多个时间标签时，每个标签配到的字级表都要按自己的起点换算</b>
 * ——同一份相对偏移配上不同起点，绝对值就不同。
 */
public class LrcWordTimeTest {

    /**
     * 一行两个时间标签 + 逐字时间戳：每行的字级表起点都要换算成绝对时间。
     *
     * <p>原文：{@code [00:10.00][00:20.00]<0,500,0>今<500,500,0>天}
     * <ul>
     *   <li>第一行起点 10000ms → 「今」在 10000ms、「天」在 10500ms；</li>
     *   <li>第二行起点 20000ms → 「今」在 20000ms、「天」在 20500ms。</li>
     * </ul>
     */
    @Test
    public void multipleTimeTagsGetTheirOwnAbsoluteWordTimes() {
        List<LyricLine> lines = Lrc.parse("[00:10.00][00:20.00]<0,500,0>今<500,500,0>天");
        assertEquals("两个时间标签 → 两行", 2, lines.size());

        LyricLine first = lines.get(0);
        assertEquals(10000L, first.timeMs);
        assertEquals("今天", first.text);
        assertNotNull("有逐字数据时字级表不能是 null", first.words);
        assertEquals(2, first.words.size());
        assertEquals("第一行的「今」在 10000ms", 10000L, first.words.get(0).startMs);
        assertEquals("第一行的「天」在 10500ms", 10500L, first.words.get(1).startMs);

        LyricLine second = lines.get(1);
        assertEquals(20000L, second.timeMs);
        assertNotNull(second.words);
        assertEquals("第二行的「今」在 20000ms（按它自己的起点换算）",
                20000L, second.words.get(0).startMs);
        assertEquals("第二行的「天」在 20500ms", 20500L, second.words.get(1).startMs);
    }

    /**
     * 单行逐字：字级表的绝对时间 = 行起点 + 相对偏移。
     */
    @Test
    public void singleLineWordTimesAreAbsolute() {
        List<LyricLine> lines = Lrc.parse("[00:12.34]<0,500,0>今<500,500,0>天<1000,500,0>我");
        assertEquals(1, lines.size());
        LyricLine line = lines.get(0);
        assertEquals(12340L, line.timeMs);
        assertNotNull(line.words);
        assertEquals(3, line.words.size());
        assertEquals(12340L, line.words.get(0).startMs);
        assertEquals(12840L, line.words.get(1).startMs);
        assertEquals(13340L, line.words.get(2).startMs);
        assertEquals("时长不变", 500L, line.words.get(2).durMs);
    }

    /**
     * 没有逐字数据：字级表是 null（渲染走整行擦除，与加逐字之前一致）。
     */
    @Test
    public void plainLineHasNoWords() {
        List<LyricLine> lines = Lrc.parse("[00:05.00]今天");
        assertEquals(1, lines.size());
        assertNull("没有逐字数据时字级表必须是 null", lines.get(0).words);
    }

    /**
     * 逐字数据盖不满整行：整份丢掉（退回整行擦除），但纯文本照旧。
     */
    @Test
    public void partialCoverageDropsWords() {
        List<LyricLine> lines = Lrc.parse("[00:05.00]<0,500,0><500,500,0>今天");
        assertEquals(1, lines.size());
        assertEquals("今天", lines.get(0).text);
        assertNull("盖不满整行时字级表必须是 null", lines.get(0).words);
    }

    /**
     * KRC：行格式 {@code [start,dur]<s,d,0>字…}，字级表同样是绝对时间。
     */
    @Test
    public void krcWordTimesAreAbsolute() {
        List<LyricLine> lines = Lrc.parseKrc("[10000,2000]<0,500,0>今<500,500,0>天");
        assertEquals(1, lines.size());
        LyricLine line = lines.get(0);
        assertEquals(10000L, line.timeMs);
        assertEquals("今天", line.text);
        assertNotNull(line.words);
        assertEquals(10000L, line.words.get(0).startMs);
        assertEquals(10500L, line.words.get(1).startMs);
    }

    /**
     * 旧构造保留：{@code LyricLine(long, String)} 仍然能用（既有调用点不改签名）。
     */
    @Test
    public void legacyConstructorStillWorks() {
        LyricLine line = new LyricLine(1234L, "一句");
        assertEquals(1234L, line.timeMs);
        assertEquals("一句", line.text);
        assertNull(line.words);
        assertTrue("没有字级表", !line.hasWords());
    }
}
