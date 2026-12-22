package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 候选表单测（纯 JVM，不碰 Android、不加载厂商类）。
 *
 * <p>锁住的契约：表长与顺序是接口的一部分。第 1 条必须是 820A 反编译验证过的类名
 * ——它一旦被挪位或改写，已知车机会先白白 {@code Class.forName} 三条不存在的类，
 * 而「短路零额外开销」这条承诺就破了。第 2/3/4 条是推测，但推测也必须格式合法，
 * 否则 {@code Class.forName} 抛的是 {@code IllegalArgumentException} 而不是找不到类，
 * 属于「写错了」而不是「这台车没有」。
 */
public class VendorApiCandidatesTest {

    /** 合法全限定类名：至少一段包名 + 类名，每段都不以数字开头。 */
    private static final Pattern FQCN =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+$");

    @Test
    public void tableHasFourEntries() {
        assertEquals("表长 4 是架构文档 §3.1 定的，改长度要同步改文档", 4,
                VendorApiCandidates.vehicleApiClassNames().length);
    }

    @Test
    public void countMatchesArrayLength() {
        assertEquals(VendorApiCandidates.vehicleApiClassNames().length,
                VendorApiCandidates.vehicleApiCount());
    }

    @Test
    public void firstEntryIsTheVerifiedClass() {
        assertEquals("第 1 条是唯一有反编译证据的，必须排在最前（命中即停，820A 零额外开销）",
                "com.ecarx.sdk.vehicle.VehicleAPI",
                VendorApiCandidates.vehicleApiClassNames()[0]);
    }

    @Test
    public void orderIsFixed() {
        String[] names = VendorApiCandidates.vehicleApiClassNames();
        assertEquals(VendorTargetRegistry.CLS_VEHICLE_API_ECARX_SDK, names[0]);
        assertEquals(VendorTargetRegistry.CLS_VEHICLE_API_GEELY_SDK, names[1]);
        assertEquals(VendorTargetRegistry.CLS_VEHICLE_API_ECARX_XUI, names[2]);
        assertEquals(VendorTargetRegistry.CLS_VENDOR_A_VEHICLE_API, names[3]);
    }

    @Test
    public void noEntryIsBlank() {
        for (String name : VendorApiCandidates.vehicleApiClassNames()) {
            assertNotNull("候选表不能有空位", name);
            assertFalse("候选表不能有空字符串", name.trim().isEmpty());
        }
    }

    @Test
    public void noDuplicateEntries() {
        Set<String> seen = new HashSet<String>();
        for (String name : VendorApiCandidates.vehicleApiClassNames()) {
            assertTrue("重复候选只是白跑一次反射：" + name, seen.add(name));
        }
    }

    @Test
    public void everyEntryIsAValidClassName() {
        for (String name : VendorApiCandidates.vehicleApiClassNames()) {
            assertTrue("不是合法全限定类名：" + name, FQCN.matcher(name).matches());
        }
    }

    @Test
    public void returnedArrayIsACopy() {
        String[] first = VendorApiCandidates.vehicleApiClassNames();
        first[0] = "com.example.Broken";
        assertEquals("调用方改自己的副本不能污染候选表", "com.ecarx.sdk.vehicle.VehicleAPI",
                VendorApiCandidates.vehicleApiClassNames()[0]);
    }
}
