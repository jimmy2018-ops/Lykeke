package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.Display;

import org.junit.Test;

/**
 * 仪表盘副屏探测单测。
 *
 * <p><b>为什么不用 Mockito mock {@code DisplayManager}</b>：{@code DisplayManager} 与
 * {@code Display} 都是 final 类，构造器包级可见，实例只能由系统服务创建；本工程也没有
 * 引入 Mockito（现有依赖清单里没有这个库，为单测加一条不划算）。因此探测逻辑把
 * 「屏从哪来」抽成 {@link ClusterDisplayFinder.DisplaySource}，单测直接喂假候选，
 * 覆盖的正是 {@code getDisplays()} 返回空数组与返回公开副屏这两条分支。
 *
 * <p>另外两条用真实 {@link android.content.Context} 走一遍完整入口：
 * 拿不到 {@code DisplayManager}（JVM 单测里系统服务恒为 null）时必须返回 null 而不是崩，
 * 这正是老车机上没有副屏时的实际行为。
 *
 * 建屏者 uid 读不到（{@code -1}）时行为与改动前一致。
 */
public class ClusterDisplayFinderTest {

    /** 主屏：编号 0，任何情况下都不该被选中。 */
    private static final int DEFAULT_ID = Display.DEFAULT_DISPLAY;

    /** {@code Display.FLAG_PRIVATE}。 */
    private static final int FLAG_PRIVATE = Display.FLAG_PRIVATE;

    /** {@code Display.FLAG_PRESENTATION}。 */
    private static final int FLAG_PRESENTATION = Display.FLAG_PRESENTATION;

    /** {@code Display.TYPE_BUILT_IN}。 */
    private static final int TYPE_BUILT_IN = 1;

    /** {@code Display.TYPE_OVERLAY}。 */
    private static final int TYPE_OVERLAY = 4;

    /** {@code Display.TYPE_VIRTUAL}。 */
    private static final int TYPE_VIRTUAL = 5;

    /** 本进程 uid（假值，只要与下面两个不同即可）。 */
    private static final int MY_UID = 10123;

    /** 系统 uid（{@code android.uid.system}）：系统建的虚拟屏归它。 */
    private static final int SYSTEM_UID = 1000;

    /** 建屏者 uid 读不到时的哨兵。 */
    private static final int UNKNOWN_UID = ClusterDisplayFinder.UNKNOWN_UID;

    // ---------------- 完整入口：无副屏不崩 ----------------

    @Test
    public void noDisplayManagerReturnsNullInsteadOfCrashing() {
        Context context = new ContextWrapper(null);

        assertNull(ClusterDisplayFinder.findClusterDisplay(context));
        assertFalse(ClusterDisplayFinder.availableOnThisDevice(context));
        assertFalse(ClusterDisplayFinder.isClusterTargetDisplay(context, 1));
    }

    @Test
    public void nullContextReturnsNullInsteadOfCrashing() {
        assertNull(ClusterDisplayFinder.findClusterDisplay(null));
        assertFalse(ClusterDisplayFinder.availableOnThisDevice(null));
    }

    // ---------------- 候选筛选：无副屏 ----------------

    @Test
    public void emptyDisplayArrayMeansNoCluster() {
        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(source(), MY_UID));
    }

    @Test
    public void nullSourceAndNullArrayMeanNoCluster() {
        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(null, MY_UID));
        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(
                        source((ClusterDisplayFinder.Candidate[]) null), MY_UID));
    }

    @Test
    public void onlyDefaultDisplayMeansNoCluster() {
        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(
                        source(candidate(DEFAULT_ID, 0, null)), MY_UID));
    }

    @Test
    public void privateDisplayIsSkipped() {
        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(
                        source(candidate(2, FLAG_PRIVATE, Integer.valueOf(TYPE_BUILT_IN))), MY_UID));
    }

    @Test
    public void overlayDisplayIsAcceptedAsCluster() {
        ClusterDisplayFinder.Candidate overlay =
                candidate(2, FLAG_PRESENTATION, Integer.valueOf(TYPE_OVERLAY));

        assertEquals(2, ClusterDisplayFinder.findClusterDisplayId(source(overlay), MY_UID));
    }

    @Test
    public void builtInPanelStillBeatsOverlayCandidate() {
        // 有真面板（built-in + PRESENTATION）时仍优先真面板
        ClusterDisplayFinder.Candidate overlay =
                candidate(2, FLAG_PRESENTATION, Integer.valueOf(TYPE_OVERLAY));
        ClusterDisplayFinder.Candidate panel =
                candidate(3, FLAG_PRESENTATION, Integer.valueOf(TYPE_BUILT_IN));

        assertEquals(3, ClusterDisplayFinder.findClusterDisplayId(source(overlay, panel), MY_UID));
    }

    @Test
    public void privateOverlayDisplayIsStillSkipped() {
        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(
                        source(candidate(2, FLAG_PRIVATE | FLAG_PRESENTATION,
                                Integer.valueOf(TYPE_OVERLAY))), MY_UID));
    }

    // ---------------- 候选筛选：有公开副屏 ----------------

    @Test
    public void publicPresentationDisplayIsPicked() {
        ClusterDisplayFinder.Candidate cluster =
                candidate(2, FLAG_PRESENTATION, Integer.valueOf(TYPE_BUILT_IN));

        assertEquals(2, ClusterDisplayFinder.findClusterDisplayId(source(cluster), MY_UID));
        assertSame(cluster, ClusterDisplayFinder.pickClusterDisplay(
                new ClusterDisplayFinder.Candidate[]{cluster}, MY_UID));
    }

    @Test
    public void presentationDisplayWinsOverUnknownType() {
        ClusterDisplayFinder.Candidate plain = candidate(2, 0, null);
        ClusterDisplayFinder.Candidate cluster =
                candidate(3, FLAG_PRESENTATION, Integer.valueOf(TYPE_BUILT_IN));

        assertEquals(3, ClusterDisplayFinder.findClusterDisplayId(source(plain, cluster), MY_UID));
    }

    @Test
    public void unknownTypeIsStillAcceptedWhenNoBetterCandidate() {
        // 隐藏 API 被拦、反射失败时类型未知，但屏本身可用：宁可试一次也不直接放弃
        assertEquals(4, ClusterDisplayFinder.findClusterDisplayId(
                source(candidate(DEFAULT_ID, 0, null), candidate(4, 0, null)), MY_UID));
    }

    @Test
    public void privateDisplayIsSkippedEvenWhenItLooksBetter() {
        ClusterDisplayFinder.Candidate hidden =
                candidate(2, FLAG_PRIVATE | FLAG_PRESENTATION, Integer.valueOf(TYPE_BUILT_IN));
        ClusterDisplayFinder.Candidate cluster = candidate(3, 0, null);

        assertEquals(3, ClusterDisplayFinder.findClusterDisplayId(source(hidden, cluster), MY_UID));
    }

    @Test
    public void sameRankPicksLowestDisplayId() {
        assertEquals(2, ClusterDisplayFinder.findClusterDisplayId(
                source(candidate(5, 0, null), candidate(2, 0, null)), MY_UID));
    }

    @Test
    public void nullCandidateEntriesAreIgnored() {
        assertEquals(2, ClusterDisplayFinder.findClusterDisplayId(
                source(null, candidate(2, FLAG_PRESENTATION, null), null), MY_UID));
    }


    @Test
    public void ownVirtualDisplayIsNeverTheCluster() {
        // 画中画内嵌 / 浮窗活画面建出来的屏：带 PRESENTATION、类型 VIRTUAL，四条老规则全放行。
        // 第五条的 uid 判据必须把它挡掉，否则副屏自愈会反手拆掉自家内嵌屏。
        ClusterDisplayFinder.Candidate own =
                candidateOf(MY_UID, 2, FLAG_PRESENTATION, Integer.valueOf(TYPE_VIRTUAL));

        assertEquals(ClusterDisplayFinder.NO_DISPLAY,
                ClusterDisplayFinder.findClusterDisplayId(source(own), MY_UID));
    }

    @Test
    public void systemVirtualDisplayIsStillEligible() {
        // 部分车机把仪表盘做成系统建的虚拟屏：它不是我们建的，仍可当选
        ClusterDisplayFinder.Candidate system =
                candidateOf(SYSTEM_UID, 2, FLAG_PRESENTATION, Integer.valueOf(TYPE_VIRTUAL));

        assertEquals(2, ClusterDisplayFinder.findClusterDisplayId(source(system), MY_UID));
    }

    @Test
    public void unknownOwnerKeepsPreviousBehaviour() {
        // 隐藏 API 读不到 ownerUid（-1）：不排除，结论与改动前逐条相同
        ClusterDisplayFinder.Candidate unknown =
                candidateOf(UNKNOWN_UID, 2, FLAG_PRESENTATION, Integer.valueOf(TYPE_VIRTUAL));

        assertEquals(2, ClusterDisplayFinder.findClusterDisplayId(source(unknown), MY_UID));
    }

    // ---------------- 测试替身 ----------------

    /** 用可变参数拼一个候选来源，null 数组原样传下去。 */
    private static ClusterDisplayFinder.DisplaySource source(
            final ClusterDisplayFinder.Candidate... candidates) {
        return new ClusterDisplayFinder.DisplaySource() {
            @Override
            public ClusterDisplayFinder.Candidate[] candidates() {
                return candidates;
            }
        };
    }

    private static ClusterDisplayFinder.Candidate candidate(final int displayId, final int flags,
                                                            final Integer type) {
        return candidateOf(UNKNOWN_UID, displayId, flags, type);
    }

    /** 一块知道建屏者 uid 的假屏。 */
    private static ClusterDisplayFinder.Candidate candidateOf(final int ownerUid,
                                                              final int displayId, final int flags,
                                                              final Integer type) {
        return new ClusterDisplayFinder.Candidate() {
            @Override
            public int displayId() {
                return displayId;
            }

            @Override
            public int flags() {
                return flags;
            }

            @Override
            public Integer type() {
                return type;
            }

            @Override
            public int ownerUid() {
                return ownerUid;
            }
        };
    }

    /** 有副屏时 isClusterTargetDisplay 必须按编号比对——用纯逻辑复现这条判定。 */
    @Test
    public void targetDisplayIdMatchesOnlyThePickedOne() {
        int picked = ClusterDisplayFinder.findClusterDisplayId(
                source(candidate(DEFAULT_ID, 0, null), candidate(2, FLAG_PRESENTATION, null)),
                MY_UID);

        assertEquals(2, picked);
        assertTrue(picked != DEFAULT_ID);
    }
}
