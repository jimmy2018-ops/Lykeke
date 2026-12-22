package com.lykeke.launcher.daynight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 *
 * <p><b>它守的是哪个缺陷（实测现场）</b>：发
 * {@code AUTONAVI_STANDARD_BROADCAST_SEND --ei KEY_TYPE 10019 --ei EXTRA_STATE 38}
 * 之后，桌面确实变成夜间白字，页面的日夜回调也确实跑到了
 * （{@code AmapBridge} 的动态接收器那条路），但 {@code daynight_last_mode} 一动不动。
 * 随后 {@code am force-stop} 再冷启动、不补发广播——界面按墙钟算回了白天的档，
 * 而车机其实还是夜间。车机每次熄火都断电，用户看到的就是「刚才明明是夜间，重开又变白天」。
 *
 * <p><b>根因不是「忘了写盘」，是档位没有单一入口</b>：{@code AmapBridge} 把结果派发给
 * {@code GuideListener} 就结束了，调度器根本不知道车机报过档。所以修法是把广播接进
 * {@link DayNightController#onVehicleModeReported(int)}，落盘与派发都归
 * {@code commitMode} 一处。本类钉的就是那条入口链。
 *
 * <p><b>为什么还要验「跨过切换点会失效」</b>：让广播档永远覆盖时间档是另一种错——
 * 车机夜间档在早上 6 点不会自己变日间，界面就会整天停在夜间。判定表见
 */
public class DayNightVehicleReportTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DayNightSettings settings;
    private RecordingListener listener;
    private DayNightApplier lastApplier;
    private long nowMillis;

    /** 记录全部回调，断言次数与顺序。 */
    private static final class RecordingListener implements IDayNightController.Listener {
        final List<Integer> modes = new ArrayList<Integer>();

        @Override
        public void onModeChanged(int newMode) {
            modes.add(newMode);
        }

        @Override
        public void onError(String reason) {
        }
    }

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        settings = new DayNightSettings(storage);
        listener = new RecordingListener();
        // 默认 06:00~18:00 的窗口；12:00 在日间段里，20:00 在夜间段里。
        nowMillis = at(12, 0);
    }

    private DayNightController controller() {
        // 显式给一个应用端：下面「手动档拒收」那组要直接看它记下的档有没有被动过
        // （{@code applier} 的应用态就是界面拿到的档）。不给的话控制器会自建一个，
        // 测试就抓不到那个对象。
        lastApplier = new DayNightApplier(null);
        return new DayNightController(null, settings, lastApplier,
                CapabilityGate.forTest(19), new DayNightController.TimeSource() {
                    @Override
                    public long nowMillis() {
                        return nowMillis;
                    }
                });
    }

    private static long at(int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static long plusMinutes(long base, int minutes) {
        return base + minutes * 60L * 1000L;
    }

    // ---------------- 缺陷本身：广播档要落盘 ----------------

    /**
     * 核心断言：车机报夜间，落盘立刻是 1，界面也立刻收到 1。
     *
     * <p>这就是 {@code EXTRA_STATE 38} 那条广播要走完的全程。改前它只走到「界面收到」。
     */
    @Test
    public void vehicleReportPersistsAndNotifies() {
        DayNightController c = controller();
        c.start(listener);

        c.onVehicleModeReported(DayNightHelper.MODE_NIGHT);

        assertEquals("车机报夜间，落盘必须是夜间", DayNightHelper.MODE_NIGHT, settings.lastMode());
        assertEquals(DayNightHelper.MODE_NIGHT, c.currentMode());
        assertEquals(DayNightHelper.MODE_NIGHT,
                (int) listener.modes.get(listener.modes.size() - 1));
    }

    /** 脏值不许改现状：广播里出现 7 或 -1 时，档位与落盘都不能被动过。 */
    @Test
    public void illegalVehicleReportIsIgnored() {
        DayNightController c = controller();
        c.start(listener);
        int beforeCount = listener.modes.size();

        c.onVehicleModeReported(7);
        c.onVehicleModeReported(DayNightHelper.MODE_UNSET);

        assertEquals(DayNightHelper.MODE_DAY, settings.lastMode());
        assertEquals(beforeCount, listener.modes.size());
    }

    /** 同一档重发不重复回调，但「决定时刻」照样刷新（开机判定要靠它）。 */
    @Test
    public void repeatedSameReportDoesNotSpamButRefreshesDecisionTime() {
        DayNightController c = controller();
        c.start(listener);
        c.onVehicleModeReported(DayNightHelper.MODE_NIGHT);
        long firstDecidedAt = settings.modeDecidedAt();

        nowMillis = plusMinutes(nowMillis, 30);
        int beforeCount = listener.modes.size();
        c.onVehicleModeReported(DayNightHelper.MODE_NIGHT);

        assertEquals("同一档重发不该再回调一次", beforeCount, listener.modes.size());
        assertTrue("决定时刻必须被这一次重发刷新",
                settings.modeDecidedAt() > firstDecidedAt);
    }


    /**
     * 优先级 <b>手动 &gt; 车机广播 &gt; 整点调度</b>：手动档下一条广播不许动任何东西。
     *
     * <p><b>这条守的缺口</b>：改前 {@code onVehicleModeReported} 只管调 {@code commitMode}，
     * 压根不问调度档；于是用户刚在设置页选了「手动」（{@code SCHEDULE_MANUAL}），
     * 车机一条 38 就把 {@code daynight_last_mode} 改写成夜间——手动开关等于不存在。
     * 契约里写得很清楚（{@code IDayNightController.java:12}：「手动：只认
     * {@code setManualMode(int)}」），代码没照它做，也没有任何用例覆盖「手动档 + 广播」。
     *
     * <p>三件事一起验，少一件就是只修了一半：
     * <ol>
     *   <li>落盘不动；</li>
     *   <li>应用端记下的档不动（＝界面拿到的档没变）；</li>
     *   <li>注册的监听者一次回调都没收到。</li>
     * </ol>
     */
    @Test
    public void manualScheduleIgnoresVehicleReport() {
        settings.saveScheduleMode(IDayNightController.SCHEDULE_MANUAL);
        settings.saveLastMode(DayNightHelper.MODE_DAY);

        DayNightController c = controller();
        c.start(listener);
        long decidedAtBefore = settings.modeDecidedAt();
        int callbacksBefore = listener.modes.size();

        // 车机报夜间——手动档下这条整条忽略
        c.onVehicleModeReported(DayNightHelper.MODE_NIGHT);

        assertEquals("手动档下广播不许改落盘的档",
                DayNightHelper.MODE_DAY, settings.lastMode());
        assertEquals("手动档下广播不许改应用端的档",
                DayNightHelper.MODE_DAY, lastApplier.appliedMode());
        assertEquals("手动档下广播不许派发给界面",
                callbacksBefore, listener.modes.size());
        assertEquals(DayNightHelper.MODE_DAY, c.currentMode());
        assertEquals("连决定时刻都不该被刷新",
                decidedAtBefore, settings.modeDecidedAt());
    }

    /**
     * 正对照：同一句话在时间档下必须仍然成立（防止收口被写成「一律忽略」）。
     *
     * <p>时间档（默认）下发同一条广播，落盘、应用端、界面三处都要跟着变——
     */
    @Test
    public void timedScheduleStillAcceptsTheSameReport() {
        settings.saveLastMode(DayNightHelper.MODE_DAY);

        DayNightController c = controller();
        c.start(listener);
        int callbacksBefore = listener.modes.size();

        c.onVehicleModeReported(DayNightHelper.MODE_NIGHT);

        assertEquals("时间档必须仍然采纳广播", DayNightHelper.MODE_NIGHT, settings.lastMode());
        assertEquals(DayNightHelper.MODE_NIGHT, lastApplier.appliedMode());
        assertEquals("时间档下界面要收到这一档",
                callbacksBefore + 1, listener.modes.size());
        assertEquals(DayNightHelper.MODE_NIGHT,
                (int) listener.modes.get(listener.modes.size() - 1));
    }

    // ---------------- 熬过熄火重启 ----------------

    /**
     * 缺陷的第二幕：广播切到夜间、进程被杀、再拉起、不补发广播。
     *
     * <p>这里用「同一份闪存、新的控制器实例」模拟冷启动——{@code new DayNightController}
     * 正是冷启动时 {@code getInstance} 干的事，随后的 {@code start()} 是桌面
     * {@code DayNightHost.attach} 在首帧之后走的那一步（{@code LauncherActivity} 的生产路径）。
     *
     * <p><b>必须走 {@code start()}</b>：光看构造出的缓存值验不出这条缺陷——
     * 构造器本来就会把落盘值读进缓存，缓存值对不对只取决于「广播有没有落盘」。
     * 真正要钉的是「读完缓存之后按调度重算时，会不会把刚从广播来的档翻掉」。
     */
    @Test
    public void vehicleModeSurvivesProcessRestart() {
        DayNightController before = controller();
        before.start(listener);
        before.onVehicleModeReported(DayNightHelper.MODE_NIGHT);
        before.stop();

        // 冷启动：墙钟仍是同一段（12:00 之后没多久），车机那一档还没变。
        nowMillis = plusMinutes(nowMillis, 10);
        DayNightController after = controller();
        after.start(listener);

        assertEquals("熄火重启后必须仍停在车机报的夜间档",
                DayNightHelper.MODE_NIGHT, after.currentMode());
    }

    /**
     * 反过来同样成立：车机在夜里报日间（车灯打开、进隧道、车机自己判白天），
     * 重启后也得是日间，不能被墙钟算回夜间。
     *
     * <p>实测正是这一幕：22:15 发 {@code EXTRA_STATE 37}，桌面变日间；重启后回到夜间。
     */
    @Test
    public void dayReportAtNightSurvivesRestart() {
        nowMillis = at(22, 0);
        DayNightController before = controller();
        before.start(listener);
        before.onVehicleModeReported(DayNightHelper.MODE_DAY);
        before.stop();

        nowMillis = plusMinutes(nowMillis, 10);
        DayNightController after = controller();
        after.start(listener);

        assertEquals(DayNightHelper.MODE_DAY, after.currentMode());
    }

    /**
     * 停机时间长到跨过了切换点：那一次决定作废，退回按墙钟算。
     *
     * <p>这是与整点调度不打架的那一条：夜间 20:00 报的档，到了次日 07:00 冷启动
     * 必须是日间——车机自己也在 06:00 翻过档了。
     */
    @Test
    public void staleDecisionLosesToScheduleAfterCrossingBoundary() {
        nowMillis = at(20, 0);
        DayNightController before = controller();
        before.start(listener);
        before.onVehicleModeReported(DayNightHelper.MODE_DAY);
        before.stop();

        // 次日 07:00：中间跨过了 06:00 那个切换点。
        nowMillis = at(7, 0);
        DayNightController after = controller();
        after.start(listener);

        assertEquals("跨过切换点的旧决定必须失效，按墙钟算成日间",
                DayNightHelper.MODE_DAY, after.currentMode());
    }

    /** 没跨过切换点的那一侧：夜间 20:00 报的档，21:00 冷启动仍是它。 */
    @Test
    public void freshDecisionWinsWithinSameSegment() {
        nowMillis = at(20, 0);
        DayNightController before = controller();
        before.start(listener);
        before.onVehicleModeReported(DayNightHelper.MODE_DAY);
        before.stop();

        nowMillis = at(21, 0);
        DayNightController after = controller();
        after.start(listener);
        assertEquals(DayNightHelper.MODE_DAY, after.currentMode());
    }

    // ---------------- 与整点调度不打架 ----------------

    /**
     * 闹钟到点必须按时间翻档，哪怕车机刚报过相反的档。
     *
     * <p>这条是「整点调度的既有逻辑不许被打架」的正面表述：18:00 一到就是夜间，
     * 三分钟前车机报日间也不影响。
     */
    @Test
    public void alarmOverridesStaleVehicleReport() {
        nowMillis = at(17, 57);
        DayNightController c = controller();
        c.start(listener);
        c.onVehicleModeReported(DayNightHelper.MODE_DAY);

        // 18:00 到点，闹钟响。
        nowMillis = at(18, 0);
        c.onAlarmFired();

        assertEquals("到点就该翻成夜间", DayNightHelper.MODE_NIGHT, c.currentMode());
        assertEquals(DayNightHelper.MODE_NIGHT, settings.lastMode());
    }

    /** 闹钟翻过档之后，那个新决定同样留在本段内，再冷启动一次仍是它。 */
    @Test
    public void alarmDecisionAlsoSurvivesRestart() {
        nowMillis = at(17, 57);
        DayNightController c = controller();
        c.start(listener);

        nowMillis = at(18, 0);
        c.onAlarmFired();
        c.stop();

        nowMillis = at(19, 0);
        assertEquals(DayNightHelper.MODE_NIGHT, controller().currentMode());
    }

    /**
     * 老版本升级上来：只有 {@code daynight_last_mode}、没有决定时刻。
     *
     * <p>这种包必须照旧按墙钟算，不能被一个来历不明的旧值钉住。
     */
    @Test
    public void legacyStoredModeWithoutTimestampFallsBackToClock() {
        settings.saveLastMode(DayNightHelper.MODE_NIGHT);
        assertEquals(0, settings.modeDecidedAt());

        nowMillis = at(12, 0);
        DayNightController c = controller();
        // 构造器把落盘值先读进缓存（老口径），所以这里必须显式重算一次——
        // 生产上这一步由 start() 的 refreshMode 完成。
        c.start(listener);

        assertEquals("没有决定时刻的旧值不能覆盖墙钟",
                DayNightHelper.MODE_DAY, c.currentMode());
    }

    /** 两个 key 必须真的分开落盘：档位变了、时刻也要变，不能只写其中一个。 */
    @Test
    public void decisionTimestampIsWrittenWithMode() {
        DayNightController c = controller();
        c.start(listener);
        int before = prefs.getCommitCount();

        c.onVehicleModeReported(DayNightHelper.MODE_NIGHT);

        assertTrue("落盘至少发生了", prefs.getCommitCount() > before);
        assertTrue("决定时刻必须落盘", settings.modeDecidedAt() > 0);
    }

    // ---------------- 窗口辅助方法（新判据的算术底座） ----------------

    /** {@code previousSwitchAt} 与 {@code nextSwitchAt} 必须严格互补，把当前时刻夹在中间。 */
    @Test
    public void previousAndNextSwitchBracketNow() {
        DayNightController c = controller();
        long now = at(12, 30);

        long prev = DayNightWindow.from(settings).previousSwitchAt(now);
        long next = c.nextSwitchAt(now);

        assertTrue("上一个切换点必须严格在过去", prev < now);
        assertTrue("下一个切换点必须严格在未来", next > now);
        assertEquals("12:30 之前最近的是 06:00 日间起点", at(6, 0), prev);
        assertEquals("12:30 之后最近的是 18:00 夜间起点", at(18, 0), next);
    }

    /** 跨零点窗口下也要互补：20:00 起日间、08:00 起夜间，22:00 的上一段起点是 20:00。 */
    @Test
    public void previousSwitchHandlesWrappedWindow() {
        settings.saveSwitchTime(20, 0, 8, 0);
        DayNightWindow window = DayNightWindow.from(settings);

        assertEquals(at(20, 0), window.previousSwitchAt(at(22, 0)));
        assertEquals(at(8, 0), window.previousSwitchAt(at(9, 0)));
        // 03:00 落在「20:00 起日间」的窗口里，最近一次切换是前一天 20:00
        long prev = window.previousSwitchAt(at(3, 0));
        assertTrue("跨零点窗口里上一段起点必须在过去", prev < at(3, 0));
        assertEquals(at(8, 0), window.previousSwitchAt(at(8, 30)));
    }

    /** 边界上不能返回自己：正好在切换点那一刻，上一段起点应是上一次的那个。 */
    @Test
    public void previousSwitchIsStrictlyPast() {
        DayNightWindow window = DayNightWindow.from(settings);
        long atBoundary = at(18, 0);

        long prev = window.previousSwitchAt(atBoundary);
        assertNotEquals("切换点那一刻不能把自己当上一段起点", atBoundary, prev);
        assertEquals(at(6, 0), prev);
    }
}
