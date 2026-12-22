package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>派单要求「顺序变更必须是纯状态机可单测（输入：投屏状态 + 歌词状态 → 输出：层序）」</b>，
 * 这里就把那四格真值表逐格钉死，外加三件容易写错的事：
 * <ol>
 *   <li>没投屏时歌词总是在上（＝导航结束后恢复，不需要单独的「恢复」分支）；</li>
 *   <li>投屏时歌词必须在下（派单 {@code restackClusterLyricAfterNavi} 的靶心）；</li>
 *   <li>同一层序重复上报<b>不重排窗口</b>（否则投屏期间每个引导包都会让副屏闪）。</li>
 * </ol>
 */
public class ClusterLayerOrderTest {

    // ---------------- 1. 四格真值表 ----------------

    @Test
    public void castingWithLyricPutsNaviAboveTheLyric() {
        assertEquals(ClusterLayerOrder.NAVI_OVER_LYRIC,
                ClusterLayerOrder.orderFor(true, true));
        assertTrue(ClusterLayerOrder.lyricBelowNavi(
                ClusterLayerOrder.orderFor(true, true)));
    }

    @Test
    public void castingWithoutLyricLeavesOnlyTheNaviLayer() {
        assertEquals(ClusterLayerOrder.NAVI_ONLY, ClusterLayerOrder.orderFor(true, false));
    }

    @Test
    public void noCastingWithLyricRestoresTheLyricOnTop() {
        assertEquals("没投屏时只有歌词层", ClusterLayerOrder.LYRIC_ONLY,
                ClusterLayerOrder.orderFor(false, true));
        assertFalse("导航结束后歌词不该还在下面",
                ClusterLayerOrder.lyricBelowNavi(ClusterLayerOrder.orderFor(false, true)));
    }

    @Test
    public void nothingOnMeansNeitherLayer() {
        assertEquals(ClusterLayerOrder.NONE, ClusterLayerOrder.orderFor(false, false));
    }

    @Test
    public void theFourCombinationsAllMapToDistinctOrders() {
        int a = ClusterLayerOrder.orderFor(true, true);
        int b = ClusterLayerOrder.orderFor(true, false);
        int c = ClusterLayerOrder.orderFor(false, true);
        int d = ClusterLayerOrder.orderFor(false, false);
        assertTrue("四格不能撞成同一个结果", a != b && a != c && a != d && b != c && b != d
                && c != d);
    }

    // ---------------- 2. 可见性 ----------------

    @Test
    public void visibilityFollowsTheOrder() {
        assertFalse(ClusterLayerOrder.isVisible(ClusterLayerOrder.NONE, true));
        assertFalse(ClusterLayerOrder.isVisible(ClusterLayerOrder.NONE, false));
        assertTrue(ClusterLayerOrder.isVisible(ClusterLayerOrder.LYRIC_ONLY, true));
        assertFalse(ClusterLayerOrder.isVisible(ClusterLayerOrder.LYRIC_ONLY, false));
        assertFalse(ClusterLayerOrder.isVisible(ClusterLayerOrder.NAVI_ONLY, true));
        assertTrue(ClusterLayerOrder.isVisible(ClusterLayerOrder.NAVI_ONLY, false));
        assertTrue(ClusterLayerOrder.isVisible(ClusterLayerOrder.NAVI_OVER_LYRIC, true));
        assertTrue(ClusterLayerOrder.isVisible(ClusterLayerOrder.NAVI_OVER_LYRIC, false));
    }

    // ---------------- 3. z 序权重 ----------------

    @Test
    public void theLyricWeightIsBelowTheNaviWeightWhileCasting() {
        int order = ClusterLayerOrder.NAVI_OVER_LYRIC;
        assertTrue("歌词的 z 序必须小于导航",
                ClusterLayerOrder.lyricZ(order) < ClusterLayerOrder.naviZ(order));
    }

    @Test
    public void theLyricWeightIsAboveTheNaviWeightWhenNotCasting() {
        int order = ClusterLayerOrder.LYRIC_OVER_NAVI;
        assertTrue("没投屏时歌词在最上",
                ClusterLayerOrder.lyricZ(order) > ClusterLayerOrder.naviZ(order));
    }

    // ---------------- 4. 去抖 ----------------

    @Test
    public void theSameOrderDoesNotAskForARestack() {
        assertFalse(ClusterLayerOrder.needsRestack(
                ClusterLayerOrder.NAVI_OVER_LYRIC, ClusterLayerOrder.NAVI_OVER_LYRIC));
        assertFalse(ClusterLayerOrder.needsRestack(
                ClusterLayerOrder.NONE, ClusterLayerOrder.NONE));
    }

    @Test
    public void aDifferentOrderDoesAskForARestack() {
        assertTrue(ClusterLayerOrder.needsRestack(
                ClusterLayerOrder.LYRIC_ONLY, ClusterLayerOrder.NAVI_OVER_LYRIC));
        assertTrue(ClusterLayerOrder.needsRestack(
                ClusterLayerOrder.NONE, ClusterLayerOrder.LYRIC_ONLY));
    }

    // ---------------- 5. 状态持有者 ----------------

    @Test
    public void stateStartsEmptyAndReportsChangesOnlyOnce() {
        ClusterLayerState state = new ClusterLayerState();
        assertEquals(ClusterLayerOrder.NONE, state.order());

        assertTrue("第一次上报算变化", state.update(true, true));
        assertEquals(ClusterLayerOrder.NAVI_OVER_LYRIC, state.order());
        assertFalse("同一层序重复上报不该再重排", state.update(true, true));
        assertFalse(state.update(true, true));
    }

    @Test
    public void stateFollowsTheCastingLifecycle() {
        ClusterLayerState state = new ClusterLayerState();
        // 歌词先上来（没导航）
        assertTrue(state.update(false, true));
        assertEquals(ClusterLayerOrder.LYRIC_ONLY, state.order());
        assertFalse("没导航时歌词不该被压到下面", state.lyricBelowNavi());

        // 导航开始：歌词让到下面
        assertTrue(state.update(true, true));
        assertEquals(ClusterLayerOrder.NAVI_OVER_LYRIC, state.order());
        assertTrue("投屏中歌词必须在导航下方", state.lyricBelowNavi());

        // 导航结束：歌词恢复在上
        assertTrue(state.update(false, true));
        assertEquals(ClusterLayerOrder.LYRIC_ONLY, state.order());
        assertFalse("导航结束后必须恢复", state.lyricBelowNavi());
    }

    @Test
    public void stateVisibilityFollowsTheOrder() {
        ClusterLayerState state = new ClusterLayerState();
        state.update(true, false);
        assertFalse("只有导航层时歌词不该显示", state.lyricVisible());
        assertTrue(state.naviVisible());

        state.update(false, true);
        assertTrue(state.lyricVisible());
        assertFalse(state.naviVisible());
    }

    @Test
    public void resetPutsTheStateBackToEmpty() {
        ClusterLayerState state = new ClusterLayerState();
        state.update(true, true);
        state.reset();
        assertEquals(ClusterLayerOrder.NONE, state.order());
        assertTrue("清回初始态后，同一种层序要能重新上报变化", state.update(true, true));
    }

    @Test
    public void neverCastingNeverPutsTheLyricBelow() {
        // 遍历全部组合：只要没投屏，歌词永远不该被压在下面
        for (boolean lyric : new boolean[]{false, true}) {
            assertFalse(ClusterLayerOrder.lyricBelowNavi(
                    ClusterLayerOrder.orderFor(false, lyric)));
        }
    }
}
