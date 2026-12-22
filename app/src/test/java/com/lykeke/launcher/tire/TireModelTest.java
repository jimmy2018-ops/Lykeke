package com.lykeke.launcher.tire;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardStateMapper;

import org.junit.Test;

/**
 * 胎压状态机与阈值单测（纯 JVM，不碰 Android）。
 *
 * <p>覆盖：分级结果、离线判定（NaN / 0 / 数组缺位）、时间戳、连接态、降级演示态、
 * 监听者的增删与快照隔离、自定义阈值的生效与回退。
 */
public class TireModelTest {

    private static final float EPS = 0.001f;

    // ---------------- 初始态 ----------------

    @Test
    public void freshModelIsAllOfflineWithNoReading() {
        TireModel model = new TireModel();

        assertEquals(0L, model.lastUpdate());
        assertFalse(model.isConnected());
        assertAllOffline(model);
    }

    // ---------------- 分级 ----------------

    @Test
    public void readingsAreClassifiedPerWheel() {
        TireModel model = new TireModel();
        model.applyReadings(new float[]{2.4f, 1.9f, 1.7f, 2.9f}, 1000L);

        assertArrayEquals(new int[]{
                CardStateMapper.TIRE_NORMAL,
                CardStateMapper.TIRE_WARN,
                CardStateMapper.TIRE_DANGER,
                CardStateMapper.TIRE_WARN
        }, model.levels());
        assertEquals(1000L, model.lastUpdate());
        assertEquals(CardStateMapper.TIRE_DANGER, model.summaryLevel());
    }

    @Test
    public void summaryOfAllNormalIsNormal() {
        TireModel model = new TireModel();
        model.applyReadings(new float[]{2.4f, 2.5f, 2.2f, 2.3f}, 10L);

        assertEquals(CardStateMapper.TIRE_NORMAL, model.summaryLevel());
    }

    @Test
    public void readbackIsSnapshotNotInternalArray() {
        TireModel model = new TireModel();
        model.applyReadings(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, 1L);

        float[] snapshot = model.pressures();
        snapshot[0] = 0.1f;

        assertEquals(2.4f, model.pressures()[0], EPS);
    }

    // ---------------- 离线判定 ----------------

    @Test
    public void invalidReadingsBecomeOfflineAndNaNNeverZero() {
        TireModel model = new TireModel();
        model.applyReadings(new float[]{Float.NaN, 0f, -1f, 3.5f}, 5L);

        assertArrayEquals(new int[]{
                CardStateMapper.TIRE_OFFLINE,
                CardStateMapper.TIRE_OFFLINE,
                CardStateMapper.TIRE_OFFLINE,
                CardStateMapper.TIRE_DANGER
        }, model.levels());
        assertTrue(Float.isNaN(model.pressures()[0]));
        assertTrue(Float.isNaN(model.pressures()[1]));
        assertTrue(Float.isNaN(model.pressures()[2]));
        assertEquals(3.5f, model.pressures()[3], EPS);
    }

    @Test
    public void nullAndShortArraysDoNotThrowAndFillOffline() {
        TireModel model = new TireModel();
        model.applyReadings(null, 7L);
        assertAllOffline(model);

        model.applyReadings(new float[]{2.4f}, 8L);
        assertEquals(CardStateMapper.TIRE_NORMAL, model.levels()[0]);
        assertEquals(CardStateMapper.TIRE_OFFLINE, model.levels()[1]);
        assertEquals(CardStateMapper.TIRE_OFFLINE, model.levels()[3]);
    }

    // ---------------- 连接态与降级 ----------------

    @Test
    public void connectionFlagNotifiesOnlyOnChange() {
        TireModel model = new TireModel();
        RecordingListener listener = new RecordingListener();
        model.addListener(listener);

        model.setConnected(true);
        model.setConnected(true);
        model.setConnected(false);

        assertEquals(2, listener.count);
        assertFalse(model.isConnected());
    }

    @Test
    public void demoStateClearsReadingsAndKeepsLastUpdate() {
        TireModel model = new TireModel();
        model.applyReadings(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, 42L);
        model.setConnected(true);

        model.enterDemoState();

        assertAllOffline(model);
        assertFalse(model.isConnected());
        assertEquals("上次读数时刻要留着，界面才能区分「从没读到」与「读到过但断了」",
                42L, model.lastUpdate());
    }

    // ---------------- 监听者 ----------------

    @Test
    public void listenersReceiveSnapshotAndCanBeRemoved() {
        TireModel model = new TireModel();
        RecordingListener listener = new RecordingListener();
        model.addListener(listener);

        model.applyReadings(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, 3L);
        assertEquals(1, listener.count);
        assertEquals(2.4f, listener.lastPressures[0], EPS);

        listener.lastPressures[0] = 9.9f;
        model.removeListener(listener);
        model.applyReadings(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, 4L);

        assertEquals(1, listener.count);
        assertEquals("监听者拿到的是快照，改它不能回写模型", 2.4f, model.pressures()[0], EPS);
    }

    @Test
    public void nullListenerIsIgnored() {
        TireModel model = new TireModel();
        model.addListener(null);
        model.removeListener(null);
        model.applyReadings(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, 1L);

        assertEquals(2.4f, model.pressures()[0], EPS);
    }

    // ---------------- 阈值 ----------------

    @Test
    public void defaultThresholdsComeFromCardStateMapper() {
        TireSettings.Thresholds t = TireSettings.Thresholds.defaults();

        assertEquals(CardStateMapper.TIRE_DANGER_LOW_BAR, t.dangerLowBar, EPS);
        assertEquals(CardStateMapper.TIRE_WARN_LOW_BAR, t.warnLowBar, EPS);
        assertEquals(CardStateMapper.TIRE_NORMAL_HIGH_BAR, t.normalHighBar, EPS);
        assertEquals(CardStateMapper.TIRE_WARN_HIGH_BAR, t.warnHighBar, EPS);
        assertTrue(t.isValid());
        assertEquals(CardStateMapper.TIRE_WARN_HIGH_BAR, new TireModel().thresholds().warnHighBar, EPS);
    }

    @Test
    public void customThresholdsChangeClassification() {
        TireModel strict = new TireModel(new TireSettings.Thresholds(2.0f, 2.2f, 2.6f, 2.8f));
        strict.applyReadings(new float[]{2.1f, 2.7f, 2.05f, 2.5f}, 1L);

        assertArrayEquals(new int[]{
                CardStateMapper.TIRE_WARN,      // 2.1 < 自定义警告下限 2.2
                CardStateMapper.TIRE_WARN,      // 2.7 > 自定义正常上限 2.6
                CardStateMapper.TIRE_WARN,      // 2.05 介于危险下限 2.0 与警告下限 2.2 之间
                CardStateMapper.TIRE_NORMAL
        }, strict.levels());
    }

    @Test
    public void thresholdValidationRejectsDisorderedOrNaN() {
        assertFalse(new TireSettings.Thresholds(2.0f, 1.8f, 2.8f, 3.0f).isValid());
        assertFalse(new TireSettings.Thresholds(0f, 2.0f, 2.8f, 3.0f).isValid());
        assertFalse(new TireSettings.Thresholds(Float.NaN, 2.0f, 2.8f, 3.0f).isValid());
    }

    @Test
    public void thresholdTextRoundTripsAndRejectsGarbage() {
        TireSettings.Thresholds t = new TireSettings.Thresholds(1.8f, 2.0f, 2.8f, 3.0f);

        TireSettings.Thresholds parsed = TireSettings.Thresholds.parse(t.toText());
        assertNotNull(parsed);
        assertEquals(t.dangerLowBar, parsed.dangerLowBar, EPS);
        assertEquals(t.warnHighBar, parsed.warnHighBar, EPS);
        assertNull(TireSettings.Thresholds.parse("1.8,2.0"));
        assertNull(TireSettings.Thresholds.parse("1.8,2.0,2.8,abc"));
        assertNull(TireSettings.Thresholds.parse("2.0,1.8,2.8,3.0"));
        assertNull(TireSettings.Thresholds.parse(null));
    }


    /**
     * 换阈值之后，同一组读数必须按新线重新分档。
     *
     * <p><b>这条守的是「设置页不是摆设」</b>：只把新阈值写进闪存、不推进内存里那份模型，
     * 用户调完阈值要等进程重启才看到分档变化——那正是本轮要修的那类「能存但不生效」。
     */
    @Test
    public void settingThresholdsChangesTheVerdictOfTheSameReading() {
        TireModel model = new TireModel();
        // 2.9 bar：出厂线（正常上限 2.8）判警告
        model.applyReadings(new float[]{2.9f, 2.9f, 2.9f, 2.9f}, 1L);
        assertEquals(CardStateMapper.TIRE_WARN, model.levels()[0]);

        assertTrue("合法阈值必须换得进去",
                model.setThresholds(new TireSettings.Thresholds(2.0f, 2.2f, 3.2f, 3.4f)));
        // 换线本身不重算：那是调用方的事（TireHost#applyThresholds 接着调 applyReadings）
        assertEquals("换线不改已有分级", CardStateMapper.TIRE_WARN, model.levels()[0]);

        model.applyReadings(new float[]{2.9f, 2.9f, 2.9f, 2.9f}, 2L);
        assertEquals("按新线 2.9 <= 3.2，应判正常",
                CardStateMapper.TIRE_NORMAL, model.levels()[0]);
    }

    /** 非法阈值（null / 乱序 / NaN / 非正）整笔丢弃：留着旧阈值继续判，比换成矛盾的一组安全。 */
    @Test
    public void illegalThresholdsAreIgnoredAndKeepThePreviousOnes() {
        TireModel model = new TireModel();
        TireSettings.Thresholds before = model.thresholds();

        assertFalse(model.setThresholds(null));
        assertFalse("乱序必须拒绝",
                model.setThresholds(new TireSettings.Thresholds(2.6f, 2.4f, 2.8f, 3.0f)));
        assertFalse("NaN 必须拒绝",
                model.setThresholds(new TireSettings.Thresholds(Float.NaN, 2.0f, 2.8f, 3.0f)));
        assertFalse("非正必须拒绝",
                model.setThresholds(new TireSettings.Thresholds(0f, 2.0f, 2.8f, 3.0f)));
        assertTrue("被拒绝之后必须还是原来那一份", before == model.thresholds());
    }

    // ---------------- 工具 ----------------

    private static void assertAllOffline(TireModel model) {
        assertArrayEquals("无数据必须四轮全离线", new int[]{
                CardStateMapper.TIRE_OFFLINE,
                CardStateMapper.TIRE_OFFLINE,
                CardStateMapper.TIRE_OFFLINE,
                CardStateMapper.TIRE_OFFLINE
        }, model.levels());
        for (float value : model.pressures()) {
            assertTrue("无读数一律 NaN，不填 0", Float.isNaN(value));
        }
    }

    /** 只记次数与最后一次快照的监听者。 */
    private static final class RecordingListener implements ITireModel.TireListener {
        private int count;
        private float[] lastPressures;

        @Override
        public void onTireChanged(float[] pressures, int[] levels) {
            count++;
            lastPressures = pressures;
        }
    }
}
