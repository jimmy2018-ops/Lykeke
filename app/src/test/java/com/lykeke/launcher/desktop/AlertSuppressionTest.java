package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 告警带抑制判定单测（§4A.6 六场景 + 565~569 行补出五判据）。
 *
 * <p><b>为什么逐场景写</b>：六场景各自读一个既有宿主状态，写错不会崩——
 * 只会表现为「编辑布局时带浮在正在拖的元素上」或「全屏页上叠了两层假头」，
 * 而且每一场都要单独特定的前置条件才复现，靠手指点很难全点到。
 *
 * <p><b>「无法判定」也必须被验</b>：本轮有两场判据拿不到（小窗展开态 / 导航音乐小窗），
 * 它们若被写成 {@code false} 就变成了「判过且不抑制」——那是拿不知道冒充事实。
 * 这里的断言同时钉住「结论是 UNKNOWN」与「行为人仍是允许出带」两件事。
 */
public class AlertSuppressionTest {

    private static final int NO = AlertSuppression.NOT_SUPPRESSED;

    /** 六场都读得出来且都不抑制。 */
    private static AlertSuppression.Inputs none() {
        return new AlertSuppression.Inputs(NO, NO, NO, NO, NO, NO);
    }

    // ---------------- 六场景，各自一条 ----------------

    @Test
    public void scene1EditingSuppresses() {
        AlertSuppression.Result result = AlertSuppression.evaluate(
                new AlertSuppression.Inputs(AlertSuppression.SUPPRESSED, NO, NO, NO, NO, NO));

        assertEquals(AlertSuppression.SUPPRESSED, result.verdict);
        assertEquals(AlertSuppression.SCENE_EDITING, result.scene);
        assertEquals("桌面编辑态", result.sceneName());
        assertFalse("编辑态下带不出", result.allowsBand());
    }

    @Test
    public void scene2FullPageSuppresses() {
        AlertSuppression.Result result = AlertSuppression.evaluate(
                new AlertSuppression.Inputs(NO, AlertSuppression.SUPPRESSED, NO, NO, NO, NO));

        assertEquals(AlertSuppression.SUPPRESSED, result.verdict);
        assertEquals(AlertSuppression.SCENE_FULL_PAGE, result.scene);
        assertFalse(result.allowsBand());
    }

    @Test
    public void scene3SmallWindowIsUnjudgeableButDoesNotSuppress() {
        AlertSuppression.Result result = AlertSuppression.evaluate(
                new AlertSuppression.Inputs(NO, NO, AlertSuppression.UNKNOWN, NO, NO, NO));

        assertEquals(AlertSuppression.UNKNOWN, result.verdict);
        assertTrue("判不出来要如实上报", result.isUnknown());
        assertEquals(AlertSuppression.SCENE_SMALL_WINDOW, result.scene);
        assertTrue("小窗比桌面高一层，收起带让不出可见空间（见类注释两条事实）",
                result.allowsBand());
    }

    @Test
    public void scene4DrawerAndMenuSuppresses() {
        AlertSuppression.Result result = AlertSuppression.evaluate(
                new AlertSuppression.Inputs(NO, NO, NO, AlertSuppression.SUPPRESSED, NO, NO));

        assertEquals(AlertSuppression.SUPPRESSED, result.verdict);
        assertEquals(AlertSuppression.SCENE_DRAWER_MENU, result.scene);
        assertFalse(result.allowsBand());
    }

    @Test
    public void scene5HostEmbeddedSuppresses() {
        AlertSuppression.Result result = AlertSuppression.evaluate(
                new AlertSuppression.Inputs(NO, NO, NO, NO, AlertSuppression.SUPPRESSED, NO));

        assertEquals(AlertSuppression.SUPPRESSED, result.verdict);
        assertEquals(AlertSuppression.SCENE_HOST_EMBED, result.scene);
        assertFalse(result.allowsBand());
    }

    @Test
    public void scene6MiniWindowIsUnjudgeableButDoesNotSuppress() {
        AlertSuppression.Result result = AlertSuppression.evaluate(
                new AlertSuppression.Inputs(NO, NO, NO, NO, NO, AlertSuppression.UNKNOWN));

        assertEquals(AlertSuppression.UNKNOWN, result.verdict);
        assertEquals(AlertSuppression.SCENE_MINI_WINDOW, result.scene);
        assertTrue(result.allowsBand());
    }

    // ---------------- 合成规则 ----------------

    @Test
    public void explicitSuppressionBeatsUnknown() {
        AlertSuppression.Result result = AlertSuppression.evaluate(new AlertSuppression.Inputs(
                NO, NO, AlertSuppression.UNKNOWN, AlertSuppression.SUPPRESSED, NO,
                AlertSuppression.UNKNOWN));

        assertEquals("已经确定有东西盖着，比还有一层不确定更是事实",
                AlertSuppression.SUPPRESSED, result.verdict);
        assertEquals(AlertSuppression.SCENE_DRAWER_MENU, result.scene);
    }

    @Test
    public void allClearAllowsTheBand() {
        AlertSuppression.Result result = AlertSuppression.evaluate(none());

        assertEquals(NO, result.verdict);
        assertEquals("六场都没说话", AlertSuppression.SCENE_COUNT, result.scene);
        assertTrue(result.allowsBand());
        assertEquals("", result.sceneName());
    }

    @Test
    public void nullInputsAllowsTheBand() {
        AlertSuppression.Result result = AlertSuppression.evaluate(null);

        assertEquals(NO, result.verdict);
        assertTrue(result.allowsBand());
    }

    @Test
    public void outOfRangeSceneReadsAsNotSuppressed() {
        AlertSuppression.Inputs inputs = none();

        assertEquals("越界下标按不抑制", NO, inputs.at(-1));
        assertEquals(NO, inputs.at(AlertSuppression.SCENE_COUNT));
    }

    @Test
    public void illegalVerdictFallsBackToNotSuppressed() {
        AlertSuppression.Inputs inputs = new AlertSuppression.Inputs(99, -3, 7, 0, 0, 0);

        assertEquals("未知取值一律按不抑制（宁可多一条带，也不留一个无来源的抑制）",
                NO, AlertSuppression.evaluate(inputs).verdict);
    }

    @Test
    public void booleanHelperMapsBothWays() {
        assertEquals(AlertSuppression.SUPPRESSED, AlertSuppression.of(true));
        assertEquals(NO, AlertSuppression.of(false));
    }

    // ---------------- 565~569 行：补出五判据 ----------------

    /**
     * 判据 1：抑制结束的瞬间<b>必须重新读一次源</b>，不是把抑制前那条直接放出来。
     *
     * <p>这一句是「补出」与「恢复」的分界线：前者问源，后者回放旧值。
     */
    @Test
    public void criterion1ResamplesTheSourceOnRelease() {
        assertTrue("抑制 → 不抑制，必须回读",
                AlertSuppression.shouldResample(AlertSuppression.SUPPRESSED, NO));
        assertFalse("一直不抑制：没有抑制结束这件事",
                AlertSuppression.shouldResample(NO, NO));
        assertFalse("一直在抑制：还没到回读的时候",
                AlertSuppression.shouldResample(AlertSuppression.SUPPRESSED,
                        AlertSuppression.SUPPRESSED));
    }

    @Test
    public void unknownIsNotAReleaseBecauseItNeverHeldTheBand() {
        assertFalse("「无法判定」不抑制带，所以它结束不构成一次抑制结束（判据 1 不适用）",
                AlertSuppression.shouldResample(AlertSuppression.UNKNOWN, NO));
        assertFalse("抑制结束后再无抑制，也不是新的一次释放",
                AlertSuppression.shouldResample(NO, AlertSuppression.UNKNOWN));
    }

    @Test
    public void clearToSuppressedIsNotARelease() {
        assertFalse("进入抑制不是补出",
                AlertSuppression.shouldResample(NO, AlertSuppression.SUPPRESSED));
    }

    @Test
    public void sixScenesAreNamedOneByOne() {
        assertEquals(6, AlertSuppression.SCENE_COUNT);
        String[] expected = {"桌面编辑态", "全屏页", "小窗展开态320x208", "应用抽屉/快捷菜单",
                "主机内嵌整屏壳", "导航小窗/音乐小窗"};
        for (int scene = 0; scene < expected.length; scene++) {
            assertEquals(expected[scene], AlertSuppression.sceneName(scene));
        }
        assertEquals("?", AlertSuppression.sceneName(-1));
        assertEquals("?", AlertSuppression.sceneName(AlertSuppression.SCENE_COUNT));
    }
}
