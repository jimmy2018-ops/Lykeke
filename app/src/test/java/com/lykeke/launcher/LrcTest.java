package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.Lrc;
import com.lykeke.launcher.music.LyricLine;

import org.junit.Test;

import java.util.List;

/** 歌词解析测试。 */
public class LrcTest {

    @Test
    public void parsesBasicLines() {
        List<LyricLine> lines = Lrc.parse("[00:12.34]第一句\n[00:15.00]第二句");
        assertEquals(2, lines.size());
        assertEquals(12340, lines.get(0).timeMs);
        assertEquals("第一句", lines.get(0).text);
        assertEquals(15000, lines.get(1).timeMs);
    }

    @Test
    public void parsesThreeDigitFraction() {
        List<LyricLine> lines = Lrc.parse("[00:19.256]今天我寒夜里看雪飘过");
        assertEquals(1, lines.size());
        assertEquals(19256, lines.get(0).timeMs);
    }

    @Test
    public void expandsMultipleTimestampsOnOneLine() {
        List<LyricLine> lines = Lrc.parse("[00:10.00][01:10.00]副歌");
        assertEquals(2, lines.size());
        assertEquals(10000, lines.get(0).timeMs);
        assertEquals(70000, lines.get(1).timeMs);
        assertEquals("副歌", lines.get(0).text);
    }

    @Test
    public void stripsMetaTags() {
        List<LyricLine> lines = Lrc.parse("[ti:海阔天空]\n[ar:BEYOND]\n[00:01.00]正文");
        assertEquals(1, lines.size());
        assertEquals("正文", lines.get(0).text);
    }

    @Test
    public void stripsWordSpans() {
        List<LyricLine> lines = Lrc.parse("[00:05.00]<0,500,0>今<500,500,0>天");
        assertEquals(1, lines.size());
        assertEquals("今天", lines.get(0).text);
    }

    @Test
    public void sortsByTime() {
        List<LyricLine> lines = Lrc.parse("[00:30.00]后\n[00:10.00]前");
        assertEquals(10000, lines.get(0).timeMs);
        assertEquals(30000, lines.get(1).timeMs);
    }

    @Test
    public void rejectsPlaceholderLyrics() {
        assertFalse(Lrc.isUsable(Lrc.parse("[00:01.00]纯音乐，请欣赏")));
        assertTrue(Lrc.isUsable(Lrc.parse("[00:01.00]第一句\n[00:05.00]第二句")));
    }

    @Test
    public void handlesEmptyInput() {
        assertEquals(0, Lrc.parse(null).size());
        assertEquals(0, Lrc.parse("").size());
        assertEquals(0, Lrc.parse("没有时间标签的文本").size());
    }

    @Test
    public void roundTripsToLrc() {
        List<LyricLine> lines = Lrc.parse("[00:12.34]测试");
        String lrc = Lrc.toLrc(lines);
        assertTrue(lrc.contains("[00:12.340]"));
        assertTrue(lrc.contains("测试"));
    }


    /**
     * 真实歌词缓存里开头那十来行是制作人员（{@code [00:02.250]词：周杰伦} 这种），
     * 它们格式合法、带时间标签，旧版会把它们当歌词播到屏上。
     */
    @Test
    public void dropsCreditLines() {
        String raw = "[00:00.000]晴天 - 周杰伦 (Jay Chou)\n"
                + "[00:02.250]词：周杰伦\n"
                + "[00:04.500]曲：周杰伦\n"
                + "[00:06.750]编曲：周杰伦\n"
                + "[00:09.000]制作人：周杰伦\n"
                + "[00:11.250]合声：周杰伦\n"
                + "[00:13.500]合声编写：周杰伦\n"
                + "[00:15.750]吉他：蔡科俊Again\n"
                + "[00:18.000]贝斯：陈任佑\n"
                + "[00:20.250]鼓：陈柏州\n"
                + "[00:22.510]录音助理：刘勇志\n"
                + "[00:24.760]录音工程：杨瑞代（Alfa Studio）\n"
                + "[00:27.010]混音工程：杨大纬（杨大纬录音工作室）\n"
                + "[00:29.260]故事的小黄花\n"
                + "[00:32.710]从出生那年就飘着";
        List<LyricLine> lines = Lrc.parse(raw, "晴天");
        assertEquals(2, lines.size());
        assertEquals("故事的小黄花", lines.get(0).text);
        assertEquals("从出生那年就飘着", lines.get(1).text);
    }

    /** 真歌词里出现「词：」以外的冒号不该被误杀。 */
    @Test
    public void keepsRealLyricWithColon() {
        List<LyricLine> lines = Lrc.parse("[00:01.00]我对你说：再见");
        assertEquals(1, lines.size());
        assertEquals("我对你说：再见", lines.get(0).text);
    }

    /** 行首是标签但整行不是「标签：内容」结构时不算制作人员行。 */
    @Test
    public void keepsLyricStartingWithLabelWord() {
        List<LyricLine> lines = Lrc.parse("[00:01.00]词不达意的一句话");
        assertEquals(1, lines.size());
    }

    /** 没有歌名可传时，标题行规则整条不生效（行为与单参 parse 一致）。 */
    @Test
    public void headerRuleNeedsTitle() {
        String raw = "[00:00.000]晴天 - 周杰伦 (Jay Chou)\n[00:10.000]正文";
        assertEquals(2, Lrc.parse(raw).size());
        assertEquals(1, Lrc.parse(raw, "晴天").size());
        assertEquals(2, Lrc.parse(raw, null).size());
    }

    /** 真歌词里出现歌名但前面没有「 - 」时不丢。 */
    @Test
    public void keepsSongNameInsideRealLyric() {
        List<LyricLine> lines = Lrc.parse("[00:10.00]晴天\n[00:20.00]故事的小黄花", "晴天");
        assertEquals(2, lines.size());
    }
}
