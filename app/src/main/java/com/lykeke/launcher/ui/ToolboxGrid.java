package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>只干排布</b>：本类不生成磁贴、不绑定数据、不持状态。输入一份按焦点顺序排好的
 * 磁贴清单，输出「若干行 + 每行若干列」的版面。磁贴清单的唯一真相来源是
 * {@link com.lykeke.launcher.domain.ToolboxTiles}。
 *
 * <b>整页全屏 + 两列大卡</b>（23 块磁贴要滚 6 屏），而 {@code 界面规范.md} §8.6
 * 写的是「<b>居中弹层，宽屏宽 72%，每行 5 格</b>」——实现与规范脱节，于是按规范改回五列。
 *
 * <b>四张磁贴的内容全部越界</b>：
 * <ul>
 *   <li>天气卡：描述之后「天气加载中…」竖成三行、冲出卡片下沿；</li>
 *   <li>车辆信号卡：描述折成两行压住「车辆信号探测」按钮；</li>
 *   <li>封面服务卡：「未启动」与「启动」按钮叠在一起；</li>
 *   <li>抬头显示车道图卡：内容冲出面板右沿被裁掉。</li>
 * </ul>
 * （旧注释自述过），没算描述行与按钮：1280 屏面板 921dp ÷ 5 ≈ 176dp/格，
 * 而「图标 + 标题 + 两行描述 + 一枚 44dp 按钮」至少要 {@link #MIN_CELL_WIDTH_DP}
 * = 280dp 才排得下。
 *
 * <p><b>本轮的两条改法</b>：
 * <ol>
 *   <li><b>列数按「内容排得下」判</b>：{@link #columnCount(int)} 先按阶梯取名义档位
 *       （1100 / 720 / 360dp），再用 {@link #cellWidthDp(int, int)} 复核每格实得宽度——
 *       不足 {@link #MIN_CELL_WIDTH_DP} = 288dp 就降一档。
 *       1280 档（面板 922dp）落在三列，每格 291dp ≥ 288dp；</li>
 *   <li><b>磁贴内容自身防溢出</b>：标题 1 行、描述 2 行（{@code ellipsize="end"}）、
 *       按钮宽 {@code match_parent} 且排在描述<b>之后</b>——
 *       即使某块磁贴的内容比一格宽，它也只能被截断，不会压住别的元素。</li>
 * </ol>
 *
 * 「工具箱怎么不是满屏的设计？」——满屏之后 1280 档列数从 3 升到 4，
 * 每格 (1280−32−24)/4 = <b>306dp</b>（比下限 288dp 余 18dp，比改前的 291dp 还宽），
 * 28 块磁贴从「滚 5 屏」收成「滚 2 屏」。
 *
 * <p><b>顺序即焦点顺序</b>：{@link #rows(int, int)} 恒定按「行内从左到右、行间从上到下」
 * 铺满，第 i 块磁贴永远落在第 i 个格位，不做任何重排。方向键因此能按
 * {@code ToolboxTiles.all()} 的顺序一格一格走，不跳格。
 *
 * <p><b>日夜档只转发</b>：{@link #setDayNightMode(ViewGroup, int)} 沿视图树找到实际挂着的
 * 磁贴逐个转发档位，不重建行、不重排，焦点因此不会因切档而丢。色值映射在
 * {@link ToolboxTileColors} 一处，本类<b>不碰任何颜色</b>。
 */
public final class ToolboxGrid {

    /**
     * 五列档的<b>名义</b>门槛（面板宽 dp）：阶梯上「从这里起先试五列」。
     *
     * <p><b>为什么从 560dp 提到 1100dp</b>：560dp 那一档是按
     * 「24dp 图标 + 16sp 名称」估的（每格 96dp），<b>没算描述行与按钮</b>。
     * 1280 屏面板是 922dp，五列每格约 176dp——塞不下描述与按钮，
     *
     * <p><b>名义 ≠ 生效</b>：本档还有一道硬下限
     * {@link #MIN_CELL_WIDTH_DP} = 288dp（磁贴都带描述与按钮，五列也不例外），
     * 所以五列真正成立要到面板 {@link #FIVE_COLUMN_CONTENT_MIN_WIDTH_DP}
     * = 1504dp（约 2089dp 的屏）。门槛写 1100dp 是<b>阶梯的档位标记</b>，
     * 真正决定列数的是那道 288dp 的内容判据。
     */
    public static final int FIVE_COLUMN_MIN_WIDTH_DP = 1100;

    /**
     * 四列档的<b>名义</b>门槛（面板宽 dp）：阶梯上「从这里起先试四列」。
     *
     * 从 922dp 变成 1280dp，四列每格 (1280−32−24)/4 = 306dp ≥ 288dp，
     * 排得下描述与按钮，并且比改前三列的 291dp 还宽。
     *
     * <p><b>名义 1000dp，生效 {@link #FOUR_COLUMN_CONTENT_MIN_WIDTH_DP} = 1208dp</b>：
     * 1000dp 那一档四列每格只有 (1000−32−24)/4 = 236dp &lt; 288dp 下限，
     * 按 {@link #columnCount(int)} 的「内容排得下」语义要降成三列。
     */
    public static final int FOUR_COLUMN_MIN_WIDTH_DP = 1000;

    /**
     * 三列档的<b>名义</b>门槛（面板宽 dp）：阶梯上「从这里起先试三列」。
     *
     * <p><b>名义 720dp，生效 {@link #THREE_COLUMN_CONTENT_MIN_WIDTH_DP} = 912dp</b>：
     * 720dp 那一档三列每格只有 224dp &lt; 288dp 下限，按
     * {@link #columnCount(int)} 的「内容排得下」语义要降成两列。
     */
    public static final int THREE_COLUMN_MIN_WIDTH_DP = 720;

    /**
     * 两列档的<b>名义</b>门槛（面板宽 dp）：阶梯上「从这里起先试两列」。
     *
     * <p><b>名义 360dp，生效 {@link #TWO_COLUMN_CONTENT_MIN_WIDTH_DP} = 616dp</b>：
     * 360dp 那一档两列每格只有 160dp &lt; 288dp 下限，要降成一列。
     */
    public static final int TWO_COLUMN_MIN_WIDTH_DP = 360;

    /**
     * 单格的最小宽度（dp）：<b>所有档位都适用</b>的硬下限——
     * 低于它「图标 + 标题 + 两行描述 + 按钮」排不下。
     *
     * <p><b>288dp 从哪来</b>：图标 {@code toolbox_tile_icon_size} 40dp；
     * 标题一行 {@code text_card_title} 20sp 约 28dp；描述两行
     * {@code text_card_body} 16sp 约 44dp；按钮 44dp；
     * 间隙 {@code toolbox_tile_content_gap} 8dp × 3 = 24dp；
     * 磁贴内边距 {@code card_padding} 16dp × 2 = 32dp。
     * 合计 ≈ 212dp。留两行描述被截断的余量取 **288dp**——
     * 它是<b>硬下限</b>：低于它，磁贴里的描述与按钮必然互相压
     *
     * <p>实测：1280 档每格实得宽度<b>正好 280dp</b>——压在规范下限上，
     * 在这一档是<b>临界通过</b>：任何一次内缩 / 列缝调整都会立刻踩回去。
     * <p><b>288 = 280 + 8</b>：留出的余量<b>正好等于一档列缝</b>
     * （{@code sg_dialog_gap} 8dp）——「动一次列缝不踩线」的量。
     * 目标车机 1280 屏的面板宽从 922dp 变成 <b>1280dp</b>，列数从 3 升到
     * {@link #COLUMNS_FOUR}，每格 (1280−32−24)/4 = <b>306dp</b> ≥ 288dp，
     * <b>余 18dp</b>（比改前三列的 291dp 余 3dp 还宽）。
     *
     * <p><b>为何五列也适用</b>：§8.6 说「五列只放图标 + 短名」，
     * 但本工程的磁贴<b>一律带描述、多数还带按钮</b>——
     * 藏掉描述与按钮等于把功能藏起来，所以五列档也必须守住这道下限。
     */
    public static final int MIN_CELL_WIDTH_DP = 288;

    /** 面板内缩合计（dp）：{@code sg_dialog_pad} 16dp × 2（w900dp 档）。 */
    private static final int PANEL_PADDING_DP = 32;

    /** 列间缝（dp）：{@code sg_dialog_gap} 8dp（w900dp 档）。 */
    private static final int COLUMN_GAP_DP = 8;

    /**
     * 五列档真正成立的最小面板宽（dp）：
     * 5 × {@link #MIN_CELL_WIDTH_DP} + 面板内缩 + 四条列缝 = 1440 + 32 + 32 = 1504dp。
     *
     * <p>由 {@link #columnCount(int)} 的内容判据推出，不另写死——单测按公式核对。
     */
    public static final int FIVE_COLUMN_CONTENT_MIN_WIDTH_DP =
            MIN_CELL_WIDTH_DP * 5 + PANEL_PADDING_DP + COLUMN_GAP_DP * 4;

    /**
     * 四列档真正成立的最小面板宽（dp）：
     * 4 × {@link #MIN_CELL_WIDTH_DP} + 面板内缩 + 三条列缝 = 1152 + 32 + 24 = 1208dp。
     *
     * 每格 (1280−32−24)/4 = 306dp。
     */
    public static final int FOUR_COLUMN_CONTENT_MIN_WIDTH_DP =
            MIN_CELL_WIDTH_DP * 4 + PANEL_PADDING_DP + COLUMN_GAP_DP * 3;

    /**
     * 三列档真正成立的最小面板宽（dp）：
     * 3 × {@link #MIN_CELL_WIDTH_DP} + 面板内缩 + 两条列缝 = 864 + 32 + 16 = 912dp。
     */
    public static final int THREE_COLUMN_CONTENT_MIN_WIDTH_DP =
            MIN_CELL_WIDTH_DP * 3 + PANEL_PADDING_DP + COLUMN_GAP_DP * 2;

    /**
     * 两列档真正成立的最小面板宽（dp）：
     * 2 × {@link #MIN_CELL_WIDTH_DP} + 面板内缩 + 一条列缝 = 576 + 32 + 8 = 616dp。
     */
    public static final int TWO_COLUMN_CONTENT_MIN_WIDTH_DP =
            MIN_CELL_WIDTH_DP * 2 + PANEL_PADDING_DP + COLUMN_GAP_DP;

    /** 窄屏版面：一列。 */
    public static final int COLUMNS_NARROW = 1;

    /** 中屏版面：两列。 */
    public static final int COLUMNS_MEDIUM = 2;

    /**
     * 中宽屏版面：三列。
     *
     * 满屏后 1280 档升到 {@link #COLUMNS_FOUR}，这一档留给 912~1207dp 的面板宽。
     */
    public static final int COLUMNS_THREE = 3;

    /**
     * 宽屏版面：四列（目标屏 1280×768@160 满屏后落在这一档）。
     *
     * 比下限 288dp 余 18dp——描述与按钮都排得下，比改前三列的 291dp 还宽。
     */
    public static final int COLUMNS_FOUR = 4;

    /** 超宽屏版面：五列（面板 ≥1504dp 时每格才够放下描述与按钮）。 */
    public static final int COLUMNS_WIDE = 5;

    /**
     * 面板宽（dp）→ 列数。纯函数，可单测。
     *
     * <p><b>语义是「内容排得下」，不是「名称排得下」</b>：先按阶梯取名义档位
     * （≥1100 五列 / ≥1000 四列 / ≥720 三列 / ≥360 两列 / 其余一列），
     * 再用 {@link #cellWidthDp(int, int)} 复核每格实得宽度——
     * 不足 {@link #MIN_CELL_WIDTH_DP} 就降一档。
     *
     * 实得每格装不下内容」。只搬门槛不搬语义，同样的坑会再踩一次。
     *
     * @param widthDp 可用宽度（dp）；非正数按窄屏处理，保证仍能排出一列
     * @return {@link #COLUMNS_WIDE} / {@link #COLUMNS_FOUR} / {@link #COLUMNS_THREE} /
     *         {@link #COLUMNS_MEDIUM} / {@link #COLUMNS_NARROW}
     */
    public static int columnCount(int widthDp) {
        int columns = nominalColumns(widthDp);
        while (columns > COLUMNS_NARROW
                && cellWidthDp(widthDp, columns) < MIN_CELL_WIDTH_DP) {
            columns = demote(columns);
        }
        return columns;
    }

    /** 阶梯上的名义档位（不看每格实得宽度）。 */
    private static int nominalColumns(int widthDp) {
        if (widthDp >= FIVE_COLUMN_MIN_WIDTH_DP) {
            return COLUMNS_WIDE;
        }
        if (widthDp >= FOUR_COLUMN_MIN_WIDTH_DP) {
            return COLUMNS_FOUR;
        }
        if (widthDp >= THREE_COLUMN_MIN_WIDTH_DP) {
            return COLUMNS_THREE;
        }
        return widthDp >= TWO_COLUMN_MIN_WIDTH_DP ? COLUMNS_MEDIUM : COLUMNS_NARROW;
    }

    /** 降一档：五列 → 四列 → 三列 → 两列 → 一列。 */
    private static int demote(int columns) {
        if (columns == COLUMNS_WIDE) {
            return COLUMNS_FOUR;
        }
        if (columns == COLUMNS_FOUR) {
            return COLUMNS_THREE;
        }
        return columns == COLUMNS_THREE ? COLUMNS_MEDIUM : COLUMNS_NARROW;
    }

    /**
     * 面板宽（dp）+ 列数 → 每格实得宽度（dp）。
     *
     * 内容放不下」。要把它变成一条可断言的硬约束，就得有一个地方
     * 能算出「这一格到底有多宽」——于是有了它。它只做算术，
     * 不碰任何 View，可在 JVM 单测里逐个边界断言。
     *
     * <p><b>怎么算</b>：面板宽扣掉面板内缩（{@code sg_dialog_pad} 16dp × 2 = 32dp）
     * 与列间缝（{@code sg_dialog_gap} 8dp × (列数 − 1)），再平均分给每一格。
     *
     * @param panelWidthDp 面板可用宽（dp）
     * @param columns      列数；小于 1 按 1 列处理
     * @return 每格实得宽度（dp）；面板宽非正数时返回 0
     */
    public static int cellWidthDp(int panelWidthDp, int columns) {
        if (panelWidthDp <= 0) {
            return 0;
        }
        int perRow = Math.max(1, columns);
        int usable = panelWidthDp - PANEL_PADDING_DP - COLUMN_GAP_DP * (perRow - 1);
        if (usable <= 0) {
            return 0;
        }
        return usable / perRow;
    }

    /**
     * 把磁贴清单切成「一行一格位」的下标表。纯函数，可单测。
     *
     * <p>返回值是行优先的二维下标表：{@code rows[r][c]} 是第 r 行第 c 列应放的磁贴下标。
     * 最后一行不满时该行数组更短（不补占位），占位由 {@link #layoutTiles} 自己补——
     * 本函数只表达「磁贴怎么排」，不掺版面细节。
     *
     * @param tileCount 磁贴数量；非正数返回空表
     * @param columns   列数；小于 1 按 1 列处理
     * @return 行优先下标表，按下标摊平后恒为 {@code 0..tileCount-1}
     */
    public static int[][] rows(int tileCount, int columns) {
        int perRow = Math.max(1, columns);
        int count = Math.max(0, tileCount);
        int rowCount = count == 0 ? 0 : (count + perRow - 1) / perRow;
        int[][] table = new int[rowCount][];
        for (int row = 0; row < rowCount; row++) {
            int from = row * perRow;
            int size = Math.min(count - from, perRow);
            table[row] = new int[size];
            for (int c = 0; c < size; c++) {
                table[row][c] = from + c;
            }
        }
        return table;
    }

    /**
     * 把磁贴按行列摆进宿主容器：先清空，再逐行建立横向容器，每块磁贴等权占一格。
     *
     * <p>最后一行不满时补空位（等权透明占位），让两块磁贴的宽度与上一行一致——
     * 否则末尾那块会被拉成整行宽，两列版面立刻破相。
     *
     * @param host    宿主容器（布局里的纵向 {@link LinearLayout}），为 null 时什么都不做
     * @param tiles   磁贴视图，顺序即焦点顺序；为 null 时什么都不做
     * @param widthDp 可用宽度（dp），决定列数
     */
    public void layoutTiles(ViewGroup host, List<ToolboxTileView> tiles, int widthDp) {
        if (host == null || tiles == null) {
            return;
        }
        host.removeAllViews();
        int columns = columnCount(widthDp);
        int gap = gapPx(host.getContext());
        int[][] table = rows(tiles.size(), columns);
        for (int row = 0; row < table.length; row++) {
            LinearLayout line = newRow(host, row == 0 ? 0 : gap);
            for (int c = 0; c < columns; c++) {
                line.addView(cellOf(host, tiles, table[row], c), cellParams(c, gap));
            }
            host.addView(line);
        }
    }

    /** 建一行横向容器；行间距只在第 2 行起生效。 */
    private static LinearLayout newRow(ViewGroup host, int topMargin) {
        LinearLayout line = new LinearLayout(host.getContext());
        line.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        line.setLayoutParams(lp);
        return line;
    }

    /** 该行的第 c 格：有磁贴就给磁贴，没有就补一块不参与焦点遍历的占位。 */
    private static View cellOf(ViewGroup host, List<ToolboxTileView> tiles,
                               int[] rowIndexes, int c) {
        if (c < rowIndexes.length) {
            return tiles.get(rowIndexes[c]);
        }
        return new Spacer(host.getContext());
    }

    /** 一格的参数：等权、撑满行高，第 2 列起留左边距。 */
    private static LinearLayout.LayoutParams cellParams(int column, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = column == 0 ? 0 : gap;
        return lp;
    }

    /** 磁贴间距（px）：走 {@code dimens.xml} 的 {@code sg_dialog_gap}（8dp），不另写魔数。 */
    private static int gapPx(Context context) {
        return Math.round(context.getResources().getDimension(R.dimen.sg_dialog_gap));
    }

    /** 末行补位用的空白格：不画、不获焦、不进无障碍树，只撑住等权宽度。 */
    private static final class Spacer extends View {

        Spacer(Context context) {
            super(context);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
    }

    // ---------------- 日夜档（只转颜色，不改排布） ----------------

    /**
     * 把日夜档转发给网格里的每一块磁贴。
     *
     * <p><b>只转发</b>：不重建行、不重排、不碰列数、不碰焦点顺序——已挂上去的磁贴原对象
     * 收下新的档位，焦点因此留在原来那块上，方向键路径一个字都不变。
     *
     * <p>遍历的是<b>整棵子树里实现了 {@link DayNightTarget} 的视图</b>，而不是某一份旁路清单：
     * {@link #layoutTiles} 把磁贴放进「行 → 格位」两级容器，任一行末格被占位块替换后，
     * 旁路清单就会和真实挂载的磁贴对不上。直接问视图树「实际挂着哪些可换档视图」，
     * 永远与屏幕上看到的一致。
     *
     * @param root         网格宿主容器（{@code ll_toolbox_grid}）；为 null 时什么都不做
     * @param dayNightMode {@code 0} 日间 / {@code 1} 夜间，其余按日间处理
     * @return 实际收到档位的视图数量（调用方可据此核对是否遍历完整）
     */
    public int setDayNightMode(ViewGroup root, int dayNightMode) {
        if (root == null) {
            return 0;
        }
        List<DayNightTarget> targets = new ArrayList<DayNightTarget>();
        collectTargets(root, targets);
        for (int i = 0; i < targets.size(); i++) {
            targets.get(i).setDayNightMode(dayNightMode);
        }
        return targets.size();
    }

    /** 深度优先收集子树里能换档的视图；占位块与行容器不是换档目标，自动跳过。 */
    static void collectTargets(ViewGroup parent, List<DayNightTarget> out) {
        if (parent == null || out == null) {
            return;
        }
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof DayNightTarget) {
                out.add((DayNightTarget) child);
            } else if (child instanceof ViewGroup) {
                collectTargets((ViewGroup) child, out);
            }
        }
    }

    /**
     *
     * <p><b>为什么按子树收集而不是按旁路清单</b>：{@link #layoutTiles} 把磁贴放进
     * 「行 → 格位」两级容器，直接问视图树「实际挂着哪些磁贴」，
     * 永远与屏幕上看到的一致。
     *
     * @param root    网格宿主容器；为 null 时什么都不做
     * @param mode    日夜档（未判定按日间）
     * @return 实际切到 柔和玻璃 外观的磁贴数
     */
    public int setSoftGlassLook(ViewGroup root, int mode) {
        if (root == null) {
            return 0;
        }
        List<ToolboxTileView> tiles = new ArrayList<ToolboxTileView>();
        collectTiles(root, tiles);
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).setSoftGlassLook(mode);
        }
        return tiles.size();
    }

    /** 深度优先收集子树里的工具箱磁贴。 */
    private static void collectTiles(ViewGroup parent, List<ToolboxTileView> out) {
        if (parent == null || out == null) {
            return;
        }
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof ToolboxTileView) {
                out.add((ToolboxTileView) child);
            } else if (child instanceof ViewGroup) {
                collectTiles((ViewGroup) child, out);
            }
        }
    }
}
