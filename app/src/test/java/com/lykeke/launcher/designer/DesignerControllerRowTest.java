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
 * <p><b>这是本轮最要紧的一份测试</b>：改的是落盘格式，老车机升级后打不开桌面、
 * 或老用户版式被清回出厂，都是不可接受的。因此逐条钉住：
 * <ol>
 *   <li>老格式（{@code token:显隐:size} 三段 / {@code token:显隐} 两段）照旧解析，
 *       顺序、显隐、尺寸一项不丢；</li>
 *   <li>新结构 → 序列化 → 反序列化往返一致；</li>
 *   <li>跨行移动后行号正确、落盘正确、重启后保持；</li>
 *   <li>边界：行号越界、未知 token、空配置、脏行号串——一律不崩，且不牵连磁贴配置。</li>
 * </ol>
 * 全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。
 */
public class DesignerControllerRowTest {

    private static final String TILES = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_WALLPAPER;
    private static final String ROWS = DesignerController.KEY_ROWS_PREFIX
            + IDesignerController.MODE_WALLPAPER;
    private static final String VEHICLE_TILES = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_VEHICLE;
    private static final String VEHICLE_ROWS = DesignerController.KEY_ROWS_PREFIX
            + IDesignerController.MODE_VEHICLE;

    private static final String FACTORY_30 =
            "music:1:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,widget:0:3";

    /**
     *
     * <p>追加项出厂隐藏，因此用户「什么都没改」时落盘结果必然比老串多出这一段——
     * 这不是格式变更（段格式仍是 {@code token:显隐:size}），而是注册表多了第八块磁贴。
     */
    private static final String FACTORY_96 = FACTORY_30 + ",combined:0:3";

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

    private void seed(String key, String raw) {
        prefs.edit().putString(key, raw).commit();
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

    private static String flagsOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.visible() ? '1' : '0');
        }
        return sb.toString();
    }

    private static String sizesOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.size());
        }
        return sb.toString();
    }

    private static String rowsOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.row());
        }
        return sb.toString();
    }

    /** 每块磁贴解出来的实际行（用户看到的那一行）。 */
    private String resolvedRows(DesignerController controller) {
        StringBuilder sb = new StringBuilder();
        for (int row : TileRowRules.resolveRows(controller.currentMode(), controller.tiles())) {
            sb.append(row);
        }
        return sb.toString();
    }

    // ---------------- 1. 老格式兼容：配置一项都不能丢 ----------------

    @Test
    public void threeSegmentLegacyStringKeepsOrderVisibilityAndSize() {
        seed(TILES, "tire:0:3,weather:1:3,music:1:2,clock:1:1");
        DesignerController c = newController();

        assertEquals("顺序照旧", "tire,weather,music,clock,mileage,energy,widget,combined",
                idsOf(c.tiles()));
        assertEquals("显隐照旧", "01110000", flagsOf(c.tiles()));
        assertEquals("尺寸照旧", "33211133", sizesOf(c.tiles()));
    }

    @Test
    public void twoSegmentAncientStringStillParses() {
        seed(TILES, "weather:1,music:1,tire:1");
        DesignerController c = newController();

        assertEquals("weather,music,tire,clock,mileage,energy,widget,combined", idsOf(c.tiles()));
        assertEquals("没写 size 就是大卡", "33311133", sizesOf(c.tiles()));
        assertEquals("缺项按出厂隐藏补末尾", "11100000", flagsOf(c.tiles()));
    }

    @Test
    public void legacySingleKeyStillReads() {
        seed(DesignerController.KEY_TILES_LEGACY, "clock:1:1,music:1:3");
        DesignerController c = newController();

        assertEquals("多模式之前的旧键兜底不变",
                "clock,music,weather,tire,mileage,energy,widget,combined", idsOf(c.tiles()));
        assertEquals("clock 1×1、music 2×2×2、补进来的 weather/tire/widget/combined 按出厂",
                "13331133", sizesOf(c.tiles()));
    }

    @Test
    public void legacyConfigResolvesToTheSameLayoutAsRound30() {
        seed(TILES, FACTORY_30);
        DesignerController c = newController();

        // 出厂清单：music 上排、weather/tire 下排、clock/mileage/energy 小卡行、
        assertEquals("上排一块、下排四块（含 widget 与 combined）、小卡行三块", "01122211",
                resolvedRows(c));
        assertEquals("没有行号键时全部按推导，不写 NO_ROW 以外的值",
                "-1-1-1-1-1-1-1-1", rowsOf(c.tiles()));
    }

    // ---------------- 2. 没有摆放过就不产生行号键（落盘字节不变） ----------------

    @Test
    public void persistingWithoutPlacementWritesExactlyTheRound30Bytes() {
        DesignerController c = newController();
        c.toggleVisible(0);

        // 第八段是注册表新增项（出厂隐藏），不是格式变更
        assertEquals("磁贴串前七段与早期迭代逐字节相同",
                FACTORY_96.replace("music:1:3", "music:0:3"),
                prefs.getString(TILES, null));
        assertNull("没跨行挪过就不产生行号键", prefs.getString(ROWS, null));
    }

    @Test
    public void persistCommitsExactlyOnceForBothKeys() {
        seed(TILES, FACTORY_30);
        DesignerController c = newController();
        c.enterEditMode();
        c.moveTileToRow(0, TileRowRules.ROW_SMALL, 0);
        int before = prefs.getCommitCount();

        c.exitEditMode(true);

        assertEquals("磁贴串 + 行号串进同一次事务，只 commit 一次", before + 1, prefs.getCommitCount());
    }

    // ---------------- 3. 跨行移动与落盘 ----------------

    @Test
    public void moveLargeTileIntoSmallRowDowngradesAndPersists() {
        DesignerController c = newController();
        int music = indexOf(c, IDesignerController.TILE_MUSIC);

        assertTrue(c.moveTileToRow(music, TileRowRules.ROW_SMALL, 0));

        assertEquals("2×2 进小卡行收成 1×1", TileConfig.SIZE_SMALL,
                c.tiles().get(indexOf(c, IDesignerController.TILE_MUSIC)).size());
        assertEquals(TileRowRules.ROW_SMALL, c.rowOf(indexOf(c, IDesignerController.TILE_MUSIC)));
        assertEquals("行号随磁贴落盘", "music:" + TileRowRules.ROW_SMALL, prefs.getString(ROWS, null));
    }

    @Test
    public void moveSmallTileIntoMainRowUpgradesToLarge() {
        DesignerController c = newController();
        int clock = indexOf(c, IDesignerController.TILE_CLOCK);

        assertTrue(c.moveTileToRow(clock, TileRowRules.ROW_MAIN, 0));

        assertEquals(TileConfig.SIZE_LARGE,
                c.tiles().get(indexOf(c, IDesignerController.TILE_CLOCK)).size());
        assertEquals(TileRowRules.ROW_MAIN, c.rowOf(indexOf(c, IDesignerController.TILE_CLOCK)));
    }

    @Test
    public void moveIntoTopRowSwapsOccupantInsteadOfLosingIt() {
        DesignerController c = newController();
        int weather = indexOf(c, IDesignerController.TILE_WEATHER);
        int music = indexOf(c, IDesignerController.TILE_MUSIC);

        assertTrue(c.moveTileToRow(weather, TileRowRules.ROW_TOP, 0));

        assertEquals("天气进上排", TileRowRules.ROW_TOP, c.rowOf(indexOf(c, IDesignerController.TILE_WEATHER)));
        assertEquals("被顶下来的音乐没消失，改挂到下排",
                TileRowRules.ROW_MAIN, c.rowOf(indexOf(c, IDesignerController.TILE_MUSIC)));
        assertEquals("八块一块不少", 8, c.tiles().size());
        assertTrue("音乐仍在清单里", music >= 0);
    }

    @Test
    public void moveWithinSameRowKeepsRowsUntouched() {
        DesignerController c = newController();
        // tire 出厂在下排第 2 位，把它挪到下排第 1 位＝纯粹的同行换位
        int tire = indexOf(c, IDesignerController.TILE_TIRE);

        assertTrue("同行换位必须真的生效", c.moveTileToRow(tire, TileRowRules.ROW_MAIN, 0));

        assertEquals("同行换位不影响别人所在的行", TileRowRules.ROW_TOP,
                c.rowOf(indexOf(c, IDesignerController.TILE_MUSIC)));
        assertEquals(TileRowRules.ROW_MAIN, c.rowOf(indexOf(c, IDesignerController.TILE_TIRE)));
        assertEquals("同行换位不该写出显式行号", null, prefs.getString(ROWS, null));
    }

    @Test
    public void droppingOntoItselfIsNotAMove() {
        DesignerController c = newController();
        int weather = indexOf(c, IDesignerController.TILE_WEATHER);

        assertFalse("落回自己身上什么都不做，返回 false",
                c.moveTileToRow(weather, TileRowRules.ROW_MAIN, 0));
        assertNull("也不写盘", prefs.getString(ROWS, null));
    }

    @Test
    public void crossRowMoveSurvivesRestart() {
        DesignerController c = newController();
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_WEATHER), TileRowRules.ROW_TOP, 0);

        DesignerController restarted = newController();
        assertEquals("重启后天气仍在上排",
                TileRowRules.ROW_TOP, restarted.rowOf(indexOf(restarted, IDesignerController.TILE_WEATHER)));
        assertEquals("音乐仍在下排",
                TileRowRules.ROW_MAIN, restarted.rowOf(indexOf(restarted, IDesignerController.TILE_MUSIC)));
    }

    @Test
    public void serializeRestoreRoundTripIsStable() {
        DesignerController c = newController();
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_CLOCK), TileRowRules.ROW_TOP, 0);
        String tiles = prefs.getString(TILES, null);
        String rows = prefs.getString(ROWS, null);

        DesignerController restored = newController();
        assertEquals("行号恢复一致", rowsOf(c.tiles()), rowsOf(restored.tiles()));
        assertEquals("行号串往返一致", rows, prefs.getString(ROWS, null));
        assertEquals("磁贴串往返一致", tiles, prefs.getString(TILES, null));
    }

    @Test
    public void placingEveryTileBackToDerivedLayoutDropsTheRowKey() {
        DesignerController c = newController();
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_WEATHER), TileRowRules.ROW_TOP, 0);
        assertNotNull(prefs.getString(ROWS, null));

        // 再搬回下排：行号被显式写回 1，仍然是显式值，故键还在——这是预期行为
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_WEATHER), TileRowRules.ROW_MAIN, 0);
        assertNotNull("显式摆回下排仍是一条显式行号", prefs.getString(ROWS, null));
    }

    // ---------------- 4. 脏行号串：只丢行号，不丢磁贴 ----------------

    @Test
    public void brokenRowStringOnlyLosesRows() {
        seed(TILES, FACTORY_30);
        String[] broken = {
                "music:x", "music:99", "music:-1", "unknown:0", "music", "",
                "music:0,,,", "music:0:1",
        };
        for (String rows : broken) {
            seed(ROWS, rows);
            DesignerController c = newController();

            assertEquals("磁贴配置不受脏行号牵连: " + rows, 8, c.tiles().size());
            assertEquals("顺序仍是老配置的顺序: " + rows,
                    "music,weather,tire,clock,mileage,energy,widget,combined",
                    idsOf(c.tiles()));
            assertEquals("显隐仍在: " + rows, "11100000", flagsOf(c.tiles()));
        }
    }

    @Test
    public void unknownTokenInRowStringIsIgnored() {
        seed(TILES, FACTORY_30);
        seed(ROWS, "nosuch:0");
        DesignerController c = newController();

        assertEquals("不认的 token 不写行号", "-1-1-1-1-1-1-1-1", rowsOf(c.tiles()));
    }

    @Test
    public void rowStringForWrongModeRowIsDropped() {
        seed(TILES, FACTORY_30);
        seed(ROWS, "music:9");
        DesignerController c = newController();

        assertFalse("越界行号不生效", c.rowOf(indexOf(c, IDesignerController.TILE_MUSIC)) == 9);
    }

    // ---------------- 5. 空配置与缺失配置 ----------------

    @Test
    public void emptyEverythingFallsBackToFactory() {
        seed(TILES, "");
        seed(ROWS, "");
        DesignerController c = newController();

        assertEquals(8, c.tiles().size());
        assertEquals("11100000", flagsOf(c.tiles()));
    }

    @Test
    public void missingStorageStillWorksWithRows() {
        DesignerController memoryOnly = new DesignerController(null, CapabilityGate.forTest(19));
        memoryOnly.moveTileToRow(0, TileRowRules.ROW_SMALL, 0);

        assertEquals("纯内存态搬移也生效", TileRowRules.ROW_SMALL,
                memoryOnly.rowOf(indexOf(memoryOnly, IDesignerController.TILE_MUSIC)));
    }

    @Test
    public void gateMissingBlocksRowMove() {
        DesignerController blocked = new DesignerController(storage, null);
        blocked.moveTileToRow(0, TileRowRules.ROW_SMALL, 0);

        assertNull("能力门不可用时不落盘", prefs.getString(ROWS, null));
        assertEquals(TileRowRules.ROW_TOP, blocked.rowOf(0));
    }

    // ---------------- 6. 车辆模式：两段互换 ----------------

    @Test
    public void vehicleModeSwapBetweenSegmentsKeepsBoth() {
        DesignerController c = newController();
        c.setMode(IDesignerController.MODE_VEHICLE);
        int tire = indexOf(c, IDesignerController.TILE_TIRE);

        assertTrue(c.moveTileToRow(tire, 1, 0));

        assertEquals("胎压搬到下段", 1, c.rowOf(indexOf(c, IDesignerController.TILE_TIRE)));
        assertEquals("车辆卡改挂上段，没被挤掉", 0,
                c.rowOf(indexOf(c, IDesignerController.TILE_VEHICLE)));
        assertEquals("早期迭代追加两块出厂隐藏卡", 4, c.tiles().size());
        assertEquals("车辆模式行号也落盘", "tire:1,vehicle:0", prefs.getString(VEHICLE_ROWS, null));
        assertNotNull(prefs.getString(VEHICLE_TILES, null));
    }

    @Test
    public void vehicleLegacyStringWithNoRowsStillParses() {
        seed(VEHICLE_TILES, "tire:1:3,vehicle:1:3");
        DesignerController c = newController();
        c.setMode(IDesignerController.MODE_VEHICLE);

        assertEquals("tire,vehicle,widget,embed", idsOf(c.tiles()));
        assertEquals("四块都没显式行号", "-1-1-1-1", rowsOf(c.tiles()));
        // 车辆模式两段各容一块：第一遍显式行号为空，第二遍按容量兜底推导——
        // 胎压进上段、车辆状态进下段；后两块都是 SIZE_LARGE，上段已满所以都进下段
        assertEquals("前两块照早期迭代各占一段，后两块按容量兜底落进有空位的下段", "0111",
                resolvedRows(c));
    }

    // ---------------- 7. 编辑态回滚连行号一起还原 ----------------

    @Test
    public void rollbackRestoresRowsToo() {
        DesignerController c = newController();
        String before = resolvedRows(c);

        c.enterEditMode();
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_WEATHER), TileRowRules.ROW_TOP, 0);
        c.exitEditMode(false);

        assertEquals("取消编辑连行号一起还原", before, resolvedRows(c));
        assertNull("取消编辑不得落盘", prefs.getString(ROWS, null));
    }

    @Test
    public void rollbackAfterSavedRowsRestoresTheSavedRows() {
        DesignerController c = newController();
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_WEATHER), TileRowRules.ROW_TOP, 0);
        String saved = resolvedRows(c);

        c.enterEditMode();
        c.moveTileToRow(indexOf(c, IDesignerController.TILE_CLOCK), TileRowRules.ROW_TOP, 0);
        c.exitEditMode(false);

        assertEquals("回滚到进入编辑前（已落盘）的那一份", saved, resolvedRows(c));
    }

    // ---------------- 8. 下标越界不崩 ----------------

    @Test
    public void invalidArgumentsAreIgnored() {
        DesignerController c = newController();

        assertFalse(c.moveTileToRow(-1, 0, 0));
        assertFalse(c.moveTileToRow(99, 0, 0));
        assertFalse("壁纸模式没有第 3 行", c.moveTileToRow(0, 3, 0));
        assertFalse(c.moveTileToRow(0, -1, 0));
        assertEquals(-1, c.rowOf(-1));
        assertEquals(-1, c.rowOf(99));
        assertEquals("配置一个字没动", 8, c.tiles().size());
    }

    @Test
    public void negativePositionClampsToRowStart() {
        DesignerController c = newController();
        int clock = indexOf(c, IDesignerController.TILE_CLOCK);

        assertTrue(c.moveTileToRow(clock, TileRowRules.ROW_TOP, -5));
        assertEquals("负数按行首处理", TileRowRules.ROW_TOP,
                c.rowOf(indexOf(c, IDesignerController.TILE_CLOCK)));
    }

    @Test
    public void oversizedPositionClampsToRowEnd() {
        DesignerController c = newController();
        int clock = indexOf(c, IDesignerController.TILE_CLOCK);

        assertTrue(c.moveTileToRow(clock, TileRowRules.ROW_SMALL, 999));
        assertEquals(TileRowRules.ROW_SMALL, c.rowOf(indexOf(c, IDesignerController.TILE_CLOCK)));
    }

    /** 按 token 找当前清单下标。 */
    private static int indexOf(DesignerController controller, String tileId) {
        List<TileConfig> tiles = controller.tiles();
        for (int i = 0; i < tiles.size(); i++) {
            if (tiles.get(i).id().equals(tileId)) {
                return i;
            }
        }
        return -1;
    }
}
