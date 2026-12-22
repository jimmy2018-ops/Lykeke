package com.lykeke.launcher.designer;

import java.util.List;

/**
 * 无触摸屏的搬移光标（domain 层纯值对象）：记录「拿起一块磁贴后，落点选在哪一行第几位」。
 *
 * <p><b>为什么单独一个类</b>：编辑态的方向键有两套语义——没拿起时是「选磁贴」，
 * 拿起后是「选落点」。把落点的推进规则独立出来，既能 JVM 单测（左右不越行、上下换行、
 * 空行落 0 位），也不必让 {@code DesignerOverlayView} 再多背一份坐标状态。
 *
 * <p><b>落点用「行 + 行内第几位」而不是清单下标</b>：清单下标会随每一次搬移变化，
 * 而行内位置是用户在屏幕上看得见的东西；换行时行内位置按目标行的块数钳制，
 * 光标因此不会因目标行更短而消失。
 *
 * <p>本类不碰存储、不碰 View、不改清单——它只说「落点在哪」，真正落位由
 * {@link DesignerController#moveTileToRow(int, int, int)} 做。
 */
public final class TileRowCursor {

    /**
     * 光标移动方向。
     */
    public enum Move {
        /** 行内左移一格（到行首即停）。 */
        LEFT,
        /** 行内右移一格（到行末即停）。 */
        RIGHT,
        /** 换到上一行。 */
        UP,
        /** 换到下一行。 */
        DOWN
    }

    private final int row;
    private final int position;

    private TileRowCursor(int row, int position) {
        this.row = row;
        this.position = position;
    }

    /**
     * 起点：被拿起磁贴当前所在的行与行内位置。
     *
     * @param rows  每块磁贴的行号数组（见 {@link TileRowRules#resolveRows(int, List)}）
     * @param index 被拿起的磁贴下标
     * @return 光标；下标越界或清单为空时返回落在第 0 行第 0 位的兜底光标
     */
    public static TileRowCursor initial(int[] rows, int index) {
        if (rows == null || index < 0 || index >= rows.length) {
            return new TileRowCursor(0, 0);
        }
        int position = TileRowRules.positionInRow(rows, index);
        return new TileRowCursor(rows[index], Math.max(0, position));
    }

    /** 所在行。 */
    public int row() {
        return row;
    }

    /** 行内第几位（0 起）。 */
    public int position() {
        return position;
    }

    /**
     * 按方向键推进光标。
     *
     * <p>左右在行内钳制（到行首 / 行末就停，不会跨行——跨行归上下键）；
     * 上下换行后行内位置收敛到目标行的块数范围，目标行是空的就落到 0 位。
     *
     * @param rows     每块磁贴的行号数组
     * @param rowCount 本模式的行数
     * @param move     方向
     * @return 推进后的光标；本步无效（已在边界）时返回 {@code this}
     */
    public TileRowCursor move(int[] rows, int rowCount, Move move) {
        if (rows == null || move == null) {
            return this;
        }
        switch (move) {
            case LEFT:
                return position <= 0 ? this : new TileRowCursor(row, position - 1);
            case RIGHT:
                return position >= lastIn(rows, row) ? this : new TileRowCursor(row, position + 1);
            default:
                return moveAcross(rows, rowCount, move == Move.UP ? -1 : 1);
        }
    }

    /** 换行：目标行越界就原地不动，否则位置收敛到目标行范围内。 */
    private TileRowCursor moveAcross(int[] rows, int rowCount, int delta) {
        int target = row + delta;
        if (target < 0 || target >= rowCount) {
            return this;
        }
        return new TileRowCursor(target, Math.max(0, Math.min(position, lastIn(rows, target))));
    }

    /** 某行最后一个位置的下标；空行返回 0（落点仍合法，就是插到行首）。 */
    private static int lastIn(int[] rows, int row) {
        return Math.max(0, TileRowRules.countInRow(rows, row) - 1);
    }

    /**
     * 直接指定落点（触摸拖动用）：行号越界时返回 {@code this}，位置按该行块数钳制。
     *
     * @param rows     每块磁贴的行号数组
     * @param rowCount 本模式的行数
     * @param row      目标行
     * @param position 目标行内位置
     */
    public TileRowCursor aim(int[] rows, int rowCount, int row, int position) {
        if (rows == null || row < 0 || row >= rowCount) {
            return this;
        }
        return new TileRowCursor(row, Math.max(0, Math.min(position, lastIn(rows, row))));
    }

    /**
     * 落点对应的「插到清单第几位」。
     *
     * <p>目标行非空时取该行第 {@link #position()} 块的下标；目标行为空时接到清单末尾
     * （没有可参照的邻居，只能追加，挪过去后它自然成为该行唯一一块）。
     *
     * @param rows 每块磁贴的行号数组
     * @return 清单下标；-1 表示追加到末尾
     */
    public int targetIndex(int[] rows) {
        return TileRowRules.indexInRow(rows, row, position);
    }
}
