package com.lykeke.launcher.camera360;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 *
 * <p>两个判定函数是「谁触发」的唯一真相来源，界面与广播入口都只是把信号喂进来。
 * 因此这里把真值表铺满：5 个档位（含未知档与 null）× 4 个开关的关键组合，
 * 加上雷达与延时档的往返 / 越界。
 *
 * <p><b>不 new 控制器</b>：{@code actionForGear} / {@code actionForRadar} 是纯静态函数，
 * 不碰 Context / Handler / SharedPreferences，{@code android.jar} 桩足够。
 */
public class Camera360TriggerTest {

    private static final int NONE = ICamera360Controller.ACTION_NONE;
    private static final int OPEN = ICamera360Controller.ACTION_OPEN;
    private static final int CLOSE = ICamera360Controller.ACTION_CLOSE;

    /** 出厂默认：只有 R 档开。 */
    private static ICamera360Settings.Camera360Config config(boolean r, boolean d,
                                                            boolean np, boolean radar) {
        return new ICamera360Settings.Camera360Config(r, d, np, radar, 300);
    }

    // ---------------- 1. R 档（既有行为） ----------------

    @Test
    public void reverseOpensOnlyWhenTheLegacySwitchIsOn() {
        assertEquals(OPEN, Camera360Controller.actionForGear("R", config(true, false, false, false)));
        assertEquals(NONE, Camera360Controller.actionForGear("R", config(false, false, false, false)));
    }

    @Test
    public void reverseIgnoresTheOtherThreeSwitches() {
        // 只有 D / N·P / 雷达开关开着时，R 档不该开——那三个开关各自只管自己那一路
        assertEquals(NONE, Camera360Controller.actionForGear("R", config(false, true, true, true)));
    }

    // ---------------- 2. D 档 ----------------

    @Test
    public void driveOpensOnlyWhenOpenOnDIsOn() {
        assertEquals(OPEN, Camera360Controller.actionForGear("D", config(false, true, false, false)));
        assertEquals(NONE, Camera360Controller.actionForGear("D", config(true, false, false, false)));
    }

    @Test
    public void driveNeverClosesEvenWhenCloseOnNpIsOn() {
        assertEquals(NONE, Camera360Controller.actionForGear("D", config(false, false, true, false)));
    }

    // ---------------- 3. N / P 档 ----------------

    @Test
    public void neutralAndParkCloseOnlyWhenCloseOnNpIsOn() {
        assertEquals(CLOSE, Camera360Controller.actionForGear("N", config(true, true, true, true)));
        assertEquals(CLOSE, Camera360Controller.actionForGear("P", config(true, true, true, true)));
        assertEquals(NONE, Camera360Controller.actionForGear("N", config(true, true, false, true)));
        assertEquals(NONE, Camera360Controller.actionForGear("P", config(true, true, false, true)));
    }

    // ---------------- 4. 未知档 / null / 大小写 ----------------

    @Test
    public void unknownGearNeverActs() {
        ICamera360Settings.Camera360Config all = config(true, true, true, true);
        assertEquals(NONE, Camera360Controller.actionForGear("S", all));
        assertEquals(NONE, Camera360Controller.actionForGear("", all));
        assertEquals(NONE, Camera360Controller.actionForGear("M1", all));
    }

    @Test
    public void nullGearNeverActs() {
        assertEquals(NONE, Camera360Controller.actionForGear(null, config(true, true, true, true)));
    }

    @Test
    public void nullConfigNeverActs() {
        assertEquals(NONE, Camera360Controller.actionForGear("R", null));
        assertEquals(NONE, Camera360Controller.actionForRadar(null));
    }

    @Test
    public void gearIsCaseAndWhitespaceInsensitive() {
        ICamera360Settings.Camera360Config r = config(true, false, false, false);
        assertEquals(OPEN, Camera360Controller.actionForGear("r", r));
        assertEquals(OPEN, Camera360Controller.actionForGear(" R ", r));
    }

    // ---------------- 5. 雷达 ----------------

    @Test
    public void radarOpensOnlyWhenOpenOnRadarIsOn() {
        assertEquals(OPEN, Camera360Controller.actionForRadar(config(false, false, false, true)));
        assertEquals(NONE, Camera360Controller.actionForRadar(config(true, true, true, false)));
    }

    // ---------------- 6. 组合覆盖 ----------------

    @Test
    public void fullTruthTableForTheFiveGearsHolds() {
        boolean[] values = {false, true};
        for (boolean r : values) {
            for (boolean d : values) {
                for (boolean np : values) {
                    for (boolean radar : values) {
                        ICamera360Settings.Camera360Config c = config(r, d, np, radar);
                        assertEquals("R 档判定随 autoTriggerEnabled 走",
                                r ? OPEN : NONE, Camera360Controller.actionForGear("R", c));
                        assertEquals("D 档判定随 openOnD 走",
                                d ? OPEN : NONE, Camera360Controller.actionForGear("D", c));
                        assertEquals("N 档判定随 closeOnNp 走",
                                np ? CLOSE : NONE, Camera360Controller.actionForGear("N", c));
                        assertEquals("P 档判定随 closeOnNp 走",
                                np ? CLOSE : NONE, Camera360Controller.actionForGear("P", c));
                        assertEquals("雷达判定随 openOnRadar 走",
                                radar ? OPEN : NONE, Camera360Controller.actionForRadar(c));
                    }
                }
            }
        }
    }

    // ---------------- 7. 延时档往返与越界 ----------------

    @Test
    public void delayValuesAreTheFourDocumentedSteps() {
        assertEquals(4, ICamera360Settings.TriggerDelay.VALUES_MS.length);
        assertEquals(0, ICamera360Settings.TriggerDelay.VALUES_MS[0]);
        assertEquals(300, ICamera360Settings.TriggerDelay.VALUES_MS[1]);
        assertEquals(800, ICamera360Settings.TriggerDelay.VALUES_MS[2]);
        assertEquals(1500, ICamera360Settings.TriggerDelay.VALUES_MS[3]);
    }

    @Test
    public void delayIndexAndValueRoundTrip() {
        for (int i = 0; i < ICamera360Settings.TriggerDelay.VALUES_MS.length; i++) {
            int ms = ICamera360Settings.TriggerDelay.valueAt(i);
            assertEquals("第 " + i + " 档往返必须回到同一档",
                    i, ICamera360Settings.TriggerDelay.indexOf(ms));
        }
    }

    @Test
    public void unknownDelaySnapsToTheNearestStep() {
        assertEquals(0, ICamera360Settings.TriggerDelay.indexOf(-500));
        assertEquals(0, ICamera360Settings.TriggerDelay.indexOf(0));
        assertEquals(0, ICamera360Settings.TriggerDelay.indexOf(100));
        assertEquals(1, ICamera360Settings.TriggerDelay.indexOf(200));
        assertEquals(1, ICamera360Settings.TriggerDelay.indexOf(300));
        assertEquals(1, ICamera360Settings.TriggerDelay.indexOf(400));
        assertEquals(2, ICamera360Settings.TriggerDelay.indexOf(700));
        assertEquals(3, ICamera360Settings.TriggerDelay.indexOf(9999));
    }

    @Test
    public void delayValueClampsOutOfRangeIndexes() {
        assertEquals(0, ICamera360Settings.TriggerDelay.valueAt(-1));
        assertEquals(1500, ICamera360Settings.TriggerDelay.valueAt(4));
        assertEquals(1500, ICamera360Settings.TriggerDelay.valueAt(99));
        assertEquals(0, ICamera360Settings.TriggerDelay.clampIndex(-7));
        assertEquals(3, ICamera360Settings.TriggerDelay.clampIndex(7));
        assertEquals(2, ICamera360Settings.TriggerDelay.clampIndex(2));
    }

    // ---------------- 8. 动作常量 ----------------

    @Test
    public void actionConstantsAreDistinct() {
        assertEquals(0, NONE);
        assertEquals(1, OPEN);
        assertEquals(2, CLOSE);
    }

    // ---------------- 9. 配置快照默认出口 ----------------

    @Test
    public void canOpenAnyWayReflectsTheThreeOpenSources() {
        assertEquals(false, config(false, false, false, false).canOpenAnyWay());
        assertEquals(true, config(true, false, false, false).canOpenAnyWay());
        assertEquals(true, config(false, true, false, false).canOpenAnyWay());
        assertEquals(true, config(false, false, false, true).canOpenAnyWay());
        // 只有关闭开关打开时不算「能打开」
        assertEquals(false, config(false, false, true, false).canOpenAnyWay());
    }
}
