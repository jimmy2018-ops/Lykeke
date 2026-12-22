package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;

import com.lykeke.launcher.data.KeyCaptureAccessibilitySource;
import com.lykeke.launcher.domain.IKeyCaptureSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 无障碍来源单测（纯 JVM）。
 *
 * <p>android 框架类在 JVM 上是桩（{@code returnDefaultValues = true}），所以
 * {@code Settings.Secure} 恒返回 null —— 这正是「未授权」分支，可直接断言。
 * 「真机上能不能收到键」归真机验证，这里锁的是本层可控的逻辑：
 * <ul>
 *   <li>缓冲：最新在前、最多 20 条、写满丢最旧；</li>
 *   <li>回放：{@code start} 时先回放缓冲；</li>
 *   <li>后台语义：{@code stop} 后 {@code deliver} 不回调，但缓冲继续累积；</li>
 *   <li>未 start 时 {@code stop()} / {@code deliver()} 均不抛；</li>
 *   <li>授权检测在无系统数据时返回 false，不崩。</li>
 * </ul>
 *
 * <p>静态桥是进程级状态，每个用例前后都清掉，避免用例互相影响。
 */
public class KeyCaptureAccessibilitySourceTest {

    /** 记录收到的码值。 */
    private static final class RecordingListener implements IKeyCaptureSource.Listener {
        final List<Integer> keys = new ArrayList<Integer>();

        @Override
        public void onKey(int keyCode) {
            keys.add(Integer.valueOf(keyCode));
        }
    }

    /** 假 Context：包名固定，其余系统服务由 android.jar 桩返回 null。 */
    private static final class StubContext extends ContextWrapper {
        StubContext() {
            super(null);
        }

        @Override
        public String getPackageName() {
            return "com.lykeke.launcher";
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }
    }

    private KeyCaptureAccessibilitySource source;
    private RecordingListener listener;

    @Before
    public void setUp() {
        KeyCaptureAccessibilitySource.resetForTest();   // 缓冲是进程级静态状态，用例之间必须归零
        source = new KeyCaptureAccessibilitySource(new StubContext());
        listener = new RecordingListener();
    }

    @After
    public void tearDown() {
        KeyCaptureAccessibilitySource.resetForTest();
    }

    @Test
    public void availableIsFalseWhenNotGranted() {
        assertFalse("JVM 上读不到已启用列表，按未授权处理", source.available());
        assertFalse(source.connected());
    }

    @Test
    public void enabledReturnsFalseWithoutSettingsData() {
        assertFalse(KeyCaptureAccessibilitySource.isEnabled(new StubContext()));
        assertFalse("null Context 也不抛", KeyCaptureAccessibilitySource.isEnabled(null));
    }

    @Test
    public void connectedServiceCountsAsGranted() {
        KeyCaptureAccessibilitySource.markConnected();
        assertTrue("服务真连上了就是已授权，不看字符串格式",
                KeyCaptureAccessibilitySource.isEnabled(new StubContext()));
    }

    @Test
    public void liveKeysReachTheListener() {
        source.start(listener);
        KeyCaptureAccessibilitySource.deliver(87);
        KeyCaptureAccessibilitySource.deliver(200087);

        assertEquals(2, listener.keys.size());
        assertEquals(Integer.valueOf(87), listener.keys.get(0));
        assertEquals(Integer.valueOf(200087), listener.keys.get(1));
    }

    @Test
    public void startReplaysBufferedKeysInTimeOrder() {
        KeyCaptureAccessibilitySource.deliver(87);       // 后台收到的两条（还没人听）
        KeyCaptureAccessibilitySource.deliver(88);

        source.start(listener);
        assertEquals("回放不算新按键，两条都该出现", 2, listener.keys.size());
        assertEquals("按时间先后回放，页面置顶插入后最新一条才会在顶部",
                Integer.valueOf(87), listener.keys.get(0));
        assertEquals(Integer.valueOf(88), listener.keys.get(1));
    }

    @Test
    public void bufferKeepsOnlyLatestTwenty() {
        for (int i = 1; i <= 25; i++) {
            KeyCaptureAccessibilitySource.deliver(i);
        }
        source.start(listener);

        assertEquals("缓冲上限 20 条", KeyCaptureAccessibilitySource.BUFFER_CAPACITY,
                listener.keys.size());
        assertEquals("最旧的 5 条被丢掉，回放从第 6 条开始",
                Integer.valueOf(6), listener.keys.get(0));
        assertEquals("最新一条最后交给页面（置顶插入后落在顶部）",
                Integer.valueOf(25), listener.keys.get(listener.keys.size() - 1));
    }

    @Test
    public void stopSilencesListenerButBufferKeepsGrowing() {
        source.start(listener);
        KeyCaptureAccessibilitySource.deliver(87);
        assertEquals(1, listener.keys.size());

        source.stop();
        KeyCaptureAccessibilitySource.deliver(88);
        assertEquals("停掉后不再回调", 1, listener.keys.size());

        RecordingListener reopened = new RecordingListener();
        source.start(reopened);
        assertTrue("后台按的键仍能回放出来", reopened.keys.contains(Integer.valueOf(88)));
    }

    @Test
    public void stopBeforeStartDoesNotThrow() {
        source.stop();
        KeyCaptureAccessibilitySource.deliver(87);
        assertTrue("没人在听时 deliver 不抛也不回调", listener.keys.isEmpty());
    }

    @Test
    public void nullListenerEqualsStop() {
        source.start(listener);
        source.start(null);
        KeyCaptureAccessibilitySource.deliver(87);

        assertTrue("start(null) 等价 stop", listener.keys.isEmpty());
    }

    @Test
    public void startIsIdempotent() {
        source.start(listener);
        source.start(listener);
        KeyCaptureAccessibilitySource.deliver(87);

        assertEquals("重复 start 不叠加回调", 1, listener.keys.size());
    }

    @Test
    public void capturingIsAlwaysTrueWhenGranted() {
        assertTrue("无障碍只要授权了就一直在收，不靠额外判定",
                source.capturing());
    }

    @Test
    public void disconnectKeepsBufferForReconnect() {
        KeyCaptureAccessibilitySource.markConnected();
        KeyCaptureAccessibilitySource.deliver(87);
        KeyCaptureAccessibilitySource.markDisconnected();

        source.start(listener);
        assertTrue("断开再连回来，后台缓冲仍在", listener.keys.contains(Integer.valueOf(87)));
    }
}
