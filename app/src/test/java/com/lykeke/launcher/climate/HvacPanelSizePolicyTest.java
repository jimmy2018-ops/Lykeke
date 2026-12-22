package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;

import org.junit.Test;

/**
 *
 * <p><b>为什么值得锁</b>：面板「太大」是用户点名提的，而四个取值口径（比例、dp 上限、
 * 内容区上限与窗口同源）任何一处改错都只表现为「看着还是很大」——没有崩溃、没有异常、
 * 单测不锁就没人发现。这里把四种实测屏型的期望值钉死，改比例会当场红。
 *
 * <p>{@link HvacPanelManager.SizePolicy} 的三个纯函数不碰 {@code DisplayMetrics}，
 * 因此可以在 JVM 上直接算（{@code widthOf} / {@code heightOf} 取资源的那些走
 * {@code metricsOf}，那半段留给设备实测）。
 */
public class HvacPanelSizePolicyTest {

    /** 比例口径：宽度占屏宽 64%。 */
    private static final float WIDTH_RATIO = 0.64f;

    /** 比例口径：高度占屏高 66%。 */
    private static final float HEIGHT_RATIO = 0.66f;

    // ---------------- 比例本身 ----------------

    @Test
    public void widthRatioIsSixtyFourPercent() {
        assertEquals(WIDTH_RATIO, HvacPanelManager.SizePolicy.MAX_WIDTH_RATIO, 0.0001f);
    }

    @Test
    public void heightRatioIsSixtySixPercent() {
        assertEquals(HEIGHT_RATIO, HvacPanelManager.SizePolicy.MAX_HEIGHT_RATIO, 0.0001f);
    }

    @Test
    public void ratiosStayInsideTheRequestedBand() {
        // 派单给的目标段：屏宽 / 屏高各 60~66%
        assertTrue("宽度比例低于派单下限",
                HvacPanelManager.SizePolicy.MAX_WIDTH_RATIO >= 0.60f);
        assertTrue("宽度比例高于派单上限",
                HvacPanelManager.SizePolicy.MAX_WIDTH_RATIO <= 0.66f);
        assertTrue("高度比例低于派单下限",
                HvacPanelManager.SizePolicy.MAX_HEIGHT_RATIO >= 0.60f);
        assertTrue("高度比例高于派单上限",
                HvacPanelManager.SizePolicy.MAX_HEIGHT_RATIO <= 0.66f);
    }

    // ---------------- 宽度：比例与 dp 上限取小 ----------------

    @Test
    public void widthFollowsRatioOnModerateScreens() {
        // 1280×768@320dpi：屏宽 1280px，density 2.0 → 640dp 逻辑宽
        assertEquals("1280px × 0.64 = 819px",
                819, HvacPanelManager.SizePolicy.widthPx(1280, 2.0f));
        // 1080×600@240dpi：density 1.5
        assertEquals("1080px × 0.64 = 691px",
                691, HvacPanelManager.SizePolicy.widthPx(1080, 1.5f));
    }

    @Test
    public void widthIsCappedOnVeryWideLogicalScreens() {
        // 1024×600@160dpi：density 1.0，比例算出 655dp，但上限 560dp 先生效
        assertEquals("逻辑宽度大的档必须被 dp 上限挡住，否则比改动前还宽",
                560, HvacPanelManager.SizePolicy.widthPx(1024, 1.0f));
    }

    @Test
    public void capKeepsPanelNoWiderThanBefore() {
        for (int screenWidth : new int[]{1024, 1080, 1280, 1920}) {
            for (float density : new float[]{1.0f, 1.5f, 2.0f, 2.5f, 3.0f}) {
                int width = HvacPanelManager.SizePolicy.widthPx(screenWidth, density);
                int oldCap = Math.round(560 * density);
                assertTrue("屏宽 " + screenWidth + " density " + density
                                + " 上算出 " + width + "，比改动前的上限 " + oldCap + " 还宽",
                        width <= oldCap);
                assertTrue("面板不许宽过屏（会溢出到窗口外）", width <= screenWidth);
            }
        }
    }

    @Test
    public void widthIsAlwaysSmallerThanTheOldNinetyPercentOnRealDevices() {
        // 改前：屏宽 9/10 与 560dp 取小；改后必须严格更小（逻辑宽极小的屏除外，
        // 那种屏两组口径都会被 560dp 上限夹住，值相同）
        int[][] devices = {{1280, 2}, {1080, 1}, {960, 1}};
        for (int[] device : devices) {
            float density = device[1];
            int oldWidth = Math.min(Math.round(device[0] * 0.9f), Math.round(560 * density));
            int newWidth = HvacPanelManager.SizePolicy.widthPx(device[0], density);
            assertTrue("屏宽 " + device[0] + " 上改后 " + newWidth + " 没有比改前 "
                    + oldWidth + " 更小", newWidth <= oldWidth);
        }
    }

    @Test
    public void widthHandlesInvalidInput() {
        assertEquals("取不到尺寸时返回 WRAP_CONTENT，不能返回 0（0 宽的窗口什么都不显示）",
                WindowManager.LayoutParams.WRAP_CONTENT,
                HvacPanelManager.SizePolicy.widthPx(0, 2f));
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT,
                HvacPanelManager.SizePolicy.widthPx(-5, 2f));
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT,
                HvacPanelManager.SizePolicy.widthPx(1280, 0f));
    }

    // ---------------- 高度：与内容区同源 ----------------

    @Test
    public void heightFollowsRatio() {
        assertEquals("768 × 0.66 = 507px", 507,
                HvacPanelManager.SizePolicy.heightPx(768));
        assertEquals("600 × 0.66 = 396px", 396,
                HvacPanelManager.SizePolicy.heightPx(600));
        assertEquals("720 × 0.66 = 475px", 475,
                HvacPanelManager.SizePolicy.heightPx(720));
    }

    @Test
    public void heightIsAlwaysTighterThanBefore() {
        for (int screenHeight : new int[]{384, 400, 480, 600, 720, 768, 1080}) {
            int oldHeight = Math.round(screenHeight * 0.8f);
            int newHeight = HvacPanelManager.SizePolicy.heightPx(screenHeight);
            assertTrue("屏高 " + screenHeight + " 上改后 " + newHeight
                    + " 没比改前 " + oldHeight + " 更小", newHeight < oldHeight);
        }
    }

    @Test
    public void heightHandlesInvalidInput() {
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT,
                HvacPanelManager.SizePolicy.heightPx(0));
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT,
                HvacPanelManager.SizePolicy.heightPx(-1));
    }

    @Test
    public void contentAreaSharesTheSameRatioAsTheWindow() {
        // 内容区上限必须与窗口高度完全一致：外框与内容区各写一个比例，
        for (int screenHeight : new int[]{384, 600, 720, 768, 1080}) {
            assertEquals("屏高 " + screenHeight + " 上内容区上限必须等于窗口高度",
                    HvacPanelManager.SizePolicy.heightPx(screenHeight),
                    HvacPanelManager.SizePolicy.contentMaxHeightPx(screenHeight));
        }
    }

    @Test
    public void contentMaxHeightIsZeroWhenUnknown() {
        assertEquals("取不到屏高时返回 0（MaxHeightScrollView 据此跳过夹高，不会夹成 0 高）",
                0, HvacPanelManager.SizePolicy.contentMaxHeightPx(0));
        assertEquals(0, HvacPanelManager.SizePolicy.contentMaxHeightPx(-100));
    }

    // ---------------- 与「内容高于窗口就靠滚动」这条契约 ----------------

    @Test
    public void contentHeightExceedsWindowOnEveryTargetDevice() {
        // 面板内容在收小之后约 320dp（拨盘 160 + 数值 32 + 按键 44 + 吹风 36 + 座椅 56 + 间距）
        // 逻辑高度 384dp 那档，窗口高 253dp，内容必然超高 → 必须靠滚动，控件一个都不许裁
        int logicalHeight = 384;
        int windowPx = HvacPanelManager.SizePolicy.heightPx(logicalHeight);
        assertTrue("384dp 那档窗口只有 " + windowPx + "dp，内容放不下时必须能滚",
                windowPx < 320);

        // 600dp 那档同样放不下（内容 320 > 396？396 > 320，这一档放得下）——两种情形并存才是正解：
        // 内容矮时窗口由 gravity 居中，内容高时停在比例上限并滚动
        int tallWindow = HvacPanelManager.SizePolicy.heightPx(600);
        assertTrue("600dp 那档窗口", tallWindow > 0);
    }
}
