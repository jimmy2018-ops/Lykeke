package com.lykeke.launcher.designer;

import java.util.List;

/**
 * 桌面磁贴的行模型（domain 层纯函数）：有几行、每行容几块、行与尺寸档怎么对应。
 *
 * <p><b>为什么是「行」而不是「网格坐标」</b>：桌面本来就是三条真实容器
 * （上排大卡行 / 下排大卡行 / 小卡行），宽度由 {@code layout_weight} 与格宽算，
 * 高度由各自的 {@code layout_height} 定。把这些换成任意 (col,row) 的网格要重写 XML 排版、
 * 重写落盘格式，而且老车机内存与首帧都要为一份新坐标系买单。
 * 行模型在同样的屏上能表达「摆到哪一行、行内第几位」的全部用户意图，改动面只在落盘与排布。
 *
 * <p><b>行号即容器号</b>：{@link #ROW_TOP} / {@link #ROW_MAIN} / {@link #ROW_SMALL}
 * 与 ui 层 {@code TileLayoutHelper.SLOT_HERO / SLOT_ROW / SLOT_SMALL} 是同一组数字，
 * 两边只认这一份定义。
 *
 * <p><b>容量</b>：上排大卡位只有一个（时钟右侧），所以 {@link #capacity} 对上排恒为 1；
 * 车辆模式上下两段各放一张卡，容量也都是 1。容量为 1 的行「搬进去」的语义是<b>互换</b>，
 * 不是挤走——否则用户把胎压搬到下段，车辆卡就凭空消失了。
 *
 * <p><b>尺寸随行</b>：2×2 卡塞进 76dp 高的小卡行只会糊成一团，所以 {@link #fitSize}
 * 会把磁贴尺寸收敛到目标行能放下的档位（下行收成 1×1、上行升到 2×2）。
 * 收敛只发生在这个磁贴<b>真的要换行</b>时，不动别的磁贴，也不动没换行的磁贴。
 *
 * <p>本类不持有状态、不碰存储、不碰 View，全部是静态纯函数，可在 JVM 单测里直验。
 */
public final class TileRowRules {

    /** 上排大卡行（时钟右侧）：只容一块 2×2。 */
    public static final int ROW_TOP = 0;

    /** 下排大卡行：只容 2×2，不限块数。 */
    public static final int ROW_MAIN = 1;

    /** 小卡行：只容 1×1 / 2×1，不限块数。 */
    public static final int ROW_SMALL = 2;

    /** 行号上限（壁纸模式三行）。 */
    public static final int ROW_COUNT = 3;

    /** 「没指定行」哨兵：按尺寸档与清单顺序推导，等价于加行号之前的版式。 */
    public static final int NO_ROW = -1;

    /** 不限块数。 */
    public static final int UNBOUNDED = Integer.MAX_VALUE;

    private TileRowRules() {
    }

    /**
     * 某模式有几行。
     *
     * @param mode 取值见 {@link IDesignerController#MODE_WALLPAPER} 等
     * @return 壁纸模式三行、车辆模式上下两段；其余（地图模式等）按两行算，调用方另判支持性
     */
    public static int rowCount(int mode) {
        return mode == IDesignerController.MODE_VEHICLE ? 2 : ROW_COUNT;
    }

    /** 行号是否落在该模式的行区间内。 */
    public static boolean isValidRow(int mode, int row) {
        return row >= 0 && row < rowCount(mode);
    }

    /**
     * 某行能放几块。
     *
     * @return 上排（与车辆模式的两段）恒为 1，其余行不限块数
     */
    public static int capacity(int mode, int row) {
        if (row == ROW_TOP || mode == IDesignerController.MODE_VEHICLE) {
            return 1;
        }
        return UNBOUNDED;
    }

    /**
     * 把尺寸档收敛成该行放得下的档位。
     *
     * <p>大卡行只接受 2×2（2×1 上去会留一条空缝），小卡行放不下 2×2（行高只有一格）。
     * 车辆模式两张卡撑满整段，尺寸档不参与排版，原样返回。
     *
     * @param mode 模式
     * @param row  目标行
     * @param size 磁贴当前档位
     * @return 该行可用的档位；非法档位按 {@link TileConfig#isValidSize(int)} 的回落口径处理
     */
    public static int fitSize(int mode, int row, int size) {
        if (mode == IDesignerController.MODE_VEHICLE) {
            return size;
        }
        if (row == ROW_SMALL) {
            return size == TileConfig.SIZE_LARGE ? TileConfig.SIZE_SMALL : size;
        }
        return TileConfig.SIZE_LARGE;
    }

    /**
     * 尺寸档对应的默认行：大卡进下排大卡行，小卡进小卡行。
     *
     * <p>用户显式改档（长按确认键）就该落到那一档所在的容器，而不是停在上排大卡位
     * ——所以这里统一给 {@link #ROW_MAIN} / {@link #ROW_SMALL}，上排只由「显式搬进去」占。
     *
     * <p><b>车辆模式交给重载</b>：车辆模式的行是「搬移 / 换位时的顺序槽」，与尺寸档
     * 没有对应关系，改尺寸不该把行号清掉（清了会让用户摆过的顺序被重新推导）。
     * 调用方手里有当前行号时用 {@link #rowForSize(int, int, int)}。
     *
     * @param mode 模式
     * @param size 尺寸档
     */
    public static int rowForSize(int mode, int size) {
        return rowForSize(mode, size, NO_ROW);
    }

    /**
     * 尺寸档对应的默认行（带「当前行号」入参，供车辆模式保序用）。
     *
     * @param mode       模式
     * @param size       尺寸档
     * @param currentRow 该磁贴当前的行号，取值见 {@link #ROW_TOP} 等；{@link #NO_ROW} 表示尚未摆放
     * @return 壁纸模式按尺寸档给 {@link #ROW_MAIN} / {@link #ROW_SMALL}；
     *         车辆模式保留 {@code currentRow}（有效行号时），否则 {@link #NO_ROW}
     */
    public static int rowForSize(int mode, int size, int currentRow) {
        if (mode == IDesignerController.MODE_VEHICLE) {
            return isValidRow(mode, currentRow) ? currentRow : NO_ROW;
        }
        return size == TileConfig.SIZE_LARGE ? ROW_MAIN : ROW_SMALL;
    }

    /**
     * 按清单顺序解出每块磁贴所在的行。
     *
     * <p><b>两遍解析，显式优先</b>：
     * <ol>
     *   <li>第一遍只认显式行号（{@link TileConfig#row()}），按行容量占位；</li>
     *   <li>第二遍给没有行号的磁贴按尺寸档推导。</li>
     * </ol>
     * 必须两遍：只跑一遍时，前面一块按尺寸推导出来的磁贴会先占走上排，
     * 后面<b>显式写明要上排</b>的磁贴就被挤去别的行，用户明明摆过却看不到效果。
     *
     * <p><b>推导规则与加行号之前逐条一致</b>：2×2 的第一块进上排、其余 2×2 进下排，
     * 1×1 / 2×1 一律进小卡行；「第一块」按<b>已经解出的行</b>判定。
     *
     * <p><b>容量兜底</b>：上排与车辆模式两段都只容一块。显式行号本身超容量时
     * （脏配置），后来的那块退到下一个放得下的行——版面不会出现「一格塞两块」，
     * 也不改任何已存数据。
     *
     * @param mode  模式
     * @param tiles 磁贴清单，不得为 null
     * @return 与清单等长的行号数组
     */
    public static int[] resolveRows(int mode, List<TileConfig> tiles) {
        int count = tiles == null ? 0 : tiles.size();
        int[] rows = new int[count];
        int[] used = new int[rowCount(mode)];
        fillExplicit(mode, tiles, rows, used, count);
        fillDerived(mode, tiles, rows, used, count);
        return rows;
    }

    /** 第一遍：显式行号占位，超容量的退到下一行。 */
    private static void fillExplicit(int mode, List<TileConfig> tiles, int[] rows,
                                     int[] used, int count) {
        for (int i = 0; i < count; i++) {
            int row = tiles.get(i).row();
            if (!isValidRow(mode, row)) {
                rows[i] = NO_ROW;
                continue;
            }
            rows[i] = overflowTo(mode, used, row);
            used[rows[i]]++;
        }
    }

    /** 第二遍：没指定行号的按尺寸档推导，同样受容量约束。 */
    private static void fillDerived(int mode, List<TileConfig> tiles, int[] rows,
                                    int[] used, int count) {
        boolean topTaken = used[ROW_TOP] > 0;
        for (int i = 0; i < count; i++) {
            if (rows[i] != NO_ROW) {
                continue;                    // 第一遍已经定过
            }
            int row = overflowTo(mode, used, deriveRow(mode, tiles.get(i).size(), topTaken));
            rows[i] = row;
            used[row]++;
            topTaken = topTaken || row == ROW_TOP;
        }
    }

    /** 该行已满时退到下一个放得下的行；都不满或有空位就留在原行。 */
    private static int overflowTo(int mode, int[] used, int row) {
        if (used[row] < capacity(mode, row)) {
            return row;
        }
        for (int candidate = 0; candidate < used.length; candidate++) {
            if (candidate != row && used[candidate] < capacity(mode, candidate)) {
                return candidate;
            }
        }
        return row;      // 全部已满：留在原行，版面拥挤也不丢磁贴
    }

    /**
     * 把这块磁贴放进目标行时应有的形态：行号写成 {@code row}，尺寸收敛成该行放得下的档位。
     *
     * <p>已经在该行且档位合适时<b>原样返回同一个实例</b>——没换行的磁贴不得被写上显式行号，
     * 否则一次普通左右换位也会把整串改成四段格式（老版本就读不懂了）。
     *
     * @param mode 模式
     * @param row  目标行
     * @param tile 磁贴
     * @param current 该磁贴当前解出来的行
     */
    public static TileConfig fitRow(int mode, int row, TileConfig tile, int current) {
        int size = fitSize(mode, row, tile.size());
        if (row == current && size == tile.size() && tile.row() == row) {
            return tile;
        }
        return tile.withSize(size).withRow(row);
    }

    /** 老规则：小卡进小卡行，大卡里第一块进上排、其余进下排。 */
    static int deriveRow(int mode, int size, boolean topTaken) {
        if (mode != IDesignerController.MODE_VEHICLE && size != TileConfig.SIZE_LARGE) {
            return ROW_SMALL;
        }
        return topTaken ? ROW_MAIN : ROW_TOP;
    }

    /** 某行现有几块。 */
    public static int countInRow(int[] rows, int row) {
        int count = 0;
        for (int value : rows) {
            if (value == row) {
                count++;
            }
        }
        return count;
    }

    /**
     * 某行第 position 块在清单里的下标。
     *
     * @return 越界时返回 -1
     */
    public static int indexInRow(int[] rows, int row, int position) {
        if (position < 0) {
            return -1;
        }
        int seen = 0;
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] != row) {
                continue;
            }
            if (seen == position) {
                return i;
            }
            seen++;
        }
        return -1;
    }

    /** 下标 index 是它所在行的第几块；行内找不到时返回 -1。 */
    public static int positionInRow(int[] rows, int index) {
        if (index < 0 || index >= rows.length) {
            return -1;
        }
        int seen = 0;
        for (int i = 0; i < index; i++) {
            if (rows[i] == rows[index]) {
                seen++;
            }
        }
        return seen;
    }
}
