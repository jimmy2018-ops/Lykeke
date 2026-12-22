package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>对应派单的六条验收，一条一组：
 * <ol>
 *   <li>{@link #gapBelowMarginDoesNotTakeOver} —— 分差 &lt; 30 不夺权；</li>
 *   <li>{@link #gapAtOrAboveMarginTakesOver} —— 分差 ≥ 30 夺权；</li>
 *   <li>{@link #idleSessionLosesWeight} —— 停摆 5 秒后该会话降权；</li>
 *   <li>{@link #debounceBlocksASecondTakeoverWithinThreeSeconds} —— 夺权后 3 秒内再挑战不切；</li>
 *   <li>{@link #selfSessionNeverTakesOver} —— 本机会话不参与抢权；</li>
 *   <li>{@link #noCandidatesKeepsCurrentState} —— 无候选保持现状不崩。</li>
 * </ol>
 *
 * <p><b>全部用可控时钟</b>：每个用例都自己给 {@code nowMs}，一个 {@code sleep} 都没有，
 * 因此整类跑起来是毫秒级，而且「3 秒防抖」这种时间条件可以被精确构造。
 */
public class SessionArbiterTest {

    private static final String BT = "com.ecarx.btphone";
    private static final String QQ = "com.tencent.qqmusic";
    private static final String SELF = "com.lykeke.launcher";

    /** 时钟原点；用例都从这里往后推。 */
    private static final long T0 = 1_000_000L;

    private SessionArbiter arbiter;

    @Before
    public void setUp() {
        arbiter = new SessionArbiter();
    }

    // ---------- 验收 1：分差 < 30 不夺权 ----------

    /**
     * 分差 &lt; 30 不夺权（派单第一条验收）。
     *
     * <p><b>怎么构造出「挑战者更高但不够 30」</b>：A 在放（50）+ 停摆（-40）= 10；
     * B 在放（50）+ 前台（20）+ 停摆（-40）= 30。B 比 A 高 20，但仍 &lt; 30 → 不换。
     * 两个都在放、都停摆，唯一差别是 B 多一个「前台」——这正是车机上「前后台切换时的抖动」。
     */
    @Test
    public void gapBelowMarginDoesNotTakeOver() {
        long now = T0 + 10_000L;    // 两个候选都已停摆
        // A 先占位：在放 + 停摆 = 10
        candidate(arbiter, listOf(cand(BT, true, false, false, T0, false)), now);
        assertEquals(BT, arbiter.currentKey());
        assertEquals(10, arbiter.currentScore());

        // B：在放 + 前台 + 停摆 = 30；30 - 10 = 20 < 30 → 不切
        String winner = candidate(arbiter,
                listOf(cand(BT, true, false, false, T0, false),
                        cand(QQ, true, true, false, T0, false)), now);

        assertEquals("差 20 < 30 时不许换人", BT, winner);
        assertEquals("被驳回之后占位者与分数都不动", BT, arbiter.currentKey());
    }

    /** 边界值本身也要钉住：阈值常量必须是 30，且 29 不够、30 够。 */
    @Test
    public void takeoverMarginIsExactlyThirty() {
        assertEquals(30, SessionArbiter.TAKEOVER_MARGIN);
        assertFalse("29 < 30 必须判不够", 29 >= SessionArbiter.TAKEOVER_MARGIN);
        assertTrue("30 ≥ 30 必须判够", 30 >= SessionArbiter.TAKEOVER_MARGIN);
        assertEquals("防抖时长必须是 3 秒", 3000L, SessionArbiter.DEBOUNCE_MS);
        assertEquals("停摆窗口必须是 5 秒", 5000L, SessionScore.IDLE_MS);
    }

    // ---------- 验收 2：分差 ≥ 30 夺权 ----------

    @Test
    public void gapAtOrAboveMarginTakesOver() {
        // A：暂停 + 停摆（foreground 传 false，避免与「前台」这一维混在一起）= -40
        candidate(arbiter, listOf(cand(BT, false, false, false, T0, false)), T0);
        assertEquals(BT, arbiter.currentKey());

        // B：在放 + 活跃 = 60；60 - (-40) = 100 ≥ 30，且已过 3 秒防抖 → 夺权
        String winner = candidate(arbiter,
                listOf(cand(BT, false, false, false, T0, false),
                        cand(QQ, true, false, false, T0 + 4000L, false)), T0 + 4000L);

        assertEquals(QQ, winner);
        assertEquals(QQ, arbiter.currentKey());
    }

    @Test
    public void firstCandidateIsAdoptedWithoutTheMargin() {
        // 还没人占位时不需要 30 分差：那是「从无到有」，不是「从 A 抢到 B」
        assertEquals(BT, candidate(arbiter, listOf(cand(BT, false, true, false, T0, false)), T0));
    }

    // ---------- 验收 3：停摆 5 秒降权 ----------

    @Test
    public void idleSessionLosesWeight() {
        // 注意 foreground / focus 都传 false：本用例只量「在放 + 时间窗」这两维
        SessionCandidate playing = cand(BT, true, false, false, T0, false);

        int fresh = SessionScore.of(playing, T0);
        int stale = SessionScore.of(playing, T0 + SessionScore.IDLE_MS);
        int justBefore = SessionScore.of(playing, T0 + SessionScore.IDLE_MS - 1L);

        assertEquals("刚活跃：在放 + 最近活跃", SessionScore.W_PLAYING + SessionScore.W_RECENT, fresh);
        assertEquals("停摆 5 秒要掉 40 分：在放 - 停摆惩罚",
                SessionScore.W_PLAYING + SessionScore.W_IDLE_PENALTY, stale);
        assertEquals("差 1 毫秒还没停摆", SessionScore.W_PLAYING + SessionScore.W_RECENT, justBefore);
        assertTrue("停摆降权必须够大到能翻盘", stale < fresh);
        assertTrue("两个时间窗必须互斥：不能既加活跃又减停摆",
                SessionScore.W_RECENT > 0 && SessionScore.W_IDLE_PENALTY < 0);
    }

    @Test
    public void idleFlagMatchesTheFiveSecondWindow() {
        SessionCandidate c = cand(BT, true, false, false, T0, false);

        // 窗口边界靠分数验：差 1 毫秒还是「活跃 +10」，正好 5 秒换成「停摆 -40」
        assertEquals(SessionScore.W_PLAYING + SessionScore.W_RECENT,
                SessionScore.of(c, T0 + 4999L));
        assertEquals(SessionScore.W_PLAYING + SessionScore.W_IDLE_PENALTY,
                SessionScore.of(c, T0 + 5000L));
        // 时钟回拨（lastActive 在未来）：既不加活跃、也不罚停摆，保持中立
        assertEquals(SessionScore.W_PLAYING, SessionScore.of(c, T0 - 1L));
    }

    /**
     * 停摆 5 秒之后，一个暂停但活跃的会话要能顶上来——这是「降权有用」的实证。
     *
     * <p>分数算一遍：新会话 = 焦点 30 + 前台 20 + 活跃 10 = 60；
     * 旧会话（在放但停摆）= 50 - 40 = 10；差 50 ≥ 30，夺权。
     */
    @Test
    public void idlePlayingSessionYieldsToAnActivePausedOne() {
        candidate(arbiter, listOf(cand(BT, true, false, false, T0, false)), T0);
        assertEquals(BT, arbiter.currentKey());

        // 5 秒后蓝牙那个停摆了（还标着在放），QQ 刚活跃（暂停但前台 + 焦点）
        long now = T0 + 5000L;
        String winner = candidate(arbiter,
                listOf(cand(BT, true, false, false, T0, false),
                        cand(QQ, false, true, false, now, true)), now);

        assertEquals("停摆 + 有焦点前台的新会话要能顶上", QQ, winner);
    }

    // ---------- 验收 4：3 秒防抖 ----------

    /**
     * 夺权后 3 秒内再挑战 → 不切；过了 3 秒 → 允许切。
     *
     * <p>分数：A（暂停 + 停摆）= -40；B（在放 + 活跃）= 60 → 差 100，夺权成立。
     * 随后 C（在放 + 前台 + 焦点 + 活跃）= 110，比 B 当时的 60 高 50，够 30；
     * 唯一挡住它的就是防抖。
     */
    @Test
    public void debounceBlocksASecondTakeoverWithinThreeSeconds() {
        // A 占位（暂停 + 停摆）
        candidate(arbiter, listOf(cand(BT, false, false, false, T0, false)), T0);
        assertEquals(BT, arbiter.currentKey());

        // 时刻 T0+4000：B 大比分夺权成功（100 ≥ 30，且首占不设防抖）
        long first = T0 + 4000L;
        assertEquals(QQ, candidate(arbiter,
                listOf(cand(BT, false, false, false, T0, false),
                        cand(QQ, true, false, false, first, false)), first));

        // 防抖窗口内（只过了 2.9 秒）：就算 C 的分远高于 B 也不许换
        long tooSoon = first + SessionArbiter.DEBOUNCE_MS - 100L;
        assertEquals("3 秒内不许再换人", QQ, candidate(arbiter,
                listOf(cand(QQ, true, false, false, first, false),
                        cand("com.kugou.android", true, true, false, tooSoon, true)), tooSoon));

        // 过了 3 秒：允许换
        long after = first + SessionArbiter.DEBOUNCE_MS;
        assertEquals("过了防抖窗口就该能换", "com.kugou.android", candidate(arbiter,
                listOf(cand(QQ, true, false, false, first, false),
                        cand("com.kugou.android", true, true, false, after, true)), after));
    }

    /**
     * 首次占位<b>不</b>开启防抖窗口。
     *
     * <p>否则启动那一刻的第一次占位会把随后 3 秒内正确的切换全挡住——
     * 那正是「刚开机那几秒歌名不动」这类问题的来源。
     */
    @Test
    public void firstAdoptionDoesNotStartTheDebounceWindow() {
        long now = T0;
        candidate(arbiter, listOf(cand(BT, false, false, false, now, false)), now);
        // 10 毫秒后就有更高分的会话：首占没设防抖，因此允许切（差 100 ≥ 30）
        assertEquals(QQ, candidate(arbiter,
                listOf(cand(BT, false, false, false, now, false),
                        cand(QQ, true, false, false, now + 10L, false)), now + 10L));
    }

    // ---------- 验收 5：本机会话不参与抢权 ----------

    @Test
    public void selfSessionNeverTakesOver() {
        // 本机会话分最高（在放 + 前台 + 焦点 + 活跃 = 110），但它是自己 → 跳过
        String winner = candidate(arbiter,
                listOf(cand(SELF, true, true, true, T0, true),
                        cand(BT, false, true, false, T0, false)), T0);

        assertEquals("本机会话不许抢权", BT, winner);
    }

    @Test
    public void onlySelfSessionsLeaveTheSlotEmpty() {
        assertEquals(SessionArbiter.NONE, candidate(arbiter,
                listOf(cand(SELF, true, true, true, T0, true)), T0));
        assertEquals(SessionArbiter.NONE, arbiter.currentKey());
    }

    /** 本机会话不许把已经占位的外部会话挤掉。 */
    @Test
    public void selfSessionDoesNotEvictAnAdoptedOne() {
        candidate(arbiter, listOf(cand(BT, true, true, false, T0, false)), T0);
        assertEquals(BT, candidate(arbiter,
                listOf(cand(BT, true, true, false, T0, false),
                        cand(SELF, true, true, true, T0 + 4000L, true)), T0 + 4000L));
    }

    // ---------- 验收 6：无候选保持现状 ----------

    @Test
    public void noCandidatesKeepsCurrentState() {
        candidate(arbiter, listOf(cand(BT, true, true, false, T0, false)), T0);

        assertEquals(BT, arbiter.arbitrate(new ArrayList<SessionCandidate>(), T0 + 9000L));
        assertEquals(BT, arbiter.arbitrate(null, T0 + 9000L));
        assertEquals(BT, arbiter.currentKey());
    }

    @Test
    public void freshArbiterWithoutCandidatesStaysEmpty() {
        assertEquals(SessionArbiter.NONE, arbiter.arbitrate(null, T0));
        assertEquals(SessionArbiter.NONE, arbiter.currentKey());
    }

    // ---------- 其它行为 ----------

    @Test
    public void goneSessionFreesTheSlot() {
        candidate(arbiter, listOf(cand(BT, true, true, false, T0, false)), T0);
        arbiter.onGone(BT);
        assertEquals(SessionArbiter.NONE, arbiter.currentKey());
        // 腾出来之后新会话直接占位，不需要 30 分差
        assertEquals(QQ, candidate(arbiter, listOf(cand(QQ, false, true, false, T0, false)), T0));
    }

    @Test
    public void forceToBypassesMarginAndDebounce() {
        candidate(arbiter, listOf(cand(BT, true, true, false, T0, false)), T0);
        assertEquals(QQ, arbiter.forceTo(QQ, T0 + 10L));
        // 强制换人也记一次夺权时刻，随后的自动切换被防抖挡住
        assertEquals(QQ, candidate(arbiter,
                listOf(cand(QQ, false, true, false, T0, false),
                        cand(BT, true, true, false, T0 + 20L, true)), T0 + 20L));
    }

    @Test
    public void resetClearsEverything() {
        candidate(arbiter, listOf(cand(BT, true, true, false, T0, false)), T0);
        arbiter.reset();
        assertEquals(SessionArbiter.NONE, arbiter.currentKey());
        assertEquals("分数也要一起清掉", Integer.MIN_VALUE, arbiter.currentScore());
        // 清空之后新会话直接占位，不再受旧状态影响
        assertEquals(QQ, candidate(arbiter, listOf(cand(QQ, false, true, false, T0, false)), T0));
    }

    /** 同一会话连续喂进来不该反复计分改写（幂等）。 */
    @Test
    public void sameWinnerIsStable() {
        for (int i = 0; i < 5; i++) {
            assertEquals(BT, candidate(arbiter,
                    listOf(cand(BT, true, true, false, T0 + i, false)), T0 + i));
        }
    }

    // ---------- 采纳闸门（SessionSlot） ----------

    @Test
    public void onlyTheWinnerMayRewriteTheCurrentTrack() {
        SessionSlot slot = new SessionSlot();
        assertTrue(slot.shouldAdopt(BT, false, BT));
        assertFalse("不是赢家不许改写", slot.shouldAdopt(QQ, false, BT));
        assertFalse("本机会话不走这条路", slot.shouldAdopt(BT, true, BT));
        assertFalse("空 key 不许改写", slot.shouldAdopt("", false, BT));
        assertFalse("赢家为空时谁都不许改写", slot.shouldAdopt(BT, false, SessionArbiter.NONE));
    }

    @Test
    public void noteWinnerReportsOnlyRealChanges() {
        SessionSlot slot = new SessionSlot();
        assertTrue(slot.noteWinner(BT));
        assertFalse("同一个赢家不算换人", slot.noteWinner(BT));
        assertTrue(slot.noteWinner(QQ));
        // 换人之后只有新赢家能改写曲目
        assertTrue(slot.shouldAdopt(QQ, false, QQ));
        assertFalse(slot.shouldAdopt(BT, false, QQ));
        slot.reset();
        assertTrue("复位后要认新赢家", slot.noteWinner(BT));
    }

    // ---------- 脚手架 ----------

    private static SessionCandidate cand(String key, boolean playing, boolean recent,
                                         boolean self, long lastActiveMs, boolean focus) {
        // foreground 与 focus 都按入参给；recent 只是可读性，实际由时钟算
        return new SessionCandidate(key, playing, recent, self, lastActiveMs, focus);
    }

    private static List<SessionCandidate> listOf(SessionCandidate... cs) {
        List<SessionCandidate> list = new ArrayList<SessionCandidate>(cs.length);
        for (int i = 0; i < cs.length; i++) {
            list.add(cs[i]);
        }
        return list;
    }

    private static String candidate(SessionArbiter arbiter, List<SessionCandidate> list,
                                    long nowMs) {
        return arbiter.arbitrate(list, nowMs);
    }
}
