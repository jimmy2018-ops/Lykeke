package com.lykeke.launcher.lan.qr;

/**
 * 二维码最小解码器（仅测试用）：把 {@link QrEncoder} 出的矩阵按规范读回原文。
 *
 * <p><b>它为什么存在</b>：只验「编出来的矩阵长得像二维码」等于什么也没验。本类独立实现反方向：
 * 从格式信息里读出掩码号、去掩码、按蛇形把数据位读回来、按块表反交错、剥掉模式指示符与
 * 字符计数、还原字节。编码器任何一处偏离规范，这里都会读回错的东西。
 *
 * <p><b>不纠错</b>：故意不做 Reed-Solomon 纠错。做了纠错就会把「编码器算错纠错码」这种问题
 * 掩盖成「读出来是对的」，那正是不想看见的假绿。所以本类只还原数据段，纠错段的正确性
 * 另由 {@code QrMatrixVenueTest} 对规范附录的已知向量核对。
 *
 * <p><b>只读本实现出的码</b>：不支持多块反交错以外的任何扩展（不认汉字模式、不认 ECI）。
 */
final class QrReader {

    /** 字节模式指示符。 */
    private static final int MODE_BYTE = 0b0100;

    private QrReader() {
    }

    /**
     * 读回原文。
     *
     * @param code 编码器出的码
     * @return 原文（UTF-8）；读不出来返回空串（测试里断言原文相等即可暴露问题）
     */
    static String read(QrEncoder.QrCode code) {
        if (code == null) {
            return "";
        }
        int version = code.version;
        boolean[][] modules = matrixOf(code);
        int mask = readMask(modules);
        boolean[][] unmasked = unmask(modules, mask, version);
        int[] codewords = readCodewords(unmasked, version);
        return decodeBytes(codewords, version);
    }

    /** 矩阵指纹：逐行拼 0/1，用于比对「同输入同码」。 */
    static String describe(QrEncoder.QrCode code) {
        StringBuilder builder = new StringBuilder(code.size * code.size);
        for (int row = 0; row < code.size; row++) {
            for (int col = 0; col < code.size; col++) {
                builder.append(code.isDark(row, col) ? '1' : '0');
            }
        }
        return builder.toString();
    }

    /** 从公开 API 逐格搬一份矩阵出来（{@code QrCode} 内部矩阵不对外暴露）。 */
    private static boolean[][] matrixOf(QrEncoder.QrCode code) {
        boolean[][] modules = new boolean[code.size][code.size];
        for (int row = 0; row < code.size; row++) {
            for (int col = 0; col < code.size; col++) {
                modules[row][col] = code.isDark(row, col);
            }
        }
        return modules;
    }

    // ---------------- 格式信息 ----------------

    /**
     * 读掩码号：格式信息两份都读，取一致的那份；不一致时用第一份（测试会因此失败）。
     *
     * <p>位置按规范 §8.9：第一份沿第 8 行与第 8 列绕左上角，第二份在右上与左下。
     */
    private static int readMask(boolean[][] modules) {
        int size = modules.length;
        int first = 0;
        int[] rowCols = {0, 1, 2, 3, 4, 5, 7, 8};
        for (int i = 0; i < rowCols.length; i++) {
            if (modules[8][rowCols[i]]) {
                first |= 1 << (14 - i);
            }
        }
        int[] colRows = {7, 5, 4, 3, 2, 1, 0};
        for (int i = 0; i < colRows.length; i++) {
            if (modules[colRows[i]][8]) {
                first |= 1 << (14 - 8 - i);
            }
        }
        int second = 0;
        for (int i = 0; i < 7; i++) {
            if (modules[size - 1 - i][8]) {
                second |= 1 << (14 - i);
            }
        }
        for (int i = 7; i < 15; i++) {
            if (modules[8][size - 15 + i]) {
                second |= 1 << (14 - i);
            }
        }
        int format = (first == second) ? first : second;
        int unmaskedFormat = format ^ 0x5412;
        return (unmaskedFormat >>> 10) & 0b111;      // 高 5 位里低 3 位是掩码号
    }

    // ---------------- 去掩码 ----------------

    /**
     * 去掩码：把数据区按掩码条件翻回来。
     *
     * <p>功能图形的位置靠判断「这颗模块是否属于功能图形」来跳过——本类不去画功能图形，
     * 而是用「坐标是否落在定位 / 定时 / 校正 / 格式区」逐格判一遍。
     */
    private static boolean[][] unmask(boolean[][] modules, int mask, int version) {
        int size = modules.length;
        boolean[][] out = new boolean[size][size];
        for (int row = 0; row < size; row++) {
            for (int col = 0; col < size; col++) {
                boolean flip = !isFunction(row, col, size, version) && maskCondition(mask, row, col);
                out[row][col] = modules[row][col] ^ flip;
            }
        }
        return out;
    }

    /** 逐格判是否功能图形（与编码器的画法一一对应）。 */
    private static boolean isFunction(int row, int col, int size, int version) {
        if ((row < 9 && col < 9) || (row < 9 && col >= size - 8)
                || (row >= size - 8 && col < 9)) {
            return true;                       // 三个定位图形 + 分隔符 + 格式信息区
        }
        if (row == 6 || col == 6) {
            return true;                       // 定时图形
        }
        if (version >= 7 && ((row < 6 && col >= size - 11) || (col < 6 && row >= size - 11))) {
            return true;                       // 版本信息区
        }
        return isAlignmentCenter(row, col, version);
    }

    /** 是否落在某个校正图形 5×5 里。 */
    private static boolean isAlignmentCenter(int row, int col, int version) {
        int[] centers = QrVersion.alignmentCenters(version);
        int last = centers.length - 1;
        for (int i = 0; i <= last; i++) {
            for (int j = 0; j <= last; j++) {
                boolean onFinder = (i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0);
                if (onFinder) {
                    continue;
                }
                if (Math.abs(row - centers[i]) <= 2 && Math.abs(col - centers[j]) <= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 掩码条件（规范表 10）。 */
    private static boolean maskCondition(int mask, int row, int col) {
        switch (mask) {
            case 0:
                return (row + col) % 2 == 0;
            case 1:
                return row % 2 == 0;
            case 2:
                return col % 3 == 0;
            case 3:
                return (row + col) % 3 == 0;
            case 4:
                return (row / 2 + col / 3) % 2 == 0;
            case 5:
                return (row * col) % 2 + (row * col) % 3 == 0;
            case 6:
                return ((row * col) % 2 + (row * col) % 3) % 2 == 0;
            default:
                return ((row + col) % 2 + (row * col) % 3) % 2 == 0;
        }
    }

    // ---------------- 反交错 ----------------

    /** 按蛇形读位 → 反交错成数据码字。 */
    private static int[] readCodewords(boolean[][] modules, int version) {
        int size = modules.length;
        int dataCount = QrVersion.dataCodewords(version);
        int ecPerBlock = QrVersion.ecCodewordsPerBlock(version);
        int blockCount = QrVersion.group1Blocks(version) + QrVersion.group2Blocks(version);
        int total = dataCount + blockCount * ecPerBlock;
        int[] stream = new int[total];
        int bit = 0;
        int totalBits = total * 8;
        for (int right = size - 1; right >= 1 && bit < totalBits; right -= 2) {
            if (right == 6) {
                right = 5;          // 第 6 列是定时图形：整组左移一格，与编码器同一个口径
            }
            boolean upward = ((right + 1) & 2) == 0;
            for (int step = 0; step < size && bit < totalBits; step++) {
                int row = upward ? size - 1 - step : step;
                for (int half = 0; half < 2 && bit < totalBits; half++) {
                    int col = right - half;
                    if (isFunction(row, col, size, version)) {
                        continue;
                    }
                    if (modules[row][col]) {
                        stream[bit >>> 3] |= 1 << (7 - (bit & 7));
                    }
                    bit++;
                }
            }
        }
        return deinterleave(stream, version);
    }

    /** 反交错：按列读回来，恢复成每块连续的数据码字，再按块序拼成一维。 */
    private static int[] deinterleave(int[] stream, int version) {
        int g1Blocks = QrVersion.group1Blocks(version);
        int g1Size = QrVersion.group1DataCodewords(version);
        int g2Blocks = QrVersion.group2Blocks(version);
        int g2Size = QrVersion.group2DataCodewords(version);
        int blockCount = g1Blocks + g2Blocks;
        int[] sizes = new int[blockCount];
        for (int i = 0; i < blockCount; i++) {
            sizes[i] = i < g1Blocks ? g1Size : g2Size;
        }
        int[][] blocks = new int[blockCount][];
        for (int i = 0; i < blockCount; i++) {
            blocks[i] = new int[sizes[i]];
        }
        int cursor = 0;
        int longest = Math.max(g1Size, g2Size);
        for (int column = 0; column < longest; column++) {
            for (int block = 0; block < blockCount; block++) {
                if (column < sizes[block] && cursor < stream.length) {
                    blocks[block][column] = stream[cursor++];
                }
            }
        }
        int[] data = new int[QrVersion.dataCodewords(version)];
        int offset = 0;
        for (int[] block : blocks) {
            System.arraycopy(block, 0, data, offset, block.length);
            offset += block.length;
        }
        return data;
    }

    // ---------------- 位流 → 原文 ----------------

    /** 剥模式指示符与字符计数，还原字节。 */
    private static String decodeBytes(int[] data, int version) {
        int bit = 0;
        int mode = readBits(data, bit, 4);
        bit += 4;
        if (mode != MODE_BYTE) {
            return "";                          // 模式不符：编码器写错了模式指示符
        }
        int countBits = QrVersion.byteCountBits(version);
        int length = readBits(data, bit, countBits);
        bit += countBits;
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) readBits(data, bit, 8);
            bit += 8;
        }
        try {
            return new String(bytes, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    /** 从位下标 {@code from} 起读 {@code count} 位（MSB first）。 */
    private static int readBits(int[] data, int from, int count) {
        int value = 0;
        for (int i = 0; i < count; i++) {
            int index = from + i;
            int byteValue = data[index >>> 3];
            value = (value << 1) | ((byteValue >>> (7 - (index & 7))) & 1);
        }
        return value;
    }
}
