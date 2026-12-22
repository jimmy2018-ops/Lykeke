package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

/**
 *
 * <p><b>本类守的是哪几条</b>：
 * <ol>
 *   <li><b>阶梯单调</b>：MAIN &lt; NAV &lt; TOP &lt; DOCK（底与边各自单调）；</li>
 *   <li><b>Dock 比卡片沉</b>：DOCK 的底与边都<b>严格厚于</b> MAIN——
 *       这是本轮任务书里点名的那条「Dock 不能比卡片还透」；</li>
 *   <li><b>不引入彩色</b>：四个区的底与边都是<b>中性色</b>（R = G = B），
 *       区域化只改 alpha；</li>
 *   <li><b>颜色守纯黑白双档</b>：日间白玻璃配黑边，夜间黑玻璃配白边；</li>
 *   <li><b>两档同构</b>：日间与夜间的 alpha 阶梯<b>逐档相同</b>。</li>
 * </ol>
 *
 * <p><b>为什么这些断言要写死在测试里</b>：它们是<b>可被人改坏</b>的性质——
 * 有人把 Dock 的 alpha 调低一点、把卡片调厚一点，看着更协调，闸门就该拦下来。
 * 同样的性质还有一道 Python 闸门（{@code 仓库校验闸门}），
 * 两者互为备份：单测跑在 JVM 里（每次 build 都跑），脚本闸门还管得住
 * 「令牌值本身」与「规范文档里写的数值」。
 *
 * <p><b>分层</b>：纯 JVM 单测，只 import {@code org.junit} 与 {@code java.io}，
 * 不碰 Android 运行时。
 */
public class GlassAreaTest {

    /** 四个区域（顺序即阶梯顺序：MAIN 最薄，DOCK 最厚）。 */
    private static final int[] LADDER = {
            GlassArea.MAIN,
            GlassArea.NAV,
            GlassArea.TOP,
            GlassArea.DOCK,
    };

    // ---------------- 1. 阶梯单调 ----------------

    /**
     * 底与边的 alpha 必须<b>逐区单调递增</b>：MAIN &lt; NAV &lt; TOP &lt; DOCK。
     *
     * <p><b>为什么这条要这么严</b>：「区域化」的全部意义就是分层。
     * 一旦某一区不再比前一区厚，屏幕上就少了一层信息，
     * 而这种退化<b>肉眼看不出来</b>（两档都薄，只是不那么明显）——
     * 所以只能靠断言守。
     */
    @Test
    public void fillAndEdgeLaddersAreMonotonic() {
        for (int tier = 0; tier <= 1; tier++) {
            for (int i = 1; i < LADDER.length; i++) {
                int thinner = LADDER[i - 1];
                int thicker = LADDER[i];
                assertTrue("底 alpha 阶梯在 " + GlassArea.nameOf(thinner) + " → "
                                + GlassArea.nameOf(thicker) + " 这一步没有变厚（日/夜档 " + tier + "）",
                        GlassArea.fillAlpha(thicker, tier) > GlassArea.fillAlpha(thinner, tier));
                assertTrue("边 alpha 阶梯在 " + GlassArea.nameOf(thinner) + " → "
                                + GlassArea.nameOf(thicker) + " 这一步没有变厚（日/夜档 " + tier + "）",
                        GlassArea.edgeAlpha(thicker, tier) > GlassArea.edgeAlpha(thinner, tier));
            }
        }
    }

    /**
     * <b>Dock 必须比卡片沉</b>——本轮任务书点名的那一条。
     *
     * <p>改前 Dock 与桌面卡片共用同一支令牌（0x1A / 10%），于是 Dock 看着跟卡片
     * 一样「平」；要做出「主区 / 导航 / 顶栏 / 底栏各一档」的
     * 区域化质感做不出来。现在 DOCK 区比 MAIN 区厚。
     *
     * <p><b>判据取「严格大于」而不是「大于等于」</b>：相等就等于没分层。
     *
     * （{@link GlassArea#MAIN_MIN_FILL_ALPHA}~{@link GlassArea#MAX_FILL_ALPHA}），
     * 于是这条判据要落在「<b>DOCK 严格厚于 MAIN 的<b>上限</b></b>」上——
     * 常数关系仍然成立，与 MAIN 实际取到区间里的哪一档无关。
     */
    @Test
    public void dockIsStrictlyHeavierThanCards() {
        for (int tier = 0; tier <= 1; tier++) {
            assertTrue("Dock 的底必须严格比卡片厚（日/夜档 " + tier + "）："
                            + GlassArea.fillAlpha(GlassArea.DOCK, tier) + " vs "
                            + GlassArea.fillAlpha(GlassArea.MAIN, tier),
                    GlassArea.fillAlpha(GlassArea.DOCK, tier)
                            > GlassArea.fillAlpha(GlassArea.MAIN, tier));
            assertTrue("Dock 的边必须严格比卡片重（日/夜档 " + tier + "）："
                            + GlassArea.edgeAlpha(GlassArea.DOCK, tier) + " vs "
                            + GlassArea.edgeAlpha(GlassArea.MAIN, tier),
                    GlassArea.edgeAlpha(GlassArea.DOCK, tier)
                            > GlassArea.edgeAlpha(GlassArea.MAIN, tier));
        }
    }

    /**
     *
     * <p>MAIN 变成区间之后，「Dock 比卡片沉」这条不再是「两个常数比大小」，
     * 而是「<b>Dock 那一档 &gt; MAIN 能取到的每一个值</b>」——
     * 因此判据落在<b>区间上限</b>上（DOCK {@code 0x66} &gt; MAIN 上限 {@code 0x40}）。
     */
    @Test
    public void dockStaysHeavierThanEveryCardTier() {
        assertTrue("Dock 的上限（" + GlassArea.DOCK_MAX_FILL_ALPHA
                        + "）必须高于 MAIN 的上限（" + GlassArea.MAX_FILL_ALPHA + "）",
                GlassArea.DOCK_MAX_FILL_ALPHA > GlassArea.MAX_FILL_ALPHA);
        assertTrue("MAIN 的实际取值必须落在 Dock 之下",
                GlassArea.maxFillAlpha(GlassArea.MAIN) < GlassArea.maxFillAlpha(GlassArea.DOCK));
    }

    /**
     * Dock 的底<b>下限</b>比卡片一系的<b>上限</b>还高——
     * 于是「把卡片改厚到追平 Dock」这条路从根上堵死。
     *
     * <p><b>为什么单靠上一条不够</b>：上一条只比「当前值」。
     * 若有人日后把 MAIN 的上限也提到 0x40，两区仍然单调，但 Dock 就不比卡片沉了。
     * 这条断言盯的是<b>钳位边界</b>，与具体取值无关。
     */
    @Test
    public void dockFloorIsAboveTheCardCeiling() {
        assertTrue("Dock 的 alpha 上限（" + GlassArea.DOCK_MAX_FILL_ALPHA
                        + "）必须高于卡片一系的上限（" + GlassArea.MAX_FILL_ALPHA + "）",
                GlassArea.DOCK_MAX_FILL_ALPHA > GlassArea.MAX_FILL_ALPHA);
        assertTrue("卡片一系钳到上限后仍必须比 Dock 薄",
                GlassArea.maxFillAlpha(GlassArea.MAIN) < GlassArea.maxFillAlpha(GlassArea.DOCK));
    }

    // ---------------- 2. 卡片那档没有放松 ----------------

    /**
     * MAIN 区（卡片与主体）的底 alpha 仍然 <b>≤ 上限</b>，且 <b>≥ 下限</b>。
     *
     * 区域化<b>只允许加厚 Dock / 顶条 / 导航带</b>，
     * <b>不许顺手把卡片也加厚</b>——卡片是内容载体，底越厚越不挡内容。
     *
     * <b>按实测面亮度落在 10.2%~25.1% 的区间内</b>——
     * 上限不再是「不许放松的 10%」，而是「不许厚成实心板」的那一档；
     * <b>下限仍是 10.2%</b>，于是「壁纸够亮时卡片仍然很透」这条不变。
     */
    @Test
    public void cardZoneStaysInsideItsTierRange() {
        for (int tier = 0; tier <= 1; tier++) {
            assertTrue("卡片那一档不许超过上限 0x40（早期迭代）",
                    GlassArea.fillAlpha(GlassArea.MAIN, tier) <= GlassArea.MAX_FILL_ALPHA);
            assertTrue("卡片那一档不许低于下限 0x1A（用户早期迭代口径）",
                    GlassArea.fillAlpha(GlassArea.MAIN, tier)
                            >= GlassArea.MAIN_MIN_FILL_ALPHA);
        }
    }

    // ---------------- 3. 不引入彩色 ----------------

    /**
     * 四个区的底与边（含顶高光）都必须是<b>中性色</b>（R = G = B）。
     *
     * 区域化改的是<b>厚薄</b>，不是<b>色相</b>——
     * 任何一支玻璃令牌染上颜色，这条就红。
     */
    @Test
    public void everyGlassZoneStaysNeutral() throws IOException {
        for (int tier = 0; tier <= 1; tier++) {
            for (int area : LADDER) {
                assertNeutral("底", GlassArea.fillRes(area, tier), area, tier);
                assertNeutral("边", GlassArea.edgeRes(area, tier), area, tier);
            }
            assertNeutral("顶高光", GlassArea.sheenRes(tier), -1, tier);
        }
    }

    /** 一支令牌必须是中性色（R = G = B）。 */
    private void assertNeutral(String what, int colorRes, int area, int tier) throws IOException {
        int argb = SoftGlassSchemeRoleTest.argbOf(colorRes);
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        String where = area < 0 ? "顶高光" : GlassArea.nameOf(area);
        assertTrue(where + " 的" + what + "不是中性色（R=" + r + " G=" + g + " B=" + b
                + "，档 " + tier + "）——区域化只许改 alpha，不许引入彩色",
                r == g && g == b);
    }

    // ---------------- 4. 颜色守纯黑白双档 ----------------

    /**
     * 日间档：底<b>纯白</b>、边<b>纯黑</b>；夜间档：底<b>纯黑</b>、边<b>纯白</b>。
     *
     * <p><b>边与底的墨色是相反的</b>——这是近透明面上的正确画法：
     * 白玻璃在深色壁纸上靠<b>黑边</b>交代轮廓，黑玻璃在浅色壁纸上靠<b>白边</b>交代轮廓。
     */
    @Test
    public void dayIsWhiteGlassWithBlackEdgeAndNightIsTheMirror() throws IOException {
        for (int area : LADDER) {
            int dayFill = SoftGlassSchemeRoleTest.argbOf(GlassArea.fillRes(area, 0));
            int nightFill = SoftGlassSchemeRoleTest.argbOf(GlassArea.fillRes(area, 1));
            int dayEdge = SoftGlassSchemeRoleTest.argbOf(GlassArea.edgeRes(area, 0));
            int nightEdge = SoftGlassSchemeRoleTest.argbOf(GlassArea.edgeRes(area, 1));

            assertEquals(GlassArea.nameOf(area) + " 日间档的底必须是纯白",
                    0xFFFFFF, dayFill & 0xFFFFFF);
            assertEquals(GlassArea.nameOf(area) + " 夜间档的底必须是纯黑",
                    0x000000, nightFill & 0xFFFFFF);
            assertEquals(GlassArea.nameOf(area) + " 日间档的边必须是纯黑",
                    0x000000, dayEdge & 0xFFFFFF);
            assertEquals(GlassArea.nameOf(area) + " 夜间档的边必须是纯白",
                    0xFFFFFF, nightEdge & 0xFFFFFF);
        }
    }

    // ---------------- 5. 两档同构 ----------------

    /**
     * 日间档与夜间档的 alpha 阶梯<b>逐档相同</b>。
     *
     * <p>两档只差 RGB（白 / 黑），厚度结构完全一样——
     * 于是「切日夜档」时厚薄不变，用户不会觉得「夜里整块界面变厚了」。
     */
    @Test
    public void dayAndNightShareTheSameAlphaLadder() {
        for (int area : LADDER) {
            assertEquals(GlassArea.nameOf(area) + " 的底 alpha 两档应当相同",
                    GlassArea.fillAlpha(area, 0), GlassArea.fillAlpha(area, 1));
            assertEquals(GlassArea.nameOf(area) + " 的边 alpha 两档应当相同",
                    GlassArea.edgeAlpha(area, 0), GlassArea.edgeAlpha(area, 1));
        }
    }

    // ---------------- 6. 令牌与类里写的 alpha 必须一致 ----------------

    /**
     * 类里写的 alpha 必须与 {@code colors.xml} 里令牌自带的 alpha <b>一字不差</b>。
     *
     * <p><b>为什么这条必要</b>：{@link GlassArea#fillAlphaOfToken} 与
     * {@code colors.xml} 是同一件事的<b>两份</b>写法——类里一份（给单测与钳位用），
     * 资源里一份（给运行时用）。两份必然会分叉，
     * 于是「类里说 Dock 0x40、实际画出来是 0x33」这种事<b>不会报错</b>，
     * 只会悄悄让 Dock 又变得跟卡片一样平。
     * 这条断言把两份钉在一起。
     */
    @Test
    public void classConstantsMatchTheTokensInColorsXml() throws IOException {
        for (int tier = 0; tier <= 1; tier++) {
            for (int area : LADDER) {
                int tokenAlpha = (SoftGlassSchemeRoleTest.argbOf(GlassArea.fillRes(area, tier)) >>> 24) & 0xFF;
                assertEquals(GlassArea.nameOf(area) + " 的底 alpha：类里写的与 colors.xml 里的令牌不一致",
                        GlassArea.fillAlphaOfToken(area, tier), tokenAlpha);
            }
        }
    }

    // ---------------- 7. 区域常量本身 ----------------

    /**
     * 四个区域常量必须是<b>四个不同的值</b>。
     *
     * <p>两个区共用一个常量 = 两个区画成同一档 = 区域化白做。
     */
    @Test
    public void zoneConstantsAreDistinct() {
        assertNotEquals(GlassArea.MAIN, GlassArea.NAV);
        assertNotEquals(GlassArea.MAIN, GlassArea.TOP);
        assertNotEquals(GlassArea.MAIN, GlassArea.DOCK);
        assertNotEquals(GlassArea.NAV, GlassArea.TOP);
        assertNotEquals(GlassArea.NAV, GlassArea.DOCK);
        assertNotEquals(GlassArea.TOP, GlassArea.DOCK);
    }

    /**
     * 未判定的档（{@code -1}）按<b>日间</b>算——与 {@code SoftGlassScheme} 同一口径。
     */
    @Test
    public void undecidedTierFallsBackToDay() {
        assertTrue(GlassArea.night(-1) == false);
        assertEquals(GlassArea.fillRes(GlassArea.DOCK, 0), GlassArea.fillRes(GlassArea.DOCK, -1));
        assertEquals(GlassArea.edgeRes(GlassArea.DOCK, 0), GlassArea.edgeRes(GlassArea.DOCK, -1));
    }

    /**
     * 钳位真的在起作用：<b>钳位后的 alpha 不许超过该区的上限</b>，
     * 而各区的上限本身也守着「不许厚成实色带」。
     *
     * NAV / TOP / DOCK 三档跟着抬（0x4D / 0x59 / 0x66），
     * 于是「MAIN &lt; NAV &lt; TOP &lt; DOCK」这条阶梯仍然成立。
     */
    @Test
    public void fillAlphaIsClampedToTheZoneCeiling() {
        for (int tier = 0; tier <= 1; tier++) {
            for (int area : LADDER) {
                assertTrue(GlassArea.nameOf(area) + " 的底 alpha 超出了该区上限",
                        GlassArea.fillAlpha(area, tier) <= GlassArea.maxFillAlpha(area));
            }
        }
        assertTrue("卡片一系的钳位不得高于 25.1%",
                GlassArea.maxFillAlpha(GlassArea.MAIN) <= 0x40);
        assertTrue("Dock 的钳位不得高于 40%",
                GlassArea.maxFillAlpha(GlassArea.DOCK) <= 0x66);
    }
}
