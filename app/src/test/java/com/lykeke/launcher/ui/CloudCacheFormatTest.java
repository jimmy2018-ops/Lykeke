package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.cloud.CloudConfig;

import org.junit.Test;

/**
 * 云盘「音频缓存」区纯 Java 逻辑单测：字节格式化、五档索引、异步回写票据守卫。
 */
public class CloudCacheFormatTest {

    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;

    @Test
    public void zeroBytesShowsExactlyZeroMb() {
        assertEquals("0 MB", CloudCacheFormat.formatBytes(0L));
        assertEquals("0 MB", CloudCacheFormat.formatBytes(-1L));
    }

    @Test
    public void nonZeroBelowOneMbIsNotDisguisedAsZero() {
        assertEquals("< 1 MB", CloudCacheFormat.formatBytes(1L));
        assertEquals("< 1 MB", CloudCacheFormat.formatBytes(512L * 1024L));
        assertEquals("< 1 MB", CloudCacheFormat.formatBytes(MB - 1L));
    }

    @Test
    public void megabytesAndGigabytesAreHumanReadable() {
        assertEquals("1 MB", CloudCacheFormat.formatBytes(MB));
        assertEquals("200 MB", CloudCacheFormat.formatBytes(200L * MB));
        assertEquals("1023 MB", CloudCacheFormat.formatBytes(1023L * MB));
        assertEquals("1.5 MB", CloudCacheFormat.formatBytes(MB + MB / 2L));
        assertEquals("1 GB", CloudCacheFormat.formatBytes(GB));
        assertEquals("1 GB", CloudCacheFormat.formatBytes(1024L * MB));
        assertEquals("1.5 GB", CloudCacheFormat.formatBytes(GB + GB / 2L));
        assertEquals("5.5 GB", CloudCacheFormat.formatBytes(5L * GB + 512L * MB));
    }

    @Test
    public void choicesComeFromCloudConfigAndNonChoicesAreRejected() {
        int[] expected = {0, 100, 200, 500, 1024};
        int[] actual = CloudConfig.CACHE_LIMIT_CHOICES_MB;
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("第 " + i + " 档数值", expected[i], actual[i]);
            assertEquals("档位索引要与数组一致", i, CloudCacheFormat.choiceIndexOf(actual[i]));
            assertTrue(CloudCacheFormat.isChoice(actual[i]));
        }
        assertEquals(-1, CloudCacheFormat.choiceIndexOf(300));
        assertFalse(CloudCacheFormat.isChoice(300));
        assertFalse(CloudCacheFormat.isChoice(-1));
        assertFalse(CloudCacheFormat.isChoice(1025));
    }

    @Test
    public void olderTicketsAndStoppedPageCannotWriteBack() {
        CloudCacheFormat.Tickets tickets = new CloudCacheFormat.Tickets();
        int firstMeasure = tickets.next();
        assertTrue(tickets.valid(firstMeasure, false));

        int clearTicket = tickets.next();
        assertFalse("清空前的占用结果不得盖掉清空后的结果",
                tickets.valid(firstMeasure, false));
        assertTrue(tickets.valid(clearTicket, false));
        assertFalse("页面销毁后任何票据都不再有效", tickets.valid(clearTicket, true));

        tickets.next(); // detach 作废
        assertFalse(tickets.valid(clearTicket, false));
    }
}
