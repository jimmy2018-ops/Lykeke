package com.lykeke.launcher.loggate;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** 脱敏：报告里不允许出现定位、VIN、账号、手机号、邮箱、口令。 */
public class LogRedactorTest {

    private static final String VIN = "LSJA24U68MS123456";

    @Test
    public void masksCoordinates() {
        String out = LogRedactor.redact("定位: 121.4737,31.2304 已就绪");
        assertFalse(out.contains("121.4737"));
        assertFalse(out.contains("31.2304"));
        assertTrue(out.contains(LogRedactor.MASK));
    }

    @Test
    public void masksLatLonFields() {
        String out = LogRedactor.redact("lat=31.2304 lon=121.4737 speed=45");
        assertFalse(out.contains("31.2304"));
        assertFalse(out.contains("121.4737"));
        assertFalse(out.contains("45"));
    }

    @Test
    public void masksVin() {
        String out = LogRedactor.redact("车架号=" + VIN + " 校验通过");
        assertFalse(out.contains(VIN));
    }

    @Test
    public void masksBareVin() {
        String out = LogRedactor.redact("VIN " + VIN + " reported");
        assertFalse(out.contains(VIN));
    }

    @Test
    public void masksAccountAndPhone() {
        String out = LogRedactor.redact("account=driver01 phone=13812345678");
        assertFalse(out.contains("driver01"));
        assertFalse(out.contains("13812345678"));
    }

    @Test
    public void masksEmail() {
        String out = LogRedactor.redact("登录邮箱 carl.owner@example.com 成功");
        assertFalse(out.contains("carl.owner@example.com"));
    }

    @Test
    public void masksPasswordAndToken() {
        String out = LogRedactor.redact("password=hunter2 token=abcdef123456");
        assertFalse(out.contains("hunter2"));
        assertFalse(out.contains("abcdef123456"));
    }

    @Test
    public void masksBarePhone() {
        String out = LogRedactor.redact("来电 13900001111");
        assertFalse(out.contains("13900001111"));
    }

    @Test
    public void keepsOrdinaryLogIntact() {
        String line = "11-04 17:15:35.832 27020 27020 I AppLog: 首屏已就绪";
        assertEquals(line, LogRedactor.redact(line));
    }

    @Test
    public void emptyInputIsEmpty() {
        assertEquals("", LogRedactor.redact(""));
        assertEquals("", LogRedactor.redact(null));
    }

    @Test
    public void maskMarkerIsNotASensitiveValue() {
        assertNotEquals("", LogRedactor.MASK);
        String out = LogRedactor.redact("account=x@y.com");
        assertTrue(out.contains(LogRedactor.MASK));
    }
}
