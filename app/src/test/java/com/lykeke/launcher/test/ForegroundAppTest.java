package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 *
 * <p>锁三件事：
 * <ol>
 *   <li><b>四态互斥且穷尽</b>：{@code KNOWN} / {@code NOT_AUTHORIZED} / {@code UNSUPPORTED} /
 *       {@code UNKNOWN} 各自可区分，只有第一个带包名——把「不知道」压成 null 或空串
 *       就再也分不出「没授权」与「本机不支持」了；</li>
 *   <li><b>两条新能力的版本边界</b>：{@code LEGACY} 是 API 19~20 的区间能力（21 起废），
 *       {@code MODERN} 从 22 起，<b>API 21 两档都够不着</b>；</li>
 *   <li><b>能力文案说得清</b>：不出现 API / SDK 字样，且两档的缺失文案互不相同
 *       （错位会让界面写着「不支持」而实际只是「没授权」）。</li>
 * </ol>
 */
public class ForegroundAppTest {

    // ---------------- 1. 四态 ----------------

    @Test
    public void knownCarriesThePackageName() {
        ForegroundApp known = ForegroundApp.known("com.example.navi");
        assertEquals(ForegroundApp.KNOWN, known.state());
        assertTrue(known.isKnown());
        assertFalse("判出来了就不算「不能判」", known.cannotTell());
        assertEquals("com.example.navi", known.packageName());
    }

    @Test
    public void theThreeCannottellStatesAreDistinct() {
        ForegroundApp notAuthorized = ForegroundApp.notAuthorized();
        ForegroundApp unsupported = ForegroundApp.unsupported();
        ForegroundApp unknown = ForegroundApp.unknown();

        assertEquals(ForegroundApp.NOT_AUTHORIZED, notAuthorized.state());
        assertEquals(ForegroundApp.UNSUPPORTED, unsupported.state());
        assertEquals(ForegroundApp.UNKNOWN, unknown.state());

        // 三者必须是三个不同的状态：合成一个就分不出「去授权」「本机不行」「下一拍再看」
        assertNotEquals(notAuthorized, unsupported);
        assertNotEquals(notAuthorized, unknown);
        assertNotEquals(unsupported, unknown);
    }

    @Test
    public void theThreeCannottellStatesAllReportCannotTell() {
        assertTrue(ForegroundApp.notAuthorized().cannotTell());
        assertTrue(ForegroundApp.unsupported().cannotTell());
        assertTrue(ForegroundApp.unknown().cannotTell());
    }

    @Test
    public void onlyKnownHasAPackageName() {
        assertNull("没授权时不该编一个包名出来", ForegroundApp.notAuthorized().packageName());
        assertNull(ForegroundApp.unsupported().packageName());
        assertNull(ForegroundApp.unknown().packageName());
    }

    @Test
    public void blankPackageNameDegradesToUnknown() {
        // 「前台是空字符串」在 Android 上不存在，只能是上游解析出错
        assertEquals(ForegroundApp.UNKNOWN, ForegroundApp.known(null).state());
        assertEquals(ForegroundApp.UNKNOWN, ForegroundApp.known("").state());
        assertEquals(ForegroundApp.UNKNOWN, ForegroundApp.known("   ").state());
        assertTrue("空包名不许被当成「判出来了」",
                ForegroundApp.known(null).cannotTell());
    }

    @Test
    public void packageNameIsTrimmed() {
        assertEquals("com.example.navi", ForegroundApp.known("  com.example.navi  ").packageName());
    }

    @Test
    public void equalsComparesStateAndPackage() {
        assertEquals(ForegroundApp.known("com.a"), ForegroundApp.known("com.a"));
        assertNotEquals(ForegroundApp.known("com.a"), ForegroundApp.known("com.b"));
        assertEquals(ForegroundApp.unknown(), ForegroundApp.unknown());
        assertNotEquals(ForegroundApp.known("com.a"), ForegroundApp.unknown());
    }

    @Test
    public void hashCodeIsStableForEqualValues() {
        assertEquals(ForegroundApp.known("com.a").hashCode(),
                ForegroundApp.known("com.a").hashCode());
        assertEquals(ForegroundApp.unknown().hashCode(), ForegroundApp.unknown().hashCode());
    }

    @Test
    public void describeIsHumanReadableAndFreeOfTechnicalTerms() {
        String[] texts = {
                ForegroundApp.known("com.a").describe(),
                ForegroundApp.notAuthorized().describe(),
                ForegroundApp.unsupported().describe(),
                ForegroundApp.unknown().describe(),
        };
        for (String text : texts) {
            assertNotNull(text);
            assertFalse("文案不能是空的", text.trim().isEmpty());
            assertFalse("文案不许出现 API 字样", text.contains("API"));
            assertFalse("文案不许出现 SDK 字样", text.contains("SDK"));
        }
        // 四句话各不相同：一句糊四个状态等于没说
        assertNotEquals(texts[0], texts[1]);
        assertNotEquals(texts[1], texts[2]);
        assertNotEquals(texts[2], texts[3]);
    }

    // ---------------- 2. 两个新能力的版本边界 ----------------

    @Test
    public void legacyPathWorksOnApi19And20() {
        assertTrue("API 19 是硬件下限，getRunningTasks 是老车机唯一能用的手段",
                CapabilityGate.forTest(19).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        assertTrue("API 20 仍在可用区间内",
                CapabilityGate.forTest(20).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
    }

    /**
     * API 21 起 {@code getRunningTasks} 对第三方只返回调用方自己的任务，
     * 所以老手段必须在上限处断掉——写成 {@code sdkInt >= 19} 就是错。
     */
    @Test
    public void legacyPathDiesAtApi21() {
        assertFalse("API 21 是老手段的上限（不含）",
                CapabilityGate.forTest(21).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        assertFalse(CapabilityGate.forTest(22).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        assertFalse("高版本更不能有",
                CapabilityGate.forTest(34).can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
    }

    @Test
    public void modernPathStartsAtApi22() {
        assertFalse("API 21 不能走使用统计（这一档是两种手段之间的空档）",
                CapabilityGate.forTest(21).can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN));
        assertTrue("API 22 起查询事件流才可信",
                CapabilityGate.forTest(22).can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN));
        assertTrue(CapabilityGate.forTest(26).can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN));
        assertTrue(CapabilityGate.forTest(34).can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN));
    }

    /** 核心不变量：API 21 那一档**两种手段都够不着**，探测器只能如实说不可知。 */
    @Test
    public void api21IsTheDocumentedGapBetweenTheTwoPaths() {
        CapabilityGate gate = CapabilityGate.forTest(21);
        assertFalse("API 21 不该有老手段", gate.can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY));
        assertFalse("API 21 不该有新手段", gate.can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN));
    }

    /** 从 API 19 到 34，**至少有一条路通**，除了 21 那一个刻意的空档。 */
    @Test
    public void everyVersionHasAPathExceptTheApi21Gap() {
        for (int sdk = 19; sdk <= 34; sdk++) {
            CapabilityGate gate = CapabilityGate.forTest(sdk);
            boolean legacy = gate.can(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY);
            boolean modern = gate.can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN);
            if (sdk == 21) {
                assertFalse("21 是刻意留的空档，两种手段都不该通", legacy || modern);
            } else {
                assertTrue("API " + sdk + " 上两条路都不通，等于功能凭空消失",
                        legacy || modern);
            }
        }
    }

    // ---------------- 3. 文案与编号 ----------------

    @Test
    public void missingReasonsAreDistinctAndHumanReadable() {
        CapabilityGate api19 = CapabilityGate.forTest(19);
        String legacyOk = api19.reasonOf(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY);
        String modernMissing = api19.reasonOf(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN);

        assertNotNull(legacyOk);
        assertFalse(legacyOk.trim().isEmpty());
        assertFalse(modernMissing.trim().isEmpty());
        assertNotEquals("两档的文案不许一样，否则界面上分不出是哪一档不行",
                legacyOk, modernMissing);
        assertFalse("文案不许出现 API 字样", modernMissing.contains("API"));
        assertFalse("文案不许出现 SDK 字样", modernMissing.contains("SDK"));
    }

    @Test
    public void theDanglingSlotFourteenStaysEmpty() {
        assertFalse("14 号必须仍是未登记空隙，一律置灰",
                CapabilityGate.forTest(34).can(14));
        assertNotEquals(14, ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY);
        assertNotEquals(14, ICapabilityGate.FEATURE_RECENT_TASKS_MODERN);
    }

    /** 新能力必须落在版本段内，否则会静默置灰。 */
    @Test
    public void newCapabilitiesSitInsideTheVersionSegment() {
        assertTrue(ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY
                <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertTrue(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN
                <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertEquals("版本段末尾就是最后加的那一档",
                ICapabilityGate.FEATURE_RECENT_TASKS_MODERN, ICapabilityGate.FEATURE_VERSION_LAST);
    }

    /** 与既有的「高版本反而不可用」热点能力互不影响。 */
    @Test
    public void hotspotTetherIsUnaffected() {
        CapabilityGate api19 = CapabilityGate.forTest(19);
        assertTrue("API 19 热点反射仍可用", api19.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        CapabilityGate api26 = CapabilityGate.forTest(26);
        assertFalse("API 26 热点反射不可用", api26.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        assertTrue("API 26 使用统计可用", api26.can(ICapabilityGate.FEATURE_RECENT_TASKS_MODERN));
    }
}
