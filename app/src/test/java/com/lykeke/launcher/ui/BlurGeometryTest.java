package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>为什么要有这些用例</b>：模糊的<b>档位</b>与<b>内存预算</b>是两条硬约束
 * （派单 §2.1）——倍数选错要么糊得没有信息、要么白算一次；内存超了会在老车机上
 * 直接把堆打爆。这两件事都是纯数值，放进 JVM 单测逐例钉住，
 * 改坏的那一刻就红，不必每次起模拟器。
 *
 * 「把壁纸花纹化开」——那等于<b>用模糊表达玻璃感</b>，结果卡片糊成一片白雾，
 * 底下的车完全看不见。用户原话：「液态玻璃质感是玻璃质感，不是模糊噢」。
 * 现在玻璃感由<b>边缘折射 + 高光 + 厚度</b>三层承担，
 * 模糊退回到它本来的职责——<b>只去掉噪点</b>。
 *
 * 实测把「等效高斯 σ」与 MIT 参考实现放在同一把尺子上比，
 * 量到单靠降采样只有参考的 <b>0.42 倍</b>（1.17 px vs 2.81 px）——
 * 卡内几乎还是原来的锐度。补两遍盒式模糊后是 2.74 px（<b>0.97 倍</b>），
 * 落在参考那一档上。降采样倍数<b>不动</b>（仍是 1/2）。
 *
 * <p><b>目标车机</b>：1080×600 / 1024×600 / 1280×768，逻辑密度 160dpi。
 * 默认档 1/2 在这些尺寸上都该可用，且缓存位图用 ARGB_8888 就够（≤4MB）。
 */
public class BlurGeometryTest {

    /** 4MB 的字节数。 */
    private static final long MB4 = 4L * 1024L * 1024L;

    // ---------------- 1. 默认档（1/2）：目标车机的三种尺寸 ----------------

    /** 1280×768 按 1/2 → 640×384，ARGB_8888 3.9MB，可接受。 */
    @Test
    public void defaultTierPlans1280x768() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1280, 768, BlurGeometry.DEFAULT_TIER);
        assertEquals("档位应是 1/2", 2, plan.tier);
        assertEquals("1280/2 = 640", 640, plan.downW);
        assertEquals("768/2 = 384", 384, plan.downH);
        assertTrue("1280×768 的 ARGB_8888 是 3.9MB，在 4MB 预算内", plan.argb8888);
        assertEquals("缓存位图字节数", 1280L * 768L * 4L, plan.bytes);
        assertTrue("这个档位可用", plan.acceptable);
    }

    /** 1024×600 按 1/2 → 512×300。 */
    @Test
    public void defaultTierPlans1024x600() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1024, 600, BlurGeometry.DEFAULT_TIER);
        assertEquals(512, plan.downW);
        assertEquals(300, plan.downH);
        assertTrue(plan.acceptable);
    }

    /** 1080×600 按 1/2 → 540×300。 */
    @Test
    public void defaultTierPlans1080x600() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1080, 600, BlurGeometry.DEFAULT_TIER);
        assertEquals(540, plan.downW);
        assertEquals(300, plan.downH);
        assertTrue(plan.acceptable);
    }

    /**
     *
     * 实测（{@code 仓库校验闸门}）把各种候选做法换算到
     * <b>等效高斯 σ</b> 这个同一尺度上比：
     *
     * <table border="1">
     *   <caption>参考实现 = CSS {@code blur(2px × --u=1.40625)} ⇒ σ = 2.81 px</caption>
     *   <tr><th>做法</th><th>等效 σ</th><th>与参考之比</th></tr>
     *   <tr><td>降采样 1/2（现状）</td><td>1.17 px</td><td>0.42 倍</td></tr>
     *   <tr><td>降采样 1/4</td><td>2.16 px</td><td>0.77 倍</td></tr>
     *   <tr><td>降采样 1/4 + 盒式模糊 1 遍</td><td>4.10 px</td><td>1.46 倍（过头）</td></tr>
     *   <tr><td><b>降采样 1/2 + 盒式模糊 2 遍</b></td><td><b>2.74 px</b></td><td><b>0.97 倍</b></td></tr>
     * </table>
     *
     * <p>所以模糊强度改由<b>小图上的盒式模糊</b>补足，
     * 降采样倍数保持 1/2——中间图更大，盒式模糊的扫描代价虽高一些，
     * 但仍在老车机扛得住的范围里（640×460 的整数数组，两遍）。
     */
    @Test
    public void defaultTierIsTwoNotEight() {
        assertEquals("默认降采样倍数仍是 1/2（模糊强度由小图盒式模糊补足）",
                2, BlurGeometry.DEFAULT_TIER);
        assertTrue("默认档不许回到 1/8（那是早期迭代白雾的那一档）",
                BlurGeometry.DEFAULT_TIER <= 2);
    }

    /**
     *
     * <p><b>为什么这条要钉死</b>：一遍是参考的 0.74 倍（仍偏弱），
     * 两遍是 0.97 倍（正中参考那一档），三遍是 1.17 倍（比参考更糊，
     */
    @Test
    public void boxBlurPassesIsTwo() {
        assertEquals("小图盒式模糊必须是 2 遍（等效 σ 落在参考的 0.97 倍）",
                2, BlurGeometry.BLUR_BOX_PASSES);
    }

    // ---------------- 2. 其它档位 ----------------

    /** 档位 4：降采样尺寸是 1/4。 */
    @Test
    public void tierFourDownsamplesToQuarter() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1280, 768, 4);
        assertEquals(320, plan.downW);
        assertEquals(192, plan.downH);
        assertTrue(plan.acceptable);
    }

    /** 档位 16（历史上限）：1280×768 → 80×48，仍够糊且不丢信息。 */
    @Test
    public void tierSixteenIsStillAcceptable() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1280, 768, 16);
        assertEquals(80, plan.downW);
        assertEquals(48, plan.downH);
        assertTrue(plan.acceptable);
    }

    /** 档位过大（64）：降采样后只剩 20×12，低于每边 24 像素的下限 → 不可接受。 */
    @Test
    public void tierTooLargeIsNotAcceptable() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1280, 768, 64);
        assertEquals(20, plan.downW);
        assertEquals(12, plan.downH);
        assertFalse("降采样后太小，糊成一块没有信息的色块", plan.acceptable);
    }

    /**
     *
     * <p>允许的档位越宽，就越容易有人把倍数调回 8 那一档——
     * 那正是白雾的来源。上限收窄到 4，这条路就堵死了。
     */
    @Test
    public void maxTierIsNarrowedToFour() {
        assertEquals("最大档位收窄到 4", 4, BlurGeometry.MAX_TIER);
    }

    // ---------------- 3. 内存预算 ----------------

    /**
     * 大屏（1920×1080）：ARGB_8888 是 8.3MB 超预算 → 退 RGB_565（4.1MB）。
     * 565 仍在 4MB 内，所以这个尺寸还能做模糊，只是色深降一档。
     */
    @Test
    public void largeScreenFallsBackToRgb565() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(1920, 1080, BlurGeometry.DEFAULT_TIER);
        assertFalse("ARGB_8888 超 4MB，必须退 565", plan.argb8888);
        assertEquals(1920L * 1080L * 2L, plan.bytes);
        assertTrue(plan.acceptable);
    }

    /**
     * 更大的屏（2048×1080）：连 RGB_565（4.2MB）都超预算 → 这台机器不做模糊。
     */
    @Test
    public void oversizedScreenIsNotAcceptable() {
        BlurGeometry.BlurPlan plan = BlurGeometry.plan(2048, 1080, BlurGeometry.DEFAULT_TIER);
        assertFalse(plan.argb8888);
        assertFalse("连 565 都超 4MB，落回不模糊", plan.acceptable);
    }

    /** ARGB_8888 的取舍：1280×768 在预算内，2048×1080 不在。 */
    @Test
    public void useArgb8888Decision() {
        assertTrue(BlurGeometry.useArgb8888(1280, 768));
        assertFalse(BlurGeometry.useArgb8888(2048, 1080));
        assertEquals(1280L * 768L * 4L, BlurGeometry.argbBytes(1280, 768));
        assertEquals(1280L * 768L * 2L, BlurGeometry.rgb565Bytes(1280, 768));
    }

    // ---------------- 4. 自动选档 ----------------

    /** 正常尺寸：自动选默认档 1/2。 */
    @Test
    public void resolveTierPicksTwoForNormalSizes() {
        assertEquals(2, BlurGeometry.resolveTier(1280, 768));
        assertEquals(2, BlurGeometry.resolveTier(1024, 600));
        assertEquals(2, BlurGeometry.resolveTier(1080, 600));
    }

    /**
     * 特别小的屏（60×60）：1/2 降到 30×30（≥24，仍可用）。
     */
    @Test
    public void resolveTierFallsBackOnTinyScreens() {
        assertEquals("极小屏降到 1/2 仍够用", 2, BlurGeometry.resolveTier(60, 60));
    }

    /**
     * 中等偏小的屏（180×100）：1/2 降到 90×50，可用 → 仍是 2。
     */
    @Test
    public void resolveTierStaysAtTwoForSmallScreens() {
        assertEquals(2, BlurGeometry.resolveTier(180, 100));
    }

    // ---------------- 5. 「要不要算这一次」的入口判据 ----------------

    /** 图片态 + 尺寸达标 → 要算。 */
    @Test
    public void shouldBlurAcceptsImageKindWithUsableSize() {
        assertTrue(BlurGeometry.shouldBlur(1280, 768, true));
    }

    /** 非图片态（视频 / 动态壁纸）→ 不算，落回既有的不模糊方案。 */
    @Test
    public void shouldBlurRejectsNonImageKind() {
        assertFalse(BlurGeometry.shouldBlur(1280, 768, false));
    }

    /** 没有可用位图（尺寸非法）→ 不算。 */
    @Test
    public void shouldBlurRejectsInvalidSize() {
        assertFalse(BlurGeometry.shouldBlur(0, 768, true));
        assertFalse(BlurGeometry.shouldBlur(-1, -1, true));
    }

    /** 预算常量的自证：4MB 与派单口径一致。 */
    @Test
    public void budgetConstantMatchesTheMandate() {
        assertEquals("内存增量上限必须是 4MB", MB4, BlurGeometry.MAX_BLUR_BYTES);
    }
}
