package com.lykeke.launcher.designer;

/**
 * 一块桌面磁贴的配置（domain 层不可变值对象）。
 *
 * <p>八个字段就是设计器能改的全部内容：这块磁贴是谁（{@link #id()}）、叫什么
 * （{@link #label()}）、显示不显示（{@link #visible()}）、排第几（{@link #order()}）、
 * 多大（{@link #size()}）、摆在哪一行（{@link #row()}）、从第几格起（{@link #col()}）、
 * 占几格（{@link #span()}）。值对象本身不可变，改配置一律经 {@code with*} 产生新实例，
 * 避免多处共享同一份可变状态。
 *
 * <p><b>文案</b>：{@code label} 是不含中文的文案检索 key（如 {@code tile_weather}），
 * ui 层据此映射到 {@code R.string}；domain 层不内联中文界面文案。
 *
 * <p><b>尺寸档与格数</b>：{@link #SIZE_SMALL} 1×1、{@link #SIZE_WIDE} 2×1、
 * 逐像素相同。卡片带改成一条 {@value IDesignerController#GRID_CELLS} 格的网格之后，
 * 老档位按 {@link #spanOfSize(int)} 换算成格数（1 → 2 格、2 → 4 格、3 → 6 格），
 * 换算比例正好是 2 倍，因此老档位的实际宽度**一分不差**。
 *
 * <p><b>格数只有一个推导入口</b>：{@link #spanOf()} 是「这块磁贴最终占几格」的唯一答案，
 * 排布层与交互层都调它，不各自再推一遍。{@link #span()} 返回的是<b>用户显式选的值</b>
 * （{@link IDesignerController#SPAN_AUTO} 表示没选过），落盘要的是它，排布要的是
 * {@link #spanOf()}。
 *
 * <p><b>列</b>：{@link #col()} 是起始格号（0 起），{@link IDesignerController#COL_AUTO}
 * 表示「自动排在上一张右边」。列是用户拖出来的位置，程序不替他定。
 *
 * <p><b>行</b>：{@link #row()} 是磁贴所在行（{@link TileRowRules#ROW_TOP} 等），
 * {@link TileRowRules#NO_ROW} 表示「没指定，按尺寸档推导」——加行号之前的所有配置
 * 都是这个值，因此老用户的版式原样还原，不会有任何磁贴被挪位。
 *
 * <p><b>落盘</b>：{@link #id()}、{@link #visible()}、{@link #size()} 写进磁贴串
 * 叠加键，且只记用户显式摆过的值。label 由磁贴 id 推导——存储里不写文案。
 */
public final class TileConfig {

    /** 1×1 小磁贴（老档位，占 {@value #SPAN_OF_SMALL} 格）。 */
    public static final int SIZE_SMALL = IDesignerController.SIZE_SMALL;

    /** 2×1 宽磁贴（老档位，占 {@value #SPAN_OF_WIDE} 格）。 */
    public static final int SIZE_WIDE = IDesignerController.SIZE_WIDE;

    /** 2×2 大磁贴（老档位，占整行 {@value #SPAN_OF_LARGE} 格）。 */
    public static final int SIZE_LARGE = IDesignerController.SIZE_LARGE;

    /** 老档位小卡换算成几格。 */
    private static final int SPAN_OF_SMALL = 2;

    /** 老档位宽卡换算成几格。 */
    private static final int SPAN_OF_WIDE = 4;

    /** 老档位大卡换算成几格（整行）。 */
    private static final int SPAN_OF_LARGE = IDesignerController.GRID_CELLS;

    private final String id;
    private final String label;
    private final boolean visible;
    private final int order;
    private final int size;
    private final int row;
    private final int col;
    private final int span;
    private final int textStyle;
    /** 垂直偏移档，取值见 {@link TileTextStyle} 的 {@code ALIGN_*}。 */
    private final int alignStyle;
    /** 内边距档，取值见 {@link TileTextStyle} 的 {@code PADDING_*}。 */
    private final int paddingStyle;

    /**
     * 兼容旧调用的构造：尺寸取 {@link #SIZE_LARGE}、行取 {@link TileRowRules#NO_ROW}、
     * 列与格数取自动、字号 / 偏移 / 内边距取默认档——全部与这些功能引入前的行为一致。
     *
     * @param id      磁贴 token，取值见 {@link IDesignerController#TILE_MUSIC} 等常量；null 视为空串
     * @param label   文案检索 key；null 视为空串
     * @param visible 是否显示
     * @param order   在清单中的下标，0 起
     */
    public TileConfig(String id, String label, boolean visible, int order) {
        this(id, label, visible, order, SIZE_LARGE, TileRowRules.NO_ROW);
    }

    /**
     * @param id      磁贴 token；null 视为空串
     * @param label   文案检索 key；null 视为空串
     * @param visible 是否显示
     * @param order   在清单中的下标，0 起
     * @param size    尺寸档，取值见 {@link #SIZE_SMALL} 等；非法值按 {@link #SIZE_LARGE} 存
     */
    public TileConfig(String id, String label, boolean visible, int order, int size) {
        this(id, label, visible, order, size, TileRowRules.NO_ROW);
    }

    /**
     * @param id      磁贴 token；null 视为空串
     * @param label   文案检索 key；null 视为空串
     * @param visible 是否显示
     * @param order   在清单中的下标，0 起
     * @param size    尺寸档，取值见 {@link #SIZE_SMALL} 等；非法值按 {@link #SIZE_LARGE} 存
     * @param row     所在行；负数（含 {@link TileRowRules#NO_ROW}）表示按尺寸档推导
     */
    public TileConfig(String id, String label, boolean visible, int order, int size, int row) {
        this(id, label, visible, order, size, row, IDesignerController.COL_AUTO,
                IDesignerController.SPAN_AUTO);
    }

    /**
     * @param id      磁贴 token；null 视为空串
     * @param label   文案检索 key；null 视为空串
     * @param visible 是否显示
     * @param order   在清单中的下标，0 起
     * @param size    尺寸档，取值见 {@link #SIZE_SMALL} 等；非法值按 {@link #SIZE_LARGE} 存
     * @param row     所在行；负数（含 {@link TileRowRules#NO_ROW}）表示按尺寸档推导
     * @param col     起始格号；{@link IDesignerController#COL_AUTO} 表示自动排，越界值同样按自动存
     * @param span    占几格；{@link IDesignerController#SPAN_AUTO} 表示按尺寸档推导，越界值同样按自动存
     */
    public TileConfig(String id, String label, boolean visible, int order, int size, int row,
                      int col, int span) {
        this(id, label, visible, order, size, row, col, span,
                TileTextStyle.TEXT_MEDIUM, TileTextStyle.ALIGN_CENTER,
                TileTextStyle.PADDING_STANDARD);
    }

    /**
     *
     * <p>老存档没有这三项，由 {@link DesignerTileCatalog} 在解析时用一个显式的
     * {@code withStyle} 补默认档——不靠「构造器悄悄兜底」，因为「用户选了中档」与
     * 「旧数据没有这一项」在落盘时要区分：前者不必写盘，后者更不必（默认档不落盘，
     *
     * @param textStyle    字号档，取值见 {@link TileTextStyle#TEXT_MEDIUM} 等；非法值按默认档存
     * @param alignStyle   垂直偏移档；非法值按默认档存
     * @param paddingStyle 内边距档；非法值按默认档存
     */
    public TileConfig(String id, String label, boolean visible, int order, int size, int row,
                      int col, int span, int textStyle, int alignStyle, int paddingStyle) {
        this.id = id == null ? "" : id;
        this.label = label == null ? "" : label;
        this.visible = visible;
        this.order = order;
        this.size = isValidSize(size) ? size : SIZE_LARGE;
        this.row = row < 0 ? TileRowRules.NO_ROW : row;
        this.col = isValidCol(col) ? col : IDesignerController.COL_AUTO;
        this.span = isValidSpan(span) ? span : IDesignerController.SPAN_AUTO;
        this.textStyle = TileTextStyle.normalizeText(textStyle);
        this.alignStyle = TileTextStyle.normalizeAlign(alignStyle);
        this.paddingStyle = TileTextStyle.normalizePadding(paddingStyle);
    }

    /** 是否为本类认可的尺寸档（落盘解析据此判定坏配置）。 */
    public static boolean isValidSize(int size) {
        return size == SIZE_SMALL || size == SIZE_WIDE || size == SIZE_LARGE;
    }

    /**
     * 起始格号是否合法：{@link IDesignerController#COL_AUTO} 或 0~{@value IDesignerController#GRID_CELLS}-1。
     *
     * <p>越界的列在构造时按自动存：脏值只丢这一个字段，不连累整条配置。
     */
    public static boolean isValidCol(int col) {
        return col == IDesignerController.COL_AUTO
                || (col >= 0 && col < IDesignerController.GRID_CELLS);
    }

    /**
     * 格数是否合法：{@link IDesignerController#SPAN_AUTO}（按尺寸档推导）或 1~{@value IDesignerController#GRID_CELLS}。
     *
     * <p>越界的格数在构造时按自动存，与列的脏值口径一致。
     */
    public static boolean isValidSpan(int span) {
        return span == IDesignerController.SPAN_AUTO
                || (span >= IDesignerController.SPAN_MIN && span <= IDesignerController.GRID_CELLS);
    }

    /**
     * 老尺寸档换算成几格——<b>全工程唯一一处换算</b>，排布层与交互层都调这里。
     *
     * <p>1×1 → 2 格、2×1 → 4 格、2×2 → 6 格（整行）。比例是 2 倍：老带按 3 格算，
     * 新带按 6 格算，1/3 屏与 2/6 屏是同一段像素，所以老用户的卡片宽度一分不差。
     *
     * <p>非法档按整行处理，与读坏配置时「回落大卡」同一取向。
     *
     * @param size 尺寸档，取值见 {@link #SIZE_SMALL} 等
     */
    public static int spanOfSize(int size) {
        if (size == SIZE_SMALL) {
            return SPAN_OF_SMALL;
        }
        if (size == SIZE_WIDE) {
            return SPAN_OF_WIDE;
        }
        return SPAN_OF_LARGE;
    }

    /**
     * 格数换算回<b>最接近的老尺寸档</b>——用户显式改格数时用它同步 {@code size}。
     *
     * <p>为什么要同步：磁贴串里的 {@code size} 与网格上的实际宽度必须是同一件事。
     *
     * <p>分档口径（与 {@link #spanOfSize(int)} 互为逆映射）：≤2 格算 1×1、≤4 格算 2×1、
     * 其余算 2×2。用户选的精确格数由 {@link #span()} 单独记住，本方法只为老字段兜底。
     *
     * @param span        格数；{@link IDesignerController#SPAN_AUTO} 或越界值按整行处理
     * @param currentSize 当前尺寸档，仅在 {@code span} 为自动时用来原样保留
     */
    public static int sizeOfSpan(int span, int currentSize) {
        if (span <= IDesignerController.SPAN_AUTO) {
            return isValidSize(currentSize) ? currentSize : SIZE_LARGE;
        }
        if (span <= SPAN_OF_SMALL) {
            return SIZE_SMALL;
        }
        return span <= SPAN_OF_WIDE ? SIZE_WIDE : SIZE_LARGE;
    }

    /** 磁贴 token。 */
    public String id() {
        return id;
    }

    /** 文案检索 key（ui 层映射到字符串资源）。 */
    public String label() {
        return label;
    }

    /** 是否显示。 */
    public boolean visible() {
        return visible;
    }

    /** 在清单中的下标，0 起。 */
    public int order() {
        return order;
    }

    /** 尺寸档：{@link #SIZE_SMALL} / {@link #SIZE_WIDE} / {@link #SIZE_LARGE}。 */
    public int size() {
        return size;
    }

    /**
     * 所在行；{@link TileRowRules#NO_ROW} 表示没指定、按尺寸档与清单顺序推导
     * （加行号之前的配置与出厂清单都是这个值）。
     */
    public int row() {
        return row;
    }

    /** 起始格号（0 起）；{@link IDesignerController#COL_AUTO} 表示自动排在上一张右边。 */
    public int col() {
        return col;
    }

    /** 用户显式选的格数；{@link IDesignerController#SPAN_AUTO} 表示按尺寸档推导。 */
    public int span() {
        return span;
    }

    public int textStyle() {
        return textStyle;
    }

    /** 垂直偏移档，取值见 {@link TileTextStyle} 的 {@code ALIGN_*}。 */
    public int alignStyle() {
        return alignStyle;
    }

    /** 内边距档，取值见 {@link TileTextStyle} 的 {@code PADDING_*}。 */
    public int paddingStyle() {
        return paddingStyle;
    }

    /**
     * 这三项排版档是不是全是默认档。
     *
     * <p>落盘层据此决定「要不要写这个键」：全是默认档就代表用户没调过，
     * 闪存里因此不必出现 {@code designer_style_N}，老存档与出厂配置的写盘结果
     */
    public boolean hasDefaultStyle() {
        return textStyle == TileTextStyle.TEXT_MEDIUM
                && alignStyle == TileTextStyle.ALIGN_CENTER
                && paddingStyle == TileTextStyle.PADDING_STANDARD;
    }

    /**
     * 这块磁贴最终占几格——排布与交互的唯一入口。
     *
     * <p>显式选过就用选的，没选过按 {@link #spanOfSize(int)} 从老尺寸档推导。
     * 冲突时以 {@code span} 为准（老字段只做兜底，绝不复写用户的选择）。
     */
    public int spanOf() {
        return span > IDesignerController.SPAN_AUTO ? span : spanOfSize(size);
    }

    /** 复制一份并改显隐；其余字段保持不变。 */
    public TileConfig withVisible(boolean newVisible) {
        return new TileConfig(id, label, newVisible, order, size, row, col, span,
                textStyle, alignStyle, paddingStyle);
    }

    /** 复制一份并改顺序；其余字段保持不变。 */
    public TileConfig withOrder(int newOrder) {
        return new TileConfig(id, label, visible, newOrder, size, row, col, span,
                textStyle, alignStyle, paddingStyle);
    }

    /** 复制一份并改尺寸档；其余字段保持不变（显式格数不会因此被改掉）。 */
    public TileConfig withSize(int newSize) {
        return new TileConfig(id, label, visible, order, newSize, row, col, span,
                textStyle, alignStyle, paddingStyle);
    }

    /**
     * 复制一份并改所在行。
     *
     * @param newRow 目标行；负数（含 {@link TileRowRules#NO_ROW}）表示回到「按尺寸档推导」
     */
    public TileConfig withRow(int newRow) {
        return new TileConfig(id, label, visible, order, size, newRow, col, span,
                textStyle, alignStyle, paddingStyle);
    }

    /**
     * 复制一份并改起始格号。
     *
     * @param newCol 0~5；{@link IDesignerController#COL_AUTO} 表示自动排在上一张右边
     */
    public TileConfig withCol(int newCol) {
        return new TileConfig(id, label, visible, order, size, row, newCol, span,
                textStyle, alignStyle, paddingStyle);
    }

    /**
     * 复制一份并改格数。
     *
     * @param newSpan 1~6；{@link IDesignerController#SPAN_AUTO} 表示回到按尺寸档推导
     */
    public TileConfig withSpan(int newSpan) {
        return new TileConfig(id, label, visible, order, size, row, col, newSpan,
                textStyle, alignStyle, paddingStyle);
    }

    /**
     *
     * <p>三个档一次性传入而不是分成三个 {@code withTextStyle} / {@code withAlign}：
     * 它们总是一起落在同一个落盘键上，分开传会让调用方误以为可以只改一个而读到另外两个的旧值。
     * 非法值由构造器降级成各自的默认档。
     *
     * @param newText    字号档，取值见 {@link TileTextStyle#TEXT_SMALL} 等
     * @param newAlign   垂直偏移档，取值见 {@link TileTextStyle#ALIGN_TOP} 等
     * @param newPadding 内边距档，取值见 {@link TileTextStyle#PADDING_COMPACT} 等
     */
    public TileConfig withStyle(int newText, int newAlign, int newPadding) {
        return new TileConfig(id, label, visible, order, size, row, col, span,
                newText, newAlign, newPadding);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TileConfig)) {
            return false;
        }
        TileConfig other = (TileConfig) o;
        return visible == other.visible && order == other.order && size == other.size
                && row == other.row && col == other.col && span == other.span
                && textStyle == other.textStyle && alignStyle == other.alignStyle
                && paddingStyle == other.paddingStyle
                && id.equals(other.id) && label.equals(other.label);
    }

    @Override
    public int hashCode() {
        int result = id.hashCode();
        result = 31 * result + label.hashCode();
        result = 31 * result + (visible ? 1 : 0);
        result = 31 * result + order;
        result = 31 * result + size;
        result = 31 * result + row;
        result = 31 * result + col;
        result = 31 * result + span;
        result = 31 * result + textStyle;
        result = 31 * result + alignStyle;
        result = 31 * result + paddingStyle;
        return result;
    }

    @Override
    public String toString() {
        return "TileConfig{" + id + ", " + label + ", visible=" + visible
                + ", order=" + order + ", size=" + size + ", row=" + row
                + ", col=" + col + ", span=" + span + ", text=" + textStyle
                + ", align=" + alignStyle + ", padding=" + paddingStyle + '}';
    }
}
