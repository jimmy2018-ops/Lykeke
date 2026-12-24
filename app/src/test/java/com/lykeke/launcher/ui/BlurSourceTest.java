package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>测的是「什么情况下糊哪张图、糊不了时说什么」</b>：这一层一旦错，
 * 用户看到的分别是「玻璃后面是一团纯色」、「开了背景模糊什么也没发生」与
 * 「老车机上被 OOM 杀了桌面」。三条都在这里钉住。
 */
public class BlurSourceTest {

    /** 一张 1080×600 的屏按 2 倍降采样后的预算（ARGB_8888 × 3 倍余量）。 */
    private static final long ENOUGH = 8L * 1024L * 1024L;

    // ---------------- 1. 来源选择 ----------------

    /** 开关开 + 有模糊路径 + 有尺寸 + 内存够 → 桌面快照。 */
    @Test
    public void snapshotWhenEverythingIsAvailable() {
        assertEquals(BlurSource.SOURCE_SNAPSHOT, BlurSource.choose(true, true, 1080, 600,
                ENOUGH, true));
    }

    /** 开关关着 → 半透遮罩。 */
    @Test
    public void disabledMeansScrim() {
        assertEquals(BlurSource.SOURCE_SCRIM, BlurSource.choose(false, true, 1080, 600,
                ENOUGH, true));
    }

    /** 本机没有模糊路径 → 半透遮罩（快照也白截）。 */
    @Test
    public void noBlurPathMeansScrim() {
        assertEquals(BlurSource.SOURCE_SCRIM, BlurSource.choose(true, false, 1080, 600,
                ENOUGH, true));
    }

    /** 视图还没量出尺寸 → 半透遮罩。 */
    @Test
    public void unmeasuredViewMeansScrim() {
        assertEquals(BlurSource.SOURCE_SCRIM, BlurSource.choose(true, true, 0, 600, ENOUGH, true));
        assertEquals(BlurSource.SOURCE_SCRIM, BlurSource.choose(true, true, 1080, 0, ENOUGH, true));
    }

    /** 内存不够 → 退到壁纸（壁纸已在内存里，不额外分配整屏）。 */
    @Test
    public void lowMemoryFallsBackToWallpaper() {
        assertEquals(BlurSource.SOURCE_WALLPAPER, BlurSource.choose(true, true, 1080, 600,
                0L, true));
    }

    /** 内存不够且没有壁纸 → 只能半透遮罩。 */
    @Test
    public void lowMemoryWithoutWallpaperMeansScrim() {
        assertEquals(BlurSource.SOURCE_SCRIM, BlurSource.choose(true, true, 1080, 600, 0L, false));
    }

    // ---------------- 2. 降级原因 ----------------

    /** 四条降级各有各的原因号（界面要分开写，不能一句「不支持」打发）。 */
    @Test
    public void reasonsDistinguishEachDegradation() {
        assertEquals(BlurSource.REASON_DISABLED,
                BlurSource.reasonOf(false, true, 1080, 600, ENOUGH, true));
        assertEquals(BlurSource.REASON_NO_BLUR,
                BlurSource.reasonOf(true, false, 1080, 600, ENOUGH, true));
        assertEquals(BlurSource.REASON_NOT_MEASURED,
                BlurSource.reasonOf(true, true, 0, 0, ENOUGH, true));
        assertEquals(BlurSource.REASON_LOW_MEMORY,
                BlurSource.reasonOf(true, true, 1080, 600, 0L, true));
        assertEquals(BlurSource.REASON_NO_BACKDROP,
                BlurSource.reasonOf(true, true, 1080, 600, 0L, false));
        assertEquals(BlurSource.REASON_NONE,
                BlurSource.reasonOf(true, true, 1080, 600, ENOUGH, true));
    }

    /** 判定的优先级：开关 > 能力 > 尺寸 > 内存（先问贵的会白花一次分配）。 */
    @Test
    public void reasonPriorityFollowsCheapestFirst() {
        // 开关关着时，即使能力也没有、尺寸也为 0，仍然只报「关着」
        assertEquals(BlurSource.REASON_DISABLED,
                BlurSource.reasonOf(false, false, 0, 0, 0L, false));
        // 能力没有时，尺寸为 0 也只报「没有模糊路径」
        assertEquals(BlurSource.REASON_NO_BLUR,
                BlurSource.reasonOf(true, false, 0, 0, 0L, false));
    }

    // ---------------- 3. 内存预算 ----------------

    /** 1080×600 按 2 倍降采样：540×300×4×3 = 1 944 000 字节。 */
    @Test
    public void requiredBytesMatchesTheArithmetic() {
        assertEquals(540L * 300L * 4L * 3L, BlurSource.requiredBytes(1080, 600));
    }

    /** 尺寸非正时不需要内存（也不该判成够）。 */
    @Test
    public void zeroSizeRequiresNothing() {
        assertEquals(0L, BlurSource.requiredBytes(0, 600));
        assertEquals(0L, BlurSource.requiredBytes(1080, 0));
        // 可用堆为 0 而需求量也为 0：边界上算「放得下」，但 choose 已经被「没尺寸」拦下了
        assertTrue(BlurSource.hasSnapshotBudget(0, 0, 0L));
    }

    /** 预算判定：刚好够 / 差一个字节。 */
    @Test
    public void budgetBoundary() {
        long needed = BlurSource.requiredBytes(1080, 600);
        assertTrue(BlurSource.hasSnapshotBudget(1080, 600, needed));
        assertFalse(BlurSource.hasSnapshotBudget(1080, 600, needed - 1L));
    }

    /** 极小尺寸也要留 1 像素，不会因为整除出 0 而算出「不需要内存」。 */
    @Test
    public void tinySizesStillNeedOnePixel() {
        assertTrue(BlurSource.requiredBytes(1, 1) > 0L);
    }

    /** 降采样倍数是 2（再缩下去细节全丢，糊出来是一团纯色）。 */
    @Test
    public void snapshotScaleIsTwo() {
        assertEquals(2, BlurSource.SNAPSHOT_SCALE);
    }

    // ---------------- 4. 文案 ----------------

    /** 三种来源各有各的说法。 */
    @Test
    public void describeSourceIsDistinct() {
        String snapshot = BlurSource.describeSource(BlurSource.SOURCE_SNAPSHOT);
        String wallpaper = BlurSource.describeSource(BlurSource.SOURCE_WALLPAPER);
        String scrim = BlurSource.describeSource(BlurSource.SOURCE_SCRIM);
        assertFalse(snapshot.isEmpty());
        assertFalse(snapshot.equals(wallpaper));
        assertFalse(wallpaper.equals(scrim));
    }

    /** 五条降级原因文案互不相同，且 NONE 返回空串。 */
    @Test
    public void describeReasonIsDistinct() {
        assertEquals("", BlurSource.describeReason(BlurSource.REASON_NONE));
        String[] reasons = {
                BlurSource.describeReason(BlurSource.REASON_DISABLED),
                BlurSource.describeReason(BlurSource.REASON_NO_BLUR),
                BlurSource.describeReason(BlurSource.REASON_NOT_MEASURED),
                BlurSource.describeReason(BlurSource.REASON_LOW_MEMORY),
                BlurSource.describeReason(BlurSource.REASON_NO_BACKDROP)};
        for (int i = 0; i < reasons.length; i++) {
            assertFalse("原因 " + i + " 必须有说法", reasons[i].isEmpty());
            for (int j = i + 1; j < reasons.length; j++) {
                assertFalse("原因 " + i + " 与 " + j + " 不能说同一句",
                        reasons[i].equals(reasons[j]));
            }
        }
    }
}
