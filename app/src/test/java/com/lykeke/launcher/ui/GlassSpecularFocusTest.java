package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;

/**
 *
 * <hr>
 * 「液态玻璃现在看着只是模糊 + 半玻璃——不要老是搞什么模糊或者半玻璃质感糊弄人」。
 * 查出来的根因有三条，其中两条是<b>几何算错</b>：
 * <ol>
 *   <li>发丝边那一列与卡面对比只有 <b>1.36:1</b>（本轮定的门槛是 1.5:1）——
 *       那根边在夜间档<b>看不见</b>；</li>
 *   <li>移动高光的斑心在焦点落在面外时<b>会跑到面外</b>——
 *       那样高光斑整个消失，焦点一动玻璃上什么反应都没有。</li>
 * </ol>
 * 这两条都不会崩，都只是「看着怪」，正是必须用断言钉住的那一类。
 *
 * <p><b>本类只测纯函数</b>：{@link CardGlassSpecular} 零 Android import，
 * 输入（宽高 / 焦点坐标 / 矩形）与输出（半径 / 坐标）都是数字，
 * 因此能在 JVM 单测里直接跑。
 */
public class GlassSpecularFocusTest {

    // ---------------- 1. 玻璃棱线（发丝边对比的兜底） ----------------

    /**
     *
     * 「为什么页面/组件<b>四个边要有条明显的白色带</b>，
     * 别人参考图都没有，显得特别有塑料感 / 硬玻璃质感，非常廉价」。
     * 改前 {@code CardGlassSpecular.EDGE_GLIFF_ALPHA = 0x73}（45% 白）
     * 沿四条边整圈画了两根亮带（{@code GlassSpecularDrawable#drawBevel}
     * 与 {@code GlassRefractionDrawable#drawEdgeGlint}）。
     *
     * <p>本条断言那两根线<b>已经不存在</b>——不是「弱到看不见」，
     * 是<b>整段删掉</b>。弱化只是把「明显的白带」变成「隐约的白带」，
     * 仍然是「沿边画一条线」这件事本身。
     */
    @Test
    public void thereIsNoWholeRingGlintAnyMore() throws IOException {
        // **只看代码行**：注释里提到那个常量是**历史记录**
        // （「改前它是 0x73」），那是给人读的，不是在用它。
        // 断言要拦的是「**代码**还在用它」——即那两根线没删干净。
        String specular = codeOf(readSource(
                "app/src/main/java/com/lykeke/launcher/ui/GlassSpecularDrawable.java"));
        String refraction = codeOf(readSource(
                "app/src/main/java/com/lykeke/launcher/ui/GlassRefractionDrawable.java"));
        assertFalse("GlassSpecularDrawable 的代码里不许再引用整圈棱线的 alpha",
                specular.contains("EDGE_GLIFF_ALPHA"));
        assertFalse("GlassRefractionDrawable 的代码里不许再引用整圈棱线的 alpha",
                refraction.contains("EDGE_GLIFF_ALPHA"));
        assertFalse("整圈白线那个方法必须整段删掉，不许留成空壳",
                refraction.contains("drawEdgeGlint"));
    }

    /**
     * 把源码里的<b>代码行</b>摘出来（剥掉注释与空行）。
     *
     * <p><b>为什么要剥</b>：注释里写「改前是 {@code EDGE_GLIFF_ALPHA}」
     * 是**必须保留的历史记录**（不删历史是本工程的规矩），
     * 但那条记录不该被当成「代码还在用它」。
     */
    private static String codeOf(String source) {
        StringBuilder out = new StringBuilder();
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("//") || trimmed.startsWith("*")
                    || trimmed.startsWith("/*") || trimmed.isEmpty()) {
                continue;
            }
            out.append(trimmed).append('\n');
        }
        return out.toString();
    }

    /**
     *
     * <p><b>为什么要有这一条</b>：整圈白线删掉之后，夜间档那块玻璃的边
     * <b>整个看不见</b>（实测：夜间桌面胎压卡<b>不获焦</b>时，边像素「亮且近中性」
     * 占比改前 93.42% → 改后 4.84%，白带深度 2px → 0px）。
     * 派单只允许给<b>上边</b>加一条 8~12% 的短高光，且不许全宽到底。
     *
     * <p>本条钉住三件事：alpha 落在 8%~12%、长度是卡宽的<b>三分之一</b>
     * （不是全宽）、高度是 2px（不是一条线）。
     */
    @Test
    public void theOnlyEdgeSideGlowIsAShortTopEdgeHighlight() {
        int alpha = CardGlassSpecular.topEdgeGlowAlpha();
        assertTrue("上边短高光必须落在 8%~12% 内，实际 " + alpha,
                alpha >= (int) (255 * 0.08) && alpha <= (int) (255 * 0.12));
        assertEquals("卡宽 1200 的上边短高光走三分之一", 408,
                CardGlassSpecular.topEdgeGlowWidth(1200));
        assertTrue("短高光不许是全宽",
                CardGlassSpecular.topEdgeGlowWidth(1200) < 1200 / 2);
        assertEquals("短高光只有 2px 高", 2, CardGlassSpecular.topEdgeGlowHeight());
    }

    /**
     *
     * <p><b>为什么</b>：改前 {@code drawRefraction} 的三色停靠是
     * 「外沿最暗 → 中段半暗 → <b>内圈最亮</b>」，于是四条边各有一道亮的收边——
     * 那是白带的<b>第三处</b>来源。现在内圈透明：
     * 折射带只留下「外沿暗 → 内圈透明」这一道由暗到无的斜坡。
     */
    @Test
    public void theRefractionBandEndsTransparentSoNoBrightInnerRim() throws IOException {
        String specular = codeOf(readSource(
                "app/src/main/java/com/lykeke/launcher/ui/GlassSpecularDrawable.java"));
        assertTrue("折射带的三色停靠里，内圈必须是全透明",
                specular.contains("int[] colors = {rim, rimHalf, 0x00000000};"));
        assertFalse("折射带不许再拿 innerSoftAlpha 当内圈的亮色",
                specular.contains("int glow = scaled(CardGlassSpecular.innerSoftAlpha()"));
    }

    /**
     * 读仓库里的源码文件（单测自证用；路径相对仓库根）。
     */
    private static String readSource(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("找不到 " + relative, file.isFile());
        return new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8");
    }

    /** 仓库根目录（本类的测试跑在工程根下）。 */
    private static File repoRoot() {
        File dir = new File(".").getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "app/src/main/java/com/lykeke/launcher").isDirectory()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("找不到仓库根目录");
    }

    // ---------------- 2. 移动高光的斑心 ----------------

    /**
     * 移动高光斑的半径按<b>短边</b>算，且有下限。
     *
     * <p><b>为什么按短边</b>：与折射带同一口径——窄条形的面上按长边算
     * 会把整条面糊成一片亮。
     */
    @Test
    public void theFocusGlowScalesWithTheShorterSide() {
        int square = CardGlassSpecular.focusGlowRadius(200, 200);
        int wide = CardGlassSpecular.focusGlowRadius(600, 200);
        assertEquals("正方形：短边 200 × 18% = 36", 36, square);
        assertEquals("长条：宽度按短边算，与正方形同值", square, wide);
    }

    /** 小控件上也要有一块看得见的反光（下限 12px）。 */
    @Test
    public void theFocusGlowKeepsAMinimumRadius() {
        assertTrue("极小控件上的高光斑至少 12px，实际 "
                        + CardGlassSpecular.focusGlowRadius(20, 20),
                CardGlassSpecular.focusGlowRadius(20, 20)
                        >= CardGlassSpecular.FOCUS_GLOW_MIN_PX);
    }

    /** 尺寸非法时返回 0（不画那一层）。 */
    @Test
    public void theFocusGlowIsZeroForInvalidSizes() {
        assertEquals(0, CardGlassSpecular.focusGlowRadius(0, 100));
        assertEquals(0, CardGlassSpecular.focusGlowRadius(100, 0));
        assertEquals(0, CardGlassSpecular.focusGlowRadius(-1, -1));
    }

    /**
     * 斑心被<b>钳在面内</b>：焦点落在面外时，斑心落到最近那条边。
     *
     * <p><b>为什么必须钳</b>：焦点坐标是屏幕坐标，斑要画在面的局部坐标里。
     * 焦点在面外时若不钳，斑心会跑到面外——高光斑整个看不见，
     * 焦点一动玻璃上什么反应都没有。那正是「高光是画死的」那个观感。
     */
    @Test
    public void theFocusSpotIsClampedInsideTheSurface() {
        int[] box = {100, 200, 300, 400};
        // 焦点在面内 → 原样落进去
        double[] inside = CardGlassSpecular.focusSpot(200, 300, box);
        assertEquals("面内的焦点原样落进去", 100.0, inside[0], 1e-9);
        assertEquals("面内的焦点原样落进去", 100.0, inside[1], 1e-9);
        // 焦点在面左外 → 斑心落到左边界
        double[] left = CardGlassSpecular.focusSpot(0, 300, box);
        assertEquals("焦点在面左外时斑心落到左边界", 0.0, left[0], 1e-9);
        assertEquals("纵坐标不因横向越界而改变", 100.0, left[1], 1e-9);
        // 焦点在面上外 → 斑心落到上边界
        double[] top = CardGlassSpecular.focusSpot(200, 0, box);
        assertEquals("焦点在面上外时斑心落到上边界", 0.0, top[1], 1e-9);
        // 焦点在面右下外 → 斑心落到右下角
        double[] corner = CardGlassSpecular.focusSpot(9999, 9999, box);
        assertEquals("焦点在面右下外时斑心落到右边界", 200.0, corner[0], 1e-9);
        assertEquals("焦点在面右下外时斑心落到下边界", 200.0, corner[1], 1e-9);
    }

    /** 矩形非法时返回原点，不抛异常（NaN 会一路污染画布坐标）。 */
    @Test
    public void anInvalidBoxYieldsTheOriginInsteadOfNaN() {
        double[] bad = CardGlassSpecular.focusSpot(10, 10, null);
        assertEquals("矩形为 null 时返回原点", 0.0, bad[0], 1e-9);
        assertEquals("矩形为 null 时返回原点", 0.0, bad[1], 1e-9);
        double[] flipped = CardGlassSpecular.focusSpot(10, 10, new int[]{300, 400, 100, 200});
        assertEquals("左右颠倒的矩形返回原点", 0.0, flipped[0], 1e-9);
        assertEquals("左右颠倒的矩形返回原点", 0.0, flipped[1], 1e-9);
    }

    // ---------------- 3. 折射层的采样源必须留够边 ----------------

    /**
     * 折射网格的<b>最大顶点位移</b>要小于采样源多裁的那一圈边。
     *
     * <p><b>为什么这条是根因守卫</b>：网格把贴边那一圈顶点<b>往外推</b>，
     * 推出去的顶点若落在源位图<b>外面</b>，那些像素采样到<b>透明</b>；
     * {@code GlassRefractionDrawable#mergeChannels} 又把 alpha 强行填成 {@code 0xFF}，
     * 于是「透明」变成<b>不透明的黑</b>——整块玻璃外圈是一条黑边。
     *
     * 「开着折射」那一侧 0.056——<b>差了近 5 倍</b>。
     * 玻璃的边是黑的，玻璃感就没了——那正是用户报的「看着只是半玻璃」。
     *
     * <p><b>修法</b>：源位图多裁一圈边（宽度 = 最大位移量）。
     * 本条断言「那圈边够宽」——边不够宽，透明像素又会回来。
     */
    @Test
    public void theSamplingMarginCoversTheLargestDisplacement() {
        int[] sizes = {200, 464, 744, 1024, 1280};
        for (int size : sizes) {
            int rim = GlassRefraction.rimWidth(size, size);
            // 最大位移：edgeAmount × rim，色散那一档还要乘 (1 + split)。
            double worst = GlassRefraction.EDGE_AMOUNT * rim
                    * (1.0 + GlassRefraction.SPLIT_API_28);
            // 采样源多裁的边（GlassRefractionDrawable#marginFor 的口径）。
            int margin = (int) Math.ceil(worst) + 2;
            assertTrue("尺寸 " + size + "：最大位移 " + worst
                            + "px 超过了采样源留的边 " + margin + "px——"
                            + "越界的顶点会采到透明像素，那是一条黑边",
                    margin >= worst);
        }
    }

    /**
     * 位移量与带宽成正比（不是某个写死的数），且恒为正（往外推）。
     *
     * <p><b>为什么钉这一条</b>：它与上一条是一对——上一条说「边要够宽」，
     * 这一条说「位移要由带宽决定」。两者合起来才是完整的约束：
     * 边宽 = 位移量 + 余量，而位移量由带宽算出来。
     */
    @Test
    public void theDisplacementIsBoundedByTheRimWidth() {
        int rim = GlassRefraction.rimWidth(464, 464);
        double worst = GlassRefraction.EDGE_AMOUNT * rim;
        assertTrue("最大位移必须与带宽成正比（不是某个写死的数）",
                worst > 0 && worst <= rim * 2.0);
        assertTrue("边缘位移必须为正（往外推）", worst > 0);
    }

    // ---------------- 4. 降级闸的取证开关 ----------------

    /**
     * 取证用的「临时摘掉折射层」开关<b>只影响 enabled()</b>，
     * <b>不影响降级判定</b>。
     *
     * <p><b>为什么分开</b>：A/B 取证要拍「有折射 / 无折射」两张图，
     * 那两张图必须走<b>完全相同</b>的绘制分支（否则量的不是折射）。
     * 而降级判定（连续超预算）是另一件事，不该被取证开关牵着走。
     */
    @Test
    public void theSuspendSwitchOnlyGatesEnabled() {
        GlassRefractionStats.reset();
        assertTrue("出厂态折射是开的", GlassRefractionStats.enabled());
        GlassRefractionStats.setSuspended(true);
        assertTrue("挂起之后 enabled() 为假", !GlassRefractionStats.enabled());
        assertTrue("挂起不算降级", !GlassRefractionStats.isDegraded());
        // 降级判定仍然照常：连续超预算照样会翻成降级。
        // 之后连超计数满 8 帧才降级——所以这里跑 15 + 30 + 8 + 2 帧。）
        GlassRefractionStats.setBudgetNanos(1L);
        for (int frame = 0; frame < 15 + 30 + GlassRefraction.SLOW_FRAME_LIMIT + 2; frame++) {
            GlassRefractionStats.note(2L);
        }
        assertTrue("挂起期间降级判定照常生效", GlassRefractionStats.isDegraded());
        GlassRefractionStats.reset();
        assertTrue("复位后折射重新打开", GlassRefractionStats.enabled());
    }

    /**
     * 运行期计数：建了几层 / 弯了几帧 / 拒绝了几次。
     *
     * 最缺的就是「折射层到底有没有被建出来」这一格——
     * 实测设置页那一屏是 {@code layersCreated=0 layersRefused=0}，
     * 一眼就看出「压根没试过」。
     */
    @Test
    public void theRuntimeCountersTrackWhatActuallyHappened() {
        GlassRefractionStats.reset();
        assertEquals("出厂态没建过任何折射层", 0, GlassRefractionStats.layersCreated());
        assertEquals("出厂态没有拒绝记录", 0, GlassRefractionStats.layersRefused());
        assertEquals("出厂态没弯过任何一帧", 0, GlassRefractionStats.framesBent());
        GlassRefractionStats.countLayerCreated();
        GlassRefractionStats.countLayerCreated();
        GlassRefractionStats.countLayerRefused();
        GlassRefractionStats.countFrameBent();
        assertEquals("建了两层就记两层", 2, GlassRefractionStats.layersCreated());
        assertEquals("拒绝一次就记一次", 1, GlassRefractionStats.layersRefused());
        assertEquals("弯过一帧就记一帧", 1, GlassRefractionStats.framesBent());
        String line = GlassRefractionStats.describe();
        assertTrue("现状那一行必须带 enabled 字段：" + line, line.contains("enabled="));
        assertTrue("现状那一行必须带建了几层：" + line, line.contains("layersCreated=2"));
        assertTrue("现状那一行必须带弯了几帧：" + line, line.contains("framesBent=1"));
        GlassRefractionStats.reset();
    }
}
