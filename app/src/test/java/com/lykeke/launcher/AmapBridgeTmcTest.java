package com.lykeke.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 高德 TMC 路况段解析单测（纯 JVM）。
 *
 * <p><b>为什么测 {@code parseTmcPayload(Object)} 而不是 {@code parseTmc(Bundle)}</b>：
 * 本工程只有 JUnit 4、没有 Robolectric，android.jar 在单测里是空实现桩，
 * {@code new Bundle()} 的 {@code putXxx} 不记账、{@code containsKey} 恒 false、
 * {@code get} 恒 null，{@link android.os.Bundle} 还是 final 不能造子类 ——
 * 真实 Bundle 里的「带了哪些 extra」在 JVM 上根本无法构造。
 * 因此解析入口按既有 {@code parseDriveWayBytes} / {@code parseDriveWayJson} 的同一套路
 * 拆出「取值」与「解包」两层：本类钉住四种形态的解包，Bundle 取值与整体派发
 * 由设备实测 V4 / V6 覆盖。
 *
 * <p>本类只验「语法解析 + 原样透传」：越界值必须原样送出，钳制在 {@code hud/Tmc}，
 * 拿到这里钳就等于让 amap 包认识等级语义。
 */
public class AmapBridgeTmcTest {

    private AmapBridge bridge;
    private RecordingTmcListener tmc;
    private RecordingGuideListener guide;

    @Before
    public void setUp() {
        bridge = new AmapBridge(null);
        tmc = new RecordingTmcListener();
        guide = new RecordingGuideListener();
        bridge.registerTmcListener(tmc);
        bridge.registerGuideListener(guide);
    }

    // ---------------------------------------------------------------- 四种形态

    @Test
    public void intArrayFormIsPassedThrough() {
        bridge.parseTmcPayload(new int[]{0, 1, 2, 3});

        assertEquals("int[] 形态要派发一次", 1, tmc.count());
        assertEquals(4, tmc.lastSegCount());
        assertArrayEquals(new int[]{0, 1, 2, 3}, tmc.lastLevels());
    }

    @Test
    public void byteArrayFormIsOneLevelPerByte() {
        bridge.parseTmcPayload(new byte[]{0, 1, 2, 3});

        assertEquals(1, tmc.count());
        assertEquals(4, tmc.lastSegCount());
        assertArrayEquals("每字节一个整数，与 parseRawLaneBytes 同范式",
                new int[]{0, 1, 2, 3}, tmc.lastLevels());
    }

    @Test
    public void byteArrayIsReadAsUnsigned() {
        bridge.parseTmcPayload(new byte[]{(byte) 0xFF, 0x00});

        assertEquals("字节按无符号取，不做有符号扩展", 2, tmc.lastSegCount());
        assertArrayEquals(new int[]{255, 0}, tmc.lastLevels());
    }

    @Test
    public void jsonStringFormIsParsedByJsonParser() {
        bridge.parseTmcPayload("[0,1,2,3]");

        assertEquals(1, tmc.count());
        assertEquals(4, tmc.lastSegCount());
        assertArrayEquals(new int[]{0, 1, 2, 3}, tmc.lastLevels());
    }

    @Test
    public void delimitedStringFormSplitsOnAnyNonDigit() {
        bridge.parseTmcPayload("0,1|2 3");

        assertEquals(1, tmc.count());
        assertArrayEquals("逗号 / 竖线 / 空格都当分隔符",
                new int[]{0, 1, 2, 3}, tmc.lastLevels());
    }

    // ---------------------------------------------------------------- 原样透传

    @Test
    public void outOfRangeValuesAreNotClampedHere() {
        bridge.parseTmcPayload(new int[]{7, -1, 2, 99, 0});

        assertArrayEquals("钳制归 hud/Tmc.normalize，amap 只做语法解析",
                new int[]{7, -1, 2, 99, 0}, tmc.lastLevels());
        assertEquals(5, tmc.lastSegCount());
    }

    @Test
    public void negativeValuesSurviveTheDelimitedPath() {
        bridge.parseTmcPayload("-1,-2");

        assertArrayEquals(new int[]{-1, -2}, tmc.lastLevels());
    }

    // ---------------------------------------------------------------- 空与缺

    @Test
    public void emptyStringIsIgnored() {
        bridge.parseTmcPayload("");
        bridge.parseTmcPayload("   ");

        assertEquals("空串不派发", 0, tmc.count());
    }

    @Test
    public void emptyArraysAreIgnored() {
        bridge.parseTmcPayload(new int[0]);
        bridge.parseTmcPayload(new byte[0]);

        assertEquals("空数组不派发", 0, tmc.count());
    }

    @Test
    public void nullAndMissingExtraDoNotNotify() {
        bridge.parseTmcPayload(null);
        bridge.parseTmc(null);
        bridge.parseTmc(new android.os.Bundle());

        assertEquals("没有载荷就一个通知都不该有", 0, tmc.count());
    }

    @Test
    public void nonNumericStringIsIgnored() {
        bridge.parseTmcPayload("abc");

        assertEquals("切不出数字就当这条广播没带路况", 0, tmc.count());
    }

    @Test
    public void malformedJsonStringIsIgnoredWithoutThrowing() {
        bridge.parseTmcPayload("[0,1,");

        assertEquals("JSON 解析失败只忽略，不抛", 0, tmc.count());
    }

    // ---------------------------------------------------------------- 次数与内容

    @Test
    public void oneCallMeansExactlyOneNotificationWithSameContent() {
        int[] levels = {0, 1, 2, 3, 1, 0};
        bridge.dispatchTmcDirect(levels);

        assertEquals("一次注入只通知一次", 1, tmc.count());
        assertEquals(levels.length, tmc.lastSegCount());
        assertArrayEquals(levels, tmc.lastLevels());
    }

    @Test
    public void guideAndTmcDoNotInterfere() {
        bridge.dispatchGuideDirect("人民路", "南京西路", 4, 800, 1200, 60);
        bridge.dispatchTmcDirect(new int[]{0, 1, 2, 3});

        assertEquals("引导只通知引导监听者", 1, guide.guideCount);
        assertEquals("TMC 不惊动引导监听者", 0, guide.driveWayCount);
        assertEquals("TMC 只通知 TMC 监听者", 1, tmc.count());

        bridge.dispatchGuideDirect("人民路", "南京西路", 4, 800, 1200, 60);
        assertEquals("再来一次引导不影响 TMC 的计数", 1, tmc.count());
        assertEquals(2, guide.guideCount);
    }

    // ---------------------------------------------------------------- 截断

    @Test
    public void overlongSequenceIsTruncatedTo64() {
        int[] raw = new int[100];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = i % 4;
        }

        bridge.parseTmcPayload(raw);

        assertEquals("超过 MAX_TMC_SEGMENTS 截断", AmapBridge.MAX_TMC_SEGMENTS, tmc.lastSegCount());
        assertEquals(64, tmc.lastLevels().length);
        for (int i = 0; i < 64; i++) {
            assertEquals("截断保留前 64 段原值", i % 4, tmc.lastLevels()[i]);
        }
    }

    @Test
    public void exactlyAtLimitIsNotTruncated() {
        int[] raw = new int[AmapBridge.MAX_TMC_SEGMENTS];

        bridge.parseTmcPayload(raw);

        assertEquals(AmapBridge.MAX_TMC_SEGMENTS, tmc.lastSegCount());
    }

    // ---------------------------------------------------------------- 监听者管理

    @Test
    public void sameListenerRegistersOnce() {
        bridge.registerTmcListener(tmc);
        bridge.registerTmcListener(tmc);
        bridge.dispatchTmcDirect(new int[]{1});

        assertEquals("同一实例重复注册也只通知一次", 1, tmc.count());
    }

    @Test
    public void nullListenerIsIgnoredAndUnregisterStopsDelivery() {
        bridge.registerTmcListener(null);
        bridge.unregisterTmcListener(tmc);
        bridge.dispatchTmcDirect(new int[]{1});

        assertEquals("解绑后不再收到", 0, tmc.count());
    }

    @Test
    public void constantsMatchTheDocumentedProtocol() {
        assertEquals(13011, AmapBridge.TYPE_TMC);
        assertEquals("EXTRA_TMC_SEGMENT", AmapBridge.EXTRA_TMC_SEGMENT);
        assertEquals(64, AmapBridge.MAX_TMC_SEGMENTS);
    }

    // ---------------------------------------------------------------- 假监听者

    /** 记录每次 TMC 通知的段数与等级序列。 */
    private static final class RecordingTmcListener implements IAmapBridge.TmcListener {
        private final List<int[]> received = new ArrayList<int[]>();
        private int lastSegCount = -1;

        @Override
        public void onTmcUpdate(int segCount, int[] levels) {
            lastSegCount = segCount;
            received.add(levels);
        }

        int count() {
            return received.size();
        }

        int lastSegCount() {
            return lastSegCount;
        }

        int[] lastLevels() {
            return received.isEmpty() ? null : received.get(received.size() - 1);
        }
    }

    /** 记录引导 / 车道回调次数，用来证明 TMC 不串到既有监听者。 */
    private static final class RecordingGuideListener implements IAmapBridge.GuideListener {
        int guideCount;
        int driveWayCount;
        int dayNightCount;

        @Override
        public void onGuideUpdate(String curRoad, String nextRoad, int iconType,
                                  int remainDist, int remainTime) {
            guideCount++;
        }

        @Override
        public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
            driveWayCount++;
        }

        @Override
        public void onDayNightModeChanged(int dayNightMode) {
            dayNightCount++;
        }
    }
}
