package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IKeyCaptureSource;
import com.lykeke.launcher.domain.KeyCaptureSourceRegistry;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 来源选优单测（纯 JVM，零 android 依赖）。
 *
 * <p>锁住四条硬规则（{@code 架构文档 §4.3}）：
 * <ol>
 *   <li>优先级 HardKeyManager（车控层）&gt; XUI 厂商 &gt; 无障碍 &gt; 前台；</li>
 *   <li>同一时刻<b>只启一个</b>来源——两个通道都开着会把同一个键记两遍；</li>
 *   <li>降级安全：所有后台来源都不可用时返回 FOREGROUND，页面沿用 F13 的前台路径。</li>
 *   <li>HardKeyManager 空接管（返回空数组）也要继续降级，不能把假来源写进状态行。</li>
 * </ol>
 *
 * <p>假来源只记调用次数，不碰任何平台 API。
 */
public class KeyCaptureSourceRegistryTest {

    /** 可控可用性 + 调用计数的假来源。 */
    private static class FakeSource implements IKeyCaptureSource {
        boolean available;
        int startCount;
        int stopCount;
        IKeyCaptureSource.Listener listener;

        FakeSource(boolean available) {
            this.available = available;
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public void start(IKeyCaptureSource.Listener listener) {
            startCount++;
            this.listener = listener;
        }

        @Override
        public void stop() {
            stopCount++;
            listener = null;
        }
    }

    /** 可用但启动后一个键都没接管到（厂商通道空数组场景）。 */
    private static class DeadSource extends FakeSource
            implements KeyCaptureSourceRegistry.Health {
        DeadSource() {
            super(true);
        }

        @Override
        public boolean capturing() {
            return false;
        }
    }

    /** 记录收到的码值。 */
    private static class RecordingListener implements IKeyCaptureSource.Listener {
        final List<Integer> keys = new ArrayList<Integer>();

        @Override
        public void onKey(int keyCode) {
            keys.add(Integer.valueOf(keyCode));
        }
    }

    private FakeSource hardKeyManager;
    private FakeSource vendor;
    private FakeSource accessibility;
    private boolean granted;

    @Before
    public void setUp() {
        hardKeyManager = new FakeSource(true);
        vendor = new FakeSource(true);
        accessibility = new FakeSource(true);
        granted = false;
    }

    private KeyCaptureSourceRegistry registry() {
        return new KeyCaptureSourceRegistry(hardKeyManager, vendor, accessibility,
                new KeyCaptureSourceRegistry.GrantProbe() {
                    @Override
                    public boolean granted() {
                        return granted;
                    }
                });
    }

    @Test
    public void picksHardKeyManagerWhenAllAvailable() {
        KeyCaptureSourceRegistry registry = registry();

        assertEquals(KeyCaptureSourceRegistry.SourceType.HARDKEY_MANAGER,
                registry.startBest(new RecordingListener()));
        assertEquals("HardKeyManager 启动一次", 1, hardKeyManager.startCount);
        assertEquals("XUI 厂商通道不该被启动", 0, vendor.startCount);
        assertEquals("无障碍不该被启动", 0, accessibility.startCount);
    }

    @Test
    public void fallsBackToVendorWhenHardKeyManagerMissing() {
        hardKeyManager.available = false;
        KeyCaptureSourceRegistry registry = registry();

        assertEquals(KeyCaptureSourceRegistry.SourceType.VENDOR,
                registry.startBest(new RecordingListener()));
        assertEquals("HardKeyManager 不可用就不启动", 0, hardKeyManager.startCount);
        assertEquals(1, vendor.startCount);
        assertEquals(0, accessibility.startCount);
    }

    @Test
    public void fallsBackToAccessibilityWhenVendorAlsoMissing() {
        hardKeyManager.available = false;
        vendor.available = false;
        KeyCaptureSourceRegistry registry = registry();

        assertEquals(KeyCaptureSourceRegistry.SourceType.ACCESSIBILITY,
                registry.startBest(new RecordingListener()));
        assertEquals(0, hardKeyManager.startCount);
        assertEquals(0, vendor.startCount);
        assertEquals(1, accessibility.startCount);
    }

    @Test
    public void fallsBackToForegroundWhenNothingAvailable() {
        hardKeyManager.available = false;
        vendor.available = false;
        accessibility.available = false;
        KeyCaptureSourceRegistry registry = registry();

        assertEquals(KeyCaptureSourceRegistry.SourceType.FOREGROUND,
                registry.startBest(new RecordingListener()));
        assertEquals(0, hardKeyManager.startCount);
        assertEquals(0, vendor.startCount);
        assertEquals(0, accessibility.startCount);
    }

    @Test
    public void onlyOneSourceIsStartedAtATime() {
        KeyCaptureSourceRegistry registry = registry();
        RecordingListener listener = new RecordingListener();
        registry.startBest(listener);
        registry.startBest(listener);
        registry.startBest(listener);

        assertEquals("同一 listener 重复选优不重启接管，否则厂商通道会闪断",
                1, hardKeyManager.startCount);
        assertEquals(0, vendor.startCount);
        assertEquals(0, accessibility.startCount);
    }

    @Test
    public void newListenerReplacesWithoutStacking() {
        KeyCaptureSourceRegistry registry = registry();
        registry.startBest(new RecordingListener());
        registry.startBest(new RecordingListener());

        assertEquals("换 listener 先停旧接管再起新的，只保留一个",
                2, hardKeyManager.startCount);
        assertEquals("旧接管被撤掉", 1, hardKeyManager.stopCount);
        assertEquals(0, vendor.startCount);
    }

    @Test
    public void switchStopsPreviousSourceExactlyOnce() {
        KeyCaptureSourceRegistry registry = registry();
        registry.startBest(new RecordingListener());
        hardKeyManager.available = false;          // HardKeyManager 中途失效，下次选优降级

        assertEquals(KeyCaptureSourceRegistry.SourceType.VENDOR,
                registry.startBest(new RecordingListener()));
        assertEquals("旧来源被停一次", 1, hardKeyManager.stopCount);
        assertEquals(1, vendor.startCount);
    }

    @Test
    public void stopStopsCurrentSourceAndIsIdempotent() {
        KeyCaptureSourceRegistry registry = registry();
        registry.startBest(new RecordingListener());

        registry.stop();
        assertEquals(1, hardKeyManager.stopCount);
        assertEquals(KeyCaptureSourceRegistry.SourceType.FOREGROUND, registry.getCurrentSource());

        registry.stop();
        assertEquals("重复 stop 不再调来源", 1, hardKeyManager.stopCount);
    }

    @Test
    public void emptyInterceptionOfHardKeyManagerFallsThrough() {
        hardKeyManager = new DeadSource();
        KeyCaptureSourceRegistry registry = registry();

        assertEquals("HardKeyManager 接管为空要继续降级到 XUI 厂商通道",
                KeyCaptureSourceRegistry.SourceType.VENDOR,
                registry.startBest(new RecordingListener()));
        assertEquals(1, hardKeyManager.startCount);
        assertEquals("启动即失败的来源要被撤掉", 1, hardKeyManager.stopCount);
        assertEquals(1, vendor.startCount);
    }

    @Test
    public void emptyInterceptionFallsThroughToAccessibility() {
        hardKeyManager.available = false;
        vendor = new DeadSource();
        KeyCaptureSourceRegistry registry = registry();

        assertEquals("接管为空要继续降级，不能把厂商通道写进状态行",
                KeyCaptureSourceRegistry.SourceType.ACCESSIBILITY,
                registry.startBest(new RecordingListener()));
        assertEquals(1, vendor.startCount);
        assertEquals("启动即失败的来源要被撤掉", 1, vendor.stopCount);
        assertEquals(1, accessibility.startCount);
    }

    @Test
    public void availableIsAskedBeforeStart() {
        final List<String> calls = new ArrayList<String>();
        IKeyCaptureSource vendorSpy = new FakeSource(true) {
            @Override
            public boolean available() {
                calls.add("available");
                return true;
            }

            @Override
            public void start(IKeyCaptureSource.Listener listener) {
                calls.add("start");
                super.start(listener);
            }
        };
        new KeyCaptureSourceRegistry(null, vendorSpy, null, null)
                .startBest(new RecordingListener());

        assertEquals(2, calls.size());
        assertEquals("先探测再启动", "available", calls.get(0));
        assertEquals("start", calls.get(1));
    }

    @Test
    public void availableThrowingIsTreatedAsUnavailable() {
        IKeyCaptureSource broken = new FakeSource(true) {
            @Override
            public boolean available() {
                throw new IllegalStateException("厂商类加载崩了");
            }
        };
        KeyCaptureSourceRegistry registry =
                new KeyCaptureSourceRegistry(null, broken, accessibility, null);

        assertEquals("探测异常要静默降级，不能把诊断页弄崩",
                KeyCaptureSourceRegistry.SourceType.ACCESSIBILITY,
                registry.startBest(new RecordingListener()));
        assertEquals(1, accessibility.startCount);
    }

    @Test
    public void startThrowingFallsThroughToNextSource() {
        IKeyCaptureSource broken = new FakeSource(true) {
            @Override
            public void start(IKeyCaptureSource.Listener listener) {
                throw new IllegalStateException("厂商服务拒绝");
            }
        };
        KeyCaptureSourceRegistry registry =
                new KeyCaptureSourceRegistry(null, broken, accessibility, null);

        assertEquals(KeyCaptureSourceRegistry.SourceType.ACCESSIBILITY,
                registry.startBest(new RecordingListener()));
        assertEquals(1, accessibility.startCount);
    }

    @Test
    public void nullListenerEqualsStop() {
        KeyCaptureSourceRegistry registry = registry();
        registry.startBest(new RecordingListener());

        assertEquals(KeyCaptureSourceRegistry.SourceType.FOREGROUND, registry.startBest(null));
        assertEquals(1, hardKeyManager.stopCount);
        assertEquals(0, vendor.startCount);
    }

    @Test
    public void listenerReceivesKeysFromTheSelectedSource() {
        RecordingListener listener = new RecordingListener();
        KeyCaptureSourceRegistry registry = registry();
        registry.startBest(listener);
        hardKeyManager.listener.onKey(200087);

        assertEquals(1, listener.keys.size());
        assertEquals(Integer.valueOf(200087), listener.keys.get(0));
    }

    @Test
    public void grantProbeDrivesTheGrantButton() {
        KeyCaptureSourceRegistry registry = registry();
        assertFalse(registry.accessibilityGranted());

        granted = true;
        assertTrue(registry.accessibilityGranted());
    }

    @Test
    public void missingProbeMeansNotGranted() {
        KeyCaptureSourceRegistry registry =
                new KeyCaptureSourceRegistry(hardKeyManager, vendor, accessibility, null);
        assertFalse("没有探测入口时按未授权处理，不抛", registry.accessibilityGranted());
    }

    @Test
    public void nullSourcesDegradeToForeground() {
        KeyCaptureSourceRegistry registry = new KeyCaptureSourceRegistry(null, null, null, null);
        assertEquals(KeyCaptureSourceRegistry.SourceType.FOREGROUND,
                registry.startBest(new RecordingListener()));
    }

    @Test
    public void priorityOrderIsHardKeyThenVendorThenAccessibilityThenForeground() {
        assertTrue("HardKeyManager 优先级最高",
                KeyCaptureSourceRegistry.PRIORITY_HARDKEY_MGR
                        > KeyCaptureSourceRegistry.PRIORITY_VENDOR);
        assertTrue("XUI 厂商通道次之",
                KeyCaptureSourceRegistry.PRIORITY_VENDOR
                        > KeyCaptureSourceRegistry.PRIORITY_ACCESSIBILITY);
        assertTrue("无障碍再次之",
                KeyCaptureSourceRegistry.PRIORITY_ACCESSIBILITY
                        > KeyCaptureSourceRegistry.PRIORITY_FOREGROUND);
    }

    /**
     * 优先级常量必须<b>真正驱动</b>选优：把两条通道的优先级对调，结果就得跟着反过来。
     *
     * <p>这条用例锁住「改常量就改行为」——若选优仍由写死的 if 链决定，这里会挂。
     */
    @Test
    public void priorityConstantsDriveTheSelection() {
        KeyCaptureSourceRegistry swapped = new KeyCaptureSourceRegistry(
                hardKeyManager, vendor, accessibility, null,
                KeyCaptureSourceRegistry.PRIORITY_ACCESSIBILITY,
                KeyCaptureSourceRegistry.PRIORITY_HARDKEY_MGR,
                KeyCaptureSourceRegistry.PRIORITY_VENDOR);

        assertEquals("对调优先级后 XUI 厂商通道先被选中",
                KeyCaptureSourceRegistry.SourceType.VENDOR,
                swapped.startBest(new RecordingListener()));
        assertEquals("XUI 厂商通道启动一次", 1, vendor.startCount);
        assertEquals("HardKeyManager 不该被启动", 0, hardKeyManager.startCount);
    }

    /** 生产构造用真常量，顺序与常量一致（HardKeyManager &gt; XUI 厂商 &gt; 无障碍）。 */
    @Test
    public void defaultConstructorUsesTheDocumentedPriority() {
        KeyCaptureSourceRegistry registry = registry();
        assertEquals("默认顺序由 PRIORITY_* 常量排出来",
                KeyCaptureSourceRegistry.SourceType.HARDKEY_MANAGER,
                registry.startBest(new RecordingListener()));
        assertEquals(1, hardKeyManager.startCount);
    }
}
