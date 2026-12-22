package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * 键名）。本轮把翻页键接进 {@code DesignerKeyRoute} 之后，真正会被用户触发的路径变成
 * 两条合起来就是死键：覆盖层只在编辑态出现、控制器又只在非编辑态认页。
 *
 * {@code exitEditMode(true)} 把当前页落盘，再换页号、再 {@code enterEditMode()} 在目标页
 * 重建回滚快照。本类因此钉四件事（对应裁决 §4 的 1 / 2 / 3 / 6）：
 * <ol>
 *   <li>编辑态翻页真的换页（且换完还在编辑态）；</li>
 *   <li>换页后的「返回」只回滚新页，不把旧页清单还回去；</li>
 *   <li>换页前那一页的改动已经落盘（杀进程重开还在）；</li>
 *   <li>0→1→2→0 回绕，各页各存各的键。</li>
 * </ol>
 */
public class DesignerPageWiringTest {

    private static final String KEY_P0 = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_WALLPAPER;
    private static final String KEY_P1 = KEY_P0 + "_p1";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private DesignerController newController() {
        return new DesignerController(storage, CapabilityGate.forTest(19));
    }

    private static String idsOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(tile.id());
        }
        return sb.toString();
    }

    // ---------------- 1. 编辑态换页（裁决 §4 第 1 / 2 / 3 / 6 条） ----------------

    /**
     * 裁决 §4 第 1 条：编辑态按 {@code PAGE_DOWN} 真的换到第 1 页，且仍在编辑态。
     *
     * <p><b>这条是替换来的，不是新加的</b>：返工前这里断言的是「编辑态里翻页一步都不走」，
     * 那条断言钉的正是裁决判定的死键（覆盖层要 {@code isEditing()}、控制器要
     * 旧断言与新口径直接冲突，因此<b>改写</b>为新口径的断言——没有删测试，用例数不减。
     */
    @Test
    public void editingPageStepCommitsTheCurrentPageAndMovesToTheNextOne() {
        DesignerController c = newController();
        c.enterEditMode();
        assertTrue("先确认真的在编辑态", c.isEditMode());

        assertEquals("编辑态下 PAGE_DOWN 必须真的换到第 1 页", 1, c.stepPage(1));
        assertTrue("换页 = 提交当前页，编辑态必须保住（用户还要接着编第 1 页）", c.isEditMode());
        assertEquals("再按一次到第 2 页", 2, c.stepPage(1));
        assertEquals("到底回绕到第 0 页", 0, c.stepPage(1));
        assertEquals("反向到底回绕到最后一页", 2, c.stepPage(-1));
        assertTrue(c.isEditMode());
    }

    /**
     * 裁决 §4 第 2 条：在第 1 页改一块磁贴 → 按返回，第 1 页恢复成<b>换页那一刻</b>的样子，
     * 而不是 p0 的清单。
     *
     * <p>判据取「换页那一刻 p1 是什么样」而不是「p1 的出厂样子」：两者在本测试里恰好相同，
     * 但只有前者能证明快照是从<b>新页</b>重建的——若控制器偷懒没重建快照，带过来的会是
     * p0 的清单（顺序与 p1 不同，断言立刻红）。
     */
    @Test
    public void backAfterPagingRollsBackOnlyTheNewPage() {
        DesignerController c = newController();
        c.stepPage(1);                       // 非编辑态先到第 1 页
        String p1AtCancel = idsOf(c.tiles(0, 1));

        c.enterEditMode();
        c.moveTile(0, 3);                    // 在第 1 页改一块
        assertFalse("改动必须真的发生（否则这条测的是空气）",
                p1AtCancel.equals(idsOf(c.tiles(0, 1))));

        c.exitEditMode(false);               // 返回
        assertEquals("第 1 页恢复成换页那一刻的样子", p1AtCancel, idsOf(c.tiles(0, 1)));
        assertEquals("第 0 页一个字节都不能被这次回滚碰到",
                "music,weather,tire,clock,mileage,energy,widget,combined", idsOf(c.tiles(0, 0)));
    }

    /**
     * 裁决 §4 第 2 条的<b>换页版本</b>：在 p1 编辑 → 按 PAGE_DOWN 换到 p2 → 按返回，
     * 放弃的只能是 p2，p1 在换页那一刻已经提交。
     *
     * <p>这一条是裁决 §3.2 那句「返回仍然只作用于当前页」的直接断言：
     * 换页前改的 p1 必须还在，换页后改的 p2 必须被回滚。
     */
    @Test
    public void pageSwitchedAwayIsCommittedWhileBackStillCancelsOnlyTheNewPage() {
        DesignerController c = newController();
        c.stepPage(1);
        c.enterEditMode();
        c.moveTile(0, 3);                    // p1 上改一块
        String p1Edited = idsOf(c.tiles(0, 1));

        assertEquals("换页到第 2 页", 2, c.stepPage(1));
        c.moveTile(1, 4);                    // 在 p2 上改一块，然后按返回
        c.exitEditMode(false);

        assertEquals("p1 的改动必须还在（换页即提交）", p1Edited, idsOf(c.tiles(0, 1)));
        assertEquals("p2 必须被回滚成它自己换页那一刻的样子",
                "music,weather,tire,clock,mileage,energy,widget,combined", idsOf(c.tiles(0, 2)));
        assertEquals("p1 那次提交必须真的落盘（不只是内存里还在）", p1Edited,
                idsOf(newController().tiles(0, 1)));
    }

    /**
     * 裁决 §4 第 3 条：在第 0 页改一块磁贴 → 按 {@code PAGE_DOWN} → 杀进程重开，
     * 第 0 页的改动<b>还在盘上</b>。
     *
     * <p>「杀进程重开」在单测里就是<b>新建一个控制器读同一份存储</b>——
     * 内存态一律不继承，读到的只可能来自落盘。
     */
    @Test
    public void pageZeroEditsSurviveARestartAfterPagingAway() {
        DesignerController c = newController();
        c.enterEditMode();
        c.moveTile(0, 3);                    // 第 0 页上改一块
        String p0Edited = idsOf(c.tiles(0, 0));

        assertEquals("按 PAGE_DOWN 换页", 1, c.stepPage(1));

        DesignerController restarted = newController();
        assertEquals("第 0 页的改动必须已经在盘上", p0Edited,
                idsOf(restarted.tiles(0, 0)));
    }

    /** 裁决 §4 第 6 条：0→1→2→0 回绕，且每页各存各的键（换页提交不串到别的页）。 */
    @Test
    public void everyPageKeepsItsOwnKeyAcrossAWrappingWalk() {
        DesignerController c = newController();
        c.stepPage(1);
        assertEquals("起点在第 1 页", 1, c.currentPage());

        // 三页各改一处、各提交一次，正好走完 1 → 2 → 0 一圈
        c.enterEditMode();
        c.moveTile(0, 3);
        assertEquals("第一次换页到第 2 页", 2, c.stepPage(1));
        c.moveTile(0, 4);
        assertEquals("第二次换页回绕到第 0 页", 0, c.stepPage(1));
        c.moveTile(0, 5);
        c.exitEditMode(true);

        DesignerController restarted = newController();
        String[] seen = {
                idsOf(restarted.tiles(0, 0)),
                idsOf(restarted.tiles(0, 1)),
                idsOf(restarted.tiles(0, 2)),
        };
        assertFalse("三页不能是同一份清单（各页各存各的键）",
                seen[0].equals(seen[1]) || seen[1].equals(seen[2]) || seen[0].equals(seen[2]));
    }

    @Test
    public void rollbackInPageOneDoesNotTouchPageZero() {
        DesignerController c = newController();
        String p0Before = idsOf(c.tiles(0, 0));

        // 到第 1 页改一点东西再放弃
        c.stepPage(1);
        c.enterEditMode();
        c.moveTile(0, 2);
        c.exitEditMode(false);

        assertEquals("第 0 页一个字没动", p0Before, idsOf(c.tiles(0, 0)));
    }

    @Test
    public void saveInPageOneDoesNotWritePageZeroKey() {
        DesignerController c = newController();
        c.stepPage(1);
        c.enterEditMode();
        c.moveTile(0, 2);
        c.exitEditMode(true);

        assertNotNull("第 1 页自己的键必须写出来", prefs.getString(KEY_P1, null));
        assertNull("绝不能顺手写第 0 页的键", prefs.getString(KEY_P0, null));
    }

    // ---------------- 2. 非编辑态翻页与回绕 ----------------

    @Test
    public void pagingWrapsZeroToTwoAndBack() {
        DesignerController c = newController();

        assertEquals(1, c.stepPage(1));
        assertEquals(2, c.stepPage(1));
        assertEquals("到底回绕到第 0 页", 0, c.stepPage(1));
        assertEquals("向上到底回绕到最后一页", 2, c.stepPage(-1));
    }

    @Test
    public void eachPageOwnsItsOwnTileList() {
        DesignerController c = newController();
        c.stepPage(1);
        c.moveTile(0, 2);              // 非编辑态：立即落盘到 p1

        DesignerController restarted = newController();
        assertEquals("p0 仍是出厂顺序", "music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(restarted.tiles(0, 0)));
        assertEquals("p1 记住了换位", "weather,tire,music,clock,mileage,energy,widget,combined",
                idsOf(restarted.tiles(0, 1)));
    }

    @Test
    public void pageZeroKeyIsByteIdenticalToBeforePaging() {
        DesignerController c = newController();
        c.toggleVisible(0);

        assertTrue("第 0 页的键名不带后缀（老用户零迁移）", prefs.contains(KEY_P0));
        assertEquals("music:0:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                        + "widget:0:3,combined:0:3",
                prefs.getString(KEY_P0, null));
        assertNull("没翻过页就不该产生 _p1 键", prefs.getString(KEY_P1, null));
    }

    // ---------------- 3. 只翻页不假定模式 ----------------

    @Test
    public void pagingDoesNotChangeTheMode() {
        DesignerController c = newController();
        c.setMode(IDesignerController.MODE_VEHICLE);
        c.stepPage(1);

        assertEquals("切页不改模式", IDesignerController.MODE_VEHICLE, c.currentMode());
        assertEquals("车辆模式也有自己的第 1 页", 1, c.currentPage());
    }

    @Test
    public void zeroDirectionIsANoOp() {
        DesignerController c = newController();
        c.stepPage(1);
        int before = c.currentPage();

        assertEquals("方向 0 不动", before, ((DesignerController) c).stepPage(0));
    }

    @Test
    public void dirtyPageValueNormalizesToFirst() {
        DesignerController c = newController();
        c.setPage(99);
        assertEquals("越界页号收敛到第 0 页", 0, c.currentPage());
        assertFalse(c.isEditMode());
    }

    // ---------------- 4. 裁决 §4 第 4 / 7 条（既有语义不许回归） ----------------

    /**
     * 裁决 §4 第 4 条：第 0 页落盘键与改前<b>逐字节相同</b>。
     *
     * <p>本条在<b>编辑态换页之后</b>再断言一次，不只是非编辑态：新路径会额外触发一次
     * {@code exitEditMode(true)} 写盘，若那一次顺手把页后缀或格式换了，这里立刻红。
     */
    @Test
    public void pageZeroKeyStaysByteIdenticalEvenAfterPagingInsideEditMode() {
        DesignerController c = newController();
        c.enterEditMode();
        c.toggleVisible(0);                       // 第 0 页改一块
        c.stepPage(1);                            // 换页 → 触发一次保存
        c.exitEditMode(true);

        assertEquals("第 0 页的键名与内容必须与改前逐字节相同",
                "music:0:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                        + "widget:0:3,combined:0:3",
                prefs.getString(KEY_P0, null));
    }

    /**
     * 裁决 §4 第 7 条：非编辑态按 {@code PAGE} 键仍交回系统。
     *
     * <p>判据在覆盖层：{@code DesignerOverlayView.stepPage} 的第一道门仍是
     * {@code isEditing()}，非编辑态一律返回 false——本条从控制器侧证明「非编辑态翻页
     * 不触发任何写盘」，与覆盖层那道门合起来就是「按键交回系统」。
     */
    @Test
    public void pagingOutsideEditModeWritesNothing() {
        DesignerController c = newController();
        int commitsBefore = prefs.getCommitCount();
        c.stepPage(1);

        assertEquals("非编辑态翻页只是切页，不写盘", commitsBefore, prefs.getCommitCount());
        assertEquals(1, c.currentPage());
    }
}
