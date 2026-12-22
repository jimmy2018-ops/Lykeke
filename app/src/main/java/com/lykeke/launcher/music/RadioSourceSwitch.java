package com.lykeke.launcher.music;

import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.radio.IRadioLink;
import com.lykeke.launcher.radio.RadioAvailability;

/**
 * 切到收音机这一档的异步时序（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <pre>
 * clearPlaybackState();   // 先把本工程的歌停掉
 * radio.connect();        // bindService 只是"请求已发出"
 * if (!radio.canControl()) { return UNAVAILABLE; }   // 紧跟同步查 → 首次必 IDLE
 * </pre>
 * 绑定是异步的：{@code connect()} 返回 true 只代表请求发出，能不能调要等
 * {@code onServiceConnected} 把等级推到 {@link RadioAvailability#LEVEL_READY}。
 * 同步查一次必然是 {@code LEVEL_IDLE}，于是<b>每台车第一次点收音机都失败</b>。
 * 更糟的是歌已经在那之前停了，失败路径又不回滚——用户看到的提示写着「已留在当前来源」，
 * 而实际上歌被杀了（P1-2）。
 *
 * <p><b>改成什么样</b>：把「发起连接 → 等结果 → 成功才切 / 失败就还原」写成一个小状态机。
 * 它只做三件事，其余交给 {@link Host}：
 * <ol>
 *   <li><b>发起</b>：先让上层把播放器<b>暂停</b>（不是释放——连不上还要接着播），
 *       再 {@code connect()}，然后挂回调等结果，同时起一个超时兜底；</li>
 *   <li><b>收口</b>：等级到 {@code READY} 才算成功，到 {@code MISMATCH} /
 *       超时 / {@code connect()} 当场返回 false 都算失败；</li>
 *   <li><b>防重入</b>：连接在途时再点一次返回 {@link #BUSY}，不重复 bind、不发第二份回调。</li>
 * </ol>
 *
 * <p><b>为什么播放器只是暂停而不是释放</b>：释放之后要重新起播就得知道「播的是哪一首、
 * 到第几秒」，那是另一份状态。暂停是可逆的，而收音机在「连接中」这一刻还没出声，
 * 短暂静音与「失败后歌被杀了」相比显然是更小的代价。
 *
 * <p><b>为什么超时是必须的</b>：{@code bindService} 在某些固件上会既不回调成功也不回调失败
 * （服务被禁用、系统资源紧张）。没有超时这一档，界面就永远停在「连接中…」，
 * 而用户的歌一直是暂停的——那比报错更糟。
 */
public final class RadioSourceSwitch implements IRadioLink.LevelListener {

    /** 一次 {@link #request()} 的即时结论。 */
    public static final int OK = 0;
    public static final int UNSUPPORTED = 1;
    public static final int UNAVAILABLE = 2;
    public static final int CONNECTING = 3;
    public static final int BUSY = 4;

    /**
     * 绑定超时（毫秒）。
     *
     * <p>实测车机上 {@code bindService} 一般 100~800ms 内回调；给到 5s 是留足老车机
     * 刚开机、系统服务还在起的时间，又短于「用户会以为卡死」的量级。
     */
    public static final long CONNECT_TIMEOUT_MS = 5000L;

    /** 上层要替它保管的两件事：本工程播放器的去留、以及切成功之后该做什么。 */
    public interface Host {
        /**
         * 刚发起连接：把本工程播放器<b>暂停</b>（不要释放）。
         *
         * @return 暂停之前它是不是在播——失败时要按这个值还原
         */
        boolean onConnecting();

        /**
         * 连接成功、可以切过去了：释放本工程播放器、占住音乐声道、把来源改成收音机。
         *
         * @param level 连接后的可用性等级（正常是 {@link RadioAvailability#LEVEL_READY}）
         */
        void onSwitched(int level);

        /**
         * 连接失败：来源<b>保持原样</b>，按 {@code wasPlaying} 把播放器还原。
         *
         * @param result      {@link #UNAVAILABLE}（本车机没有这个能力时不走这条路）
         * @param wasPlaying  {@link #onConnecting()} 当时的返回值
         */
        void onFailed(int result, boolean wasPlaying);

        /**
         * 用户在连接途中走了（切去别处 / 关页）：不报失败，只把播放器还回去。
         *
         * @param wasPlaying {@link #onConnecting()} 当时的返回值
         */
        void onCancelled(boolean wasPlaying);
    }

    /** 超时定时器（抽成接口才能在 JVM 单测里推进时间）。 */
    public interface Timer {
        void postDelayed(Runnable task, long delayMs);

        void cancel(Runnable task);
    }

    private final IRadioLink link;
    private final Timer timer;
    private final Host host;

    /** 超时任务：实例稳定，才能被 {@link Timer#cancel(Runnable)} 取消。 */
    private final Runnable timeoutTask = new Runnable() {
        @Override
        public void run() {
            fail();
        }
    };

    private boolean connecting;
    private boolean wasPlaying;
    /** 上一次收口是不是「切成功」——供同步回调的车机在 {@link #request()} 里当场回码。 */
    private boolean succeeded;

    /**
     *
     * <p>原先这里靠 {@code link.installed()}——那是一次独立的
     * {@code PackageManager.getPackageInfo} 查询，与
     * {@code CapabilityGate.FEATURE_RADIO_SERVICE}（{@code IPlatformProbe.hasRadioService()}）
     * 查的是同一件事、各查一遍。两份真相的后果是：探针在启动期查过一次并缓存，
     * 这里又实时查一次，某个固件上两次结论不一致时，界面按门置灰、切源却放行（或反过来）。
     * 现在只问门：门是启动期缓存，零开销，且与界面置灰同一口径。
     *
     * <p>为 null 时退回 {@code link.installed()}——预览 / 单测构造的假门不需要探针。
     */
    private final ICapabilityGate gate;

    /**
     * @param link  到收音机服务的连线；null 时一切请求都判 {@link #UNSUPPORTED}
     * @param timer 超时定时器；null 时退化成「不超时」（只在预览场景下可接受）
     * @param host  上层动作出口
     */
    public RadioSourceSwitch(IRadioLink link, Timer timer, Host host) {
        this(link, timer, host, null);
    }

    /**
     *
     * @param gate 能力门；null 时退回 {@code link.installed()}
     */
    public RadioSourceSwitch(IRadioLink link, Timer timer, Host host, ICapabilityGate gate) {
        this.link = link;
        this.timer = timer;
        this.host = host;
        this.gate = gate;
    }

    /**
     * 发起一次切换。
     *
     * <p><b>返回 {@link #CONNECTING} 不等于成功</b>：它只表示「请求已发出，结果稍后到」。
     * 界面必须据此显示「正在连接…」，真正的结论由 {@link Host#onSwitched} /
     * {@link Host#onFailed} 给。
     *
     * @return {@link #OK}（已切过去）/ {@link #CONNECTING}（等结果）/ {@link #BUSY}
     *         （上一次还没收口，本次忽略）/ {@link #UNSUPPORTED} / {@link #UNAVAILABLE}
     */
    public int request() {
        if (host == null) {
            return UNAVAILABLE;
        }
        if (connecting) {
            return BUSY;
        }
        if (link == null || !hasRadioService()) {
            return UNSUPPORTED;
        }
        // 已经连着（上一次切过去过、或绑着没断）：不必再走一遍连接与等待
        if (link.canControl()) {
            host.onSwitched(link.level());
            return OK;
        }
        wasPlaying = host.onConnecting();
        connecting = true;
        succeeded = false;
        link.setListener(this);
        if (!connecting) {
            // setListener 会立刻回一次当前等级；描述符不符的那档当场就判了失败
            return UNAVAILABLE;
        }
        if (!link.connect()) {
            fail();
            return UNAVAILABLE;
        }
        if (!connecting) {
            // 同步就连上的车机（部分固件在 bindService 内部就回调 onServiceConnected）：
            // 结果已经在 connect() 里收口了，不能再回 CONNECTING 让界面白等一轮。
            return succeeded ? OK : UNAVAILABLE;
        }
        if (timer != null) {
            timer.postDelayed(timeoutTask, CONNECT_TIMEOUT_MS);
        }
        return CONNECTING;
    }

    /** 连接是否还在途（界面据此显示「连接中…」，测试据此断言防重入）。 */
    public boolean connecting() {
        return connecting;
    }

    /**
     * 用户中途改主意：取消连接、还原播放器，<b>不报失败</b>。
     *
     * <p>没有正在进行的连接时是无害的空操作——所以调用方（切去别处 / 关页）可以无脑调。
     *
     * @return true 表示确实取消了一次在途连接
     */
    public boolean abort() {
        if (!connecting) {
            return false;
        }
        boolean restored = wasPlaying;
        settle();
        if (host != null) {
            host.onCancelled(restored);
        }
        return true;
    }

    /** 关页：取消在途连接并摘掉回调。可重复调用。 */
    public void close() {
        abort();
        if (link != null) {
            link.setListener(null);
        }
    }

    /**
     * 等级变化（主线程）：
     * <ul>
     *   <li>{@code READY} → 成功；</li>
     *   <li>{@code IDLE} → 还在连，继续等（超时那一档负责收口）；</li>
     *   <li>{@code MISMATCH} / {@code UNSUPPORTED} → 失败，立刻把播放器还回去。</li>
     * </ul>
     */
    @Override
    public void onLevelChanged(int level) {
        if (!connecting) {
            return;
        }
        if (level == RadioAvailability.LEVEL_READY) {
            succeed();
            if (host != null) {
                host.onSwitched(level);
            }
            return;
        }
        if (level == RadioAvailability.LEVEL_MISMATCH
                || level == RadioAvailability.LEVEL_UNSUPPORTED) {
            fail();
        }
    }

    // ---------------- 内部 ----------------

    /**
     * 这台车有没有收音机服务——<b>问能力门，且经业务功能点 1029 转一道</b>
     *
     * <p>为什么不在本类直接写 {@code can(FEATURE_RADIO_SERVICE)}：
     * {@link com.lykeke.launcher.domain.FeatureFlags#FEATURE_RADIO_SOURCE} 是这条来源在
     * <b>业务台账</b>里的登记号，界面置灰（{@code FeatureAccess}）、这里放行、
     * 以及将来任何一处「收音机入口能不能出现」都必须落到同一个号上。
     * 原先该登记号零生产消费方——台账里写着、代码里没人问，等于没登记。
     *
     * <p>退回 {@code link.installed()} 只在能力门未注入时发生（单测 / 预览）。
     *
     * @return true 表示这条来源存在且可以尝试绑定
     */
    private boolean hasRadioService() {
        ICapabilityGate current = gate;
        if (current != null) {
            return FeatureAccess.canOpen(FeatureFlags.FEATURE_RADIO_SOURCE, current);
        }
        return link != null && link.installed();
    }

    /** 失败收口：还播放器、丢绑定（下次点可以重新 bind）、报失败。 */
    private void fail() {
        if (!connecting) {
            return;
        }
        boolean restored = wasPlaying;
        settle();
        // 绑上了但接口不符 / 一直没回调：这条绑定对我们没有价值，断掉，
        // 让下一次点击是一次干净的 bind（否则 bindRequested 恒真、再也不会重试）
        if (link != null) {
            link.disconnect();
        }
        if (host != null) {
            host.onFailed(UNAVAILABLE, restored);
        }
    }

    /** 收口：清标志、停表、摘回调。三条路径（成功 / 失败 / 取消）共用。 */
    private void settle() {
        connecting = false;
        wasPlaying = false;
        if (timer != null) {
            timer.cancel(timeoutTask);
        }
        if (link != null) {
            link.setListener(null);
        }
    }

    /** 成功收口：置成功标志再走通用收口（同步回调的车机靠它当场回 {@link #OK}）。 */
    private void succeed() {
        succeeded = true;
        settle();
    }
}
