package com.lykeke.launcher.lan.qr;

/**
 * QR 版本表（版本 1~10，纠错级别 M）与随之而来的排版常量（纯 Java，零 Android 依赖）。
 *
 * <p><b>为什么只到版本 10</b>：局域网地址是 {@code http://192.168.1.100:8080} 这个量级，
 * 26 字节上下，版本 2 就装得下。做到版本 10 是为了留够余量（版本 10 能装 216 - 2 个字节，
 * 也就是近 200 字符的地址），再往上要写版本 11~40 的块表与版本信息位，代码翻三倍却用不到。
 *
 * <p><b>为什么不支持中文 / ECI / 结构化追加</b>：地址只有 ASCII，字节模式直接 UTF-8 编码即可。
 * 加那三样要在位流里多写段头（ECI 段、结构段）与多字节段交织，出错面大而收益为零。
 *
 * <p><b>数值来源</b>：ISO/IEC 18004 表 9（纠错块结构）。每行四个数——
 * 每块纠错码字数、第一组块数、第一组每块数据码字数、第二组块数、第二组每块数据码字数。
 * 这张表写错一位，手机扫出来就是乱码或干脆扫不出，所以下面每个数字都有单测核对总码字数。
 */
final class QrVersion {

    /** 本实现支持的版本上限（含）。 */
    static final int MAX_VERSION = 10;

    /** 纠错级别 M 的编队号位（格式信息里的 2 位）：L=01 / M=00 / Q=11 / H=10。 */
    static final int EC_LEVEL_M_BITS = 0;

    /**
     * 版本 1~10、纠错 M 的块结构，每行 5 个数：
     * {@code [每块纠错码字数, 组1块数, 组1每块数据码字数, 组2块数, 组2每块数据码字数]}。
     */
    private static final int[][] BLOCKS_M = {
            {10, 1, 16, 0, 0},   // 版本 1：总码字 26，数据 16
            {16, 1, 28, 0, 0},   // 版本 2：总码字 44，数据 28
            {26, 1, 44, 0, 0},   // 版本 3：总码字 70，数据 44
            {18, 2, 32, 0, 0},   // 版本 4：总码字 100，数据 64
            {24, 2, 43, 0, 0},   // 版本 5：总码字 134，数据 86
            {16, 4, 27, 0, 0},   // 版本 6：总码字 172，数据 108
            {18, 4, 31, 0, 0},   // 版本 7：总码字 196，数据 124
            {22, 2, 38, 2, 39},  // 版本 8：总码字 242，数据 154
            {22, 3, 36, 2, 37},  // 版本 9：总码字 292，数据 182
            {26, 4, 43, 1, 44},  // 版本 10：总码字 346，数据 216
    };

    /**
     * 校正图形中心坐标（每个版本一组，两两组合即得全部校正图形位置）。
     *
     * <p>版本 1 没有校正图形；版本 2~6 只有两个坐标值；版本 7 起第三个坐标值出现，
     * 往后逐版加一个（版本 7=38、8=42、9=46、10=50，每档 +4）。
     * 组合时要跳过「压在三个定位图形上」的三种组合——那三种位置本来就不该有校正图形。
     */
    private static final int[][] ALIGNMENT_CENTERS = {
            {},                                  // 版本 1
            {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50},
    };

    /** 版本 1~6 的字符计数位宽是 8；版本 7~9 是 8；版本 10~26 是 16。 */
    private static final int CHAR_COUNT_BITS_SMALL = 8;

    /** 版本 10 起的字节模式字符计数位宽。 */
    private static final int CHAR_COUNT_BITS_LARGE = 16;

    /** 版本 10：本表里唯一一个字符计数位宽要跳到 16 的版本。 */
    private static final int LARGE_COUNT_FIRST_VERSION = 10;

    private QrVersion() {
    }

    /** 该版本画出来是几乘几模块（不含静区）。 */
    static int sizeOf(int version) {
        return 17 + 4 * version;
    }

    /** 版本号入参是否在本实现的支持区间内。 */
    static boolean supports(int version) {
        return version >= 1 && version <= MAX_VERSION;
    }

    /** 版本 + 纠错 M 的数据码字总数。 */
    static int dataCodewords(int version) {
        int[] blocks = BLOCKS_M[version - 1];
        return blocks[1] * blocks[2] + blocks[3] * blocks[4];
    }

    /** 版本 + 纠错 M 的每块纠错码字数。 */
    static int ecCodewordsPerBlock(int version) {
        return BLOCKS_M[version - 1][0];
    }

    /** 第一组的块数。 */
    static int group1Blocks(int version) {
        return BLOCKS_M[version - 1][1];
    }

    /** 第一组每块的数据码字数。 */
    static int group1DataCodewords(int version) {
        return BLOCKS_M[version - 1][2];
    }

    /** 第二组的块数（版本 1~7 为 0）。 */
    static int group2Blocks(int version) {
        return BLOCKS_M[version - 1][3];
    }

    /** 第二组每块的数据码字数（版本 1~7 为 0）。 */
    static int group2DataCodewords(int version) {
        return BLOCKS_M[version - 1][4];
    }

    /** 字节模式的字符计数位宽：版本 1~9 是 8 位，版本 10 起 16 位。 */
    static int byteCountBits(int version) {
        return version >= LARGE_COUNT_FIRST_VERSION
                ? CHAR_COUNT_BITS_LARGE : CHAR_COUNT_BITS_SMALL;
    }

    /**
     * 该版本最多能装多少字节（字节模式 + 纠错 M）。
     *
     * <p>扣掉模式指示符 4 位与字符计数位宽，剩下的位数整除 8。
     */
    static int maxByteCapacity(int version) {
        int usableBits = dataCodewords(version) * 8 - 4 - byteCountBits(version);
        return usableBits / 8;
    }

    /** 校正图形中心坐标数组（副本，调用方改不动表）。 */
    static int[] alignmentCenters(int version) {
        if (!supports(version)) {
            return new int[0];
        }
        int[] centers = ALIGNMENT_CENTERS[version - 1];
        int[] copy = new int[centers.length];
        System.arraycopy(centers, 0, copy, 0, centers.length);
        return copy;
    }

    /** 装得下 {@code byteLength} 个字节的最小版本；装不下返回 0（调用方据此放弃出码）。 */
    static int smallestFor(int byteLength) {
        for (int version = 1; version <= MAX_VERSION; version++) {
            if (byteLength <= maxByteCapacity(version)) {
                return version;
            }
        }
        return 0;
    }
}
