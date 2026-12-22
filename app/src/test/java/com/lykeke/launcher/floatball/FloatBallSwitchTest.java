package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * 应用级常驻），所以「用户到底要不要球」必须有独立落盘真相，并且默认必须是开的
 * ——老用户升级上来不该发现球突然消失。
 *
 * <p>这几条正是 BUG 1 的回归防线：只要 {@link #DEFAULT} 或 {@link #roundTrip()} 被改坏，
 * 「关掉后在另一个页面又冒出来」就会复现。
 */
public class FloatBallSwitchTest {

    /** 首次安装 / 从没表过态时的口径：要有球。 */
    private static final boolean DEFAULT = true;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private ISettingsStore store() {
        return SettingsStores.adapt(storage);
    }

    @Test
    public void defaultsToEnabledBeforeAnyUserChoice() {
        assertTrue("首次安装必须有球，与早期迭代起的行为一致",
                store().getBoolean(FloatBallSwitch.KEY_ENABLED, DEFAULT));
    }

    @Test
    public void userChoiceRoundTripsThroughStorage() {
        store().putBoolean(FloatBallSwitch.KEY_ENABLED, false);
        assertFalse("关掉之后的读回来必须还是关",
                store().getBoolean(FloatBallSwitch.KEY_ENABLED, DEFAULT));

        store().putBoolean(FloatBallSwitch.KEY_ENABLED, true);
        assertTrue("再打开之后读回来是开", store().getBoolean(FloatBallSwitch.KEY_ENABLED, DEFAULT));
    }

    @Test
    public void writtenKeyIsTheOneWeRead() {
        store().putBoolean(FloatBallSwitch.KEY_ENABLED, false);

        assertFalse("写与读必须是同一个键，否则开关形同虚设",
                prefs.getBoolean(FloatBallSwitch.KEY_ENABLED, DEFAULT));
        assertTrue("键名是落盘契约的一部分，改名等于老配置失效",
                "float_ball_enabled".equals(FloatBallSwitch.KEY_ENABLED));
    }

    @Test
    public void nullContextNeverCrashes() {
        // 静态入口允许 context 为 null（服务被系统回收的瞬间可能拿不到）
        assertTrue(FloatBallSwitch.isEnabled(null));
        FloatBallSwitch.setEnabled(null, false);
        assertTrue("null context 的写是空操作，不能把默认值改坏", FloatBallSwitch.isEnabled(null));
    }
}
