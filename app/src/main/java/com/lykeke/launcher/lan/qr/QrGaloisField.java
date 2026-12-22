package com.lykeke.launcher.lan.qr;

/**
 * QR 纠错用的伽罗瓦域 GF(256) 查表与多项式取模（纯 Java，零 Android 依赖）。
 *
 * <p><b>为什么自己写</b>：QR 的纠错码是 Reed-Solomon，RS 只在 GF(256) 上工作；
 * 本工程零第三方依赖，{@code zxing} 会涨 1MB+ 还要登记许可证，所以这一层自己实现。
 *
 * <p><b>本原多项式取 0x11D</b>：即 x^8 + x^4 + x^3 + x^2 + 1，这是 QR 规范
 * （ISO/IEC 18004 §Annex A）指定的那一个。换成别的本原多项式，指数表与对数表
 * 整体错位，编出来的码字能被扫出来吗？不能——手机上直接解不开。
 *
 * <p><b>为什么预生成表</b>：编码一顿饭的活儿，但找表比每次现算快得多，
 * 且表是 {@code static final}，一个进程只建一次。
 */
final class QrGaloisField {

    /** 指数表的长度：GF(256) 共 255 个非零元素，表尾补一个重复值省一次取模。 */
    private static final int EXP_TABLE_SIZE = 512;

    /** 本原多项式 x^8 + x^4 + x^3 + x^2 + 1 = 0b1_0001_1101。 */
    private static final int PRIMITIVE = 0x11D;

    /** α^i 的值；下标即指数。 */
    private static final int[] EXP = new int[EXP_TABLE_SIZE];

    /** log(α^i) = i；下标即域元素的值，0 号位无意义（0 没有对数）。 */
    private static final int[] LOG = new int[256];

    static {
        int value = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = value;
            LOG[value] = i;
            value <<= 1;
            if (value >= 256) {
                value ^= PRIMITIVE;
            }
        }
        // 表尾复制一份：乘法里 index = expA + expB 最大 254 + 254 = 508，
        // 补到 512 就直接取值，不必每次 % 255
        for (int i = 255; i < EXP_TABLE_SIZE; i++) {
            EXP[i] = EXP[i - 255];
        }
    }

    private QrGaloisField() {
    }

    /** 域乘法：{@code a * b}，任一为 0 结果为 0。 */
    static int multiply(int a, int b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return EXP[LOG[a] + LOG[b]];
    }

    /**
     * 求纠错码字：{@code data} 数据码字多项式除以生成多项式后的余式。
     *
     * <p><b>余式为什么就是纠错码字</b>：RS 码把「数据 + 纠错」整体当作一个能被生成多项式
     * 整除的多项式。编码时先给数据左移 {@code ecCount} 位（相当于乘 x^ecCount），
     * 再做多项式取模，得到的余式补在数据后面，整体就能被生成多项式整除。
     *
     * @param data    数据码字（每项 0~255）
     * @param ecCount 该块要生成多少个纠错码字
     * @return 长度 {@code ecCount} 的纠错码字
     */
    static int[] remainder(int[] data, int ecCount) {
        int[] divisor = generator(ecCount);
        int[] buffer = new int[ecCount];
        for (int byteValue : data) {
            int factor = (byteValue ^ buffer[0]) & 0xFF;
            System.arraycopy(buffer, 1, buffer, 0, ecCount - 1);
            buffer[ecCount - 1] = 0;
            if (factor == 0) {
                continue;      // 乘 0 不改变余式，跳过省一次循环
            }
            for (int i = 0; i < ecCount; i++) {
                buffer[i] ^= multiply(divisor[i], factor);
            }
        }
        return buffer;
    }

    /**
     * 生成多项式 {@code (x - α^0)(x - α^1)…(x - α^(ecCount-1))} 的系数（首项 1 不存）。
     *
     * <p>返回长度 {@code ecCount}：{@code result[i]} 是 x^(ecCount-1-i) 的系数，
     * 于是可以直接和余式缓冲逐位对齐做异或。
     */
    static int[] generator(int ecCount) {
        int[] result = new int[ecCount];
        result[ecCount - 1] = 1;          // 从多项式 1 开始乘
        int root = 1;
        for (int i = 0; i < ecCount; i++) {
            // 乘上 (x - α^i)，在 GF(2^k) 里减等于加（异或）
            for (int j = 0; j < ecCount; j++) {
                result[j] = multiply(result[j], root);
                if (j + 1 < ecCount) {
                    result[j] ^= result[j + 1];
                }
            }
            root = multiply(root, 2);     // 下一个根：α^(i+1)
        }
        return result;
    }
}
