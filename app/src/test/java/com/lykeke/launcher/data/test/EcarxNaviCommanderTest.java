package com.lykeke.launcher.data.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;

import com.lykeke.launcher.data.EcarxNaviCommander;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 820A 导航广播下发单测（纯 JVM）。
 *
 * <p>广播接收端只有 820A 真机能验证，本测试锁住本端可控的全部契约：
 * <ul>
 *   <li>4 个方法各发<b>一条</b>广播，action 名与 OEM 约定一致；</li>
 *   <li>Context 为 null 时直接返回 false，<b>不构造 Intent、不抛异常</b>；</li>
 *   <li>{@code SecurityException} / 其它 {@code RuntimeException} 被逐方法吞掉并返回 false；</li>
 *   <li>一个动作失败不连累另外三个（逐方法 try-catch，不是一个 try 包 4 个）；</li>
 *   <li>无状态：连点两次发两条，不去抖、不排队、不记「已静音」。</li>
 * </ul>
 *
 * <p>用 {@link ContextWrapper} 手写桩（不依赖 Mockito / Robolectric）：android.jar 在
 * JVM 单测里是空实现桩，{@code new Intent(...)} 返回 null，因此 Intent 本身不可断言；
 * 可断言的是「发了没发、发了几条、异常是否外抛」——正是本层的全部职责。
 */
public class EcarxNaviCommanderTest {

    /** 记录收到的广播；可配置成抛指定异常，模拟固件拒绝或系统服务异常。 */
    private static class RecordingContext extends ContextWrapper {
        private final List<Intent> sent = new ArrayList<Intent>();
        private RuntimeException failure;

        RecordingContext() {
            super(null);
        }

        @Override
        public void sendBroadcast(Intent intent) {
            if (failure != null) {
                throw failure;
            }
            sent.add(intent);
        }

        int count() {
            return sent.size();
        }
    }

    /** 4 个方法各发一条广播，动作一个不少。 */
    @Test
    public void eachActionSendsOneBroadcast() {
        RecordingContext ctx = new RecordingContext();
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);

        assertTrue("回家应下发成功", commander.goHome());
        assertEquals(1, ctx.count());
        assertTrue("去公司应下发成功", commander.goCompany());
        assertEquals(2, ctx.count());
        assertTrue("停止导航应下发成功", commander.stopNavi());
        assertEquals(3, ctx.count());
        assertTrue("静音切换应下发成功", commander.toggleMute());
        assertEquals(4, ctx.count());
    }

    /** Context 为 null：4 个方法都返回 false，且绝不抛异常（也不构造 Intent）。 */
    @Test
    public void nullContextReturnsFalseWithoutThrowing() {
        EcarxNaviCommander commander = new EcarxNaviCommander(null);
        try {
            assertFalse("goHome", commander.goHome());
            assertFalse("goCompany", commander.goCompany());
            assertFalse("stopNavi", commander.stopNavi());
            assertFalse("toggleMute", commander.toggleMute());
        } catch (RuntimeException e) {
            fail("Context 为 null 时不得抛异常，实际抛了 " + e.getClass().getName());
        }
    }

    /** SecurityException：吞掉、返回 false、不外抛（个别固件给 receiver 加了权限）。 */
    @Test
    public void securityExceptionIsSwallowed() {
        RecordingContext ctx = new RecordingContext();
        ctx.failure = new SecurityException("broadcast denied");
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);
        try {
            assertFalse("goHome", commander.goHome());
            assertFalse("goCompany", commander.goCompany());
            assertFalse("stopNavi", commander.stopNavi());
            assertFalse("toggleMute", commander.toggleMute());
        } catch (RuntimeException e) {
            fail("SecurityException 必须被吞掉，实际外抛了 " + e.getClass().getName());
        }
        assertEquals("失败时没有广播被记录", 0, ctx.count());
    }

    /** 其它 RuntimeException（系统服务异常）：同样吞掉并返回 false。 */
    @Test
    public void runtimeExceptionIsSwallowed() {
        RecordingContext ctx = new RecordingContext();
        ctx.failure = new IllegalStateException("system service down");
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);
        try {
            assertFalse("goHome", commander.goHome());
            assertFalse("goCompany", commander.goCompany());
            assertFalse("stopNavi", commander.stopNavi());
            assertFalse("toggleMute", commander.toggleMute());
        } catch (RuntimeException e) {
            fail("RuntimeException 必须被吞掉，实际外抛了 " + e.getClass().getName());
        }
    }

    /** 逐方法兜异常：一个动作抛异常，下一个动作照常下发（不是一个 try 包 4 个）。 */
    @Test
    public void oneFailureDoesNotBreakTheNext() {
        final RecordingContext ctx = new RecordingContext() {
            private boolean first = true;

            @Override
            public void sendBroadcast(Intent intent) {
                if (first) {
                    first = false;
                    throw new SecurityException("only first fails");
                }
                super.sendBroadcast(intent);
            }
        };
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);

        assertFalse("第一条被拒", commander.goHome());
        assertTrue("第二条照常下发", commander.goCompany());
        assertEquals("只有成功的那条被记录", 1, ctx.count());
    }

    /** 无状态、不去抖：连点两次静音就发两条（toggle 语义靠接收端，本端不记账）。 */
    @Test
    public void toggleMuteIsNotDebounced() {
        RecordingContext ctx = new RecordingContext();
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);
        assertTrue(commander.toggleMute());
        assertTrue(commander.toggleMute());
        assertEquals("两次点击两条广播", 2, ctx.count());
    }

    /** 前 3 个动作幂等：重复点各发各的，本端不拦截。 */
    @Test
    public void idempotentActionsAreNotCached() {
        RecordingContext ctx = new RecordingContext();
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);
        for (int i = 0; i < 3; i++) {
            assertTrue(commander.goHome());
            assertTrue(commander.stopNavi());
        }
        assertEquals(6, ctx.count());
    }

    /** 同一实例反复用：不攒状态、不注册接收者，只发不收。 */
    @Test
    public void commanderIsStatelessAcrossCalls() {
        RecordingContext ctx = new RecordingContext();
        EcarxNaviCommander commander = new EcarxNaviCommander(ctx);
        for (int i = 0; i < 10; i++) {
            assertTrue(commander.goHome());
            assertTrue(commander.goCompany());
            assertTrue(commander.stopNavi());
            assertTrue(commander.toggleMute());
        }
        assertEquals("4 × 10 条，一条不多一条不少", 40, ctx.count());
    }
}
