package com.lykeke.launcher.designer;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 *
 * <p><b>为什么抽出</b>：控制器加了落盘键之后顶到 500 行门槛。读写这件事
 * 与「编辑态 / 选中 / 换位」是两码事，搬出来两边各管一件。
 *
 * <p><b>落盘是五个键、一次事务</b>：
 * <ul>
 *   <li>{@code designer_rows_N}：{@code token:行号}，只记显式摆过的；</li>
 *   <li>{@code designer_style_N}：{@code token:三位档位}，只记调过字号 / 垂直偏移 / 内边距的
 * </ul>
 * 五者进同一次 {@link StorageRepository#putStrings(Map)}，熄火即断电的车机上
 * 一次用户操作只写一次闪存，也不在几次写之间留半更新的窗口。
 *
 * <p><b>读路径的宽容度分两档</b>：磁贴串是<b>配置本身</b>，坏一点就整体回落出厂清单
 * （桌面不能出现重复项或空项）；行号 / 格号 / 格数 / 排版档是<b>叠加信息</b>，坏了只丢那一项，
 * 绝不把用户的磁贴配置连坐判坏。这条分界是本类最重要的约定。
 *
 * <p>不碰 View、不判能力门：能不能写由控制器决定，本类只负责写对。
 */
final class DesignerStore {

    /** 落盘出口；为 null 时退化为纯内存态（单测 / 无 Context 场景）。 */
    private final StorageRepository storage;

    /**
     * @param storage 落盘出口，可为 null（此时读一律给出厂值、写一律不动）
     */
    DesignerStore(StorageRepository storage) {
        this.storage = storage;
    }

    /**
     * 读一个模式下某一页的磁贴清单（差距表 #116）。
     *
     * 老配置因此零迁移。第 1、2 页读 {@code designer_tiles_N_p1} / {@code _p2}，
     * 没有这个键时<b>回落该模式的出厂清单</b>——于是「第一次翻到第 2 页」看到的是
     * 出厂版式，不是一张空白页。
     *
     * @param mode 模式，取值见 {@link IDesignerController#MODE_WALLPAPER} 等
     * @param page 页号；越界收敛到第 0 页
     * @return 可改的清单（调用方持有，就是该模式该页的工作实体）
     */
    List<TileConfig> loadTiles(int mode, int page) {
        DesignerTileCatalog.ModeSpec spec = DesignerTileCatalog.of(mode);
        if (spec == null) {
            return new ArrayList<TileConfig>(0);
        }
        int safePage = DesignerPages.normalizePage(page);
        String key = DesignerController.keyOf(mode, safePage);
        List<TileConfig> parsed = spec.parse(raw(mode, key, safePage == DesignerPages.PAGE_FIRST));
        List<TileConfig> tiles = parsed != null ? parsed : spec.factory();
        DesignerTileCatalog.parseRows(raw(mode, pageKey(DesignerController.rowsKeyOf(mode), safePage),
                false), tiles, mode);
        DesignerTileCatalog.parseExtras(
                raw(mode, pageKey(DesignerController.colsKeyOf(mode), safePage), false),
                raw(mode, pageKey(DesignerController.spansKeyOf(mode), safePage), false), tiles);
        // 磁贴保持出厂默认档，版式与升级前逐像素相同。
        DesignerTileCatalog.parseStyles(
                raw(mode, pageKey(DesignerController.stylesKeyOf(mode), safePage), false), tiles);
        return tiles;
    }

    /**
     * 写一个模式某一页的全部配置（磁贴串 + 行号 + 起始格号 + 格数 + 排版档，一次 commit）。
     *
     * @param mode  模式
     * @param page  页号；越界收敛到第 0 页
     * @param tiles 该页的清单
     * @return true 表示写盘成功
     */
    boolean save(int mode, int page, List<TileConfig> tiles) {
        int safePage = DesignerPages.normalizePage(page);
        String key = DesignerController.keyOf(mode, safePage);
        String rowsKey = pageKey(DesignerController.rowsKeyOf(mode), safePage);
        String colsKey = pageKey(DesignerController.colsKeyOf(mode), safePage);
        String spansKey = pageKey(DesignerController.spansKeyOf(mode), safePage);
        String stylesKey = pageKey(DesignerController.stylesKeyOf(mode), safePage);
        if (storage == null || key == null || rowsKey == null
                || colsKey == null || spansKey == null || stylesKey == null) {
            return true;
        }
        Map<String, String> values = new LinkedHashMap<String, String>(10);
        values.put(key, DesignerTileCatalog.serialize(tiles));
        putIfNotEmpty(values, rowsKey, DesignerTileCatalog.serializeRows(tiles));
        putIfNotEmpty(values, colsKey, DesignerTileCatalog.serializeCols(tiles));
        putIfNotEmpty(values, spansKey, DesignerTileCatalog.serializeSpans(tiles));
        putIfNotEmpty(values, stylesKey, DesignerTileCatalog.serializeStyles(tiles));
        values.put(DesignerController.legacyAlignKeyOf(mode), null);
        return storage.putStrings(values);
    }

    /** 第 0 页的叠加键原样返回；其余页在键尾加页后缀（与磁贴串同一套后缀规则）。 */
    private static String pageKey(String baseKey, int page) {
        return baseKey == null ? null : DesignerPages.keyFor(baseKey, page);
    }

    /**
     *
     * <p><b>为什么启动时要删</b>：旧配置里有 {@code designer_align_N}，迁移成起始格号之后
     * 两套数据并存会让用户困惑「到底听谁的」。删掉之后闪存里只剩一套列数据。
     * 键不存在时<b>不写盘</b>——每次冷启动都白写一次闪存没有任何意义。
     *
     * @param mode 模式
     */
    void dropLegacyAlign(int mode) {
        if (storage == null) {
            return;
        }
        String key = DesignerController.legacyAlignKeyOf(mode);
        if (key != null && storage.getString(key, null) != null) {
            storage.putString(key, null);
        }
    }

    /** 非空才写；空串表示「没有这一项」，写 {@code null} 即删键。 */
    private static void putIfNotEmpty(Map<String, String> values, String key, String value) {
        values.put(key, value != null && value.length() > 0 ? value : null);
    }

    /**
     * 取一个落盘键的原始串。
     *
     * @param mode         模式
     * @param key          落盘键，null 时直接返回 null
     * @param legacyAllowed 是否允许兜底读多模式之前的旧键（只有壁纸模式的磁贴串需要）
     */
    private String raw(int mode, String key, boolean legacyAllowed) {
        if (storage == null || key == null) {
            return null;
        }
        String value = storage.getString(key, null);
        if (value == null && legacyAllowed
                && mode == IDesignerController.MODE_WALLPAPER) {
            value = storage.getString(DesignerController.KEY_TILES_LEGACY, null);
        }
        return value;
    }
}
