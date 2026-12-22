package com.lykeke.launcher.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 * 热点执行器单测（P7 扩展）。
 *
 * <p>用一个假的 {@link IHotspotSwitch} 顶替真实 WifiManager，覆盖四件事：
 * <ol>
 *   <li><b>开 / 关</b>：ACTION_ON 调打开，ACTION_OFF 调关闭，不会反着来；</li>
 *   <li><b>幂等</b>：已经是目标状态时不重复调系统接口（老车机上重复开关会断网重连）；</li>
 *   <li><b>分档</b>：能力门说不支持时直接返回 false，一次系统接口都不碰——
 *       API 26+ 的降级提示靠的就是这条；</li>
 *   <li><b>失败不崩</b>：系统拒绝、类型不匹配、空任务一律 false，不抛异常。</li>
 * </ol>
 *
 * <p>能力门用 {@link CapabilityGate#forTest(int)} 注入系统版本，
 * 因此 API 19 / 25 / 26 的边界都能在 JVM 上直接验证，不需要真机。
 */
public class HotspotExecutorTest {

    /** 假 WifiManager：记录调用与当前状态，可配置成拒绝请求。 */
    private static final class FakeHotspotSwitch implements IHotspotSwitch {
        private boolean enabled;
        private boolean acceptRequests = true;
        private int setCalls;

        FakeHotspotSwitch(boolean initial) {
            this.enabled = initial;
        }

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public boolean setEnabled(boolean on) {
            setCalls++;
            if (!acceptRequests) {
                return false;
            }
            enabled = on;
            return true;
        }
    }

    private static HotspotExecutor executorAt(int sdkInt, IHotspotSwitch hotspot) {
        return new HotspotExecutor(hotspot, CapabilityGate.forTest(sdkInt));
    }

    private static ScheduledTask hotspotTask(boolean turnOn) {
        return ScheduledTask.hotspot("t-hot", 5, turnOn, "热点");
    }

    // ---------------- 正常开关 ----------------

    @Test
    public void turnsHotspotOnWhenActionIsOn() {
        FakeHotspotSwitch wifi = new FakeHotspotSwitch(false);
        HotspotExecutor executor = executorAt(19, wifi);

        assertTrue(executor.execute(null, hotspotTask(true)));
        assertTrue(wifi.enabled);
        assertEquals(1, wifi.setCalls);
        assertEquals(ScheduledTask.TYPE_TOGGLE_HOTSPOT, executor.type());
    }

    @Test
    public void turnsHotspotOffWhenActionIsOff() {
        FakeHotspotSwitch wifi = new FakeHotspotSwitch(true);
        HotspotExecutor executor = executorAt(19, wifi);

        assertTrue(executor.execute(null, hotspotTask(false)));
        assertFalse(wifi.enabled);
        assertEquals(1, wifi.setCalls);
    }

    /** 已经是目标状态：算成功但不重复调系统接口。 */
    @Test
    public void alreadyInTargetStateIsIdempotent() {
        FakeHotspotSwitch onWifi = new FakeHotspotSwitch(true);
        assertTrue(executorAt(19, onWifi).execute(null, hotspotTask(true)));
        assertEquals("已经是打开态，不该再调 setEnabled", 0, onWifi.setCalls);

        FakeHotspotSwitch offWifi = new FakeHotspotSwitch(false);
        assertTrue(executorAt(19, offWifi).execute(null, hotspotTask(false)));
        assertEquals("已经是关闭态，不该再调 setEnabled", 0, offWifi.setCalls);
    }

    // ---------------- 能力分档 ----------------

    /** API 19（CS11 安卓车机）是主力目标，热点必须可用。 */
    @Test
    public void api19SupportsHotspot() {
        assertTrue(CapabilityGate.forTest(19).can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        FakeHotspotSwitch wifi = new FakeHotspotSwitch(false);
        assertTrue(executorAt(19, wifi).execute(null, hotspotTask(true)));
    }

    /** API 25 是反射可用的最后一档。 */
    @Test
    public void api25StillSupportsHotspot() {
        assertTrue(CapabilityGate.forTest(25).can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
    }

    /** API 26 起 setWifiApEnabled 被移除：能力门置灰，执行器一次系统接口都不碰。 */
    @Test
    public void api26AndAboveDegradeWithoutTouchingWifi() {
        int[] unsupported = {26, 28, 31, 34};
        for (int sdk : unsupported) {
            FakeHotspotSwitch wifi = new FakeHotspotSwitch(false);
            HotspotExecutor executor = executorAt(sdk, wifi);

            assertFalse("API " + sdk + " 上热点任务应失败", executor.execute(null, hotspotTask(true)));
            assertEquals("API " + sdk + " 上不该调系统接口", 0, wifi.setCalls);
            assertFalse("API " + sdk + " 上不该改状态", wifi.enabled);
        }
    }

    /** 降级提示必须是人话，不能出现 API / SDK 字样。 */
    @Test
    public void unsupportedReasonIsHumanReadable() {
        String reason = CapabilityGate.forTest(26).reasonOf(ICapabilityGate.FEATURE_HOTSPOT_TETHER);
        assertFalse(reason.trim().isEmpty());
        assertFalse(reason.contains("API"));
        assertFalse(reason.contains("SDK"));
        assertTrue(reason.contains("热点"));
    }

    // ---------------- 失败与脏输入 ----------------

    @Test
    public void systemRejectionReturnsFalse() {
        FakeHotspotSwitch wifi = new FakeHotspotSwitch(false);
        wifi.acceptRequests = false;

        assertFalse(executorAt(19, wifi).execute(null, hotspotTask(true)));
        assertEquals(1, wifi.setCalls);
        assertFalse(wifi.enabled);
    }

    @Test
    public void nullTaskReturnsFalse() {
        FakeHotspotSwitch wifi = new FakeHotspotSwitch(false);
        assertFalse(executorAt(19, wifi).execute(null, null));
        assertEquals(0, wifi.setCalls);
    }

    /** 类型不匹配（启动应用任务误入热点执行器）时拒绝执行，不误开热点。 */
    @Test
    public void wrongTaskTypeReturnsFalse() {
        FakeHotspotSwitch wifi = new FakeHotspotSwitch(false);
        ScheduledTask appTask = new ScheduledTask("t-app", 5, "com.a", "com.a.Main", true, "地图");

        assertFalse(executorAt(19, wifi).execute(null, appTask));
        assertEquals(0, wifi.setCalls);
    }

    /** 平台实现拿不到 WifiManager 时返回 false，执行器据此判定失败。 */
    @Test
    public void missingPlatformSwitchReturnsFalse() {
        HotspotExecutor executor = new HotspotExecutor((IHotspotSwitch) null,
                CapabilityGate.forTest(19));
        assertFalse(executor.execute(null, hotspotTask(true)));
    }
}
