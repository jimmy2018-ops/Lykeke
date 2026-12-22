package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>守三件事</b>：
 * <ol>
 *   <li><b>没有逐字时间戳 → {@code words == null}</b>：
 *       渲染侧靠它判断走「按字擦除」还是「整行擦除」。
 *       判据错了就会出现「没有逐字数据却按字擦除」——那种歌词一个字都不会亮。</li>
 *   <li><b>完整逐字 → 字数与字符下标对</b>：
 *       {@code charStart} 是「纯文本里的下标」，
 *       错了就会把亮色盖到错的字上（一个字亮、另一个字不亮）。</li>
 *   <li><b>盖不满整行 → {@code words == null}</b>：
 *       字级表盖不满时「哪些字该亮」就有洞（洞里的字永远不亮）。
 *       宁可粗一点也不能缺一块，所以整份丢掉、退回整行擦除。</li>
 * </ol>
 */
public class LyricWordParserTest {

    /**
     * 没有逐字时间戳：字级表必须是 null（渲染退回整行擦除）。
     */
    @Test
    public void plainLineHasNoWords() {
        LyricWordParser.Body body = LyricWordParser.parse("今天我寒夜里看雪飘过");
        assertEquals("今天我寒夜里看雪飘过", body.text);
        assertNull("没有逐字时间戳时字级表必须是 null", body.words);
    }

    /**
     * 空行与 null：都是空文本 + 无字级表，不许抛异常。
     */
    @Test
    public void emptyInputIsSafe() {
        assertEquals("", LyricWordParser.parse(null).text);
        assertNull(LyricWordParser.parse(null).words);
        assertEquals("", LyricWordParser.parse("").text);
        assertNull(LyricWordParser.parse("").words);
    }

    /**
     * 完整逐字：字数、字符下标、相对时间都要对。
     *
     * <p>这一行是 {@code <0,500,0>今<500,500,0>天<1000,500,0>我}——
     * 三个字、三个时间戳，起点分别是 0 / 500 / 1000 毫秒（相对本行起点）。
     */
    @Test
    public void fullWordLineKeepsCountAndCharOffsets() {
        LyricWordParser.Body body =
                LyricWordParser.parse("<0,500,0>今<500,500,0>天<1000,500,0>我");
        assertEquals("今天我", body.text);
        List<LyricWord> words = body.words;
        assertNotNull("完整逐字必须有字级表", words);
        assertEquals("三个字", 3, words.size());
        assertEquals(0, words.get(0).charStart);
        assertEquals(1, words.get(0).charCount);
        assertEquals(1, words.get(1).charStart);
        assertEquals(1, words.get(1).charCount);
        assertEquals(2, words.get(2).charStart);
        assertEquals(1, words.get(2).charCount);
        // 时间是相对本行起点的偏移
        assertEquals(0L, words.get(0).startMs);
        assertEquals(500L, words.get(1).startMs);
        assertEquals(1000L, words.get(2).startMs);
        assertEquals(500L, words.get(0).durMs);
        assertEquals("第二个字唱完的时刻 = 起点 + 时长", 1000L, words.get(1).endMs());
    }

    /**
     * 盖不满整行：字级表整份丢掉（退回整行擦除），不许给一份有洞的表。
     *
     * <p><b>什么算「盖不满」</b>：有一个时间戳<b>一个字都不对应</b>
     * （{@code <0,500,0><500,500,0>今天}）——那条时间戳对应的词不知去向，
     * 后面那段时间轴会整体错位（「今天」被算到 500ms 才开始，而真实是 0ms）。
     * 这种表不可信，整份丢掉。宁可粗一点也不能缺一块。
     */
    @Test
    public void partialCoverageFallsBackToNull() {
        LyricWordParser.Body body = LyricWordParser.parse("<0,500,0><500,500,0>今天");
        assertEquals("纯文本照旧（标记字符已剥掉）", "今天", body.text);
        assertNull("盖不满整行时字级表必须是 null（退回整行擦除）", body.words);
    }

    /**
     * 残缺的标记（{@code <1000>}，少一段）不是歌词：
     * 纯文本里不许留着它，但它也不是完整时间戳——它只是行尾的一条多余标记，
     * 不影响前面那些字的时刻，字级表照旧可信。
     */
    @Test
    public void residualMarkerIsStrippedFromText() {
        LyricWordParser.Body body = LyricWordParser.parse("<0,500,0>今<500,500,0>天<1000>");
        assertEquals("残缺标记不是歌词，不许出现在屏上", "今天", body.text);
        assertNotNull("行尾多一条残缺标记不影响前面那些字的时刻", body.words);
        assertEquals(2, body.words.size());
        assertEquals(0L, body.words.get(0).startMs);
        assertEquals(500L, body.words.get(1).startMs);
    }

    /**
     * 行尾多挂一个时间戳（{@code <0,500,0>今天<1000,500,0>}）：
     * 那是「这一行唱到这儿就完了」，<b>不算洞</b>——前面的字时刻照旧可信。
     */
    @Test
    public void trailingTimestampIsNotAHole() {
        LyricWordParser.Body body = LyricWordParser.parse("<0,500,0>今天<1000,500,0>");
        assertEquals("今天", body.text);
        assertNotNull("行尾多一个时间戳不影响前面那些字", body.words);
        assertEquals(1, body.words.size());
        assertEquals(0L, body.words.get(0).startMs);
    }

    /**
     * 第一个时间戳之前有实打实的文字：那段没有时间，给不了字级表。
     *
     * <p>而且<b>标记字符不许漏到屏上</b>——那是原文的内部结构，不是歌词。
     */
    @Test
    public void leadingTextBeforeFirstStampDropsWordsAndStripsMarks() {
        LyricWordParser.Body body = LyricWordParser.parse("前奏<0,500,0>今");
        assertEquals("前奏今", body.text);
        assertNull("第一个时间戳之前有文字时给不了字级表", body.words);
    }

    /**
     * 两端空白：纯文本去空白，字级表的下标跟着去空白后的文本算。
     */
    @Test
    public void trimsSurroundingWhitespace() {
        LyricWordParser.Body body = LyricWordParser.parse("  <0,500,0>今<500,500,0>天  ");
        assertEquals("今天", body.text);
        assertNotNull(body.words);
        assertEquals(0, body.words.get(0).charStart);
        assertEquals(1, body.words.get(1).charStart);
    }

    /**
     * 换算成绝对时间：字级表加上本行起点。
     */
    @Test
    public void toAbsoluteAddsLineStart() {
        LyricWordParser.Body body =
                LyricWordParser.parse("<0,500,0>今<500,500,0>天");
        List<LyricWord> absolute = LyricWordParser.toAbsolute(body.words, 12340L);
        assertNotNull(absolute);
        assertEquals(12340L, absolute.get(0).startMs);
        assertEquals(12840L, absolute.get(1).startMs);
        assertEquals("字符下标不变", 1, absolute.get(1).charStart);
    }

    /**
     * 没有字级表时换算结果是 null（不是空表）。
     */
    @Test
    public void toAbsoluteOfNullStaysNull() {
        assertNull(LyricWordParser.toAbsolute(null, 1000L));
    }

    /**
     * 一个字占多个字符（有些 KRC 把一整段词当一个字）：字符下标要连着跳。
     */
    @Test
    public void multiCharWordKeepsSpan() {
        LyricWordParser.Body body = LyricWordParser.parse("<0,800,0>今天<800,500,0>我");
        assertEquals("今天我", body.text);
        assertNotNull(body.words);
        assertEquals(2, body.words.size());
        assertEquals(0, body.words.get(0).charStart);
        assertEquals("「今天」占两个字符", 2, body.words.get(0).charCount);
        assertEquals(2, body.words.get(1).charStart);
        assertTrue("字级表盖满整行", body.words.get(1).charEnd() == 3);
    }
}
