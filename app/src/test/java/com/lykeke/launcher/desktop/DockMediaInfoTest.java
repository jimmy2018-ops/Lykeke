package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.DockProgress;
import com.lykeke.launcher.music.NowPlaying;

import org.junit.After;
import org.junit.Test;

/**
 *
 * <p><b>为什么它高风险</b>：进度条画错时用户直接看到「歌放到一半就满了」；
 *
 * <p><b>判据在哪</b>：填充比例被抽成包内静态纯函数 {@link DockMediaInfo#fillRatio(float, boolean)}
 * 与 {@link DockMediaInfo#hasRealProgress(float)}，{@code drawProgress} 调的是同一份。
 * 于是一屏绘制里唯一会算错的那一段（比例）可以逐格验，
 * 不需要 {@code Canvas}，也不需要 Robolectric。
 *
 * <p><b>三段降级</b>（对应早期迭代两次定案）：
 * <ol>
 *   <li>有可信进度 → 用它，超过 1 收敛到 1；</li>
 *   <li>没可信进度、在播 → 静态占位 0.45；</li>
 *   <li>没可信进度、暂停 → 静态占位 0.18。</li>
 * </ol>
 * 后两条<b>绝不拿估算值冒充真实进度</b>——画一条会动但错位的进度比不画更容易误导。
 *
 * <p><b>不能测什么（如实交代）</b>：{@code Canvas} 上真正落笔的坐标、文字截断宽度、
 * {@code contentDescription} 的读屏文案，都要 Android 运行时（本工程未配 Robolectric），
 * <b>需要 Robolectric 或仪器测试</b>。其中的「比例 → 比例」映射已完整覆盖在下面。
 */
public class DockMediaInfoTest {

    private static final float EPS = 0.0001f;

    @After
    public void tearDown() {
        // 静态进度是进程级状态：用例之间必须清零，否则下一条会读到上一条的位置
        NowPlaying.clearRealPosition();
        NowPlaying.clearRealDuration();
    }

    // ---------------- 一、五种输入的填充边界 ----------------

    /** 0%：音乐刚开始，进度条应当是空的。 */
    @Test
    public void zeroPercentFillsNothing() {
        assertEquals(0f, DockMediaInfo.fillRatio(0f, true), EPS);
        assertTrue(DockMediaInfo.hasRealProgress(0f));
    }

    /** 50%：一半。 */
    @Test
    public void fiftyPercentFillsHalf() {
        assertEquals(0.5f, DockMediaInfo.fillRatio(0.5f, true), EPS);
        assertEquals(0.5f, DockMediaInfo.fillRatio(0.5f, false), EPS);
    }

    /** 100%：整条填满，且照样算「有真进度」（右端会补时间）。 */
    @Test
    public void oneHundredPercentFillsTheWholeBar() {
        assertEquals(1f, DockMediaInfo.fillRatio(1f, true), EPS);
        assertTrue(DockMediaInfo.hasRealProgress(1f));
    }

    /** 超过 100%：个别播放器 seek 后报越界值，必须收敛到 1，不许画到格子外面。 */
    @Test
    public void overHundredPercentClampsToOne() {
        assertEquals(1f, DockMediaInfo.fillRatio(1.5f, true), EPS);
        assertEquals(1f, DockMediaInfo.fillRatio(99f, true), EPS);
        assertEquals(1f, DockMediaInfo.fillRatio(Float.MAX_VALUE, false), EPS);
    }

    /**
     * 负时长：上游 {@link DockProgress#fractionOf} 会把它换成 {@link DockProgress#UNKNOWN}（-1），
     * 于是这里走静态占位。两段判据必须接得上——这正是本组用例要钉的缝。
     */
    @Test
    public void unknownFractionFallsBackToStaticPlaceholder() {
        float unknown = DockProgress.fractionOf(true, 1000L, -5L);
        assertEquals("负时长必须先被判成不可信", DockProgress.UNKNOWN, unknown, EPS);

        assertEquals("在播时占位 0.45", DockMediaInfo.PLACEHOLDER_PLAYING,
                DockMediaInfo.fillRatio(unknown, true), EPS);
        assertEquals("暂停时占位 0.18", DockMediaInfo.PLACEHOLDER_PAUSED,
                DockMediaInfo.fillRatio(unknown, false), EPS);
        assertFalse(DockMediaInfo.hasRealProgress(unknown));
    }

    // ---------------- 二、占位值本身 ----------------

    /**
     *
     * <p>钉住具体数字而不是「大于 0」：这两个值决定了空状态下进度条的观感，
     * 顺手调一下不会有任何测试变红，但用户会看到一条明显变长或变短的假进度。
     */
    @Test
    public void placeholderRatiosKeepTheirHistoricalValues() {
        assertEquals(0.45f, DockMediaInfo.PLACEHOLDER_PLAYING, EPS);
        assertEquals(0.18f, DockMediaInfo.PLACEHOLDER_PAUSED, EPS);
        assertTrue("在播的占位必须比暂停长（否则看不出在放）",
                DockMediaInfo.PLACEHOLDER_PLAYING > DockMediaInfo.PLACEHOLDER_PAUSED);
        assertTrue("占位不许超过整条", DockMediaInfo.PLACEHOLDER_PLAYING < 1f);
    }

    // ---------------- 三、任何输入都落在 [0, 1] ----------------

    /**
     * 不变量：{@code fillRatio} 的输出恒在 {@code [0, 1]}。
     *
     * <p>绘制的下一句是 {@code left + (right - left) * ratio}，ratio 溢出就直接画到
     * 格子外面（叠到相邻按钮上），所以这条不变量比任何单点断言都重要。
     */
    @Test
    public void fillRatioIsAlwaysWithinUnitInterval() {
        float[] inputs = {-1f, -0.001f, 0f, 0.01f, 0.25f, 0.5f, 0.75f, 0.999f, 1f,
                1.001f, 2f, 1000f, Float.MAX_VALUE, Float.MIN_VALUE};
        for (float input : inputs) {
            for (boolean playing : new boolean[]{true, false}) {
                float ratio = DockMediaInfo.fillRatio(input, playing);
                assertTrue("input=" + input + " playing=" + playing + " 算出了 " + ratio,
                        ratio >= 0f && ratio <= 1f);
            }
        }
    }

    /** 有真进度时填充值必须与输入逐值相等（不做任何额外缩放）。 */
    @Test
    public void realProgressPassesThroughUnchanged() {
        for (int step = 0; step <= 20; step++) {
            float fraction = step / 20f;             // 0, 0.05, … 1.0
            assertEquals(fraction, DockMediaInfo.fillRatio(fraction, true), EPS);
            assertEquals(fraction, DockMediaInfo.fillRatio(fraction, false), EPS);
        }
    }

    // ---------------- 四、上游换算接缝：0% / 50% / 100% / 越界 / 负时长 ----------------

    /**
     * 从播放器原始值到填充比例的整条链：{@link DockProgress#fractionOf} → {@code fillRatio}。
     *
     * <p>两段各自有测试还不够——中间的 {@link DockProgress#UNKNOWN} 哨兵若被当成
     * 一个合法比例（-1 直接乘进去），进度条会画到左边外面去。这里把整链一次走完。
     */
    @Test
    public void fullChainFromMillisecondsToFillRatio() {
        assertChain(0L, 200_000L, 0f);
        assertChain(100_000L, 200_000L, 0.5f);
        assertChain(200_000L, 200_000L, 1f);
        assertChain(400_000L, 200_000L, 1f);
        // 位置 -1（PLAYBACK_POSITION_UNKNOWN）：不可信 → 占位
        assertEquals(DockMediaInfo.PLACEHOLDER_PLAYING,
                DockMediaInfo.fillRatio(
                        DockProgress.fractionOf(true, NowPlaying.NO_POSITION, 200_000L), true),
                EPS);
        // 能力门关（API 19）：同样不可信 → 占位
        assertEquals(DockMediaInfo.PLACEHOLDER_PAUSED,
                DockMediaInfo.fillRatio(
                        DockProgress.fractionOf(false, 100_000L, 200_000L), false),
                EPS);
    }

    private static void assertChain(long positionMs, long durationMs, float expected) {
        float fraction = DockProgress.fractionOf(true, positionMs, durationMs);
        assertEquals("pos=" + positionMs + " dur=" + durationMs,
                expected, DockMediaInfo.fillRatio(fraction, true), EPS);
    }

    // ---------------- 五、NowPlaying 为 null 时的占位分支 ----------------

    /**
     * {@code NowPlaying} 为 null（没有媒体会话）时：{@code isValid()} 为 false，
     * 面板进入空态，进度条只能画静态占位。这里钉住空态那条链的输入。
     */
    @Test
    public void nullNowPlayingMeansNoRealProgress() {
        NowPlaying none = null;
        boolean valid = none != null && none.isValid();
        assertFalse(valid);

        float fraction = valid
                ? DockProgress.fractionOf(true, NowPlaying.realPositionMs(),
                        NowPlaying.realDurationMs())
                : DockProgress.UNKNOWN;
        assertEquals(DockProgress.UNKNOWN, fraction, EPS);
        assertEquals("空态 + 未播放 ⇒ 0.18 占位", DockMediaInfo.PLACEHOLDER_PAUSED,
                DockMediaInfo.fillRatio(fraction, false), EPS);
    }

    /** 空记录（{@code NowPlaying.empty()}）同样不算有效曲目。 */
    @Test
    public void emptyNowPlayingIsNotValid() {
        assertFalse(NowPlaying.empty().isValid());
    }

    /** 只有歌名的记录算有效：进度条的输入应该来自真实会话。 */
    @Test
    public void titledRecordIsValid() {
        assertTrue(new NowPlaying("com.x", "歌名", null, null, Boolean.TRUE, 1L).isValid());
    }
}
