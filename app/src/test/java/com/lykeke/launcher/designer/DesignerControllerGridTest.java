package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p>锁三件事：
 * <ol>
 *   <li><b>向后兼容</b>：早期迭代的旧串必须照旧解析成功，缺 {@code col} 当自动、
 *       缺 {@code span} 当按老尺寸档推导——老用户升级后看到的宽度不许变；</li>
 *   <li><b>落盘</b>：{@code designer_col_N} / {@code designer_span_N} 两个新键的格式、
 *       只记显式值、自动值不写键、冷启动还原；</li>
 * </ol>
 *
 * <p>全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。
 */
public class DesignerControllerGridTest {

    private static final int WALLPAPER = IDesignerController.MODE_WALLPAPER;
    private static final int VEHICLE = IDesignerController.MODE_VEHICLE;

    private static final String TILES = DesignerController.KEY_TILES_PREFIX + VEHICLE;
    private static final String COLS = DesignerController.KEY_COLS_PREFIX + VEHICLE;
    private static final String SPANS = DesignerController.KEY_SPANS_PREFIX + VEHICLE;
    private static final String LEGACY_ALIGN =
            DesignerController.KEY_ALIGN_LEGACY_PREFIX + VEHICLE;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DesignerController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new DesignerController(storage, CapabilityGate.forTest(19));
        controller.setMode(VEHICLE);
    }

    /** 重新构造一次控制器 = 冷启动。 */
    private DesignerController boot() {
        return new DesignerController(storage, CapabilityGate.forTest(19));
    }

    private void seed(String key, String value) {
        prefs.edit().putString(key, value).commit();
    }

    // ---------------- 1. 旧串解析（向后兼容第一证） ----------------

    /**
     * 列是自动、格数是自动，而 width 换算出来的格数与老档位一致。
     */
    @Test
    public void r47StringParsesToAutoColumnAndAutoSpan() {
        seed(TILES, "tire:1:2,vehicle:1:2");
        DesignerController restored = boot();

        List<TileConfig> tiles = restored.tiles(VEHICLE);
        assertEquals("旧串的 2 项 + 早期迭代补齐的两项出厂隐藏卡", 4, tiles.size());
        // 只验老串里那两项：补齐项按出厂态走，见 DesignerControllerMultiModeTest
        for (int i = 0; i < 2; i++) {
            TileConfig tile = tiles.get(i);
            assertEquals("缺 designer_col_N → 自动列", IDesignerController.COL_AUTO, tile.col());
            assertEquals("缺 designer_span_N → 按老尺寸档推导",
                    IDesignerController.SPAN_AUTO, tile.span());
            assertEquals("老档 2×1 换算成 4 格", 4, tile.spanOf());
        }
    }

    @Test
    public void r46TwoSegmentStringStillParses() {
        seed(TILES, "tire:1,vehicle:0");
        DesignerController restored = boot();

        List<TileConfig> tiles = restored.tiles(VEHICLE);
        assertEquals(4, tiles.size());
        assertFalse("vehicle 的显隐位必须照旧读出来", tiles.get(1).visible());
        assertEquals("没写 size 的老串按大卡，即 6 格",
                IDesignerController.GRID_CELLS, tiles.get(1).spanOf());
    }

    @Test
    public void legacySizesConvertToTwoFourSixCells() {
        seed(TILES, "tire:1:1,vehicle:1:2");
        List<TileConfig> tiles = boot().tiles(VEHICLE);

        assertEquals(2, tiles.get(0).spanOf());
        assertEquals(4, tiles.get(1).spanOf());
    }

    // ---------------- 2. 落盘格式 ----------------

    @Test
    public void setColPersistsImmediatelyOutsideEditMode() {
        controller.setSpan(0, 4);          // 出厂整行卡占 6 格，先缩到 4 格才挪得动
        controller.setCol(0, 2);

        assertEquals("只记真正拖过的卡，自动值不写", "tire:2", prefs.getString(COLS, null));
        assertEquals(2, controller.tiles().get(0).col());
    }

    /** 自动值（-1）不进闪存：那一项直接不写，键里只留真正拖过的卡。 */
    @Test
    public void autoColumnIsNotWritten() {
        controller.setSpan(0, 4);
        controller.setCol(0, 1);
        controller.setCol(0, IDesignerController.COL_AUTO);

        assertNull("全回到自动之后必须删键", prefs.getString(COLS, null));
    }

    @Test
    public void setSpanPersistsImmediatelyOutsideEditMode() {
        controller.setSpan(0, 5);

        assertEquals("tire:5", prefs.getString(SPANS, null));
        assertEquals(5, controller.tiles().get(0).spanOf());
    }

    /**
     * 改格数时老尺寸档必须跟着走：磁贴串里的 {@code size} 与网格宽度是同一件事。
     *
     */
    @Test
    public void setSpanKeepsLegacySizeInSync() {
        controller.setSpan(0, 6);
        assertEquals("占整行 → 串里记 2×2", IDesignerController.SIZE_LARGE,
                controller.tiles().get(0).size());

        controller.setSpan(0, 2);
        assertEquals("占 2 格 → 串里记 1×1", IDesignerController.SIZE_SMALL,
                controller.tiles().get(0).size());

        controller.setSpan(0, 4);
        assertEquals("占 4 格 → 串里记 2×1", IDesignerController.SIZE_WIDE,
                controller.tiles().get(0).size());
    }

    /** 磁贴串本身<b>格式一个字不许改</b>：仍是三段 {@code token:显隐:size}。 */
    @Test
    public void tileStringFormatIsUnchanged() {
        controller.setCol(0, 1);
        controller.setSpan(0, 4);

        assertEquals("前两项与早期迭代逐字节相同；后两项是早期迭代补齐的出厂隐藏卡",
                "tire:1:2,vehicle:1:3,widget:0:3,embed:0:3", prefs.getString(TILES, null));
    }

    @Test
    public void columnAndSpanSurviveColdStart() {
        controller.setSpan(0, 3);
        controller.setCol(0, 1);

        DesignerController restarted = boot();
        List<TileConfig> tiles = restarted.tiles(VEHICLE);
        assertEquals("冷启动后仍在第 2 格", 1, tiles.get(0).col());
        assertEquals("冷启动后仍是 3 格", 3, tiles.get(0).spanOf());
    }

    // ---------------- 3. 编辑态：放弃要整体回滚 ----------------

    @Test
    public void abandoningEditRollsBackColumnAndSpan() {
        controller.setSpan(0, 2);
        controller.setCol(0, 1);
        controller.enterEditMode();
        controller.setSpan(0, 4);          // 占 4 格才能停在第 3 格（6 格只能停第 1 格）
        controller.setCol(0, 2);
        assertEquals("编辑态内存里立刻生效（所见即所得）", 2, controller.tiles().get(0).col());
        assertEquals("格数也立刻生效", 4, controller.tiles().get(0).spanOf());

        controller.exitEditMode(false);

        assertEquals("放弃后列回到进入编辑前", 1, controller.tiles().get(0).col());
        assertEquals("放弃后格数回到进入编辑前", 2, controller.tiles().get(0).spanOf());
        assertEquals("放弃时不得把新列写进闪存", "tire:1",
                prefs.getString(COLS, null));
    }

    @Test
    public void savingEditWritesBothKeys() {
        controller.enterEditMode();
        controller.setSpan(1, 4);
        controller.setCol(1, 2);
        controller.exitEditMode(true);

        assertEquals("只记改过的那张卡", "vehicle:2", prefs.getString(COLS, null));
        assertEquals("vehicle:4", prefs.getString(SPANS, null));
    }

    // ---------------- 4. 脏值：只丢一个字段，不连累整条串 ----------------

    /**
     * 越界的列 / 格数只丢那一格字段，磁贴配置一个字不损。
     *
     * <p>与现有「size 脏值只回落大卡」同一取向。
     */
    @Test
    public void brokenColumnAndSpanNeverDamageTiles() {
        String[] brokenCols = {"tire:99", "tire:-9", "tire:abc", "zzz:2", "tire", "tire:2:3"};
        for (String raw : brokenCols) {
            InMemorySharedPreferences p = new InMemorySharedPreferences();
            p.edit().putString(TILES, "tire:1:2,vehicle:1:2").commit();
            p.edit().putString(COLS, raw).commit();
            DesignerController one = new DesignerController(
                    new StorageRepository(p), CapabilityGate.forTest(19));

            List<TileConfig> tiles = one.tiles(VEHICLE);
            assertEquals("脏列不连累磁贴数量（旧串 2 项 + 早期迭代补齐 2 项）：" + raw, 4, tiles.size());
            assertEquals("脏列只丢列：" + raw, IDesignerController.COL_AUTO,
                    tiles.get(0).col());
        }
    }

    @Test
    public void brokenSpanNeverDamagesTiles() {
        String[] brokenSpans = {"tire:99", "tire:-3", "tire:abc", "tire:0"};
        for (String raw : brokenSpans) {
            InMemorySharedPreferences p = new InMemorySharedPreferences();
            p.edit().putString(TILES, "tire:1:2,vehicle:1:2").commit();
            p.edit().putString(SPANS, raw).commit();
            DesignerController one = new DesignerController(
                    new StorageRepository(p), CapabilityGate.forTest(19));

            List<TileConfig> tiles = one.tiles(VEHICLE);
            assertEquals("脏格数不连累磁贴数量（旧串 2 项 + 早期迭代补齐 2 项）：" + raw, 4, tiles.size());
            assertEquals("脏格数回落按尺寸档推导：" + raw, 4, tiles.get(0).spanOf());
        }
    }


    /**
     * 迁移口径：{@code designer_align_N} 读完即删；位置回落自动排（等价于原来的「靠左」）。
     *
     * <p>居中 / 靠右一律降级为自动——项目经理已裁定「不要为了迁移写一堆特例代码」。
     */
    @Test
    public void legacyAlignKeyIsMigratedAndDeleted() {
        seed(TILES, "tire:1:2,vehicle:1:2");
        seed(LEGACY_ALIGN, "2");

        DesignerController restored = boot();

        assertNull("旧对齐键迁移后必须删掉，不留双份数据",
                prefs.getString(LEGACY_ALIGN, null));
        assertEquals("位置回落自动排，即原来的靠左",
                IDesignerController.COL_AUTO, restored.tiles(VEHICLE).get(0).col());
        assertEquals("磁贴配置原样保住（旧串 2 项 + 早期迭代补齐 2 项）", 4, restored.tiles(VEHICLE).size());
    }

    /** 没有旧对齐键时不写盘：每次冷启动都白写一次闪存没有任何意义。 */
    @Test
    public void migrationDoesNotWriteWhenThereIsNoLegacyKey() {
        seed(TILES, "tire:1:2,vehicle:1:2");

        boot();

        assertNull(prefs.getString(LEGACY_ALIGN, null));
        assertEquals("磁贴串不该被迁移顺手改写",
                "tire:1:2,vehicle:1:2", prefs.getString(TILES, null));
    }

    /** 写盘时同样把旧键清掉：迁移之后它不该再出现在闪存里。 */
    @Test
    public void savingLayoutAlsoRemovesTheLegacyAlignKey() {
        seed(LEGACY_ALIGN, "1");
        controller.setCol(0, 2);

        assertNull("写盘会一并删掉旧对齐键", prefs.getString(LEGACY_ALIGN, null));
    }

    // ---------------- 6. 能力门 / 内存态 ----------------

    @Test
    public void blockedGateRejectsColumnAndSpan() {
        InMemorySharedPreferences p = new InMemorySharedPreferences();
        // FEATURE_BASE 恒可用（API 19 是硬下限，不能连桌面都挂掉），所以拦截要显式返回 false
        ICapabilityGate blocked = new ICapabilityGate() {
            @Override
            public boolean can(int feature) {
                return false;
            }

            @Override
            public int sdkInt() {
                return 19;
            }

            @Override
            public String reasonOf(int feature) {
                return "";
            }

            @Override
            public String unsupportedToast() {
                return "";
            }
        };
        DesignerController one = new DesignerController(new StorageRepository(p), blocked);
        one.setMode(VEHICLE);

        one.setCol(0, 2);
        one.setSpan(0, 5);

        assertEquals("能力门不可用时列不生效", IDesignerController.COL_AUTO,
                one.tiles().get(0).col());
        assertEquals("能力门不可用时格数不生效", 6, one.tiles().get(0).spanOf());
        assertNull("能力门不可用时不得写盘", p.getString(COLS, null));
    }

    @Test
    public void memoryOnlyControllerStillWorks() {
        DesignerController memoryOnly = new DesignerController(null, CapabilityGate.forTest(19));
        memoryOnly.setMode(VEHICLE);

        memoryOnly.setSpan(0, 3);
        memoryOnly.setCol(0, 1);

        assertEquals(1, memoryOnly.tiles().get(0).col());
        assertEquals(3, memoryOnly.tiles().get(0).spanOf());
        assertNotNull("纯内存态不抛异常即可", memoryOnly.tiles());
    }

    /** 两个模式的位置互不影响（各存各的键）。 */
    @Test
    public void columnsOfTwoModesAreIndependent() {
        controller.setSpan(0, 4);
        controller.setCol(0, 2);
        controller.setMode(WALLPAPER);
        controller.setSpan(0, 4);
        controller.setCol(0, 1);

        DesignerController restarted = boot();
        assertEquals("车辆模式的列不受壁纸模式影响", 2, restarted.tiles(VEHICLE).get(0).col());
        assertEquals(1, restarted.tiles(WALLPAPER).get(0).col());
    }

    /** 同一个值连设两次只写一次盘（控制器对「没变」静默返回）。 */
    @Test
    public void settingTheSameColumnTwiceWritesOnce() {
        controller.setSpan(0, 4);
        controller.setCol(0, 2);
        prefs.edit().remove(COLS).commit();          // 人为清掉，看第二次会不会重写

        controller.setCol(0, 2);

        assertNull("值没变就不该再写盘", prefs.getString(COLS, null));
        assertTrue(controller.tiles().get(0).col() == 2);
    }

    /** 越界的列 / 格数在写接口处被静默忽略，不抛异常。 */
    @Test
    public void illegalWritesAreIgnored() {
        controller.setCol(0, 99);
        controller.setCol(0, -5);
        controller.setSpan(0, 99);

        assertEquals(IDesignerController.COL_AUTO, controller.tiles().get(0).col());
        assertEquals("格数仍是老档推出来的 6", 6, controller.tiles().get(0).spanOf());
        assertNull(prefs.getString(COLS, null));
        assertNull(prefs.getString(SPANS, null));
    }

    /** 键名与模式一一对应，地图模式没有这些键。 */
    @Test
    public void keyNamesMatchEverySupportedMode() {
        assertEquals("designer_col_0", DesignerController.colsKeyOf(WALLPAPER));
        assertEquals("designer_span_1", DesignerController.spansKeyOf(VEHICLE));
        assertNull(DesignerController.colsKeyOf(IDesignerController.MODE_MAP));
        assertNull(DesignerController.spansKeyOf(IDesignerController.MODE_MAP));
    }
}
