package com.lykeke.launcher.desktop;

/**
 * 桌面卡片区的列网格算术（纯 Java，零 android import，可 JVM 单测直验）。
 *
 * <p><b>它解决什么问题</b>：卡片区原先只有一种排列——一条横向带，每张卡占一段宽度、
 * 永远在同一行。用户要的「双排布局」是<b>每行放几张</b>可选：1 列（现状，一行一张宽卡）
 * 或 2 列（一行两张，多出来的换到下一行）。
 *
 * <p><b>为什么单独一个类</b>：列数影响三件事，而这三件事必须算出<b>同一个答案</b>：
 * <ol>
 *   <li><b>网格落位</b>：第 {@code i} 张卡落在第几列、第几排（{@link #columnOf} /
 *       {@link #gridRowOf}）；</li>
 *   <li><b>拖动命中</b>：手指落在 {@code (x, y)} 时该插到第几张之前（{@link #indexAt}）；</li>
 *   <li><b>长按拖拽重排</b>：抬起时算出的行内位置与命中用同一张表（同 {@link #indexAt}）。</li>
 * </ol>
 * 「只改视觉不改命中」是这类布局最容易犯的错：网格画在第 2 排、手指按坐标却仍按单行取位置，
 * 用户拖到第二排却掉回第一排。落位与命中同出一源，这类错配在结构上就不可能发生。
 *
 * <p><b>1 列的语义与加本功能之前逐像素相同</b>：{@link #ONE} 时每张卡独占一整行，
 * {@link #cellWidth} 返回整条带宽度、{@link #topOffset} 恒为 0——旧版式因此零迁移、
 * 零像素差，单测 {@code TileColumnGridTest#singleColumnKeepsTheOldFullWidthBand} 钉住这条。
 *
 * <p>不持有状态、不碰 View、不落盘：调用方给什么算什么是纯函数。
 */
public final class TileColumnGrid {

    /** 每行 1 张（出厂档，等同加本功能之前的版式）。 */
    public static final int ONE = 1;

    /** 每行 2 张（双排布局）。 */
    public static final int TWO = 2;

    /** 出厂列数：保持现状。 */
    public static final int DEFAULT = ONE;

    /** 合法列数，顺序即界面上的排列顺序。 */
    static final int[] ALL = {ONE, TWO};

    private TileColumnGrid() {
    }

    /**
     * 列数是否合法（只有 {@link #ONE} 与 {@link #TWO} 两档）。
     *
     * @param columns 待判定的列数
     * @return true 表示是合法档位
     */
    public static boolean isValid(int columns) {
        for (int known : ALL) {
            if (known == columns) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把任意入参收敛到合法列数：不认识的值一律回出厂档。
     *
     * <p>盘上的脏值不该让整条卡片带排成 0 列（那会把卡全挤进同一格），
     * 也不该抛异常让桌面起不来——夹回现状是最稳的处置。
     *
     * @param columns 目标列数
     * @return {@link #ONE} 或 {@link #TWO}
     */
    public static int clamp(int columns) {
        return isValid(columns) ? columns : DEFAULT;
    }

    /**
     * 下一档列数（设置项来回切）。
     *
     * @param columns 当前列数
     * @return 另一档；非法入参先收敛再取另一档
     */
    public static int next(int columns) {
        return clamp(columns) == ONE ? TWO : ONE;
    }

    /**
     * 一条带里排 {@code count} 张卡要占几排。
     *
     * @param count   卡数
     * @param columns 列数
     * @return 排数；卡数为 0 时返回 0
     */
    static int gridRows(int count, int columns) {
        int safe = clamp(columns);
        if (count <= 0) {
            return 0;
        }
        return (count + safe - 1) / safe;
    }

    /**
     * 拖拽落点反查**要不要走网格**：只有双排档走。
     *
     * <p>这一条必须按列数直接判，不能靠「网格带可不可见」间接判——
     * 带子在单列档只是 {@code GONE}（高 0 但仍挂在视图树上），
     * 拿它反查必然越界恒 −1，落点就冻在拿起那一刻，出厂默认档直接拖不动。
     *
     * @param columns 当前列数
     * @return true 表示走网格反查
     */
    static boolean usesGridForDrag(int columns) {
        return clamp(columns) == TWO;
    }

    /**
     * 第 {@code index} 张卡落在第几列（0 起）。
     *
     * @param index   行内序号（0 起）
     * @param columns 列数
     * @return 列号，恒在 {@code [0, columns)}
     */
    static int columnOf(int index, int columns) {
        int safe = clamp(columns);
        if (index <= 0) {
            return 0;
        }
        return index % safe;
    }

    /**
     * 第 {@code index} 张卡落在第几排（0 起）。
     *
     * @param index   行内序号（0 起）
     * @param columns 列数
     * @return 排号，恒 ≥ 0
     */
    static int gridRowOf(int index, int columns) {
        int safe = clamp(columns);
        if (index <= 0) {
            return 0;
        }
        return index / safe;
    }

    /**
     * 单张卡（占一列）的宽度。
     *
     * <p>{@link #ONE} 时返回整条带宽度——与加本功能之前「一张卡吃满整行」逐像素相同。
     *
     * @param bandWidthPx 卡片带可用宽度（px）；非正数返回 0
     * @param columns     列数
     * @param gapPx       列间距（px）；负数按 0
     * @return 单列宽度（px）
     */
    static int cellWidth(int bandWidthPx, int columns, int gapPx) {
        int safe = clamp(columns);
        if (bandWidthPx <= 0) {
            return 0;
        }
        if (safe == ONE) {
            return bandWidthPx;
        }
        int usable = bandWidthPx - Math.max(0, gapPx) * (safe - 1);
        return usable > 0 ? usable / safe : 0;
    }

    /**
     * 第 {@code index} 张卡的左边缘。
     *
     * @param index       行内序号
     * @param bandWidthPx 卡片带可用宽度
     * @param columns     列数
     * @param gapPx       列间距
     * @return 左边缘（px）；1 列时恒为 0
     */
    static int leftOffset(int index, int bandWidthPx, int columns, int gapPx) {
        int column = columnOf(index, columns);
        if (column == 0) {
            return 0;
        }
        int cell = cellWidth(bandWidthPx, columns, gapPx);
        return column * (cell + Math.max(0, gapPx));
    }

    /**
     * 第 {@code index} 张卡的上边缘（相对卡片带顶端）。
     *
     * @param index       行内序号
     * @param cellHeightPx 单排卡高（px）
     * @param columns     列数
     * @param gapPx       排间距
     * @return 上边缘（px）；第 0 排恒为 0
     */
    static int topOffset(int index, int cellHeightPx, int columns, int gapPx) {
        int row = gridRowOf(index, columns);
        if (row == 0) {
            return 0;
        }
        return row * (Math.max(0, cellHeightPx) + Math.max(0, gapPx));
    }

    /**
     * 一条带排 {@code count} 张卡、{@code columns} 列时占的总高度。
     *
     * @param count        卡数
     * @param cellHeightPx 单排卡高
     * @param columns      列数
     * @param gapPx        排间距
     * @return 总高（px）；卡数为 0 时返回 0
     */
    static int bandHeight(int count, int cellHeightPx, int columns, int gapPx) {
        int rows = gridRows(count, columns);
        if (rows == 0) {
            return 0;
        }
        return rows * Math.max(0, cellHeightPx) + (rows - 1) * Math.max(0, gapPx);
    }

    /**
     * 命中反查：手指落在 {@code (x, y)} 时，光标该插到第几个位置（0 = 插在行首）。
     *
     * <p><b>判定口径</b>：先按 {@code y} 定位到第几排，再按 {@code x} 与该排每张卡的
     * <b>水平中线</b>比较——落在谁左半边就插到谁前面。落在排尾右侧就插到该排末位之后。
     *
     * <p><b>为什么排是必判的</b>：双排时上一排第 2 张与下一排第 1 张的 x 区间几乎重合，
     * 只看 x 会把「拖到第二排第一个」判成「第一排第二个」——这正是「只改视觉不改命中」的病灶。
     *
     * @param x           触摸点横坐标（相对卡片带左边缘，px）
     * @param y           触摸点纵坐标（相对卡片带上边缘，px）
     * @param count       该带里现有几张卡
     * @param columns     列数
     * @param bandWidthPx 卡片带可用宽度
     * @param cellHeightPx 单排卡高
     * @param gapPx       间距
     * @return 落点（0 ~ count）；带里没有卡时返回 0
     */
    static int indexAt(float x, float y, int count, int columns,
                       int bandWidthPx, int cellHeightPx, int gapPx) {
        if (count <= 0) {
            return 0;
        }
        int safe = clamp(columns);
        int cell = cellWidth(bandWidthPx, safe, gapPx);
        int gap = Math.max(0, gapPx);
        int row = gridRowOfAt(y, cellHeightPx, safe, gap, count);
        int start = row * safe;
        int end = Math.min(count, start + safe);
        for (int i = start; i < end; i++) {
            int left = columnOf(i, safe) * (cell + gap);
            if (x < left + cell / 2f) {
                return i;
            }
        }
        return end;
    }

    /**
     * 纵坐标落在第几排。
     *
     * <p>钳到 {@code [0, 最后一排]}：手指拖到带子上下沿之外时不该算出越界排号，
     * 否则落点会变成 {@code count} 之外的数。最后一排的推算用「现有卡数能凑出的排数」，
     * 不用「按坐标除出来的排数」，这样带子比内容高时也不会算出空排。
     *
     * @param y            纵坐标（相对带子上边缘）
     * @param cellHeightPx 单排卡高
     * @param columns      列数
     * @param gapPx        排间距
     * @param count        卡数
     * @return 排号，恒在 {@code [0, gridRows(count, columns) - 1]}
     */
    static int gridRowOfAt(float y, int cellHeightPx, int columns, int gapPx, int count) {
        int last = Math.max(0, gridRows(count, columns) - 1);
        int pitch = Math.max(0, cellHeightPx) + Math.max(0, gapPx);
        if (pitch <= 0 || y <= 0f) {
            return 0;
        }
        int row = (int) (y / pitch);
        return Math.max(0, Math.min(last, row));
    }
}
