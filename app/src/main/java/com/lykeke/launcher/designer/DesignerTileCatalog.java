package com.lykeke.launcher.designer;

import java.util.ArrayList;
import java.util.List;

/**
 * 设计器的磁贴注册表与落盘串编解码（domain 层，按模式分）。
 *
 * <p>抽出本类只为两件事：{@link DesignerController} 不再被两套注册表撑大，
 * 每个模式的「认哪些磁贴、出厂顺序、出厂显隐、出厂尺寸」也只有一处可改。
 * 本类不持有存储、不碰 View，输入一串字符输出清单，纯函数式，可在 JVM 单测里直接验。
 *
 * <p><b>注册表</b>：
 * <ul>
 *   <li>车辆模式：{@code tire, vehicle, widget, embed}（胎压 + 车辆状态 + 第三方小部件
 * </ul>
 * 胎压 token 两个模式都用，但清单各存各的键，互不干扰。
 * 地图模式只有一块导航卡，{@link #of(int)} 返回 null，表示不支持设计器。
 *
 * <ul>
 *   <li>{@code designer_tiles_<模式>}：{@code token:显隐:size}，<b>格式一个字没改</b>，
 *       顺序由串内先后表达（如 {@code "weather:1:3,clock:0:1"}）；</li>
 *   <li>{@code designer_rows_<模式>}：{@code token:行号}，只记<b>用户显式摆放过的</b>磁贴；
 *       没有这一项的磁贴按尺寸档推导（{@link TileRowRules#resolveRows}）；</li>
 *   <li>{@code designer_col_<模式>}：{@code token:起始格号}，只记用户拖过的；
 *       没有这一项就是自动排（{@link IDesignerController#COL_AUTO}）；</li>
 *   <li>{@code designer_span_<模式>}：{@code token:格数}，只记用户显式选过大小的；
 *       没有这一项就按老尺寸档推导（{@link TileConfig#spanOfSize(int)}）。</li>
 * </ul>
 *
 * <p><b>为什么三个叠加项都另开一个键，而不是往磁贴串里加段</b>：
 * <ol>
 *   <li><b>降级回老版本不丢配置</b>——老版本读 {@code designer_tiles_N} 时看到的是它认得的
 *       三段格式，顺序 / 显隐 / 尺寸原样保住，只是叠加项被忽略（退回出厂版式）。
 *       若把这些塞进同一串，老版本会因「段数不对」把整串判坏、回落出厂清单，
 *       用户的版式就全没了；</li>
 *   <li><b>老配置零迁移</b>——键名与内容都没变，读路径不用分支，也不用维护两套解析器；</li>
 *   <li><b>只有真的改过才写</b>——三个叠加键都只记非出厂值，用户没动过就压根不产生这个键，
 * </ol>
 *
 * <p><b>向后兼容靠段数</b>：磁贴串 3 段是第 12~47 轮格式，2 段是尺寸档引入之前的格式，
 * 两种都照旧可读。叠加键缺失 / 解析失败时<b>只丢那一项、不丢磁贴</b>——
 * 磁贴配置的完整性永远优先于摆放信息。
 *
 * <p><b>坏配置不容忍</b>：磁贴串含未知 token、重复磁贴、显隐位或尺寸档不合法时整体判坏
 * （{@link ModeSpec#parse(String)} 返回 null），由调用方回落出厂清单——
 * 桌面磁贴绝不能出现重复项或空项。行号串按项丢弃（坏一项只影响那一项的行号），
 * 因为它只是锦上添花，不该把用户的磁贴配置拖下水。
 */
final class DesignerTileCatalog {

    /** 支持设计器的模式；顺序即初始化顺序。地图模式不在其中。 */
    static final int[] SUPPORTED_MODES = {
            IDesignerController.MODE_WALLPAPER, IDesignerController.MODE_VEHICLE
    };

    /** 序列化分隔符。磁贴 token 只含小写字母，不会与分隔符冲突。 */
    private static final String SEP = ",";

    /** 键值分隔符。 */
    private static final String KV = ":";

    /** 显隐位：显示 / 隐藏。 */
    private static final String SHOWN = "1";
    private static final String HIDDEN = "0";

    /**
     * 壁纸模式注册表：出厂顺序即默认顺序。顺序即桌面显示顺序——首块大卡占上排大卡位，
     * 其余大卡按序进下排（见 {@code WallpaperModeView}），小磁贴进小卡行。
     *
     * <p>出厂显隐：音乐 / 天气 / 胎压三块大卡显示，<b>迷你时钟出厂隐藏</b>——
     * 顶部已有大字时钟，同一屏重复显示同一时间违反「信息只说一次」
     * （{@code docs/新版式设计方向.md} §9.4 第 3 条）。隐藏后小卡行整行 {@code GONE}、
     * 不占位，大卡因此下移填满，不留空白；用户要它在编辑态自己打开。
     * 出厂尺寸档：三块大卡 2×2，迷你时钟 1×1。
     *
     * （多数车机读不到 820A 原生里程与能量信号，不能让空卡出厂就占住小卡行）。
     * 前四项的顺序、显隐、尺寸一个字没动，旧落盘串因此照旧解析成功，
     * 缺的两项由 {@link ModeSpec#appendMissing(List)} 补到末尾，用户已有顺序不被打乱。
     *
     * 出厂隐藏、2×2 大卡（对方的小部件视图需要足够面积才画得下）。理由与前两项相同：
     * 车机上一个第三方小部件都没有是常态，出厂就让它占住上排大卡位是不可接受的。
     * <b>前六项的顺序、显隐、尺寸一个字没动</b>，旧串照旧解析、缺项补末尾。
     *
     * 同样追加在末尾、出厂隐藏、2×2 大卡。三条理由：
     * <ol>
     *   <li><b>必须追加在末尾</b>——注册表顺序就是出厂顺序，往前插会把用户已保存的
     *       七项串按另一种排列解释；缺项由 {@link ModeSpec#appendMissing(List)} 补到末尾；</li>
     *   <li><b>出厂隐藏</b>——它承载的三段信息（时间 / 天气 / 里程）在出厂版式里
     *       已经各有一处，出厂就铺等于同一屏说两遍（与迷你时钟出厂隐藏同一条依据）；</li>
     *   <li><b>2×2 大卡</b>——三段横排需要宽度，1×1 小格会把里程那一段裁掉。</li>
     * </ol>
     * 因此老用户升级后<b>版式逐像素不变</b>：七项串照旧解析、第八项补末尾且隐藏。
     */
    private static final ModeSpec WALLPAPER = new ModeSpec(
            new String[]{IDesignerController.TILE_MUSIC, IDesignerController.TILE_WEATHER,
                    IDesignerController.TILE_TIRE, IDesignerController.TILE_CLOCK,
                    IDesignerController.TILE_MILEAGE, IDesignerController.TILE_ENERGY,
                    IDesignerController.TILE_WIDGET, IDesignerController.TILE_COMBINED},
            new String[]{"tile_music", "tile_weather", "tile_tire", "tile_clock",
                    "tile_mileage", "tile_energy", "tile_widget", "tile_combined"},
            new boolean[]{true, true, true, false, false, false, false, false},
            new int[]{IDesignerController.SIZE_LARGE, IDesignerController.SIZE_LARGE,
                    IDesignerController.SIZE_LARGE, IDesignerController.SIZE_SMALL,
                    IDesignerController.SIZE_SMALL, IDesignerController.SIZE_SMALL,
                    IDesignerController.SIZE_LARGE, IDesignerController.SIZE_LARGE});

    /**
     *
     * <p>车辆模式只有一行等宽卡，尺寸档在这里不参与排版（见 {@code VehicleModeView}），
     * 统一记 {@link IDesignerController#SIZE_LARGE}，落盘串与壁纸模式同一套格式。
     *
     * {@code embed}（他 App 小窗卡）。两条理由与前六次追加逐字相同：
     * <ol>
     *   <li><b>必须追加在末尾</b>——注册表顺序就是出厂顺序，往前插会把用户已保存的
     *       {@code "tire:1:3,vehicle:1:3"} 解析成另一种排列；</li>
     *   <li><b>出厂隐藏</b>——车机上一个第三方小部件都没有是常态，而 {@code embed}
     *       在 API 19 / 21 / 23 上根本不可用，出厂就占住卡位是不可接受的。</li>
     * </ol>
     * {@link ModeSpec#appendMissing(List)} 补到末尾且隐藏，{@link ModeSpec#parse(String)}
     * 的「段数超过注册表就判坏」上限自动抬到 4。
     */
    private static final ModeSpec VEHICLE = new ModeSpec(
            new String[]{IDesignerController.TILE_TIRE, IDesignerController.TILE_VEHICLE,
                    IDesignerController.TILE_WIDGET, IDesignerController.TILE_EMBED},
            new String[]{"tile_tire", "tile_vehicle", "tile_widget", "tile_embed"},
            new boolean[]{true, true, false, false},
            new int[]{IDesignerController.SIZE_LARGE, IDesignerController.SIZE_LARGE,
                    IDesignerController.SIZE_LARGE, IDesignerController.SIZE_LARGE});

    private DesignerTileCatalog() {
    }

    /**
     * 取模式对应的注册表。
     *
     * @param mode 取值见 {@link IDesignerController#MODE_WALLPAPER} 等
     * @return 壁纸 / 车辆模式的注册表；地图模式与越界值返回 null（不支持设计器）
     */
    static ModeSpec of(int mode) {
        if (mode == IDesignerController.MODE_WALLPAPER) {
            return WALLPAPER;
        }
        if (mode == IDesignerController.MODE_VEHICLE) {
            return VEHICLE;
        }
        return null;
    }

    static String serialize(List<TileConfig> order) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < order.size(); i++) {
            if (i > 0) {
                sb.append(SEP);
            }
            TileConfig tile = order.get(i);
            sb.append(tile.id()).append(KV).append(tile.visible() ? SHOWN : HIDDEN)
                    .append(KV).append(tile.size());
        }
        return sb.toString();
    }

    /**
     * 拼接行号 / 起始格号 / 格数这类 {@code token:数值} 串。
     *
     * @param order 清单
     * @param isCol true 取起始格号，false 取格数
     * @return 只含显式设过值的项；一项都没有时返回空串
     */
    private static String serializeExtras(List<TileConfig> order, boolean isCol) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : order) {
            int value = isCol ? tile.col() : tile.span();
            if (value <= IDesignerController.SPAN_AUTO) {
                continue;                  // 自动值不写：闪存里不该出现没意义的一项
            }
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(tile.id()).append(KV).append(value);
        }
        return sb.toString();
    }

    /**
     * 拼接行号串为 {@code "tire:0,weather:1"}。
     *
     * <p>只写<b>显式摆放过</b>（{@link TileConfig#row()} 非 {@link TileRowRules#NO_ROW}）的磁贴；
     * 一块都没有时返回空串（调用方据此删掉这个键，别在闪存里留一条空值）。
     */
    static String serializeRows(List<TileConfig> order) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : order) {
            if (tile.row() < 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(tile.id()).append(KV).append(tile.row());
        }
        return sb.toString();
    }

    /**
     *
     * <p>只写<b>用户拖过的</b>（{@link TileConfig#col()} 不是自动位置的）磁贴；
     * 一块都没有时返回空串（调用方据此删掉这个键）。
     */
    static String serializeCols(List<TileConfig> order) {
        return serializeExtras(order, true);
    }

    /**
     *
     * <p>只写<b>用户显式选过大小的</b>（{@link TileConfig#span()} 不是自动的）磁贴；
     * 一块都没有时返回空串。
     */
    static String serializeSpans(List<TileConfig> order) {
        return serializeExtras(order, false);
    }

    /**
     *
     * <p>只写<b>不是全默认档</b>的磁贴：用户没调过字号 / 偏移 / 内边距就压根不产生这个键，
     * {@link TileTextStyle#encode(int, int, int)}。
     *
     * @param order 清单
     * @return 只含调过的项；一项都没有时返回空串（调用方据此删掉这个键）
     */
    static String serializeStyles(List<TileConfig> order) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : order) {
            if (tile.hasDefaultStyle()) {
                continue;                  // 默认档不写：闪存里不该出现没意义的一项
            }
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(tile.id()).append(KV).append(TileTextStyle.encode(
                    tile.textStyle(), tile.alignStyle(), tile.paddingStyle()));
        }
        return sb.toString();
    }

    /**
     *
     * <p><b>宽容到底</b>，口径与 {@link #parseRows} / {@link #parseExtras} 一字不差：
     * 缺失 / 非数字 / 越界一位只把那一位降回默认档，绝不因为一行脏数据把用户的磁贴连坐判坏。
     * 老存档里没有这个键时整段是空操作，磁贴因此保持出厂默认档（中 / 中 / 标准），
     * 版式与升级前逐像素相同。
     *
     * @param raw   排版档串，可为 null / 空
     * @param tiles 已解析好的磁贴清单（就地改）
     * @return true 表示至少写回了一项
     */
    static boolean parseStyles(String raw, List<TileConfig> tiles) {
        if (raw == null || raw.length() == 0 || tiles == null || tiles.isEmpty()) {
            return false;
        }
        boolean any = false;
        for (String part : raw.split(SEP, -1)) {
            int at = indexOfToken(tiles, part);
            if (at < 0) {
                continue;
            }
            String[] kv = part.trim().split(KV, -1);
            int[] style = TileTextStyle.decode(kv.length == 2 ? kv[1].trim() : null);
            tiles.set(at, tiles.get(at).withStyle(style[0], style[1], style[2]));
            any = true;
        }
        return any;
    }

    /**
     *
     * <p><b>宽容到底</b>，口径与 {@link #parseRows} 一字不差：这两样都只是叠加信息，
     * 缺失 / 非数字 / 越界一律只丢那一格字段，绝不因为一行脏数据把用户的磁贴连坐判坏。
     * 越界的起始格号当自动、越界的格数当按尺寸档推导——与 {@link TileConfig} 构造器
     * 对脏值的处理同一取向。
     *
     * @param colsRaw  起始格号串，可为 null / 空
     * @param spansRaw 格数串，可为 null / 空
     * @param tiles    已解析好的磁贴清单（就地改）
     * @return true 表示至少写回了一项
     */
    static boolean parseExtras(String colsRaw, String spansRaw, List<TileConfig> tiles) {
        if (tiles == null || tiles.isEmpty()) {
            return false;
        }
        boolean any = parseOneExtra(colsRaw, tiles, true);
        return parseOneExtra(spansRaw, tiles, false) || any;
    }

    /** 解析一条叠加串（起始格号或格数）；坏一项只跳过那一项。 */
    private static boolean parseOneExtra(String raw, List<TileConfig> tiles, boolean isCol) {
        if (raw == null || raw.length() == 0) {
            return false;
        }
        boolean any = false;
        for (String part : raw.split(SEP, -1)) {
            int at = indexOfToken(tiles, part);
            int value = extraValueOf(part, isCol);
            if (at < 0 || value < 0) {
                continue;
            }
            TileConfig tile = tiles.get(at);
            tiles.set(at, isCol ? tile.withCol(value) : tile.withSpan(value));
            any = true;
        }
        return any;
    }

    /** 叠加串单项的数值；段数不对 / 非数字 / 越界返回 -1（调用方据此跳过）。 */
    private static int extraValueOf(String part, boolean isCol) {
        String[] kv = part == null ? new String[0] : part.trim().split(KV, -1);
        if (kv.length != 2) {
            return -1;
        }
        int value = parseInt(kv[1].trim());
        return isCol ? (TileConfig.isValidCol(value) ? value : -1)
                : (TileConfig.isValidSpan(value) && value > IDesignerController.SPAN_AUTO
                        ? value : -1);
    }

    /**
     * 解析行号串，把行号写回磁贴清单。
     *
     * <p><b>宽容到底</b>：这不是磁贴配置本身，坏一项就丢那一项的行号，
     * 绝不因为一行脏数据把用户的磁贴顺序连坐判坏。未知 token、重复项、非数字、
     * 越界行号一律跳过；清单里没有的 token 也跳过。
     *
     * @param raw   行号串，可为 null / 空
     * @param tiles 已解析好的磁贴清单（就地改）
     * @param mode  模式，决定行号上界
     * @return true 表示至少写回了一项
     */
    static boolean parseRows(String raw, List<TileConfig> tiles, int mode) {
        if (raw == null || raw.length() == 0 || tiles == null || tiles.isEmpty()) {
            return false;
        }
        boolean any = false;
        for (String part : raw.split(SEP, -1)) {
            int at = indexOfToken(tiles, part);
            int row = rowValueOf(part, mode);
            if (at < 0 || row < 0) {
                continue;
            }
            tiles.set(at, tiles.get(at).withRow(row));
            any = true;
        }
        return any;
    }

    /** 行号串单项 {@code token:行号} 对应清单里第几块；未知 token / 段数不对返回 -1。 */
    private static int indexOfToken(List<TileConfig> tiles, String part) {
        String[] kv = part == null ? new String[0] : part.trim().split(KV, -1);
        if (kv.length != 2) {
            return -1;
        }
        String id = kv[0].trim();
        for (int i = 0; i < tiles.size(); i++) {
            if (tiles.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** 行号串单项的行号；非数字或越界返回 -1。 */
    private static int rowValueOf(String part, int mode) {
        String[] kv = part == null ? new String[0] : part.trim().split(KV, -1);
        if (kv.length != 2) {
            return -1;
        }
        int row = parseInt(kv[1].trim());
        return TileRowRules.isValidRow(mode, row) ? row : -1;
    }

    /** 非数字返回 -1（尺寸档与行号都不接受负数，故 -1 一定能被判坏）。 */
    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 一个模式的磁贴注册表与解析规则。 */
    static final class ModeSpec {

        private final String[] ids;
        private final String[] labels;
        private final boolean[] visible;
        private final int[] sizes;

        private ModeSpec(String[] ids, String[] labels, boolean[] visible, int[] sizes) {
            this.ids = ids;
            this.labels = labels;
            this.visible = visible;
            this.sizes = sizes;
        }

        /** 出厂清单：注册表下标即显示顺序；行号留空，由尺寸档推导（与加行号之前一字不差）。 */
        List<TileConfig> factory() {
            List<TileConfig> result = new ArrayList<TileConfig>(ids.length);
            for (int i = 0; i < ids.length; i++) {
                result.add(new TileConfig(ids[i], labels[i], visible[i], i, sizes[i],
                        TileRowRules.NO_ROW));
            }
            return result;
        }

        /**
         * 解析本模式的磁贴串（不含行号，行号在 {@link #parseRows} 里合并）。
         *
         * @param raw 落盘串，null / 空串视为没有配置
         * @return 合法时返回完整清单（旧串缺的磁贴已按出厂配置补齐），
         *         没有配置或配置非法时返回 null（调用方回落出厂清单）
         */
        List<TileConfig> parse(String raw) {
            if (raw == null || raw.length() == 0) {
                return null;
            }
            String[] parts = raw.split(SEP, -1);
            if (parts.length > ids.length) {
                return null;
            }
            List<TileConfig> result = new ArrayList<TileConfig>(ids.length);
            for (int i = 0; i < parts.length; i++) {
                TileConfig one = parseOne(parts[i], i, result);
                if (one == null) {
                    return null;
                }
                result.add(one);
            }
            appendMissing(result);
            return result;
        }

        /** 旧配置可能少于当前注册表：按出厂配置把缺的磁贴接到末尾，保住用户已有的顺序。 */
        private void appendMissing(List<TileConfig> result) {
            for (int i = 0; i < ids.length; i++) {
                if (!containsId(result, ids[i])) {
                    result.add(new TileConfig(ids[i], labels[i], visible[i], result.size(), sizes[i],
                            TileRowRules.NO_ROW));
                }
            }
        }

        /**
         * 解析单项 {@code token:显隐} 或 {@code token:显隐:size}。
         *
         * <p>行号<b>不在这串里</b>（另存 {@code designer_rows_N}），因此老版本读到的永远是
         * 它认得的格式，降级回老版本不会丢配置。
         *
         * @param seen 已解析出的清单，用于去重
         * @return 合法时返回配置，否则 null
         */
        private TileConfig parseOne(String token, int order, List<TileConfig> seen) {
            String[] kv = token == null ? new String[0] : token.trim().split(KV, -1);
            if (kv.length != 2 && kv.length != 3) {
                return null;
            }
            String id = kv[0].trim();
            if (!isKnownId(id) || containsId(seen, id)) {
                return null;
            }
            String flag = kv[1].trim();
            if (!SHOWN.equals(flag) && !HIDDEN.equals(flag)) {
                return null;
            }
            int size = kv.length == 3 ? parseInt(kv[2].trim()) : IDesignerController.SIZE_LARGE;
            if (!TileConfig.isValidSize(size)) {
                return null;
            }
            return new TileConfig(id, labelKeyOf(id), SHOWN.equals(flag), order, size,
                    TileRowRules.NO_ROW);
        }

        /** 是否为本模式认可的磁贴 token（未知值一律不认，防止旧配置把桌面带歪）。 */
        private boolean isKnownId(String id) {
            for (String known : ids) {
                if (known.equals(id)) {
                    return true;
                }
            }
            return false;
        }

        /** token 对应的文案检索 key；未知 token 返回空串。 */
        private String labelKeyOf(String id) {
            for (int i = 0; i < ids.length; i++) {
                if (ids[i].equals(id)) {
                    return labels[i];
                }
            }
            return "";
        }

        /** 是否已存在于已解析的清单里（去重，避免同一磁贴占两个位置）。 */
        private static boolean containsId(List<TileConfig> order, String id) {
            for (TileConfig tile : order) {
                if (tile.id().equals(id)) {
                    return true;
                }
            }
            return false;
        }
    }
}
