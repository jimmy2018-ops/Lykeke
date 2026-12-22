package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 *
 * <p>守三件事：
 * <ol>
 *   <li><b>类名清单逐字钉死</b>：写错一位就永远探不出来，且运行期发现不了
 *       （探出来的只是 false，跟「这台车机没有」长得一模一样）；</li>
 *   <li><b>本机（JVM / 模拟器）上探不到就是 false</b>，且不抛异常 ——
 *       非 820A 的探测结果必须与接入之前一致；</li>
 *   <li><b>探得到就如实报</b>：拿本工程里真实存在的类当「在」的样本，
 *       验证方法摘要真的列出来了。</li>
 * </ol>
 */
@RunWith(JUnit4.class)
public class CarCapabilityProbeTest {

    // ---------------- 类名清单 ----------------

    @Test
    public void tboxClassNameIsTheObservedOne() {
        assertEquals("com.ecarx.xui.adaptapi.tbox.TBox", CarCapabilityProbe.CLS_TBOX);
    }

    @Test
    public void carInfoAndCarClassNamesAreTheObservedOnes() {
        assertEquals("com.ecarx.xui.adaptapi.car.base.ICarInfo",
                CarCapabilityProbe.CLS_CAR_INFO);
        assertEquals("com.ecarx.xui.adaptapi.car.Car", CarCapabilityProbe.CLS_CAR);
    }

    @Test
    public void probeListHasExactlyTheThreeObservedClasses() {
        assertEquals(3, CarCapabilityProbe.ADAPTAPI_CLASSES.length);
        assertEquals(CarCapabilityProbe.CLS_TBOX, CarCapabilityProbe.ADAPTAPI_CLASSES[0]);
        assertEquals(CarCapabilityProbe.CLS_CAR_INFO, CarCapabilityProbe.ADAPTAPI_CLASSES[1]);
        assertEquals(CarCapabilityProbe.CLS_CAR, CarCapabilityProbe.ADAPTAPI_CLASSES[2]);
    }

    @Test
    public void allThreeClassNamesShareTheAdaptapiPrefix() {
        for (String name : CarCapabilityProbe.ADAPTAPI_CLASSES) {
            assertTrue("必须都在同一个 adaptapi 命名空间里：" + name,
                    name.startsWith("com.ecarx.xui.adaptapi."));
        }
    }

    // ---------------- 本机上探不到 = false，且不抛 ----------------

    @Test
    public void probeAllReturnsOneFindingPerClassAndNeverThrows() {
        CarCapabilityProbe.Finding[] findings = CarCapabilityProbe.probeAll();
        assertNotNull(findings);
        assertEquals("每条候选都要有一条结果，缺一条就是漏探",
                CarCapabilityProbe.ADAPTAPI_CLASSES.length, findings.length);
        for (int i = 0; i < findings.length; i++) {
            assertEquals("顺序必须与清单一致",
                    CarCapabilityProbe.ADAPTAPI_CLASSES[i], findings[i].className);
        }
    }

    @Test
    public void vendorClassesAreAbsentOnTheJvm() {
        // 单测跑在 PC 的 JVM 上，厂商类不在 classpath —— 这正是「非 820A」的样子
        for (CarCapabilityProbe.Finding f : CarCapabilityProbe.probeAll()) {
            assertFalse("PC JVM 上不该探到厂商类：" + f.className, f.present);
            assertEquals("不在的类方法数必须是 0", 0, f.methodCount);
            assertEquals("不在的类摘要必须是空串", "", f.methodSummary);
        }
        assertFalse("清单全不在时 anyPresent 必须是 false（非 820A 判据不变）",
                CarCapabilityProbe.anyPresent());
    }

    // ---------------- 探得到就如实报 ----------------

    /**
     * 拿本工程里一定存在的类当「在」的样本：验证 {@code present=true} 与
     * 方法摘要真的列出来了（而不是恒返回空摘要）。
     */
    @Test
    public void existingClassIsReportedPresentWithGetterSummary() {
        CarCapabilityProbe.Finding finding =
                CarCapabilityProbe.probeOne("com.lykeke.launcher.climate.ClimateState");
        assertTrue("真实存在的类必须报 present=true", finding.present);
        assertTrue("公开方法数必须大于 0", finding.methodCount > 0);
        assertTrue("摘要里要能看到无参取数方法（如 isXxx/…），摘要=" + finding.methodSummary,
                finding.methodSummary.length() > 0);
    }

    @Test
    public void nonexistentClassIsReportedAbsent() {
        CarCapabilityProbe.Finding finding =
                CarCapabilityProbe.probeOne("com.lykeke.launcher.NoSuchClassAtAll");
        assertFalse(finding.present);
        assertEquals(0, finding.methodCount);
        assertEquals("", finding.methodSummary);
    }

    @Test
    public void summaryIsCappedSoLogsDoNotBlowUp() {
        CarCapabilityProbe.Finding finding =
                CarCapabilityProbe.probeOne("java.lang.String");
        String summary = finding.methodSummary;
        int parts = summary.isEmpty() ? 0 : summary.split(",").length;
        assertTrue("摘要最多列 " + CarCapabilityProbe.METHOD_SUMMARY_CAP + " 条，实际 " + parts,
                parts <= CarCapabilityProbe.METHOD_SUMMARY_CAP + 1);
    }
}
