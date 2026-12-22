package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么这一组必须存在</b>：队列页现在按组画组头。组画错的后果不是「有点丑」，
 * 而是<b>界面在说假话</b>——组头写着「叶惠美 · 3 首」，下面却摆着 2 首别的批的歌。
 * 而分组规则（「连续的同批才算一组」「同批不相邻不合并」「认不出的归未分组」）
 * 全是纯算术，能在 JVM 里一条条钉死，没有理由留到真机上去点。
 *
 * <p>钉住的六条：
 * <ol>
 *   <li>同一批连续 → 一个组；</li>
 *   <li>两批交错入队 → <b>按入队顺序切段</b>（同一批不合并成一段）；</li>
 *   <li>空队列 → 空分组，不抛；</li>
 *   <li>组名认不出 / 表比曲目短 / 空项 → 归「未分组」，不崩；</li>
 *   <li>段里的下标算得对（start / count / end 与实际行一一对上）；</li>
 *   <li>跨段判定（拖动排序的唯一判据）只在同一段内放行。</li>
 * </ol>
 */
public class QueueGroupingTest {

    // ---------------- 1. 同一批连续 → 一个组 ----------------

    /** 整条队列都是同一批：只有一个段，段头是它，长度是全部。 */
    @Test
    public void oneContinuousBatchMakesASingleSection() {
        List<QueueGroup> groups = Arrays.asList(
                QueueGroup.library(), QueueGroup.library(), QueueGroup.library());
        List<QueueGrouping.Section> sections = QueueGrouping.sections(groups);

        assertEquals(1, sections.size());
        assertEquals(QueueGroup.library(), sections.get(0).group);
        assertEquals(0, sections.get(0).start);
        assertEquals(3, sections.get(0).count);
        assertEquals(3, sections.get(0).end());
        assertEquals(3, QueueGrouping.trackCount(sections));
    }

    /** 两批各自连续：切成两段，按入队顺序排（前面的在前）。 */
    @Test
    public void twoAdjacentBatchesMakeTwoSections() {
        QueueGroup album = QueueGroup.album("叶惠美");
        List<QueueGroup> groups = Arrays.asList(
                QueueGroup.library(), QueueGroup.library(), album, album);
        List<QueueGrouping.Section> sections = QueueGrouping.sections(groups);

        assertEquals(2, sections.size());
        assertEquals(QueueGroup.library(), sections.get(0).group);
        assertEquals(0, sections.get(0).start);
        assertEquals(2, sections.get(0).count);
        assertEquals(album, sections.get(1).group);
        assertEquals(2, sections.get(1).start);
        assertEquals(2, sections.get(1).count);
        assertEquals(4, QueueGrouping.trackCount(sections));
    }

    // ---------------- 2. 交错入队 → 按入队顺序切段（不合并） ----------------

    /**
     * 两批交错：A B A B —— 必须切成 <b>四段</b>，而不是「A 一段、B 一段」。
     *
     * <p>把两段 A 合并成一段，组内就不再连续（语义坏了）；而且合并之后
     * 队列页会把同一个组头画两次或把中间的 B 藏起来，两种都是假画面。
     */
    @Test
    public void interleavedBatchesSplitInArrivalOrder() {
        QueueGroup a = QueueGroup.library();
        QueueGroup b = QueueGroup.album("海");
        List<QueueGroup> groups = Arrays.asList(a, b, a, b);
        List<QueueGrouping.Section> sections = QueueGrouping.sections(groups);

        assertEquals("同批不相邻就是不同的段", 4, sections.size());
        assertSame(a, sections.get(0).group);
        assertSame(b, sections.get(1).group);
        assertSame(a, sections.get(2).group);
        assertSame(b, sections.get(3).group);
        for (int i = 0; i < 4; i++) {
            assertEquals("每段各一首", 1, sections.get(i).count);
            assertEquals(i, sections.get(i).start);
        }
    }

    /** 第三种批夹在中间：A A B B B A —— 三段，第三段又从 A 开始（是新的段）。 */
    @Test
    public void aThirdBatchInTheMiddleMakesThreeSections() {
        QueueGroup library = QueueGroup.library();
        QueueGroup artist = QueueGroup.artist("周杰伦");
        List<QueueGroup> groups = Arrays.asList(
                library, library, artist, artist, artist, library);
        List<QueueGrouping.Section> sections = QueueGrouping.sections(groups);

        assertEquals(3, sections.size());
        assertEquals(2, sections.get(0).count);
        assertEquals(3, sections.get(1).count);
        assertEquals(1, sections.get(2).count);
        assertEquals(5, sections.get(2).start);
        assertSame(library, sections.get(2).group);
    }

    // ---------------- 3. 空队列 → 空分组，不抛 ----------------

    /** 空队列：空表 / null / 保留空列表 —— 一律空分组，一个异常都不许抛。 */
    @Test
    public void emptyQueueGivesEmptySections() {
        assertTrue(QueueGrouping.sections(null).isEmpty());
        assertTrue(QueueGrouping.sections(Collections.<QueueGroup>emptyList()).isEmpty());
        assertTrue(QueueGrouping.sectionsOfKeys(null).isEmpty());
        assertTrue(QueueGrouping.sectionsOfKeys(Collections.<String>emptyList()).isEmpty());
        assertEquals(0, QueueGrouping.trackCount(null));
        assertEquals(0, QueueGrouping.trackCount(Collections.<QueueGrouping.Section>emptyList()));
        assertNull(QueueGrouping.sectionOf(null, 0));
        assertFalse(QueueGrouping.sameSection(null, 0, 1));
    }

    // ---------------- 4. 组名认不出 / 缺项 → 未分组，不崩 ----------------

    /**
     * 落盘键认不出 / 空项 / 表比曲目短：归「未分组」，不抛。
     *
     * <p>这三种都是<b>真实会遇到</b>的：断电写了半截（表短）、老版本读了新版本的键（认不出）、
     * 某一行写坏成 {@code null}。任何一种都不该让队列页打不开。
     */
    @Test
    public void unknownGroupFallsBackToUngrouped() {
        List<QueueGroup> groups = new ArrayList<QueueGroup>();
        groups.add(QueueGroup.library());
        groups.add(null);                                  // 空项
        List<QueueGrouping.Section> sections = QueueGrouping.sections(groups);

        assertEquals(2, sections.size());
        assertSame(QueueGroup.ungrouped(), sections.get(1).group);

        // 键认不出：归未分组
        assertSame(QueueGroup.ungrouped(), QueueGroup.parse("future-kind:客厅"));
        assertSame(QueueGroup.ungrouped(), QueueGroup.parse(""));
        assertSame(QueueGroup.ungrouped(), QueueGroup.parse("   "));
        assertSame(QueueGroup.ungrouped(), QueueGroup.parse(null));
        assertSame(QueueGroup.ungrouped(), QueueGroup.parse("album:"));   // 有前缀没名字

        // 下标越界取组：未分组，不抛
        assertSame(QueueGroup.ungrouped(), QueueGrouping.groupAt(groups, -1));
        assertSame(QueueGroup.ungrouped(), QueueGrouping.groupAt(groups, 9));
        assertSame(QueueGroup.ungrouped(), QueueGrouping.groupAt(null, 0));
    }

    /** 落盘键往返：四种批写出去再读回来是同一个组（名字里的冒号也不搅局）。 */
    @Test
    public void groupKeysRoundTrip() {
        QueueGroup[] samples = {
                QueueGroup.library(),
                QueueGroup.ungrouped(),
                QueueGroup.album("叶惠美"),
                QueueGroup.artist("周杰伦"),
                QueueGroup.folder("Music"),
                QueueGroup.album("Live: 2004"),
        };
        for (QueueGroup group : samples) {
            QueueGroup restored = QueueGroup.parse(group.key());
            assertEquals("键往返要同组：" + group.key(), group, restored);
            assertEquals(group.kind(), restored.kind());
            assertEquals(group.name(), restored.name());
        }
    }

    /** 空名换成占位名：组头不能空着（空标题让用户不知道这一批是什么）。 */
    @Test
    public void emptyNamesBecomePlaceholders() {
        assertEquals(LocalGrouping.UNKNOWN_ALBUM, QueueGroup.album(" ").name());
        assertEquals(LocalGrouping.UNKNOWN_ARTIST, QueueGroup.artist(null).name());
        assertEquals(LocalGrouping.UNKNOWN_FOLDER, QueueGroup.folder("").name());
        assertTrue(QueueGroup.library().isFallback());
        assertTrue(QueueGroup.ungrouped().isFallback());
        assertFalse(QueueGroup.album("海").isFallback());
    }

    // ---------------- 5. 段下标算得对 ----------------

    /** 从组键切段：段的下标要与「第几首」一一对上（界面按它取 paths[i]）。 */
    @Test
    public void keySectionsMatchTrackPositions() {
        List<QueueGrouping.Section> sections = QueueGrouping.sectionsOfKeys(Arrays.asList(
                "library", "library", "album:海", "folder:Music", "folder:Music"));
        assertEquals(3, sections.size());
        assertEquals(0, sections.get(0).start);
        assertEquals(2, sections.get(1).start);
        assertEquals(3, sections.get(2).start);
        assertEquals(5, sections.get(2).end());
        assertEquals(5, QueueGrouping.trackCount(sections));
        for (int i = 0; i < 5; i++) {
            assertNotNull("第 " + i + " 首要落在某一段里", QueueGrouping.sectionOf(sections, i));
        }
    }

    // ---------------- 6. 跨段判定（拖动排序的唯一判据） ----------------

    /**
     * 同段放行、跨段拒绝。
     *
     * <p>{@code sameSection} 是「这一行能不能挪到那里」的唯一判据：界面与
     * {@link PlayQueue#move} 都问它（数据层那次是最后一道闸）。
     */
    @Test
    public void moveIsAllowedOnlyInsideOneSection() {
        List<QueueGrouping.Section> sections = QueueGrouping.sectionsOfKeys(Arrays.asList(
                "library", "library", "album:海"));
        assertTrue("同一段内可以挪", QueueGrouping.sameSection(sections, 0, 1));
        assertTrue("自己挪自己也算同段", QueueGrouping.sameSection(sections, 2, 2));
        assertFalse("跨段不许挪", QueueGrouping.sameSection(sections, 1, 2));
        assertFalse("跨段不许挪（反向）", QueueGrouping.sameSection(sections, 2, 1));
        assertFalse("越界不许挪", QueueGrouping.sameSection(sections, 0, 5));
        assertFalse("负下标不许挪", QueueGrouping.sameSection(sections, -1, 0));
    }
}
