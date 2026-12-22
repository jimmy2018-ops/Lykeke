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
 * <p>最重要的一条是<b>老存档零迁移</b>：单击沿用老的 {@code custom_key_action_<code>}
 * 键名，所以盘上那条旧记录必须原样被读成「单击动作」，不需要任何迁移代码。
 * 其余覆盖：三档互不干扰、清除、位掩码推导、单击立即响应的默认值与往返。
 */
public class KeyTriggerSettingsTest {

    private InMemorySharedPreferences prefs;
    private KeyTriggerSettings.Store store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = KeyTriggerSettings.real(
                com.lykeke.launcher.domain.SettingsStores.adapt(new StorageRepository(prefs)));
    }

    // ---------------- 老存档零迁移 ----------------

    @Test
    public void legacySingleActionIsReadAsSingleWithoutMigration() {
        // 老设备盘上就是这样一条：键 87 做「下一曲」
        prefs.edit().putInt("custom_key_action_87", ICustomKeyManager.ACTION_NEXT_TRACK).commit();
        assertEquals(ICustomKeyManager.ACTION_NEXT_TRACK,
                store.actionOf(87, KeyGestureGate.Event.SINGLE));
        assertEquals("双击档没配过，读回「不动作」",
                ICustomKeyManager.ACTION_NONE, store.actionOf(87, KeyGestureGate.Event.DOUBLE));
        assertEquals(KeyGestureGate.MODE_SINGLE, store.modeOf(87));
    }

    @Test
    public void singlePrefixIsTheLegacyPrefixUnchanged() {
        assertEquals("单击的落盘前缀必须与老存档完全同名，不能加后缀",
                "custom_key_action_", KeyTriggerSettings.SINGLE_PREFIX);
    }

    @Test
    public void doubleAndLongUseDistinctKeys() {
        store.setAction(87, KeyGestureGate.Event.SINGLE, ICustomKeyManager.ACTION_HOME);
        store.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_TOGGLE_360);
        store.setAction(87, KeyGestureGate.Event.LONG, ICustomKeyManager.ACTION_MUTE);
        assertEquals(ICustomKeyManager.ACTION_HOME,
                prefs.getInt("custom_key_action_87", -1));
        assertEquals(ICustomKeyManager.ACTION_TOGGLE_360,
                prefs.getInt("custom_key_action_double_87", -1));
        assertEquals(ICustomKeyManager.ACTION_MUTE,
                prefs.getInt("custom_key_action_long_87", -1));
    }

    // ---------------- 三档互不干扰 ----------------

    @Test
    public void threeTriggersAreIndependent() {
        store.setAction(87, KeyGestureGate.Event.SINGLE, ICustomKeyManager.ACTION_HOME);
        store.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_TOGGLE_360);
        store.setAction(87, KeyGestureGate.Event.LONG, ICustomKeyManager.ACTION_MUTE);
        assertEquals(ICustomKeyManager.ACTION_HOME, store.actionOf(87, KeyGestureGate.Event.SINGLE));
        assertEquals(ICustomKeyManager.ACTION_TOGGLE_360,
                store.actionOf(87, KeyGestureGate.Event.DOUBLE));
        assertEquals(ICustomKeyManager.ACTION_MUTE, store.actionOf(87, KeyGestureGate.Event.LONG));
    }

    @Test
    public void differentKeysDoNotCollide() {
        store.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_HOME);
        store.setAction(88, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_MUTE);
        assertEquals(ICustomKeyManager.ACTION_HOME, store.actionOf(87, KeyGestureGate.Event.DOUBLE));
        assertEquals(ICustomKeyManager.ACTION_MUTE, store.actionOf(88, KeyGestureGate.Event.DOUBLE));
    }

    @Test
    public void clearingOneTriggerLeavesOthersAlone() {
        store.setAction(87, KeyGestureGate.Event.SINGLE, ICustomKeyManager.ACTION_HOME);
        store.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_TOGGLE_360);
        store.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_NONE);
        assertEquals(ICustomKeyManager.ACTION_NONE, store.actionOf(87, KeyGestureGate.Event.DOUBLE));
        assertEquals("清双击不该动单击", ICustomKeyManager.ACTION_HOME,
                store.actionOf(87, KeyGestureGate.Event.SINGLE));
    }

    // ---------------- 位掩码推导 ----------------

    @Test
    public void modeBitsAreDerivedFromActionsNotStored() {
        assertEquals(0, store.modeOf(87));
        store.setAction(87, KeyGestureGate.Event.SINGLE, ICustomKeyManager.ACTION_HOME);
        assertEquals(KeyGestureGate.MODE_SINGLE, store.modeOf(87));
        store.setAction(87, KeyGestureGate.Event.LONG, ICustomKeyManager.ACTION_MUTE);
        assertEquals(KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_LONG, store.modeOf(87));
        store.setAction(87, KeyGestureGate.Event.SINGLE, ICustomKeyManager.ACTION_NONE);
        assertEquals("单击被清除后那一位要消失", KeyGestureGate.MODE_LONG, store.modeOf(87));
    }

    @Test
    public void actionNoneDoesNotCountAsConfigured() {
        store.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_NONE);
        assertEquals(0, store.modeOf(87));
    }

    // ---------------- 单击立即响应 ----------------

    @Test
    public void immediateSingleDefaultsToOff() {
        assertFalse("默认关：配了双击就该按双击走",
                store.immediateSingle());
        assertEquals(KeyTriggerSettings.DEFAULT_IMMEDIATE_SINGLE, store.immediateSingle());
    }

    @Test
    public void immediateSingleRoundTrips() {
        assertTrue(store.setImmediateSingle(true));
        assertTrue(store.immediateSingle());
        assertTrue(store.setImmediateSingle(false));
        assertFalse(store.immediateSingle());
    }

    // ---------------- 边界 ----------------

    @Test
    public void nullStorageNeverCrashes() {
        KeyTriggerSettings.Store bare = KeyTriggerSettings.real(null);
        assertEquals(ICustomKeyManager.ACTION_NONE, bare.actionOf(87, KeyGestureGate.Event.DOUBLE));
        assertFalse(bare.setAction(87, KeyGestureGate.Event.DOUBLE, ICustomKeyManager.ACTION_HOME));
        assertEquals(0, bare.modeOf(87));
        assertFalse(bare.immediateSingle());
        assertFalse(bare.setImmediateSingle(true));
    }

    @Test
    public void negativeActionIsRejected() {
        assertFalse(store.setAction(87, KeyGestureGate.Event.DOUBLE, -5));
    }

    @Test
    public void prefixesAreDistinct() {
        assertEquals("custom_key_action_double_", KeyTriggerSettings.DOUBLE_PREFIX);
        assertEquals("custom_key_action_long_", KeyTriggerSettings.LONG_PREFIX);
        assertEquals(KeyTriggerSettings.DOUBLE_PREFIX,
                KeyTriggerSettings.prefixOf(KeyGestureGate.Event.DOUBLE));
        assertEquals(KeyTriggerSettings.LONG_PREFIX,
                KeyTriggerSettings.prefixOf(KeyGestureGate.Event.LONG));
        assertEquals(KeyTriggerSettings.SINGLE_PREFIX,
                KeyTriggerSettings.prefixOf(KeyGestureGate.Event.SINGLE));
    }

    @Test
    public void bitsMapToEvents() {
        assertEquals(KeyGestureGate.Event.SINGLE,
                KeyTriggerSettings.eventOfBit(KeyGestureGate.MODE_SINGLE));
        assertEquals(KeyGestureGate.Event.DOUBLE,
                KeyTriggerSettings.eventOfBit(KeyGestureGate.MODE_DOUBLE));
        assertEquals(KeyGestureGate.Event.LONG,
                KeyTriggerSettings.eventOfBit(KeyGestureGate.MODE_LONG));
        assertEquals(3, KeyTriggerSettings.bits().length);
        assertEquals(3, KeyTriggerSettings.countOf(KeyGestureGate.MODE_ALL));
        assertEquals(1, KeyTriggerSettings.countOf(KeyGestureGate.MODE_LONG));
    }
}
