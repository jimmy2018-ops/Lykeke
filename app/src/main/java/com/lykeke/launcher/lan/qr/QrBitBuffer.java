package com.lykeke.launcher.lan.qr;

/**
 * 位流写入器（纯 Java，零 Android 依赖）：把数据按位填进码字数组。
 *
 * <p>QR 的位序是「高位先出」（MSB first），且码字之间按顺序装满 8 位才换下一个。
 * 本类只做这一件事：{@link #append(int, int)} 往当前码字里补低位，补满 8 位就换格。
 *
 * <p><b>为什么不直接用 {@code java.io.ByteArrayOutputStream} + 手工移位</b>：
 * 那样每处调用点都要自己算「还剩几位、要不要跨字节」，字符计数位宽 8 位与 16 位两种
 * 一混就出错；收在这里，跨字节的边界只处理一次。
 */
final class QrBitBuffer {

    private final int[] codewords;

    /** 当前正在填的码字下标。 */
    private int index;

    /** 当前码字里还剩几位可填。 */
    private int freeBitsInCurrent = 8;

    /**
     * @param codewordCount 目标码字总数（数据码字数，不含纠错码字）
     */
    QrBitBuffer(int codewordCount) {
        this.codewords = new int[Math.max(codewordCount, 0)];
    }

    /**
     * 追加若干位。
     *
     * @param value 待写入的值（只取低 {@code bitCount} 位）
     * @param bitCount 位宽；≤0 时什么也不做
     */
    void append(int value, int bitCount) {
        if (bitCount <= 0) {
            return;
        }
        for (int i = bitCount - 1; i >= 0; i--) {
            if (index >= codewords.length) {
                return;              // 数据超长：多出来的位丢弃（调用方事先按容量选过版本）
            }
            if (((value >>> i) & 1) != 0) {
                codewords[index] |= 1 << (freeBitsInCurrent - 1);
            }
            freeBitsInCurrent--;
            if (freeBitsInCurrent == 0) {
                freeBitsInCurrent = 8;
                index++;
            }
        }
    }

    /** 已写了多少位（含当前未写满的那个码字里已写的部分）。 */
    int bitLength() {
        int full = index * 8;
        return full + (8 - freeBitsInCurrent);
    }

    /** 还有多少位可写。 */
    int remainingBits() {
        return codewords.length * 8 - bitLength();
    }

    /**
     * 收尾：先补终止符（最多 4 位 0），再把当前码字补齐到整字节，最后交替填 0xEC / 0x11。
     *
     * <p>这三步都是规范强制的（ISO/IEC 18004 §8.4.9）：少了终止符，解码器会继续把填充区
     * 当数据读；填充字节不按 0xEC/0x11 交替，某些解码器会判「填充不合规」直接拒扫。
     */
    void padToCapacity() {
        int terminator = Math.min(4, remainingBits());
        append(0, terminator);
        int toByte = bitLength() % 8;
        if (toByte != 0) {
            append(0, 8 - toByte);
        }
        boolean padWithEc = true;
        while (index < codewords.length) {
            codewords[index++] = padWithEc ? 0xEC : 0x11;
            padWithEc = !padWithEc;
        }
        freeBitsInCurrent = 8;
    }

    /** 已填好的数据码字（长度即构造时给的容量）。 */
    int[] codewords() {
        return codewords;
    }
}
