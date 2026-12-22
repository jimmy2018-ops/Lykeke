package com.lykeke.launcher.lan.qr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 二维码编码器端到端自检：把编出来的矩阵<b>读回来</b>，比对原文与各层中间结果。
 *
 * <p><b>为什么必须有这一步</b>：「看着像二维码」和「能扫开」是两件事。编码器里最容易错的是
 * 掩码选错、格式信息位序、纠错块交错这三处，错了以后码图依旧漂亮，手机却解不开。
 * 所以本测试自带一个最小解码器（{@link QrReader}）：去掩码、读格式信息、按列反交错、
 * 还原位流——能读出原文即证明编码是对的。
 */
public class QrEncoderRoundTripTest {

    @Test
    public void shortUrlRoundTrips() {
        String url = "http://192.168.1.100:8080";
        QrEncoder.QrCode code = QrEncoder.encode(url);
        assertNotNull("地址必须能编出码", code);
        assertEquals("读回来的原文必须一致", url, QrReader.read(code));
    }

    @Test
    public void typicalCarAddressRoundTrips() {
        String url = "http://192.168.43.226:8988";
        QrEncoder.QrCode code = QrEncoder.encode(url);
        assertNotNull(code);
        assertEquals(url, QrReader.read(code));
        assertTrue("27 字节的地址落在版本 2 或 3", code.version >= 2 && code.version <= 3);
    }

    @Test
    public void longAddressUsesLargerVersion() {
        String url = "http://172.16.254.254:65535/upload-page";
        QrEncoder.QrCode code = QrEncoder.encode(url);
        assertNotNull(code);
        assertEquals(url, QrReader.read(code));
        assertTrue("长地址要升到版本 3 以上", code.version >= 3);
    }

    @Test
    public void maxCapacityStillRoundTrips() {
        StringBuilder builder = new StringBuilder("http://10.0.0.1/");
        while (builder.length() < QrEncoder.maxTextBytes()) {
            builder.append('a');
        }
        String url = builder.toString();
        QrEncoder.QrCode code = QrEncoder.encode(url);
        assertNotNull("容量上限内必须出码", code);
        assertEquals("版本 10 的满容量地址", url, QrReader.read(code));
        assertEquals(10, code.version);
    }

    @Test
    public void emptyAndOverlongReturnNull() {
        assertEquals("空串不出码", null, QrEncoder.encode(""));
        assertEquals("null 不出码", null, QrEncoder.encode(null));
        StringBuilder tooLong = new StringBuilder();
        while (tooLong.length() <= QrEncoder.maxTextBytes()) {
            tooLong.append('x');
        }
        assertEquals("超容量不出码", null, QrEncoder.encode(tooLong.toString()));
    }

    @Test
    public void sameInputGivesSameCode() {
        QrEncoder.QrCode first = QrEncoder.encode("http://192.168.1.7:8080");
        QrEncoder.QrCode second = QrEncoder.encode("http://192.168.1.7:8080");
        assertNotNull(first);
        assertNotNull(second);
        assertEquals("同样输入必须落同一个掩码与版本", first.mask, second.mask);
        assertEquals("矩阵必须逐格一致", QrReader.describe(first), QrReader.describe(second));
    }
}
