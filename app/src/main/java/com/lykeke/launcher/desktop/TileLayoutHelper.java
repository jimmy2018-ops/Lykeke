package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;

import com.lykeke.launcher.designer.CardGrid;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.designer.TileRowRules;

import java.util.ArrayList;
import java.util.List;

/**
 * 磁贴版式规划（ui 层）：把磁贴清单翻译成「放哪个容器 + 用什么 LayoutParams」。
 *
 * <p>抽出本类只为两件事：{@link WallpaperModeView} 不再被版式算法撑爆行数，
 * 版式规则也只有一个地方可改。本类不持有 View、不读配置、不落盘，
 * 输入一份 {@link TileConfig} 清单、输出一份 {@link Placement} 清单，纯函数式。
 *
 * {@link TileRowRules#resolveRows(int, List)} 决定——用户显式摆放过就按落盘的行号，
 * 因此「跨行移动」在版式层只是「同一块磁贴换了个容器号」，不需要新坐标系。
 *
 * <p>容器编号 {@link #SLOT_HERO} / {@link #SLOT_ROW} / {@link #SLOT_SMALL}
 * 与 {@link TileRowRules#ROW_TOP} / {@link TileRowRules#ROW_MAIN} / {@link TileRowRules#ROW_SMALL}
 * 是同一组数字，两处只认 {@link TileRowRules} 那一份定义。
 *
 * <p>尺寸只在这里写一份：大卡参数抄 XML 里出厂卡片的 LayoutParams，小卡格子尺寸是本类常量。
 */
final class TileLayoutHelper {

    /** 上排大卡位：清单里第一块大卡。 */
    static final int SLOT_HERO = TileRowRules.ROW_TOP;

    /** 下排大卡行：其余大卡。 */
    static final int SLOT_ROW = TileRowRules.ROW_MAIN;

    /** 小卡行：SMALL / WIDE 档。 */
    static final int SLOT_SMALL = TileRowRules.ROW_SMALL;

    /**
     *
     * <p>它是一个<b>额外</b>的容器号，不是替掉上面三个：1 列档仍走老路径（上排大卡位 /
     * 下排大卡行 / 小卡行各管一段，逐像素不变），只有 2 列档才把三段的卡都收进网格带。
     */
    static final int SLOT_GRID = 3;

    /**
     * 下排权重：胎压那一份。
     *
     * + 四个环外轮位名（界面规范.md §8.8）。2 份宽度下每只圆只剩 ~90dp，
     * 四只圆挤在一起读数都看不清；3 份之后每只圆有 ~140dp。
     * 天气卡反过来从 3 收到 2（天气的内容是一句话 + 一个按钮，2 份够用）。
     */
    private static final float TIRE_WEIGHT = 2.5f;
    private static final float TILE_WEIGHT = 2f;

    /**
     * 一条带按几格算（与 {@link CardGrid#CELLS} 同一份数字）。
     *
     * <p><b>为什么墙面模式的排布要认这个数</b>：设计器里「调大小」写的是<b>格数</b>
     * （{@code designer_span_N} → {@link TileConfig#spanOf()}），而本类原先只用
     * {@code layout_weight} 的固定表（大卡 3、胎压 2）与小卡 152dp 格宽两套旧算法。
     * 两套都不读 {@code spanOf()}，于是「占 5 格」与「占 6 格」在大卡行里一模一样宽，
     *
     * <p>现在：<b>行内只要有一块磁贴被用户显式设过格数</b>，整行就按 6 格网格分配权重
     * （末尾补一格留白，所以「占 2 格」真的只占三分之一屏宽）；一块都没设过时仍走旧权重表，
     * 出厂版式因此逐像素不变。
     */
    static final int BAND_CELLS = CardGrid.CELLS;

    /** 小卡一格宽度与整行高度（dp）。高度对快捷方式段也生效，两处共用一个值。 */
    private static final int CELL_WIDTH_DP = 152;
    static final int SMALL_HEIGHT_DP = 76;

    /**
     * 小卡一格的最小可读宽度（dp）。
     *
     * <p>再窄就放不下 26dp 图标 + 文字，等于把磁贴缩成一条缝。车机屏最小 1024 宽，
     * 9 格均分约 108dp，仍在这个下限之上；真放不下时宁可挤不滚动。
     */
    static final int CELL_MIN_WIDTH_DP = 96;

    /** 内容区左右内边距（dp），与 {@code dimens.xml} 的 {@code mode_content_padding_horizontal} 一致。 */
    private static final int HORIZONTAL_PADDING_DP = 14;

    private final float density;
    private final LinearLayout.LayoutParams heroProto;
    private final LinearLayout.LayoutParams rowProto;
    private final int tireCompactHeight;
    private final int gap;

    /**
     *
     * <p><b>为什么放在这里而不是另建一套版式</b>：列数只影响<b>每块卡多宽</b>与
     * <b>换不换行</b>两件事，而这两件事本来就只有本类在算。另起一套「双排版式」会让
     * 同一块卡在两个地方各算一次宽度，迟早对不上。
     */
    private int columns = TileColumnGrid.DEFAULT;

    /**
     * @param context          取屏幕密度用
     * @param heroProtoSource  上排大卡位的尺寸原型（XML 出厂参数）
     * @param rowProtoSource   下排大卡的尺寸原型（XML 出厂参数）
     * @param gap             磁贴之间的横向间距（px）
     */
    TileLayoutHelper(Context context, View heroProtoSource, View rowProtoSource, int gap) {
        this.density = context.getResources().getDisplayMetrics().density;
        this.heroProto = copyParams(heroProtoSource);
        this.rowProto = copyParams(rowProtoSource);
        this.tireCompactHeight = context.getResources()
                .getDimensionPixelSize(R.dimen.tire_card_compact_height);
        this.gap = gap;
    }

    /**
     *
     * <p>设置项改完由宿主调本方法并重排；非法值先收敛，非法列数不该让整条带排成 0 列。
     *
     * @param columns {@link TileColumnGrid#ONE} 或 {@link TileColumnGrid#TWO}
     */
    void setColumns(int columns) {
        this.columns = TileColumnGrid.clamp(columns);
    }

    /** 当前每行几张。 */
    int columns() {
        return columns;
    }

    /** 当前是否多列版式（1 列时全部走老路径，逐像素不变）。 */
    private boolean multiColumn() {
        return columns > TileColumnGrid.ONE;
    }

    /**
     * 规划摆放（不知道可用宽度时按固定格宽，保持出厂版式）。
     *
     * @param tiles 磁贴清单（顺序即显示顺序），不得为 null
     * @return 与清单等长的摆放计划，顺序与清单一致
     */
    List<Placement> plan(List<TileConfig> tiles) {
        return plan(tiles, 0);
    }

    /**
     * 规划摆放。
     *
     * @param tiles            磁贴清单（顺序即显示顺序），不得为 null
     * @param availableWidthPx 小卡行可用宽度（px）；非正数表示还不知道，按固定格宽兜底
     * @return 与清单等长的摆放计划，顺序与清单一致
     */
    List<Placement> plan(List<TileConfig> tiles, int availableWidthPx) {
        int[] slots = slotsOf(tiles);
        int totalCells = smallCellsOf(tiles, slots);
        // 有没有人显式设过格数：决定大卡行按格数分权重，还是走出厂权重表。
        // 判据只看 span()（用户真选的），不看 spanOf()——后者对老配置会从尺寸档推导，
        // 用它当判据会让所有老用户的版式一起改写（出厂三块大卡标称 6 格，权重表本来是 3:2）。
        boolean explicitSpan = hasExplicitSpan(tiles);
        int[] gridSpans = explicitSpan ? bandSpansOf(tiles, slots) : null;
        List<Placement> plan = new ArrayList<Placement>(tiles.size());
        int rowPosition = 0;
        int smallPosition = 0;
        for (int i = 0; i < tiles.size(); i++) {
            TileConfig tile = tiles.get(i);
            if (slots[i] == SLOT_HERO) {
                // 上排大卡位唯一：撑满剩余宽度，格数在这里没有第二个可比的兄弟，不参与分配。
                // 多列档下它跟着进网格带（否则「每行 2 张」在最上面那张卡上不成立）。
                plan.add(multiColumn()
                        ? gridPlacement(tile, rowPosition++)
                        : heroPlacement(tile));
            } else if (slots[i] == SLOT_ROW) {
                plan.add(multiColumn()
                        ? gridPlacement(tile, rowPosition++)
                        : rowPlacement(tile, rowPosition++, gridSpans, i));
            } else {
                plan.add(multiColumn()
                        ? gridPlacement(tile, rowPosition++)
                        : smallPlacement(tile, smallPosition, totalCells, availableWidthPx));
                smallPosition++;
            }
        }
        return plan;
    }

    /**
     * 多列档下的一块卡：一律进网格带，尺寸由 {@link TileColumnBand} 统一给。
     *
     * <p><b>为什么三类卡走同一条</b>：网格带的排布只认「第几个子视图」，不认尺寸档——
     * 列数与排数由 {@link TileColumnGrid} 算，宽度由带子自己均分。因此这里不需要
     * 权重、格数、左边距那一套单行版式的参数，它们在那条路上才有意义。
     */
    private Placement gridPlacement(TileConfig tile, int position) {
        return new Placement(tile.id(), SLOT_GRID, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT), position);
    }

    /**
     * 小卡行要占多少格，用于均分可用宽度。
     *
     * （1×1 算一格、2×1 算两格），而宽度已经按用户显式设的格数算了——两侧不一致时，
     * 一张设成 4 格的卡会按「4 格宽」画、却在分母里只算 1 格，整行宽度对不上，
     * 用户看到的就是「显示的大小跟设置的大小不一致」。
     *
     * <p><b>为什么除以 2</b>：小卡行的一格是 152dp 的视觉格，而 6 格网格的一格是它的两倍
     * （{@link com.lykeke.launcher.designer.TileConfig#spanOfSize} 的 2 倍换算就是这条）。
     * 统一按「网格格数 ÷ 2」算，老尺寸档推出的 2 / 4 / 6 格正好还原成 1 / 2 / 3 个小格——
     * 于是没有显式格数时与加本功能之前逐像素相同，有显式格数时宽度与分母用的也是同一份。
     *
     * @param tiles 清单
     * @param slots 每块磁贴的行号
     * @return 小卡行总格数，至少 0
     */
    static int smallCellsOf(List<TileConfig> tiles, int[] slots) {
        int cells = 0;
        for (int i = 0; i < tiles.size() && i < slots.length; i++) {
            if (slots[i] != SLOT_SMALL) {
                continue;
            }
            cells += smallCellsOfTile(tiles.get(i));
        }
        return cells;
    }

    /**
     * 一块小卡占几个 152dp 小格（宽度与分母共用的<b>唯一</b>口径）。
     *
     * @param tile 磁贴
     * @return 至少有 1 个小格
     */
    static int smallCellsOfTile(TileConfig tile) {
        if (tile == null) {
            return 1;
        }
        // 2 倍换算：网格格数 ÷ 2 = 小格数；四舍五入保住「占 3 格」这类奇数值不至于缩成一条缝
        int half = (spanCellsOf(tile) + 1) / 2;
        return Math.max(1, half);
    }

    /**
     * 清单里有没有任何一块磁贴被用户<b>显式设过格数</b>（{@code designer_span_N} 有它的项）。
     *
     * <p><b>为什么拿 {@code span()} 而不是 {@code spanOf()} 当判据</b>：老配置没有这个叠加键，
     * {@code spanOf()} 会从尺寸档推导出 2 / 4 / 6 格。若用它当判据，出厂三块大卡
     * （标称 6 格）会立刻被判成「用户设过格数」，整条带从出厂权重 3:2 改成 1:1，
     * 老用户升级后版面会自己变样。只有真的写过 {@code designer_span_N} 才算用户动过手。
     */
    static boolean hasExplicitSpan(List<TileConfig> tiles) {
        if (tiles == null) {
            return false;
        }
        for (TileConfig tile : tiles) {
            if (tile != null && tile.span() > IDesignerController.SPAN_AUTO) {
                return true;
            }
        }
        return false;
    }

    /**
     * 大卡行每块磁贴分几格权重。
     *
     * <p><b>为什么要末尾补留白</b>：一行里只有一块卡、用户把它设成 2 格时，
     * 若分母只算已用的 2 格，它会依旧撑满整行——用户看到的就是「设了大小却没变」。
     * 分母补到 {@value #BAND_CELLS} 格之后，占 2 格真的只占三分之一屏宽，
     * 与设计器里那句「占 N 格」是同一件事。
     *
     * @return 与清单等长的格数数组；非大卡行的项填 1，调用方不读
     */
    static int[] bandSpansOf(List<TileConfig> tiles, int[] slots) {
        int count = tiles == null ? 0 : tiles.size();
        int[] spans = new int[count];
        for (int i = 0; i < count; i++) {
            boolean inRow = slots != null && i < slots.length && slots[i] == SLOT_ROW;
            spans[i] = inRow ? spanCellsOf(tiles.get(i)) : 1;
        }
        return spans;
    }

    /**
     * 大卡行的权重分母。
     *
     * <p>与 {@link CardGrid#basisOf(int[], int[])} 同一取向：已用格数不超过整行时按整行算
     * （右边留白），超过时按已用格数算（等比压缩铺满、一张卡都不丢）。
     *
     * @param spans     {@link #bandSpansOf} 的结果
     * @param slots     每块磁贴的行号
     * @return 分母，恒 ≥ {@value #BAND_CELLS}
     */
    static int bandWeightSum(int[] spans, int[] slots) {
        int sum = 0;
        for (int i = 0; i < spans.length; i++) {
            if (slots != null && i < slots.length && slots[i] == SLOT_ROW) {
                sum += Math.max(1, spans[i]);
            }
        }
        return Math.max(BAND_CELLS, sum);
    }

    /**
     * 把「权重分母」写到行容器上——<b>只数真正会参与布局的子视图</b>。
     *
     * <p><b>为什么必须在这时算、而且必须跳过 GONE</b>：{@code LinearLayout} 里被设成
     * {@code GONE} 的子视图不占空间，也不该占分母；但一旦显式设了
     * {@link LinearLayout#setWeightSum(float)}，系统就<b>只认这个数</b>，不再自己按
     * 「可见子视图的权重之和」算。出厂清单里 widget / combined 两块卡是隐藏的，
     * 若把它们也算进分母，行里两张可见卡就只剩 6/24 宽——用户看到的是整行卡片一起缩水，
     * 比原来更糟。因此分母只在<b>显隐已经落地之后</b>按可见子视图重算一次。
     *
     * @param row      行容器；不是 {@link LinearLayout} 或被 GONE 时忽略
     * @param gridMode true 表示这一行按格数（6 格网格）分配；false 表示走老的权重表
     */
    static void syncRowWeightSum(ViewGroup row, boolean gridMode) {
        if (!(row instanceof LinearLayout) || row.getVisibility() == View.GONE) {
            return;
        }
        LinearLayout linear = (LinearLayout) row;
        if (!gridMode) {
            // 0 = 交回系统按可见子视图的权重之和分配，与加本功能之前完全一致
            linear.setWeightSum(0f);
            return;
        }
        float sum = 0f;
        for (int i = 0; i < linear.getChildCount(); i++) {
            View child = linear.getChildAt(i);
            if (child.getVisibility() == View.GONE) {
                continue;
            }
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            if (lp instanceof LinearLayout.LayoutParams) {
                sum += Math.max(0f, ((LinearLayout.LayoutParams) lp).weight);
            }
        }
        // 可见卡的总格数不足一整行时补到整行，右边因此如实留白（「占 2 格」就只有 2/6 宽）
        linear.setWeightSum(sum <= 0f ? 0f : Math.max(BAND_CELLS, sum));
    }

    /**
     * 一块磁贴占几格（排布用）。
     *
     * <p>唯一入口是 {@link TileConfig#spanOf()}——用户显式设过就用他选的，
     * 没设过按老尺寸档推导。本类不另推一遍，否则同一个问题会有两个答案。
     */
    static int spanCellsOf(TileConfig tile) {
        if (tile == null) {
            return 1;
        }
        int cells = tile.spanOf();
        return Math.max(1, Math.min(cells, BAND_CELLS));
    }

    /**
     * 每块磁贴进哪个容器：壁纸模式，用户的显式行号与推导行号都可以直接当容器号用
     * （两边的行号定义是同一份）。纯整数逻辑，不碰任何 android 类型，能在 JVM 单测里直接验。
     */
    static int[] slotsOf(List<TileConfig> tiles) {
        return TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, tiles);
    }

    /** 上排大卡位：尺寸抄出厂音乐卡。 */
    private Placement heroPlacement(TileConfig tile) {
        return new Placement(tile.id(), SLOT_HERO, new LinearLayout.LayoutParams(heroProto));
    }

    /**
     * 下排大卡位：宽度由格数决定。
     *
     * （大卡 3 / 胎压 2），用户在设计器里把格数从 6 调到 2，排布层一个字节都没读到——
     * 所以「设了大小屏幕上没变」。现在用户显式设过格数时，权重直接取格数，
     * 分母是整行格数（末尾留白由容器上的 {@code weightSum} 表达），占 2 格就真的只有 2/6 宽。
     *
     * <p>显式格数不存在时（老配置 / 出厂版式）仍然走旧权重表，逐像素不变。
     */
    private Placement rowPlacement(TileConfig tile, int rowPosition,
                                   int[] gridSpans, int index) {
        return new Placement(tile.id(), SLOT_ROW, rowParams(tile.id(), rowPosition, gridSpans, index));
    }

    /** 小卡位：宽度按小格数算，行内位置决定左边距。 */
    private Placement smallPlacement(TileConfig tile, int smallPosition,
                                     int totalCells, int availableWidthPx) {
        return new Placement(tile.id(), SLOT_SMALL,
                smallParams(smallCellsOfTile(tile), smallPosition, totalCells, availableWidthPx));
    }

    /**
     * 下排参数：宽度与间距抄出厂原型；权重按格数，没格数时按 token（胎压窄一档）。
     *
     * <p><b>分母不在这里</b>：{@code weightSum} 是 {@link LinearLayout} 自己的属性，
     * 不在 {@code LayoutParams} 上（{@code LayoutParams} 只有 {@code weight}）。
     * 分母由 {@link #bandWeightSum(int[], int[])} 算好后，随 {@link Placement#weightSum()}
     * 交给 {@link WallpaperTileArranger} 一次性写到容器上。
     *
     * @param gridSpans 显式格数数组；null 表示这一行按出厂权重表走
     * @param index     本块磁贴在该行里的下标（读 {@code gridSpans} 用）
     */
    private LinearLayout.LayoutParams rowParams(String tileId, int rowPosition,
                                                int[] gridSpans, int index) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(rowProto);
        if (gridSpans != null) {
            lp.weight = Math.max(1, gridSpans[index]);
        } else {
            lp.weight = IDesignerController.TILE_TIRE.equals(tileId) ? TIRE_WEIGHT : TILE_WEIGHT;
        }
        if (IDesignerController.TILE_TIRE.equals(tileId)) {
            lp.height = tireCompactHeight;
            lp.gravity = android.view.Gravity.BOTTOM;
        }
        lp.leftMargin = rowPosition > 0 ? gap : 0;
        return lp;
    }

    /**
     * 小卡参数：宽度按小格数算，高度固定，首块不留左边距。
     *
     * <p><b>为什么要按可用宽度压缩而不是固定 {@link #CELL_WIDTH_DP}</b>：
     * 固定 152dp 一格时，迷你时钟 + 8 个桌面快捷方式是 9 格 = 1368dp，
     * 在 1024 宽的屏上溢出 372dp——超出部分既看不见也摸不到（这一行没有横向滚动），
     * 等于用户放第 5 个以后的快捷方式会「凭空消失」。车机常见 1024×600，这条必踩。
     *
     * <p>压到 {@link #CELL_MIN_WIDTH_DP} 以下就没法看清图标了，此时不再继续压——
     * 宁可挤（有间距、能看清）也不把格子缩成一条缝。
     *
     * @param cells            这块卡占几个小格（口径见 {@link #smallCellsOfTile}）
     * @param availableWidthPx 小卡行的可用宽度（px）；非正数表示还不知道，按固定宽度兜底
     */
    private LinearLayout.LayoutParams smallParams(int cells, int smallPosition,
                                                  int totalCells, int availableWidthPx) {
        int width = cellWidthPx(totalCells, availableWidthPx) * cells + gap * (cells - 1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width,
                Math.round(SMALL_HEIGHT_DP * density));
        lp.leftMargin = smallPosition > 0 ? gap : 0;
        return lp;
    }

    /**
     * 算一格多宽：能用就均分，放不下就退到最小可读宽度。
     *
     * <p>纯函数（不吃 View），单测可直验「9 格在 1024dp 上会缩到多少」这类账。
     */
    static int cellWidthPx(int totalCells, int availableWidthPx, int gapPx, float density) {
        int fallback = Math.round(CELL_WIDTH_DP * density);
        if (totalCells <= 0 || availableWidthPx <= 0) {
            return fallback;
        }
        int gaps = Math.max(0, totalCells - 1) * gapPx;
        int usable = availableWidthPx - gaps;
        if (usable <= 0) {
            return Math.round(CELL_MIN_WIDTH_DP * density);
        }
        int even = usable / totalCells;
        int min = Math.round(CELL_MIN_WIDTH_DP * density);
        return Math.max(min, Math.min(fallback, even));
    }

    /** 本行实例版：用当前构造时拿到的间距与密度。 */
    private int cellWidthPx(int totalCells, int availableWidthPx) {
        return cellWidthPx(totalCells, availableWidthPx, gap, density);
    }

    /**
     * 量出小卡行可用宽度（px）。
     *
     * <p>顺序：行自己量到了就用自己的；否则用父容器宽度减去左右内边距估算
     * （首次排版发生在 measure 之前，那时行宽还是 0）；都拿不到返回 0，
     * 由 {@link #cellWidthPx} 按固定格宽兜底——出厂版式本来就是按那个宽度设计的。
     *
     * <p>放在本类而不是调用方：它是「版式怎么算」的一部分，属于这里；
     * 调用方只该关心「把清单变成摆放计划」。
     *
     * @param row    小卡行，可为 null
     * @param parent 小卡行的父容器，可为 null
     */
    static int availableWidthOf(View row, View parent) {
        if (row != null && row.getWidth() > 0) {
            return row.getWidth();
        }
        if (parent == null || parent.getWidth() <= 0) {
            return 0;
        }
        int horizontal = Math.round(HORIZONTAL_PADDING_DP * parent.getResources()
                .getDisplayMetrics().density);
        return Math.max(0, parent.getWidth() - horizontal * 2);
    }

    /** XML 里的出厂 LayoutParams 抄一份当原型；拿不到时按撑满等分兜底。 */
    private static LinearLayout.LayoutParams copyParams(View view) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            return new LinearLayout.LayoutParams((LinearLayout.LayoutParams) lp);
        }
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    }

    /** 一块磁贴的摆放计划：放哪个容器、用什么参数。 */
    static final class Placement {

        private final String tileId;
        private final int slot;
        private final LinearLayout.LayoutParams params;
        /** 网格带里的序号（{@link #SLOT_GRID} 时有效，其它容器为 -1）。 */
        private final int gridIndex;

        Placement(String tileId, int slot, LinearLayout.LayoutParams params) {
            this(tileId, slot, params, -1);
        }

        Placement(String tileId, int slot, LinearLayout.LayoutParams params, int gridIndex) {
            this.tileId = tileId;
            this.slot = slot;
            this.params = params;
            this.gridIndex = gridIndex;
        }

        /** 磁贴 token。 */
        String tileId() {
            return tileId;
        }

        /** 目标容器，取值见 {@link TileLayoutHelper#SLOT_HERO} 等。 */
        int slot() {
            return slot;
        }

        /** 挂到容器时用的参数（每次规划都是新实例，可直接交给 addView）。 */
        LinearLayout.LayoutParams params() {
            return params;
        }

        /** 网格带里的序号（0 起）；非网格容器恒为 -1。 */
        int gridIndex() {
            return gridIndex;
        }

        /** 是不是进网格带（双排布局）。 */
        boolean isGrid() {
            return slot == SLOT_GRID;
        }
    }
}
