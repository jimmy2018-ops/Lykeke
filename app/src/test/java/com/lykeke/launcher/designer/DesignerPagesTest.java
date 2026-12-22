package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>测的是「哪一页存在哪个键里」</b>：分页最容易错的地方不是界面，
 * 是「老配置还读不读得回来」与「翻页翻到底会不会串页」。前者决定升级有没有丢用户数据，
 * 后者决定用户看到的版式对不对。两条都在这里钉住。
 */
public class DesignerPagesTest {

    private static final String BASE_KEY = "designer_tiles_0";

    // ---------------- 1. 页号合法性 ----------------

    /** 第 0 页起，共 3 页。 */
    @Test
    public void threePagesStartingAtZero() {
        assertTrue(DesignerPages.isValidPage(0));
        assertTrue(DesignerPages.isValidPage(1));
        assertTrue(DesignerPages.isValidPage(2));
        assertEquals(3, DesignerPages.MAX_PAGES);
    }

    /** 越界不合法，收敛后回到第 0 页。 */
    @Test
    public void outOfRangePagesFallBackToFirst() {
        assertEquals(0, DesignerPages.normalizePage(-1));
        assertEquals(0, DesignerPages.normalizePage(3));
        assertEquals(0, DesignerPages.normalizePage(999));
        assertEquals(1, DesignerPages.normalizePage(1));
    }

    // ---------------- 2. 翻页：回绕 ----------------

    /** 向右翻：0 → 1 → 2 → 0。 */
    @Test
    public void steppingForwardWraps() {
        assertEquals(1, DesignerPages.step(0, 1));
        assertEquals(2, DesignerPages.step(1, 1));
        assertEquals(0, DesignerPages.step(2, 1));
    }

    /** 向左翻：0 → 2 → 1 → 0。 */
    @Test
    public void steppingBackwardWraps() {
        assertEquals(2, DesignerPages.step(0, -1));
        assertEquals(1, DesignerPages.step(2, -1));
        assertEquals(0, DesignerPages.step(1, -1));
    }

    /** 方向为 0 时不动。 */
    @Test
    public void zeroDirectionKeepsPage() {
        assertEquals(1, DesignerPages.step(1, 0));
    }

    /** 从脏页号出发也能翻到合法页（不卡在非法值上）。 */
    @Test
    public void dirtyPageStillSteps() {
        int next = DesignerPages.step(99, 1);
        assertTrue(DesignerPages.isValidPage(next));
    }

    // ---------------- 3. 落盘键：第 0 页零迁移 ----------------

    /** 第 0 页的键与老版本<b>逐字节相同</b>（这是「不丢用户配置」的全部依据）。 */
    @Test
    public void firstPageKeepsTheOriginalKey() {
        assertEquals(BASE_KEY, DesignerPages.keyFor(BASE_KEY, 0));
    }

    /** 第 1、2 页各带自己的后缀。 */
    @Test
    public void laterPagesGetTheirOwnKeys() {
        assertEquals(BASE_KEY + "_p1", DesignerPages.keyFor(BASE_KEY, 1));
        assertEquals(BASE_KEY + "_p2", DesignerPages.keyFor(BASE_KEY, 2));
    }

    /** 三页的键互不相同（撞键会让两页互相覆盖）。 */
    @Test
    public void keysAreDistinct() {
        List<String> keys = DesignerPages.keysFor(BASE_KEY);
        assertEquals(3, keys.size());
        assertTrue(!keys.get(0).equals(keys.get(1)));
        assertTrue(!keys.get(1).equals(keys.get(2)));
        assertTrue(!keys.get(0).equals(keys.get(2)));
    }

    /** 不支持设计器的模式（baseKey 为 null）返回 null，调用方据此跳过。 */
    @Test
    public void nullBaseKeyYieldsNull() {
        assertNull(DesignerPages.keyFor(null, 0));
        assertNull(DesignerPages.keyFor(null, 2));
        assertEquals(0, DesignerPages.keysFor(null).size());
    }

    /** 越界页号先收敛再出键，不会拼出一个没人读的键。 */
    @Test
    public void dirtyPageUsesFirstPageKey() {
        assertEquals(BASE_KEY, DesignerPages.keyFor(BASE_KEY, 9));
        assertEquals(BASE_KEY, DesignerPages.keyFor(BASE_KEY, -3));
    }

    // ---------------- 4. 反解：键属于哪一页 ----------------

    /** 三个键各自反解回自己的页。 */
    @Test
    public void pageOfRoundTrips() {
        for (int page : DesignerPages.allPages()) {
            String key = DesignerPages.keyFor(BASE_KEY, page);
            assertEquals(page, DesignerPages.pageOf(BASE_KEY, key));
        }
    }

    /** 认不出的键按第 0 页处理（宁可多显示一页，也不把用户的版式藏起来）。 */
    @Test
    public void unknownKeyFallsBackToFirstPage() {
        assertEquals(0, DesignerPages.pageOf(BASE_KEY, "something_else"));
        assertEquals(0, DesignerPages.pageOf(BASE_KEY, BASE_KEY));
        assertEquals(0, DesignerPages.pageOf(BASE_KEY, BASE_KEY + "_pX"));
        assertEquals(0, DesignerPages.pageOf(BASE_KEY, null));
        assertEquals(0, DesignerPages.pageOf(null, BASE_KEY));
    }

    /** 后缀页号越界的键也回到第 0 页。 */
    @Test
    public void outOfRangeSuffixFallsBackToFirstPage() {
        assertEquals(0, DesignerPages.pageOf(BASE_KEY, BASE_KEY + "_p9"));
    }

    // ---------------- 5. 页表与读数 ----------------

    /** 全部页号是 0、1、2。 */
    @Test
    public void allPagesAreZeroThroughTwo() {
        int[] pages = DesignerPages.allPages();
        assertEquals(3, pages.length);
        assertEquals(0, pages[0]);
        assertEquals(1, pages[1]);
        assertEquals(2, pages[2]);
    }

    /** 读数带「当前 / 总数」，用户知道还有几页。 */
    @Test
    public void describeShowsCurrentAndTotal() {
        assertEquals("第 1 / 3 页", DesignerPages.describe(0));
        assertEquals("第 3 / 3 页", DesignerPages.describe(2));
        assertEquals("第 1 / 3 页", DesignerPages.describe(99));
    }
}
