package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;

import com.lykeke.launcher.data.EcarxKeyCaptureSource;
import com.lykeke.launcher.data.test.FakeVendorInput;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 820A 厂商通道单测（纯 JVM，不加载厂商 jar）。
 *
 * <p>反射桥是接缝：这里注入假桥，覆盖真正容易写错的<b>降级路径</b>——
 * 「真机上能不能收到键」归真机验证，不在单测里假装。
 *
 * <p>锁住的契约：
 * <ul>
 *   <li>反射失败（{@code Class.forName} 抛）→ {@code available()} false、{@code start} 不抛、listener 零回调；</li>
 *   <li>探测结果缓存，不在每次按键时重试；</li>
 *   <li>接管为空（返回空数组）→ 不进回调态，{@code capturing()} false，Registry 继续降级；</li>
 *   <li>只取按下，抬起丢弃（否则列表出现成对重复行）；</li>
 *   <li>只登记诊断键集合，不整表接管；</li>
 *   <li>{@code stop} 交还控制权，未 start 时调用不抛、可重复调用；</li>
 *   <li><b>不可用时不残留 listener</b>；</li>
 *   <li><b>接管与交还用同一个 Proxy 实例</b>（厂商按对象身份登记，换对象撤不掉）。</li>
 * </ul>
 *
 * <p>最后两条走<b>真反射桥</b>：类名/方法名由构造参数注入，单测传 {@link FakeVendorInput}
 * 这组本地自造类型，于是代理身份缓存不再依赖厂商 jar 就能被覆盖。
 */
public class EcarxKeyCaptureSourceTest {

    /** 假反射桥：可配置 load/request 结果并记录调用。 */
    private static class FakeBridge implements EcarxKeyCaptureSource.VendorBridge {
        boolean loadResult;
        boolean requestResult;
        int loadCount;
        int requestCount;
        int abandonCount;
        int[] requestedKeys;
        EcarxKeyCaptureSource.Callback callback;
        EcarxKeyCaptureSource.Callback abandoned;

        @Override
        public boolean load() {
            loadCount++;
            return loadResult;
        }

        @Override
        public boolean request(int[] keys, EcarxKeyCaptureSource.Callback callback) {
            requestCount++;
            requestedKeys = keys;
            this.callback = callback;
            return requestResult;
        }

        @Override
        public void abandon(EcarxKeyCaptureSource.Callback callback) {
            abandonCount++;
            abandoned = callback;
        }
    }

    /** load 直接抛异常，模拟厂商类加载崩。 */
    private static class ExplodingBridge extends FakeBridge {
        @Override
        public boolean load() {
            throw new NoClassDefFoundError("com/ecarx/xui/adaptapi/input/Input");
        }
    }

    /** 记录收到的码值。 */
    private static class RecordingListener
            implements com.lykeke.launcher.domain.IKeyCaptureSource.Listener {
        final List<Integer> keys = new ArrayList<Integer>();

        @Override
        public void onKey(int keyCode) {
            keys.add(Integer.valueOf(keyCode));
        }
    }

    /** 只用来造反射桥的假 Context：{@code FakeVendorInput.create} 认它。 */
    private static final class BridgeContext extends ContextWrapper {
        BridgeContext() {
            super(null);
        }
    }

    private FakeBridge bridge;
    private RecordingListener listener;

    @Before
    public void setUp() {
        FakeVendorInput.reset();
        bridge = new FakeBridge();
        bridge.loadResult = true;
        bridge.requestResult = true;
        listener = new RecordingListener();
    }

    private EcarxKeyCaptureSource source() {
        // handler 传 null：不碰系统、同步回调，断言只看本层逻辑
        return new EcarxKeyCaptureSource(bridge, null);
    }

    @Test
    public void reflectionFailureDegradesToUnavailable() {
        ExplodingBridge exploding = new ExplodingBridge();
        EcarxKeyCaptureSource source = new EcarxKeyCaptureSource(exploding, null);

        assertFalse("反射失败一律当不可用，绝不外抛", source.available());
        source.start(listener);
        assertTrue("start 不抛，也不该有回调", listener.keys.isEmpty());
        assertFalse(source.capturing());
    }

    @Test
    public void loadFalseMeansUnavailableAndStartIsSafe() {
        bridge.loadResult = false;
        EcarxKeyCaptureSource source = source();

        assertFalse(source.available());
        source.start(listener);
        assertEquals("不可用就不该调 request", 0, bridge.requestCount);
        assertTrue(listener.keys.isEmpty());
        source.stop();
    }

    @Test
    public void probeResultIsCachedAndNotRetried() {
        EcarxKeyCaptureSource source = source();
        source.available();
        source.available();
        source.available();

        assertEquals("探测一次就够，不给老车机反复加载类的开销", 1, bridge.loadCount);
    }

    @Test
    public void emptyInterceptionIsTreatedAsFailure() {
        bridge.requestResult = false;
        EcarxKeyCaptureSource source = source();
        source.start(listener);

        assertFalse("一个键都没接管到就不算在收码", source.capturing());
        assertTrue("接管失败要把控制权交还系统", bridge.abandonCount >= 1);
        assertTrue(listener.keys.isEmpty());
    }

    @Test
    public void unavailableSourceDoesNotKeepTheListener() {
        bridge.loadResult = false;
        EcarxKeyCaptureSource source = source();
        source.start(listener);

        assertFalse(source.capturing());
        assertEquals("不可用就不该接管", 0, bridge.requestCount);
        assertNull("不可用时连回调对象都不该造出来", bridge.callback);
        source.stop();
        assertEquals("停的时候没有可撤的东西", 0, bridge.abandonCount);
    }

    @Test
    public void failedInterceptionDoesNotKeepTheListener() {
        bridge.requestResult = false;
        EcarxKeyCaptureSource source = source();
        source.start(listener);
        EcarxKeyCaptureSource.Callback rejected = bridge.callback;

        assertFalse(source.capturing());
        assertTrue("接管失败要交还控制权", bridge.abandonCount >= 1);
        assertSame("交还的必须是刚才申请的那个回调", rejected, bridge.abandoned);

        rejected.onKeyPressed(87);
        assertTrue("接管失败后不该留着 listener，回调也不能再转发", listener.keys.isEmpty());
    }

    @Test
    public void successfulStartMarksCapturingAndForwardsPresses() {
        EcarxKeyCaptureSource source = source();
        source.start(listener);

        assertTrue(source.capturing());
        bridge.callback.onKeyPressed(200087);
        assertEquals(1, listener.keys.size());
        assertEquals(Integer.valueOf(200087), listener.keys.get(0));
    }

    @Test
    public void releaseIsDropped() {
        EcarxKeyCaptureSource source = source();
        source.start(listener);
        bridge.callback.onKeyReleased(200087);

        assertTrue("抬起丢弃：诊断只看按下，否则列表成对重复", listener.keys.isEmpty());
    }

    @Test
    public void stopAbandonsAndSilencesListener() {
        EcarxKeyCaptureSource source = source();
        source.start(listener);
        EcarxKeyCaptureSource.Callback accepted = bridge.callback;
        source.stop();

        assertFalse(source.capturing());
        assertEquals(1, bridge.abandonCount);
        assertSame("交还的必须是接管时那个回调", accepted, bridge.abandoned);
        bridge.callback.onKeyPressed(87);
        assertTrue("停掉之后不再回调", listener.keys.isEmpty());
    }

    @Test
    public void stopBeforeStartDoesNotThrow() {
        EcarxKeyCaptureSource source = source();
        source.stop();
        source.stop();

        assertFalse(source.capturing());
        assertEquals("没接管过就不该调 abandon", 0, bridge.abandonCount);
    }

    @Test
    public void startIsIdempotentAndDoesNotStack() {
        EcarxKeyCaptureSource source = source();
        source.start(listener);
        source.start(listener);

        assertEquals("同一 listener 重复 start 不重登记接管，否则厂商通道会闪断",
                1, bridge.requestCount);
        assertEquals("也不该撤掉已经在跑的接管", 0, bridge.abandonCount);
    }

    @Test
    public void differentListenerReplacesWithoutStacking() {
        EcarxKeyCaptureSource source = source();
        source.start(listener);
        source.start(new RecordingListener());

        assertEquals("换 listener 要重新登记，但只保留一个", 2, bridge.requestCount);
        assertEquals("旧接管先撤掉", 1, bridge.abandonCount);
    }

    @Test
    public void nullListenerEqualsStop() {
        EcarxKeyCaptureSource source = source();
        source.start(listener);
        source.start(null);

        assertFalse(source.capturing());
        assertTrue(bridge.abandonCount >= 1);
    }

    @Test
    public void onlyDiagnosticKeysAreIntercepted() {
        source().start(listener);

        int[] keys = bridge.requestedKeys;
        assertTrue("必须登记诊断键", keys.length > 0);
        assertTrue("不能整表接管", keys.length < 50);
        assertTrue(contains(keys, 87));
        assertTrue(contains(keys, 88));
        assertTrue("厂商码要在接管范围内", contains(keys, 200087));
        assertTrue(contains(keys, 400001));
    }

    @Test
    public void requestThrowingIsSwallowed() {
        EcarxKeyCaptureSource.VendorBridge throwing = new FakeBridge() {
            @Override
            public boolean request(int[] keys, EcarxKeyCaptureSource.Callback callback) {
                throw new SecurityException("无平台签名");
            }
        };
        EcarxKeyCaptureSource source = new EcarxKeyCaptureSource(throwing, null);
        source.start(listener);

        assertFalse("厂商内部异常不能把诊断页弄崩", source.capturing());
        assertTrue(listener.keys.isEmpty());
    }

    @Test
    public void realBridgeWithoutVendorJarReportsUnavailable() {
        // 生产反射桥：JVM 上必然 Class.forName 失败，验证「没厂商 jar 也能编译且不崩」
        EcarxKeyCaptureSource source =
                new EcarxKeyCaptureSource(new ContextWrapper(null) {
                    @Override
                    public Context getApplicationContext() {
                        return this;
                    }
                });
        assertFalse("工程不打包 vendor jar，探测必然 false", source.available());
        source.start(listener);
        assertTrue(listener.keys.isEmpty());
    }

    @Test
    public void nullContextDoesNotCrash() {
        EcarxKeyCaptureSource source = new EcarxKeyCaptureSource((Context) null);
        assertFalse(source.available());
        source.stop();
        assertNull("没有实例也没有异常", null);
    }

    /**
     * <b>代理身份复用</b>：厂商侧按对象身份登记接管，{@code abandonKeysInterception}
     * 收到另一个代理对象是撤不掉的。
     *
     * <p>这里跑真 {@link EcarxKeyCaptureSource.ReflectionBridge}，把类名/方法名换成
     * 本地自造接口 {@link FakeVendorInput}，于是开发机上 {@code Class.forName} 也能成功，
     * 代理缓存路径被真正执行到。断言 request 与 abandon 收到<b>同一个</b>实例。
     */
    @Test
    public void bridgeReusesTheSameProxyForRequestAndAbandon() {
        EcarxKeyCaptureSource.ReflectionBridge real =
                new EcarxKeyCaptureSource.ReflectionBridge(new BridgeContext(),
                        FakeVendorInput.class.getName(), FakeVendorInput.Callback.class.getName(),
                        "create", "requestKeysInterception", "abandonKeysInterception");
        assertTrue("自造接口可加载，探测必须成功", real.load());

        EcarxKeyCaptureSource.Callback callback = new EcarxKeyCaptureSource.Callback() {
            @Override
            public void onKeyPressed(int keyCode) {
            }

            @Override
            public void onKeyReleased(int keyCode) {
            }
        };
        assertTrue("至少接管 1 个键", real.request(new int[]{87, 200087}, callback));
        real.abandon(callback);

        assertSame("接管与交还必须用同一个 Proxy 实例，换对象厂商侧撤不掉",
                FakeVendorInput.requested(), FakeVendorInput.abandoned());
        assertEquals("代理实例只造一次", 1, FakeVendorInput.distinctProxyCount());
        assertEquals("撤销一次", 1, FakeVendorInput.abandonCount());
    }

    /**
     * 代理实例<b>跨 request/abandon 复用</b>的更强断言：同一回调连续两次 request，
     * 厂商侧收到的必须是同一个对象（缓存被绕过就会变成两个）。
     */
    @Test
    public void bridgeKeepsTheSameProxyAcrossRepeatedRequests() {
        EcarxKeyCaptureSource.ReflectionBridge real =
                new EcarxKeyCaptureSource.ReflectionBridge(new BridgeContext(),
                        FakeVendorInput.class.getName(), FakeVendorInput.Callback.class.getName(),
                        "create", "requestKeysInterception", "abandonKeysInterception");
        real.load();

        EcarxKeyCaptureSource.Callback callback = new EcarxKeyCaptureSource.Callback() {
            @Override
            public void onKeyPressed(int keyCode) {
            }

            @Override
            public void onKeyReleased(int keyCode) {
            }
        };
        real.request(new int[]{87}, callback);
        Object first = FakeVendorInput.requested();
        real.request(new int[]{88}, callback);
        Object second = FakeVendorInput.requested();
        real.abandon(callback);

        assertSame("重复接管必须复用同一个 Proxy", first, second);
        assertSame("交还的也是它", first, FakeVendorInput.abandoned());
        assertEquals(1, FakeVendorInput.distinctProxyCount());
    }

    /** 代理回调要把厂商方法名派发到 {@code Callback}：按下/抬起转发，未登记方法给默认值。 */
    @Test
    public void bridgeProxyDispatchesToCallback() {
        EcarxKeyCaptureSource.ReflectionBridge real =
                new EcarxKeyCaptureSource.ReflectionBridge(new BridgeContext(),
                        FakeVendorInput.class.getName(), FakeVendorInput.Callback.class.getName(),
                        "create", "requestKeysInterception", "abandonKeysInterception");
        real.load();

        final List<Integer> presses = new ArrayList<Integer>();
        final List<Integer> releases = new ArrayList<Integer>();
        EcarxKeyCaptureSource.Callback callback = new EcarxKeyCaptureSource.Callback() {
            @Override
            public void onKeyPressed(int keyCode) {
                presses.add(Integer.valueOf(keyCode));
            }

            @Override
            public void onKeyReleased(int keyCode) {
                releases.add(Integer.valueOf(keyCode));
            }
        };
        real.request(new int[]{87}, callback);
        FakeVendorInput.press(200088);
        FakeVendorInput.release(200088);

        assertEquals(1, presses.size());
        assertEquals(Integer.valueOf(200088), presses.get(0));
        assertEquals("抬起也要派发到 onKeyReleased", 1, releases.size());
        assertEquals("没登记的方法名走默认值，不误派发",
                0, FakeVendorInput.unknown(200088));
    }

    /** 同一个 {@link EcarxKeyCaptureSource.Callback} 只造一个代理，重复 request 不叠加实例。 */
    @Test
    public void bridgeDoesNotCreateDuplicateProxiesForSameCallback() {
        EcarxKeyCaptureSource.ReflectionBridge real =
                new EcarxKeyCaptureSource.ReflectionBridge(new BridgeContext(),
                        FakeVendorInput.class.getName(), FakeVendorInput.Callback.class.getName(),
                        "create", "requestKeysInterception", "abandonKeysInterception");
        real.load();

        EcarxKeyCaptureSource.Callback callback = new EcarxKeyCaptureSource.Callback() {
            @Override
            public void onKeyPressed(int keyCode) {
            }

            @Override
            public void onKeyReleased(int keyCode) {
            }
        };
        real.request(new int[]{87}, callback);
        real.request(new int[]{88}, callback);
        real.abandon(callback);
        real.abandon(callback);

        assertEquals("同一回调只造一个代理", 1, FakeVendorInput.distinctProxyCount());
        assertEquals(2, FakeVendorInput.requestCount());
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
