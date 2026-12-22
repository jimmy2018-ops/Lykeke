package com.lykeke.launcher.designer;

import java.util.List;

/**
 *
 * <p><b>为什么抽出</b>：设计器有五个写原语（改显隐 / 改尺寸档 / 改起始格号 / 改格数 /
 * 换顺序），每一个都要先做一串前置判断——下标在不在范围内、值合不合法、是不是本来就没变、
 * 跟这个改动相关的<b>别的字段</b>要不要跟着收敛。这套判断与「编辑态什么时候落盘」
 * 完全无关，却和它挤在同一个类里，控制器因此一半是规则、一半是状态机。
 *
 * <p><b>为什么不是搬一个方法出去</b>：五个原语共用同一套前置判断（{@link #tileOf}、
 * {@link #isChanged}）和同一批「联动收敛」的推导（改尺寸档 → 行号跟着走；
 * 改格数 → 老尺寸档与列都跟着钳）。这些推导只有在这一处写一遍，
 * 才不会出现「双击改格数时列被钳了、方向键改格数时没钳」这种两套答案。
 *
 * <p><b>本类只改清单、不落盘、不通知、不判能力门</b>：那三件事仍归控制器。
 * 因此每个方法返回<b>是否真的改了清单</b>——没改就是「同档 / 越界 / 非法值」，
 * 控制器据此跳过写盘与重排（长按到第 4 圈不该写 3 次闪存）。
 *
 * <p>无状态、不碰 View，可在 JVM 单测里直验。
 */
final class TileEditor {

    private TileEditor() {
    }

    /**
     * 切换某块磁贴的显隐。
     *
     * @return true 表示清单确实变了；下标越界返回 false
     */
    static boolean toggleVisible(List<TileConfig> tiles, int index) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null) {
            return false;
        }
        tiles.set(index, tile.withVisible(!tile.visible()));
        return true;
    }

    /**
     * 换尺寸档，并让<b>行号跟着档位走</b>。
     *
     * <p>用户显式改档 = 想去那一档所在的容器，所以行号要一起收敛；车辆模式例外——
     * 那里行号只管搬移顺序、与尺寸没有对应关系，{@link TileRowRules#rowForSize} 会把
     * 原行号原样还回来（{@code NO_ROW} 进、{@code NO_ROW} 出，不白写一条空行号）。
     *
     * @return true 表示清单确实变了；越界、非法档或本来就是这一档返回 false
     */
    static boolean setSize(List<TileConfig> tiles, int index, int mode, int size) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null || !TileConfig.isValidSize(size) || tile.size() == size) {
            return false;
        }
        tiles.set(index, tile.withSize(size)
                .withRow(TileRowRules.rowForSize(mode, size, tile.row())));
        return true;
    }

    /**
     * 换起始格号（放到第几格，不是换到第几位）。
     *
     * <p>按这张卡自己的格数钳：占 4 格的卡最右只能到第 3 格，否则右边缘出网格、整条带等比缩水。
     *
     * @return true 表示清单确实变了；越界、非法列或本来就摆在那儿返回 false
     */
    static boolean setCol(List<TileConfig> tiles, int index, int col) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null || !TileConfig.isValidCol(col)) {
            return false;
        }
        int target = col < 0 ? IDesignerController.COL_AUTO
                : CardGrid.clampColForSpan(col, tile.spanOf());
        if (tile.col() == target) {
            return false;
        }
        tiles.set(index, tile.withCol(target));
        return true;
    }

    /**
     * 换格数，并让老尺寸档与起始格号跟着收敛。
     *
     * <p><b>老尺寸档为什么要跟</b>：磁贴串里的 {@code size} 与网格上的实际宽度必须是同一件事，
     * 否则降级回旧版本时这张卡的宽度会突变（见 {@link TileConfig#sizeOfSpan}）。
     *
     * <p><b>列为什么要重钳</b>：变宽之后原来的起点可能已经放不下它（占 3 格在第 5 格 → 出网格）。
     *
     * @return true 表示清单确实变了；越界、非法格数或本来就是这么多格返回 false
     */
    static boolean setSpan(List<TileConfig> tiles, int index, int span) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null || !TileConfig.isValidSpan(span)) {
            return false;
        }
        int target = span <= IDesignerController.SPAN_AUTO ? IDesignerController.SPAN_AUTO : span;
        if (tile.span() == target) {
            return false;
        }
        int col = tile.col() < 0 ? IDesignerController.COL_AUTO
                : CardGrid.clampColForSpan(tile.col(), target);
        tiles.set(index, tile.withSpan(target)
                .withSize(TileConfig.sizeOfSpan(target, tile.size()))
                .withCol(col));
        return true;
    }

    /**
     *
     * <p>只改这一个字段：字号与格数、位置无关，不该顺手收敛别的值。
     *
     * @return true 表示清单确实变了；越界、非法档或本来就是这一档返回 false
     */
    static boolean setTextStyle(List<TileConfig> tiles, int index, int textSize) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null || !TileTextStyle.isValidText(textSize) || tile.textStyle() == textSize) {
            return false;
        }
        tiles.set(index, tile.withStyle(textSize, tile.alignStyle(), tile.paddingStyle()));
        return true;
    }

    /**
     *
     * @return true 表示清单确实变了；越界、非法档或本来就是这一档返回 false
     */
    static boolean setAlignStyle(List<TileConfig> tiles, int index, int alignStyle) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null || !TileTextStyle.isValidAlign(alignStyle)
                || tile.alignStyle() == alignStyle) {
            return false;
        }
        tiles.set(index, tile.withStyle(tile.textStyle(), alignStyle, tile.paddingStyle()));
        return true;
    }

    /**
     *
     * @return true 表示清单确实变了；越界、非法档或本来就是这一档返回 false
     */
    static boolean setPaddingStyle(List<TileConfig> tiles, int index, int paddingStyle) {
        TileConfig tile = tileOf(tiles, index);
        if (tile == null || !TileTextStyle.isValidPadding(paddingStyle)
                || tile.paddingStyle() == paddingStyle) {
            return false;
        }
        tiles.set(index, tile.withStyle(tile.textStyle(), tile.alignStyle(), paddingStyle));
        return true;
    }

    /**
     * 在清单内换位（同模式内按下标搬家）。
     *
     * @return 被移动磁贴的新下标；入参越界或两个下标相同返回 -1
     */
    static int move(List<TileConfig> tiles, int fromIndex, int toIndex) {
        if (tileOf(tiles, fromIndex) == null || tileOf(tiles, toIndex) == null
                || fromIndex == toIndex) {
            return -1;
        }
        tiles.add(toIndex, tiles.remove(fromIndex));
        DesignerRowMover.reindex(tiles);
        return toIndex;
    }

    /** 下标对应的磁贴；越界或清单为空返回 null。 */
    static TileConfig tileOf(List<TileConfig> tiles, int index) {
        return tiles != null && index >= 0 && index < tiles.size() ? tiles.get(index) : null;
    }
}
