package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.INavBarController;
import com.lykeke.launcher.desktop.NavBarController;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * Dock 设计器（{@link DockDesigner}）单测。
 *
 * <p>覆盖本轮验收要求的全部数据面：
 * <ol>
 *   <li><b>顺序变更落盘且重开还在</b>——换位后确认，<b>重新构造一个控制器</b>（模拟熄火重启）
 *       仍能读出同样的顺序与类型；</li>
 *   <li><b>Dock 与桌面磁贴互不干扰</b>——同一个 SharedPreferences 里同时放磁贴串与槽位串，
 *       改一边，另一边逐字节不动；</li>
 *   <li><b>取消要回滚</b>——放弃时闪存里一个字节都不变；</li>
 *   <li><b>类型循环与配额</b>——时间 / 歌词各最多 1 个，占满时跳过；</li>
 *   <li><b>可编辑范围</b>——宿主给的下标清单决定方向键能走到哪几格。</li>
 * </ol>
 * 全部跑在 JVM 上：用 {@link InMemorySharedPreferences} 顶替真实闪存，不实例化任何 View。
 */
public class DockDesignerTest {

    /** 壁纸模式的磁贴落盘键（与 {@code DesignerController.keyOf(MODE_WALLPAPER)} 同值）。 */
    private static final String TILE_KEY = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_WALLPAPER;

    /** 出厂磁贴串：只要它不被 Dock 的写盘牵动，就说明两套配置互相独立。 */
    private static final String TILE_SEED = "music:1:3,weather:1:3,tire:1:3,clock:0:1";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private NavBarController navBar;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        navBar = newNavBar();
    }

    /** API 19 起槽位管理属 FEATURE_BASE，恒可用。 */
    private static ICapabilityGate baseAvailable() {
        return CapabilityGate.forTest(19);
    }

    /** 新建一个控制器实例：与「熄火断电后重新开机」等价，用来验落盘真的写进了闪存。 */
    private NavBarController newNavBar() {
        return new NavBarController(SettingsStores.adapt(storage), baseAvailable());
    }

    /** 落盘的槽位串；没写过返回 null。 */
    private String persistedSlots() {
        return prefs.getString(NavBarController.KEY_SLOTS, null);
    }

    // ---------------- 1. 顺序变更落盘，重开还在 ----------------

    @Test
    public void moveThenSavePersistsOrderAndSurvivesRestart() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue("默认选出首槽", designer.enter());
        assertEquals(0, designer.selectedIndex());

        // 把首槽（360）往右挪一格：360 与 home 互换
        assertTrue(designer.move(1));
        assertEquals("选中态跟着被移动的槽位走", 1, designer.selectedIndex());
        assertNull("确认之前一个字节都不该写盘", persistedSlots());

        designer.exit(true);
        assertEquals("action:home,action:camera360,action:media,action:apps", persistedSlots());

        // 模拟熄火重启：新实例必须读出同一份顺序
        NavBarController reopened = newNavBar();
        assertEquals(INavBarController.ACTION_HOME, reopened.actionAt(0));
        assertEquals(INavBarController.ACTION_360, reopened.actionAt(1));
        assertEquals(INavBarController.ACTION_MEDIA, reopened.actionAt(2));
        assertEquals(INavBarController.ACTION_APPS, reopened.actionAt(3));
    }

    @Test
    public void typeChangeThenSavePersistsAndSurvivesRestart() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        // 进编辑态后选中落在首槽，所以这一次循环改的是槽位 0
        assertTrue("动作 → 时间", designer.cycleType());
        designer.exit(true);

        assertEquals("时间槽载荷恒为空串",
                "clock:,action:home,action:media,action:apps", persistedSlots());

        NavBarController reopened = newNavBar();
        assertEquals(INavBarController.SLOT_TYPE_CLOCK, reopened.typeAt(0));
        assertNull("时间槽没有可执行动作", reopened.actionAt(0));
    }

    // ---------------- 2. Dock 与桌面磁贴互不干扰 ----------------

    @Test
    public void dockSaveDoesNotTouchDesktopTileConfig() {
        prefs.edit().putString(TILE_KEY, TILE_SEED).commit();
        String before = prefs.getString(TILE_KEY, null);

        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        assertTrue(designer.move(1));
        assertTrue(designer.cycleType());
        designer.exit(true);

        assertEquals("改 Dock 不得动桌面磁贴串", before, prefs.getString(TILE_KEY, null));
        assertEquals("action:home,clock:,action:media,action:apps", persistedSlots());
    }

    @Test
    public void desktopTileSaveDoesNotTouchDockSlots() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        assertTrue(designer.move(1));
        designer.exit(true);
        String dockBefore = persistedSlots();

        // 磁贴侧改一次版式（换顺序 + 切显隐），落盘路径完全不同
        DesignerController tiles = new DesignerController(storage, baseAvailable());
        tiles.moveTile(0, 1);
        tiles.toggleVisible(0);

        assertEquals("改桌面磁贴不得动 Dock 槽位串", dockBefore, persistedSlots());
        assertTrue("磁贴侧确实写了盘（否则上一条断言等于没验）",
                prefs.getString(TILE_KEY, null) != null);
    }

    @Test
    public void dockEditDoesNotLeakIntoDesktopSelectedTile() {
        DesignerController tiles = new DesignerController(storage, baseAvailable());
        tiles.selectTile(2);
        int tileSelection = tiles.selectedIndex();

        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        assertTrue(designer.move(1));
        designer.exit(true);
        assertEquals("两套选中态各归各的", tileSelection, tiles.selectedIndex());
    }

    // ---------------- 3. 取消回滚 ----------------

    @Test
    public void cancelRollsBackBothOrderAndType() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        assertTrue(designer.move(1));
        assertTrue(designer.cycleType());
        designer.exit(false);

        assertEquals("回滚后顺序照旧", INavBarController.ACTION_360, navBar.actionAt(0));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, navBar.typeAt(0));
        assertNull("取消不得落盘", persistedSlots());
    }

    @Test
    public void cancelAfterSaveKeepsTheSavedValue() {
        DockDesigner first = new DockDesigner(navBar);
        assertTrue(first.enter());
        assertTrue(first.move(1));
        first.exit(true);
        String saved = persistedSlots();
        assertEquals("action:home,action:camera360,action:media,action:apps", saved);

        // 第二轮改完放弃：闪存里必须还是第一轮那一份
        DockDesigner second = new DockDesigner(navBar);
        assertTrue(second.enter());
        assertTrue("把首槽再往右挪一次", second.move(1));
        second.exit(false);

        assertEquals("取消不得改动上一轮已存的结果", saved, persistedSlots());
        assertEquals("内存里也回滚了", INavBarController.ACTION_HOME, navBar.actionAt(0));
    }

    // ---------------- 4. 类型循环与配额 ----------------

    /**
     * 类型循环按 {@code INavBarController.SLOT_TYPE_ORDER} 走。
     *
     * 动作 → 时间 → 歌词 → 媒体 → 温度 → 风量 → 图标 → 分隔 → 空位 → 动作。
     * 顺序表只有一份定义，本测试钉住「首尾相接」与「九档都翻得到」两件事。
     */
    @Test
    public void typeCyclesThroughAllNineTypesInOrder() {
        String[] order = INavBarController.SLOT_TYPE_ORDER;
        assertEquals("早期迭代起共 9 种槽位类型", 9, order.length);
        for (int i = 0; i < order.length; i++) {
            assertEquals("第 " + i + " 档的下一档必须是顺序表里的下一个",
                    order[(i + 1) % order.length], DockDesigner.nextType(order[i]));
        }
        assertEquals("首档仍是动作", INavBarController.SLOT_TYPE_ACTION, order[0]);
        assertEquals("未知类型从头开始，不卡住",
                INavBarController.SLOT_TYPE_ACTION, DockDesigner.nextType("nope"));
        assertEquals(-1, DockDesigner.indexOfType(null));
    }

    @Test
    public void cycleSkipsTheTypeThatIsAlreadyTaken() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        // 用 selectCell 只挪光标（move 会连内容一起换，那就验不到配额了）
        assertTrue(designer.selectCell(1));
        assertTrue("动作 → 时间", designer.cycleType());
        assertEquals("时间槽落在槽位 1", INavBarController.SLOT_TYPE_CLOCK, navBar.typeAt(1));
        assertTrue(designer.selectCell(0));
        assertEquals(0, designer.selectedIndex());

        // 槽位 0 从动作开始循环：时间已被占 → 必须跳到歌词，不能落成一个重复的时间槽
        assertTrue(designer.cycleType());
        assertEquals(INavBarController.SLOT_TYPE_LYRIC, navBar.typeAt(0));
        assertEquals("时间槽依然只有一个",
                1, navBar.countOf(INavBarController.SLOT_TYPE_CLOCK));
        assertEquals("歌词槽也只有一个", 1, navBar.countOf(INavBarController.SLOT_TYPE_LYRIC));
    }

    // ---------------- 5. 可编辑范围与边界 ----------------

    @Test
    public void editableSubsetLimitsWhereTheCaretGoes() {
        // 宿主只给 0 与 1 两格（与 Dock 快捷行「看得见的那几格」同一口径）
        DockDesigner designer = new DockDesigner(navBar, new int[]{0, 1});
        assertTrue(designer.enter());
        assertEquals(2, designer.count());
        assertEquals(0, designer.selectedIndex());

        assertTrue("右移到下一格", designer.move(1));
        assertEquals(1, designer.selectedIndex());
        assertEquals("换位后 0 与 1 的内容互换",
                INavBarController.ACTION_HOME, navBar.actionAt(0));
        assertEquals(INavBarController.ACTION_360, navBar.actionAt(1));

        assertFalse("已经在最右一格", designer.move(1));
        assertEquals("越界那次没有改动任何槽位", 1, designer.selectedIndex());
        assertEquals("不可编辑的槽位 2 原样",
                INavBarController.ACTION_MEDIA, navBar.actionAt(2));
    }

    @Test
    public void moveSwapsTheActualSlotContents() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        assertTrue(designer.move(1));
        assertEquals(INavBarController.ACTION_HOME, navBar.actionAt(0));
        assertEquals(INavBarController.ACTION_360, navBar.actionAt(1));
    }

    @Test
    public void enterIsRefusedWhenDockReorderIsAlreadyRunning() {
        navBar.enterReorderMode();
        DockDesigner designer = new DockDesigner(navBar);
        assertFalse("两层编辑态不叠着开，回滚快照会被争", designer.enter());
        assertFalse(designer.isEditing());
    }

    @Test
    public void enterIsRefusedWithoutSlotSource() {
        DockDesigner designer = new DockDesigner(null);
        assertFalse(designer.enter());
        assertEquals(0, designer.count());
        assertEquals(-1, designer.selectedIndex());
        assertNull(designer.typeAt(0));
    }

    @Test
    public void editingFlagFollowsTheControllersReorderSession() {
        DockDesigner designer = new DockDesigner(navBar);
        assertTrue(designer.enter());
        assertTrue(designer.isEditing());

        // 触摸拖拽抬手会自己结束这次会话：本类必须如实反映，不能卡在「还在编辑」
        navBar.exitReorderMode(true);
        assertFalse(designer.isEditing());
    }

    @Test
    public void writesAreIgnoredWhenNotEditing() {
        DockDesigner designer = new DockDesigner(navBar);
        assertFalse("没进入编辑态不能换位", designer.move(1));
        assertFalse("没进入编辑态不能换类型", designer.cycleType());
        assertEquals(INavBarController.ACTION_360, navBar.actionAt(0));
        assertEquals(INavBarController.SLOT_TYPE_ACTION, navBar.typeAt(0));
    }

    @Test
    public void slotTokenIsDistinctFromTileTokens() {
        assertEquals("dock_slot_0", DockDesigner.slotToken(0));
        assertEquals("dock_slot_3", DockDesigner.slotToken(3));
        assertFalse("不能与磁贴 token 撞名",
                DockDesigner.slotToken(0).equals(IDesignerController.TILE_WEATHER));
    }
}
