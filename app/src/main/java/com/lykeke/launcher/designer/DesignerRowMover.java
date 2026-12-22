package com.lykeke.launcher.designer;

import java.util.List;

/**
 *
 * <p><b>为什么抽出来</b>：控制器顶在 500 行门槛上，而「换行怎么算」与「编辑态怎么管」
 * 是两件事。抽出来之后换行规则只有这一处，控制器只管调用、落盘与通知。
 *
 * <p><b>本类只改清单、不落盘、不通知</b>：它拿一份可改的清单就地重排，返回被移动磁贴的
 * 新下标（-1 表示什么都没变）。写盘时机与选中态跟随由调用方决定——
 * 这样「换行」这件事在单测里可以脱离存储直接验。
 *
 * <p><b>容量为 1 的行按互换处理</b>：车辆模式两段、壁纸模式上排都只容一块。
 * 搬进去若挤走原来那块，把胎压搬到上段就会让车辆卡凭空消失。
 */
final class DesignerRowMover {

    private DesignerRowMover() {
    }

    /**
     * 把第 {@code index} 块磁贴搬到 {@code targetRow} 的第 {@code position} 位。
     *
     * @param mode     模式，决定行数与行容量
     * @param tiles    可改的清单（就地重排，下标会被重排一遍）
     * @param index    被移动磁贴的下标
     * @param targetRow 目标行
     * @param position 目标行内位置，0 起；超出按行末
     * @return 被移动磁贴的新下标；没有变化时返回 -1
     */
    static int moveToRow(int mode, List<TileConfig> tiles, int index,
                         int targetRow, int position) {
        int[] rows = TileRowRules.resolveRows(mode, tiles);
        boolean sameRow = rows[index] == targetRow
                && TileRowRules.capacity(mode, targetRow) > 1;
        return sameRow
                ? moveWithinRow(mode, tiles, rows, index, targetRow, position)
                : moveAcrossRows(mode, tiles, rows, index, targetRow, position);
    }

    /**
     * 同一行内换位：只改清单顺序，行号与尺寸档一个字不动。
     *
     * @return 新下标；没有变化时返回 -1
     */
    private static int moveWithinRow(int mode, List<TileConfig> tiles, int[] rows, int index,
                                     int targetRow, int position) {
        int count = TileRowRules.countInRow(rows, targetRow);
        int target = TileRowRules.indexInRow(rows, targetRow, clampPosition(count, position));
        if (target < 0 || target == index) {
            return -1;
        }
        tiles.add(target, tiles.remove(index));
        reindex(tiles);
        return target;
    }

    /**
     * 跨行搬迁：搬走的磁贴从原行摘出、插进目标行，尺寸收敛到目标行档位。
     *
     * @return 新下标；没有变化时返回 -1
     */
    private static int moveAcrossRows(int mode, List<TileConfig> tiles, int[] rows, int index,
                                      int targetRow, int position) {
        int fromRow = rows[index];
        int count = TileRowRules.countInRow(rows, targetRow);
        int target = count == 0 ? -1
                : TileRowRules.indexInRow(rows, targetRow, clampPosition(count, position));
        if (target == index) {
            return -1;                       // 落回自己身上：什么都不做，也不写盘
        }
        if (TileRowRules.capacity(mode, targetRow) == 1 && target >= 0) {
            swapRows(mode, tiles, index, target, targetRow, fromRow);
            return index;
        }
        int insert = target < 0 ? tiles.size() : (target > index ? target - 1 : target);
        TileConfig moved = tiles.remove(index);
        tiles.add(insert, TileRowRules.fitRow(mode, targetRow, moved, fromRow));
        reindex(tiles);
        return insert;
    }

    /**
     * 容量为 1 的两行互换：两块磁贴各自的<b>行号</b>对调，清单里的相对次序一个字不动。
     *
     * <p>为什么不真的把两块从清单里摘出来再插回去：那要在「摘掉自己后下标前移」的坐标系里
     * 反复换算，一旦算错就把用户的磁贴顺序弄反。行号才是「摆在哪一行」的唯一依据，
     * 直接对调行号既简单又不会碰顺序。
     */
    private static void swapRows(int mode, List<TileConfig> tiles, int index, int target,
                                 int targetRow, int fromRow) {
        tiles.set(index, TileRowRules.fitRow(mode, targetRow, tiles.get(index), fromRow));
        tiles.set(target, TileRowRules.fitRow(mode, fromRow, tiles.get(target), targetRow));
        reindex(tiles);
    }

    /** 位置钳制到 [0, count-1]；count 为 0 时返回 0（插入到空行首）。 */
    private static int clampPosition(int count, int position) {
        if (count <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(position, count - 1));
    }

    /** 移动后重排下标，保证 {@link TileConfig#order()} 与清单下标恒等。 */
    static void reindex(List<TileConfig> tiles) {
        for (int i = 0; i < tiles.size(); i++) {
            tiles.set(i, tiles.get(i).withOrder(i));
        }
    }
}
