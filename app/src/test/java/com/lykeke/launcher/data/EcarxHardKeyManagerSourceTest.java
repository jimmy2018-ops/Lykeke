package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.IKeyCaptureSource;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * ECarXCarHardKeyManager 通道单测（纯 JVM，不加载厂商 jar）。
 *
 * <p>反射桥是接缝：这里注入假桥，覆盖真正容易写错的降级路径——
 * 「真机上能不能收到键」归真机验证，不在单测里假装。
 *
 * <p>锁住的契约：
 * <ul>
 *   <li>反射失败（Binder 拿不到）→ {@code available()} false、{@code start} 不抛、listener 零回调；</li>
 *   <li>探测结果缓存，不在每次按键时重试；</li>
 *   <li>接管为空（返回 false）→ 不进回调态，{@code capturing()} false，Registry 继续降级；</li>
 *   <li>只取按下（{@code onKeyPressed}），抬起（{@code onKeyReleased}）丢弃；</li>
 *   <li>只登记诊断键集合，不整表接管；</li>
 *   <li>{@code stop} 交还控制权，未 start 时调用不抛、可重复调用；</li>
 *   <li>不可用时不残留 listener；</li>
 *   <li>厂商通道 {@code onKeyPressed} 返回 boolean（false=不消费，不拦截给系统继续分发）。</li>
 * </ul>
 */
public class EcarxHardKeyManagerSourceTest {

    /** 假反射桥：可配置 load/request 结果并记录调用。 */
    private static class FakeBridge implements EcarxHardKeyManagerSource.VendorBridge {
        boolean loadResult;
        boolean requestResult;
        int loadCount;
        int requestCount;
        int abandonCount;
        int[] requestedKeys;
        EcarxHardKeyManagerSource.Callback callback;
        EcarxHardKeyManagerSource.Callback abandoned;

        @Override
        public boolean load() {
            loadCount++;
            return loadResult;
        }

        @Override
        public boolean request(int[] keys, EcarxHardKeyManagerSource.Callback callback) {
            requestCount++;
            requestedKeys = keys;
            this.callback = callback;
            return requestResult;
        }

        @Override
        public void abandon(EcarxHardKeyManagerSource.Callback callback) {
            abandonCount++;
            abandoned = callback;
        }
    }

    /** load 直接抛异常，模拟厂商类加载崩（非 820A 机型）。 */
    private static class ExplodingBridge extends FakeBridge {
        @Override
        public boolean load() {
            throw new RuntimeException("ServiceManager 不存在（非 820A 机型）");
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

    private FakeBridge bridge;
    private RecordingListener listener;

    @Before
    public void setUp() {
        bridge = new FakeBridge();
        bridge.loadResult = true;
        bridge.requestResult = true;
        listener = new RecordingListener();
    }

    private EcarxHardKeyManagerSource source() {
        // handler 传 null：不碰系统，同步回调，断言只看本层逻辑
        return new EcarxHardKeyManagerSource(bridge, null);
    }

    @Test
    public void reflectionFailureDegradesToUnavailable() {
        ExplodingBridge exploding = new ExplodingBridge();
        EcarxHardKeyManagerSource source = new EcarxHardKeyManagerSource(exploding, null);

        assertFalse("反射失败一律当不可用，绝不外抛", source.available());
        source.start(listener);
        assertTrue("start 不抛，也不该有回调", listener.keys.isEmpty());
        assertFalse(source.capturing());
    }

    @Test
    public void loadFalseMeansUnavailableAndStartIsSafe() {
        bridge.loadResult = false;
        EcarxHardKeyManagerSource source = source();

        assertFalse(source.available());
        source.start(listener);
        assertEquals("不可用就不该调 request", 0, bridge.requestCount);
        assertTrue(listener.keys.isEmpty());
        source.stop();
    }

    @Test
    public void probeResultIsCachedAndNotRetried() {
        EcarxHardKeyManagerSource source = source();
        source.available();
        source.available();
        source.available();

        assertEquals("探测一次就够，不给老车机反复加载类的开销", 1, bridge.loadCount);
    }

    @Test
    public void emptyInterceptionIsTreatedAsFailure() {
        bridge.requestResult = false;
        EcarxHardKeyManagerSource source = source();
        source.start(listener);

        assertFalse("一个键都没接管到就不算在收码", source.capturing());
        assertTrue("接管失败要把控制权交还系统", bridge.abandonCount >= 1);
        assertTrue(listener.keys.isEmpty());
    }

    @Test
    public void unavailableSourceDoesNotKeepTheListener() {
        bridge.loadResult = false;
        EcarxHardKeyManagerSource source = source();
        source.start(listener);

        assertFalse(source.capturing());
        assertEquals("不可用就不该接管", 0, bridge.requestCount);
        assertNull("不可用时 callback 对象不该造出来", bridge.callback);
        source.stop();
        assertEquals("没接管过就不该调 abandon", 0, bridge.abandonCount);
    }

    @Test
    public void failedInterceptionDoesNotKeepTheListener() {
        bridge.requestResult = false;
        EcarxHardKeyManagerSource source = source();
        source.start(listener);
        EcarxHardKeyManagerSource.Callback rejected = bridge.callback;

        assertFalse(source.capturing());
        assertTrue("接管失败要交还控制权", bridge.abandonCount >= 1);

        if (rejected != null) {
            rejected.onKeyPressed(87);
            assertTrue("接管失败后不该留着 listener，回调也不能再转发", listener.keys.isEmpty());
        }
    }

    @Test
    public void successfulStartMarksCapturingAndForwardsPresses() {
        EcarxHardKeyManagerSource source = source();
        source.start(listener);

        assertTrue(source.capturing());
        boolean consumed = bridge.callback.onKeyPressed(200087);
        assertFalse("不消费：让系统继续分发", consumed);
        assertEquals(1, listener.keys.size());
        assertEquals(Integer.valueOf(200087), listener.keys.get(0));
    }

    @Test
    public void releaseIsDropped() {
        EcarxHardKeyManagerSource source = source();
        source.start(listener);
        boolean consumed = bridge.callback.onKeyReleased(200087);

        assertFalse("抬起不消费", consumed);
        assertTrue("抬起丢弃：诊断只看按下，否则列表成对重复", listener.keys.isEmpty());
    }

    @Test
    public void stopAbandonsAndSilencesListener() {
        EcarxHardKeyManagerSource source = source();
        source.start(listener);
        EcarxHardKeyManagerSource.Callback accepted = bridge.callback;
        source.stop();

        assertFalse(source.capturing());
        assertEquals(1, bridge.abandonCount);
        assertSame("交还的必须是接管时那个 callback", accepted, bridge.abandoned);
        bridge.callback.onKeyPressed(87);
        assertTrue("停掉之后不再回调", listener.keys.isEmpty());
    }

    @Test
    public void stopBeforeStartDoesNotThrow() {
        EcarxHardKeyManagerSource source = source();
        source.stop();
        source.stop();

        assertFalse(source.capturing());
        assertEquals("没接管过就不该调 abandon", 0, bridge.abandonCount);
    }

    @Test
    public void startIsIdempotentAndDoesNotStack() {
        EcarxHardKeyManagerSource source = source();
        source.start(listener);
        source.start(listener);

        assertEquals("同一 listener 重复 start 不重登记接管，否则厂商通道会闪断",
                1, bridge.requestCount);
        assertEquals("也不该撤掉已经在跑的接管", 0, bridge.abandonCount);
    }

    @Test
    public void differentListenerReplacesWithoutStacking() {
        EcarxHardKeyManagerSource source = source();
        source.start(listener);
        source.start(new RecordingListener());

        assertEquals("换 listener 要重新登记，但只保留一个", 2, bridge.requestCount);
        assertEquals("旧接管先撤掉", 1, bridge.abandonCount);
    }

    @Test
    public void nullListenerEqualsStop() {
        EcarxHardKeyManagerSource source = source();
        source.start(listener);
        source.start(null);

        assertFalse(source.capturing());
        assertTrue(bridge.abandonCount >= 1);
    }

    @Test
    public void onlyDiagnosticKeysAreIntercepted() {
        source().start(listener);

        int[] keys = bridge.requestedKeys;
        assertNotNull("必须传键集合", keys);
        assertTrue("必须登记诊断键", keys.length > 0);
        assertTrue("不能整表接管", keys.length < 50);
        assertTrue(contains(keys, 87));
        assertTrue(contains(keys, 88));
        assertTrue("厂商码要在接管范围内", contains(keys, 200087));
        assertTrue(contains(keys, 400001));
    }

    @Test
    public void requestThrowingIsSwallowed() {
        EcarxHardKeyManagerSource.VendorBridge throwing = new FakeBridge() {
            @Override
            public boolean load() {
                return true;
            }

            @Override
            public boolean request(int[] keys, EcarxHardKeyManagerSource.Callback callback) {
                throw new SecurityException("无平台签名");
            }
        };
        EcarxHardKeyManagerSource source = new EcarxHardKeyManagerSource(throwing, null);
        source.start(listener);

        assertFalse("厂商内部异常不能把诊断页弄崩", source.capturing());
        assertTrue(listener.keys.isEmpty());
    }

    @Test
    public void cookieConstantIsCorrect() {
        // COOKIE_3rdAPP=1000：厂商文档要求，接管优先级低于 HiCar(1) 和系统UI(0)
        assertEquals(1000, EcarxHardKeyManagerSource.COOKIE_3RD_APP);
    }

    @Test
    public void serviceNameConstantMatchesECarXCarDoc() {
        // ECarXCar.SERVICE_NAME = "ecarxcar_service"（来源：REA JADX 分析 ecarx.car.apk）
        assertEquals("ecarxcar_service", EcarxHardKeyManagerSource.SERVICE_NAME);
    }

    @Test
    public void diagnosticKeysMatchEcarxSource() {
        // 两个通道的键集合必须对齐，否则方控码在 HardKeyManager 通道里收不到
        int[] hardKeyDiag = EcarxHardKeyManagerSource.DIAGNOSTIC_KEYS;
        int[] xcuiDiag = EcarxKeyCaptureSource.DIAGNOSTIC_KEYS;
        for (int key : xcuiDiag) {
            assertTrue("XCUI 诊断键 " + key + " 必须也在 HardKeyManager 键集合里",
                    contains(hardKeyDiag, key));
        }
    }

    private static boolean contains(int[] values, int target) {
        for (int value : values) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }
}
