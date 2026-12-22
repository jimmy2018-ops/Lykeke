package com.lykeke.launcher.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/**
 * 全局动作静态桥单测（纯 JVM）。
 *
 * <p>锁的是悬浮球那三项导航动作的<b>失败路径</b>：服务没开时 {@code deliver} 必须返回 false
 * 让调用方去弹提示，绝不能返回 true 假装成功——那是「点了没反应」的另一种写法。
 * {@code performGlobalAction} 本身归真机验证，这里用假执行器替换。
 *
 * <p>静态桥是进程级状态，每个用例前后都清掉，避免用例互相影响。
 */
public class GlobalActionBridgeTest {

    /** 记录收到的动作号，可按需返回失败或抛异常。 */
    private static final class FakePerformer implements GlobalActionBridge.Performer {
        int lastAction;
        int calls;
        boolean result = true;
        boolean throwing;

        @Override
        public boolean perform(int action) {
            calls++;
            lastAction = action;
            if (throwing) {
                throw new IllegalStateException("firmware 改过 AccessibilityService");
            }
            return result;
        }
    }

    /** 本用例登记过的执行器，tearDown 逐个撤销（静态桥是进程级状态）。 */
    private final java.util.List<GlobalActionBridge.Performer> attached =
            new java.util.ArrayList<GlobalActionBridge.Performer>();

    /** 登记一个假执行器并记下它，确保用例结束后一定撤销。 */
    private FakePerformer connect(FakePerformer fake) {
        GlobalActionBridge.attach(fake);
        attached.add(fake);
        return fake;
    }

    @After
    public void tearDown() {
        for (GlobalActionBridge.Performer fake : attached) {
            GlobalActionBridge.detach(fake);
        }
        attached.clear();
    }

    @Test
    public void unavailableUntilServiceConnects() {
        assertFalse("服务没连上时不可用", GlobalActionBridge.isAvailable());
        assertFalse("没服务时 deliver 必须返回 false，调用方才能弹提示",
                GlobalActionBridge.deliver(GlobalActionBridge.ACTION_BACK));
    }

    @Test
    public void attachMakesItAvailableAndForwardsAction() {
        FakePerformer fake = connect(new FakePerformer());

        assertTrue(GlobalActionBridge.isAvailable());
        assertTrue(GlobalActionBridge.deliver(GlobalActionBridge.ACTION_RECENTS));
        assertTrue("动作号要原样递给服务，映射成平台常量是服务那一层的事",
                fake.lastAction == GlobalActionBridge.ACTION_RECENTS);
    }

    @Test
    public void detachGoesBackToUnavailable() {
        FakePerformer fake = connect(new FakePerformer());
        GlobalActionBridge.detach(fake);
        attached.remove(fake);

        assertFalse("用户关掉无障碍开关后立刻不可用", GlobalActionBridge.isAvailable());
        assertFalse(GlobalActionBridge.deliver(GlobalActionBridge.ACTION_BACK));
    }

    @Test
    public void detachOfAnotherInstanceDoesNotDropTheLiveOne() {
        FakePerformer first = connect(new FakePerformer());
        FakePerformer second = connect(new FakePerformer());
        GlobalActionBridge.detach(first);       // 先连上的那个晚一步解绑

        assertTrue("解绑旧实例不该把新实例一起摘掉", GlobalActionBridge.isAvailable());
        GlobalActionBridge.deliver(GlobalActionBridge.ACTION_HOME);
        assertTrue(second.lastAction == GlobalActionBridge.ACTION_HOME);
        assertTrue("旧实例一次都不该被调到", first.calls == 0);
    }

    @Test
    public void rejectionIsReportedAsFailure() {
        FakePerformer fake = new FakePerformer();
        fake.result = false;
        connect(fake);

        assertFalse("系统拒绝时要如实返回 false，不能让调用方以为成功",
                GlobalActionBridge.deliver(GlobalActionBridge.ACTION_BACK));
    }

    @Test
    public void firmwareExceptionDoesNotPropagate() {
        FakePerformer fake = new FakePerformer();
        fake.throwing = true;
        connect(fake);

        assertFalse("厂商 ROM 抛异常时吞掉并返回 false，不带崩悬浮窗",
                GlobalActionBridge.deliver(GlobalActionBridge.ACTION_BACK));
    }

    @Test
    public void invalidActionIsRejectedWithoutTouchingService() {
        FakePerformer fake = connect(new FakePerformer());

        assertFalse(GlobalActionBridge.deliver(0));
        assertFalse(GlobalActionBridge.deliver(99));
        assertTrue("非法动作号不该递到服务上", fake.calls == 0);
    }

    @Test
    public void serviceClassMatchesManifestDeclaration() {
        // 数据层只以字符串记类名（不 import UI 包）；写错了就是「开关明明开着却永远置灰」
        assertTrue(GlobalActionBridge.SERVICE_CLASS.endsWith(".floatball.GlobalActionService"));
    }

    /**
     *
     * <p>判据取字段类型而不是跑一次 GC 看回收：GC 时机不受测试控制，靠它断言迟早会在某台
     * 机器上偶发失败；而「字段声明成 {@code WeakReference}」是能不能被回收的前提，改回强引用
     * 这条断言立刻红。行为侧（弱引用失效 → 不可用、{@code deliver} 返回 false）由
     * {@link #detachGoesBackToUnavailable} 与 {@link #unavailableUntilServiceConnects} 覆盖，
     * 两者走的是同一个 {@code current()} 判空口。
     */
    @Test
    public void holdsThePerformerThroughAWeakReference() throws Exception {
        java.lang.reflect.Field field =
                GlobalActionBridge.class.getDeclaredField("performerRef");
        assertTrue("静态字段要是 WeakReference，否则进程级静态字段会把已解绑的服务实例钉在内存里",
                java.lang.ref.WeakReference.class.isAssignableFrom(field.getType()));
    }
}
