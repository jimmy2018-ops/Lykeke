package com.lykeke.launcher.lan.qr;

/**
 * 掩码罚分（纯 Java，零 Android 依赖）：ISO/IEC 18004 §8.8.2 的四条规则，分越低越好。
 *
 * <p><b>为什么单独一个类</b>：这四条规则与「怎么画矩阵」没有关系，只读矩阵、只出一个分。
 * 拆出来之后 {@link QrMatrix} 只负责排布，本类只负责打分，各自都能单独核对——
 * 罚分写错不会让码扫不开（掩码仍然是合法的），但会选到一张对比度差的码，
 * 手机在弱光下要多对几次焦才认；这类问题只有把两条路径分开才看得清。
 *
 * <p><b>规范原文口径</b>（本类逐条照写，不做「差不多」的简化）：
 * <ol>
 *   <li>同色连续 ≥5 个：每段罚 {@code 3 + (长度 - 5)}，横竖都算，<b>整段只罚一次</b>；</li>
 *   <li>2×2 同色块：每块罚 3，重叠的算多块；</li>
 *   <li>出现 1:1:3:1:1 的定位图形状、且任一侧紧邻 4 个浅色模块：每处罚 40；</li>
 *   <li>深色占比偏离 50%：每偏 5 个百分点罚 10。</li>
 * </ol>
 */
final class QrPenalty {

    /** 连续同色的起罚长度。 */
    private static final int RUN_MIN = 5;

    /** 2×2 同色块单块罚分。 */
    private static final int BOX_SCORE = 3;

    /** 疑似定位图形单处罚分。 */
    private static final int FINDER_LIKE_SCORE = 40;

    /** 规则 3 要求图案一侧紧邻的浅色模块数。 */
    private static final int LIGHT_RUN = 4;

    private QrPenalty() {
    }

    /** 四条规则求和。 */
    static int total(boolean[][] modules) {
        if (modules == null || modules.length == 0) {
            return 0;
        }
        return runPenalty(modules) + boxPenalty(modules)
                + finderLikePenalty(modules) + balancePenalty(modules);
    }

    // ---------------- 规则 1 ----------------

    /** 横竖两个方向的连续同色罚分。 */
    private static int runPenalty(boolean[][] modules) {
        int size = modules.length;
        int total = 0;
        for (int i = 0; i < size; i++) {
            total += lineRunPenalty(modules, i, true);
            total += lineRunPenalty(modules, i, false);
        }
        return total;
    }

    /** 一行（或一列）的规则 1 罚分。 */
    private static int lineRunPenalty(boolean[][] modules, int index, boolean horizontal) {
        int size = modules.length;
        int penalty = 0;
        int run = 1;
        boolean previous = cell(modules, index, 0, horizontal);
        for (int i = 1; i < size; i++) {
            boolean current = cell(modules, index, i, horizontal);
            if (current == previous) {
                run++;
                continue;
            }
            penalty += runScore(run);
            run = 1;
            previous = current;
        }
        return penalty + runScore(run);
    }

    /** 一段同色连跑的罚分：不足 5 个不罚。 */
    private static int runScore(int run) {
        return run >= RUN_MIN ? 3 + (run - RUN_MIN) : 0;
    }

    // ---------------- 规则 2 ----------------

    /** 2×2 同色块。 */
    private static int boxPenalty(boolean[][] modules) {
        int size = modules.length;
        int penalty = 0;
        for (int row = 0; row + 1 < size; row++) {
            for (int col = 0; col + 1 < size; col++) {
                boolean value = modules[row][col];
                if (value == modules[row][col + 1] && value == modules[row + 1][col]
                        && value == modules[row + 1][col + 1]) {
                    penalty += BOX_SCORE;
                }
            }
        }
        return penalty;
    }

    // ---------------- 规则 3 ----------------

    /** 横竖两个方向各滑一遍 11 格窗口。 */
    private static int finderLikePenalty(boolean[][] modules) {
        int size = modules.length;
        int penalty = 0;
        for (int row = 0; row < size; row++) {
            penalty += windowPenalty(modules, row, true);
        }
        for (int col = 0; col < size; col++) {
            penalty += windowPenalty(modules, col, false);
        }
        return penalty;
    }

    /** 一行（或一列）里滑 11 格窗口找定位图形状。 */
    private static int windowPenalty(boolean[][] modules, int index, boolean horizontal) {
        int size = modules.length;
        int penalty = 0;
        for (int start = 0; start + 11 <= size; start++) {
            if (hasFinderPattern(modules, index, start, horizontal)
                    && (allLight(modules, index, start - LIGHT_RUN, horizontal)
                    || allLight(modules, index, start + 11, horizontal))) {
                penalty += FINDER_LIKE_SCORE;
            }
        }
        return penalty;
    }

    /** 11 格窗口是否符合 1:1:3:1:1（深起头）。 */
    private static boolean hasFinderPattern(boolean[][] modules, int index, int start,
                                            boolean horizontal) {
        int[] runs = {1, 1, 3, 1, 1};
        int cursor = start;
        boolean dark = true;
        for (int run : runs) {
            for (int i = 0; i < run; i++) {
                if (cell(modules, index, cursor, horizontal) != dark) {
                    return false;
                }
                cursor++;
            }
            dark = !dark;
        }
        return true;
    }

    /** 从 {@code from} 起连续 4 个模块是否全浅（越界视为不满足）。 */
    private static boolean allLight(boolean[][] modules, int index, int from, boolean horizontal) {
        int size = modules.length;
        if (from < 0 || from + LIGHT_RUN > size) {
            return false;
        }
        for (int i = 0; i < LIGHT_RUN; i++) {
            if (cell(modules, index, from + i, horizontal)) {
                return false;
            }
        }
        return true;
    }

    /** 取横向或纵向的一格。 */
    private static boolean cell(boolean[][] modules, int index, int offset, boolean horizontal) {
        return horizontal ? modules[index][offset] : modules[offset][index];
    }

    // ---------------- 规则 4 ----------------

    /** 深色比例偏离 50% 每 5 个百分点罚 10。 */
    private static int balancePenalty(boolean[][] modules) {
        int size = modules.length;
        int dark = 0;
        for (boolean[] row : modules) {
            for (boolean value : row) {
                if (value) {
                    dark++;
                }
            }
        }
        int percent = (dark * 100) / (size * size);
        return Math.abs(percent - 50) / 5 * 10;
    }
}
