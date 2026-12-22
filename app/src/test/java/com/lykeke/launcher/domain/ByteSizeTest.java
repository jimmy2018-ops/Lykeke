package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 *
 * <p>这段逻辑原本在本工程里存在三份一模一样的拷贝
 * （{@code ui/StorageCleanPage} / {@code ui/BugReportPage} /
 * 再抄第四份就是四处口径。现在只有 {@link ByteSize} 一处，
 * 三个旧入口各自转调它、输出逐字不变——这条由各自的既有单测守着，
 * 本类只钉住它自己的三档边界与「小数点必须是点」。
 */
public class ByteSizeTest {

    @Test
    public void bytesBelowOneKilobyteStayInBytes() {
        assertEquals("0 B", ByteSize.of(0L));
        assertEquals("1 B", ByteSize.of(1L));
        assertEquals("1023 B", ByteSize.of(1023L));
    }

    @Test
    public void kilobytesAreRoundedDown() {
        assertEquals("1 KB", ByteSize.of(1024L));
        assertEquals("1 KB", ByteSize.of(2047L));
        assertEquals("1023 KB", ByteSize.of(1024L * 1024L - 1L));
    }

    @Test
    public void megabytesKeepOneDecimal() {
        assertEquals("1.0 MB", ByteSize.of(1024L * 1024L));
        assertEquals("12.3 MB", ByteSize.of((long) (12.34 * 1024 * 1024)));
        assertEquals("1.5 MB", ByteSize.of(1024L * 1024L + 1024L * 512L));
    }

    @Test
    public void bigValuesStayInMegabytesInsteadOfInventingANewTier() {
        assertEquals("1024.0 MB", ByteSize.of(1024L * 1024L * 1024L));
    }

    /** 小数点必须是 {@code .}：某些车机的默认区域会把它渲染成逗号，{@code 1,5 MB} 会被读错。 */
    @Test
    public void decimalSeparatorIsAlwaysADot() {
        assertEquals("1.5 MB", ByteSize.of(1024L * 1024L + 1024L * 512L));
        assertEquals(-1, ByteSize.of(1024L * 1024L + 1024L * 512L).indexOf(','));
    }

    /** 读不到大小时不该显示 {@code -1 B}。 */
    @Test
    public void negativeInputIsClampedToZero() {
        assertEquals("0 B", ByteSize.of(-1L));
        assertEquals("0 B", ByteSize.of(Long.MIN_VALUE));
    }
}
