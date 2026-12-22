package com.lykeke.launcher.music;

/**
 * 一个候选播放会话的原始事实（domain 层值对象，纯 Java，<b>零 {@code android.*} import</b>）。
 *
 * <p><b>为什么用「事实」而不是「会话对象」</b>：仲裁器要在 JVM 单测里把每一种组合跑一遍
 * （前台 / 后台、在放 / 暂停、本机 / 外部、刚活跃 / 停摆、有焦点 / 没焦点），
 * 而 {@code MediaController} 只在真机上有。把「读出来的几个布尔与时间戳」抽成值对象，
 * 判定逻辑就完全不依赖 Android，也就能用可控时钟逐格钉住。
 *
 * <p><b>它不认识谁是谁</b>：这里没有包名、没有曲名——仲裁只关心「该不该切」，
 * 切过去之后要显示什么由 {@link PlayingListener} 那条既有链路负责。
 * 因此本类不持有任何可能泄露用户内容的字段。
 */
public final class SessionCandidate {

    /**
     * 会话标识（稳定即可，生产实现传包名）。
     *
     * <p>只用于「是不是同一个会话」的相等判定与调试日志，<b>不参与打分</b>。
     */
    public final String key;

    /** 会话此刻是否在放（{@code STATE_PLAYING}）。 */
    public final boolean playing;

    /** 会话所属应用是不是在前台。 */
    public final boolean foreground;

    /** 是不是本工程自己起的会话（自己播的不能跟自己抢）。 */
    public final boolean self;

    /**
     * 最近一次活动的时刻（毫秒，单调时钟口径）。
     *
     * <p>「活动」= 播放态变化 / 元数据变化 / 会话被创建。停摆判定就靠它。
     */
    public final long lastActiveMs;

    /** 该会话此刻是否持有音频焦点。 */
    public final boolean hasAudioFocus;

    /**
     * @param key           会话标识（生产传包名）；null 或空串视为「无标识」
     * @param playing       是否在放
     * @param foreground    是否前台
     * @param self          是否本工程自己的会话
     * @param lastActiveMs  最近活动时刻（毫秒）
     * @param hasAudioFocus 是否持有音频焦点
     */
    public SessionCandidate(String key, boolean playing, boolean foreground, boolean self,
                            long lastActiveMs, boolean hasAudioFocus) {
        this.key = key == null ? "" : key;
        this.playing = playing;
        this.foreground = foreground;
        this.self = self;
        this.lastActiveMs = lastActiveMs;
        this.hasAudioFocus = hasAudioFocus;
    }

    @Override
    public String toString() {
        return "SessionCandidate{key=" + key
                + ", playing=" + playing
                + ", foreground=" + foreground
                + ", self=" + self
                + ", idleMs=" + lastActiveMs
                + ", focus=" + hasAudioFocus
                + '}';
    }
}
