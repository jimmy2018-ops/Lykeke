package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A–Z 索引栏分组计算的单测（纯 JVM，零 Android 实例化）。
 *
 * <ul>
 *   <li><b>英文按首字母分桶</b>（大小写不敏感）；</li>
 *   <li><b>非 ASCII 一律归 {@code #}</b>（本轮简化口径，下一轮补拼音表）；</li>
 *   <li><b>桶按 A→Z→# 固定次序输出</b>，与名字在列表里的先后无关；</li>
 *   <li><b>同一个桶散在多处时取最小下标</b>（「跳到该字母的第一组」）；</li>
 *   <li><b>空输入返回空表</b>（界面据此把整条栏藏起来）。</li>
 * </ul>
 */
public class MusicAzIndexTest {

    /** 组名表 → 各桶的第一个下标，便于断言。 */
    private static int[] firstIndexes(List<MusicAzIndex.Section> sections) {
        int[] out = new int[MusicAzIndex.BUCKET_COUNT];
        for (int i = 0; i < out.length; i++) {
            out[i] = -1;
        }
        for (MusicAzIndex.Section section : sections) {
            out[section.bucket] = section.firstIndex;
        }
        return out;
    }

    /** 索引项的字（A / B / … / #）。 */
    private static String lettersOf(List<MusicAzIndex.Section> sections) {
        StringBuilder sb = new StringBuilder();
        for (MusicAzIndex.Section section : sections) {
            sb.append(section.letter());
        }
        return sb.toString();
    }

    // ---------------- 1~4：bucketOf 归桶 ----------------

    @Test
    public void englishNameGoesToItsFirstLetter() {
        assertEquals(0, MusicAzIndex.bucketOf("Adele"));
        assertEquals(0, MusicAzIndex.bucketOf("abba"));
        assertEquals(25, MusicAzIndex.bucketOf("Zed"));
    }

    @Test
    public void chineseNameGoesToOtherBucket() {
        // 本轮简化口径：非 ASCII 一律归 #（拼音表下一轮再补）
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf("周杰伦"));
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf("五月天"));
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf("①特别"));
    }

    @Test
    public void leadingWhitespaceIsSkipped() {
        // 名字前面有空格不算「首字」——扫出来的元数据常有尾随空格
        assertEquals(1, MusicAzIndex.bucketOf("  Beyond"));
        assertEquals(11, MusicAzIndex.bucketOf("\tLINKIN PARK"));
    }

    @Test
    public void blankOrNullNameGoesToOtherBucket() {
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf(null));
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf(""));
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf("   "));
    }

    // ---------------- 5~7：sections 分桶 ----------------

    @Test
    public void sectionsAreOrderedAlphabeticallyNotByInputOrder() {
        // 输入顺序是 Z → A → C，输出必须是 A → C → Z（栏的次序固定，用户才记得住）
        List<String> names = Arrays.asList("Zed", "Adele", "Cat");
        List<MusicAzIndex.Section> sections = MusicAzIndex.sections(names);
        assertEquals("ACZ", lettersOf(sections));
        assertEquals(1, sections.get(0).firstIndex);   // Adele 排第 2（下标 1）
        assertEquals(2, sections.get(1).firstIndex);   // Cat 排第 3（下标 2）
        assertEquals(0, sections.get(2).firstIndex);   // Zed 排第 1（下标 0）
    }

    @Test
    public void otherBucketIsAlwaysLast() {
        List<String> names = Arrays.asList("周杰伦", "Beyond", "五月天", "Adele");
        List<MusicAzIndex.Section> sections = MusicAzIndex.sections(names);
        assertEquals("AB#", lettersOf(sections));
        assertEquals(MusicAzIndex.BUCKET_OTHER, sections.get(sections.size() - 1).bucket);
    }

    @Test
    public void sameBucketAcrossScatteredRowsTakesSmallestIndex() {
        // 中英文混排时同一个桶可能不连续：B 出现两次，取前一次的下标
        List<String> names = Arrays.asList("Beyond", "周杰伦", "Bjork", "Adele");
        int[] first = firstIndexes(MusicAzIndex.sections(names));
        assertEquals(0, first[1]);                     // B 的第一组在第 0 行
        assertEquals(3, first[0]);                     // A 在第 3 行
        assertEquals(1, first[MusicAzIndex.BUCKET_OTHER]);
    }

    // ---------------- 8~10：sections 的计数与空表 ----------------

    @Test
    public void sectionCountsEveryGroupInTheBucket() {
        List<String> names = Arrays.asList("Beyond", "Bjork", "Blur", "Adele");
        List<MusicAzIndex.Section> sections = MusicAzIndex.sections(names);
        assertEquals(2, sections.size());
        // 按 A→Z 输出：第 0 项是 A，第 1 项是 B
        assertEquals(1, sections.get(0).count);        // A 下一组
        assertEquals(3, sections.get(1).count);        // B 下三组
    }

    @Test
    public void emptyInputHidesTheWholeRail() {
        assertTrue(MusicAzIndex.sections(null).isEmpty());
        assertTrue(MusicAzIndex.sections(Collections.<String>emptyList()).isEmpty());
    }

    @Test
    public void unknownBucketHasNoFirstIndex() {
        List<MusicAzIndex.Section> sections = MusicAzIndex.sections(
                Collections.singletonList("Adele"));
        assertEquals(-1, MusicAzIndex.firstIndexOf(sections, 25));      // 没有 Z
        assertEquals(0, MusicAzIndex.firstIndexOf(sections, 0));        // 有 A
        assertEquals(-1, MusicAzIndex.firstIndexOf(null, 0));
    }

    // ---------------- 11~13：namesOf / letterOf / 边界 ----------------

    @Test
    public void namesOfSkipsNullGroups() {
        List<LocalGrouping.Group> groups = new ArrayList<LocalGrouping.Group>();
        groups.add(null);
        List<String> names = MusicAzIndex.namesOf(groups);
        assertEquals(1, names.size());
        assertEquals(null, names.get(0));
        // 名字取不到时归 #，不抛
        assertEquals(MusicAzIndex.BUCKET_OTHER, MusicAzIndex.bucketOf(names.get(0)));
    }

    @Test
    public void namesOfNullGroupsIsEmpty() {
        assertNotNull(MusicAzIndex.namesOf(null));
        assertTrue(MusicAzIndex.namesOf(null).isEmpty());
    }

    @Test
    public void letterOfClampsOutOfRangeToHash() {
        assertEquals('A', MusicAzIndex.letterOf(0));
        assertEquals('Z', MusicAzIndex.letterOf(25));
        assertEquals(MusicAzIndex.OTHER_CHAR, MusicAzIndex.letterOf(26));
        assertEquals(MusicAzIndex.OTHER_CHAR, MusicAzIndex.letterOf(-1));
        assertEquals(MusicAzIndex.OTHER_CHAR, MusicAzIndex.letterOf(99));
    }

    @Test
    public void bucketCountsCoverTheWholeLatinAlphabetPlusOther() {
        assertEquals(26, MusicAzIndex.LETTERS.length());
        assertEquals(27, MusicAzIndex.BUCKET_COUNT);
        assertEquals(26, MusicAzIndex.BUCKET_OTHER);
        // 每个 ASCII 字母都能归到自己那一桶（A→0 … Z→25）
        for (int i = 0; i < 26; i++) {
            String name = String.valueOf(MusicAzIndex.LETTERS.charAt(i));
            assertEquals(i, MusicAzIndex.bucketOf(name));
        }
    }
}
