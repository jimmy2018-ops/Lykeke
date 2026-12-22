package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.climate.ClimateState;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

/**
 *
 * <p><b>本项目红线：绝不显示假数据</b>。所以这里最要紧的一组断言是
 * {@code demo == true} / {@code state == null} / {@code power == false} 三态都返回
 * <b>空表</b>——空表就意味着整段 {@code GONE}，不占位、不显示演示态的 22 度与 3 档。
 *
 * <p>第二组是文字口径：{@code 23.0 → "23°"}、{@code 23.5 → "23.5°"}、越界与
 * {@code NaN} 钳到区间端点。第三组是「三格固定顺序 + 座椅加热 0 档不出现」。
 * 最后一组是分层守卫：{@code DockOverlayClimateSpec} 必须零 {@code android.*} import
 * （连 {@code R} 都不许），{@code DockOverlayClimateView} 不许自己去取 {@code ClimateModel}。
 */
public class DockOverlayClimateSpecTest {

    /** 从测试类的编译位置往上找到仓库根。 */
    private static final File REPO_ROOT = locateRepoRoot();

    private static final String PACKAGE_DIR =
            "app/src/main/java/com/lykeke/launcher/dockoverlay";

    // ---------------- 红线：演示态 / 无快照 / 空调关着，一律空表 ----------------

    /** 演示态（没有真实信号源）：整段不显示，绝不能把演示值当读数抛出来。 */
    @Test
    public void demoModeNeverShowsAnything() {
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(ClimateState.demo(), true);
        assertTrue("演示态必须返回空表（整段 GONE）", cells.isEmpty());
    }

    /** 演示态即便快照看起来很正常（开机、22 度、3 档）也不许显示。 */
    @Test
    public void demoModeIgnoresAPlausibleLookingSnapshot() {
        ClimateState plausible = new ClimateState(true, 23.5f, 23.5f, 5,
                true, true, false, true, false, false, 2, 0, 0, 0);
        assertTrue("演示态不许因为数字好看就显示出来",
                DockOverlayClimateSpec.cells(plausible, true).isEmpty());
    }

    /** 完全没有快照（拿不到）：同样整段不显示。 */
    @Test
    public void nullStateHidesTheWholeSegment() {
        assertTrue("null 快照视为拿不到读数",
                DockOverlayClimateSpec.cells(null, false).isEmpty());
        assertTrue("null 快照 + 演示态也是空表",
                DockOverlayClimateSpec.cells(null, true).isEmpty());
    }

    /** 空调关着：温度 / 风量都没有意义，整段不显示。 */
    @Test
    public void powerOffHidesTheWholeSegment() {
        ClimateState off = new ClimateState(false, 22.5f, 22.5f, 4,
                false, false, false, true, false, false, 3, 0, 0, 0);
        assertTrue("空调关着时整段不显示（座椅加热 3 档也不例外）",
                DockOverlayClimateSpec.cells(off, false).isEmpty());
    }

    // ---------------- 三格固定顺序 ----------------

    /** 座椅加热 0 档：只有温度与风量两格。 */
    @Test
    public void seatHeatAtZeroIsOmitted() {
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(state(23.5f, 3, 0), false);
        assertEquals("温度 + 风量两格", 2, cells.size());
        assertEquals("23.5°", cells.get(0).text);
        assertEquals("风 3", cells.get(1).text);
    }

    /** 座椅加热 &gt; 0：三格，座椅排在最后。 */
    @Test
    public void seatHeatAboveZeroIsAppendedLast() {
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(state(23.5f, 3, 2), false);
        assertEquals("温度 + 风量 + 座椅加热三格", 3, cells.size());
        assertEquals("23.5°", cells.get(0).text);
        assertEquals("风 3", cells.get(1).text);
        assertEquals("座 2", cells.get(2).text);
    }

    /** 副驾座椅加热不出现：一行只有主驾那一个位置。 */
    @Test
    public void passengerSeatHeatNeverAppears() {
        ClimateState withPassengerOnly = new ClimateState(true, 22.0f, 22.0f, 1,
                false, false, false, true, false, false, 0, 3, 0, 3);
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(withPassengerOnly, false);
        assertEquals("副驾读数不进这一行", 2, cells.size());
        for (DockOverlayClimateSpec.Cell cell : cells) {
            assertFalse("不许出现副驾的座椅读数: " + cell.text, cell.text.startsWith("座"));
        }
    }

    /** 风量 0 档照写「风 0」：面板关风也是有效读数，不能吞掉这一格。 */
    @Test
    public void fanZeroIsStillShown() {
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(state(22.0f, 0, 0), false);
        assertEquals(2, cells.size());
        assertEquals("风 0", cells.get(1).text);
    }

    /** 每格都必须有给 talkback 用的人话，且与屏幕文本不同（不是把短文本抄一遍）。 */
    @Test
    public void everyCellCarriesSpokenText() {
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(state(23.5f, 3, 2), false);
        for (DockOverlayClimateSpec.Cell cell : cells) {
            assertTrue("spoken 不能为空", cell.spoken != null && !cell.spoken.isEmpty());
            assertFalse("spoken 应当是完整说法，不是把短文本抄一遍",
                    cell.spoken.equals(cell.text));
        }
        assertEquals("主驾温度 23.5 度", cells.get(0).spoken);
        assertEquals("风量 3 档", cells.get(1).spoken);
        assertEquals("主驾座椅加热 2 档", cells.get(2).spoken);
    }

    /** 一行最多三格：任何快照都不会超过 {@link DockOverlayClimateSpec#MAX_CELLS}。 */
    @Test
    public void neverExceedsMaxCells() {
        assertEquals(3, DockOverlayClimateSpec.MAX_CELLS);
        List<DockOverlayClimateSpec.Cell> cells =
                DockOverlayClimateSpec.cells(state(30.0f, 7, 3), false);
        assertEquals(DockOverlayClimateSpec.MAX_CELLS, cells.size());
    }

    // ---------------- 温度文本口径 ----------------

    /** 整数温度去掉尾部 {@code .0}。 */
    @Test
    public void wholeDegreeDropsTheTrailingZero() {
        assertEquals("23°", DockOverlayClimateSpec.tempText(23.0f));
        assertEquals("16°", DockOverlayClimateSpec.tempText(16.0f));
        assertEquals("30°", DockOverlayClimateSpec.tempText(30.0f));
    }

    /** 半度保留一位小数。 */
    @Test
    public void halfDegreeKeepsOneDecimal() {
        assertEquals("23.5°", DockOverlayClimateSpec.tempText(23.5f));
        assertEquals("16.5°", DockOverlayClimateSpec.tempText(16.5f));
        assertEquals("29.5°", DockOverlayClimateSpec.tempText(29.5f));
    }

    /** 越界钳到 16 / 30。 */
    @Test
    public void outOfRangeIsClampedToTheEndpoints() {
        assertEquals("16°", DockOverlayClimateSpec.tempText(-5.0f));
        assertEquals("16°", DockOverlayClimateSpec.tempText(0.0f));
        assertEquals("30°", DockOverlayClimateSpec.tempText(99.0f));
        assertEquals("30°", DockOverlayClimateSpec.tempText(Float.MAX_VALUE));
    }

    /** {@code NaN} 不许画出 {@code "NaN°"}：钳到下限。 */
    @Test
    public void nanFallsBackToTheLowerBound() {
        assertEquals("16°", DockOverlayClimateSpec.tempText(Float.NaN));
        assertFalse("绝不能出现 NaN 字样",
                DockOverlayClimateSpec.tempText(Float.NaN).contains("NaN"));
    }

    /** 半步吸附回来的一点点浮点噪声不该画出 {@code "23.499999°"}。 */
    @Test
    public void floatingPointNoiseDoesNotLeakIntoTheText() {
        assertEquals("23.5°", DockOverlayClimateSpec.tempText(23.49999f));
        assertEquals("23°", DockOverlayClimateSpec.tempText(23.0001f));
    }

    /** 风量 / 座椅越界按各自的夹取口径收口。 */
    @Test
    public void fanAndSeatTextsAreClamped() {
        assertEquals("风 0", DockOverlayClimateSpec.fanText(-3));
        assertEquals("风 7", DockOverlayClimateSpec.fanText(99));
        assertEquals("座 0", DockOverlayClimateSpec.seatText(-1));
        assertEquals("座 3", DockOverlayClimateSpec.seatText(9));
    }

    // ---------------- 分层守卫（不碰 Android 运行时，只读源码） ----------------

    /** 业务层必须零 {@code android.*} import——连 {@code R} 都不许，否则 JVM 单测跑不动。 */
    @Test
    public void specHasNoAndroidImport() throws IOException {
        String source = read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayClimateSpec.java"));
        assertFalse("DockOverlayClimateSpec 不许 import android.*（含 R）",
                source.contains("import android."));
        assertFalse("DockOverlayClimateSpec 不许引用 R.*",
                source.contains("R."));
    }

    /** 视图层不许自己取模型：建模必须由宿主注入。 */
    @Test
    public void viewNeverFetchesTheModelItself() throws IOException {
        String source = read(new File(REPO_ROOT, PACKAGE_DIR + "/DockOverlayClimateView.java"));
        String code = withoutComments(source);
        assertFalse("视图层不许 ClimateModel.getInstance——模型由宿主注入",
                code.contains("ClimateModel.getInstance"));
        assertFalse("视图层不许 new ClimateModel",
                code.contains("new ClimateModel"));
        assertFalse("视图层不许直连 data 层的信号源",
                code.contains("EcarxClimateSignalSource"));
    }

    // ---------------- 内部 ----------------

    /** 造一个「空调开着」的快照，其余字段给无副作用的值。 */
    private static ClimateState state(float temp, int fan, int seatHeat) {
        return new ClimateState(true, temp, temp, fan,
                false, false, false, true, false, false, seatHeat, 0, 0, 0);
    }

    private static String read(File file) throws IOException {
        assertTrue("源码文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉注释：守的是「代码里不许写」，注释里提一句 {@code R} 是正当说明。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /** 从当前工作目录往上找 {@code app/src/main/java} 所在的那一级。 */
    private static File locateRepoRoot() {
        File current = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (current != null) {
            if (new File(current, PACKAGE_DIR).isDirectory()) {
                return current;
            }
            current = current.getParentFile();
        }
        throw new IllegalStateException("找不到仓库根（含 " + PACKAGE_DIR + " 的那一级）");
    }
}
