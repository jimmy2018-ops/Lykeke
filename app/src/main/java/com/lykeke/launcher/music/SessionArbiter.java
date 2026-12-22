package com.lykeke.launcher.music;

import java.util.List;

/**
 * 多通道播放态仲裁器（domain 层，纯逻辑 + 注入时钟，<b>零 {@code android.*} import</b>）。
 *
 * <p><b>它解决什么</b>：车机上同一时刻可能有好几个媒体会话（本机播放 / 蓝牙 / QQ 音乐 /
 * 网易云 / 车机自带音乐），谁该占据「当前播放态」这件事原来没有任何显式规则——
 * 系统给的列表顺序就是结论。本类把这条规则写成可解释、可测试的三条：
 *
 * <ol>
 *   <li><b>30 分差才夺权</b>：挑战者必须比现值高至少 {@value #TAKEOVER_MARGIN} 分才切。
 *       差得少就不切——这正是「两个会话分差不多时来回跳」的根因修复；
 *       {@link SessionScore} 里每一维的权重都≥10，所以 30 分相当于「整整领先一个强信号」。</li>
 *   <li><b>5 秒停摆降权</b>：距上次活动 ≥5 s 的会话在 {@link SessionScore} 里掉 40 分，
 *       从而掉到活跃会话之下。</li>
 *   <li><b>3 秒防抖</b>：一次夺权之后 {@value #DEBOUNCE_MS} 毫秒内不再换人。
 *       没有它，两个会话交替抢焦点时每次回调都会切，界面会抖成幻灯片。</li>
 * </ol>
 *
 * <p><b>本工程自己播的会话不参与抢权</b>：{@link SessionCandidate#self} 为真的候选
 * 直接跳过——否则本机播放会跟蓝牙互相抢，而它们其实是同一个用户的两种意图。
 * 本机播放的显示走既有链路，不经过本仲裁器。
 *
 * <p><b>时间从外面来</b>：所有方法都收 {@code nowMs}，本类不调 {@code System.currentTimeMillis()}。
 * 单测因此不需要 {@code sleep}，一条用例就能把「3 秒防抖」跑完。
 *
 * <p><b>线程</b>：本类不加锁，调用方保证同一时刻只有一个线程（生产实现走主线程会话回调）。
 */
public final class SessionArbiter {

    /** 挑战者必须领先这么多分才夺权（派单口径：30）。 */
    public static final int TAKEOVER_MARGIN = 30;

    /** 夺权之后的防抖时长：3 秒。 */
    public static final long DEBOUNCE_MS = 3000L;

    /** 没有候选（或全被过滤）时的结果 key。 */
    public static final String NONE = "";

    /** 当前占位的会话 key；{@link #NONE} 表示还没有人占。 */
    private String currentKey = NONE;

    /** 当前占位会话的分数。 */
    private int currentScore = Integer.MIN_VALUE;

    /** 上一次夺权的时刻；{@code Long.MIN_VALUE} 表示还没夺过权（不设防抖）。 */
    private long lastTakeoverMs = Long.MIN_VALUE;

    // ---------------- 对外 ----------------

    /** 当前占位会话的 key；没有人占时返回 {@link #NONE}。 */
    public String currentKey() {
        return currentKey;
    }

    /** 当前占位会话的分数；没有人占时返回 {@link Integer#MIN_VALUE}。 */
    public int currentScore() {
        return currentScore;
    }

    /**
     * 喂一批候选，返回<b>这次之后</b>该占位的会话 key。
     *
     * <p>三条规则按顺序判：本机过滤 → 分差 → 防抖。顺序不能换：
     * <ul>
     *   <li>先过滤本机：本机会话根本不该算进「挑战者分数」；</li>
     *   <li>再判分差：差不够就别往下走，以免「差不够但也没在防抖」时误判；</li>
     *   <li>最后判防抖：防抖是对「已经决定要换」的事再拖 3 秒。</li>
     * </ul>
     *
     * @param candidates 候选列表；null 或空表示没有候选
     * @param nowMs      当前单调时钟毫秒
     * @return 该占位的会话 key；没有候选时不崩，保持现状
     */
    public String arbitrate(List<SessionCandidate> candidates, long nowMs) {
        SessionCandidate best = bestOf(candidates, nowMs);
        if (best == null) {
            return currentKey;      // 无候选 → 保持现状（不崩、不清空）
        }
        int bestScore = SessionScore.of(best, nowMs);
        if (NONE.equals(currentKey)) {
            // 还没人占：先来者直接占。这不是「夺权」，因此**不**开启防抖窗口
            // （否则启动那一刻的第一次占位会把随后 3 秒内的正确切换全挡住）。
            return adopt(best, bestScore, nowMs, false);
        }
        // 当前会话的分数必须每轮重算：它可能已经停摆 / 暂停了，拿上次占位时的分数去比
        // 会让「挑战者明明领先很多」被判成不够（这是本类第一版的实际缺陷）。
        currentScore = scoreOf(candidates, currentKey, nowMs);
        if (best.key.equals(currentKey)) {
            currentScore = bestScore;
            return currentKey;
        }
        if (bestScore - currentScore < TAKEOVER_MARGIN) {
            return currentKey;      // 分差不够 → 不夺权
        }
        if (lastTakeoverMs != Long.MIN_VALUE && nowMs - lastTakeoverMs < DEBOUNCE_MS) {
            return currentKey;      // 3 秒防抖内 → 不换
        }
        return adopt(best, bestScore, nowMs, true);
    }

    /**
     * 强制换人（用户手动选了某个播放器时用）。
     *
     * <p>跳过 30 分差与防抖：用户的手动选择不该被自动规则驳回。
     *
     * @param key   目标会话 key；null 或空视为「清空」
     * @param nowMs 当前时钟（会记为一次夺权时刻，随后 3 秒自动切换被防抖挡住）
     * @return 换人后的 key
     */
    public String forceTo(String key, long nowMs) {
        String target = key == null ? NONE : key;
        if (target.equals(currentKey)) {
            return currentKey;
        }
        currentKey = target;
        currentScore = NONE.equals(target) ? Integer.MIN_VALUE : currentScore;
        lastTakeoverMs = nowMs;
        return currentKey;
    }

    /**
     * 会话消失（退出 / 被杀）：如果是当前占位者就清空。
     *
     * <p>清空之后下一次 {@link #arbitrate} 会让「先来者直接占」——不需要 30 分差，
     * 因为那是「从无到有」，不是「从 A 抢到 B」。
     *
     * @param key 消失的会话 key
     */
    public void onGone(String key) {
        if (key != null && key.equals(currentKey)) {
            currentKey = NONE;
            currentScore = Integer.MIN_VALUE;
        }
    }

    /** 复位到初始态（换车机 profile / 应用重启时用）。 */
    public void reset() {
        currentKey = NONE;
        currentScore = Integer.MIN_VALUE;
        lastTakeoverMs = Long.MIN_VALUE;
    }

    // ---------------- 内部 ----------------

    /** 当前分最高的候选；本机会话与 null 一律跳过。同分取列表里靠前的（系统给的顺序含最近活跃）。 */
    private static SessionCandidate bestOf(List<SessionCandidate> candidates, long nowMs) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        SessionCandidate best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < candidates.size(); i++) {
            SessionCandidate c = candidates.get(i);
            if (c == null || c.self) {
                continue;       // 本机会话：不参与抢权
            }
            int score = SessionScore.of(c, nowMs);
            if (score > bestScore) {
                best = c;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * 采纳挑战者并记账。
     *
     * @param best     新占位者
     * @param score    它的分数
     * @param nowMs    本次判定时刻
     * @param takeover true 表示这是一次真正的「夺权」，要开启 3 秒防抖；
     *                 false 表示是「从无到有」的首次占位，不设防抖
     * @return 新占位者 key
     */
    private String adopt(SessionCandidate best, int score, long nowMs, boolean takeover) {
        currentKey = best.key;
        currentScore = score;
        if (takeover) {
            lastTakeoverMs = nowMs;
        }
        return currentKey;
    }

    /**
     * 当前占位会话在这一轮候选里的分数。
     *
     * <p>当前会话可能已经停摆、暂停，甚至<a>不在候选列表里了</a>（列表还没刷新）。
     * 三种情况都按「它此刻只有这么点分」处理：不重算就会出现
     * 「挑战者领先 100 分仍被判不够」——因为对比的是占位那一刻的旧分数。
     *
     * @param candidates 本轮候选
     * @param key        当前占位 key
     * @param nowMs      当前时钟
     * @return 当前会话此刻的分数；不在候选里时返回 {@link Integer#MIN_VALUE}
     */
    private static int scoreOf(List<SessionCandidate> candidates, String key, long nowMs) {
        for (int i = 0; i < candidates.size(); i++) {
            SessionCandidate c = candidates.get(i);
            if (c != null && key.equals(c.key) && !c.self) {
                return SessionScore.of(c, nowMs);
            }
        }
        return Integer.MIN_VALUE;
    }
}
