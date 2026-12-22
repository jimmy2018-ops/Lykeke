package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>为什么只测静态方法</b>：{@link HsvColorPickerView} 是 Canvas 视图，JVM 上既画不出像素
 * 也拿不到 {@code Context}。但它把「一行占屏幕的哪一段」「触点落在第几行」「横向位置折成
 * 0~1 的比例」这三件事抽成了静态纯函数——它们在真机上决定<b>点哪里改什么</b>，
 * 而且是最容易写成「差一行 / 除零」的地方，所以必须在这里钉死。
 *
 * <p>分成三组：行范围、行命中、比例换算。三组都是「零尺寸不崩」的前提下给精确值。
 */
public class HsvColorPickerViewTest {

    /** 预览区高度：取视图高的 1/5 作样本（与真实实现的取值规则无关，只当入参用）。 */
    private static final int PREVIEW = 100;

    // ---------------- 1. 三行的纵向范围 ----------------

    /** 三个行段首尾相接、不重叠、正好铺满「总高 - 预览区」。 */
    @Test
    public void theThreeRowsCoverThePanelWithoutGapsOrOverlap() {
        int[] top = HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_HUE, 700, PREVIEW);
        int[] middle = HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_SATURATION, 700, PREVIEW);
        int[] bottom = HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_VALUE, 700, PREVIEW);

        assertEquals("第一行从 0 起", 0, top[0]);
        assertEquals("第一行结尾就是第二行起头", top[1], middle[0]);
        assertEquals("第二行结尾就是第三行起头", middle[1], bottom[0]);
        assertEquals("最后一行贴到预览区上沿", 700 - PREVIEW, bottom[1]);
        assertTrue("每行都得有高度", top[1] > top[0] && middle[1] > middle[0]
                && bottom[1] > bottom[0]);
    }

    /** 三行等高（除不尽的那一像素归给最后一行，不让它凭空多出一行）。 */
    @Test
    public void theRowsAreAsEvenlySplitAsTheIntegerArithmeticAllows() {
        int[] first = HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_HUE, 600, 0);
        int[] second = HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_SATURATION, 600, 0);
        assertEquals("600 / 3 = 200", 200, first[1] - first[0]);
        assertEquals("600 / 3 = 200", 200, second[1] - second[0]);
    }

    /** 脏尺寸：预览区比总高还大、总高为 0、行号越界，一律给 {@code [0,0]} 而不是崩或除零。 */
    @Test
    public void degenerateSizesReturnEmptyBounds() {
        assertEmpty(HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_HUE, 100, 200));
        assertEmpty(HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_HUE, 0, 0));
        assertEmpty(HsvColorPickerView.rowBounds(-1, 700, PREVIEW));
        assertEmpty(HsvColorPickerView.rowBounds(HsvColorPickerView.ROW_COUNT, 700, PREVIEW));
    }

    // ---------------- 2. 触点落在第几行 ----------------

    /** 三行各自的中心点必须命中自己。 */
    @Test
    public void eachRowCentreHitsItsOwnRow() {
        assertEquals(HsvColorPickerView.ROW_HUE, HsvColorPickerView.rowAt(100, 700, PREVIEW));
        assertEquals(HsvColorPickerView.ROW_SATURATION,
                HsvColorPickerView.rowAt(300, 700, PREVIEW));
        assertEquals(HsvColorPickerView.ROW_VALUE, HsvColorPickerView.rowAt(500, 700, PREVIEW));
    }

    /** 落在预览区 / 负坐标 / 超出底边一律返回 -1：那是「不归任何一行管」。 */
    @Test
    public void pointsOutsideTheRowsResolveToNoRow() {
        assertEquals(-1, HsvColorPickerView.rowAt(650, 700, PREVIEW));
        assertEquals(-1, HsvColorPickerView.rowAt(-1, 700, PREVIEW));
        assertEquals(-1, HsvColorPickerView.rowAt(700, 700, PREVIEW));
        assertEquals("没有可用高度时不命中", -1, HsvColorPickerView.rowAt(10, 100, 100));
        assertEquals("总高为 0 时不命中", -1, HsvColorPickerView.rowAt(0, 0, 0));
    }

    /** 行命中的边界与行范围严格互逆：范围内任取一点，命中的行号与它所属的那段一致。 */
    @Test
    public void rowHitTestAgreesWithTheBounds() {
        int height = 700;
        for (int row = 0; row < HsvColorPickerView.ROW_COUNT; row++) {
            int[] bounds = HsvColorPickerView.rowBounds(row, height, PREVIEW);
            int middle = (bounds[0] + bounds[1]) / 2;
            assertEquals("第 " + row + " 行的中点必须命中第 " + row + " 行",
                    row, HsvColorPickerView.rowAt(middle, height, PREVIEW));
        }
    }

    // ---------------- 3. 横向比例 ----------------

    /** 左端 0、右端 1、中点 0.5；越界夹取；零宽不除零。 */
    @Test
    public void horizontalRatioMapsEndToEnd() {
        assertEquals(0f, HsvColorPickerView.ratioAt(0, 200), 0f);
        assertEquals(0.5f, HsvColorPickerView.ratioAt(100, 200), 0f);
        assertEquals(1f, HsvColorPickerView.ratioAt(200, 200), 0f);
        assertEquals("越界左夹到 0", 0f, HsvColorPickerView.ratioAt(-40, 200), 0f);
        assertEquals("越界右夹到 1", 1f, HsvColorPickerView.ratioAt(400, 200), 0f);
        assertEquals("零宽返回 0", 0f, HsvColorPickerView.ratioAt(50, 0), 0f);
        assertEquals("负宽返回 0", 0f, HsvColorPickerView.ratioAt(50, -10), 0f);
    }

    /** 色块读数是七字符大写十六进制，只显示 RGB 不含 alpha。 */
    @Test
    public void hexReadoutIsSevenCharactersUppercase() {
        assertEquals("#FF0000", HsvColorPickerView.hexOf(0xFFFF0000));
        assertEquals("#0A0B0C", HsvColorPickerView.hexOf(0xFF0A0B0C));
        assertEquals("#FFFFFF", HsvColorPickerView.hexOf(0xFFFFFFFF));
        assertEquals("alpha 被忽略", HsvColorPickerView.hexOf(0x00FF0000),
                HsvColorPickerView.hexOf(0xFFFF0000));
    }

    private static void assertEmpty(int[] bounds) {
        assertEquals("退化尺寸必须给 [0,0]", 2, bounds.length);
        assertEquals(0, bounds[0]);
        assertEquals(0, bounds[1]);
    }
}
