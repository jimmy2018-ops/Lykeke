package com.lykeke.launcher.cluster;

/**
 * 副屏掉线重试的指数退避（domain 层，纯逻辑，可 JVM 单测）。
 *
 * <p><b>要解决的缺陷</b>：{@link ClusterDisplayFinder#findClusterDisplay} 是一次性尝试——
 * 桌面第一次进前台时副屏还没上电（车机仪表比中控晚亮是常态），这次找不到，
 * 就一直找不到：后续没有任何重试路径。用户看到的是「歌词投屏从来没出现过」。
 *
 * <p><b>退避口径</b>：1.5 s → 3 s → 6 s → 12 s → 24 s → 48 s → 60 s → 60 s …
 * 每次失败翻倍，到 {@link #CAP_MS} 封顶。
 *
 * <p><b>为什么无限退避、只封顶 60 s，而不是「重试 N 次后放弃」</b>：
 * 副屏是<b>长期存在的设备</b>，不是一次性的网络请求。它可能被拔线检修、可能因为
 * 整车上下电顺序而晚上电十分钟、也可能一直不在（这台车根本没有副屏）。
 * 「重试用完就永久放弃」在最后一种情形下不会更省电，但在前两种情形下会让
 * 功能永久失效——而用户没有任何办法让它重新开始试（总不能让车主重启桌面）。
 * 无限退避 + 封顶之后，稳态就是一分钟一次 {@code getDisplays()}：那是一次系统服务查询，
 * 没有 IO、没有唤醒锁，一分钟一次对一个常驻桌面可以忽略。
 *
 * <p><b>插拔事件优先于退避</b>：{@link #nextDelayMs()} 只管「定时器下一跳该等多久」。
 * 若 {@code DisplayListener} 报来「插上了」，调用方走 {@link #resetNow()} 立即重试，
 * 不等退避到期——否则用户插上副屏后最坏要等满 60 秒才看到画面。
 *
 * <p><b>可注入时钟</b>：本类<b>不读</b> {@code SystemClock}，所有时间都由调用方传进来，
 * 单测因此不需要 sleep，也不需要 mock 静态方法。
 */
public final class DisplayRetryBackoff {

    /** 初始间隔：1.5 s。选它是因为「副屏晚上电」通常在 1~2 秒内发生。 */
    public static final long INITIAL_MS = 1500L;

    /** 封顶间隔：60 s。见类注释「为什么无限退避但封顶」。 */
    public static final long CAP_MS = 60000L;

    /** 已连续失败的次数。 */
    private int failures;

    /** 上次失败之后算出的下一次间隔。 */
    private long nextDelayMs = INITIAL_MS;

    /** 连续失败次数。 */
    public int failures() {
        return failures;
    }

    /** 下一跳该等多少毫秒；从未失败过时返回初值（供「第一次就失败」的调用方直接用）。 */
    public long nextDelayMs() {
        return nextDelayMs;
    }

    /**
     * 记一次失败，返回「从现在起过多久再试」。
     *
     * <p>第 1 次失败返回 {@link #INITIAL_MS}，第 2 次 3 s，第 3 次 6 s……到封顶后恒定 {@link #CAP_MS}。
     * 溢出用「到顶就封顶」而不是左移，避免失败很多次之后位移量溢出成负数。
     *
     * @return 下一次重试的间隔毫秒数
     */
    public long onFailure() {
        failures++;
        nextDelayMs = delayAfter(failures);
        return nextDelayMs;
    }

    /**
     * 记一次成功：退避<b>重置</b>回初始值（本类不自增「成功次数」，只关心下一次掉线从 1.5 s 起）。
     */
    public void onSuccess() {
        failures = 0;
        nextDelayMs = INITIAL_MS;
    }

    /** 收到插入事件：清账并立即重试（不等退避到期）。 */
    public void resetNow() {
        onSuccess();
    }

    /**
     * 第 {@code failures} 次失败对应的间隔。
     *
     * @param failures 连续失败次数，从 1 起
     * @return 间隔毫秒数，恒在 [{@link #INITIAL_MS}, {@link #CAP_MS}] 区间内
     */
    public static long delayAfter(int failures) {
        if (failures <= 0) {
            return INITIAL_MS;
        }
        long delay = INITIAL_MS;
        for (int i = 1; i < failures; i++) {
            delay *= 2L;
            if (delay >= CAP_MS) {
                return CAP_MS;
            }
        }
        return delay;
    }
}
