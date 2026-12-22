package com.lykeke.launcher.desktop;

import com.lykeke.launcher.designer.DesignerPalette;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.designer.TileTextStyle;

import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 已顶在 500 行门槛上，
 * 而这一段自成闭环——有「正在调哪一项」「有没有开着」两个状态，有三个把档位写回控制器的
 *
 * <p><b>三项为什么共用一段按键</b>：编辑态四个方向键短按已全部占用（上下选磁贴、
 * 左右移格），确认键短按切显隐、长按换格数，菜单键长按拿起磁贴。再要三个独立入口
 * 就只能靠组合键，而车机方控没有修饰键。改成「一段里上下换项、左右改档」之后，
 * 三项合用同一套方向键，用户不必记三条不同的键路。
 *
 * <p><b>次序为什么是 字号 → 垂直偏移 → 内边距</b>：按「影响面积从大到小」排。
 * 用户进来多半是想调字号；改完顺手往下走一格就是偏移，再一格是内边距。
 *
 * <p><b>可撤回</b>：改档直接经控制器写工作副本，因此退出编辑时「取消」会把三项一起回滚
 * （回滚快照里带这三项，见 {@code TileConfig#withStyle}）。
 *
 * <p>不碰存储、不判能力门：能不能写由控制器决定，本类只决定「写哪一项、写成什么值」。
 */
final class DesignerStyleSession {

    /** 正在调字号。 */
    static final int ITEM_TEXT = 0;

    /** 正在调垂直偏移。 */
    static final int ITEM_ALIGN = 1;

    /** 正在调内边距。 */
    static final int ITEM_PADDING = 2;

    static final int ITEM_PALETTE = 3;

    /** 项数：上下键在 0~3 之间环绕。配色没接上时实际只在 0~2 之间走（见 {@link #itemCountTotal()}）。 */
    static final int ITEM_COUNT = 4;

    /** 当前模式（{@link #ITEM_TEXT} 等）；未进入样式段时该值无意义。 */
    private int item = ITEM_TEXT;

    /** 是否处于样式段。 */
    private boolean active;

    private DesignerPaletteSession palette;

    /**
     * 接上角色色板会话。
     *
     * <p>可选：纯 JVM 单测与「没有 Context」的路径不接，此时上下键只在前三项之间环绕，
     * 不会让用户停在一个按了没反应的项上。
     *
     * @param palette 配色会话；null 表示本工程这一档不提供换色
     */
    void bindPalette(DesignerPaletteSession palette) {
        this.palette = palette;
    }

    /** 是否在样式段。 */
    boolean isActive() {
        return active;
    }

    /** 当前正在调哪一项。 */
    int item() {
        return item;
    }

    /** 进入样式段；每次都从「字号」起步——上次退到哪一项不该影响这次。 */
    void begin() {
        active = true;
        item = ITEM_TEXT;
    }

    /** 退出样式段。 */
    void end() {
        active = false;
    }

    /**
     * 上下换项（环绕）。
     *
     * {@link #bindPalette} 接上会话时才参与环绕——没接上时按三下又回到字号，
     * 不会停在一个按了没反应的项上。
     *
     * @param direction 正数往下、负数往上
     */
    void stepItem(int direction) {
        int total = itemCountTotal();
        int next = item + direction;
        if (next < 0) {
            next = total - 1;
        } else if (next >= total) {
            next = 0;
        }
        item = next;
    }

    /** 当前参与环绕的项数：接上配色是 4，否则 3。 */
    int itemCountTotal() {
        return palette == null ? ITEM_PADDING + 1 : ITEM_COUNT;
    }

    /**
     * 改当前项的档位：负数退一档、正数进一档。
     *
     * <p>三个档位各走各自的循环规则（见 {@link TileTextStyle}），本类只负责
     * 「取当前值 → 算下一档 → 写回控制器」，不重复定义档位语义。
     *
     * @param controller 设计器；null 或未选中时静默返回 false
     * @param direction  负数退档、正数进档
     * @return true 表示确实提交了一次改动
     */
    boolean stepValue(IDesignerController controller, int direction) {
        if (controller == null || direction == 0 || item == ITEM_PALETTE) {
            // 配色这一项不动磁贴清单，也不要求选中项：它的落盘与回读归
            // DesignerPaletteSession，由覆盖层在 styleStep 里单独转过去。
            return false;
        }
        int index = controller.selectedIndex();
        List<TileConfig> tiles = controller.tiles();
        if (index < 0 || index >= tiles.size()) {
            return false;
        }
        TileConfig tile = tiles.get(index);
        boolean forward = direction > 0;
        switch (item) {
            case ITEM_ALIGN:
                controller.setAlignStyle(index, forward
                        ? TileTextStyle.nextAlign(tile.alignStyle())
                        : TileTextStyle.prevAlign(tile.alignStyle()));
                return true;
            case ITEM_PADDING:
                controller.setPaddingStyle(index, forward
                        ? TileTextStyle.nextPadding(tile.paddingStyle())
                        : TileTextStyle.prevPadding(tile.paddingStyle()));
                return true;
            default:
                controller.setTextStyle(index, forward
                        ? TileTextStyle.nextText(tile.textStyle())
                        : TileTextStyle.prevText(tile.textStyle()));
                return true;
        }
    }

    /**
     * 当前项的档位数值，供徽标显示。
     *
     * <p>配色这一项返回的是预设索引（0 ~ {@link DesignerPalette#size()}-1），
     * 与其余三项同一口径：都是「第几档」。
     *
     * @param tile 选中的磁贴；null 时返回默认值 1（中档），与三项的出厂档一致
     * @return 字号档 / 偏移档 / 内边距档 / 配色预设索引
     */
    int valueOf(TileConfig tile) {
        if (item == ITEM_PALETTE) {
            return palette == null ? DesignerPalette.DEFAULT_INDEX : palette.index();
        }
        if (tile == null) {
            return TileTextStyle.TEXT_MEDIUM;
        }
        switch (item) {
            case ITEM_ALIGN:
                return tile.alignStyle();
            case ITEM_PADDING:
                return tile.paddingStyle();
            default:
                return tile.textStyle();
        }
    }

    /**
     * 一项的档位总数：字号 3、偏移 3、内边距 2、配色 {@link DesignerPalette#size()}。
     */
    int itemCount() {
        if (item == ITEM_PALETTE) {
            return palette == null ? DesignerPalette.size() : palette.size();
        }
        return item == ITEM_PADDING ? 2 : 3;
    }

    /** 当前项的名字（中文），供徽标与提示条显示。 */
    String itemName() {
        switch (item) {
            case ITEM_ALIGN:
                return "垂直位置";
            case ITEM_PADDING:
                return "内边距";
            case ITEM_PALETTE:
                return DesignerPaletteSession.ITEM_NAME;
            default:
                return "字号";
        }
    }

    /** 某一档的名字（中文）。 */
    String valueName(int value) {
        switch (item) {
            case ITEM_ALIGN:
                return alignName(value);
            case ITEM_PADDING:
                return value == TileTextStyle.PADDING_COMPACT ? "紧凑" : "标准";
            case ITEM_PALETTE:
                return nameOfPalette(value);
            default:
                return textName(value);
        }
    }

    /** 配色档名：接了会话就问它，没接就按枚举直取（两边同一份表）。 */
    private String nameOfPalette(int value) {
        return palette == null ? DesignerPalette.roles(value).name() : palette.nameOf(value);
    }

    /** 字号档名：小 / 中 / 大。 */
    static String textName(int value) {
        if (value == TileTextStyle.TEXT_SMALL) {
            return "小";
        }
        return value == TileTextStyle.TEXT_LARGE ? "大" : "中";
    }

    /** 偏移档名：上 / 中 / 下。 */
    static String alignName(int value) {
        if (value == TileTextStyle.ALIGN_TOP) {
            return "上";
        }
        return value == TileTextStyle.ALIGN_BOTTOM ? "下" : "中";
    }
}
