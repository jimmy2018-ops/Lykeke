package com.lykeke.launcher.music;

/**
 * 单个会话的打分规则（domain 层，纯函数，<b>零 {@code android.*} import</b>）。
 *
 * <p><b>为什么需要显式打分</b>：{@code music/MusicSessionTracker} 与
 * {@code MediaSessionBridge} 原来只是「把系统给的会话列表里第一个能用的挑出来」，
 * 没有任何可解释的取舍。多通道并存（本机播放 / 蓝牙 / QQ 音乐 / 网易云同时开着会话）时，
 * 结果是「谁最后注册谁赢」，用户看到的是歌名莫名跳来跳去。
 *
 * <p><b>权重怎么定（写清理由，不是拍脑袋）</b>：
 * <table summary="weights">
 *   <tr><th>维度</th><th>分值</th><th>理由</th></tr>
 *   <tr><td>在放</td><td>+50</td><td>最强信号：没在放的不该盖住正在放的</td></tr>
 *   <tr><td>持有音频焦点</td><td>+30</td><td>系统已经裁决过谁该出声，尊重它</td></tr>
 *   <tr><td>前台</td><td>+20</td><td>用户此刻看着它，多半就是要它</td></tr>
 *   <tr><td>最近活跃（≤5 s）</td><td>+10</td><td>刚有过动作，比冷着的更可能是当前目标</td></tr>
 *   <tr><td>停摆 ≥5 s</td><td><b>-40</b></td><td>派单指定的「5 秒停摆降权」；-40 足以让一个在放但停摆的会话
 *       落到暂停但活跃的会话之下（50-40=10 &lt; 0+30+20）</td></tr>
 * </table>
 *
 * <p><b>为什么停摆是 -40 而不是 -10</b>：只要降权不足以跨过「30 分差才夺权」那条线，
 * 它就等于没写。停摆 5 秒后仍要能真正让位，降权幅度必须够大。
 *
 * <p><b>本机会话不参与打分</b>：见 {@link SessionArbiter}，本类只对外部会话打分。
 */
public final class SessionScore {

    /** 在放。 */
    public static final int W_PLAYING = 50;

    /** 持有音频焦点。 */
    public static final int W_FOCUS = 30;

    /** 前台。 */
    public static final int W_FOREGROUND = 20;

    /** 最近有动作（距上次活动 &lt; {@link #IDLE_MS}）。 */
    public static final int W_RECENT = 10;

    /** 停摆降权（距上次活动 ≥ {@link #IDLE_MS}）。 */
    public static final int W_IDLE_PENALTY = -40;

    /** 「停摆」的时间窗：5 秒（与派单口径一致）。 */
    public static final long IDLE_MS = 5000L;

    private SessionScore() {
    }

    /**
     * 给一个候选打分。
     *
     * <p><b>两个时间窗严格互补</b>：{@code [0, IDLE_MS)} 算活跃（+10），
     * {@code [IDLE_MS, ∞)} 算停摆（-40）。早先两维各写「≤ 5 s」与「≥ 5 s」，
     * 在正好 5 秒那一刻两者<b>同时成立</b>（+10 与 -40 一起算），
     * 分数既不是「活跃」也不是「停摆」，判据在边界上自相矛盾。
     *
     * @param c    候选；null 返回 {@link Integer#MIN_VALUE}（永不被选中）
     * @param nowMs 当前单调时钟毫秒
     * @return 分数（可为负）
     */
    public static int of(SessionCandidate c, long nowMs) {
        if (c == null) {
            return Integer.MIN_VALUE;
        }
        int score = 0;
        if (c.playing) {
            score += W_PLAYING;
        }
        if (c.hasAudioFocus) {
            score += W_FOCUS;
        }
        if (c.foreground) {
            score += W_FOREGROUND;
        }
        long idle = nowMs - c.lastActiveMs;
        if (idle >= 0L && idle < IDLE_MS) {
            score += W_RECENT;      // [0, 5s) 算活跃，与 [5s, ∞) 算停摆严格互补
        } else if (idle >= IDLE_MS) {
            score += W_IDLE_PENALTY;
        }
        // idle < 0（时钟回拨 / 注入值非法）：什么都不加，也不惩罚——拿不到可信时间就中立
        return score;
    }
}
