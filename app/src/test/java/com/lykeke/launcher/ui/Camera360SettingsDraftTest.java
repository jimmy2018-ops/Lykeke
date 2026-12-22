package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.camera360.Camera360SettingsStore;
import com.lykeke.launcher.camera360.ICamera360Settings;

import org.junit.Test;

/**
 *
 * <p>草稿是页面唯一的状态持有者（页面只绑事件、刷界面），所以「开关取反、延时钳制、
 * 导出快照、与已落盘值比对」这四条逻辑必须在这里锁住——不 new 任何 View。
 */
public class Camera360SettingsDraftTest {

    private static ICamera360Settings.Camera360Config config(boolean r, boolean d,
                                                            boolean np, boolean radar, int delayMs) {
        return new ICamera360Settings.Camera360Config(r, d, np, radar, delayMs);
    }

    // ---------------- 1. 出厂态 ----------------

    @Test
    public void fromNullConfigGivesTheFactoryDraft() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(null);
        assertTrue(draft.autoTriggerEnabled());
        assertFalse(draft.openOnD());
        assertFalse(draft.closeOnNp());
        assertFalse(draft.openOnRadar());
        assertEquals(Camera360SettingsStore.DEFAULT_TRIGGER_DELAY_MS, draft.delayMs());
    }

    @Test
    public void fromStoredConfigCopiesEveryField() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(
                config(false, true, true, false, 800));
        assertFalse(draft.autoTriggerEnabled());
        assertTrue(draft.openOnD());
        assertTrue(draft.closeOnNp());
        assertFalse(draft.openOnRadar());
        assertEquals(2, draft.delayIndex());
        assertEquals(800, draft.delayMs());
    }

    @Test
    public void unknownStoredDelaySnapsToTheNearestStep() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(
                config(true, false, false, false, 1000));
        assertEquals(2, draft.delayIndex());
        assertEquals(800, draft.delayMs());
    }

    // ---------------- 2. 开关取反 ----------------

    @Test
    public void toggleFlipsEachSwitchIndependently() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(null);
        draft.toggle(1);
        assertTrue(draft.openOnD());
        assertTrue("别的开关不该被顺手改掉", draft.autoTriggerEnabled());
        draft.toggle(1);
        assertFalse(draft.openOnD());

        draft.toggle(2);
        assertTrue(draft.closeOnNp());
        draft.toggle(3);
        assertTrue(draft.openOnRadar());
        draft.toggle(0);
        assertFalse("R 档开关本来开着，取反后应关", draft.autoTriggerEnabled());
    }

    @Test
    public void unknownSwitchIndexIsIgnored() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(null);
        boolean before = draft.autoTriggerEnabled();
        draft.toggle(9);
        draft.toggle(-1);
        assertEquals(before, draft.autoTriggerEnabled());
        assertFalse(draft.openOnD());
        assertFalse(draft.closeOnNp());
        assertFalse(draft.openOnRadar());
    }

    // ---------------- 3. 延时钳制 ----------------

    @Test
    public void selectDelayClampsOutOfRangeIndexes() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(null);
        draft.selectDelayIndex(-5);
        assertEquals(0, draft.delayIndex());
        assertEquals(0, draft.delayMs());
        draft.selectDelayIndex(99);
        assertEquals(3, draft.delayIndex());
        assertEquals(1500, draft.delayMs());
    }

    // ---------------- 4. 导出快照 ----------------

    @Test
    public void toConfigExportsTheEditedDraft() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(null);
        draft.toggle(0);                 // R 档关
        draft.toggle(1);                 // D 档开
        draft.toggle(2);                 // N·P 关
        draft.toggle(3);                 // 雷达开
        draft.selectDelayIndex(3);
        ICamera360Settings.Camera360Config config = draft.toConfig();
        assertFalse(config.autoTriggerEnabled);
        assertTrue(config.openOnD);
        assertTrue(config.closeOnNp);
        assertTrue(config.openOnRadar);
        assertEquals(1500, config.triggerDelayMs);
    }

    // ---------------- 5. 回读比对 ----------------

    @Test
    public void matchesIsTrueOnlyWhenEveryFieldAgrees() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(
                config(true, false, true, false, 300));
        assertTrue(draft.matches(config(true, false, true, false, 300)));
        assertFalse(draft.matches(config(false, false, true, false, 300)));
        assertFalse(draft.matches(config(true, true, true, false, 300)));
        assertFalse(draft.matches(config(true, false, false, false, 300)));
        assertFalse(draft.matches(config(true, false, true, true, 300)));
        assertFalse(draft.matches(config(true, false, true, false, 800)));
        assertFalse("null 视为不一致", draft.matches(null));
    }

    @Test
    public void matchesComparesDelayByStepNotByRawMillis() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(
                config(true, false, false, false, 300));
        // 落盘值不是档位值时，两边都会先归到最近档，因此仍算一致
        assertTrue(draft.matches(config(true, false, false, false, 320)));
    }

    // ---------------- 6. 恢复默认 ----------------

    @Test
    public void resetReturnsToTheFactoryDraft() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(
                config(false, true, true, true, 1500));
        draft.reset();
        assertTrue(draft.autoTriggerEnabled());
        assertFalse(draft.openOnD());
        assertFalse(draft.closeOnNp());
        assertFalse(draft.openOnRadar());
        assertEquals(Camera360SettingsStore.DEFAULT_TRIGGER_DELAY_MS, draft.delayMs());
    }

    @Test
    public void togglingThenResettingLandsOnTheSameConfigAsFactory() {
        Camera360SettingsDraft draft = Camera360SettingsDraft.from(null);
        ICamera360Settings.Camera360Config factory = draft.toConfig();
        draft.toggle(1);
        draft.toggle(2);
        draft.selectDelayIndex(3);
        draft.reset();
        assertTrue(draft.matches(factory));
    }
}
