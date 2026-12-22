package com.lykeke.launcher.camera360;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>本轮真正要钉死的四件事</b>：
 * <ol>
 *   <li>判定函数 {@link Camera360Controller#actionForTurnSignal} 的真值表；</li>
 *   <li>默认实现<b>如实不可用</b>（不是「永远返回没打灯」的假源）；</li>
 *   <li>配置项<b>可落盘可回读</b>——本机读不到信号不等于用户的选择可以丢；</li>
 *   <li>信号源可替换：换上一个能用的实现之后，同一套判定立刻能触发开环影。</li>
 * </ol>
 *
 * <p>不 new 控制器（那要 Context / Handler），除第 4 组用假调度器直测管线外，
 * 全部走静态纯函数与内存存储。
 */
public class TurnSignalTriggerTest {

    private static final int NONE = ICamera360Controller.ACTION_NONE;
    private static final int OPEN = ICamera360Controller.ACTION_OPEN;

    /** 出厂默认：转向灯关。 */
    private static ICamera360Settings.Camera360Config config(boolean turnOn) {
        return new ICamera360Settings.Camera360Config(true, false, false, false, 300, turnOn);
    }

    // ---------------- 1. 判定真值表 ----------------

    @Test
    public void turnSignalOpensOnlyWhenTheSwitchIsOnAndALampIsLit() {
        assertEquals(OPEN, Camera360Controller.actionForTurnSignal(
                TurnSignalSource.SIDE_LEFT, config(true)));
        assertEquals(OPEN, Camera360Controller.actionForTurnSignal(
                TurnSignalSource.SIDE_RIGHT, config(true)));
        assertEquals(NONE, Camera360Controller.actionForTurnSignal(
                TurnSignalSource.SIDE_NONE, config(true)));
        assertEquals(NONE, Camera360Controller.actionForTurnSignal(
                TurnSignalSource.SIDE_LEFT, config(false)));
    }

    @Test
    public void leftAndRightBothOpenBecauseTheAvmScreenIsOneView() {
        // 拨哪边不影响判定：环影是四路合成的一屏全景，没有「左转只开左摄像头」这回事
        int land = Camera360Controller.actionForTurnSignal(TurnSignalSource.SIDE_LEFT, config(true));
        int right = Camera360Controller.actionForTurnSignal(TurnSignalSource.SIDE_RIGHT, config(true));
        assertEquals(land, right);
    }

    @Test
    public void nullConfigNeverActs() {
        assertEquals(NONE, Camera360Controller.actionForTurnSignal(
                TurnSignalSource.SIDE_LEFT, null));
    }

    @Test
    public void unknownSideValuesNeverOpen() {
        assertEquals(NONE, Camera360Controller.actionForTurnSignal(-1, config(true)));
        assertEquals(NONE, Camera360Controller.actionForTurnSignal(99, config(true)));
    }

    // ---------------- 2. 默认实现如实不可用 ----------------

    @Test
    public void theDefaultSourceReportsItselfUnavailable() {
        TurnSignalSource source = UnavailableTurnSignalSource.get();
        assertFalse("本机没有信号源时必须如实报不可用", source.isAvailable());
        assertEquals("不可用时读到的只能是「没打灯」",
                TurnSignalSource.SIDE_NONE, source.read());
        assertNotNull("不可用必须给得出原因，界面上要写出来", source.reason());
        assertFalse("原因不能是空串——空串等于没说", source.reason().isEmpty());
    }

    @Test
    public void theDefaultSourceIsASharedStatelessInstance() {
        assertSame(UnavailableTurnSignalSource.get(), UnavailableTurnSignalSource.get());
    }

    @Test
    public void sideConstantsAreDistinctAndNoneIsZero() {
        assertEquals(0, TurnSignalSource.SIDE_NONE);
        assertTrue(TurnSignalSource.SIDE_LEFT != TurnSignalSource.SIDE_RIGHT);
    }

    // ---------------- 3. 配置可落盘可回读 ----------------

    @Test
    public void turnSignalSwitchSurvivesSaveAndLoad() {
        MemoryStore store = new MemoryStore();
        Camera360SettingsStore settings = new Camera360SettingsStore(store);

        assertFalse("出厂默认关", settings.load().openOnTurnSignal);
        assertTrue(settings.save(config(true)));
        assertTrue("存进去的开关必须读得回来", settings.load().openOnTurnSignal);
    }

    @Test
    public void theTurnSignalKeyHasItsOwnName() {
        assertEquals("camera360_open_on_turn_signal",
                Camera360SettingsStore.KEY_OPEN_ON_TURN_SIGNAL);
    }

    @Test
    public void clearRemovesTheTurnSignalKeyToo() {
        MemoryStore store = new MemoryStore();
        Camera360SettingsStore settings = new Camera360SettingsStore(store);
        settings.save(config(true));
        settings.clear();
        assertFalse("恢复默认必须把这一个键也清掉", store.values.containsKey(
                Camera360SettingsStore.KEY_OPEN_ON_TURN_SIGNAL));
        assertFalse(settings.load().openOnTurnSignal);
    }

    @Test
    public void fiveArgumentConfigKeepsTheTurnSignalSwitchOff() {
        // 老调用方（控制器 / 草稿 / 单测）走五参构造时不该凭空打开转向灯
        ICamera360Settings.Camera360Config five =
                new ICamera360Settings.Camera360Config(true, false, false, false, 300);
        assertFalse(five.openOnTurnSignal);
    }

    @Test
    public void withOpenOnTurnSignalKeepsTheOtherFiveFields() {
        ICamera360Settings.Camera360Config before =
                new ICamera360Settings.Camera360Config(false, true, true, true, 800, false);
        ICamera360Settings.Camera360Config after = before.withOpenOnTurnSignal(true);
        assertTrue(after.openOnTurnSignal);
        assertFalse(after.autoTriggerEnabled);
        assertTrue(after.openOnD);
        assertTrue(after.closeOnNp);
        assertTrue(after.openOnRadar);
        assertEquals(800, after.triggerDelayMs);
    }

    @Test
    public void canOpenAnyWayCountsTheTurnSignal() {
        assertTrue(config(true).canOpenAnyWay());
        assertFalse(new ICamera360Settings.Camera360Config(false, false, false, false, 300, false)
                .canOpenAnyWay());
    }

    // ---------------- 4. 信号源可替换：换上能用的实现就真能触发 ----------------

    @Test
    public void aWorkingSourceMakesTheControllerLaunchOnce() {
        CountingScheduler scheduler = new CountingScheduler();
        Camera360Controller controller = new Camera360Controller(
                new AvmTestEnv(), new MemorySettings(config(true)), scheduler);
        controller.setTurnSignalSource(new AlwaysLeftSource());

        assertTrue(controller.turnSignalAvailable());
        assertEquals("", controller.turnSignalUnavailableReason());

        controller.onTurnSignalChanged(TurnSignalSource.SIDE_LEFT);
        assertEquals("打开类触发会先投递一次延时任务", 1, scheduler.posted());
    }

    @Test
    public void theFlashingLampDoesNotLaunchOverAndOver() {
        CountingScheduler scheduler = new CountingScheduler();
        Camera360Controller controller = new Camera360Controller(
                new AvmTestEnv(), new MemorySettings(config(true)), scheduler);
        controller.setTurnSignalSource(new AlwaysLeftSource());

        // 转向灯是闪的：同一侧连报 10 次只该排一次
        for (int i = 0; i < 10; i++) {
            controller.onTurnSignalChanged(TurnSignalSource.SIDE_LEFT);
        }
        assertEquals(1, scheduler.posted());
    }

    @Test
    public void switchingSidesCountsAsANewTrigger() {
        CountingScheduler scheduler = new CountingScheduler();
        Camera360Controller controller = new Camera360Controller(
                new AvmTestEnv(), new MemorySettings(config(true)), scheduler);
        controller.setTurnSignalSource(new AlwaysLeftSource());

        controller.onTurnSignalChanged(TurnSignalSource.SIDE_LEFT);
        controller.onTurnSignalChanged(TurnSignalSource.SIDE_RIGHT);
        assertEquals("左 → 右 是两次不同的亮灯", 2, scheduler.posted());
    }

    @Test
    public void anUnavailableSourceNeverLaunchesEvenWithTheSwitchStoredOn() {
        CountingScheduler scheduler = new CountingScheduler();
        Camera360Controller controller = new Camera360Controller(
                new AvmTestEnv(), new MemorySettings(config(true)), scheduler);
        // 不装信号源 = 默认的「本机没有」

        assertFalse(controller.turnSignalAvailable());
        controller.onTurnSignalChanged(TurnSignalSource.SIDE_LEFT);
        assertEquals("本机读不到信号时不许悄悄开环影（那是假支持）", 0, scheduler.posted());
    }

    @Test
    public void switchingTheSourceOffAgainFallsBackToUnavailable() {
        Camera360Controller controller = new Camera360Controller(
                new AvmTestEnv(), new MemorySettings(config(true)), new CountingScheduler());
        controller.setTurnSignalSource(new AlwaysLeftSource());
        assertTrue(controller.turnSignalAvailable());
        controller.setTurnSignalSource(null);
        assertFalse("置 null 必须回落到「本机没有」，不许留成第三态",
                controller.turnSignalAvailable());
        assertFalse(controller.turnSignalUnavailableReason().isEmpty());
    }

    // ---------------- 替身 ----------------

    /** 内存存储：只记键值，够验「存进去读得回来」。 */
    private static final class MemoryStore implements ISettingsStore {

        final Map<String, Object> values = new HashMap<String, Object>();

        @Override
        public boolean putString(String key, String value) {
            values.put(key, value);
            return true;
        }

        @Override
        public String getString(String key, String defaultValue) {
            Object value = values.get(key);
            return value instanceof String ? (String) value : defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            values.put(key, value);
            return true;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Object value = values.get(key);
            return value instanceof Integer ? (Integer) value : defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            values.put(key, value);
            return true;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            values.put(key, value);
            return true;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            Object value = values.get(key);
            return value instanceof Long ? (Long) value : defaultValue;
        }

        @Override
        public boolean remove(String key) {
            values.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            values.clear();
            return true;
        }
    }

    /** 内存配置源：只返回一份固定快照。 */
    private static final class MemorySettings implements ICamera360Settings {

        private Camera360Config config;

        MemorySettings(Camera360Config config) {
            this.config = config;
        }

        @Override
        public Camera360Config load() {
            return config;
        }

        @Override
        public boolean save(Camera360Config next) {
            if (next == null) {
                return false;
            }
            config = next;
            return true;
        }

        @Override
        public void clear() {
            config = new Camera360Config(true, false, false, false, 300, false);
        }
    }

    /** 只记「投递了几次」的调度器；不真等延时。 */
    private static final class CountingScheduler implements Camera360Controller.DebounceScheduler {

        private int posted;

        @Override
        public void postDelayed(Runnable r, long delayMs) {
            posted++;
        }

        @Override
        public void cancel(Runnable r) {
        }

        int posted() {
            return posted;
        }
    }

    /** 恒报「左灯亮着」的可用源：证明换装实现之后判定立刻生效。 */
    private static final class AlwaysLeftSource implements TurnSignalSource {

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public int read() {
            return SIDE_LEFT;
        }

        @Override
        public String reason() {
            return "";
        }
    }

    /** 空 Context：本组只验「排了几次延时」，不真去开环影。 */
    private static final class AvmTestEnv extends AvmTestContext {
    }
}
