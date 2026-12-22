package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.VendorTargetRegistry;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p>钉住四件事：
 * <ol>
 *   <li>命中第 0 / 第 3 个候选时，标题与细节写的序号<b>从 1 数起</b>（契约里是 0-based，
 *       界面上没有人说「命中第 0 个候选」）；</li>
 *   <li>四条都不通时说的是「4 条都不通」，不是空白也不是「命中第 -1 个」；</li>
 *   <li>三条细节行的顺序与条数恒定：查了什么 / 查到什么 / 结论；</li>
 *   <li>探测结果缺失、文案解析器缺失都只降级、不崩。</li>
 * </ol>
 *
 * <p>本类只 mock 接口（与 {@code ProbeKeyEvidenceTest} 同一手法），不碰反射、不加载厂商 jar：
 * 命中序号在生产里由 {@code data/VendorApiResolver} 探出来，这里只验「拿到之后怎么显示」。
 */
public class ProbeVendorEvidenceTest {

    /** 每条证据的行数（查了什么 / 查到什么 / 结论）。 */
    private static final int LINES = 3;

    /** 假探测：只回答车控那两位，其余按「本机什么都没有」作答。 */
    private static class VendorProbe implements IPlatformProbe {

        private final int index;
        private final String className;

        VendorProbe(int index, String className) {
            this.index = index;
            this.className = className;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return index != IPlatformProbe.VEHICLE_SDK_NONE;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return index;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return className;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return false;
        }

        @Override
        public boolean hasAndroidCar() {
            return false;
        }

        @Override
        public boolean hasNaviBinder() {
            return false;
        }

        @Override
        public boolean hasOpenService() {
            return false;
        }

        @Override
        public boolean hasRadioService() {
            return false;
        }

        @Override
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return false;
        }

        @Override
        public int naviCastOutlet() {
            return IPlatformProbe.NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "unknown";
        }

        @Override
        public PlatformType platformType() {
            return PlatformType.UNKNOWN;
        }
    }

    /**
     * 假解析器：返回真文案模板，好让断言能看到「第 %1$d 个」这类占位符被填成什么。
     *
     * <p>用 if 链而不是 switch：{@code R.string.*} 在新版 AGP 里可能不是编译期常量。
     */
    private static ProbeKeyEvidence.TextResolver textResolver() {
        return new ProbeKeyEvidence.TextResolver() {
            @Override
            public String resolve(int resId) {
                if (resId == R.string.probe_vendor_title_hit) {
                    return "车控接口自动发现（命中第 %1$d 个候选）";
                }
                if (resId == R.string.probe_vendor_title_none) {
                    return "车控接口自动发现（4 条都不通）";
                }
                if (resId == R.string.probe_vendor_checked) {
                    return "查了什么：候选表逐个试";
                }
                if (resId == R.string.probe_vendor_found_hit) {
                    return "查到什么：命中第 %1$d 个候选，类名 = %2$s";
                }
                if (resId == R.string.probe_vendor_found_none) {
                    return "查到什么：4 条都没调通";
                }
                if (resId == R.string.probe_vendor_conclusion_hit) {
                    return "结论：六个信号源能读车控";
                }
                if (resId == R.string.probe_vendor_conclusion_none) {
                    return "结论：显示占位符、不崩";
                }
                return "res#" + resId;
            }
        };
    }

    @Test
    public void exactlyOneEntryIsProduced() {
        assertEquals("车控入口只有一张候选表，证据只该有一条",
                1, ProbeVendorEvidence.of(new VendorProbe(0, "a.B"), textResolver()).size());
    }

    @Test
    public void firstCandidateIsShownAsNumberOne() {
        ProbeVendorEvidence.Entry entry = single(new VendorProbe(0, "com.ecarx.sdk.vehicle.VehicleAPI"));

        assertTrue("0-based 的下标在界面上要从 1 数起：" + entry.title(),
                entry.title().contains("第 1 个候选"));
        assertFalse("不能把契约里的 0 直接摆给用户看：" + entry.title(),
                entry.title().contains("第 0 个"));
    }

    @Test
    public void lastCandidateIsShownAsNumberFour() {
        ProbeVendorEvidence.Entry entry = single(
                new VendorProbe(3, VendorTargetRegistry.CLS_VENDOR_A_VEHICLE_API));

        assertTrue("下标 3 是四条里的第 4 条：" + entry.title(),
                entry.title().contains("第 4 个候选"));
        assertTrue("查到的类名要写进细节，否则用户不知道该信哪条：" + entry.lines().get(1),
                entry.lines().get(1).contains(VendorTargetRegistry.CLS_VENDOR_A_VEHICLE_API));
    }

    @Test
    public void hitEntryHasThreeLinesInFixedOrder() {
        ProbeVendorEvidence.Entry entry = single(new VendorProbe(1, "com.geely.sdk.vehicle.VehicleAPI"));
        List<String> lines = entry.lines();

        assertEquals("查了什么 / 查到什么 / 结论", LINES, lines.size());
        assertEquals("对外公布的行数必须与实现一致", LINES, ProbeVendorEvidence.lineCountPerEntry());
        assertTrue("第一行讲查了什么：" + lines.get(0), lines.get(0).contains("查了什么"));
        assertTrue("第二行讲查到什么：" + lines.get(1), lines.get(1).contains("查到什么"));
        assertTrue("第三行给结论：" + lines.get(2), lines.get(2).contains("结论"));
    }

    @Test
    public void hitConclusionSaysTheSixSourcesCanRead() {
        ProbeVendorEvidence.Entry entry = single(new VendorProbe(2, "com.ecarx.xui.adaptapi.vehicle.VehicleAPI"));

        assertTrue("命中就必须明说六个信号源能读车控：" + entry.lines().get(2),
                entry.lines().get(2).contains("六个信号源"));
    }

    @Test
    public void noCandidateSaysAllFourFailed() {
        ProbeVendorEvidence.Entry entry = single(
                new VendorProbe(IPlatformProbe.VEHICLE_SDK_NONE, null));

        assertTrue("全不通要写「4 条都不通」：" + entry.title(), entry.title().contains("4 条都不通"));
        assertEquals(LINES, entry.lines().size());
        assertFalse("全不通时不许出现命中序号：" + entry.lines().get(1),
                entry.lines().get(1).contains("-1"));
    }

    @Test
    public void noCandidateConclusionSaysPlaceholderNotCrash() {
        ProbeVendorEvidence.Entry entry = single(
                new VendorProbe(IPlatformProbe.VEHICLE_SDK_NONE, null));

        assertTrue("全不通的结论要说明「不崩」：" + entry.lines().get(2),
                entry.lines().get(2).contains("占位符"));
    }

    @Test
    public void nullProbeIsTreatedAsNoCandidate() {
        ProbeVendorEvidence.Entry entry = single(null);

        assertTrue("探测结果缺失等同于四候选全不通：" + entry.title(),
                entry.title().contains("4 条都不通"));
        assertEquals(LINES, entry.lines().size());
    }

    @Test
    public void halfResultIsTreatedAsNoCandidate() {
        // 序号有值但类名为空：实现写错才会出现，界面上宁可报「都不通」也不能写「命中第 2 个、类名空」
        ProbeVendorEvidence.Entry entry = single(new VendorProbe(1, null));

        assertTrue("半截结果不能拿去当命中显示：" + entry.title(), entry.title().contains("4 条都不通"));
    }

    @Test
    public void missingTextResolverNeverYieldsNull() {
        ProbeVendorEvidence.Entry entry = singleWithText(null, null);

        for (String line : entry.lines()) {
            assertNotNull("取不到文案时只能是空串，绝不许是 null", line);
        }
        assertNotNull("标题同样不许是 null", entry.title());
    }

    // ---------------- 小工具 ----------------

    private static ProbeVendorEvidence.Entry single(IPlatformProbe probe) {
        return singleWithText(probe, textResolver());
    }

    private static ProbeVendorEvidence.Entry singleWithText(IPlatformProbe probe,
                                                            ProbeKeyEvidence.TextResolver text) {
        List<ProbeVendorEvidence.Entry> entries = ProbeVendorEvidence.of(probe, text);
        assertEquals(1, entries.size());
        ProbeVendorEvidence.Entry entry = entries.get(0);
        assertNotNull(entry);
        assertNotNull(entry.title());
        assertNotNull(entry.lines());
        return entry;
    }
}
