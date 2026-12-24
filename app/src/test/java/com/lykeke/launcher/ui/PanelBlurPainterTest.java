package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>守四件事：<b>半径只有一个值</b>（20px 写死在 {@code PanelBlurPainter}，
 * 不许另立 {@code dimens} 条目）；<b>失败一律返回 null 不崩</b>（null 图、已回收、
 * 尺寸为 0、能力不可用，都要走降级而不是抛）；<b>能力判定只认注入的布尔</b>
 * （不写死 true、不看 SDK 版本）；<b>分层</b>（不 import {@code domain} / {@code data} /
 * {@code net}，反过来由 {@code PagePanelStyle} 注入判定）。
 *
 * <p>JVM 上 {@code Bitmap} / {@code RenderScript} 都是空桩，所以这里只断言
 * 「失败路径恒定、纯函数可算」这些确定性质；真实模糊能力由模拟器实测 V8~V12 覆盖。
 */
public class PanelBlurPainterTest {

    private static final String PAINTER =
            "app/src/main/java/com/lykeke/launcher/ui/PanelBlurPainter.java";

    @After
    public void tearDown() {
        PanelBlurPainter.bindAvailability(null);   // 静态注入不许漏到别的测试
    }

    // ---------------- 半径 ----------------

    @Test
    public void radiusIsFixedAt20Px() {
        assertEquals("派单硬约束：半径固定 20px", 20, PanelBlurPainter.radiusPx());
        assertEquals("常量与取数入口必须一致", PanelBlurPainter.BLUR_RADIUS_PX,
                PanelBlurPainter.radiusPx());
    }

    @Test
    public void radiusIsNotDeclaredAsADimension() throws Exception {
        String dimens = read("app/src/main/res/values/dimens.xml");
        assertFalse("不许新增任何 dimens 条目承载半径（零新增 dimens 是硬约束）",
                dimens.contains("blur") || dimens.contains("panel_blur"));
        String painter = read(PAINTER);
        assertFalse("半径不许从资源里读：那样就有第二个真相",
                painter.contains("R.dimen.blur") || painter.contains("R.dimen.panel_blur"));
    }

    // ---------------- 失败路径：一律 null，不崩 ----------------

    @Test
    public void blurOfNullReturnsNull() {
        PanelBlurPainter.bindAvailability(always(true));
        assertNull("null 图必须返回 null", PanelBlurPainter.blur(null, 20));
        assertNull("半径非法也不许崩", PanelBlurPainter.blur(null, -1));
        assertNull(PanelBlurPainter.blur(null, 0));
    }

    @Test
    public void blurWithNoCapabilityReturnsNullInsteadOfThrowing() {
        PanelBlurPainter.bindAvailability(always(false));
        assertNull("能力不可用时返回 null，上层降级为半透明面板",
                PanelBlurPainter.blur(null, PanelBlurPainter.radiusPx()));
        assertFalse("注入了不可用的判定就必须如实回答", PanelBlurPainter.canBlur());
    }

    @Test
    public void canBlurFollowsTheInjectedAvailability() {
        PanelBlurPainter.bindAvailability(always(true));
        assertTrue(PanelBlurPainter.canBlur());
        PanelBlurPainter.bindAvailability(always(false));
        assertFalse(PanelBlurPainter.canBlur());
    }

    @Test
    public void unboundAvailabilityFallsBackToTheCapabilityGate() {
        PanelBlurPainter.bindAvailability(null);
        // 回落口径：JVM 上 CapabilityGate.getInstance() 读到的 SDK_INT 是测试桩（0），
        // 两个背景模糊档都不可用，所以这里必须是 false。真机上（API 19+）会是 true，
        // 那正是「没进设置页也要能上背景模糊」所必需的回落。
        assertEquals("回落到能力门，而不是恒 false 或恒 true",
                PagePanelStyle.blurAvailable(), PanelBlurPainter.canBlur());
    }

    @Test
    public void fallbackKeepsTheInjectedVerdictWhenPresent() {
        PanelBlurPainter.bindAvailability(always(true));
        assertTrue("注入 true 时不受能力门回落影响", PanelBlurPainter.canBlur());
    }

    // ---------------- 纯函数：降采样尺寸 ----------------

    @Test
    public void smallImagesKeepTheirSize() {
        int[] size = PanelBlurPainter.blurTargetSize(200, 100);
        assertEquals(200, size[0]);
        assertEquals(100, size[1]);
        assertEquals("刚好等于上限时不再缩", PanelBlurPainter.MAX_EDGE_PX,
                PanelBlurPainter.blurTargetSize(PanelBlurPainter.MAX_EDGE_PX, 1)[0]);
    }

    @Test
    public void largeImagesAreScaledDownProportionally() {
        int[] size = PanelBlurPainter.blurTargetSize(1024, 600);
        assertEquals("长边缩到 MAX_EDGE_PX", PanelBlurPainter.MAX_EDGE_PX,
                Math.max(size[0], size[1]));
        assertEquals("宽高比保持不变：1024×600 → 512×300", 512, size[0]);
        assertEquals(300, size[1]);
    }

    @Test
    public void illegalSizesDegradeToZeroInsteadOfThrowing() {
        assertArrayEqualsInts(new int[]{0, 0}, PanelBlurPainter.blurTargetSize(0, 600));
        assertArrayEqualsInts(new int[]{0, 0}, PanelBlurPainter.blurTargetSize(-5, 600));
        assertArrayEqualsInts(new int[]{0, 0}, PanelBlurPainter.blurTargetSize(1024, 0));
    }

    @Test
    public void veryLongImagesNeverCollapseToZero() {
        int[] size = PanelBlurPainter.blurTargetSize(4096, 1);
        assertEquals(PanelBlurPainter.MAX_EDGE_PX, size[0]);
        assertEquals("极扁的图也不能缩成 0 像素高", true, size[1] >= 1);
    }

    // ---------------- 能力门与注入 ----------------

    /**
     * 能力判定只认注入的布尔：注入 false 时 {@code canBlur()} 必须是 false，
     * 哪怕真实设备上 {@code FEATURE_BLUR_SCRIPT} 恒可用。
     */
    @Test
    public void availabilityIsTheOnlySourceOfTruth() {
        PanelBlurPainter.bindAvailability(always(true));
        assertTrue(PanelBlurPainter.canBlur());
        PanelBlurPainter.bindAvailability(always(false));
        assertFalse("注入的判定翻转后必须立刻跟着翻", PanelBlurPainter.canBlur());
    }

    /**
     * 没注入判定时回落到能力门；回落的结果必须是能力门给的，不许恒 true。
     *
     * <p>防的是两个方向的错：写成 {@code return true}（谎报可用），
     * 或写成 {@code return false}（开着开关也没效果）。
     */
    @Test
    public void neverHardCodesTheBlurVerdict() {
        PanelBlurPainter.bindAvailability(null);
        assertEquals(PagePanelStyle.blurAvailable(), PanelBlurPainter.canBlur());
    }

    // ---------------- 分层与 RenderScript 收口 ----------------

    @Test
    public void painterDoesNotImportDomainDataOrNet() throws Exception {
        String painter = read(PAINTER);
        for (String forbidden : new String[]{"import com.lykeke.launcher.domain.",
                "import com.lykeke.launcher.data.", "import com.lykeke.launcher.net."}) {
            assertFalse("画笔不许 import " + forbidden, painter.contains(forbidden));
        }
    }

    @Test
    public void renderScriptOnlyAppearsInThePainter() throws Exception {
        File dir = file("app/src/main/java/com/lykeke/launcher/ui");
        File[] files = dir.listFiles();
        assertNotNull(files);
        for (File java : files) {
            if (!java.getName().endsWith(".java") || java.getName().equals("PanelBlurPainter.java")) {
                continue;
            }
            String code = new String(Files.readAllBytes(java.toPath()), Charset.forName("UTF-8"));
            assertFalse("RenderScript 只许出现在 PanelBlurPainter：" + java.getName(),
                    code.contains("android.renderscript"));
        }
    }

    @Test
    public void renderScriptInitializationIsGuardedByTryCatch() throws Exception {
        String painter = read(PAINTER);
        assertTrue("RenderScript 必须在 try/catch 里建",
                painter.contains("try {") && painter.contains("catch (Throwable"));
        assertTrue("失败要返回 null，由上层降级", painter.contains("return null;"));
        assertTrue("驱动缺失时要有日志证据，方便真机排查", painter.contains("AppLog.w"));
    }

    @Test
    public void painterDoesNotBranchOnSdkVersion() throws Exception {
        String painter = read(PAINTER);
        assertFalse("不许写死版本分支，能力判定一律走注入的判定",
                painter.contains("SDK_INT") || painter.contains("Build.VERSION"));
    }

    // ---------------- 能力门口径（与 PagePanelStyle 同一口径） ----------------

    @Test
    public void capabilityGateOffersAtLeastOneBlurPathFromApi19Up() {
        for (int sdk = 19; sdk <= 34; sdk++) {
            CapabilityGate gate = CapabilityGate.forTest(sdk);
            assertTrue("API " + sdk + " 上一条模糊路径都没有，等于功能凭空消失",
                    PagePanelStyle.blurAvailable(gate));
        }
    }

    @Test
    public void blurIsUnavailableBelowTheRenderScriptFloor() {
        assertFalse("API 17 以下两条路都不通", PagePanelStyle.blurAvailable(
                CapabilityGate.forTest(16)));
        assertTrue("API 17 起 RenderScript 可用", PagePanelStyle.blurAvailable(
                CapabilityGate.forTest(17)));
    }

    @Test
    public void nullGateIsReportedAsUnavailable() {
        assertFalse(PagePanelStyle.blurAvailable((ICapabilityGate) null));
    }

    // ---------------- 工具 ----------------

    private static PanelBlurPainter.Availability always(final boolean value) {
        return new PanelBlurPainter.Availability() {
            @Override
            public boolean canBlur() {
                return value;
            }
        };
    }

    private static void assertArrayEqualsInts(int[] expected, int[] actual) {
        assertEquals("长度", expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("第 " + i + " 项", expected[i], actual[i]);
        }
    }

    private static String read(String relativePath) throws Exception {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.exists()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.exists()) {
            return fromModule;
        }
        fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        return direct;
    }
}
