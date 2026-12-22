package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>压的是三件验收点名的事：
 * <ol>
 *   <li><b>自动值计算</b>：日夜各一档，越界钳制，未判定按日间；</li>
 *   <li><b>手动覆盖优先级</b>：手动值压过自动值，跨过日夜切换也不会被改回去；</li>
 *   <li><b>落盘重读</b>：写进去、换一个实例读回来还是那个值（车机熄火断电的等价验证）。</li>
 * </ol>
 *
 * <p>不测 Android View：窗口写入那一段由 {@code BrightnessHost} 兜 null 窗口跳过，
 * JVM 上跑到的正是「拿不到窗口」这条降级路径，落盘与优先级判定照常成立。
 */
public class BrightnessPolicyTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private BrightnessSettings settings;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        settings = new BrightnessSettings(SettingsStores.adapt(storage));
    }

    // ---------------- 1. 自动值计算 ----------------

    @Test
    public void autoValueIsOneStepPerDayNight() {
        assertEquals("日间档", BrightnessPolicy.DAY_PERCENT,
                BrightnessPolicy.autoPercent(false));
        assertEquals("夜间档", BrightnessPolicy.NIGHT_PERCENT,
                BrightnessPolicy.autoPercent(true));
    }

    @Test
    public void nightIsDimmerThanDayButStillReadable() {
        assertTrue("夜间必须比日间暗", BrightnessPolicy.NIGHT_PERCENT
                < BrightnessPolicy.DAY_PERCENT);
        assertTrue("夜间不能低于下限，否则看不清路口",
                BrightnessPolicy.NIGHT_PERCENT >= BrightnessPolicy.MIN_PERCENT);
        assertTrue("日间不能超过上限", BrightnessPolicy.DAY_PERCENT
                <= BrightnessPolicy.MAX_PERCENT);
    }

    @Test
    public void autoResolvesByTheGivenMode() {
        assertEquals(BrightnessPolicy.DAY_PERCENT,
                BrightnessPolicy.resolve(false, BrightnessPolicy.AUTO));
        assertEquals(BrightnessPolicy.NIGHT_PERCENT,
                BrightnessPolicy.resolve(true, BrightnessPolicy.AUTO));
    }

    @Test
    public void outOfRangeIsClampedBothEnds() {
        assertEquals(BrightnessPolicy.MIN_PERCENT, BrightnessPolicy.clamp(-40));
        assertEquals(BrightnessPolicy.MAX_PERCENT, BrightnessPolicy.clamp(900));
        assertEquals(BrightnessPolicy.MIN_PERCENT, BrightnessPolicy.clamp(0));
        assertEquals(57, BrightnessPolicy.clamp(57));
    }

    @Test
    public void fractionIsAlwaysPositiveAndWithinOne() {
        assertEquals(1f, BrightnessPolicy.fraction(120), 0.0001f);
        assertEquals(0.12f, BrightnessPolicy.fraction(-5), 0.0001f);
        assertTrue(BrightnessPolicy.fraction(BrightnessPolicy.AUTO) > 0f);
    }

    @Test
    public void stepNeverLeavesTheAllowedBand() {
        assertEquals(BrightnessPolicy.MAX_PERCENT,
                BrightnessPolicy.step(BrightnessPolicy.MAX_PERCENT, 50));
        assertEquals(BrightnessPolicy.MIN_PERCENT,
                BrightnessPolicy.step(BrightnessPolicy.MIN_PERCENT, -50));
        assertEquals(BrightnessPolicy.MIN_PERCENT + BrightnessPolicy.STEP_PERCENT,
                BrightnessPolicy.step(BrightnessPolicy.MIN_PERCENT,
                        BrightnessPolicy.STEP_PERCENT));
    }

    // ---------------- 2. 手动覆盖优先级 ----------------

    @Test
    public void manualValueBeatsAutoOnBothModes() {
        assertEquals("手动值压过日间档", 30, BrightnessPolicy.resolve(false, 30));
        assertEquals("手动值压过夜间档", 30, BrightnessPolicy.resolve(true, 30));
    }

    @Test
    public void manualValueSurvivesDayNightFlip() {
        int saved = 64;
        assertEquals(saved, BrightnessPolicy.resolve(false, saved));
        assertEquals("跨过 18:00 也不许被静默改回自动档",
                saved, BrightnessPolicy.resolve(true, saved));
    }

    @Test
    public void autoIsOnlyWhenTheSentinelIsStored() {
        assertTrue(BrightnessPolicy.isAuto(BrightnessPolicy.AUTO));
        assertFalse(BrightnessPolicy.isAuto(BrightnessPolicy.MIN_PERCENT));
        assertFalse(BrightnessPolicy.isAuto(BrightnessPolicy.MAX_PERCENT));
    }

    // ---------------- 3. 落盘重读 ----------------

    @Test
    public void defaultIsAutoWhenNothingWasEverSaved() {
        assertEquals(BrightnessPolicy.AUTO, settings.load());
        assertEquals(BrightnessPolicy.AUTO, new BrightnessSettings(
                SettingsStores.adapt(storage)).load());
    }

    @Test
    public void savedValueIsReadBackByAFreshInstance() {
        assertTrue(settings.saveAndVerify(73));
        BrightnessSettings reopened = new BrightnessSettings(SettingsStores.adapt(storage));
        assertEquals("换一个实例读回来还是那个值（等价于重启后仍在）",
                73, reopened.load());
    }

    @Test
    public void savingAutoIsReadBackAsAuto() {
        settings.save(40);
        assertTrue(settings.saveAuto());
        assertEquals(BrightnessPolicy.AUTO,
                new BrightnessSettings(SettingsStores.adapt(storage)).load());
    }

    @Test
    public void dirtyStoredValueIsClampedOnRead() {
        storage.putInt(BrightnessSettings.KEY_SCREEN_PERCENT, 900);
        assertEquals(BrightnessPolicy.MAX_PERCENT, settings.load());
        storage.putInt(BrightnessSettings.KEY_SCREEN_PERCENT, 5);
        assertEquals("比下限还低的手动值也要保留意图，只钳到下限",
                BrightnessPolicy.MIN_PERCENT, settings.load());
    }

    @Test
    public void negativeSentinelStaysAuto() {
        storage.putInt(BrightnessSettings.KEY_SCREEN_PERCENT, BrightnessPolicy.AUTO);
        assertEquals(BrightnessPolicy.AUTO, settings.load());
    }

    @Test
    public void writeGoesThroughCommitNotApply() {
        int before = prefs.getCommitCount();
        settings.save(58);
        assertEquals("车机熄火即断电：必须同步写闪存，一次操作一次 commit",
                before + 1, prefs.getCommitCount());
    }

    @Test
    public void memoryFallbackKeepsWorkingWithoutStorage() {
        BrightnessSettings memoryOnly = new BrightnessSettings(null);
        assertTrue(memoryOnly.saveAndVerify(35));
        assertEquals(35, memoryOnly.load());
    }
}
