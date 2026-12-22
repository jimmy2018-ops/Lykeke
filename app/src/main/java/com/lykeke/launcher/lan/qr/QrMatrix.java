package com.lykeke.launcher.lan.qr;

/**
 * QR 矩阵排版（纯 Java，零 Android 依赖）：把码字摆成模块矩阵，并完成掩码选优与格式信息写入。
 *
 * <p>这一步是整个编码器的收口：前面几步（位流 / 纠错 / 交错）错一位还能被纠错救回来，
 * 这一步错一位（掩码号、格式信息位序、数据填充方向）手机就直接扫不出。
 *
 * <p><b>流程</b>（ISO/IEC 18004 §8.7~§8.9）：
 * <ol>
 *   <li>画功能图形：三个定位图形 + 分隔符 + 定时图形 + 校正图形 + 预留格式/版本信息区；</li>
 *   <li>填数据：从右下角起，两列一组、蛇形（下往上 / 上往下交替）逐模块填，跳过功能图形；</li>
 *   <li>挑掩码：8 种掩码各试一遍，按规范四条罚分规则打分，取最低分的那张；</li>
 *   <li>写格式信息（纠错级别 + 掩码号，BCH 纠错 + 固定掩码 0x5412）与版本信息（版本 ≥7）。</li>
 * </ol>
 *
 * <p><b>本类不判「容量够不够」</b>：版本由 {@link QrDataEncoder} 那侧按字节数选好再传进来。
 */
final class QrMatrix {

    /** 深色模块标记。 */
    static final boolean DARK = true;

    /** 浅色模块标记。 */
    static final boolean LIGHT = false;

    /** 格式信息的 BCH 生成多项式（x^10 + x^8 + x^5 + x^4 + x^2 + x + 1）。 */
    private static final int FORMAT_POLY = 0x537;

    /** 格式信息固定掩码（规范要求与它异或，避免全 0 码）。 */
    private static final int FORMAT_MASK = 0x5412;

    /** 版本信息的 BCH 生成多项式（x^12 + x^11 + x^10 + x^9 + x^8 + x^5 + x^2 + 1）。 */
    private static final int VERSION_POLY = 0x1F25;

    /** 版本信息只在版本 7 及以上出现。 */
    private static final int VERSION_INFO_MIN = 7;

    /** 掩码种类数。 */
    private static final int MASK_COUNT = 8;

    private QrMatrix() {
    }

    /** 排好的模块矩阵结果：{@code modules[row][col]}，{@code true} 为深色。 */
    static final class Result {

        final boolean[][] modules;

        /** 本次选中的掩码号（0~7），排查问题时用。 */
        final int mask;

        Result(boolean[][] modules, int mask) {
            this.modules = modules;
            this.mask = mask;
        }
    }

    /**
     * 排版主入口：码字 → 模块矩阵。
     *
     * @param codewords 交错后的最终码字
     * @param version   版本号（1~10，已按容量选好）
     * @return 排好的矩阵；入参非法时返回 {@code null}
     */
    static Result build(int[] codewords, int version) {
        if (codewords == null || !QrVersion.supports(version)) {
            return null;
        }
        int size = QrVersion.sizeOf(version);
        boolean[][] base = new boolean[size][size];
        boolean[][] function = new boolean[size][size];
        placeFunctionPatterns(base, function, version);
        placeData(base, function, codewords);
        return applyBestMask(base, function, version);
    }

    // ---------------- 功能图形 ----------------

    /** 画全部功能图形（定位 / 分隔 / 定时 / 校正），并在 function 上登记「这里不许填数据」。 */
    private static void placeFunctionPatterns(boolean[][] modules, boolean[][] function, int version) {
        int size = modules.length;
        drawFinder(modules, function, 0, 0);                  // 左上
        drawFinder(modules, function, 0, size - 7);           // 右上
        drawFinder(modules, function, size - 7, 0);           // 左下
        drawTiming(modules, function);
        drawAlignment(modules, function, version);
        reserveFormatAreas(modules, function, size);
        if (version >= VERSION_INFO_MIN) {
            reserveVersionAreas(function, size);
        }
    }

    /**
     * 一个定位图形（7×7）+ 它的分隔符（外侧一圈浅色）。
     *
     * <p>形状固定：外框 7×7 深色，中间 5×5 浅色，芯 3×3 深色。比例 1:1:3:1:1 是扫码器
     * 用来定位三个角的关键特征，改一个模块的深浅，扫描器就认不出这是 QR。
     */
    private static void drawFinder(boolean[][] modules, boolean[][] function, int top, int left) {
        int size = modules.length;
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                int row = top + dr;
                int col = left + dc;
                if (row < 0 || row >= size || col < 0 || col >= size) {
                    continue;
                }
                boolean insideFinder = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
                boolean ring = dr == 0 || dr == 6 || dc == 0 || dc == 6;
                boolean core = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
                modules[row][col] = insideFinder && (ring || core);
                function[row][col] = true;
            }
        }
    }

    /** 定时图形：第 6 行与第 6 列交替深浅，用来校正模块间距。 */
    private static void drawTiming(boolean[][] modules, boolean[][] function) {
        int size = modules.length;
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i % 2) == 0;
            modules[6][i] = dark;
            function[6][i] = true;
            modules[i][6] = dark;
            function[i][6] = true;
        }
    }

    /**
     * 校正图形：5×5（外框深、中间一圈浅、芯深），画在坐标两两组合处。
     *
     * <p>跳过三种压在定位图形上的组合：左上 / 右上 / 左下三个角各有定位图形，
     * 那里再画一个校正图形会把定位图形搅乱。
     */
    private static void drawAlignment(boolean[][] modules, boolean[][] function, int version) {
        int[] centers = QrVersion.alignmentCenters(version);
        int last = centers.length - 1;
        for (int i = 0; i <= last; i++) {
            for (int j = 0; j <= last; j++) {
                boolean onFinder = (i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0);
                if (onFinder) {
                    continue;
                }
                drawAlignmentBlock(modules, function, centers[i], centers[j]);
            }
        }
    }

    /** 单个校正图形（中心坐标，5×5）。 */
    private static void drawAlignmentBlock(boolean[][] modules, boolean[][] function, int centerRow,
                                           int centerCol) {
        int size = modules.length;
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                int row = centerRow + dr;
                int col = centerCol + dc;
                if (row < 0 || row >= size || col < 0 || col >= size) {
                    continue;
                }
                boolean ring = Math.abs(dr) == 2 || Math.abs(dc) == 2;
                boolean core = dr == 0 && dc == 0;
                modules[row][col] = ring || core;
                function[row][col] = true;
            }
        }
    }

    /** 预留格式信息与「暗模块」的位置（先占位，等掩码定下来再写具体值）。 */
    private static void reserveFormatAreas(boolean[][] modules, boolean[][] function, int size) {
        for (int i = 0; i < 9; i++) {
            if (i == 6) {
                continue;      // 第 6 行 / 第 6 列是定时图形，格式信息在这里让位
            }
            reserve(modules, function, 8, i);
            reserve(modules, function, i, 8);
        }
        for (int i = 0; i < 8; i++) {
            reserve(modules, function, 8, size - 1 - i);
            reserve(modules, function, size - 1 - i, 8);
        }
        // 固定暗模块：右下角定位图形旁那颗，规范要求恒为深色
        modules[size - 8][8] = DARK;
        function[size - 8][8] = true;
    }

    /** 预留版本信息区（版本 ≥7 才有）：右上 6×3 与左下 3×6 两块。 */
    private static void reserveVersionAreas(boolean[][] function, int size) {
        for (int i = 0; i < 6; i++) {
            for (int j = 0; j < 3; j++) {
                function[i][size - 11 + j] = true;
                function[size - 11 + j][i] = true;
            }
        }
    }

    /** 占一个位置（不写颜色，只登记「这里是功能图形」）。 */
    private static void reserve(boolean[][] modules, boolean[][] function, int row, int col) {
        modules[row][col] = LIGHT;
        function[row][col] = true;
    }

    // ---------------- 数据填充 ----------------

    /**
     * 蛇形填数据：从右下角开始，两列一组，先下往上、再上往下交替，遇到功能图形跳过。
     *
     * <p><b>第 6 列为什么特殊</b>：定时图形占着第 6 列，两列一组跨到它时必须整体左移一格，
     * 否则一半数据会被定时图形挡掉。
     */
    private static void placeData(boolean[][] modules, boolean[][] function, int[] codewords) {
        int size = modules.length;
        int totalBits = codewords.length * 8;
        int bitIndex = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;          // 第 6 列是定时图形：整组左移一格，下一组从 3 继续
            }
            boolean upward = ((right + 1) & 2) == 0;
            bitIndex = fillColumnPair(modules, function, codewords, right, upward, bitIndex, totalBits);
        }
    }

    /** 填一对列（{@code column} 与 {@code column - 1}），返回处理后的位下标。 */
    private static int fillColumnPair(boolean[][] modules, boolean[][] function, int[] codewords,
                                      int column, boolean upward, int startBit, int totalBits) {
        int size = modules.length;
        int bit = startBit;
        for (int step = 0; step < size; step++) {
            int row = upward ? size - 1 - step : step;
            for (int half = 0; half < 2; half++) {
                int col = column - half;
                if (function[row][col] || bit >= totalBits) {
                    continue;
                }
                boolean dark = ((codewords[bit >>> 3] >>> (7 - (bit & 7))) & 1) != 0;
                modules[row][col] = dark;
                bit++;
            }
        }
        return bit;
    }

    // ---------------- 掩码 ----------------

    /**
     * 8 种掩码各试一遍，取罚分最低的那张。
     *
     * <p>掩码只作用在数据区（功能图形不动），所以每次试掩码都从 base 复制一份新的，
     * 不就地改 base——否则第二次试的时候上一层掩码还在。
     */
    private static Result applyBestMask(boolean[][] base, boolean[][] function, int version) {
        int size = base.length;
        boolean[][] best = null;
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < MASK_COUNT; mask++) {
            boolean[][] candidate = copyOf(base);
            applyMask(candidate, function, mask);
            writeFormatInfo(candidate, version, mask);
            if (version >= VERSION_INFO_MIN) {
                writeVersionInfo(candidate, version);
            }
            int penalty = QrPenalty.total(candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                best = candidate;
            }
        }
        return new Result(best, bestMask);
    }

    /** 按掩码条件翻转数据区模块。 */
    private static void applyMask(boolean[][] modules, boolean[][] function, int mask) {
        int size = modules.length;
        for (int row = 0; row < size; row++) {
            for (int col = 0; col < size; col++) {
                if (!function[row][col] && QrMask.matches(mask, row, col)) {
                    modules[row][col] = !modules[row][col];
                }
            }
        }
    }

    // ---------------- 格式 / 版本信息 ----------------

    /**
     * 写格式信息（15 位，两份）。
     *
     * <p>内容 = 纠错级别 2 位 + 掩码号 3 位 + BCH(15,5) 校验 10 位，再整体异或 {@value #FORMAT_MASK}。
     * 两份必须逐位一致：扫描器读哪一份都行，但两份不一致时它会判「格式信息损坏」。
     *
     * <p><b>位号 i 的口径</b>：i 越小越是高位（§8.9 表中从 bit 14 数到 bit 0）。写的时候
     * 逐条照规范的位置摆；第 6 行与第 6 列是定时图形，格式信息在那两处<b>整格跳过</b>，
     * 不占位也不覆盖——覆盖定时图形会让扫码器找不到列间距，整张码都废。
     */
    private static void writeFormatInfo(boolean[][] modules, int version, int mask) {
        int size = modules.length;
        int data = (QrVersion.EC_LEVEL_M_BITS << 3) | mask;
        int bits = ((data << 10) | bchRemainder(data, FORMAT_POLY, 10)) ^ FORMAT_MASK;

        // 第一份：沿第 8 行由左向右（跳过第 6 列），再沿第 8 列向上；高位先写
        int[] rowCols = {0, 1, 2, 3, 4, 5, 7, 8};
        for (int i = 0; i < rowCols.length; i++) {
            modules[8][rowCols[i]] = bit(bits, 14 - i);
        }
        int[] colRows = {7, 5, 4, 3, 2, 1, 0};
        for (int i = 0; i < colRows.length; i++) {
            modules[colRows[i]][8] = bit(bits, 14 - 8 - i);
        }
        // 第二份：沿第 8 列自下向上（跳过固定暗模块那一格），再沿第 8 行由右向左
        for (int i = 0; i < 7; i++) {
            modules[size - 1 - i][8] = bit(bits, 14 - i);
        }
        for (int i = 7; i < 15; i++) {
            modules[8][size - 15 + i] = bit(bits, 14 - i);
        }
        modules[size - 8][8] = DARK;         // 固定暗模块
    }

    /** 写版本信息（18 位，两份，版本 ≥7 才有）：版本号 6 位 + BCH(18,6) 校验 12 位。 */
    private static void writeVersionInfo(boolean[][] modules, int version) {
        int size = modules.length;
        int bits = (version << 12) | bchRemainder(version, VERSION_POLY, 12);
        for (int i = 0; i < 18; i++) {
            boolean value = bit(bits, i);
            int row = i / 3;
            int col = size - 11 + i % 3;
            modules[row][col] = value;       // 右上块
            modules[col][row] = value;       // 左下块（行列互换）
        }
    }

    /**
     * 求 BCH 余式：{@code value} 左移 {@code checkBits} 位后对 {@code poly} 取模。
     *
     * <p>写法与硬件移位寄存器一致：从最高有效位往下逐位比较，够就异或掉。
     * 这比现成查表慢几微秒，但代码短、能对着规范逐行核对——这里更缺可靠性而不是速度。
     */
    static int bchRemainder(int value, int poly, int checkBits) {
        int remainder = value << checkBits;
        int polyBits = bitLength(poly);
        while (bitLength(remainder) >= polyBits) {
            remainder ^= poly << (bitLength(remainder) - polyBits);
        }
        return remainder;
    }

    /** 整数有效位数（最高位 1 的位置 + 1）。 */
    private static int bitLength(int value) {
        int length = 0;
        while (value != 0) {
            length++;
            value >>>= 1;
        }
        return length;
    }

    /** 取第 {@code index} 位（0 起，LSB 为 0）。 */
    private static boolean bit(int value, int index) {
        return ((value >>> index) & 1) != 0;
    }

    private static boolean[][] copyOf(boolean[][] source) {
        boolean[][] copy = new boolean[source.length][];
        for (int i = 0; i < source.length; i++) {
            copy[i] = new boolean[source[i].length];
            System.arraycopy(source[i], 0, copy[i], 0, source[i].length);
        }
        return copy;
    }
}
