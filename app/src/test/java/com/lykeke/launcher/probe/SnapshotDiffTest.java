package com.lykeke.launcher.probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 *
 * <p>这是「拨灯前后对比」的核心算法：只列变化，三分类新增 / 删除 / 变更。
 * 算法是纯函数，本类直接喂手搓快照，不 exec、不 new View、不碰设备。
 */
public class SnapshotDiffTest {

    // ---------------- 1. 三分类 ----------------

    @Test
    public void addedKeyIsReportedAsAdded() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "a", "1"), snapshot(2L, "a", "1", "b", "2"));
        assertEquals(1, diff.size());
        assertEquals(SnapshotDiff.Kind.ADDED, diff.get(0).kind);
        assertEquals("b", diff.get(0).key);
        assertNull(diff.get(0).before);
        assertEquals("2", diff.get(0).after);
    }

    @Test
    public void removedKeyIsReportedAsRemoved() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "a", "1", "b", "2"), snapshot(2L, "a", "1"));
        assertEquals(1, diff.size());
        assertEquals(SnapshotDiff.Kind.REMOVED, diff.get(0).kind);
        assertEquals("b", diff.get(0).key);
        assertEquals("2", diff.get(0).before);
        assertNull(diff.get(0).after);
    }

    @Test
    public void changedValueIsReportedAsChanged() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "k", "off"), snapshot(2L, "k", "on"));
        assertEquals(1, diff.size());
        assertEquals(SnapshotDiff.Kind.CHANGED, diff.get(0).kind);
        assertEquals("off", diff.get(0).before);
        assertEquals("on", diff.get(0).after);
    }

    /** 值没变就不进结果——对比要的是「变化」，不是全量清单。 */
    @Test
    public void unchangedKeyIsNotReported() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "k", "v", "k2", "v2"), snapshot(2L, "k", "v", "k2", "v2"));
        assertTrue(diff.isEmpty());
    }

    // ---------------- 2. 空与 null ----------------

    @Test
    public void twoEmptySnapshotsProduceNoChanges() {
        assertTrue(SnapshotDiff.between(PropSnapshot.parse(1L, ""),
                PropSnapshot.parse(2L, "")).isEmpty());
    }

    @Test
    public void nullSidesAreTreatedAsEmpty() {
        assertTrue(SnapshotDiff.between(null, null).isEmpty());
        assertEquals(2, SnapshotDiff.between(null, snapshot(2L, "a", "1", "b", "2")).size());
        assertEquals(2, SnapshotDiff.between(snapshot(1L, "a", "1", "b", "2"), null).size());
    }

    /** 一边为空串、一边有值，按变更处理（不是「没变」）。 */
    @Test
    public void emptyValueVersusNonEmptyIsAChange() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "k", ""), snapshot(2L, "k", "x"));
        assertEquals(1, diff.size());
        assertEquals(SnapshotDiff.Kind.CHANGED, diff.get(0).kind);
    }

    // ---------------- 3. 顺序与稳定性 ----------------

    @Test
    public void orderIsAddedThenRemovedThenChanged() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "gone", "0", "moved", "old"),
                snapshot(2L, "moved", "new", "fresh", "1"));
        assertEquals(3, diff.size());
        assertEquals(SnapshotDiff.Kind.ADDED, diff.get(0).kind);
        assertEquals(SnapshotDiff.Kind.REMOVED, diff.get(1).kind);
        assertEquals(SnapshotDiff.Kind.CHANGED, diff.get(2).kind);
    }

    @Test
    public void keysWithinOneKindAreSortedAscending() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "b", "1", "a", "1"), snapshot(2L, "b", "2", "a", "2"));
        assertEquals("a", diff.get(0).key);
        assertEquals("b", diff.get(1).key);
    }

    @Test
    public void runningTwiceOnTheSameInputGivesTheSameResult() {
        IProbeSnapshot before = snapshot(1L, "a", "1", "b", "2");
        IProbeSnapshot after = snapshot(2L, "a", "9", "c", "3");
        assertEquals(describe(SnapshotDiff.between(before, after)),
                describe(SnapshotDiff.between(before, after)));
    }

    /** 结果是只读的：调用方改不动，避免「对比结果被下游偷偷改掉」。 */
    @Test(expected = UnsupportedOperationException.class)
    public void resultListIsUnmodifiable() {
        SnapshotDiff.between(snapshot(1L, "a", "1"), snapshot(2L, "a", "2")).clear();
    }

    // ---------------- 4. 描述文本与过滤 ----------------

    @Test
    public void describeUsesOnePrefixPerKind() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "gone", "0", "moved", "old"),
                snapshot(2L, "moved", "new", "fresh", "1"));
        assertEquals("+ fresh = 1", diff.get(0).describe());
        assertEquals("- gone", diff.get(1).describe());
        assertEquals("~ moved: old -> new", diff.get(2).describe());
        assertEquals(diff.get(2).describe(), diff.get(2).toString());
    }

    @Test
    public void filterMatchesKeyOrEitherSideValueIgnoringCase() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "turn", "OFF"), snapshot(2L, "turn", "ON"));
        assertEquals(1, SnapshotDiff.filter(diff, "TURN").size());
        assertEquals(1, SnapshotDiff.filter(diff, "on").size());
        assertTrue(SnapshotDiff.filter(diff, "zzz").isEmpty());
    }

    @Test
    public void filterWithBlankKeywordOrNullListKeepsEverythingSafely() {
        List<SnapshotDiff.Change> diff = SnapshotDiff.between(
                snapshot(1L, "a", "1"), snapshot(2L, "a", "2"));
        assertEquals(1, SnapshotDiff.filter(diff, null).size());
        assertEquals(1, SnapshotDiff.filter(diff, "").size());
        assertTrue(SnapshotDiff.filter(null, "x").isEmpty());
    }

    // ---------------- 工具 ----------------

    /** 按 {@code k1,v1,k2,v2...} 造一份快照。 */
    private static IProbeSnapshot snapshot(long atMs, String... pairs) {
        Map<String, String> props = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            props.put(pairs[i], pairs[i + 1]);
        }
        return PropSnapshot.parse(atMs, raw(props));
    }

    private static String raw(Map<String, String> props) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : props.entrySet()) {
            sb.append('[').append(entry.getKey()).append("]: [")
                    .append(entry.getValue()).append("]\n");
        }
        return sb.toString();
    }

    private static String describe(List<SnapshotDiff.Change> diff) {
        assertNotNull(diff);
        StringBuilder sb = new StringBuilder();
        for (SnapshotDiff.Change change : diff) {
            sb.append(change.describe()).append('\n');
        }
        return sb.toString();
    }
}
