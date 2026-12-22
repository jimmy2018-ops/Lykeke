package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.keepalive.KeepAliveSettings;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p>派单五条验收逐条对应：
 * <ol>
 *   <li>开关写入后立刻落盘、重进能读到 → {@code writeIsCommittedAndReadableAfterReopen}；</li>
 *   <li>关闭时开机不拉起 → {@code bootIsSkippedWhenSwitchIsOff}；</li>
 *   <li>开启时按既有路径拉起 → {@code bootLaunchesThroughExistingPathWhenOn}；</li>
 *   <li>与既有 {@link KeepAliveSettings} 不冲突（同一条真值来源）→
 *       {@code sharesOneTruthWithKeepAliveSettings} 及其后三条逐条断言；</li>
 *   <li>无开机权限 / 被系统阻止时降级提示，不崩 → {@code missingBootPermissionDegradesWithWords}。</li>
 * </ol>
 *
 * <p><b>为什么用真 {@link StorageRepository} + 内存 SharedPreferences</b>：
 * 「落盘」这件事正是验收的对象；只调假存储会把「写没写进去」这条最关键的证据跳过去。
 */
public class StartupAutostartSwitchTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private StartupAutostartSwitch autostart;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        autostart = new StartupAutostartSwitch(SettingsStores.adapt(storage));
    }

    // ---------------- 验收 1：写入即落盘、重进能读到 ----------------

    @Test
    public void writeIsCommittedAndReadableAfterReopen() {
        assertTrue(autostart.isEnabled());
        assertTrue(autostart.setEnabled(false));

        // 「立刻落盘」＝写入时真的 commit 过（不是 apply 之后等系统刷）
        assertTrue("写入必须真的落到存储里，一次操作至少一次 commit",
                prefs.getCommitCount() > 0);

        // 「重进能读到」＝拿一个全新的读口，从同一份存储里读
        StartupAutostartSwitch reopened = new StartupAutostartSwitch(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertFalse("关掉的开关重进后必须还是关着", reopened.isEnabled());
    }

    @Test
    public void defaultIsOnBeforeAnyWrite() {
        assertTrue("出厂档是开：本应用是桌面，被回收代价最高",
                new StartupAutostartSwitch(SettingsStores.adapt(storage)).isEnabled());
        assertEquals(0, prefs.getCommitCount());
    }

    @Test
    public void toggleFlipsAndPersists() {
        assertFalse(autostart.toggle());
        assertFalse(autostart.isEnabled());
        assertTrue(autostart.toggle());
        assertTrue(autostart.isEnabled());
    }

    // ---------------- 验收 2 / 3：关闭不拉起、开启按既有路径拉起 ----------------

    @Test
    public void bootIsSkippedWhenSwitchIsOff() {
        autostart.setEnabled(false);
        CountingLauncher launcher = new CountingLauncher();

        int result = BootLaunchGate.handle(autostart, BootLaunchGate.ACTION_BOOT_COMPLETED,
                new FakeSource(true, true), launcher);

        assertEquals(BootLaunchGate.SKIPPED_OFF, result);
        assertEquals("关了开关就一次都不许拉起", 0, launcher.count);
    }

    @Test
    public void bootLaunchesThroughExistingPathWhenOn() {
        autostart.setEnabled(true);
        CountingLauncher launcher = new CountingLauncher();

        int result = BootLaunchGate.handle(autostart, BootLaunchGate.ACTION_BOOT_COMPLETED,
                new FakeSource(true, true), launcher);

        assertEquals(BootLaunchGate.LAUNCHED, result);
        assertEquals(1, launcher.count);
    }

    @Test
    public void nonBootActionNeverLaunches() {
        CountingLauncher launcher = new CountingLauncher();
        int result = BootLaunchGate.handle(autostart, "android.intent.action.SCREEN_ON",
                new FakeSource(true, true), launcher);

        assertEquals(BootLaunchGate.SKIPPED_NOT_BOOT, result);
        assertEquals(0, launcher.count);
    }

    /** 开机 action 字符串必须与平台常量同值，否则判据会静默失效。 */
    @Test
    public void bootActionStringMatchesThePlatformConstant() {
        assertEquals(android.content.Intent.ACTION_BOOT_COMPLETED,
                BootLaunchGate.ACTION_BOOT_COMPLETED);
        assertTrue(BootLaunchGate.isBootAction("  " + android.content.Intent.ACTION_BOOT_COMPLETED));
        assertFalse(BootLaunchGate.isBootAction(null));
        assertFalse(BootLaunchGate.isBootAction(""));
    }

    // ---------------- 验收 4：与既有 KeepAliveSettings 同一条真值来源 ----------------

    /**
     * <b>核心断言</b>：两个类读写的是同一个落盘键。
     *
     * <p>这条一旦红线，就说明有人给「开机自启」新造了第二个键——那正是本轮
     * 选「一个开关」时要防的东西（理由见 {@link StartupAutostartSwitch} 类头）。
     */
    @Test
    public void sharesOneTruthWithKeepAliveSettings() {
        assertEquals("开机自启与保活总开关必须是同一个落盘键",
                KeepAliveSettings.KEY_ENABLED, StartupAutostartSwitch.KEY_AUTOSTART);
        assertEquals("出厂默认也必须是同一个",
                KeepAliveSettings.DEFAULT_ENABLED, StartupAutostartSwitch.DEFAULT_ENABLED);
    }

    /** 从自启那边关，保活那边必须立刻看到关。 */
    @Test
    public void closingFromAutostartIsVisibleToKeepAlive() {
        autostart.setEnabled(false);
        assertFalse("两份存储各说各话就是这一条先红",
                new KeepAliveSettings(new StorageRepository(prefs)).isEnabled());
    }

    /** 从保活那边关，自启这边也必须立刻看到关。 */
    @Test
    public void closingFromKeepAliveIsVisibleToAutostart() {
        new KeepAliveSettings(storage).setEnabled(false);
        assertFalse(new StartupAutostartSwitch(
                SettingsStores.adapt(new StorageRepository(prefs))).isEnabled());
    }

    /** 反复交叉写：任何一次都不会出现「一边说开、一边说关」。 */
    @Test
    public void crossWritesNeverDisagree() {
        KeepAliveSettings keepAlive = new KeepAliveSettings(storage);
        for (int round = 0; round < 4; round++) {
            boolean value = round % 2 == 0;
            if (value) {
                autostart.setEnabled(true);
            } else {
                keepAlive.setEnabled(false);
            }
            assertEquals("第 " + round + " 轮交叉写之后两边结论不一致",
                    keepAlive.isEnabled(), autostart.isEnabled());
        }
    }

    /** 落盘里只有这一个相关键：不许出现第二份自启配置。 */
    @Test
    public void storageHoldsExactlyOneAutostartKey() {
        autostart.setEnabled(false);
        List<String> keys = storage.keys();
        int hits = 0;
        for (String key : keys) {
            if (key != null && key.contains("autostart")) {
                hits++;
            }
        }
        assertEquals("落盘里不许有第二个『自启』键：多一个就是两份真值", 0, hits);
        assertTrue("那个唯一的键必须真的写进去了", keys.contains(StartupAutostartSwitch.KEY_AUTOSTART));
    }

    // ---------------- 验收 5：无权限 / 被系统阻止时降级提示，不崩 ----------------

    @Test
    public void missingBootPermissionDegradesWithWords() {
        int reason = autostart.stateOf(new FakeSource(false, true));
        assertEquals(StartupAutostartSwitch.REASON_NO_BOOT_PERMISSION, reason);
        assertTrue(StartupAutostartSwitch.needsWarning(reason));
        String text = StartupAutostartSwitch.describe(reason);
        assertNotNull(text);
        assertTrue("必须给一句人话，不许空白", text.length() > 0);
    }

    @Test
    public void missingBootPermissionSkipsLaunchWithoutCrashing() {
        CountingLauncher launcher = new CountingLauncher();
        int result = BootLaunchGate.handle(autostart, BootLaunchGate.ACTION_BOOT_COMPLETED,
                new FakeSource(false, true), launcher);

        assertEquals(BootLaunchGate.SKIPPED_NO_PERMISSION, result);
        assertEquals(0, launcher.count);
        assertTrue(BootLaunchGate.describe(result).length() > 0);
    }

    /** 能力来源整个拿不到（null）时按「收不到开机广播」降级，不抛异常。 */
    @Test
    public void nullSourceDegradesInsteadOfThrowing() {
        assertEquals(StartupAutostartSwitch.REASON_NO_BOOT_PERMISSION,
                autostart.stateOf(null));
        assertEquals(BootLaunchGate.SKIPPED_NO_PERMISSION,
                BootLaunchGate.handle(autostart, BootLaunchGate.ACTION_BOOT_COMPLETED, null,
                        new CountingLauncher()));
    }

    /** 开关开着、但本机不是默认桌面：降级成一档能显示的原因，而不是假装一切正常。 */
    @Test
    public void enabledButNotDefaultHomeIsReportedAsAReason() {
        int reason = autostart.stateOf(new FakeSource(true, false));
        assertEquals(StartupAutostartSwitch.REASON_NOT_DEFAULT_HOME, reason);
        assertTrue(StartupAutostartSwitch.needsWarning(reason));
        assertTrue(StartupAutostartSwitch.describe(reason).length() > 0);
    }

    /** 开关关着时「不是默认桌面」不算问题（用户本来就不想要自启）。 */
    @Test
    public void disabledSwitchIsNotWarnedAboutNotBeingDefaultHome() {
        autostart.setEnabled(false);
        assertEquals(StartupAutostartSwitch.REASON_NONE,
                autostart.stateOf(new FakeSource(true, false)));
        assertFalse(StartupAutostartSwitch.needsWarning(StartupAutostartSwitch.REASON_NONE));
    }

    /** 写盘失败：不改内存态、返回 false、原因码可读。 */
    @Test
    public void writeFailureKeepsTheOldValueAndSaysSo() {
        StartupAutostartSwitch failing = new StartupAutostartSwitch(new FailingStore());
        assertTrue("读还是读得到默认值", failing.isEnabled());
        assertFalse("写失败必须返回 false", failing.setEnabled(false));
        assertTrue("写失败不许改内存态（否则界面会显示一个闪存里不存在的值）",
                failing.isEnabled());
        String text = StartupAutostartSwitch.describe(
                StartupAutostartSwitch.REASON_WRITE_FAILED);
        assertNotNull("写盘失败必须有一句人话", text);
        assertTrue("这一句不能是「一切正常」那句", text.length() > 0
                && !text.equals(StartupAutostartSwitch.describe(
                        StartupAutostartSwitch.REASON_NONE)));
    }

    // ---------------- 测试替身 ----------------

    /** 假的开机能力：两个布尔直接给。 */
    private static final class FakeSource implements StartupAutostartSwitch.Source {

        private final boolean canReceiveBoot;
        private final boolean willLaunch;

        FakeSource(boolean canReceiveBoot, boolean willLaunch) {
            this.canReceiveBoot = canReceiveBoot;
            this.willLaunch = willLaunch;
        }

        @Override
        public boolean canReceiveBoot() {
            return canReceiveBoot;
        }

        @Override
        public boolean willLaunchOnBoot() {
            return willLaunch;
        }
    }

    /** 拉起计数器：证明「按既有路径拉起了几次」。 */
    private static final class CountingLauncher implements BootLaunchGate.Launcher {

        int count;

        @Override
        public void launch() {
            count++;
        }
    }

    /** 永远写不进去的存储口（模拟闪存只读）。 */
    private static final class FailingStore implements ISettingsStore {

        @Override
        public boolean putString(String key, String value) {
            return false;
        }

        @Override
        public String getString(String key, String defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putInt(String key, int value) {
            return false;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            return false;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean putLong(String key, long value) {
            return false;
        }

        @Override
        public long getLong(String key, long defaultValue) {
            return defaultValue;
        }

        @Override
        public boolean remove(String key) {
            return false;
        }

        @Override
        public boolean clear() {
            return false;
        }
    }
}
