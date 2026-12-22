package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

/**
 *
 * <p><b>这个判据为什么值得单独测</b>：Android 不给安装结果回调，本工程能拿到的
 * 唯一证据是「本包 {@code lastUpdateTime} 变没变」。这条推断一旦写错方向，
 * 后果是<b>告诉用户「装好了」而其实没装</b>——那是本轮绝不能犯的错。
 * 所以这里的每一条断言都在问同一个问题：<b>这个分支会不会说出一个假的成功？</b>
 *
 * <p><b>三条边界写死在测试里</b>：
 * <ol>
 *   <li>基线为 0（从没读出过）→ 一律不判成功；</li>
 *   <li>时钟回拨（elapsed 为负）→ 不判等待、直接判「没装成」；</li>
 *   <li>时间窗非法（{@code <= 0}）→ 不判成功。</li>
 * </ol>
 */
public class InstallOutcomeTest {

    private static final long BEFORE = 1_700_000_000_000L;
    private static final long WINDOW = 180_000L;

    // ---------------- 1. 成功只有一条路 ----------------

    /** 只有「现在的安装时间严格大于基线」才算成功。 */
    @Test
    public void newerInstallTimeMeansSucceeded() {
        assertEquals(InstallOutcome.SUCCEEDED,
                InstallOutcome.evaluate(BEFORE, BEFORE + 1L, 0L, WINDOW));
        assertEquals(InstallOutcome.SUCCEEDED,
                InstallOutcome.evaluate(BEFORE, BEFORE + 60_000L, 0L, WINDOW));
    }

    /**
     * <b>基线为 0 时绝不判成功。</b>
     *
     * <p>读不出安装时间（固件裁过查询接口 / 查询抛异常）时基线是 0，
     * 而任何真实时间戳都大于 0——若不做这道守卫，「读不到」会被算成
     * 「时间变大了」=「装好了」。这是本轮最容易写错、后果最糟的一条。
     */
    @Test
    public void zeroBaselineNeverMeansSucceeded() {
        assertNotEquals(InstallOutcome.SUCCEEDED,
                InstallOutcome.evaluate(0L, BEFORE, 0L, WINDOW));
        assertNotEquals(InstallOutcome.SUCCEEDED,
                InstallOutcome.evaluate(0L, BEFORE, 1L, WINDOW));
    }

    /** 安装时间没变（还是原来那个包）：窗口内是等待，出窗是没装成。 */
    @Test
    public void unchangedInstallTimeIsWaitingThenNotCompleted() {
        assertEquals(InstallOutcome.WAITING,
                InstallOutcome.evaluate(BEFORE, BEFORE, WINDOW - 1L, WINDOW));
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE, WINDOW, WINDOW));
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE, WINDOW * 10L, WINDOW));
    }

    /** 安装时间比基线还小（系统被回滚过）也算「没装成」，不算成功。 */
    @Test
    public void olderInstallTimeIsNotSuccess() {
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE - 1000L, WINDOW * 2L, WINDOW));
    }

    // ---------------- 2. 时钟与窗口的退化 ----------------

    /** 时钟回拨（elapsed < 0）：不许判成「还在等」，直接判没装成。 */
    @Test
    public void negativeElapsedIsNotCompleted() {
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE, -1L, WINDOW));
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE, -99999L, WINDOW));
    }

    /** 窗口非法（0 / 负数）时不能停在「永远等待」，也不能判成功。 */
    @Test
    public void illegalWindowDoesNotHangInWaiting() {
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE, 0L, 0L));
        assertEquals(InstallOutcome.NOT_COMPLETED,
                InstallOutcome.evaluate(BEFORE, BEFORE, 0L, -5L));
    }

    /** 已经成功了就不看窗口：包真换了，窗口参数错也照样是成功。 */
    @Test
    public void successWinsOverAnIllegalWindow() {
        assertEquals(InstallOutcome.SUCCEEDED,
                InstallOutcome.evaluate(BEFORE, BEFORE + 1L, 0L, 0L));
    }

    // ---------------- 3. 定型与文案 ----------------

    /** 成功 / 没装成 / 被拦下三种都已定型，不必再等；等待与空态不算。 */
    @Test
    public void onlyTerminalStatesAreFinal() {
        assertTrue(InstallOutcome.isFinal(InstallOutcome.SUCCEEDED));
        assertTrue(InstallOutcome.isFinal(InstallOutcome.NOT_COMPLETED));
        assertTrue(InstallOutcome.isFinal(InstallOutcome.REJECTED));
        assertFalse(InstallOutcome.isFinal(InstallOutcome.WAITING));
        assertFalse(InstallOutcome.isFinal(InstallOutcome.NONE));
    }

    /**
     * <b>每一种结果都有一句不同的标题。</b>
     *
     * <p>两句一样就等于「失败」和「成功」在界面上分不出来——那正是差距表
     * #133 记的那段空白（装成了、取消了、被拦下，界面一模一样）。
     */
    @Test
    public void everyOutcomeHasItsOwnTitle() {
        int[] outcomes = {
                InstallOutcome.NONE,
                InstallOutcome.WAITING,
                InstallOutcome.SUCCEEDED,
                InstallOutcome.NOT_COMPLETED,
                InstallOutcome.REJECTED,
        };
        for (int i = 0; i < outcomes.length; i++) {
            int title = InstallOutcome.titleRes(outcomes[i]);
            assertTrue("结果 " + outcomes[i] + " 没有标题文案", title != 0);
            for (int j = i + 1; j < outcomes.length; j++) {
                assertNotEquals("结果 " + outcomes[i] + " 与 " + outcomes[j] + " 用了同一句标题",
                        title, InstallOutcome.titleRes(outcomes[j]));
            }
        }
    }

    /** 未知结果码不许崩，按「空态」处理。 */
    @Test
    public void unknownOutcomeFallsBackToNone() {
        assertEquals(R.string.update_outcome_none, InstallOutcome.titleRes(999));
        assertEquals(0, InstallOutcome.suggestionRes(999));
    }

    /**
     * <b>派单硬要求：失败必须给下一步。</b>
     *
     * <p>「没装成」与「没能交给安装器」两种失败都必须有一句具体的建议；
     * 成功与等待不该多出这一行（那会让「装好了」底下还挂一句怎么重试）。
     */
    @Test
    public void failuresAlwaysCarryANextStep() {
        assertTrue("没装成必须给下一步建议",
                InstallOutcome.suggestionRes(InstallOutcome.NOT_COMPLETED) != 0);
        assertTrue("被拦下必须给下一步建议",
                InstallOutcome.suggestionRes(InstallOutcome.REJECTED) != 0);
        assertEquals("成功不该再挂一条建议",
                0, InstallOutcome.suggestionRes(InstallOutcome.SUCCEEDED));
        assertEquals("等待态不该催用户",
                0, InstallOutcome.suggestionRes(InstallOutcome.WAITING));
        assertEquals(0, InstallOutcome.suggestionRes(InstallOutcome.NONE));
    }

    /** 两种失败的建议不能是同一句：一个是「重试 / 改 U 盘」，一个是「先去放行」。 */
    @Test
    public void theTwoFailuresGiveDifferentAdvice() {
        assertNotEquals(InstallOutcome.suggestionRes(InstallOutcome.NOT_COMPLETED),
                InstallOutcome.suggestionRes(InstallOutcome.REJECTED));
    }
}
