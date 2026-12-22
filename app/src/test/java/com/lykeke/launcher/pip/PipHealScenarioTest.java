package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 *
 * <p><b>为什么要有这一层</b>：判黑器只管「这一帧黑不黑、够不够数」，
 * 编排只管「这一手走哪一级、冷却拦不拦」，两条单测都绿也可能合起来是错的——
 * 这里用<b>真</b> {@link BlackFrameDetector} + <b>真</b> {@link PipSelfHeal} +
 * 假出口，按 500ms 抽一帧的真实节奏逐帧喂，直接核对调用次数与顺序。
 *
 * <p><b>帧回调与生产一致</b>：{@link HealLoop#feed} 与
 * {@code pip/EmbedCardHost#attachScreenTo} 的 {@code FrameSink} 逐行同构，
 * 生产那边一旦改坏，这里会先红。
 *
 * <p><b>纯 JVM</b>：帧用 {@code int[]} 造，不碰 {@code Bitmap} / {@code PixelCopy}。
 */
public class PipHealScenarioTest {

    /** 抽帧间隔：与 {@code VirtualDisplayView#FRAME_POLL_INTERVAL_MS} 一致。 */
    private static final long FRAME_STEP_MS = 500L;

    /** 帧宽高：判黑只采样，尺寸不影响结论。 */
    private static final int SIZE = 32;

    /**
     * 质检场景一（第 7 项阻断项）：画面恢复过，再黑就不能直接重建。
     *
     * {@code rebuild()}（release + embed），把内嵌应用踢回它自己的桌面。
     * 根因是恢复后既没复位「下一步」也没复位计时。现在：
     * 单帧黑什么都不做，本轮盲期结束后下一轮从一级重来。
     */
    @Test
    public void recoverySendsNextEpisodeBackToLevelOne() {
        HealLoop loop = new HealLoop();
        int[] black = black(SIZE, SIZE);
        int[] picture = picture(SIZE, SIZE);
        long now = 0L;

        loop.feed(black, now);
        now += FRAME_STEP_MS;
        assertEquals("单帧黑不该出手", 0, loop.actions.total());

        // 继续黑到连续上限：本轮黑屏只换来 1 次重拉，不该重建
        for (int i = 1; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            loop.feed(black, now);
            now += FRAME_STEP_MS;
        }
        assertEquals("一轮黑屏该出手 1 次", 1, loop.actions.reattachCount);
        assertEquals("第一手不许重建", 0, loop.actions.rebuildCount);

        // 恢复 12.5 秒正常画面（每 500ms 一帧，共 25 帧）
        for (int i = 0; i < 25; i++) {
            loop.feed(picture, now);
            now += FRAME_STEP_MS;
        }

        // 再单帧黑：恢复过之后，一帧黑连「该动手」都够不上
        loop.feed(black, now);
        now += FRAME_STEP_MS;
        assertEquals("恢复后再单帧黑不该重建（会把内嵌应用赶回桌面）", 0, loop.actions.rebuildCount);
        assertEquals("恢复后再单帧黑也不该多一次重拉", 1, loop.actions.reattachCount);

        // 接着真黑下去：第二段黑屏必须还是从一级（重拉）开始，不许继承上一轮的升级
        for (int i = 1; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            loop.feed(black, now);
            now += FRAME_STEP_MS;
        }
        assertEquals("第二段黑屏仍该走一级重拉", 2, loop.actions.reattachCount);
        assertEquals("恢复过就不许直接重建", 0, loop.actions.rebuildCount);
    }

    /**
     * 质检场景二：60 秒持续黑屏，重建次数必须收敛。
     *
     * 「一级等 8 秒 → 二级 → 二级等 3 秒 → 一级」的节奏走，60 秒内最多 6 次重建；
     * 且每次重建之前必有一次重拉——不会出现连续两次重建。
     */
    @Test
    public void sustainedBlindnessKeepsRebuildBoundedAndOrdered() {
        HealLoop loop = new HealLoop();
        int[] black = black(SIZE, SIZE);
        long now = 0L;

        for (int i = 0; i < 120; i++) {          // 120 × 500ms = 60s
            loop.feed(black, now);
            now += FRAME_STEP_MS;
        }

        assertTrue("60 秒持续黑屏重建次数必须收敛，实际 " + loop.actions.rebuildCount,
                loop.actions.rebuildCount <= 6);
        assertTrue("持续黑屏至少该动过手", loop.actions.total() > 0);
        assertEquals("第一手必须是重拉", "reattach", loop.actions.order.get(0));
        for (int i = 1; i < loop.actions.order.size(); i++) {
            if ("rebuild".equals(loop.actions.order.get(i))) {
                assertEquals("每次重建之前必有一次重拉（不许连续重建）",
                        "reattach", loop.actions.order.get(i - 1));
            }
        }
    }

    // ---------------- 编排：与生产的 FrameSink 同构 ----------------

    /** 逐帧喂、按需自愈的一小段编排，等同于 {@code EmbedCardHost#attachScreenTo} 的帧回调。 */
    private static final class HealLoop {

        final BlackFrameDetector detector = new BlackFrameDetector();
        final FakeActions actions = new FakeActions();
        final PipSelfHeal selfHeal = new PipSelfHeal(actions);

        void feed(int[] pixels, long nowMs) {
            if (!detector.isBlindFrame(pixels, SIZE, SIZE, nowMs)) {
                selfHeal.onHealthyFrame();          // 画面回来了：本轮盲期结束，回到一级
                return;
            }
            if (detector.shouldHeal() && selfHeal.heal(nowMs)) {
                detector.reset();                   // 动作已出手：重新观察
            }
        }
    }

    /** 假出口：只记次数与调用顺序。 */
    private static final class FakeActions implements PipSelfHeal.Actions {

        final List<String> order = new ArrayList<>();
        int reattachCount;
        int rebuildCount;

        @Override
        public boolean reattach() {
            reattachCount++;
            order.add("reattach");
            return true;
        }

        @Override
        public boolean rebuild() {
            rebuildCount++;
            order.add("rebuild");
            return true;
        }

        int total() {
            return order.size();
        }
    }

    // ---------------- 帧构造：与 BlackFrameDetectorTest 同一口径 ----------------

    /** 全黑帧：均值 0、方差 0 → 盲帧。 */
    private static int[] black(int width, int height) {
        return new int[width * height];
    }

    /**
     * 有画面帧：其余格子铺中灰，<b>采样格</b>上交替打黑 / 打白。
     *
     * <p>必须让被抽到的格子有明暗结构——逐像素棋盘会与采样网格同频，反而判成盲帧。
     */
    private static int[] picture(int width, int height) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0x00808080;
        }
        int cell = 0;
        for (int y = 0; y < height; y += BlackFrameDetector.SAMPLE_STEP) {
            for (int x = 0; x < width; x += BlackFrameDetector.SAMPLE_STEP) {
                pixels[y * width + x] = (cell++ & 1) == 0 ? 0x00FFFFFF : 0x00000000;
            }
        }
        return pixels;
    }
}
