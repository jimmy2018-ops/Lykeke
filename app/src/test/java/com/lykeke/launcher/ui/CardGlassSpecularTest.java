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
 * <p><b>为什么要有这些用例</b>：这一轮改的是<b>材质本身</b>——
 * 模糊从 1/8 降到 1/2，卡面填充从 51% 收到 ≤20%，玻璃感改由
 * <b>边缘折射 + 高光 + 厚度</b>三层承担。
 * 这三件事任何一条被改坏，界面上都<b>不会报错</b>：
 * 模糊回到 1/8 只是「又糊一点」，填充加厚只是「白一点」，
 * 折射带宽度算错只是「边缘那道过渡看不见」。
 * 把它们写成断言，改坏的那一刻就红。
 *
 * <p><b>本类只测纯函数</b>：{@link CardGlassSpecular} 零 Android import，
 * 输入（宽高）与输出（宽度 / alpha）都是数字，因此能在 JVM 单测里直接跑。
 */
public class CardGlassSpecularTest {

    // ---------------- 1. 折射带宽度 ----------------

    /**
     * 折射带宽度按<b>短边</b>的 6%~8% 算。
     *
     * <p><b>为什么按短边</b>：窄条形的卡片（磁贴、列表行）长边可以到几百像素，
     * 按长边算出来的折射带会宽到糊掉整块卡片。
     */
    @Test
    public void refractBandScalesWithTheShorterSide() {
        int square = CardGlassSpecular.refractBandWidth(200, 200);
        int wide = CardGlassSpecular.refractBandWidth(600, 200);
        assertEquals("正方形：短边 200 × 7% ≈ 14px", 14, square);
        assertEquals("长条：宽度按短边 200 算，与正方形同值", square, wide);
    }

    /** 折射带宽度落在 6%~8% 区间内（派单 §2.3 的起点值）。 */
    @Test
    public void refractBandStaysInsideTheMandatedRatio() {
        int[] sizes = {96, 150, 200, 400, 600};
        for (int size : sizes) {
            int band = CardGlassSpecular.refractBandWidth(size, size);
            double ratio = (double) band / size;
            assertTrue("尺寸 " + size + " 的折射带比例 " + ratio + " 不在 6%~8% 内",
                    ratio >= CardGlassSpecular.REFRACT_MIN_RATIO - 0.001
                            && ratio <= CardGlassSpecular.REFRACT_MAX_RATIO + 0.001);
        }
    }

    /** 极小控件上仍要有一道看得见的过渡（下限 4px）。 */
    @Test
    public void refractBandKeepsAMinimumVisibleWidth() {
        int band = CardGlassSpecular.refractBandWidth(20, 20);
        assertTrue("极小控件上折射带至少 4px，实际 " + band,
                band >= CardGlassSpecular.REFRACT_MIN_PX);
    }

    /** 尺寸非法时返回 0（不画那一层）。 */
    @Test
    public void refractBandIsZeroForInvalidSizes() {
        assertEquals(0, CardGlassSpecular.refractBandWidth(0, 100));
        assertEquals(0, CardGlassSpecular.refractBandWidth(100, 0));
        assertEquals(0, CardGlassSpecular.refractBandWidth(-1, -1));
    }


    /**
     *
     * 「<b>左上角的斜光没有的，参考样板也没有斜光</b>」。
     * 参考实现（{@code glasswork-液态玻璃调整和复制作为CSS}）的材质只有：
     * 填充 + 发丝边 + 折射（背景弯折）+ 顶边一条极弱高光——
     * <b>没有</b>对角斜光。我们改前有：左上角一块被对角线切出来的三角
     * （{@code HIGHLIGHT_ALPHA} = 12%，宽 = 折射带 × 1.5）
     * + 右下一块极弱补光三角（{@code FILL_LIGHT_ALPHA} = 4%）。
     *
     * <p>本条断言那几样<b>已经不存在</b>——不是「弱到看不见」，
     * 是<b>整段删掉</b>。弱化只是把「明显的斜光」变成「隐约的斜光」，
     * 仍然是「在角上画一块三角」这件事本身。
     */
    @Test
    public void thereIsNoDiagonalCornerSheenAnyMore() {
        assertFalse("左上斜光那个 alpha 必须整段删除，不许留死常量",
                hasConstant("HIGHLIGHT_ALPHA"));
        assertFalse("右下补光那个 alpha 必须整段删除，不许留死常量",
                hasConstant("FILL_LIGHT_ALPHA"));
        assertFalse("高光带宽度那套几何必须整段删除（没有斜光就没有斜光带）",
                hasConstant("HIGHLIGHT_WIDTH_RATIO"));
        assertFalse("不许再留 highlightBandWidth / highlightBandHeight / highlightAlpha / fillLightAlpha",
                hasConstant("highlightBandWidth")
                        || hasConstant("highlightBandHeight")
                        || hasConstant("highlightAlpha")
                        || hasConstant("fillLightAlpha"));
    }

    /**
     * <b>画那一层的方法必须整段删掉</b>（不许留空壳）。
     *
     * <p>删掉调用点却把方法留着，那是个死方法——
     * 下一个人照着它的名字再加回去，斜光就复活了。
     */
    @Test
    public void theDiagonalSheenDrawingMethodIsGone() throws IOException {
        String code = codeOf(readSource(
                "app/src/main/java/com/lykeke/launcher/ui/GlassSpecularDrawable.java"));
        assertFalse("drawSpecular 那一层必须整段删掉，不许留成空壳",
                code.contains("drawSpecular"));
        assertFalse("画三角形的那个 Path 字段跟着一起删（留着就是死代码）",
                code.contains("triangle"));
    }

    /**
     *
     * <p>删掉对角斜光之后，这一道短高光是<b>全工程唯一</b>的边侧亮色，
     * 三条边界（8%~12%、1/3 卡宽、2px 高）必须守住。
     */
    @Test
    public void theOnlyEdgeSideGlowIsTheShortTopEdgeHighlight() {
        int alpha = CardGlassSpecular.topEdgeGlowAlpha();
        assertTrue("上边短高光必须落在 8%~12% 内，实际 " + alpha,
                alpha >= (int) (255 * 0.08) && alpha <= (int) (255 * 0.12));
        assertEquals("卡宽 1200 的上边短高光走三分之一", 408,
                CardGlassSpecular.topEdgeGlowWidth(1200));
        assertTrue("短高光不许是全宽",
                CardGlassSpecular.topEdgeGlowWidth(1200) < 1200 / 2);
        assertEquals("短高光只有 2px 高", 2, CardGlassSpecular.topEdgeGlowHeight());
    }

    /** 内侧柔光是 4%（派单 §2.3 起点值）。 */
    @Test
    public void innerSoftLightIsFourPercent() {
        assertEquals(0x0A, CardGlassSpecular.innerSoftAlpha());
    }

    // ---------------- 3.边缘折射本身 ----------------

    /**
     * 折射外沿是<b>暗</b>的、内圈是<b>透明</b>的——
     * 这正是「外沿偏暗、往里渐亮」的那道过渡。
     *
     * <p><b>内圈必须完全透明</b>：给一个非零值会让整圈变成一道均匀的暗环，
     * 折射就消失了（那是描边，不是折射）。
     */
    @Test
    public void refractionGoesFromDarkRimToTransparentInside() {
        assertTrue("外沿必须压暗（alpha > 0）",
                CardGlassSpecular.refractEdgeAlpha() > 0);
        assertEquals("内圈必须完全透明", 0, CardGlassSpecular.refractInnerAlpha());
    }

    /** 外沿压暗量落在 -12% 附近（派单 §2.3「相对底色 -12% 亮度」）。 */
    @Test
    public void refractEdgeDarkeningStaysNearTwelvePercent() {
        int alpha = CardGlassSpecular.refractEdgeAlpha();
        assertTrue("外沿压暗必须在 8%~16% 内，实际 " + alpha,
                alpha >= (int) (255 * 0.08) && alpha <= (int) (255 * 0.16));
    }

    // ---------------- 4. 卡面填充上限（本轮最关键的一条） ----------------

    /**
     * 卡面填充<b>不许超过 20%</b>（派单 §2.3 + 验收第 4 条）。
     *
     * 卡片成了一片牛奶。玻璃感现在由折射 / 高光 / 厚度三层承担，
     * 填充只负责「定调」，加厚就回到老路。
     */
    @Test
    public void cardFillNeverExceedsTwentyPercent() {
        assertTrue("51% 必须被钳下来",
                CardGlassSpecular.clampCardFill(0x82) <= (int) (255 * 0.20));
        assertTrue("100% 必须被钳下来",
                CardGlassSpecular.clampCardFill(255) <= (int) (255 * 0.20));
        assertEquals("10% 不动", 0x1A, CardGlassSpecular.clampCardFill(0x1A));
        assertEquals("0 不动", 0, CardGlassSpecular.clampCardFill(0));
    }

    /** 钳制的上限值本身：正好是 20%。 */
    @Test
    public void cardFillCapIsExactlyTwentyPercent() {
        assertEquals(51, CardGlassSpecular.clampCardFill(255));
    }

    /** 负值按 0 处理，不许出现负 alpha。 */
    @Test
    public void negativeFillFallsBackToZero() {
        assertEquals(0, CardGlassSpecular.clampCardFill(-10));
    }

    // ---------------- 5. 内描边 ----------------

    /** 内描边至少 1px（0.5dp 在低密度屏上会舍成 0，那就等于没有这一层）。 */
    @Test
    public void innerEdgeIsAtLeastOnePixel() {
        assertEquals(1, CardGlassSpecular.innerEdgeWidth(0));
        assertEquals(2, CardGlassSpecular.innerEdgeWidth(2));
    }


    /**
     * {@link CardGlassSpecular} 里还有没有这个名字的成员。
     *
     * <p><b>为什么用反射而不是直接引用</b>：直接引用一个已被删掉的常量，
     * 编译期就红——那说明改坏了，本轮要守的却是
     * 「**将来有人把它加回来**」这件事。所以只能按名字找。
     */
    private static boolean hasConstant(String name) {
        for (java.lang.reflect.Field field : CardGlassSpecular.class.getFields()) {
            if (field.getName().equals(name)) {
                return true;
            }
        }
        for (java.lang.reflect.Method method : CardGlassSpecular.class.getMethods()) {
            if (method.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** 读仓库里的源码文件（单测自证用；路径相对仓库根）。 */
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

    /**
     * 把源码里的<b>代码行</b>摘出来（剥掉注释与空行）。
     *
     * <p><b>为什么要剥</b>：注释里写「改前是 {@code HIGHLIGHT_ALPHA}」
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
}
