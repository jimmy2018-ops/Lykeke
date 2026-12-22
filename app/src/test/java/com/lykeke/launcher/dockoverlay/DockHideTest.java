package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ForegroundApp;
import com.lykeke.launcher.domain.IForegroundProbe;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;

/**
 *
 * <p>覆盖四件事：
 * <ol>
 *   <li><b>状态机新熔断</b>：命中隐藏名单时一律 {@code HIDDEN}，且与既有两条熔断互不干扰；</li>
 *   <li><b>节拍开关</b>：功能关着 / 名单为空时<b>一次都不起节拍</b>（老车机省电）；</li>
 *   <li><b>不可知一律不隐藏</b>：三态逐个验，这是派单的红线；</li>
 *   <li><b>落盘往返</b>：清单与开关分两个键，重启后都读得回来。</li>
 * </ol>
 */
public class DockHideTest {

    private InMemorySharedPreferences prefs;
    private DockHideSettings settings;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        settings = new DockHideSettings(SettingsStores.adapt(new StorageRepository(prefs)));
    }

    // ---------------- 1. 状态机：第三条熔断 ----------------

    @Test
    public void hiddenByPackageHidesTheWindowEvenWhenEnabled() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.expand();

        assertTrue("命中隐藏名单必须报告状态变化", state.setHiddenByPackage(true));

        assertEquals("命中名单时窗口一律不挂",
                DockOverlayState.MODE_HIDDEN, state.mode());
        assertFalse(state.canShow());
    }

    @Test
    public void clearingTheHiddenFlagBringsTheDockBack() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.setHiddenByPackage(true);

        assertTrue(state.setHiddenByPackage(false));

        assertEquals("退出那个应用后先给细横条，不直接甩一整行",
                DockOverlayState.MODE_COLLAPSED, state.mode());
        assertTrue(state.canShow());
    }

    @Test
    public void hiddenByPackageDefaultsToFalse() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        assertFalse("出厂不许自带隐藏", state.isHiddenByPackage());
        assertTrue("既不隐藏、本应用也不在前台，那就该显示", state.canShow());
    }

    @Test
    public void selfForegroundStillWinsOverTheNewRule() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.setSelfForeground(true);
        state.setHiddenByPackage(true);

        assertEquals(DockOverlayState.MODE_HIDDEN, state.mode());

        // 回到后台但名单仍命中：仍然不显示（两条熔断各自独立成立）
        state.setSelfForeground(false);
        assertEquals("两条熔断是「或」的关系，任一条成立就不显示",
                DockOverlayState.MODE_HIDDEN, state.mode());
    }

    @Test
    public void repeatedSameValueReportsNoChange() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.setHiddenByPackage(true);
        assertFalse("同值重复设置不该被当成状态变化", state.setHiddenByPackage(true));
    }

    /** 用户关掉 Dock 时，隐藏标记不参与的语义保持不变：关了就是不显示。 */
    @Test
    public void disablingStillHidesRegardlessOfTheNewFlag() {
        DockOverlayState state = new DockOverlayState();
        state.setEnabled(true);
        state.setHiddenByPackage(false);
        assertTrue(state.setEnabled(false));
        assertEquals(DockOverlayState.MODE_HIDDEN, state.mode());
    }

    // ---------------- 2. 节拍开关（省电） ----------------

    @Test
    public void tickOnlyWhenEnabledAndNonEmpty() {
        assertFalse("功能关着就不该起节拍", ForegroundHideTicker.shouldTick(false, false));
        assertFalse("功能关着、名单非空也不该起", ForegroundHideTicker.shouldTick(false, true));
        assertFalse("功能开着但名单空，同样不该起", ForegroundHideTicker.shouldTick(true, false));
        assertTrue("两条都成立才起", ForegroundHideTicker.shouldTick(true, true));
    }

    @Test
    public void tickIntervalIsSlowEnoughForAnOldHeadUnit() {
        assertTrue("节拍不许快于探测器 1 秒的硬节流，否则一半节拍是空转",
                ForegroundHideTicker.TICK_MS >= IForegroundProbe.MIN_QUERY_INTERVAL_MS);
        assertTrue("节拍太慢会让 Dock 在该让位时拖沓", ForegroundHideTicker.TICK_MS <= 5000L);
    }

    // ---------------- 3. 一拍（不可知一律不隐藏） ----------------

    @Test
    public void tickWithSelfForegroundSkipsTheSystemQuery() {
        CountingProbe probe = new CountingProbe(ForegroundApp.known("com.navi"));
        settings.setEnabled(true);
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        ForegroundHideTicker ticker = new ForegroundHideTicker(probe, settings);

        assertFalse("本应用在前台时 Dock 本来就不显示，不该再去问系统",
                ticker.tick(true));
        assertEquals("一次系统查询都不许发", 0, probe.calls);
    }

    @Test
    public void tickHidesWhenTheForegroundAppIsInTheList() {
        CountingProbe probe = new CountingProbe(ForegroundApp.known("com.navi"));
        settings.setEnabled(true);
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        ForegroundHideTicker ticker = new ForegroundHideTicker(probe, settings);

        assertTrue(ticker.tick(false));
        assertEquals(1, probe.calls);
        assertTrue(ticker.isHiddenByPackage());
        assertEquals(ForegroundApp.known("com.navi"), ticker.lastResult());
    }

    @Test
    public void tickKeepsShowingWhenNotInTheList() {
        CountingProbe probe = new CountingProbe(ForegroundApp.known("com.other"));
        settings.setEnabled(true);
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        ForegroundHideTicker ticker = new ForegroundHideTicker(probe, settings);

        assertFalse(ticker.tick(false));
        assertFalse(ticker.isHiddenByPackage());
    }

    @Test
    public void tickKeepsShowingForAllThreeCannottellStates() {
        settings.setEnabled(true);
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));

        ForegroundApp[] states = {
                ForegroundApp.notAuthorized(),
                ForegroundApp.unsupported(),
                ForegroundApp.unknown(),
        };
        for (ForegroundApp state : states) {
            ForegroundHideTicker ticker =
                    new ForegroundHideTicker(new CountingProbe(state), settings);
            assertFalse("状态 " + state + " 必须保持显示（宁可多显示，不可误隐藏）",
                    ticker.tick(false));
            assertEquals(state, ticker.lastResult());
        }
    }

    @Test
    public void tickWithNullProbeNeverHides() {
        settings.setEnabled(true);
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        ForegroundHideTicker ticker = new ForegroundHideTicker(null, settings);
        assertFalse("探测器没接上时一律不隐藏", ticker.tick(false));
    }

    @Test
    public void tickWithNullSettingsNeverHides() {
        ForegroundHideTicker ticker =
                new ForegroundHideTicker(new CountingProbe(ForegroundApp.known("com.navi")), null);
        assertFalse("配置没注入时一律不隐藏", ticker.tick(false));
    }

    @Test
    public void featureDisabledNeverHides() {
        CountingProbe probe = new CountingProbe(ForegroundApp.known("com.navi"));
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        // 开关保持默认（关）
        ForegroundHideTicker ticker = new ForegroundHideTicker(probe, settings);
        assertFalse("功能关着时不许隐藏", ticker.tick(false));
    }

    // ---------------- 4. 落盘 ----------------

    @Test
    public void defaultIsOffSoExistingUsersSeeNoChange() {
        assertFalse("默认关：升级后 Dock 的行为不能自己变", settings.isEnabled());
        assertEquals(DockHideSettings.DEFAULT_ENABLED, settings.isEnabled());
    }

    @Test
    public void enabledRoundTripsThroughStorage() {
        assertTrue(settings.setEnabled(true));
        DockHideSettings reopened = new DockHideSettings(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertTrue("重启后仍是开", reopened.isEnabled());
    }

    @Test
    public void hiddenPackagesRoundTripThroughStorage() {
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi", "com.video")));

        DockHideSettings reopened = new DockHideSettings(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertEquals(2, reopened.hiddenPackages().size());
        assertTrue(reopened.hiddenPackages().contains("com.navi"));
        assertTrue(reopened.hiddenPackages().contains("com.video"));
    }

    @Test
    public void listSurvivesTurningTheFeatureOffAndOn() {
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        settings.setEnabled(true);
        settings.setEnabled(false);
        settings.setEnabled(true);
        assertEquals("用户配过的名单不该因为开关翻两次就丢",
                1, settings.hiddenPackages().size());
    }

    @Test
    public void storedKeysAreTheContract() {
        settings.setEnabled(true);
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        assertEquals("dock_hide_enabled", DockHideSettings.KEY_ENABLED);
        assertEquals("dock_hide_packages", DockHideSettings.KEY_PACKAGES);
        assertTrue(prefs.getBoolean("dock_hide_enabled", false));
        assertEquals("com.navi", prefs.getString("dock_hide_packages", ""));
    }

    @Test
    public void nullStorageNeverCrashes() {
        DockHideSettings bare = new DockHideSettings(null);
        assertFalse(bare.isEnabled());
        assertFalse(bare.setEnabled(true));
        assertEquals(0, bare.hiddenPackages().size());
        assertFalse(bare.setHiddenPackages(new HashSet<String>(Arrays.asList("com.a"))));
        assertFalse(bare.shouldHideFor(ForegroundApp.known("com.a")));
    }

    @Test
    public void shouldHideForCombinesSwitchAndList() {
        settings.setHiddenPackages(new HashSet<String>(Arrays.asList("com.navi")));
        assertFalse("开关关着时名单不生效",
                settings.shouldHideFor(ForegroundApp.known("com.navi")));

        settings.setEnabled(true);
        assertTrue(settings.shouldHideFor(ForegroundApp.known("com.navi")));
        assertFalse(settings.shouldHideFor(ForegroundApp.known("com.other")));
        assertFalse(settings.shouldHideFor(null));
        assertFalse("不可知一律不隐藏",
                settings.shouldHideFor(ForegroundApp.notAuthorized()));
    }

    // ---------------- 测试替身 ----------------

    /** 记调用次数的假探测器。 */
    private static final class CountingProbe implements IForegroundProbe {

        private final ForegroundApp result;
        int calls;

        CountingProbe(ForegroundApp result) {
            this.result = result;
        }

        @Override
        public ForegroundApp current() {
            calls++;
            return result;
        }

        @Override
        public boolean isSupported() {
            return true;
        }

        @Override
        public boolean needsAuthorization() {
            return false;
        }
    }
}
