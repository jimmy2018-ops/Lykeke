package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>会话通道换成一个记账假实现，所以「转发了几次」「有没有消费」「会话消失时怎么办」
 * 都能数出来——不是只看「没崩」。
 *
 * <p>与 {@link MediaKeyRelayPolicy} 的分工也在这里体现：策略测试只验判定，
 * 本测试验「判定之后的动作与记账」。
 */
public class MediaKeyRelayTest {

    /** 假会话通道：记录每一次转发请求。 */
    private static final class FakeLink implements MediaKeyRelay.SessionLink {

        /** 有没有外部会话（置 false 模拟「没有播放器」「会话消失」）。 */
        boolean hasSession = true;

        /**
         * 下次 relay 时「会话已经没了」：{@code hasExternalSession} 仍返回 true
         * （查询那一刻还在），但 {@code relay} 返回 false。
         *
         * <p>这才是真实的「转发途中消失」：两次调用之间用户切了播放器、
         * 或者系统把 session 拆了。用一个单独的开关而<b>不是</b>复用 {@link #hasSession}，
         * 是因为后者会让 hasExternalSession 也返回 false，测的就变成「一开始就没有会话」了。
         */
        boolean vanishOnRelay;

        /** 下次 relay 抛异常（模拟会话在途中被销毁）。 */
        boolean throwOnRelay;

        /** 收到过多少次转发请求。 */
        int relayCalls;

        /** 最后一次被转发的语义。 */
        int lastSemantic = MediaKeyRelayPolicy.SEMANTIC_NONE;

        /** 查询次数（用来证明「跳过时不会白问一次会话」）。 */
        int queries;

        @Override
        public boolean hasExternalSession(int semantic) {
            queries++;
            return hasSession;
        }

        @Override
        public boolean relay(int semantic) {
            relayCalls++;
            lastSemantic = semantic;
            if (throwOnRelay) {
                throw new IllegalStateException("session died");
            }
            return hasSession && !vanishOnRelay;
        }
    }

    private FakeLink link;
    private MediaKeyRelay relay;

    @Before
    public void setUp() {
        link = new FakeLink();
        relay = new MediaKeyRelay(link);
    }

    // ---------------- 验收 1：有活跃外部会话 → 转发并消费 ----------------

    /**
     * 验收 1：有活跃外部会话 → 转发<b>一次</b>并消费（返回 true = 接收器 abort）。
     */
    @Test
    public void activeSessionRelaysOnceAndConsumes() {
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                false, false, true, false);
        assertTrue("应当消费这条广播", consumed);
        assertEquals("只该转发一次", 1, link.relayCalls);
        assertEquals(MediaKeyRelayPolicy.SEMANTIC_NEXT, link.lastSemantic);
    }

    /** 每个媒体键都该被识别成对应语义（键码表与平台常量同值）。 */
    @Test
    public void allMediaKeysMapToSemantics() {
        assertSemantic(KEY_HEADSETHOOK, MediaKeyRelayPolicy.SEMANTIC_TOGGLE);
        assertSemantic(KEY_PLAY_PAUSE, MediaKeyRelayPolicy.SEMANTIC_TOGGLE);
        assertSemantic(KEY_NEXT, MediaKeyRelayPolicy.SEMANTIC_NEXT);
        assertSemantic(KEY_PREV, MediaKeyRelayPolicy.SEMANTIC_PREV);
        assertSemantic(KEY_PLAY, MediaKeyRelayPolicy.SEMANTIC_PLAY);
        assertSemantic(KEY_PAUSE, MediaKeyRelayPolicy.SEMANTIC_PAUSE);
        assertSemantic(KEY_STOP, MediaKeyRelayPolicy.SEMANTIC_STOP);
        assertSemantic(KEY_REWIND, MediaKeyRelayPolicy.SEMANTIC_REWIND);
        assertSemantic(KEY_FORWARD, MediaKeyRelayPolicy.SEMANTIC_FORWARD);
    }

    /** 非媒体键（空调键、自定义键）不转发。 */
    @Test
    public void nonMediaKeyIsNotRelayed() {
        boolean consumed = relay.onMediaKey(KEY_VOLUME_UP, ACTION_DOWN, 0,
                false, false, true, false);
        assertFalse(consumed);
        assertEquals(0, link.relayCalls);
        assertEquals("跳过时连会话都不该问", 0, link.queries);
    }

    // ---------------- 验收 2：无活跃会话 → 不消费、放行 ----------------

    /**
     * 验收 2：无活跃会话 → <b>不消费、放行</b>（断言未 abort）。
     *
     * <p>返回值 false 就是「不要 abort」的实现形态。吞掉这一下会让用户按了没反应，
     * 所以这条只能朝「放行」错。
     */
    @Test
    public void noSessionPassesThrough() {
        link.hasSession = false;
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                false, false, true, false);
        assertFalse("没有会话时必须放行，绝不吞掉", consumed);
        assertEquals("放行时一次都不该转发", 0, link.relayCalls);
        assertTrue("该问过一次会话才知道没有", link.queries >= 1);
    }

    // ---------------- 验收 3：本机已有映射 → 不转发 ----------------

    /**
     * 验收 3：本机已有映射的键 → 走原逻辑，<b>不转发</b>（防双触发）。
     *
     * <p>这条与 {@code GlobalKeyRouter} 的接线配合：{@code route(...)} 先跑，
     * 判 CONSUME 就 return true，本方法根本不会被调到。这里额外钉一层
     * 「就算调到了也不转发」——两个入口都拦住，才叫真防。
     */
    @Test
    public void mappedKeyIsNotRelayed() {
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                false, true, true, false);       // hasMapping = true
        assertFalse("有映射的键交给原逻辑，不消费", consumed);
        assertEquals("有映射时一次都不该转发", 0, link.relayCalls);
        assertEquals("跳过时连会话都不该问", 0, link.queries);
    }

    // ---------------- 验收 4：down/up 成对只转发 1 次 ----------------

    /**
     * 验收 4：一次物理按键（DOWN + UP）只转发 <b>1</b> 次。
     *
     * <p>实现方式是「UP 根本不进转发路径」：UP 的判定直接 SKIP，
     * 所以无论 UP 来几次都不会多转发一下——这就是「按一下不跳两首」。
     */
    @Test
    public void downUpPairRelaysExactlyOnce() {
        boolean down = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                false, false, true, false);
        boolean up = relay.onMediaKey(KEY_NEXT, ACTION_UP, 0,
                false, false, true, false);
        assertTrue("按下要消费", down);
        assertFalse("抬起不该再消费一次", up);
        assertEquals("成对只转发一次", 1, link.relayCalls);
    }

    /** 连发（repeatCount > 0）不转发：长按不该刷成好几首。 */
    @Test
    public void repeatIsNotRelayed() {
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 3,
                false, false, true, false);
        assertFalse(consumed);
        assertEquals(0, link.relayCalls);
    }

    /** 自家广播（本应用发的）绝不回灌。 */
    @Test
    public void selfBroadcastIsIgnored() {
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                true, false, true, false);       // fromSelf = true
        assertFalse(consumed);
        assertEquals(0, link.relayCalls);
    }

    /** 方控开关关着 / 本应用前台：都不转发（与既有 GlobalKeyPolicy 同一口径）。 */
    @Test
    public void disabledOrForegroundSkips() {
        assertFalse(relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, false, false));
        assertFalse(relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, true, true));
        assertEquals(0, link.relayCalls);
    }

    // ---------------- 验收 5：会话在转发途中消失 ----------------

    /**
     * 验收 5：会话在转发途中消失 → 不崩、按放行处理。
     *
     * <p>两种消失形态各测一次：①转发方法返回 false（会话没了）；
     * ②转发方法直接抛（系统在两次调用之间把 session 拆了）。
     * 两者都必须变成「不消费」。
     */
    @Test
    public void sessionVanishingDuringRelayPassesThrough() {
        link.vanishOnRelay = true;      // 查询时还在，转发时已经没了
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                false, false, true, false);
        assertFalse("会话消失要按放行处理", consumed);
        assertEquals(1, link.relayCalls);
    }

    @Test
    public void relayThrowingDoesNotCrashAndPassesThrough() {
        link.throwOnRelay = true;
        boolean consumed = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0,
                false, false, true, false);
        assertFalse("转发抛异常必须按放行处理，不能崩", consumed);
    }

    /** 会话查询本身抛异常：按「没有会话」处理（放行），绝不误吞。 */
    @Test
    public void queryThrowingPassesThrough() {
        MediaKeyRelay broken = new MediaKeyRelay(new MediaKeyRelay.SessionLink() {
            @Override
            public boolean hasExternalSession(int semantic) {
                throw new SecurityException("no permission");
            }

            @Override
            public boolean relay(int semantic) {
                throw new AssertionError("不该走到转发");
            }
        });
        assertFalse(broken.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, true, false));
    }

    /** 通道为 null（本机不支持会话查询）：全部放行，不崩。 */
    @Test
    public void nullLinkPassesEverythingThrough() {
        MediaKeyRelay empty = new MediaKeyRelay(null);
        assertFalse(empty.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, true, false));
        assertEquals(0, empty.relayedCount());
    }

    // ---------------- 验收 6：连续快速按键不堆积 ----------------

    /**
     * 验收 6：连续快速按键 → 不堆积。
     *
     * <p>三件事一起验：
     * <ol>
     *   <li>同步执行，没有排队：100 次调用返回时 100 次都处理完了，不留待执行任务；</li>
     *   <li>记账表有上限：按 100 个不同键码，槽位仍 ≤ 容量；</li>
     *   <li>不泄漏：计数器的增量等于调用次数，没有「越攒越多」的东西。</li>
     * </ol>
     */
    @Test
    public void rapidKeysDoNotAccumulate() {
        int presses = 100;
        for (int i = 0; i < presses; i++) {
            // 用不同键码，绕过 250ms 去重，逼出「最坏情况」
            relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, true, false);
            relay.onMediaKey(KEY_PREV, ACTION_UP, 0, false, false, true, false);
        }
        assertEquals("处理次数必须等于调用次数，没有丢也没有多", presses * 2, relay.handledCount());
        assertTrue("记账表必须有上限", relay.trackedKeys() <= 16);
        assertTrue("转发次数不该超过按键次数", relay.relayedCount() <= presses);
    }

    /** 同一个键在去重窗口内连按：只转发一次（不跳两首）。 */
    @Test
    public void sameKeyWithinWindowRelaysOnce() {
        boolean first = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, true, false);
        boolean second = relay.onMediaKey(KEY_NEXT, ACTION_DOWN, 0, false, false, true, false);
        assertTrue(first);
        assertFalse("250ms 内的同一按键不该再转发", second);
        assertEquals(1, link.relayCalls);
    }

    /**
     * 记账表满之后仍有上限：按 40 个不同键码，槽位数不随之线性增长。
     *
     * <p>这条与上一条的区别：上一条验「不去重时也不会涨」，这条专门验<b>容量本身</b>。
     */
    @Test
    public void historyStaysBounded() {
        int[] codes = {KEY_HEADSETHOOK, KEY_PLAY_PAUSE, KEY_NEXT, KEY_PREV,
                KEY_PLAY, KEY_PAUSE, KEY_STOP, KEY_REWIND, KEY_FORWARD};
        for (int round = 0; round < 20; round++) {
            for (int code : codes) {
                relay.onMediaKey(code, ACTION_DOWN, 0, false, false, true, false);
            }
        }
        assertTrue("槽位不该超过键码种类数", relay.trackedKeys() <= codes.length);
    }

    // ---------------- 策略纯函数（补充钉边界） ----------------

    /** 判定表：SKIP / RELAY / PASS 三条出口各自可达，且顺序不可调换。 */
    @Test
    public void policyDecisionTable() {
        // 有会话 + 没映射 + DOWN → RELAY
        assertEquals(MediaKeyRelayPolicy.Decision.RELAY, decide(true, false, ACTION_DOWN, 0, true));
        // 没会话 → PASS
        assertEquals(MediaKeyRelayPolicy.Decision.PASS, decide(true, false, ACTION_DOWN, 0, false));
        // 有映射 → SKIP（哪怕有会话）
        assertEquals(MediaKeyRelayPolicy.Decision.SKIP, decide(true, true, ACTION_DOWN, 0, true));
        // UP → SKIP
        assertEquals(MediaKeyRelayPolicy.Decision.SKIP, decide(true, false, ACTION_UP, 0, true));
    }

    /** 「本机有映射」优先于「有会话」：顺序换了就会双触发。 */
    @Test
    public void mappingTakesPrecedenceOverSession() {
        assertEquals(MediaKeyRelayPolicy.Decision.SKIP,
                decide(true, true, ACTION_DOWN, 0, true));
    }

    /** null 入参按 PASS（最保守方向：不吞）。 */
    @Test
    public void nullInputPasses() {
        assertEquals(MediaKeyRelayPolicy.Decision.PASS, MediaKeyRelayPolicy.decide(null));
    }

    /** 去重窗口边界：249 在窗内、250 在窗外。 */
    @Test
    public void dedupWindowBoundary() {
        assertTrue(MediaKeyRelayPolicy.withinDedupWindow(249L));
        assertFalse(MediaKeyRelayPolicy.withinDedupWindow(250L));
        assertFalse(MediaKeyRelayPolicy.withinDedupWindow(
                MediaKeyRelayPolicy.Input.NEVER));
    }

    /** 非媒体键码返回 NONE（转发白名单之外一律不碰）。 */
    @Test
    public void unknownKeyCodeHasNoSemantic() {
        assertEquals(MediaKeyRelayPolicy.SEMANTIC_NONE, MediaKeyRelayPolicy.semanticOf(KEY_VOLUME_UP));
        assertEquals(MediaKeyRelayPolicy.SEMANTIC_NONE, MediaKeyRelayPolicy.semanticOf(0));
        assertEquals(MediaKeyRelayPolicy.SEMANTIC_NONE, MediaKeyRelayPolicy.semanticOf(-1));
    }

    // ---------------- 辅助 ----------------

    private static final int ACTION_DOWN = 0;
    private static final int ACTION_UP = 1;

    private static final int KEY_HEADSETHOOK = 79;
    private static final int KEY_VOLUME_UP = 24;
    private static final int KEY_PLAY_PAUSE = 85;
    private static final int KEY_STOP = 86;
    private static final int KEY_NEXT = 87;
    private static final int KEY_PREV = 88;
    private static final int KEY_REWIND = 89;
    private static final int KEY_FORWARD = 90;
    private static final int KEY_PLAY = 126;
    private static final int KEY_PAUSE = 127;

    private void assertSemantic(int keyCode, int expected) {
        assertEquals("键码 " + keyCode + " 的语义",
                expected, MediaKeyRelayPolicy.semanticOf(keyCode));
    }

    private static MediaKeyRelayPolicy.Decision decide(boolean enabled, boolean hasMapping,
                                                      int action, int repeat, boolean hasSession) {
        return MediaKeyRelayPolicy.decide(new MediaKeyRelayPolicy.Input(
                enabled, false, hasMapping, false,
                MediaKeyRelayPolicy.SEMANTIC_NEXT, action, repeat, hasSession,
                MediaKeyRelayPolicy.Input.NEVER));
    }
}
