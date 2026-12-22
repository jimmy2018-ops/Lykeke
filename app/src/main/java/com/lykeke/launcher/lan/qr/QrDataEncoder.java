package com.lykeke.launcher.lan.qr;

import java.io.UnsupportedEncodingException;

/**
 * QR 数据编码（纯 Java，零 Android 依赖）：字节 → 数据码字 → 纠错码字 → 交错后的最终码字序列。
 *
 * <p><b>范围</b>：只支持字节模式（Byte Mode）+ 版本 1~10 + 纠错级别 M。局域网地址只有 ASCII，
 * 不做数字 / 字母数字 / 汉字 / ECI / 结构化追加。装不下时返回 {@code null}，
 * 由调用方（{@link QrEncoder}）决定「不出码」——不抛异常，不画半个码。
 *
 * <p><b>流程与规范的对应关系</b>（ISO/IEC 18004）：
 * <ol>
 *   <li>§8.4 位流：模式指示符 0100（字节模式）+ 字符计数（版本 1~9 为 8 位，10 为 16 位）
 *       + 数据字节 + 终止符 + 补齐 + 0xEC/0x11 填充；</li>
 *   <li>§8.5 纠错：按块表切块，每块单独算 Reed-Solomon 纠错码字；</li>
 *   <li>§8.6 交错：数据码字按「列」取（第 i 块的第 j 个），纠错码字同样按列取，
 *       两组顺序相接。交错错一位，整张码就废——所以这一步有单测逐位核对。</li>
 * </ol>
 */
final class QrDataEncoder {

    /** 字节模式的模式指示符（4 位）。 */
    private static final int MODE_BYTE = 0b0100;

    /** UTF-8 是唯一编码：地址只有 ASCII，超出范围的字节直接按 UTF-8 走，不猜编码。 */
    private static final String CHARSET = "UTF-8";

    private QrDataEncoder() {
    }

    /**
     * 把文本编成「交错后」的最终码字序列（数据段 + 纠错段顺序相接）。
     *
     * @param text   原文（局域网地址）
     * @param version 版本号，必须已按容量选好（见 {@link QrVersion#smallestFor}）
     * @return 最终码字；版本不支持或容量不足返回 {@code null}
     */
    static int[] finalCodewords(String text, int version) {
        byte[] raw = bytesOf(text);
        if (raw == null || !QrVersion.supports(version)) {
            return null;
        }
        if (raw.length > QrVersion.maxByteCapacity(version)) {
            return null;
        }
        int[] data = dataCodewords(raw, version);
        if (data == null) {
            return null;                       // 数据码字总数与块表对不上：不出码
        }
        return interleave(data, version);
    }

    /** 文本按 UTF-8 取字节；编码器缺失（几乎不可能）时返回 null，由调用方放弃出码。 */
    static byte[] bytesOf(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return text.getBytes(CHARSET);
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    /** §8.4：位流 → 填满容量的数据码字。 */
    private static int[] dataCodewords(byte[] raw, int version) {
        int total = QrVersion.dataCodewords(version);
        QrBitBuffer buffer = new QrBitBuffer(total);
        buffer.append(MODE_BYTE, 4);
        buffer.append(raw.length, QrVersion.byteCountBits(version));
        for (byte value : raw) {
            buffer.append(value & 0xFF, 8);
        }
        buffer.padToCapacity();
        return buffer.codewords();
    }

    /**
     * §8.5 + §8.6：切块、逐块算纠错、再按列交错。
     *
     * <p>块表两组的「每块数据码字数」可能差一个（如版本 8 是 38 与 39），
     * 所以切块时按下标算每块长度，不能一律用组 1 的长度。
     */
    private static int[] interleave(int[] data, int version) {
        int g1Blocks = QrVersion.group1Blocks(version);
        int g1Size = QrVersion.group1DataCodewords(version);
        int g2Blocks = QrVersion.group2Blocks(version);
        int g2Size = QrVersion.group2DataCodewords(version);
        int ecPerBlock = QrVersion.ecCodewordsPerBlock(version);
        int blockCount = g1Blocks + g2Blocks;
        if (blockCount <= 0 || ecPerBlock <= 0) {
            return null;
        }

        int[][] dataBlocks = new int[blockCount][];
        int[][] ecBlocks = new int[blockCount][];
        int offset = 0;
        for (int block = 0; block < blockCount; block++) {
            int size = block < g1Blocks ? g1Size : g2Size;
            dataBlocks[block] = slice(data, offset, size);
            offset += size;
            ecBlocks[block] = QrGaloisField.remainder(dataBlocks[block], ecPerBlock);
        }

        int[] result = new int[data.length + blockCount * ecPerBlock];
        int cursor = 0;
        cursor = interleaveColumn(dataBlocks, result, cursor);
        interleaveColumn(ecBlocks, result, cursor);
        return result;
    }

    /** 按列取：先把每块的第 i 个码字依次排一遍，再排第 i+1 个；短块排完就跳过。 */
    private static int interleaveColumn(int[][] blocks, int[] result, int startCursor) {
        int cursor = startCursor;
        int longest = 0;
        for (int[] block : blocks) {
            longest = Math.max(longest, block.length);
        }
        for (int column = 0; column < longest; column++) {
            for (int[] block : blocks) {
                if (column < block.length) {
                    result[cursor++] = block[column];
                }
            }
        }
        return cursor;
    }

    /** 从 {@code source} 的 {@code from} 起截 {@code length} 个码字。 */
    private static int[] slice(int[] source, int from, int length) {
        int[] out = new int[length];
        System.arraycopy(source, from, out, 0, Math.min(length, source.length - from));
        return out;
    }
}
