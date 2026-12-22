package com.lykeke.launcher.lan.qr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 二维码「容易写对一半」的几处专项核对：版本表、掩码条件、格式信息、BCH 校验。
 *
 * <p>这些地方错一个字节，码图依旧像二维码，手机却解不开；{@code QrEncoderRoundTripTest}
 * 用自写解码器验的是整条链，本类单独钉住每一处常量与位序，出问题时能一眼看出是哪一层。
 */
public class QrEncoderConstantsTest {

    /** 版本 1~10 / M 的总码字数（数据 + 纠错）。写错一位，块表就与规范对不上。 */
    private static final int[] TOTAL_CODEWORDS = {
            26, 44, 70, 100, 134, 172, 196, 242, 292, 346,
    };

    @Test
    public void blockTableMatchesSpecTotalCodewords() {
        for (int version = 1; version <= QrVersion.MAX_VERSION; version++) {
            int ecPerBlock = QrVersion.ecCodewordsPerBlock(version);
            int blocks = QrVersion.group1Blocks(version) + QrVersion.group2Blocks(version);
            int total = QrVersion.dataCodewords(version) + blocks * ecPerBlock;
            assertEquals("版本 " + version + " 的总码字数必须等于规范值",
                    TOTAL_CODEWORDS[version - 1], total);
        }
    }

    @Test
    public void overallCodewordCountFitsModuleCapacity() {
        // 每个版本的数据区模块数必须 ≥ 总码字数 × 8（多出来的那几位是 remainder bits）
        int[] dataModules = {208, 359, 567, 807, 1079, 1383, 1568, 1936, 2336, 2768};
        for (int version = 1; version <= QrVersion.MAX_VERSION; version++) {
            int needed = TOTAL_CODEWORDS[version - 1] * 8;
            assertTrue("版本 " + version + " 模块数不够装码字：" + dataModules[version - 1]
                            + " < " + needed,
                    dataModules[version - 1] >= needed);
            assertTrue("版本 " + version + " remainder bits 不能超过 7",
                    dataModules[version - 1] - needed >= 0
                            && dataModules[version - 1] - needed <= 7);
        }
    }

    @Test
    public void capacityMatchesPublishedByteModeNumbers() {
        // 字节模式 + 纠错 M 的公开容量（ISO/IEC 18004 表 7）
        int[] capacityM = {14, 26, 42, 62, 84, 106, 122, 152, 180, 213};
        for (int version = 1; version <= QrVersion.MAX_VERSION; version++) {
            int expected = version >= 10
                    ? capacityM[version - 1]
                    : capacityM[version - 1];
            assertEquals("版本 " + version + " 字节容量",
                    expected, QrVersion.maxByteCapacity(version));
        }
    }

    @Test
    public void formatInfoValuesMatchPublishedTable() {
        // 纠错 M 的八个格式信息值（规范表 C.1，已含 0x5412 掩码）
        int[] expected = {0x5412, 0x5125, 0x5E7C, 0x5B4B, 0x45F9, 0x40CE, 0x4F97, 0x4AA0};
        for (int mask = 0; mask < 8; mask++) {
            int data = (QrVersion.EC_LEVEL_M_BITS << 3) | mask;
            int bits = ((data << 10) | QrMatrix.bchRemainder(data, 0x537, 10)) ^ 0x5412;
            assertEquals("纠错 M / 掩码 " + mask + " 的格式信息值",
                    expected[mask], bits);
        }
    }

    @Test
    public void versionInfoValuesMatchPublishedTable() {
        // 版本 7~10 的版本信息值（规范表 D.1）
        int[] expected = {0x07C94, 0x085BC, 0x09A99, 0x0A4D3};
        for (int index = 0; index < expected.length; index++) {
            int version = 7 + index;
            int bits = (version << 12) | QrMatrix.bchRemainder(version, 0x1F25, 12);
            assertEquals("版本 " + version + " 的版本信息值", expected[index], bits);
        }
    }

    @Test
    public void maskConditionsAreTheEightSpecPatterns() {
        // 逐条核对八个条件在几个取样点上的取值（规范表 10 的原文公式）
        assertTrue(QrMask.matches(0, 0, 0));
        assertTrue(QrMask.matches(0, 1, 1));
        assertTrue(!QrMask.matches(0, 2, 1));
        assertTrue(QrMask.matches(1, 2, 5));          // row % 2 == 0
        assertTrue(!QrMask.matches(1, 3, 5));
        assertTrue(QrMask.matches(2, 5, 3));          // col % 3 == 0
        assertTrue(QrMask.matches(3, 1, 2));          // (r+c) % 3 == 0
        assertTrue(QrMask.matches(4, 0, 0));          // (r/2 + c/3) % 2 == 0
        assertTrue(QrMask.matches(5, 0, 0));          // (r*c)%2 + (r*c)%3 == 0
        assertTrue(!QrMask.matches(5, 1, 1));         // 1*1: 1+1=2 != 0
        assertTrue(QrMask.matches(6, 0, 0));
        assertTrue(QrMask.matches(7, 0, 0));
    }

    @Test
    public void smallestVersionPicksFirstThatFits() {
        assertEquals(1, QrVersion.smallestFor(1));
        assertEquals(1, QrVersion.smallestFor(14));
        assertEquals(2, QrVersion.smallestFor(15));
        assertEquals(2, QrVersion.smallestFor(26));
        assertEquals(3, QrVersion.smallestFor(27));
        assertEquals(0, QrVersion.smallestFor(QrVersion.maxByteCapacity(10) + 1));
    }

    @Test
    public void generatorPolynomialHasLeadingOneAndCorrectLength() {
        for (int degree = 1; degree <= 26; degree++) {
            int[] poly = QrGaloisField.generator(degree);
            assertEquals("生成多项式系数个数", degree, poly.length);
            assertTrue("最高次项系数必须非零", poly[0] != 0);
        }
    }

    @Test
    public void allLinearCodesAreZeroAfterAppendingRemainder() {
        // RS 的核心性质：数据 + 纠错 拼起来整体能被生成多项式整除，取模必须是全 0
        for (int degree = 1; degree <= 26; degree += 5) {
            int[] data = new int[12];
            for (int i = 0; i < data.length; i++) {
                data[i] = (i * 37 + degree * 11) & 0xFF;
            }
            int[] ec = QrGaloisField.remainder(data, degree);
            int[] combined = new int[data.length + degree];
            System.arraycopy(data, 0, combined, 0, data.length);
            System.arraycopy(ec, 0, combined, data.length, degree);
            int[] check = QrGaloisField.remainder(combined, degree);
            for (int value : check) {
                assertEquals("拼起来的码字必须能被生成多项式整除", 0, value);
            }
        }
    }
}
