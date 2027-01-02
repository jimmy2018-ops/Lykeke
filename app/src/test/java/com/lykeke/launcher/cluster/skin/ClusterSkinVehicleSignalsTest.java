package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.lykeke.launcher.desktop.CardStateMapper;

import org.junit.Test;

/**
 * 皮肤数据层新增的三块纯逻辑：投屏让位判据、车况读数台账、时间分钟对齐。
 *
 * <p>这三块都不需要 Android 运行时：{@link ClusterSkinVehicleSignals} 的排线程口与读秒口都注入了
 * 假实现，所以本类能在纯 JVM 单测里验「读数进了台账、停了就清干净」。
 */
public class ClusterSkinVehicleSignalsTest {

    /** 记账定时器：只记排了几次、延迟多少，由测试按需触发。 */
    private static final class ManualTask implements ClusterSkinVehicleSignals.MainTask {

        int posts;
        long lastDelay;
        Runnable pending;

        @Override
        public void post(Runnable task, long delayMs) {
            posts++;
            lastDelay = delayMs;
            pending = task;
        }

        @Override
        public void cancel(Runnable task) {
            if (pending == task) {
                pending = null;
            }
        }

        void fire() {
            Runnable task = pending;
            if (task != null) {
                task.run();
            }
        }
    }

    /** 固定时钟文本：每次取都返回同一个串，用来验「分钟任务触发时真的重取了」。 */
    private static final class FixedClock implements ClusterSkinVehicleSignals.ClockText {

        String value = "08:05";
        int calls;

        @Override
        public String now() {
            calls++;
            return value;
        }
    }

    private final ManualTask task = new ManualTask();
    private final FixedClock clock = new FixedClock();

    @Test
    public void musicCastingCoversBothShownWindowAndLiveLyricText() {
        assertFalse(ClusterSkinDataBinder.musicCasting(false, ""));
        assertFalse(ClusterSkinDataBinder.musicCasting(false, null));
        assertTrue("歌词窗在屏上就要让位", ClusterSkinDataBinder.musicCasting(true, ""));
        assertTrue("有歌词文本就要让位", ClusterSkinDataBinder.musicCasting(false, "line"));
    }

    @Test
    public void mapCastingHidesTheCenterCarAndNothingElse() {
        assertFalse(ClusterSkinDataBinder.centerCarHidden(false));
        assertTrue(ClusterSkinDataBinder.centerCarHidden(true));

        ClusterSkinState navi = ClusterSkinState.builder().naviCasting(true).build();
        assertFalse(navi.isCenterCarVisible());
        assertTrue("胎压区不受地图投屏影响", navi.isTpmsVisible());

        ClusterSkinState music = ClusterSkinState.builder().musicCasting(true).build();
        assertTrue("中央车不受音乐投屏影响", music.isCenterCarVisible());
        assertFalse(music.isTpmsVisible());
    }

    @Test
    public void signalsLedgerCarriesTiresFuelClockAndConcessionFlags() {
        ClusterSkinSignals ledger = new ClusterSkinSignals();
        ledger.setTires(new float[]{2.4f, 2.5f, 2.3f, Float.NaN},
                new int[]{CardStateMapper.TIRE_NORMAL, CardStateMapper.TIRE_WARN,
                        CardStateMapper.TIRE_DANGER, CardStateMapper.TIRE_OFFLINE});
        ledger.setFuelPercent(63);
        ledger.setPowerKw(ClusterSkinState.POWER_UNKNOWN);
        ledger.setClockText("21:07");
        ledger.setNaviCasting(true);
        ledger.setMusicCasting(false);
        ClusterSkinState state = ledger.build();
        assertEquals(2.4f, state.getTirePressureBar(0), 1e-6f);
        assertEquals(CardStateMapper.TIRE_WARN, state.getTireLevel(1));
        assertEquals("无读数那一轮归未知", -1f, state.getTirePressureBar(3), 1e-6f);
        assertEquals(63, state.getFuelPercent());
        assertFalse("功率仍未知", state.hasPowerKw());
        assertEquals("21:07", state.getClockText());
        assertFalse(state.isCenterCarVisible());
        assertTrue(state.isTpmsVisible());
    }

    @Test
    public void signalsLedgerResetDropsEveryNewField() {
        ClusterSkinSignals ledger = new ClusterSkinSignals();
        ledger.setTires(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, null);
        ledger.setFuelPercent(50);
        ledger.setPowerKw(12);
        ledger.setClockText("09:00");
        ledger.setNaviCasting(true);
        ledger.setMusicCasting(true);
        ledger.setDayMode(false);
        ledger.reset();
        ClusterSkinState state = ledger.build();
        assertEquals(-1f, state.getTirePressureBar(0), 1e-6f);
        assertEquals(CardStateMapper.TIRE_OFFLINE, state.getTireLevel(0));
        assertFalse(state.hasFuel());
        assertFalse(state.hasPowerKw());
        assertEquals("", state.getClockText());
        assertTrue(state.isCenterCarVisible());
        assertTrue(state.isTpmsVisible());
        assertFalse("日夜档由宿主重取，不进 reset", state.isDayMode());
    }

    @Test
    public void tireArraysShorterOrNullDegradeToUnknownInsteadOfThrowing() {
        ClusterSkinSignals ledger = new ClusterSkinSignals();
        ledger.setTires(new float[]{2.4f}, new int[]{CardStateMapper.TIRE_WARN});
        ClusterSkinState state = ledger.build();
        assertEquals(2.4f, state.getTirePressureBar(0), 1e-6f);
        assertEquals(-1f, state.getTirePressureBar(1), 1e-6f);
        assertEquals(CardStateMapper.TIRE_OFFLINE, state.getTireLevel(1));
        ledger.setTires(null, null);
        assertEquals(-1f, ledger.build().getTirePressureBar(0), 1e-6f);
    }

    @Test
    public void vehicleSignalsStartReadsTheClockAndSchedulesTheMinuteTick() {
        ClusterSkinVehicleSignals signals = vehicle(null);
        assertFalse(signals.isRunning());
        signals.start();
        assertTrue(signals.isRunning());
        assertEquals("08:05", signals.clockText());
        assertEquals("起手必须排小时钟任务", 1, task.posts);
        assertTrue("第一跳落在本分钟之内", task.lastDelay > 0L && task.lastDelay <= 60_000L);
        signals.stop();
        assertFalse(signals.isRunning());
        assertNull("stop 之后不许留待发任务", task.pending);
    }

    @Test
    public void minuteTickRereadsTheClockAndReschedulesNextMinute() {
        ClusterSkinVehicleSignals signals = vehicle(null);
        signals.start();
        clock.value = "08:06";
        int before = task.posts;
        task.fire();
        assertEquals("08:06", signals.clockText());
        assertEquals("要在同一个 runnable 上续排下一跳", before + 1, task.posts);
        assertEquals(ClusterSkinVehicleSignals.MINUTE_MS, task.lastDelay);
        signals.stop();
        clock.value = "08:07";
        int afterStop = task.posts;
        signals.stop();
        assertEquals("重复 stop 不再排任务", afterStop, task.posts);
    }

    @Test
    public void stoppedVehicleSignalsGoBackToTheHonestUnknownState() {
        ClusterSkinVehicleSignals noContext = vehicle(null);
        noContext.start();
        noContext.stop();
        assertEquals(-1f, noContext.tireBar(0), 1e-6f);
        assertEquals(CardStateMapper.TIRE_OFFLINE, noContext.tireLevel(0));
        assertEquals(-1, noContext.fuelPercent());
    }

    @Test
    public void delayToNextMinuteIsPureAndNeverZero() {
        assertEquals(60_000L, ClusterSkinVehicleSignals.delayToNextMinute(0L));
        assertEquals(60_000L, ClusterSkinVehicleSignals.delayToNextMinute(60_000L));
        assertEquals(30_000L, ClusterSkinVehicleSignals.delayToNextMinute(30_000L));
        assertEquals(1_000L, ClusterSkinVehicleSignals.delayToNextMinute(59_000L));
        long delay = ClusterSkinVehicleSignals.delayToNextMinute(1_700_000_123_456L);
        assertTrue("落点必须在 1 秒到 1 分钟之间", delay > 0L && delay <= 60_000L);
    }

    private ClusterSkinVehicleSignals vehicle(Context context) {
        return new ClusterSkinVehicleSignals(context, new ClusterSkinVehicleSignals.Listener() {
            @Override
            public void onSignalsChanged() {
                // 纯逻辑测试只验读数，不关心通知次数
            }
        }, clock, task, null);
    }

    @Test
    public void fuelAndPowerUnknownSentinelsStayDistinct() {
        assertEquals(-1, ClusterSkinState.FUEL_UNKNOWN);
        assertEquals(Integer.MIN_VALUE, ClusterSkinState.POWER_UNKNOWN);
        assertEquals(4, ClusterSkinState.TIRE_COUNT);
        assertEquals(-1f, ClusterSkinState.TIRE_UNKNOWN, 1e-6f);
    }
}
