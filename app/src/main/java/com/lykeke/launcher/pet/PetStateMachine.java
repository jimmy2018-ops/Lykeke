package com.lykeke.launcher.pet;

/**
 * 桌宠状态机（纯逻辑，零 Android 依赖，可 JVM 单测）。
 *
 * <p><b>输入</b>三样事实：现在有没有在播、距上次用户操作过了多久、有没有待展示的事件；
 * 另加一条<b>可选</b>的驾驶态（见 {@link #update} 的 {@code driving}）。<b>输出</b>两样：
 * 当前状态（{@link PetState}）与它在当前状态里待了多久（供皮肤算动画进度）。
 *
 * <p><b>四态的进入顺序是硬的</b>（自上而下，先命中者胜）：
 * <ol>
 *   <li>驾驶态 → 休眠（安全要求：行驶中不动、不分心）；</li>
 *   <li>事件未过期 → 提醒；</li>
 *   <li>正在播放 → 活动；</li>
 *   <li>长时间无操作 → 休眠；</li>
 *   <li>其余 → 待机。</li>
 * </ol>
 * 顺序本身就是要被钉住的东西：「有事件时正在播放」应该看到提醒而不是活动，
 * 「开着车」应该看到休眠而不是活动——这两条都有单测守着。
 *
 * <p><b>为什么不做成轮询线程</b>：本类<b>只回答「此刻是什么态」</b>，不持有 Timer、
 * 不 post 消息。谁来喂 {@code nowMs} 由调用方决定：屏幕上的 {@code PetView} 在跑动画时
 * 逐帧喂（本来就要刷新），停下之后就不再喂——没有动画就没有 tick，也就没有唤醒。
 * 休眠态的退出靠两条真实事件：用户碰了一下（{@link #remind(long)} 重置空闲计时），
 * 或播放态变了（调用方立刻重算一次）。<b>不靠定时器猜</b>。
 *
 * <p><b>空闲计时不在这里累加</b>：{@code idleMs} 是调用方用「现在 − 上次操作时间戳」
 * 算出来的差值，本类不存时间戳、不读时钟，因此单测里喂一个假数字就能验所有边界。
 */
public final class PetStateMachine {

    /**
     * 多久无操作进休眠。
     *
     * <p>90 秒：比一首歌的间隔长、比「车主在等红灯时看屏幕」短。这个数是本项目自定的，
     * 不来自任何外部来源。
     */
    public static final long SLEEP_AFTER_MS = 90_000L;

    /** 提醒态保持多久。一次扩散环从出生到消失正好走完，之后自动回落到别的态。 */
    public static final long ALERT_HOLD_MS = 2_400L;

    private PetState state = PetState.IDLE;

    /** 进入当前状态的那一刻；首次推进前为 {@code 0}，{@link #initialised} 区分。 */
    private long stateSinceMs;

    /** 提醒态的有效期截止时刻。{@code Long.MIN_VALUE} 表示从没提醒过。 */
    private long alertUntilMs = Long.MIN_VALUE;

    /** 是否已经推进过至少一次（决定 {@link #stateSinceMs} 要不要按第一次的时间戳落基）。 */
    private boolean initialised;

    /**
     * 推进一格并返回最新状态。
     *
     * @param nowMs   当前时刻（毫秒，单调递增即可；单测喂假值）
     * @param playing 现在有没有在播音乐
     * @param idleMs  距上次用户操作过了多久（毫秒；调用方负责算）
     * @param event   此刻有没有要提醒的事件（连接中 / 新通知）
     * @param driving 是否<b>确证</b>在行驶档；判不出来时传 false（见类注释与设计说明）
     * @return 推进后的状态，永不为 null
     */
    public PetState update(long nowMs, boolean playing, long idleMs, boolean event, boolean driving) {
        if (event) {
            alertUntilMs = nowMs + ALERT_HOLD_MS;
        }
        PetState next = resolve(nowMs < alertUntilMs, playing, idleMs, driving);
        if (next != state || !initialised) {
            // 换态才重置基准：动画进度从 0 开始，不会在换态的瞬间跳到一个莫名其妙的相位
            state = next;
            stateSinceMs = nowMs;
            initialised = true;
        }
        return state;
    }

    /**
     * 纯判定：给定三条事实该是什么状态。
     *
     * <p>拆出来是为了能在单测里直接枚举「播放 + 空闲 + 驾驶 + 提醒」的每种组合，
     * 不必走一遍状态机的时间线。
     *
     * @param alertActive 提醒是否还在有效期
     * @param playing     现在有没有在播
     * @param idleMs      距上次操作多久
     * @param driving     是否确证在行驶档
     * @return 状态，永不为 null
     */
    public static PetState resolve(boolean alertActive, boolean playing, long idleMs,
                                   boolean driving) {
        if (driving) {
            return PetState.SLEEPING;
        }
        if (alertActive) {
            return PetState.ALERT;
        }
        if (playing) {
            return PetState.ACTIVE;
        }
        if (idleMs >= SLEEP_AFTER_MS) {
            return PetState.SLEEPING;
        }
        return PetState.IDLE;
    }

    /** 当前状态。 */
    public PetState state() {
        return state;
    }

    /**
     * 当前状态已经持续多久。
     *
     * @param nowMs 当前时刻；小于进入时刻时按 0 处理（假时钟倒走也不会画成负相位）
     */
    public long elapsedIn(long nowMs) {
        return Math.max(0L, nowMs - stateSinceMs);
    }

    /**
     * 当前状态的动画进度：{@code 0 ≤ progress < cycleMs}。
     *
     * <p>皮肤只认这一个数：它决定呼吸到哪一档、节拍亮到几分、扩散环走到多远。
     *
     * @param nowMs 当前时刻
     */
    public long progressIn(long nowMs) {
        long cycle = state.cycleMs();
        if (cycle <= 0L) {
            return 0L;
        }
        return elapsedIn(nowMs) % cycle;
    }

    /**
     * 用户刚碰了一下：把提醒立刻点亮。
     *
     * <p>与 {@code update(..., event=true, ...)} 同义，只是把「有事件」这句话抽成一个方法名，
     * 供触摸 / 按键路径直接调用（那边不关心状态机的其余入参）。
     *
     * @param nowMs 当前时刻
     */
    public void remind(long nowMs) {
        alertUntilMs = nowMs + ALERT_HOLD_MS;
    }

    /** 清回出厂态（单测之间互不污染用）。 */
    void reset() {
        state = PetState.IDLE;
        stateSinceMs = 0L;
        alertUntilMs = Long.MIN_VALUE;
        initialised = false;
    }
}
