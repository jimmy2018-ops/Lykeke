package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p>派单 §2.1 的两种情形必须分开，这里逐条钉死：
 * <ol>
 *   <li>未安装（{@code NameNotFoundException}）→ 整格隐藏；</li>
 *   <li>已安装但取不到图标（{@code Slot(null, true)}）→ <b>不隐藏</b>，保留通用轮廓；</li>
 *   <li>未配置的格（item 为 null）→ 不建格。</li>
 * </ol>
 *
 * <p>另覆盖 §2.2 的宽度收拢（按可见格数算，不为负、不超两格）与 §3 第 2 条
 * 「重排后不许丢配置」（隐藏项与第 3、4 项必须原样留在落盘清单里）。
 */
public class DockAppSlotLayoutTest {

    // ---------------- 1. 隐藏规则：两种「取不到图标」不许混成一个 ----------------

    @Test
    public void uninstalledAppIsHidden() {
        AppIcons.Slot missing = AppIcons.resolve(
                throwingSource(new PackageManager.NameNotFoundException("没装")), "com.gone.app");

        assertFalse("没装的应用必须报未安装", missing.installed());
        assertTrue("未安装 → 整格隐藏", DockAppSlotLayout.isHidden(item("com.gone.app"), missing));
    }

    @Test
    public void installedButIconlessAppStaysVisible() {
        AppIcons.Slot noIcon = AppIcons.resolve(sourceReturning(null), "com.installed.app");

        assertTrue("已装但没图标仍算已安装", noIcon.installed());
        assertFalse("已安装但取不到图标【不许】隐藏（否则用户装了应用却看不见）",
                DockAppSlotLayout.isHidden(item("com.installed.app"), noIcon));
    }

    @Test
    public void installedAppWithIconStaysVisible() {
        AppIcons.Slot full = AppIcons.resolve(sourceReturning(new ColorDrawable(0xFF112233)),
                "com.installed.app");

        assertFalse(DockAppSlotLayout.isHidden(item("com.installed.app"), full));
    }

    /** 取图标抛别的异常（ROM 裁剪 / 权限）：仍是「已安装」，不许隐藏。 */
    @Test
    public void throwingSourceOtherThanNotFoundStaysVisible() {
        AppIcons.Slot slot = AppIcons.resolve(throwingSource(new RuntimeException("ROM 裁剪")),
                "com.installed.app");

        assertTrue(slot.installed());
        assertFalse("其它异常不误判为卸载", DockAppSlotLayout.isHidden(item("com.installed.app"), slot));
    }

    @Test
    public void unconfiguredCellIsHidden() {
        AppIcons.Slot slot = AppIcons.resolve(sourceReturning(null), "com.installed.app");
        assertTrue("没配应用的空格不建视图", DockAppSlotLayout.isHidden(null, slot));
        assertTrue("没配应用的空格不建视图", DockAppSlotLayout.isHidden(null, null));
    }

    @Test
    public void blankPackageNameIsTreatedAsUnconfigured() {
        AppIcons.Slot slot = AppIcons.resolve(sourceReturning(null), "");
        assertTrue(DockAppSlotLayout.isHidden(item(""), slot));
        assertTrue(DockAppSlotLayout.isHidden(item("   "), slot));
    }

    /** 解析结果缺失时按「不可用」收口：不崩、也不假装已安装。 */
    @Test
    public void nullSlotIsTreatedAsHidden() {
        assertTrue(DockAppSlotLayout.isHidden(item("com.x"), null));
    }

    // ---------------- 2. 自动收拢：可见下标跳过隐藏项 ----------------

    @Test
    public void visibleIndicesSkipUninstalledSlots() {
        List<AppItem> items = Apps.of("a", "b", "c", "d");
        int[] indices = DockAppSlotLayout.visibleIndices(items, 2, pkgs("b"));

        assertEquals("跳过隐藏的 b，剩下 a / c 紧挨着排", "[0, 2]", Arrays.toString(indices));
    }

    @Test
    public void visibleIndicesStopAtTheCellCap() {
        List<AppItem> items = Apps.of("a", "b", "c", "d");
        int[] indices = DockAppSlotLayout.visibleIndices(items, 2, Collections.<String>emptySet());

        assertEquals("本段只排得下 2 格", 2, indices.length);
        assertEquals("[0, 1]", Arrays.toString(indices));
    }

    @Test
    public void visibleIndicesIsEmptyWhenNothingIsInstalled() {
        List<AppItem> items = Apps.of("a", "b", "c", "d");
        int[] indices = DockAppSlotLayout.visibleIndices(items, 2, pkgs("a", "b", "c", "d"));

        assertEquals("全部没装 → 一格都不上屏", 0, indices.length);
    }

    @Test
    public void visibleIndicesHandlesNullAndEmptyInputs() {
        assertEquals(0, DockAppSlotLayout.visibleIndices(null, 2, null).length);
        assertEquals(0, DockAppSlotLayout.visibleIndices(Apps.of(), 2, null).length);
        assertEquals(0, DockAppSlotLayout.visibleIndices(Apps.of("a"), 0, null).length);
    }

    /** 未配置的空位（item 为 null）也不许占格。 */
    @Test
    public void visibleIndicesSkipNullEntries() {
        List<AppItem> items = new ArrayList<AppItem>();
        items.add(null);
        items.add(item("a"));
        items.add(item(" "));
        items.add(item("b"));

        assertEquals("[1, 3]", Arrays.toString(
                DockAppSlotLayout.visibleIndices(items, 2, Collections.<String>emptySet())));
    }

    // ---------------- 3. 宽度：按可见格数算 ----------------

    @Test
    public void rowWidthFollowsVisibleCellsNotConfiguredCells() {
        assertEquals("2 格可见 = 2 份宽", 96, DockAppSlotLayout.rowWidthPx(48, 2, 2));
        assertEquals("1 格可见 = 1 份宽（隐藏后收拢）", 48, DockAppSlotLayout.rowWidthPx(48, 1, 2));
        assertEquals("全部隐藏 = 0 宽，不留白条", 0, DockAppSlotLayout.rowWidthPx(48, 0, 2));
    }

    @Test
    public void rowWidthNeverExceedsTheCellCap() {
        assertEquals("可见数不会超过本段上限", 96, DockAppSlotLayout.rowWidthPx(48, 5, 2));
        assertEquals(0, DockAppSlotLayout.rowWidthPx(48, 5, -1));
        assertEquals(0, DockAppSlotLayout.rowWidthPx(-48, 2, 2));
    }

    @Test
    public void cellsAreClampedToTheCap() {
        assertEquals(0, DockAppSlotLayout.cellsOf(-3, 2));
        assertEquals(1, DockAppSlotLayout.cellsOf(1, 2));
        assertEquals(2, DockAppSlotLayout.cellsOf(2, 2));
        assertEquals("超过上限夹回去", 2, DockAppSlotLayout.cellsOf(9, 2));
        assertEquals(0, DockAppSlotLayout.cellsOf(2, 0));
    }

    /**
     * 1280dp 宽屏：应用段隐藏到 0 之后，Dock 固定项合计不越界。
     *
     * <p>按 160dpi（1dp = 1px）算，{@link DockBarView} 的可用内容宽 = 1280 − 左右外边距 24 − 内边距 16。
     */
    @Test
    public void dockTotalWidthFits1280dpAfterHiding() {
        int content = 1280 - 24 - 16;
        assertTrue("固定项（快捷 3 + 应用 2 + 组合 2×2）合计必须小于内容宽",
                cellTotal(3, 2) < content);
        assertTrue("应用段全隐藏后更宽裕", cellTotal(3, 0) < content);
        assertEquals("隐藏省下的宽度正好是一格一份", 96, cellTotal(3, 2) - cellTotal(3, 0));
    }

    /** 1280dp 下的 Dock 分配：应用段 0 格时，媒体宽格把省下的宽度全部接走。 */
    @Test
    public void mediaCellTakesTheWidthFreedByHiding() {
        int content = 1280 - 24 - 16;
        int cell = 48;
        int[] base = {cell * 3, DockAppSlotLayout.rowWidthPx(cell, 0, 2), cell * 2, cell * 2, 0};
        int[] widths = DockRowLayout.distribute(content, base,
                new int[]{0, 0, 0, 0, cell}, new float[]{0f, 0f, 0f, 0f, 1f});

        assertEquals("应用段不占宽", 0, widths[1]);
        int sum = 0;
        for (int width : widths) {
            assertTrue("不得出现负宽: " + width, width >= 0);
            sum += width;
        }
        assertEquals("合计仍正好铺满，不留缝也不溢出", content, sum);
        assertTrue("媒体宽格至少能放歌名", widths[4] >= cell * 4);
    }

    // ---------------- 4. 重排：隐藏项与未上屏项都不许丢 ----------------

    /** 只拖了可见的两格：其余项（含未安装的）按原顺序接在后面。 */
    @Test
    public void reorderKeepsHiddenAndOverflowItems() {
        List<AppItem> items = Apps.of("a", "b", "c", "d");
        List<AppItem> after = DockAppSlotLayout.reorder(items, new int[]{2, 0});

        assertEquals("长度不变（配置一格都不丢）", 4, after.size());
        assertEquals("[c, a, b, d]", labelList(after));
    }

    /** 装回来之后那一格必须还在原位（派单 §3 第 3 条）。 */
    @Test
    public void hiddenSlotSurvivesReorderSoItCanComeBack() {
        List<AppItem> items = Apps.of("a", "b", "c", "d");
        // b 未安装（隐藏），可见的是 a / c，用户把两者换位
        List<AppItem> after = DockAppSlotLayout.reorder(items, new int[]{2, 0});

        assertTrue("未安装的 b 仍在配置里，装回来就能出现", labelList(after).contains("b"));
        assertEquals("c", after.get(0).getPackageName());
        assertEquals("a", after.get(1).getPackageName());
        assertEquals("2 格之后的项也留在配置里", "d", after.get(3).getPackageName());
    }

    @Test
    public void reorderWithNoVisibleCellsChangesNothing() {
        List<AppItem> items = Apps.of("a", "b");
        assertEquals("[a, b]", labelList(DockAppSlotLayout.reorder(items, new int[0])));
    }

    @Test
    public void reorderIgnoresOutOfRangeAndDuplicateIndices() {
        List<AppItem> items = Apps.of("a", "b", "c");
        List<AppItem> after = DockAppSlotLayout.reorder(items, new int[]{7, 1, 1, -2});

        assertEquals("越界与重复下标都不许丢项", 3, after.size());
        assertEquals("[b, a, c]", labelList(after));
    }

    @Test
    public void reorderHandlesNullInputs() {
        assertEquals(0, DockAppSlotLayout.reorder(null, new int[]{0}).size());
        assertEquals("[a]", labelList(DockAppSlotLayout.reorder(Apps.of("a"), null)));
    }

    // ---------------- 工具 ----------------

    /** 一格一份宽 = 48dp；{@code total} 为「格数」而非像素。 */
    private static int cellTotal(int quickCells, int appCells) {
        int cell = 48;
        int combo = 96;
        return cell * quickCells + DockAppSlotLayout.rowWidthPx(cell, appCells, 2) + combo * 2;
    }

    private static AppItem item(String pkg) {
        return new AppItem(pkg, null, pkg);
    }

    private static List<String> pkgs(String... names) {
        return Arrays.asList(names);
    }

    private static String labelList(List<AppItem> items) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(items.get(i).getPackageName());
        }
        return out.append(']').toString();
    }

    private static AppIcons.Source sourceReturning(final Drawable icon) {
        return new AppIcons.Source() {
            @Override
            public Drawable load(String packageName) {
                return icon;
            }
        };
    }

    private static AppIcons.Source throwingSource(final Exception error) {
        return new AppIcons.Source() {
            @Override
            public Drawable load(String packageName) throws Exception {
                throw error;
            }
        };
    }

    /** 造清单的小工具（避免每处都写三参构造）。 */
    private static final class Apps {
        static List<AppItem> of(String... names) {
            List<AppItem> out = new ArrayList<AppItem>();
            for (String name : names) {
                out.add(item(name));
            }
            return out;
        }
    }
}
