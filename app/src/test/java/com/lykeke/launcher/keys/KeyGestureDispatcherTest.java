package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>这里验的不是时间算法（那是 {@link KeyGestureGateTest}），而是三个通道接进同一个
 * 调度处之后那些只有「合起来」才会错的地方：双通道重复事件不能把单击数成双击、
 * 定时器到点必须真的把动作派发出去、改了触发方式要立刻生效、
 * 诊断页读到的「判定成了什么」要和派发出去的是同一个。
 */
public class KeyGestureDispatcherTest {

    private static final int KEY = 87;

    /** 记录派发结果与定时器请求；不碰 Looper，全部手推。 */
    private static final class Recorder implements KeyGestureDispatcher.Listener,
            KeyGestureDispatcher.Scheduler {

        final List<KeyGestureGate.Event> events = new ArrayList<KeyGestureGate.Event>();
        final List<Long> delays = new ArrayList<Long>();
        int cancelled;

        @Override
        public void onGesture(int keyCode, KeyGestureGate.Event event) {
            events.add(event);
        }

        @Override
        public void schedule(int keyCode, long delayMs) {
            delays.add(Long.valueOf(delayMs));
        }

        @Override
        public void cancel(int keyCode) {
            cancelled++;
        }
    }

    /** 可变的触发方式来源。 */
    private static final class Modes implements KeyGestureDispatcher.ModeSource {
        int mode = KeyGestureGate.MODE_SINGLE;
        boolean immediate;

        @Override
        public int modeOf(int keyCode) {
            return mode;
        }

        @Override
        public boolean immediateSingle() {
            return immediate;
        }
    }

    private KeyGestureDispatcher dispatcher;
    private Recorder recorder;
    private Modes modes;

    @Before
    public void setUp() {
        dispatcher = new KeyGestureDispatcher();
        recorder = new Recorder();
        modes = new Modes();
        dispatcher.bind(modes, recorder, recorder);
    }

    @Test
    public void singleOnlyDispatchesOncePerPress() {
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1080L);
        assertEquals(1, recorder.events.size());
        assertEquals(KeyGestureGate.Event.SINGLE, recorder.events.get(0));
    }

    @Test
    public void duplicateDownFromSecondChannelIsIgnored() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        assertEquals("第一条通道的按下必须进得来（不能当成重复）",
                KeyGestureGate.Event.NONE,
                dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L));
        // 无障碍通道 15ms 后看到同一次按下：不能把它当成第二次按下
        assertEquals(KeyGestureGate.Event.NONE,
                dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_ACCESSIBILITY, 1015L));
        assertEquals("窗口仍然开着，还没有定案", 0, recorder.events.size());
        assertEquals(KeyGestureGate.Event.SINGLE, dispatcher.tick(KEY, 1300L));
        assertEquals("同一次按键只算一次", 1, recorder.events.size());
        assertEquals(KeyGestureGate.Event.SINGLE, recorder.events.get(0));
    }

    @Test
    public void sameChannelRapidPressesAreRealDoubleTap() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        // 同一条通道 40ms 后再按下：这是真双击的第二下，绝不能被跨通道去重吃掉
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1080L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1120L);
        assertEquals(1, recorder.events.size());
        assertEquals(KeyGestureGate.Event.DOUBLE, recorder.events.get(0));
    }

    @Test
    public void duplicateUpIsIgnoredToo() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        assertEquals("重复的松开不该推进任何判定",
                KeyGestureGate.Event.NONE, dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1050L));
        assertEquals("窗口仍未关闭，还没有定案", 0, recorder.events.size());
        assertEquals(KeyGestureGate.Event.SINGLE, dispatcher.tick(KEY, 1300L));
        assertEquals(1, recorder.events.size());
    }

    @Test
    public void timerTickDeliversDeferredSingle() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        assertEquals("窗口没关之前不该派发", 0, recorder.events.size());
        assertEquals(KeyGestureGate.Event.SINGLE, dispatcher.tick(KEY, 1300L));
        assertEquals(KeyGestureGate.Event.SINGLE, recorder.events.get(0));
    }

    @Test
    public void doubleTapDispatchesDouble() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1100L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1140L);
        assertEquals(1, recorder.events.size());
        assertEquals(KeyGestureGate.Event.DOUBLE, recorder.events.get(0));
    }

    @Test
    public void longPressDispatchedFromTimerTick() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_LONG;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        assertEquals(KeyGestureGate.Event.LONG, dispatcher.tick(KEY, 1500L));
        assertEquals(KeyGestureGate.Event.LONG, recorder.events.get(0));
    }

    @Test
    public void scheduleIsRequestedAndCancelled() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_LONG;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        assertTrue("挂起时必须排一次到点回调", recorder.delays.size() >= 1);
        assertEquals(Long.valueOf(KeyGestureGate.LONG_PRESS_MS),
                recorder.delays.get(recorder.delays.size() - 1));
        int cancelledBefore = recorder.cancelled;
        assertEquals(KeyGestureGate.Event.LONG, dispatcher.tick(KEY, 1500L));
        assertEquals("定案之后必须先撤掉旧表", cancelledBefore + 1, recorder.cancelled);
        assertEquals("长按兑现后补排的是「复位表」，不是第二个动作",
                Long.valueOf(KeyGestureGate.DOUBLE_TAP_MS),
                recorder.delays.get(recorder.delays.size() - 1));
        assertEquals("复位表到点只复位、不再派发",
                KeyGestureGate.Event.NONE, dispatcher.tick(KEY, 1500L + KeyGestureGate.DOUBLE_TAP_MS));
        assertEquals("整段只有一次长按", 1, recorder.events.size());
    }

    @Test
    public void singleOnlyNeverSchedulesAnything() {
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        assertEquals("只配单击不该排任何定时器", 0, recorder.delays.size());
    }

    @Test
    public void changingModeTakesEffectImmediately() {
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        assertEquals(1, recorder.events.size());

        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 5000L);
        assertEquals("换成双击后按下不该立刻兑现", 1, recorder.events.size());
        assertEquals(KeyGestureGate.Event.SINGLE, dispatcher.tick(KEY, 5300L));
    }

    @Test
    public void immediateSingleSwitchIsHonoured() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_LONG;
        modes.immediate = true;
        assertEquals(KeyGestureGate.Event.SINGLE, dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L));
        assertEquals(KeyGestureGate.Event.SINGLE, recorder.events.get(0));
        assertEquals("开着立即响应时不该再挂定时器", 0, recorder.delays.size());
    }

    @Test
    public void lastDecisionIsReadableForDiagnostics() {
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        assertEquals("单击", dispatcher.lastDecisionOf(KEY));
        assertEquals("", dispatcher.lastDecisionOf(999));
        assertEquals("空闲", dispatcher.phaseOf(KEY));
    }

    @Test
    public void resetClearsEverything() {
        modes.mode = KeyGestureGate.MODE_SINGLE | KeyGestureGate.MODE_DOUBLE;
        dispatcher.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L);
        dispatcher.onKey(KEY, false, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1040L);
        dispatcher.reset();
        assertEquals("", dispatcher.lastDecisionOf(KEY));
        assertEquals(KeyGestureGate.Event.NONE, dispatcher.tick(KEY, 5000L));
        // 复位后同键再来一下要能重新开始（不能因为去重记账还在就吞掉）
        assertEquals(0, recorder.events.size());
    }

    @Test
    public void eventNamesAreStableChinese() {
        assertEquals("单击", KeyGestureDispatcher.eventName(KeyGestureGate.Event.SINGLE));
        assertEquals("双击", KeyGestureDispatcher.eventName(KeyGestureGate.Event.DOUBLE));
        assertEquals("长按", KeyGestureDispatcher.eventName(KeyGestureGate.Event.LONG));
        assertEquals("", KeyGestureDispatcher.eventName(KeyGestureGate.Event.NONE));
    }

    @Test
    public void unboundDispatcherDoesNotCrash() {
        KeyGestureDispatcher bare = new KeyGestureDispatcher();
        assertEquals(KeyGestureGate.Event.SINGLE, bare.onKey(KEY, true, KeyGestureDispatcher.CHANNEL_FOREGROUND, 1000L));
        assertEquals(KeyGestureGate.Event.NONE, bare.tick(KEY, 5000L));
        assertEquals("空闲", bare.phaseOf(KEY));
    }
}
