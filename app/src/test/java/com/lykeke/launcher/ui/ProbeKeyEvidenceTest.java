package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 *
 * 技术细节搬到接口侦察页。若那段证据只是「搬到日志里」或者漏了一个动作，
 * 用户就再也查不到「为什么这台机器上按了没反应」——那才是丢证据。
 * 所以这里逐条钉住：四个动作各一条、每条三行、可用与置灰两套结论、投屏三档各不相同。
 *
 * <p><b>为什么用假的字符串解析器</b>：JVM 单测拿不到资源表。解析器按「资源 id 是不是
 * 那几条已知的标题 / 状态串」返回对应文本，于是「取了哪一句」也能验——比只验非空强得多。
 */
public class ProbeKeyEvidenceTest {

    /** 每条证据的行数（查了什么 / 查到什么 / 结论）。 */
    private static final int LINES = 3;

    /** 全不可用的探测。 */
    private static class OffProbe implements IPlatformProbe {
        @Override
        public int vehicleSdkCandidateIndex() {
            return IPlatformProbe.VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return null;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return false;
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
     * 假的字符串解析器：把「标题模板」「状态词」「含占位符的结果句」翻成可读文本。
     *
     * <p>用 if 链而不是 switch：{@code R.string.*} 在新版 AGP 里可能不是编译期常量，
     * switch 的 case 标号会直接编译不过。这里不是猜——是让这段测试对 R 的生成方式不敏感。
     */
    private static ProbeKeyEvidence.TextResolver textResolver() {
        return new ProbeKeyEvidence.TextResolver() {
            @Override
            public String resolve(int resId) {
                if (resId == R.string.probe_page_keys_camera360) {
                    return "360 环视（%1$s）";
                }
                if (resId == R.string.probe_page_keys_voice) {
                    return "语音助手（%1$s）";
                }
                if (resId == R.string.probe_page_keys_drive_mode) {
                    return "驾驶模式（%1$s）";
                }
                if (resId == R.string.probe_page_keys_navi_cast) {
                    return "导航投屏（%1$s）";
                }
                if (resId == R.string.probe_keys_state_ok) {
                    return "可用";
                }
                if (resId == R.string.probe_keys_state_greyed) {
                    return "已置灰";
                }
                if (resId == R.string.probe_keys_navi_found) {
                    return "开关出口 = %1$s，出口等级 = %2$s";
                }
                if (resId == R.string.probe_keys_yes) {
                    return "是";
                }
                if (resId == R.string.probe_keys_no) {
                    return "否";
                }
                return "res#" + resId;
            }
        };
    }

    @Test
    public void everyProbedActionGetsItsOwnEvidenceEntry() {
        List<ProbeKeyEvidence.Entry> entries = ProbeKeyEvidence.of(new OffProbe(), textResolver());
        assertEquals("四个需要探测的动作各一条证据", 4, entries.size());
        Set<String> titles = new HashSet<String>();
        for (ProbeKeyEvidence.Entry entry : entries) {
            assertNotNull(entry);
            assertNotNull(entry.title());
            assertFalse("证据标题不许为空", entry.title().isEmpty());
            titles.add(entry.title());
        }
        assertEquals("四条证据的标题不许重样（重样就是漏了一个动作）", 4, titles.size());
    }

    @Test
    public void everyEntryHasCheckedFoundAndConclusionLines() {
        for (ProbeKeyEvidence.Entry entry : ProbeKeyEvidence.of(new OffProbe(), textResolver())) {
            List<String> lines = entry.lines();
            assertNotNull(lines);
            assertEquals("每条证据恒为三行：查了什么 / 查到什么 / 结论", LINES, lines.size());
            for (String line : lines) {
                assertNotNull(line);
                assertFalse("证据行不许为空", line.trim().isEmpty());
            }
        }
        assertEquals("对外公布的行数必须与实现一致", LINES, ProbeKeyEvidence.lineCountPerEntry());
    }

    @Test
    public void greyedStateIsShownInTheTitle() {
        for (ProbeKeyEvidence.Entry entry : ProbeKeyEvidence.of(new OffProbe(), textResolver())) {
            assertTrue("置灰动作的标题要写明状态：" + entry.title(),
                    entry.title().contains("已置灰"));
        }
    }

    @Test
    public void availableStateIsShownInTheTitle() {
        IPlatformProbe allOn = new OffProbe() {
            @Override
            public boolean canToggle360Camera() {
                return true;
            }

            @Override
            public boolean canVoiceCommand() {
                return true;
            }

            @Override
            public boolean canDriveMode() {
                return true;
            }

            @Override
            public int naviCastOutlet() {
                return IPlatformProbe.NAVI_CAST_SWITCHABLE;
            }
        };
        List<ProbeKeyEvidence.Entry> entries = ProbeKeyEvidence.of(allOn, textResolver());
        assertEquals(4, entries.size());
        for (ProbeKeyEvidence.Entry entry : entries) {
            assertTrue("可用动作的标题要写明状态：" + entry.title(),
                    entry.title().contains("可用"));
            assertFalse("可用动作不该被写成置灰：" + entry.title(),
                    entry.title().contains("已置灰"));
        }
    }

    @Test
    public void naviCastThreeOutletsReachThreeDifferentConclusions() {
        String none = lastLineOf(naviEntry(new OffProbe()));
        String readOnly = lastLineOf(naviEntry(new OffProbe() {
            @Override
            public int naviCastOutlet() {
                return IPlatformProbe.NAVI_CAST_READ_ONLY;
            }
        }));
        String switchable = lastLineOf(naviEntry(new OffProbe() {
            @Override
            public int naviCastOutlet() {
                return IPlatformProbe.NAVI_CAST_SWITCHABLE;
            }
        }));
        assertFalse("三档结论必须各不相同（合并成一句就又不具体了）",
                none.equals(readOnly) || readOnly.equals(switchable) || none.equals(switchable));
    }

    @Test
    public void nullProbeIsTreatedAsEverythingGreyedAndNeverCrashes() {
        List<ProbeKeyEvidence.Entry> entries = ProbeKeyEvidence.of(null, textResolver());
        assertEquals("探测结果缺失时仍要有四条证据（不能空着让人猜）", 4, entries.size());
        for (ProbeKeyEvidence.Entry entry : entries) {
            assertEquals(LINES, entry.lines().size());
            assertTrue("没有探测结果等同于全部置灰", entry.title().contains("已置灰"));
        }
    }

    @Test
    public void missingTextResolverDegradesToEmptyInsteadOfNull() {
        for (ProbeKeyEvidence.Entry entry : ProbeKeyEvidence.of(new OffProbe(), null)) {
            for (String line : entry.lines()) {
                assertNotNull("取不到文案时只能是空串，绝不许是 null", line);
            }
        }
    }

    // ---------------- 小工具 ----------------

    private static ProbeKeyEvidence.Entry naviEntry(IPlatformProbe probe) {
        return ProbeKeyEvidence.of(probe, textResolver()).get(3);
    }

    private static String lastLineOf(ProbeKeyEvidence.Entry entry) {
        List<String> lines = entry.lines();
        return lines.get(lines.size() - 1);
    }
}
