package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ToolboxTiles;

import org.junit.Test;

/**
 *
 * 把动作控件的解析排在「视图已被搬进磁贴」之后，{@code findViewById} 于是返回 null，
 * 磁贴拿到的确认动作与触摸开关同时失效。修法把装配顺序改正、并把「纯入口磁贴」的判定
 * 从「比 View 引用」换成「比资源 id」——{@link ToolboxWiring#isEntryOnlyTile(int, int)}。
 *
 * <p><b>为什么在 JVM 上核</b>：装配本身要真 Context（inflate 磁贴），JVM 上没有；
 * 但「对照表里 18 条是否都在、两边的资源 id 是否都有效、两类磁贴是否都存在」全是纯数据，
 * 可以在这里逐条盯死。有人删一条对照项、把某个 actionId 写成 0、或把整表改成同一种，
 * 这几条会立刻变红。
 */
public class ToolboxWiringBindingTest {

    /** 对照表里每一块磁贴都必须能查到对照项，且两边的资源 id 都非 0。 */
    @Test
    public void everyCatalogTileHasABindingWithBothResourceIds() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            ToolboxWiring.Binding binding = ToolboxWiring.bindingOf(tile.id);
            assertNotNull("磁贴 " + tile.id + " 在对照表里查不到", binding);
            assertTrue("磁贴 " + tile.id + " 的内容源 id 无效",
                    binding.contentId() != 0);
            assertTrue("磁贴 " + tile.id + " 的确认动作 id 无效",
                    binding.actionId() != 0);
        }
    }

    /** 对照表不多不少：逐项走一遍稳定标识序列，每项都命中。 */
    @Test
    public void bindingOfHitsEveryCatalogIdWithoutException() {
        String[] ids = ToolboxTiles.ids();
        assertTrue("磁贴目录不该是空的", ids.length > 0);
        for (int i = 0; i < ids.length; i++) {
            assertNotNull("第 " + i + " 项 " + ids[i] + " 查不到对照项",
                    ToolboxWiring.bindingOf(ids[i]));
        }
    }

    /** 未登记的标识与 null 都该返回 null（退化成纯展示块，不许崩）。 */
    @Test
    public void bindingOfReturnsNullForUnknownOrMissingId() {
        assertEquals(null, ToolboxWiring.bindingOf(null));
        assertEquals(null, ToolboxWiring.bindingOf(""));
        assertEquals(null, ToolboxWiring.bindingOf("no_such_tile_id"));
    }

    /** 同一个 id 反复查必须拿到同一条对照项（对照表是定稿表，不是每次现造）。 */
    @Test
    public void bindingOfIsStableForTheSameId() {
        for (String id : ToolboxTiles.ids()) {
            assertTrue("同一 id 两次查到不同对照项：" + id,
                    ToolboxWiring.bindingOf(id) == ToolboxWiring.bindingOf(id));
        }
    }

    /** 内容源与动作是同一资源 id ＝ 纯入口磁贴。 */
    @Test
    public void isEntryOnlyTileIsTrueWhenBothIdsMatch() {
        assertTrue(ToolboxWiring.isEntryOnlyTile(42, 42));
    }

    /** 两个不同的资源 id ＝ 内容型磁贴，不吃整块点按。 */
    @Test
    public void isEntryOnlyTileIsFalseWhenIdsDiffer() {
        assertFalse(ToolboxWiring.isEntryOnlyTile(42, 43));
        assertFalse(ToolboxWiring.isEntryOnlyTile(43, 42));
    }

    /** 0 是「没登记」而不是一个真资源 id，两边都 0 不许被当成纯入口磁贴。 */
    @Test
    public void isEntryOnlyTileIsFalseForUnregisteredIds() {
        assertFalse(ToolboxWiring.isEntryOnlyTile(0, 0));
        assertFalse(ToolboxWiring.isEntryOnlyTile(0, 42));
        assertFalse(ToolboxWiring.isEntryOnlyTile(42, 0));
    }

    /** 两类磁贴都必须存在：整表被改成同一种，等于把一类交互整批做废。 */
    @Test
    public void bindingTableContainsBothEntryOnlyAndContentTiles() {
        int entryOnly = 0;
        int contentful = 0;
        for (String id : ToolboxTiles.ids()) {
            ToolboxWiring.Binding binding = ToolboxWiring.bindingOf(id);
            assertNotNull(binding);
            if (ToolboxWiring.isEntryOnlyTile(binding.contentId(), binding.actionId())) {
                entryOnly++;
            } else {
                contentful++;
            }
        }
        assertTrue("对照表里一块纯入口磁贴都没有", entryOnly > 0);
        assertTrue("对照表里一块内容型磁贴都没有", contentful > 0);
        assertEquals("两类磁贴数之和必须等于磁贴总数",
                ToolboxTiles.ids().length, entryOnly + contentful);
    }

    /** 对照表不多不少：一条一块<b>登记过的</b>磁贴（含隐藏项）。 */
    @Test
    public void bindingTableHasExactlyOneEntryPerCatalogTile() {
        int registered = ToolboxTiles.all().size() + ToolboxTiles.hidden().size();
        assertEquals("对照表条数必须等于登记磁贴数（含隐藏项）：多一条会让装配错位，"
                        + "少一条会让某块磁贴的确认键整块失效、隐藏块也收不起来",
                registered, ToolboxWiring.bindingCount());
    }

    /**
     *
     * <p>装配层的 {@code collapseHiddenContents} 是靠对照表里的 {@code contentId} 找到
     * 「已经没人搬的那块内容源」，把它 setVisibility(GONE) 的。对照表里没有这一条，
     * 那块「接口侦察」按钮就会孤零零留在网格下方——磁贴没建，但按钮还在、还能点。
     */
    @Test
    public void hiddenTileKeepsItsBindingSoTheStrayBlockCanBeCollapsed() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.hidden()) {
            ToolboxWiring.Binding binding = ToolboxWiring.bindingOf(tile.id);
            assertNotNull("隐藏磁贴 " + tile.id + " 在对照表里查不到，孤儿块收不起来", binding);
            assertTrue("隐藏磁贴 " + tile.id + " 缺内容源 id，收不起来", binding.contentId() != 0);
        }
    }
}
