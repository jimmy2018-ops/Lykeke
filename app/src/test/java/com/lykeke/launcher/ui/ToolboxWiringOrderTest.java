package com.lykeke.launcher.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ToolboxTiles;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p>派单验收要求：「{@code ToolboxTiles.all()} 顺序与装配后磁贴顺序逐一相等」。
 *
 * <p>装配本身要真实 Context（inflate 磁贴），JVM 上没有；能在这里固定下来的是<b>装配所依据的顺序</b>：
 * 装配层按 {@link ToolboxWiring#installOrder()} 逐项建磁贴、网格按
 * {@link ToolboxGrid#rows} 行优先摊平，两处都不重排。因此本测试把三件事串起来核对——
 * 目录顺序、装配顺序、网格摊平后的格位顺序——三者一旦有一处偷偷排序，方向键就会跳格。
 */
public class ToolboxWiringOrderTest {

    @Test
    public void installOrderMatchesTheCatalogExactly() {
        List<ToolboxTiles.Tile> catalog = ToolboxTiles.all();
        String[] expected = new String[catalog.size()];
        for (int i = 0; i < catalog.size(); i++) {
            expected[i] = catalog.get(i).id;
        }
        assertArrayEquals("装配顺序必须与 all() 逐一相等", expected,
                ToolboxWiring.installOrder());
    }

    @Test
    public void installOrderIsNotSortedAlphabetically() {
        // 一旦有人图省事对 id 排序，磁贴顺序就会与设计顺序不同，这条会立刻变红
        String[] ids = ToolboxWiring.installOrder();
        boolean sorted = true;
        for (int i = 1; i < ids.length; i++) {
            if (ids[i - 1].compareTo(ids[i]) > 0) {
                sorted = false;
                break;
            }
        }
        assertTrue("装配顺序不该是字母序（那说明被重排过）", !sorted);
    }

    @Test
    public void gridKeepsInstallOrderOnTheTargetScreen() {
        String[] ids = ToolboxWiring.installOrder();
        int[][] table = ToolboxGrid.rows(ids.length, ToolboxGrid.columnCount(1024));
        int cursor = 0;
        for (int[] row : table) {
            for (int index : row) {
                assertEquals("格位 " + cursor + " 放错了磁贴", ids[cursor], ids[index]);
                cursor++;
            }
        }
        assertEquals("摊平后必须覆盖每一块磁贴", ids.length, cursor);
    }

    @Test
    public void gridKeepsInstallOrderOnANarrowScreen() {
        String[] ids = ToolboxWiring.installOrder();
        int[][] table = ToolboxGrid.rows(ids.length, ToolboxGrid.columnCount(600));
        int cursor = 0;
        for (int[] row : table) {
            for (int index : row) {
                assertEquals(ids[cursor], ids[index]);
                cursor++;
            }
        }
        assertEquals(ids.length, cursor);
    }

    @Test
    public void everyCatalogTileIdCanBeLocatedByTheWiring() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            assertNotNull(tile.id);
            assertTrue("装配层找不到磁贴 " + tile.id, ToolboxTiles.indexOf(tile.id) >= 0);
        }
    }
}
