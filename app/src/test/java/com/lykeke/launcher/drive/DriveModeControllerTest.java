package com.lykeke.launcher.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>先交代这一块的「真实现状」</b>（读代码得出，不是猜）：
 * <ul>
 *   <li><b>只有两种状态</b>：开 / 关（{@code DriveModeController.enable()} / {@code disable()}）。
 *       <b>没有</b>「运动 / 经济 / 雪地 / 越野」这类多模式档位——全仓没有对应的枚举或取值域；</li>
 *   <li><b>落盘键</b>：{@link DriveModeController#KEY_DRIVE_MODE} = {@code "drive_mode_enabled"}，
 *       只存一个布尔；</li>
 *   <li><b>互斥 / 合法性校验</b>：没有。开关是单值布尔，不存在「两档同时亮」，
 *       也没有任何前置条件校验（它不调厂商 SDK、不下发车辆总线）。唯一的行为约束是
 *       <b>幂等</b>：已开再开返回 false 且不重复派发；</li>
 *   <li><b>下半页三条告警阈值</b>（超速 / 未关门 / 低电量）走 {@link DriveWarnSettings}，
 *       各自一个落盘键，见 {@code DriveWarnSettingsTest}。</li>
 * </ul>
 * 因此本文件测的是「单布尔开关 + 落盘键 + 幂等 + 监听」，而不是虚构的模式切换。
 */
public class DriveModeControllerTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DriveModeController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new DriveModeController(storage);
    }

    // ---------------- 一、有几种模式：只有开 / 关 ----------------

    /**
     * 出厂态是「关」。
     *
     * <p>这一条同时钉住「没有多模式」：控制器对外只有 {@code enable()} / {@code disable()}
     * 两个写入口，读回来只有 {@code boolean}。若将来加档位，本类与
     * {@code DriveModePageView} 都会编译不过，不会静默错。
     */
    @Test
    public void freshControllerIsOff() {
        assertEquals(0, prefs.getCommitCount());
        assertFalse(readEnabled(storage));
    }

    @Test
    public void enableTurnsItOnAndDisableTurnsItOff() {
        assertTrue("从关到开是一次真变化", controller.enable());
        assertTrue(readEnabled(storage));

        assertTrue("从开到关也是一次真变化", controller.disable());
        assertFalse(readEnabled(storage));
    }

    // ---------------- 二、落盘键：drive_mode_enabled ----------------

    /**
     * 落盘键的字面值是契约的一部分：{@code CustomKeyManager} 直接按这个键读当前态
     * （见 {@code driveModeStateOf}），键一改名，方向盘按键的切换就会永远判成「关」。
     */
    @Test
    public void storageKeyIsTheDocumentedOne() {
        assertEquals("drive_mode_enabled", DriveModeController.KEY_DRIVE_MODE);
    }

    /** 切换后必须立刻同步落盘：老车机熄火即断电。 */
    @Test
    public void enableIsPersistedImmediately() {
        controller.enable();
        assertEquals("写一次盘（StorageRepository 内部 commit）", 1, prefs.getCommitCount());
        assertTrue("直接读落盘值", prefs.getBoolean(DriveModeController.KEY_DRIVE_MODE, false));

        controller.disable();
        assertEquals(2, prefs.getCommitCount());
        assertFalse(prefs.getBoolean(DriveModeController.KEY_DRIVE_MODE, false));
    }

    /** 重建控制器（模拟重启）后状态要从盘上读回来。 */
    @Test
    public void stateSurvivesRestart() {
        controller.enable();

        DriveModeController reloaded = new DriveModeController(new StorageRepository(prefs));
        assertTrue("熄火断电后重开仍是开的", readEnabled(new StorageRepository(prefs)));

        reloaded.disable();
        assertFalse(readEnabled(new StorageRepository(prefs)));
    }

    // ---------------- 三、有无互斥 / 合法性校验：只有幂等 ----------------

    /**
     * <b>幂等</b>：已开再开返回 false，且<b>不再写盘、不再派发</b>。
     *
     * <p>这是本类唯一的「合法性」约束：它防的不是进非法状态（单布尔进不去），
     * 而是重复写盘与重复广播——老车机上一次多余的 commit 就是一次可见的卡顿。
     */
    @Test
    public void repeatedEnableIsIdempotentAndSkipsBothDiskAndListeners() {
        controller.enable();
        int commits = prefs.getCommitCount();
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        int afterAdd = listener.states.size();

        assertFalse("已开再开不算变化", controller.enable());
        assertEquals("不许重复写盘", commits, prefs.getCommitCount());
        assertEquals("不许重复派发", afterAdd, listener.states.size());
    }

    @Test
    public void repeatedDisableIsIdempotent() {
        controller.disable();
        assertFalse("本来就是关的，再关不算变化", controller.disable());
        assertEquals("一次盘都不该写", 0, prefs.getCommitCount());
    }

    /**
     * 没有互斥对象：开 / 关是同一个值的两面，不存在「两个档同时亮」。
     * 这条用「关之前必须先是开的」来表达——任何时刻读回来的只可能是其中一个值。
     */
    @Test
    public void thereIsNoSecondFlagToConflictWith() {
        controller.enable();
        assertTrue(readEnabled(storage));
        // 落盘串里只有这一个与驾驶模式相关的键
        boolean anyOtherDriveKey = false;
        for (String key : prefs.getAll().keySet()) {
            if (key.toLowerCase(java.util.Locale.ROOT).contains("drive")
                    && !DriveModeController.KEY_DRIVE_MODE.equals(key)) {
                anyOtherDriveKey = true;
            }
        }
        assertFalse("除 drive_mode_enabled 外不该有第二个驾驶模式键", anyOtherDriveKey);
    }

    // ---------------- 四、监听 ----------------

    @Test
    public void newListenerGetsCurrentStateImmediately() {
        controller.enable();
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);

        assertEquals("注册即回调", 1, listener.states.size());
        assertTrue(listener.states.get(0));
    }

    @Test
    public void listenerReceivesEveryRealChange() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        controller.enable();
        controller.disable();

        assertEquals("注册时 1 次 + 两次真变化", 3, listener.states.size());
        assertEquals(Boolean.TRUE, listener.states.get(1));
        assertEquals(Boolean.FALSE, listener.states.get(2));
    }

    @Test
    public void removedListenerStopsReceiving() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        controller.removeListener(listener);
        controller.enable();

        assertEquals(1, listener.states.size());
    }

    @Test
    public void nullListenerAndNullRemoveAreIgnored() {
        controller.addListener(null);
        controller.removeListener(null);
        controller.enable();
        assertTrue(readEnabled(storage));
    }

    /**
     * 同一个监听注册两次：<b>列表里只留一份</b>，但每次 {@code addListener} 都会立刻
     * 回调一次当前态（那一次是「注册即拿到当前值」，逐次调用各算一次）。
     *
     * <p>所以要防的是<b>后续变化</b>被派发两遍——那会让界面每次开关驾驶模式都重画两次。
     * 这条用「注册两次 + 一次真变化」的派发次数表达：
     * 2 次即时回调 + 1 次变化 = 3；若列表里存了两份，最后一条会变成 4。
     */
    @Test
    public void duplicateListenerIsStoredOnceSoLaterChangesFireOnce() {
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        controller.addListener(listener);
        controller.enable();

        assertEquals("两次注册各一次即时回调，变化只派发一遍", 3, listener.states.size());
    }

    // ---------------- 五、无存储时的降级 ----------------

    /**
     * 没有存储源（纯内存）时不许崩，也不许声称「已落盘」——
     * 但开关本身必须还能用，否则演示态下这一页整块点不动。
     */
    @Test
    public void controllerWithoutStorageStillTogglesInMemory() {
        DriveModeController memoryOnly = new DriveModeController(null);

        assertTrue(memoryOnly.enable());
        RecordingListener listener = new RecordingListener();
        memoryOnly.addListener(listener);
        assertEquals("内存态下当前值仍是 true", Boolean.TRUE, listener.states.get(0));

        assertTrue(memoryOnly.disable());
        RecordingListener after = new RecordingListener();
        memoryOnly.addListener(after);
        assertEquals("关完之后当前值是 false", Boolean.FALSE, after.states.get(0));
    }

    // ---------------- 工具 ----------------

    /** 与 {@code CustomKeyManager.driveModeStateOf} 同一口径：按落盘键读当前态。 */
    private static boolean readEnabled(StorageRepository repository) {
        return repository.getBoolean(DriveModeController.KEY_DRIVE_MODE, false);
    }

    private static final class RecordingListener implements DriveModeController.DriveModeListener {
        final List<Boolean> states = new ArrayList<Boolean>();

        @Override
        public void onDriveModeChanged(boolean driveMode) {
            states.add(Boolean.valueOf(driveMode));
        }
    }
}
