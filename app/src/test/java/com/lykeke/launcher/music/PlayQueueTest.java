package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 可编辑队列单测（纯 JVM，零 Android 实例化）。
 *
 * <p>重点钉死两类最容易错的地方：<b>移除当前曲之后下标指哪儿</b>，
 * 以及<b>上移下移时当前曲的身份不能漂</b>（挪完 {@link PlayQueue#current()} 还是同一首歌）。
 * 环形步进直接复用 {@link SongIndex#wrap} 的口径，这里再按队列语义验一遍。
 */
public class PlayQueueTest {

    private static final String A = "/storage/emulated/0/Music/a.mp3";
    private static final String B = "/storage/emulated/0/Music/b.mp3";
    private static final String C = "/storage/emulated/0/Music/c.mp3";
    private static final String D = "/storage/emulated/0/Music/d.mp3";

    private PlayQueue queue;

    @Before
    public void setUp() {
        queue = new PlayQueue();
    }

    /** 装四条曲目，当前指向第 {@code index} 条。 */
    private void loadFour(int index) {
        queue.setTracks(Arrays.asList(A, B, C, D), index);
    }

    // ---------------- 空数据 ----------------

    /** 空队列：没有当前曲、下标 -1、步进返回 -1，全部操作都不抛。 */
    @Test
    public void emptyQueueIsInert() {
        assertTrue(queue.tracks().isEmpty());
        assertEquals(-1, queue.index());
        assertNull(queue.current());
        assertEquals(-1, queue.next(1));
        assertEquals(-1, queue.next(-1));
        assertFalse(queue.move(0, 1));
        assertFalse(queue.remove(0));

        queue.setTracks(null, 3);
        assertTrue(queue.tracks().isEmpty());
        assertEquals(-1, queue.index());

        queue.setTracks(new ArrayList<String>(), 0);
        assertTrue(queue.tracks().isEmpty());
        assertEquals(-1, queue.index());
    }

    /** 入参里的 null / 空白项跳过；起播下标越界时钳到端点。 */
    @Test
    public void setTracksSanitizesInputAndClampsStartIndex() {
        queue.setTracks(Arrays.asList(A, null, "   ", B), 99);
        assertEquals(Arrays.asList(A, B), queue.tracks());
        assertEquals("越界应钳到最后一首", 1, queue.index());
        assertEquals(B, queue.current());

        queue.setTracks(Arrays.asList(A, B), -5);
        assertEquals("负数钳到第一首", 0, queue.index());
        assertEquals(A, queue.current());
    }

    /** tracks() 是副本：界面改它不动队列。 */
    @Test
    public void tracksReturnsACopy() {
        loadFour(0);
        List<String> copy = queue.tracks();
        copy.clear();
        assertEquals(4, queue.tracks().size());
        assertEquals(0, queue.index());
    }

    // ---------------- 移除当前曲：下标修正 ----------------

    /** 移除当前曲（中间）：下标不动，于是指向原来的下一首。 */
    @Test
    public void removingCurrentPointsAtTheNextTrack() {
        loadFour(1);                       // 当前 = B
        assertTrue(queue.remove(1));
        assertEquals(Arrays.asList(A, C, D), queue.tracks());
        assertEquals("下标不动就自动指到下一首", 1, queue.index());
        assertEquals(C, queue.current());
    }

    /** 移除最后一首（当前也是它）：下标回退到新的最后一首。 */
    @Test
    public void removingCurrentAtTheTailFallsBackOne() {
        loadFour(3);                       // 当前 = D，最后一首
        assertTrue(queue.remove(3));
        assertEquals(Arrays.asList(A, B, C), queue.tracks());
        assertEquals(2, queue.index());
        assertEquals(C, queue.current());
    }

    /** 移除当前曲<b>之前</b>的曲：下标 -1 修正，当前曲不变。 */
    @Test
    public void removingAnEarlierTrackKeepsTheCurrentOne() {
        loadFour(2);                       // 当前 = C
        assertTrue(queue.remove(0));
        assertEquals(Arrays.asList(B, C, D), queue.tracks());
        assertEquals(1, queue.index());
        assertEquals(C, queue.current());
    }

    /** 移除当前曲<b>之后</b>的曲：下标不变，当前曲不变。 */
    @Test
    public void removingALaterTrackKeepsTheCurrentOne() {
        loadFour(1);                       // 当前 = B
        assertTrue(queue.remove(2));
        assertEquals(Arrays.asList(A, B, D), queue.tracks());
        assertEquals(1, queue.index());
        assertEquals(B, queue.current());
    }

    /** 移除唯一一首：队列空，下标回 -1。 */
    @Test
    public void removingTheOnlyTrackEmptiesTheQueue() {
        queue.setTracks(Arrays.asList(A), 0);
        assertTrue(queue.remove(0));
        assertTrue(queue.tracks().isEmpty());
        assertEquals(-1, queue.index());
        assertNull(queue.current());
    }

    /** 越界移除返回 false，队列一个字都不动。 */
    @Test
    public void removeOutOfRangeIsANoOp() {
        loadFour(1);
        assertFalse(queue.remove(-1));
        assertFalse(queue.remove(4));
        assertEquals(4, queue.tracks().size());
        assertEquals(1, queue.index());
    }

    // ---------------- 移动：当前曲跟着走 ----------------

    /** 上移当前曲：下标跟着它走，current 仍是同一首。 */
    @Test
    public void movingCurrentUpKeepsItCurrent() {
        loadFour(2);                       // 当前 = C
        assertTrue(queue.move(2, 1));
        assertEquals(Arrays.asList(A, C, B, D), queue.tracks());
        assertEquals(1, queue.index());
        assertEquals(C, queue.current());

        assertTrue(queue.move(1, 0));
        assertEquals(Arrays.asList(C, A, B, D), queue.tracks());
        assertEquals(0, queue.index());
        assertEquals(C, queue.current());
    }

    /** 下移当前曲：同理。 */
    @Test
    public void movingCurrentDownKeepsItCurrent() {
        loadFour(1);                       // 当前 = B
        assertTrue(queue.move(1, 2));
        assertEquals(Arrays.asList(A, C, B, D), queue.tracks());
        assertEquals(2, queue.index());
        assertEquals(B, queue.current());
    }

    /** 移动<b>别的</b>曲目跨过当前曲：下标 ±1 修正，current 不变。 */
    @Test
    public void movingAnotherTrackAcrossTheCurrentShiftsTheIndex() {
        loadFour(1);                       // 当前 = B，在 1
        // 把 0 号往后挪到 2 号位：当前曲被挤到 0
        assertTrue(queue.move(0, 2));
        assertEquals(Arrays.asList(B, C, A, D), queue.tracks());
        assertEquals(0, queue.index());
        assertEquals(B, queue.current());

        // 把 3 号往前挪到 0 号位：当前曲被挤到 1
        assertTrue(queue.move(3, 0));
        assertEquals(Arrays.asList(D, B, C, A), queue.tracks());
        assertEquals(1, queue.index());
        assertEquals(B, queue.current());
    }

    /** from == to / 越界：返回 false，队列不变。 */
    @Test
    public void invalidMoveIsANoOp() {
        loadFour(1);
        assertFalse(queue.move(1, 1));
        assertFalse(queue.move(-1, 0));
        assertFalse(queue.move(0, 4));
        assertEquals(Arrays.asList(A, B, C, D), queue.tracks());
        assertEquals(1, queue.index());
    }

    // ---------------- 环形步进 ----------------

    /** 下一首到尾部回第一首；上一首到头部回最后一首（与 SongIndex.wrap 同口径）。 */
    @Test
    public void nextWrapsInBothDirections() {
        loadFour(3);                       // 最后一首
        assertEquals(0, queue.next(1));
        assertEquals(A, queue.current());

        loadFour(0);                       // 第一首
        assertEquals(3, queue.next(-1));
        assertEquals(D, queue.current());
    }

    /** 步进是连续的：连点五次 +1 绕完一圈半，下标始终在 [0, size)。 */
    @Test
    public void nextKeepsSteppingAroundTheRing() {
        loadFour(2);
        int[] expected = {3, 0, 1, 2, 3};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], queue.next(1));
        }
        assertEquals(3, queue.index());
        assertEquals(D, queue.current());
    }

    /** 大步长也环形折算（一次跳三首），负步长往回退一格。 */
    @Test
    public void nextWithLargerStepStillWraps() {
        loadFour(0);
        assertEquals(3, queue.next(3));           // 0 + 3 → 最后一首
        assertEquals(2, queue.next(-1));          // 3 - 1 → 2
        assertEquals(C, queue.current());
    }

    // ---------------- 清空 / 幂等 ----------------

    /** clear 之后状态与全新队列一致；重复调用结果一样。 */
    @Test
    public void clearResetsEverything() {
        loadFour(2);
        queue.clear();
        queue.clear();
        assertTrue(queue.tracks().isEmpty());
        assertEquals(-1, queue.index());
        assertNull(queue.current());
    }

    /** 同一组操作执行两次结果一致（幂等）：上移到底后继续上移不再变化。 */
    @Test
    public void repeatedMovesConvergeAtTheEnds() {
        loadFour(1);
        assertTrue(queue.move(1, 0));
        assertFalse("已经在头部，再上移无效", queue.move(0, -1));
        assertFalse(queue.move(0, 0));
        assertEquals(Arrays.asList(B, A, C, D), queue.tracks());
        assertEquals(0, queue.index());
        assertEquals(B, queue.current());
    }


    /**
     * 组与曲目<b>恒等长、同序</b>：挪一首、移一首之后，第 i 行的组仍然是第 i 首的组。
     *
     * <p>两条表分开存时最容易出的错就是「只删了一边」——之后整条队列的组头全部错位一格，
     * 而界面上看着只是「组头好像不对」，很难查到根上。
     */
    @Test
    public void groupsStayAlignedWithPathsAfterMoveAndRemove() {
        QueueGroup library = QueueGroup.library();
        QueueGroup album = QueueGroup.album("海");
        queue.setTracks(Arrays.asList(A, B, C, D),
                Arrays.asList(library, library, album, album), 0);
        assertEquals(4, queue.groups().size());
        assertEquals(library, queue.groupOf(0));
        assertEquals(album, queue.groupOf(2));

        // 组内挪：组跟着那一首走
        assertTrue(queue.move(0, 1));
        assertEquals(Arrays.asList(B, A, C, D), queue.tracks());
        assertEquals("A 的组跟着 A 走", library, queue.groupOf(1));
        assertEquals("B 的组跟着 B 走", library, queue.groupOf(0));
        assertEquals(album, queue.groupOf(2));

        // 移除：两条表一起少一项
        assertTrue(queue.remove(0));
        assertEquals(3, queue.groups().size());
        assertEquals(3, queue.tracks().size());
        assertEquals(album, queue.groupOf(1));
        assertEquals(album, queue.groupOf(2));
    }

    /**
     * <b>跨组不许挪</b>（返回 false，队列与组一个字都不动）。
     *
     * <p>允许跨组挪一首，那一组的组头（「海 · 2 首」）当场就是假的——
     * 组内连续是分组语义的前提，不是排版偏好。
     */
    @Test
    public void movingAcrossGroupsIsRefused() {
        QueueGroup library = QueueGroup.library();
        QueueGroup album = QueueGroup.album("海");
        queue.setTracks(Arrays.asList(A, B, C, D),
                Arrays.asList(library, library, album, album), 1);

        assertFalse("从整库挪到专辑组：拒绝", queue.move(1, 2));
        assertFalse("从专辑组挪到整库：拒绝", queue.move(2, 1));
        assertEquals("队列一个字都不动", Arrays.asList(A, B, C, D), queue.tracks());
        assertEquals("下标也不动", 1, queue.index());
        assertEquals(library, queue.groupOf(0));
        assertEquals(album, queue.groupOf(2));
    }

    /** 没有组信息的入参：全部归「本地曲库」（老口径），组表长度仍与曲目恒等。 */
    @Test
    public void missingGroupsDefaultToLibrary() {
        queue.setTracks(Arrays.asList(A, B), 0);
        assertEquals(2, queue.groups().size());
        assertEquals(QueueGroup.library(), queue.groupOf(0));
        assertEquals(QueueGroup.library(), queue.groupOf(1));

        // 组表比曲目短 / 有空项：缺的那几行补整库，不抛
        queue.setTracks(Arrays.asList(A, B, C),
                Arrays.asList(QueueGroup.album("海"), null), 0);
        assertEquals(QueueGroup.album("海"), queue.groupOf(0));
        assertEquals("空项补整库", QueueGroup.library(), queue.groupOf(1));
        assertEquals("短表补整库", QueueGroup.library(), queue.groupOf(2));
        assertEquals(3, queue.groups().size());
    }

    /** 空格路径被跳过时，组表<b>同步</b>跳过同一行（否则此后全部错位一格）。 */
    @Test
    public void blankPathsAndTheirGroupsAreSkippedTogether() {
        queue.setTracks(Arrays.asList(A, "  ", B),
                Arrays.asList(QueueGroup.album("海"), QueueGroup.folder("X"),
                        QueueGroup.artist("周杰伦")), 0);
        assertEquals(Arrays.asList(A, B), queue.tracks());
        assertEquals(2, queue.groups().size());
        assertEquals("跳过空路径时，它那一行的组也要一起跳过",
                QueueGroup.album("海"), queue.groupOf(0));
        assertEquals(QueueGroup.artist("周杰伦"), queue.groupOf(1));
    }

    /** 只挪游标不改两条表：队列页点某一首时，每一行的组原样保留。 */
    @Test
    public void setIndexMovesTheCursorOnly() {
        QueueGroup album = QueueGroup.album("海");
        queue.setTracks(Arrays.asList(A, B, C),
                Arrays.asList(QueueGroup.library(), album, album), 0);
        assertEquals(2, queue.setIndex(2));
        assertEquals(C, queue.current());
        assertEquals(QueueGroup.library(), queue.groupOf(0));
        assertEquals(album, queue.groupOf(1));
        assertEquals(album, queue.groupOf(2));
        assertEquals("越界钳到最后一首", 2, queue.setIndex(9));
        assertEquals("负数钳到第一首", 0, queue.setIndex(-3));
    }

    /** 清空之后组表也空（否则下次 setTracks 会带着上一次的组）。 */
    @Test
    public void clearEmptiesGroupsToo() {
        queue.setTracks(Arrays.asList(A), Arrays.asList(QueueGroup.album("海")), 0);
        assertEquals(1, queue.groups().size());
        queue.clear();
        assertTrue(queue.groups().isEmpty());
        assertEquals(QueueGroup.ungrouped(), queue.groupOf(0));
    }
}
