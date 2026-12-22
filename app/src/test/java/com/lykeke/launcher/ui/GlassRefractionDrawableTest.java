package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>为什么要有这些用例</b>：这一轮把玻璃的「边缘折射」从<b>渐变模拟</b>
 * 换成了<b>真位移采样</b>（{@link GlassRefraction} + {@link GlassRefractionDrawable}）。
 * 出错的后果与上一轮完全不同：
 * <ul>
 *   <li>{@code circleMap} 写反 → 位移集中在<b>内部</b>、贴边归零，
 *       玻璃边缘反而成了「完全没被弯折的平板」，比渐变模拟更糟；</li>
 *   <li>位移方向号写反 → 背景被<b>往外拉</b>而不是往内压，边缘出现拉伸撕裂；</li>
 *   <li>色散方向写反（红用的倍率比蓝小）→ 边缘彩色镶边的方向与真实玻璃相反，
 *       人眼立刻能看出「不对」但说不出哪里不对；</li>
 *   <li>降级闸门失效 → 老车机上真折射每帧都跑，卡到不能开，
 *       而界面上<b>不会报任何错</b>。</li>
 * </ul>
 * 这四种都不会崩，都只是「看着怪」或「卡」——正是必须用断言钉住的那一类。
 *
 * <p><b>本类只测纯函数与纯状态</b>：{@link GlassRefraction} 零 Android import，
 * {@link GlassRefractionStats} 只持四个标量，因此全部能在 JVM 里跑。
 */
public class GlassRefractionDrawableTest {

    /**
     *
     * <p><b>为什么在测试里重写这个数</b>：预热期是
     * {@code GlassRefractionStats} 里的<b>私有</b>常量（那层不许持有任何可外泄的状态，
     * 见 {@link #theDegradeGateHoldsNoBookkeepingState}）。
     * 这里按<b>同一口径</b>重写一份，用途只有一个：让用例能把
     * 「预热期内」与「预热期后」这两段明确分开。
     *
     * <p><b>两边必须一致</b>：改了一边忘了另一边，用例就会变成假绿。
     * 为此 {@link #theWarmupLengthMatchesTheProductionConstant()}
     * 断言两边逐字相同——那是这条常量唯一的真源检查。
     */
    private static final int WARMUP_FRAMES = 15;

    /**
     *
     * <p><b>构成</b>：预热期 {@link #WARMUP_FRAMES} 帧
     * + 连超计数攒满 {@link GlassRefraction#SLOW_FRAME_LIMIT} 帧。
     *
     * 有好几条用例的循环上限是照旧写的（只按 8 帧算），
     * 结果新判据下「永远走不到降级」——
     * 用例变红看着像代码坏了，实际是<b>用例的上限没跟着判据走</b>。
     * 写成一条常量之后，「要降级就跑够这么多帧」这件事只有一处定义。
     */
    private static final int FRAMES_TO_DEGRADE =
            WARMUP_FRAMES + GlassRefraction.SLOW_FRAME_LIMIT + 2;

    /** 预热期长度必须与生产代码一致（唯一真源检查）。 */
    @Test
    public void theWarmupLengthMatchesTheProductionConstant() throws java.io.IOException {
        String code = new String(java.nio.file.Files.readAllBytes(new java.io.File(
                repoRoot(), "app/src/main/java/com/lykeke/launcher/ui/GlassRefractionStats.java")
                .toPath()), java.nio.charset.Charset.forName("UTF-8"));
        assertTrue("预热期长度必须与生产代码一致："
                        + "测试里写的是 " + WARMUP_FRAMES
                        + "，生产代码里必须也是 " + WARMUP_FRAMES
                        + "（否则用例会变成假绿）",
                code.contains("WARMUP_FRAMES = " + WARMUP_FRAMES));
    }

    /** 仓库根目录（从当前工作目录往上找 {@code settings.gradle}）。 */
    private static java.io.File repoRoot() {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new java.io.File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new java.io.File(".").getAbsoluteFile();
    }

    // --------------------------------------------------------- 1. circleMap 的边界值

    /**
     * {@code circleMap} 的三个关键点：带内沿取 0、边界取 1、中间取 0.134。
     *
     * <p><b>为什么钉这三条</b>：这条曲线是「玻璃厚度切面」的数学形状——
     * 贴边斜率无穷大、往里迅速趋零。带内沿必须是 <b>0</b>（再往里一点都不动），
     * 边界必须是 <b>1</b>（贴边位移最大）。任一端错了，位移分布就整个反了。
     */
    @Test
    public void circleMapHitsItsThreePinningPoints() {
        assertEquals("带内沿（x = 0）必须一点不动", 0.0, GlassRefraction.circleMap(0.0), 1e-12);
        assertEquals("边界（x = 1）必须取满", 1.0, GlassRefraction.circleMap(1.0), 1e-12);
        assertEquals("中点 x = 0.5：1 − √0.75 ≈ 0.13397",
                1.0 - Math.sqrt(0.75), GlassRefraction.circleMap(0.5), 1e-9);
    }

    /** 入参越界要钳住，不许返回 NaN 或负数（调用方会拿它乘像素）。 */
    @Test
    public void circleMapClampsOutOfRangeInput() {
        assertEquals(0.0, GlassRefraction.circleMap(-3.0), 1e-12);
        assertEquals(1.0, GlassRefraction.circleMap(4.0), 1e-12);
        assertEquals(1.0, GlassRefraction.circleMap(Double.MAX_VALUE), 1e-12);
    }

    /** 曲线必须单调不减：往里走越多，系数只能越大。 */
    @Test
    public void circleMapIsMonotonic() {
        double previous = -1.0;
        for (int step = 0; step <= 20; step++) {
            double value = GlassRefraction.circleMap(step / 20.0);
            assertTrue("x = " + step / 20.0 + " 处 circleMap 回落了：" + value + " < " + previous,
                    value >= previous - 1e-12);
            previous = value;
        }
    }

    // --------------------------------------------------------- 2. 位移量的单调性

    /**
     * 位移量从贴边到带内沿<b>单调递减</b>，且带内沿为 0。
     *
     * <p>这条就是「折射」与「整块平移」的分界线：若位移量在带内不衰减，
     * 整块背景会被均匀挪走一个距离，边缘既没有压缩感、中间还跟着歪。
     */
    @Test
    public void displacementFallsOffWithDepth() {
        double rim = 20.0;
        double previous = Double.MAX_VALUE;
        for (int step = 0; step <= 20; step++) {
            double depth = step / 20.0;
            double signedDistance = -depth * rim;
            double amount = GlassRefraction.displacement(signedDistance, rim,
                    GlassRefraction.EDGE_AMOUNT);
            assertTrue("深度 " + depth + " 处位移量反而变大了：" + amount + " > " + previous,
                    amount <= previous + 1e-9);
            previous = amount;
        }
        assertEquals("带内沿（深度 1）必须归零，否则整块都会被挪动",
                0.0, GlassRefraction.displacement(-rim, rim, GlassRefraction.EDGE_AMOUNT), 1e-12);
    }

    /**
     * 贴边的位移量 = {@code edgeAmount × rim}（离散边界值，派单给定）。
     *
     * 但贴边处 {@code depth = 0} ⇒ {@code 1 ^ 2.6 = 1}，
     * 所以这条<b>边界值不变</b>——它仍然是 {@code edgeAmount × rim}。
     */
    @Test
    public void displacementAtTheBoundaryEqualsEdgeAmountTimesRim() {
        double rim = 20.0;
        double amount = GlassRefraction.displacement(0.0, rim, GlassRefraction.EDGE_AMOUNT);
        assertEquals(GlassRefraction.EDGE_AMOUNT * rim, amount, 1e-9);
    }

    /**
     *
     * <p>改前那条曲线是 {@code circleMap(1 − depth)}
     * （{@code circleMap(x) = 1 − √(1 − x²)}）——
     * depth 0.1 处它只有 0.564，参考实现那条 {@code (1 − depth) ^ power} 是 0.760
     * （实测 RMS 差 0.0957，见 {@code 仓库校验闸门}）。
     * 本轮换成参考那条曲线之后，depth 0.1 处的值必须<b>高于</b>改前。
     *
     * 改前写的 {@code 1.0 - Math.sqrt(1.0 - 0.9 * 0.9)} 是
     * {@code circleMap(0.9)}——那是<b>深度 0.1 处的曲线值</b>，
     * 而改前那条曲线真正用到的是 {@code circleMap(1 − depth)}，
     * 在 depth 0.1 处等于 {@code circleMap(0.9)}，<b>数值恰好相同</b>——
     * 也就是说那句话描述的是改前的<b>系数</b>，
     * 而这条用例比的是<b>位移量</b>，两者不是一回事。
     * 现在改成直接对 {@code circleMap(1 − depth)} 逐点比，不再靠碰巧相等的点。
     */
    @Test
    public void theRimBendIsStrongerThanBeforeTheReferenceAlignment() {
        double rim = 56.0;
        double signedDistance = -0.1 * rim;
        double amount = GlassRefraction.displacement(signedDistance, rim,
                GlassRefraction.EDGE_AMOUNT);
        // 改前那条曲线在同一个深度上的系数：circleMap(1 − depth)
        double oldCoefficient = GlassRefraction.circleMap(1.0 - 0.1);
        double oldAmount = GlassRefraction.EDGE_AMOUNT * rim * oldCoefficient;
        assertEquals("改前那条曲线的系数必须是 circleMap(1 − depth) = 0.564",
                1.0 - Math.sqrt(1.0 - 0.81), oldCoefficient, 1e-9);
        assertTrue("depth 0.1 处的位移 " + amount + " 必须强于改前的 " + oldAmount,
                amount > oldAmount);
        assertEquals("改成参考那条曲线之后，depth 0.1 处的系数必须就是 0.9^2.6",
                Math.pow(0.9, GlassRefraction.FALLOFF_POWER),
                GlassRefraction.falloff(0.1), 1e-9);
        // depth 0.1 处：参考 0.760 − 改前 0.564 = 0.196
        assertEquals("depth 0.1 处两条曲线的差必须是 0.196",
                0.196, Math.pow(0.9, GlassRefraction.FALLOFF_POWER) - oldCoefficient, 1e-3);
    }

    /** 带外（SDF 为正）与带内深处都<b>一点不动</b>——那样只有贴边一圈被弯折。 */
    @Test
    public void pointsOutsideTheRimNeverMove() {
        double rim = 20.0;
        assertEquals(0.0, GlassRefraction.displacement(-rim * 2, rim,
                GlassRefraction.EDGE_AMOUNT), 1e-12);
        assertEquals(0.0, GlassRefraction.displacement(5.0, rim,
                GlassRefraction.EDGE_AMOUNT), 1e-12);
    }

    /** 参数非法时返回 0，不返回 NaN（NaN 会一路污染顶点数组，整块画不出来）。 */
    @Test
    public void illegalParametersDegradeToZeroInsteadOfNaN() {
        assertEquals(0.0, GlassRefraction.displacement(0.0, 0.0,
                GlassRefraction.EDGE_AMOUNT), 1e-12);
        assertEquals(0.0, GlassRefraction.displacement(0.0, 20.0, 0.0), 1e-12);
        assertEquals(0.0, GlassRefraction.rimWidth(0, 100), 1e-12);
        assertEquals(0.0, GlassRefraction.rimWidth(-5, -5), 1e-12);
    }

    // --------------------------------------------------------- 3. 色散方向

    /**
     * 色散系数对称地分在 1 的两侧，且三档<b>都有</b>色散。
     *
     * <p><b>为什么红必须弯得多</b>：参考实现（Apache-2.0 上游）写死的是
     * {@code c.r = ... (1.0 + split)}、{@code c.b = ... (1.0 - split)}。
     * 与之保持一致，否则我们的虹彩方向与同类实现正好相反。
     *
     * <p>这里<b>不</b>直接断言 {@code 1.0 + split > 1.0}（那是算术，测不出任何东西）：
     * 断言的是「三个系数被算出来之后，红的那份顶点确实伸得更远」——
     * 见 {@link #theThreeChannelsProduceDifferentVertexArrays}。
     * 本条只钉住倍率本身<b>对称地分在 1 的两侧</b>。
     *
     * （参考实现 MIT {@code glasswork} 的 {@code lens.js:36} 默认值）——
     * 改前那两档<b>根本没有色散</b>，液态玻璃的标志性特征整站都没有。
     */
    @Test
    public void theDispersionSplitsSymmetricallyAroundOne() {
        double split = GlassRefraction.SPLIT_API_28;
        double red = 1.0 + split;
        double green = 1.0;
        double blue = 1.0 - split;
        assertEquals("红与蓝必须对称地分在绿的两侧", red - green, green - blue, 1e-12);
        assertTrue("红必须比绿弯得多", red > green);
        assertTrue("蓝必须比绿弯得少", blue < green);
        assertEquals("API 19 档必须有色散（早期迭代补齐）", 0.15,
                GlassRefraction.SPLIT_API_19, 1e-12);
        assertEquals("API 22 档也必须有色散（早期迭代补齐）", 0.15,
                GlassRefraction.SPLIT_API_22, 1e-12);
        assertEquals("三档的色散都取参考实现的 0.15", 0.15,
                GlassRefraction.SPLIT_API_28, 1e-12);
    }

    /**
     * 三个通道的顶点数组<b>确实不同</b>，且红的那份比绿的那份伸得更远。
     *
     * <p>这才是色散在几何上的真凭据：若三者逐字节相同，说明系数没生效，
     * 界面上就是一个通道画三遍（白花两次网格绘制，观感一点没变）。
     *
     * <p><b>取样点必须落在「真的会动」的顶点上</b>：网格的<b>四个包围盒角</b>
     * 其实落在圆角矩形<b>外面</b>（圆角把那个方角切掉了），SDF 为正、位移为 0，
     * 拿它比三个通道会得到「全相等」的假结论。这里取左边中点——它正好在边界上。
     */
    @Test
    public void theThreeChannelsProduceDifferentVertexArrays() {
        int cols = 4;
        int rows = 4;
        int width = 120;
        int height = 80;
        int rim = GlassRefraction.rimWidth(width, height);
        float[] offsets = new float[(cols + 1) * (rows + 1) * 2];
        GlassRefraction.fillOffsets(offsets, cols, rows, width, height, 12f, rim);
        float[] red = new float[offsets.length];
        float[] green = new float[offsets.length];
        float[] blue = new float[offsets.length];
        double split = GlassRefraction.SPLIT_API_28;
        GlassRefraction.buildVertices(red, offsets, cols, rows, 0f, 0f, width, height, 1 + split);
        GlassRefraction.buildVertices(green, offsets, cols, rows, 0f, 0f, width, height, 1.0);
        GlassRefraction.buildVertices(blue, offsets, cols, rows, 0f, 0f, width, height, 1 - split);

        // 左边中点：col 0、row rows/2 —— 落在边界上，位移最大
        int edgeMid = ((rows / 2) * (cols + 1)) * 2;
        assertTrue("探针取巧了：左边中点的位移必须是真实的（" + offsets[edgeMid] + "）",
                Math.abs(offsets[edgeMid]) > 0.5);
        assertNotEquals("红通道与绿通道必须不同（否则色散没生效）", red[edgeMid], green[edgeMid]);
        assertNotEquals("蓝通道与绿通道必须不同", blue[edgeMid], green[edgeMid]);
        assertTrue("红通道在左边那条边上必须伸得更远（x 更小）", red[edgeMid] < green[edgeMid]);
        assertTrue("蓝通道必须比绿通道更靠近原位", blue[edgeMid] > green[edgeMid]);
    }

    // --------------------------------------------------------- 4. 网格与分档

    /**
     * 网格密度与色散按档给，且档数与目标车机数<b>一一对应</b>。
     *
     * <p>四类车机只有三个系统版本（19 / 22 / 28），所以只有三档；
     * 26 / 27 这两个「没有机器命中」的版本按 22 档处理，不单独造一档。
     *
     * （带宽加宽到 56 px 之后，8×8 的网格一格 111 px，位移被插值抹平）；
     * 色散由 0 / 0 / 0.12 统一到 <b>0.15</b>
     * （参考实现 MIT {@code glasswork} 的 {@code lens.js:36} 默认值）。
     */
    @Test
    public void tiersFollowTheTargetHardware() {
        assertEquals("API 19（CS11）网格 24", 24, GlassRefraction.gridFor(19));
        assertEquals("API 19 的色散是参考的 0.15", 0.15,
                GlassRefraction.splitFor(19), 1e-12);
        assertEquals("API 21 仍走 19 档（中间版本不另开档）", 24,
                GlassRefraction.gridFor(21));
        assertEquals("API 22（E01）网格 32", 32, GlassRefraction.gridFor(22));
        assertEquals("API 22 的色散也是 0.15", 0.15,
                GlassRefraction.splitFor(22), 1e-12);
        assertEquals("本项目没有 26~27 的机型，按 22 档处理——网格 32", 32,
                GlassRefraction.gridFor(26));
        assertEquals("本项目没有 26~27 的机型，按 22 档处理而不是凭空造一档——色散 0.15",
                0.15, GlassRefraction.splitFor(26), 1e-12);
        assertEquals("API 27 与 26 同档（两者都不是目标车机）", 0.15,
                GlassRefraction.splitFor(27), 1e-12);
        assertEquals("API 28（E03 / 820A）网格 40", 40, GlassRefraction.gridFor(28));
        assertEquals("API 28 色散 0.15", 0.15, GlassRefraction.splitFor(28), 1e-12);
    }

    /** 分档只升不降：更高的系统版本不许退回更小的网格。 */
    @Test
    public void gridNeverShrinksAsTheSystemGetsNewer() {
        int previous = 0;
        for (int sdk = 19; sdk <= 34; sdk++) {
            int grid = GlassRefraction.gridFor(sdk);
            assertTrue("API " + sdk + " 的网格 " + grid + " 比更低版本的 " + previous + " 还小",
                    grid >= previous);
            previous = grid;
        }
    }

    /**
     * 网格还要按「折射带至少占一格」加格，否则窄卡片上整条带子落在一个格子里、
     * 位移被线性插值抹平成一道斜坡（与渐变模拟没区别）。
     */
    @Test
    public void theMeshAlsoHonoursTheRimWidth() {
        int rim = GlassRefraction.rimWidth(600, 200);
        int cols = GlassRefraction.meshColumns(600, rim, GlassRefraction.GRID_API_19);
        assertTrue("宽度 600 的卡片、带宽 " + rim + "，列数 " + cols + " 太少，带子会被抹平",
                cols * rim >= 600);
        assertTrue("列数不许超过上限 " + GlassRefraction.GRID_CAP,
                cols <= GlassRefraction.GRID_CAP);
    }

    /**
     *
     * <p><b>为什么是 3 格</b>：网格是<b>线性插值</b>的——
     * 一条带子若只落在<b>一格</b>里，那一格里的位移量是<b>线性</b>过渡的，
     * 边缘读出来就是<b>一道斜坡</b>，不是弯折。
     * 改前是「至少 1 格」，而带宽加宽到 56 px 之后，
     * 890 px 宽的源上 8×8 的网格一格就有 111 px，
     * 远小于 {@code edge × rim} 的理论值，就是这个原因。
     */
    @Test
    public void theRimSpansAtLeastThreeMeshCells() {
        int sourceWidth = 890;
        int rim = GlassRefraction.rimWidth(744, 464);
        int cols = GlassRefraction.meshColumns(sourceWidth, rim, GlassRefraction.GRID_API_19);
        assertTrue("源宽 " + sourceWidth + " 的卡、带宽 " + rim
                        + "、列数 " + cols + " → 带宽只占 "
                        + (rim / (sourceWidth / cols)) + " 格，太粗会把弯折插值抹平（门槛 ≥3 格）",
                rim / (sourceWidth / cols) >= GlassRefraction.RIM_CELLS);
    }

    /**
     * 网格上限必须<b>放得下「带宽占一格」这条规则</b>。
     *
     * 需要 38 列才能让带子占满一格——上限把规则压死，折射带又退回一道斜坡。
     * 上限与带宽规则必须相容，否则规则等于没写。
     */
    @Test
    public void theGridCapNeverDefeatsTheRimRule() {
        int[] widths = {320, 600, 1024, 1280};
        for (int width : widths) {
            int rim = GlassRefraction.rimWidth(width, width / 3);
            int cols = GlassRefraction.meshColumns(width, rim, GlassRefraction.GRID_API_28);
            assertTrue("宽 " + width + " / 带宽 " + rim + " 需要 " + (width / rim)
                            + " 列才让带子占满一格，实际只给了 " + cols
                            + "（上限 " + GlassRefraction.GRID_CAP + " 把它们压死了）",
                    cols >= Math.min(width / rim, GlassRefraction.GRID_CAP));
        }
    }

    /**
     * 折射带宽按「短边 ÷ 3.5 与 56 px 取小」，并有 6px 下限。
     *
     * {@code playground.js:812}）同一条公式——
     * {@code rim = max(4, min(40 CSS px × unit, min(w, h) / 3.5))}，
     * 我们的 {@code RIM_MAX_PX = 56} 就是 {@code 40 × 1.40625} 取整。
     */
    @Test
    public void rimWidthFollowsTheShorterSideWithAFloor() {
        assertEquals("短边 200 → 200/3.5 = 57 → 取 56（上限）", 56,
                GlassRefraction.rimWidth(600, 200));
        assertEquals("小控件上取下限 6px", GlassRefraction.RIM_MIN_PX,
                GlassRefraction.rimWidth(20, 20));
        assertEquals(GlassRefraction.rimWidth(600, 200), GlassRefraction.rimWidth(200, 600));
    }

    /**
     *
     * <p>改前是「短边 × 8%」：短边 464 的胎压卡只有 37 px，
     * 参考那张 478×277 的面板是 56 px——我们只有它的 <b>66%</b>。
     * 那圈被弯折的带宽不够，厚玻璃的边缘就看不出弯折。
     */
    @Test
    public void theRimIsAsWideAsTheReferenceGets() {
        int rim = GlassRefraction.rimWidth(744, 464);
        assertEquals("短边 464 的卡片（桌面胎压卡）带宽必须到 56 px", 56, rim);
        assertTrue("带宽不得超过参考的 56 px 上限", rim <= GlassRefraction.RIM_MAX_PX);
        // 小面自动收窄：短边 73 的那条只拿到 73/3.5 = 21 px。
        assertEquals("短边 73 的窄面带宽收到 21 px", 21, GlassRefraction.rimWidth(619, 73));
    }

    // --------------------------------------------------------- 5. 降级闸门

    /** 出厂态：开启、预算 16ms、无超帧记录。 */
    @Test
    public void freshStatsAreEnabledWithinBudget() {
        GlassRefractionStats.reset();
        assertTrue("用户要求四类车机全开，出厂必须开启", GlassRefractionStats.enabled());
        assertEquals(GlassRefraction.FRAME_BUDGET_NANOS, GlassRefractionStats.budgetNanos());
        assertEquals(0, GlassRefractionStats.slowStreak());
    }

    /** 单帧没超预算：一次都不降级。 */
    @Test
    public void withinBudgetNeverDegrades() {
        GlassRefractionStats.reset();
        for (int frame = 0; frame < 1000; frame++) {
            assertFalse(GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS / 2));
        }
        assertTrue(GlassRefractionStats.enabled());
    }

    /**
     * 连续超预算 {@link GlassRefraction#SLOW_FRAME_LIMIT} 帧才降级，
     * 且<b>只报一次</b>「刚刚降级」（日志不能每帧刷）。
     *
     * <b>只记样本、不投票</b>（见 {@code aColdStartRebuildSpikeNeverDegrades}），
     * 降级判定从预热期结束之后才开始数。
     */
    @Test
    public void continuousSlowFramesDegradeExactlyOnce() {
        GlassRefractionStats.reset();
        // 预热期：15 帧，一帧都不许投票。
        for (int frame = 0; frame < WARMUP_FRAMES; frame++) {
            assertFalse("预热期第 " + frame + " 帧不许降级",
                    GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS + 1));
        }
        // 预热期之后：每帧都超预算 → 中位数/p90 都超 → 连超计数涨。
        boolean degraded = false;
        for (int frame = 0; frame < FRAMES_TO_DEGRADE; frame++) {
            degraded = GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS + 1);
            if (degraded) {
                break;
            }
        }
        assertTrue("连超满 " + GlassRefraction.SLOW_FRAME_LIMIT + " 帧必须翻成降级", degraded);
        assertEquals("降级那一刻连超计数应当正好是上限",
                GlassRefraction.SLOW_FRAME_LIMIT, GlassRefractionStats.slowStreak());
        assertFalse("降级后恒走渐变模拟", GlassRefractionStats.enabled());
        assertFalse("已经降级之后不再重复报",
                GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS + 1));
    }

    /**
     *
     * <p><b>实测复现的现象</b>：装机冷启动进桌面后，logcat 里
     * {@code degraded: drawing plain (un-bent) backdrop from now on} 出现 <b>4 次</b>，
     * 而同一时刻的分布是
     * {@code GLASSFRAME samples=33 p50=64us p90=171us p99=176542us max=176542us budget=16000us}
     * ——<b>p90 只有预算的 1.1%</b>，机器明明扛得住，折射却被永久关死了。
     *
     * <p><b>根因</b>：改前预热期按「连续 8 帧超预算就降级」判。
     * 冷启动那几帧<b>天生就是慢的</b>（首帧要建网格 + 采样壁纸 + 合成三通道位图，
     * 实测 <b>176ms</b>），那是<b>一次性的</b>——第二帧起每帧只要 64us。
     * 但「连续」这个判据把「预热期的几次重建」也算成了「这台机器扛不住」。
     *
     * <p><b>修法</b>：预热期（前 15 帧）<b>只记样本、不投票</b>，
     * <b>而且那 15 帧的样本整个丢掉</b>（投票窗口从零开始收）；
     * 投票窗口攒满 30 帧之后才按 p90 判——p90 问的是「常态最慢有多慢」，
     * 一次尖峰只占 3.3%，拉不动它。
     *
     * <p><b>这条用例钉住的就是那一点</b>：预热期里哪怕<b>每一帧</b>都超预算，
     * 也<b>一条都不许</b>翻降级。
     */
    @Test
    public void aColdStartRebuildSpikeNeverDegrades() {
        GlassRefractionStats.reset();
        // 预热期：每一帧都超预算（模拟冷启动首帧 176ms 那种重建尖峰）。
        for (int frame = 0; frame < WARMUP_FRAMES; frame++) {
            assertFalse("预热期第 " + frame + " 帧超预算也不许降级（冷启动尖峰）",
                    GlassRefractionStats.note(176_542_000L));
            assertEquals("预热期不许涨连超计数", 0, GlassRefractionStats.slowStreak());
        }
        // 预热期之后：常态帧（64us，远低于预算）。
        // 投票要「这一帧也超」且「窗口 p90 也超」——常态帧一条都不满足。
        for (int frame = 0; frame < 80; frame++) {
            assertFalse("预热期之后的常态帧不许降级（第 " + frame + " 帧）",
                    GlassRefractionStats.note(64_000L));
        }
        assertTrue("冷启动之后折射必须仍然是开的", GlassRefractionStats.enabled());
        assertFalse("降级闸不许因为一次冷启动重建就翻掉", GlassRefractionStats.isDegraded());
        GlassRefractionStats.reset();
    }

    /**
     *
     * <p><b>为什么必须单独钉这一条</b>：上一条钉的是「预热期里全是尖峰」。
     * 这一条钉的是<b>更接近实机</b>的情形——
     * 预热期过去了、常态帧也在跑，只是<b>中途</b>又来了一次重建
     * （换壁纸 / 切档 / 尺寸变化 → 那一帧 69ms 甚至 176ms）。
     *
     * <p><b>为什么它也必须不降级</b>：那一次重建是<b>一次性的</b>，
     * 第二帧起每帧回到 64us。中位数与（攒满后的）p90 都拉不动——
     * 30 帧里 1 帧尖峰只占 3.3%。
     *
     * <p><b>为什么这一条曾踩过坑</b>：本轮第一版改法是「攒满窗口前一条都不许翻降级」。
     * 但那样一来，<b>慢的那些帧永远填不满窗口</b>（常态帧不超预算）
     * ——降级闸就<b>永远不会开口</b>，兜底整个失效。
     * 正确解法是<b>预热期不投票 + 预热期后攒满窗口再按 p90 判</b>。
     */
    @Test
    public void aSingleSpikeAfterWarmupDoesNotDegrade() {
        GlassRefractionStats.reset();
        // 预热期：常态帧。
        for (int frame = 0; frame < WARMUP_FRAMES; frame++) {
            GlassRefractionStats.note(64_000L);
        }
        // 预热期之后：常态帧里混进一次重建尖峰（176ms）。
        for (int frame = 0; frame < 80; frame++) {
            long cost = (frame == 3) ? 176_542_000L : 64_000L;
            assertFalse("常态帧里混进一次重建尖峰不许降级（第 " + frame + " 帧）",
                    GlassRefractionStats.note(cost));
        }
        assertTrue("一次重建尖峰之后折射必须仍然是开的", GlassRefractionStats.enabled());
        assertFalse("降级闸不许被一次重建翻掉", GlassRefractionStats.isDegraded());
        GlassRefractionStats.reset();
    }

    /**
     *
     * <p><b>为什么必须有这一条</b>：只钉「尖峰不降」的话，
     * 把判据改成「永不降级」也能全绿——那等于把兜底整个拆掉。
     */
    @Test
    public void aPersistentlySlowMachineStillDegradesAfterWarmup() {
        GlassRefractionStats.reset();
        // 预热期（每帧都慢）。
        for (int frame = 0; frame < WARMUP_FRAMES; frame++) {
            GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS * 3);
        }
        // 预热期之后继续慢：中位数/p90 稳定在预算之上 → 连超计数满 → 降级。
        boolean degraded = false;
        for (int frame = 0; frame < 100; frame++) {
            if (GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS * 3)) {
                degraded = true;
                break;
            }
        }
        assertTrue("常态慢就必须降级（预热期不能变成免死金牌）", degraded);
        assertFalse("降级之后折射必须关掉", GlassRefractionStats.enabled());
        GlassRefractionStats.reset();
    }

    /**
     * 中途有一帧回到预算内就清零计数（不能靠偶尔的正常帧攒够降级）。
     *
     * 且<b>窗口常态值也超</b>」——两条都成立才算「连续超预算」。
     * 所以「一帧快帧」就能单独清零连超计数
     */
    @Test
    public void oneFastFrameResetsTheStreak() {
        GlassRefractionStats.reset();
        // 预热期（每帧都慢）。
        for (int frame = 0; frame < WARMUP_FRAMES; frame++) {
            GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS + 1);
        }
        // 预热期之后：慢慢攒连超计数（每帧都超预算，窗口 p90 也超）。
        for (int frame = 0; frame < GlassRefraction.SLOW_FRAME_LIMIT - 2; frame++) {
            GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS + 1);
        }
        assertTrue("连超计数应当已经涨起来了",
                GlassRefractionStats.slowStreak() > 0);
        // 一帧正常帧 → 「这一帧也超预算」不成立 → 连超计数清零
        GlassRefractionStats.note(1L);
        assertEquals("一帧正常之后连超计数必须清零", 0, GlassRefractionStats.slowStreak());
        assertTrue(GlassRefractionStats.enabled());
    }

    /**
     * 验收第 4 条：把预算调到 <b>1ms</b>，必须自动退回且<b>不崩</b>。
     *
     * <p>这条用例复现的就是验收时手工做的那件事——预算 1ms 之后
     * 任何一次 2ms 的重算都算超；<b>预热期 15 帧</b>过去之后，
     * 连超计数满 {@link GlassRefraction#SLOW_FRAME_LIMIT} 次即关闭。
     */
    @Test
    public void aOneMillisecondBudgetForcesTheFallback() {
        GlassRefractionStats.reset();
        GlassRefractionStats.setBudgetNanos(1_000_000L);
        boolean degraded = false;
        for (int frame = 0; frame < FRAMES_TO_DEGRADE; frame++) {
            degraded = GlassRefractionStats.note(2_000_000L);
            if (degraded) {
                break;
            }
        }
        assertTrue("预算 1ms 下必须翻成降级", degraded);
        assertFalse("降级后必须恒走渐变模拟", GlassRefractionStats.enabled());
    }

    /** 预算 0 时任何耗时都算超，连续够次数即降级（不抛异常）。 */
    @Test
    public void aZeroBudgetImmediatelyCountsAsSlow() {
        GlassRefractionStats.reset();
        GlassRefractionStats.setBudgetNanos(0L);
        boolean degraded = false;
        for (int frame = 0; frame < FRAMES_TO_DEGRADE; frame++) {
            degraded = GlassRefractionStats.note(1L);
            if (degraded) {
                break;
            }
        }
        assertTrue("预算 0 下必须翻成降级", degraded);
        assertFalse("降级后必须恒走渐变模拟", GlassRefractionStats.enabled());
    }

    /** 降级一旦发生就<b>不再回头</b>（反复横跳比一直慢更难看）。 */
    @Test
    public void degradationIsFinal() {
        GlassRefractionStats.reset();
        GlassRefractionStats.setBudgetNanos(0L);
        for (int frame = 0; frame < FRAMES_TO_DEGRADE; frame++) {
            GlassRefractionStats.note(1L);
        }
        assertFalse(GlassRefractionStats.enabled());
        GlassRefractionStats.setBudgetNanos(Long.MAX_VALUE);
        GlassRefractionStats.note(1L);
        assertFalse("即使预算放宽，已经判定过的机器也不许再开回来",
                GlassRefractionStats.enabled());
    }

    /**
     * 降级闸门<b>不持有任何位图或视图</b>：只持标量、计数器与一个耗时窗口。
     *
     * ①「取证挂起」开关、②三个<b>纯计数</b>（建了几层 / 弯了几帧 / 拒绝了几次）、
     * ③<b>逐帧耗时窗口</b>（30 个 long 的环形缓冲 + 写入位置 + 已写样本数）。
     * 那三个计数器<b>只增不减也不参与任何判定</b>，
     *
     * <b>预热期长度常量</b>（{@code WARMUP_FRAMES}）与
     * <b>预热期是否已结束的标志位</b>（{@code warmedUp}）。
     * 前者是<b>纯常量</b>，后者是<b>一个布尔</b>——
     * 两者都不含任何「额度账本」性质的状态。
     *
     * <p>耗时窗口是<b>纯读数</b>：它只用来算 p90，不参与「要不要降级」之外的任何事，
     * 判据落在 p90 上（见 {@link #aOneRebuildSpikeDoesNotDegrade}）。
     *
     * 区域位图总预算计数器，因为额度回收时点不可靠（LayerDrawable 成批重建），
     * 只增不减，十几轮重建之后把整个功能永久降级掉。<b>算不准的守卫比没有守卫更糟</b>，
     * 已改成「分配失败当场放弃那一块」。这条断言防止它被人重新加回来。
     */
    @Test
    public void theDegradeGateHoldsNoBookkeepingState() {
        java.lang.reflect.Field[] fields = GlassRefractionStats.class.getDeclaredFields();
        for (java.lang.reflect.Field field : fields) {
            assertFalse("降级闸门不许持有字节额度账本：" + field.getName(),
                    field.getName().toLowerCase().contains("reserve")
                            || field.getName().toLowerCase().contains("bytes"));
        }
        // 允许的字段逐个点名：预算 / 连超计数 / 已降级 / 取证挂起（4）
        //                     + 三个纯计数器（3）
        //                     + 窗口长度常量 / 窗口数组 / 写入位置 / 已写样本数（4）
        //                     + 预热期长度常量 / 预热期已结束标志（2）
        assertEquals("降级闸门的字段只该有「预算 / 连超计数 / 已降级 / 取证挂起」"
                        + "与三个纯计数器 + 耗时窗口四件 + 预热期两件，多一个都不许",
                13, fields.length);
    }

    /**
     *
     * <p><b>为什么这条是根因守卫</b>：改前的判据是「连续 8 帧超预算」。
     * 一屏十几块玻璃同时重建时，那一帧的合计是 <b>69ms</b>
     * （实测 {@code GLASSFRAME samples=6 p50=45us p90=69261us max=69261us}）——
     * 那一帧是<b>一次性的</b>，第二帧起每帧只要 45us。
     * 但「连续 8 帧」这个判据只看<b>连续</b>，重建帧只要被别的帧隔开就伤不到；
     * 反过来，真扛不住的时候它<b>降得太晚</b>（要连着 8 帧都慢）。
     *
     * <p>改后的判据是「p90 超预算」：它问的是「<b>常态</b>有多慢」，
     * 一次重建尖峰不会把 p90 拉上去，而真扛不住时 p90 会稳定停在预算之上。
     */
    @Test
    public void aOneRebuildSpikeDoesNotDegrade() {
        GlassRefractionStats.reset();
        // 先铺 29 帧「正常」帧（远低于预算），再插 1 帧 69ms 的重建尖峰。
        for (int i = 0; i < 29; i++) {
            GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS / 10);
        }
        boolean degraded = GlassRefractionStats.note(69_261_000L);
        assertFalse("一次重建尖峰不许把折射降掉（它是一次性的）", degraded);
        assertTrue("一次尖峰之后折射必须仍然是开的", GlassRefractionStats.enabled());
        GlassRefractionStats.reset();
    }

    /**
     *
     * <p>与上一条是一对：上一条说「尖峰不降」，这一条说「常态慢就降」。
     * 只钉前者的话，把判据改成「永不降级」也能全绿。
     */
    @Test
    public void aPersistentlySlowMachineStillDegrades() {
        GlassRefractionStats.reset();
        boolean degraded = false;
        // 每一帧都超预算（常态慢，不是尖峰）——窗口会填满，p90 稳定在预算之上。
        for (int i = 0; i < FRAMES_TO_DEGRADE; i++) {
            if (GlassRefractionStats.note(GlassRefraction.FRAME_BUDGET_NANOS * 3)) {
                degraded = true;
                break;
            }
        }
        assertTrue("每帧都超预算时必须降级", degraded);
        assertFalse("降级之后折射必须关掉", GlassRefractionStats.enabled());
        GlassRefractionStats.reset();
    }

    /**
     * 降级判定<b>只由「连续超预算」触发</b>：三个计数<b>不参与</b>判定。
     *
     * 参与了判定、而且算不准，于是把功能永久关掉。
     * 现在有了三个计数，就必须钉住「它们只是数数，不投票」。
     */
    @Test
    public void theRuntimeCountersNeverVoteOnDegradation() {
        GlassRefractionStats.reset();
        for (int i = 0; i < 1000; i++) {
            GlassRefractionStats.countLayerCreated();
            GlassRefractionStats.countLayerRefused();
            GlassRefractionStats.countFrameBent();
        }
        assertTrue("数了一千次之后折射必须仍然是开的——计数不投票",
                GlassRefractionStats.enabled());
        assertEquals("计数该记的都记上了", 1000, GlassRefractionStats.layersCreated());
        assertEquals("计数该记的都记上了", 1000, GlassRefractionStats.layersRefused());
        assertEquals("计数该记的都记上了", 1000, GlassRefractionStats.framesBent());
        GlassRefractionStats.reset();
        assertEquals("复位后计数归零", 0, GlassRefractionStats.layersCreated());
    }

    // --------------------------------------------------------- 6. SDF 与法线

    /** 圆角矩形 SDF：中心为负、边界为 0、外部为正。 */
    @Test
    public void signedDistanceIsNegativeInsideAndPositiveOutside() {
        assertTrue("中心必须在内部", GlassRefraction.signedDistance(0, 0, 50, 30, 10) < 0);
        assertEquals("右边界处必须为 0",
                0.0, GlassRefraction.signedDistance(50, 0, 50, 30, 10), 1e-6);
        assertTrue("外侧必须为正", GlassRefraction.signedDistance(70, 0, 50, 30, 10) > 0);
    }

    /** 外法线在四条边上的方向：左 -x、右 +x、上 -y、下 +y。 */
    @Test
    public void outwardNormalPointsAwayFromTheCentreOnEveryEdge() {
        float[] normal = new float[2];
        assertTrue(GlassRefraction.outwardNormal(normal, -49, 0, 50, 30, 10));
        assertTrue("左边法线必须朝左", normal[0] < -0.9);
        assertTrue(GlassRefraction.outwardNormal(normal, 49, 0, 50, 30, 10));
        assertTrue("右边法线必须朝右", normal[0] > 0.9);
        assertTrue(GlassRefraction.outwardNormal(normal, 0, -29, 50, 30, 10));
        assertTrue("上边法线必须朝上", normal[1] < -0.9);
        assertTrue(GlassRefraction.outwardNormal(normal, 0, 29, 50, 30, 10));
        assertTrue("下边法线必须朝下", normal[1] > 0.9);
    }

    /** 正中心是 SDF 的驻点，方向无定义时如实返回 false（调用方保持原位）。 */
    @Test
    public void theCentreHasNoDefinedNormal() {
        float[] normal = new float[2];
        assertFalse("中心点没有外法线，必须如实说没有",
                GlassRefraction.outwardNormal(normal, 0, 0, 50, 30, 10));
        assertFalse("输出数组不合法时也不许抛", GlassRefraction.outwardNormal(null, 1, 1, 5, 5, 2));
    }

    // --------------------------------------------------------- 7. 顶点表

    /**
     * 内部顶点<b>完全不位移</b>，只有贴边那一圈动。
     *
     * <p>这条是「玻璃弯曲」与「整块平移」的分界：若内部也跟着动了，
     * 卡片中央的内容会歪——那就不是折射，是把背景整体挪了。
     */
    @Test
    public void onlyTheRimMoves() {
        int cols = 16;
        int rows = 16;
        int width = 200;
        int height = 200;
        int rim = GlassRefraction.rimWidth(width, height);
        float[] offsets = new float[(cols + 1) * (rows + 1) * 2];
        GlassRefraction.fillOffsets(offsets, cols, rows, width, height, 12f, rim);
        int centerRow = rows / 2;
        int centerCol = cols / 2;
        int at = (centerRow * (cols + 1) + centerCol) * 2;
        assertEquals("正中心的 x 位移必须为 0", 0.0, offsets[at], 1e-9);
        assertEquals("正中心的 y 位移必须为 0", 0.0, offsets[at + 1], 1e-9);
        // 贴边中点一定动；四个包围盒角落在圆角外面，本来就不该动（见本条注释）。
        int edgeMid = ((rows / 2) * (cols + 1)) * 2;
        assertTrue("左边中点必须确实动了", Math.abs(offsets[edgeMid]) > 0.5);
        assertEquals("包围盒角在圆角外面，必须一点不动", 0.0, offsets[0], 1e-9);
        assertEquals("包围盒角在圆角外面，必须一点不动", 0.0, offsets[1], 1e-9);
    }

    /** 顶点表长度不够时安静返回，不写越界（越界会 ArrayIndexOutOfBounds 崩首帧）。 */
    @Test
    public void shortArraysAreIgnoredInsteadOfCrashing() {
        float[] tiny = new float[4];
        GlassRefraction.fillOffsets(tiny, 4, 4, 100, 100, 8f, 10);
        GlassRefraction.buildVertices(tiny, tiny, 4, 4, 0f, 0f, 100, 100, 1.0);
        GlassRefraction.fillOffsets(null, 4, 4, 100, 100, 8f, 10);
        GlassRefraction.buildVertices(null, tiny, 4, 4, 0f, 0f, 100, 100, 1.0);
    }
}
