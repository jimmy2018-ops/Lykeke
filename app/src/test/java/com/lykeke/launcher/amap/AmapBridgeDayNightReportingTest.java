package com.lykeke.launcher.amap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.DayNightSettings;
import com.lykeke.launcher.daynight.IDayNightController;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;
import com.lykeke.launcher.theme.ThemeApplier;

import org.junit.Test;

import java.lang.reflect.Field;

/**
 *
 * {@code dispatchDayNightDirect} 里那句 {@code controller.onVehicleModeReported(mode)}
 * 整段删掉，重跑 daynight 包下的全部用例——<b>一片全绿</b>。
 * 因为那些用例直接调控制器，压根不经过桥；而缺陷恰恰出在「桥不叫控制器」这一步。
 * 判据是砖、接线是墙，只钉砖不钉墙，缺陷就从中间溜走（与
 *
 * <p><b>怎么在 JVM 上验证一条「广播 → 桥 → 控制器 → 落盘」的链</b>：
 * {@code Bundle} 在 JVM 里是空实现桩，给不出 extras，所以不能在 {@code onReceive}
 * 那一端喂广播。这里从 {@code dispatchDayNightDirect} 这一层喂——它正是
 * {@code AmapBroadcastReceiver#onReceive} 解析完之后调的那个方法，
 * 桥到控制器的那一跳全在它里面，断的也正是它。
 *
 * <p><b>为什么要用反射塞单例</b>：{@code DayNightController.getInstance(Context)}
 * 要真 Context，JVM 上没有。本类把预先造好的控制器塞进那个静态字段，
 * 用完在 finally 里清回去——生产代码不需要为可测性开一个生产接口。
 */
public class AmapBridgeDayNightReportingTest {

    /** 控制器单例字段名（{@code private static volatile DayNightController instance}）。 */
    private static final String INSTANCE_FIELD = "instance";

    /** 用一个纯内存的控制器顶替单例，跑完必须清掉，别污染同 JVM 里别的用例。 */
    private static DayNightController installController(InMemorySharedPreferences prefs,
                                                        long nowMillis) {
        return installController(prefs, nowMillis, -1);
    }

    /**
     * 同上，并预置调度档。
     *
     * @param scheduleMode {@code IDayNightController} 的三档之一；{@code -1} 表示用默认档（时间）
     */
    private static DayNightController installController(InMemorySharedPreferences prefs,
                                                        long nowMillis, int scheduleMode) {
        StorageRepository storage = new StorageRepository(prefs);
        DayNightSettings settings = new DayNightSettings(storage);
        if (scheduleMode != -1) {
            settings.saveScheduleMode(scheduleMode);
        }
        final long fixed = nowMillis;
        DayNightController controller = new DayNightController(null, settings, null,
                CapabilityGate.forTest(19), new DayNightController.TimeSource() {
                    @Override
                    public long nowMillis() {
                        return fixed;
                    }
                });
        setInstance(controller);
        return controller;
    }

    private static void setInstance(DayNightController controller) {
        try {
            Field field = DayNightController.class.getDeclaredField(INSTANCE_FIELD);
            field.setAccessible(true);
            field.set(null, controller);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("无法注入控制器单例：" + e.getClass().getSimpleName());
        }
    }

    private static void clearInstance() {
        setInstance(null);
    }

    /**
     * 核心断言：桥把车机档位交给调度器，档位因此落盘。
     *
     * <p>这就是 {@code EXTRA_STATE 38} 那条广播本该走完的最后一步。
     * 变异（删掉那句 {@code onVehicleModeReported}）会让 {@code lastMode()} 停在 -1。
     */
    @Test
    public void bridgeHandsVehicleModeToControllerForPersistence() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        try {
            installController(prefs, 12 * 60 * 60 * 1000L);
            AmapBridge bridge = new AmapBridge(null);

            bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

            DayNightSettings stored = new DayNightSettings(new StorageRepository(prefs));
            assertEquals("车机档位必须被调度器记住（落盘）",
                    DayNightHelper.MODE_NIGHT, stored.lastMode());
        } finally {
            clearInstance();
        }
    }

    /**
     * 去重之后照样要上报：车机反复重发同一条 38 时界面不重复回调，
     * 但「此刻它仍是车机的结论」这件事每次都要刷新到调度器。
     *
     * <p>这条防的是「把上报挪进去重分支里面」那种写法——第一遍报进去了，
     * 之后每分钟的重发全被吞掉，决定时刻就停在第一次那一刻，
     * 开机时那个时刻看起来已经过期，档位被按墙钟翻掉。
     */
    @Test
    public void repeatedSameModeStillReportedToController() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        try {
            long firstNow = 12 * 60 * 60 * 1000L;
            DayNightController controller = installController(prefs, firstNow);
            AmapBridge bridge = new AmapBridge(null);
            bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

            DayNightSettings stored = new DayNightSettings(new StorageRepository(prefs));
            long firstDecidedAt = stored.modeDecidedAt();
            assertTrue("第一次上报必须记下决定时刻", firstDecidedAt > 0);

            // 半小时后车机重发同一条 38：桥这边界面回调被去重挡住，
            // 但调度器必须重新被叫到，决定时刻要往前走。
            DayNightController later = installController(prefs, firstNow + 30 * 60 * 1000L);
            later.onVehicleModeReported(DayNightHelper.MODE_NIGHT);
            bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

            long secondDecidedAt =
                    new DayNightSettings(new StorageRepository(prefs)).modeDecidedAt();
            assertTrue("重发同一档必须刷新决定时刻，否则开机时它看起来已过期",
                    secondDecidedAt > firstDecidedAt);
            assertEquals("档位本身不变", DayNightHelper.MODE_NIGHT,
                    new DayNightSettings(new StorageRepository(prefs)).lastMode());
        } finally {
            clearInstance();
        }
    }

    /** 界面回调不受影响：桥照旧派发给监听者（既有契约一个字没改）。 */
    @Test
    public void listenerStillReceivesModeAfterReporting() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        try {
            installController(prefs, 12 * 60 * 60 * 1000L);
            AmapBridge bridge = new AmapBridge(null);
            final int[] received = new int[]{-1};
            bridge.registerGuideListener(new RecordingListener(received));

            bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

            assertEquals(DayNightHelper.MODE_NIGHT, received[0]);
            assertEquals(DayNightHelper.MODE_NIGHT, bridge.getCurrentDayNightMode());
        } finally {
            clearInstance();
        }
    }

    /** 脏值不落盘、不改档：{@code -1} 是「没解析出来」，不该被当成日间。 */
    @Test
    public void unsetModeIsNotPersisted() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        try {
            installController(prefs, 12 * 60 * 60 * 1000L);
            AmapBridge bridge = new AmapBridge(null);

            bridge.dispatchDayNightDirect(DayNightHelper.MODE_UNSET);

            DayNightSettings stored = new DayNightSettings(new StorageRepository(prefs));
            assertEquals("未判定不该被写成一档", DayNightHelper.MODE_UNSET, stored.lastMode());
            assertTrue("桥自身也不该记下 -1", bridge.getCurrentDayNightMode() == -1);
        } finally {
            clearInstance();
        }
    }

    /**
     * 没有调度器时桥不许崩。
     *
     * <p>生产上这条真的会发生：{@code AmapBroadcastReceiver} 是 manifest 静态接收器，
     * 它能在进程刚被广播拉起、调度器还没构造出来的时候先跑起来。
     * 那一刻 {@code peekInstance()} 返回 null，桥必须自己扛住，只派发不记忆。
     */
    @Test
    public void missingControllerDoesNotBreakDispatch() {
        clearInstance();
        AmapBridge bridge = new AmapBridge(null);
        final int[] received = new int[]{-1};
        bridge.registerGuideListener(new RecordingListener(received));

        bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

        assertEquals("没有调度器也要照旧派发给界面", DayNightHelper.MODE_NIGHT, received[0]);
    }

    /**
     *
     * <p><b>为什么必须验到桥这一层</b>：控制器拒收只挡住了落盘；改前
     * {@code dispatchDayNightDirect} 无论落盘走没走，都会把 {@code currentDayNightMode}
     * 改掉并派给 {@link IAmapBridge.GuideListener}。用户选了「手动」、界面照旧被一条广播翻档，
     * 手动开关的表现就和没选一样。
     *
     * <p>同时钉住「桥不读调度档」这条分层边界：判据来自控制器返回的布尔值，
     * 本类代码里不许出现 {@code SCHEDULE_*}。
     */
    @Test
    public void manualScheduleDropsReportedModeForListenersToo() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        try {
            installController(prefs, 12 * 60 * 60 * 1000L,
                    IDayNightController.SCHEDULE_MANUAL);
            AmapBridge bridge = new AmapBridge(null);
            final int[] received = new int[]{-1};
            bridge.registerGuideListener(new RecordingListener(received));

            bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

            assertEquals("手动档下界面不许收到这一档", -1, received[0]);
            assertEquals("桥自身也不许记下这一档", -1, bridge.getCurrentDayNightMode());
            assertEquals("落盘也不许动", DayNightHelper.MODE_UNSET,
                    new DayNightSettings(new StorageRepository(prefs)).lastMode());
        } finally {
            clearInstance();
        }
    }

    /**
     * 正对照：时间档下发同一条广播，桥照旧把档推给界面。
     *
     * <p>防的是把收口写成「一律不派发」——那样上面那条会绿，而正常路径全哑。
     */
    @Test
    public void timedScheduleStillDispatchesToListeners() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        try {
            installController(prefs, 12 * 60 * 60 * 1000L,
                    IDayNightController.SCHEDULE_TIMED);
            AmapBridge bridge = new AmapBridge(null);
            final int[] received = new int[]{-1};
            bridge.registerGuideListener(new RecordingListener(received));

            bridge.dispatchDayNightDirect(DayNightHelper.MODE_NIGHT);

            assertEquals("时间档下界面必须收到这一档",
                    DayNightHelper.MODE_NIGHT, received[0]);
            assertEquals(DayNightHelper.MODE_NIGHT, bridge.getCurrentDayNightMode());
            assertEquals(DayNightHelper.MODE_NIGHT,
                    new DayNightSettings(new StorageRepository(prefs)).lastMode());
        } finally {
            clearInstance();
        }
    }

    /** 只关心日夜档的监听者桩；另两个回调归桌面，本类不验。 */
    private static final class RecordingListener implements IAmapBridge.GuideListener {
        private final int[] sink;

        RecordingListener(int[] sink) {
            this.sink = sink;
        }

        @Override
        public void onGuideUpdate(String curRoad, String nextRoad, int iconType,
                                  int remainDist, int remainTime) {
        }

        @Override
        public void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus) {
        }

        @Override
        public void onDayNightModeChanged(int dayNightMode) {
            sink[0] = dayNightMode;
        }
    }
}
