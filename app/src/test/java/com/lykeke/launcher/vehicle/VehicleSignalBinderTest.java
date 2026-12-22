package com.lykeke.launcher.vehicle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 车辆信号绑定映射单测。
 *
 * <p>被测对象只有 {@link VehicleSignalBinder} 的纯函数部分（脱敏 / 身份取值 / 信号文案），
 * 不触达 Android 视图与 Probe 的探测流程。{@link Probe.Report} 与
 * {@link Probe.Finding} 是纯 Java 数据类，可在 JVM 直接构造。
 */
public class VehicleSignalBinderTest {

    private static Probe.Report report(boolean identity, boolean signal) {
        Probe.Report r = new Probe.Report();
        r.gotIdentity = identity;
        r.gotSignal = signal;
        return r;
    }

    private static void add(Probe.Report r, String name, boolean ok, String detail) {
        r.findings.add(new Probe.Finding(name, ok, detail));
    }

    // ------------------------------------------------------------ 脱敏

    @Test
    public void maskKeepsOnlyTail() {
        assertEquals("****1234", VehicleSignalBinder.mask("LFV2A21K1A3011234"));
        assertEquals("****5678", VehicleSignalBinder.mask("  12345678  "));
    }

    @Test
    public void maskHidesShortValues() {
        assertEquals("****", VehicleSignalBinder.mask("ABC"));
        assertEquals("****", VehicleSignalBinder.mask("ABCD"));
        assertEquals("****", VehicleSignalBinder.mask(""));
        assertEquals("", VehicleSignalBinder.mask(null));
    }

    // ------------------------------------------------------------ 身份取值

    @Test
    public void identityPrefersVinOverSerial() {
        Probe.Report r = report(true, false);
        add(r, "属性 ro.boot.vin", true, "LFV2A21K1A3011234");
        add(r, "Build.getSerial()", true, "SERIAL0001");
        assertEquals("VIN ****1234", VehicleSignalBinder.maskedIdentity(r));
    }

    @Test
    public void identityFallsBackToRoVinThenSerial() {
        Probe.Report r = report(true, false);
        add(r, "属性 ro.vin", true, "ROVIN9999");
        assertEquals("VIN ****9999", VehicleSignalBinder.maskedIdentity(r));

        Probe.Report serialOnly = report(true, false);
        add(serialOnly, "Build.getSerial()", true, "SN20240001");
        assertEquals("序列号 ****0001", VehicleSignalBinder.maskedIdentity(serialOnly));
    }

    @Test
    public void identityNullWhenNothingFound() {
        assertNull(VehicleSignalBinder.maskedIdentity(null));
        assertNull(VehicleSignalBinder.maskedIdentity(report(false, false)));

        // 失败条目不得被当成值
        Probe.Report failed = report(false, false);
        add(failed, "属性 ro.boot.vin", false, "读不到或不存在");
        assertNull(VehicleSignalBinder.maskedIdentity(failed));
    }

    @Test
    public void identityFallsBackWhenBootVinFailedButRoVinOk() {
        Probe.Report r = report(true, false);
        add(r, "属性 ro.boot.vin", false, "读不到或不存在");
        add(r, "属性 ro.vin", true, "LFVAAA0000777");
        assertEquals("VIN ****0777", VehicleSignalBinder.maskedIdentity(r));
    }

    // ------------------------------------------------------------ 信号文案

    @Test
    public void signalTextDescribesBothChannels() {
        Probe.Report both = report(false, true);
        add(both, "binder 车辆服务", true, "命中 1 个：ecarx_vehicle");
        add(both, "导航意图接口", true, "1/6 个有接收者：ecarx.navi.START_NAVI");
        assertTrue(VehicleSignalBinder.signalText(both).contains("信号服务"));
        assertTrue(VehicleSignalBinder.signalText(both).contains("导航广播"));

        Probe.Report serviceOnly = report(false, true);
        add(serviceOnly, "binder 车辆服务", true, "命中 1 个");
        assertEquals("车辆信号服务可用", VehicleSignalBinder.signalText(serviceOnly));

        Probe.Report naviOnly = report(false, true);
        add(naviOnly, "导航意图接口", true, "1/6 个有接收者");
        assertEquals("导航广播接口可用", VehicleSignalBinder.signalText(naviOnly));
    }

    @Test
    public void signalTextNeverEmptyWhenSignalReported() {
        // gotSignal 为 true 但没有可识别的条目名：给通用文案，不返回 null/空串
        Probe.Report r = report(false, true);
        add(r, "推送服务", true, "命中：ecarx_push");
        assertEquals("车辆信号可用", VehicleSignalBinder.signalText(r));
        assertEquals("车辆信号可用", VehicleSignalBinder.signalText(null));
    }
}
