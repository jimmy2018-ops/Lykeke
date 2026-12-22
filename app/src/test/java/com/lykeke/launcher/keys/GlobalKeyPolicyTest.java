package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么这一类值必须逐条测</b>：这是「会吃掉车主按键」的判定。
 * 判错一次的表现不是崩溃，而是「某个界面里按键突然没反应」——真车上极难复现、
 * 极难定位。所以 B1 里的八条规则在这里一条一个用例，边界（0 / 399 / 400ms、
 * repeatCount、UP、null 入参）也全部钉死。
 *
 * <p>纯 JVM：{@link GlobalKeyPolicy} 零 Android 依赖，连 {@code KeyEvent} 都不 import。
 */
public class GlobalKeyPolicyTest {

    /** 一个「应该被消费」的基线：开关开、后台、按下、未重复、非自家、无历史。 */
    private static GlobalKeyPolicy.Input consumable(int keyCode, int actionId) {
        return new GlobalKeyPolicy.Input(true, false, keyCode, actionId,
                GlobalKeyPolicy.ACTION_DOWN, 0, false, GlobalKeyPolicy.Input.NEVER);
    }

    // ---------------- 规则 1：默认关 ----------------

    @Test
    public void disabledSwitchPassesEverything() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                false, false, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_DOWN, 0, false, GlobalKeyPolicy.Input.NEVER);
        assertEquals("默认关：开关没打开就绝不接管任何键",
                GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(input));
    }

    @Test
    public void enabledSwitchWithMappedKeyIsConsumed() {
        assertEquals(GlobalKeyPolicy.Decision.CONSUME,
                GlobalKeyPolicy.decide(consumable(87, ICustomKeyManager.ACTION_HOME)));
    }

    // ---------------- 规则 2：自身广播 ----------------

    @Test
    public void selfBroadcastIsNeverHandled() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true, false, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_DOWN, 0, true, GlobalKeyPolicy.Input.NEVER);
        assertEquals("本应用自己发的媒体键绝不能回灌，否则死循环",
                GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(input));
    }

    // ---------------- 规则 3：本应用前台 ----------------

    @Test
    public void foregroundPassesToActivity() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true, true, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_DOWN, 0, false, GlobalKeyPolicy.Input.NEVER);
        assertEquals("前台交给 Activity 既有入口，这里再消费就是双执行",
                GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(input));
    }

    // ---------------- 规则 4：只认按下且未重复 ----------------

    @Test
    public void keyUpIsNeverConsumed() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true, false, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_UP, 0, false, GlobalKeyPolicy.Input.NEVER);
        assertEquals(GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(input));
    }

    @Test
    public void longPressRepeatIsNotConsumed() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true, false, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_DOWN, 1, false, GlobalKeyPolicy.Input.NEVER);
        assertEquals("长按连发不许重复执行动作", GlobalKeyPolicy.Decision.PASS,
                GlobalKeyPolicy.decide(input));
    }

    // ---------------- 规则 5：受保护键 ----------------

    @Test
    public void everyProtectedKeyPasses() {
        int[] protectedKeys = {3 /* HOME */, 4 /* BACK */, 82 /* MENU */,
                19, 20, 21, 22 /* DPAD_* */, 23 /* DPAD_CENTER */, 66 /* ENTER */};
        for (int keyCode : protectedKeys) {
            GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                    true, false, keyCode, ICustomKeyManager.ACTION_HOME,
                    GlobalKeyPolicy.ACTION_DOWN, 0, false, GlobalKeyPolicy.Input.NEVER);
            assertEquals("受保护键 " + keyCode + " 永不允许全局消费",
                    GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(input));
        }
    }

    @Test
    public void protectedKeySetIsExact() {
        assertTrue(GlobalKeyPolicy.isProtectedKey(4));
        assertTrue(GlobalKeyPolicy.isProtectedKey(3));
        assertTrue(GlobalKeyPolicy.isProtectedKey(82));
        assertTrue(GlobalKeyPolicy.isProtectedKey(22));
        assertFalse("媒体键不是受保护键（它由透传动作规则管）",
                GlobalKeyPolicy.isProtectedKey(87));
        assertFalse(GlobalKeyPolicy.isProtectedKey(27));
    }

    // ---------------- 规则 6：透传动作 ----------------

    @Test
    public void unmappedKeyPasses() {
        assertEquals("没配动作的键不该被吞",
                GlobalKeyPolicy.Decision.PASS,
                GlobalKeyPolicy.decide(consumable(200, ICustomKeyManager.ACTION_NONE)));
    }

    @Test
    public void nextAndPrevTrackActionsPassThrough() {
        assertEquals("下一曲必须透传给播放器，否则一次按键切两首",
                GlobalKeyPolicy.Decision.PASS,
                GlobalKeyPolicy.decide(consumable(87, ICustomKeyManager.ACTION_NEXT_TRACK)));
        assertEquals(GlobalKeyPolicy.Decision.PASS,
                GlobalKeyPolicy.decide(consumable(88, ICustomKeyManager.ACTION_PREV_TRACK)));
    }

    @Test
    public void passthroughActionSetIsExact() {
        assertTrue(GlobalKeyPolicy.isPassthroughAction(ICustomKeyManager.ACTION_NONE));
        assertTrue(GlobalKeyPolicy.isPassthroughAction(ICustomKeyManager.ACTION_NEXT_TRACK));
        assertTrue(GlobalKeyPolicy.isPassthroughAction(ICustomKeyManager.ACTION_PREV_TRACK));
        assertFalse("静音不在透传清单里（用户改派了就该全局生效）",
                GlobalKeyPolicy.isPassthroughAction(ICustomKeyManager.ACTION_MUTE));
        assertFalse(GlobalKeyPolicy.isPassthroughAction(ICustomKeyManager.ACTION_HOME));
    }

    // ---------------- 规则 7：350ms 去重 ----------------

    @Test
    public void sameKeyWithinDedupWindowPasses() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true, false, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_DOWN, 0, false, 100L);
        assertEquals("两条通道看到同一个键时只执行一次",
                GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(input));
    }

    @Test
    public void sameKeyOutsideDedupWindowIsConsumed() {
        GlobalKeyPolicy.Input input = new GlobalKeyPolicy.Input(
                true, false, 87, ICustomKeyManager.ACTION_HOME,
                GlobalKeyPolicy.ACTION_DOWN, 0, false, GlobalKeyPolicy.DEDUP_WINDOW_MS);
        assertEquals("过了窗口就是新的一下", GlobalKeyPolicy.Decision.CONSUME,
                GlobalKeyPolicy.decide(input));
    }

    @Test
    public void dedupWindowBoundaries() {
        assertTrue(GlobalKeyPolicy.withinDedupWindow(0L));
        assertTrue(GlobalKeyPolicy.withinDedupWindow(349L));
        assertFalse("350ms 整不在窗口内（窗口是左闭右开）",
                GlobalKeyPolicy.withinDedupWindow(350L));
        assertFalse("从没处理过不算在窗口内",
                GlobalKeyPolicy.withinDedupWindow(GlobalKeyPolicy.Input.NEVER));
        assertFalse("异常负值不能误判成「刚处理过」",
                GlobalKeyPolicy.withinDedupWindow(-99L));
    }

    @Test
    public void dedupWindowIs350Ms() {
        assertEquals(350L, GlobalKeyPolicy.DEDUP_WINDOW_MS);
    }

    // ---------------- 边界 ----------------

    @Test
    public void nullInputPasses() {
        assertEquals("拿不到入参就按最保守的方向放行",
                GlobalKeyPolicy.Decision.PASS, GlobalKeyPolicy.decide(null));
    }

    @Test
    public void outOfRangeActionIsStillConsumedIfNotPassthrough() {
        // 越界动作号不该在执行侧炸（CustomKeyManager 的 default 分支吃掉），
        // 但在策略侧它不是「透传」，所以仍然是 CONSUME —— 规则只认那三张清单
        assertEquals(GlobalKeyPolicy.Decision.CONSUME,
                GlobalKeyPolicy.decide(consumable(200, 99)));
    }

    @Test
    public void actionDownConstantMatchesAndroid() {
        // 常量是硬编码的（本类不许 import android.view.KeyEvent），必须与平台一致
        assertEquals(0, GlobalKeyPolicy.ACTION_DOWN);
        assertEquals(1, GlobalKeyPolicy.ACTION_UP);
    }
}
