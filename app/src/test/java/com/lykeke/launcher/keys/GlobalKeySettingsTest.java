package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>守三件事：
 * <ol>
 *   <li><b>默认关</b>——出厂没落过盘时必须 false，接管全系统按键绝不能默认打开；</li>
 *   <li><b>落盘同步</b>——写一次必须真的 {@code commit()}（车机熄火即断电）；</li>
 *   <li><b>轻量读法与标准读法读同一份文件</b>——两处读的不是同一份，
 *       就会表现成「设置页打开了、接收器读不到，开关怎么按都没用」。</li>
 * </ol>
 */
public class GlobalKeySettingsTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);
    }

    // ---------------- 默认值 ----------------

    @Test
    public void defaultIsOff() {
        assertFalse("全局接管按键必须出厂关闭", GlobalKeySettings.DEFAULT_ENABLED);
    }

    @Test
    public void unsetKeyReadsAsOff() {
        assertEquals(false, repository.getBoolean(GlobalKeySettings.KEY_GLOBAL_ENABLED, false));
    }

    @Test
    public void landKeyIsStable() {
        // 落盘 key 是兼容性契约：改名等于让所有老设备的开关状态读不回来
        assertEquals("custom_key_global_enabled", GlobalKeySettings.KEY_GLOBAL_ENABLED);
    }

    // ---------------- 落盘 ----------------

    @Test
    public void writingTruePersistsAndCommits() {
        boolean ok = repository.putBoolean(GlobalKeySettings.KEY_GLOBAL_ENABLED, true);
        assertTrue(ok);
        assertTrue("写一次必须真的 commit（熄火即断电）", prefs.getCommitCount() > 0);
        assertTrue("回读必须是刚写进去的值",
                repository.getBoolean(GlobalKeySettings.KEY_GLOBAL_ENABLED, false));
    }

    @Test
    public void toggleFlipsBothWays() {
        GlobalKeySettings.Store store = new StoreOn(prefs);
        assertFalse(store.isEnabled());
        assertTrue(store.setEnabled(true));
        assertTrue(store.isEnabled());
        assertTrue(store.setEnabled(false));
        assertFalse(store.isEnabled());
    }

    @Test
    public void failedWriteLeavesReadValueUnchanged() {
        // 测试实现模拟「写盘失败」：读回必须还是旧值，界面据此回弹
        GlobalKeySettings.Store store = new StoreOn(prefs) {
            @Override
            public boolean setEnabled(boolean enabled) {
                return false;
            }
        };
        assertFalse(store.setEnabled(true));
        assertFalse("写失败时不能翻界面，否则车主下次开机发现开关自己变回去",
                store.isEnabled());
    }

    // ---------------- 轻量读法 ----------------

    @Test
    public void fastReadFallsBackToDefaultWithoutPreferences() {
        // JVM 上没有真正的 Context：轻量读法必须返回默认关，绝不因为读配置失败就开始接管
        assertFalse(GlobalKeySettings.isEnabledFast(null));
    }

    @Test
    public void prefNameMustMatchStorageRepository() throws Exception {
        // 「设置页写得进、接收器读不到」这类缺陷的静态守卫：两处必须写同一个文件名。
        // 直接读源码比对，比在真机上试出来便宜得多。
        String src = read("app/src/main/java/com/lykeke/launcher/storage/StorageRepository.java");
        assertTrue("StorageRepository 里找不到 PREF_NAME 定义",
                src.contains("PREF_NAME = \"lynkco_tool_prefs\""));
        assertEquals("lynkco_tool_prefs", GlobalKeySettings.PREF_NAME);
    }

    // ---------------- 测试支撑 ----------------

    /** 用内存 SharedPreferences 当存储源的 Store 实现（只读环境，不碰进程单例）。 */
    private static class StoreOn implements GlobalKeySettings.Store {
        private final InMemorySharedPreferences backing;

        StoreOn(InMemorySharedPreferences backing) {
            this.backing = backing;
        }

        @Override
        public boolean isEnabled() {
            return backing.getBoolean(GlobalKeySettings.KEY_GLOBAL_ENABLED,
                    GlobalKeySettings.DEFAULT_ENABLED);
        }

        @Override
        public boolean setEnabled(boolean enabled) {
            return backing.edit().putBoolean(GlobalKeySettings.KEY_GLOBAL_ENABLED, enabled).commit();
        }
    }

    private static String read(String relativePath) throws Exception {
        java.io.File direct = new java.io.File(relativePath);
        if (!direct.isFile()) {
            direct = new java.io.File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(direct.toPath());
        return new String(bytes, java.nio.charset.Charset.forName("UTF-8"));
    }
}
