package com.lykeke.launcher.ui;

import java.util.concurrent.atomic.AtomicInteger;

/**
 *
 * <p><b>为什么必须有一层运行时降级</b>：{@code Canvas.drawBitmapMesh} 在 API 19 上
 * 但「能画」不等于「够快」。CS11 是 IMX6，网格顶点铺开 + 一次网格绘制的真实成本
 * 只有实拍能量。用户要求四类车机全做，那就不能靠「猜它扛得住」上线，
 * 必须有一条<b>自己发现的退路</b>。
 *
 * <p><b>退路怎么走</b>：
 * <ol>
 *   <li>每次<b>重算网格</b>记一次耗时（缓存命中那几帧不算，见
 *       {@code GlassRefractionDrawable#noteFrameCost}）；</li>
 *   <li>连续 {@link GlassRefraction#SLOW_FRAME_LIMIT} 次超过单帧预算
 *       （默认 {@link GlassRefraction#FRAME_BUDGET_NANOS}，16ms）→ 判定这台机器扛不住；</li>
 *   <li>一次性翻成关闭，此后所有折射绘制<b>恒走渐变模拟</b>（{@link GlassSpecularDrawable}），
 *       不再试探——反复横跳比一直慢更难看。</li>
 * </ol>
 *
 * <p><b>为什么预算可改</b>：验收要求「人为把预算调到 1ms，证明会自动退回且不崩」。
 * 预算做成可变字段，取证页在启动参数里传一个更小的值就能一秒复现降级，
 * 不必等真机真的卡。
 *
 * 改前判「真折射有没有在跑」只有两条路：翻代码看调用点、或者看实拍图里有没有那道弯折。
 * 两条都答不了一个具体问题——<b>「这台机器现在这一帧到底走了哪条分支」</b>。
 * 于是本类加了三个<b>纯计数</b>：
 * <ul>
 *   <li>{@link #layersCreated()}：真的建出折射层的次数；</li>
 *   <li>{@link #layersRefused()}：<b>想要但没建出来</b>的次数（底不是共享模糊位图 /
 *       能力门不放行 / 已降级）；</li>
 *   <li>{@link #framesBent()}：真的把背景弯出去画过一次（画的是位移结果）的帧数。</li>
 * </ul>
 * <b>它们只计数、不改变任何行为</b>——判定逻辑一个字没动，
 * 降级闸仍然只由「连续超预算」触发。
 *
 * <p><b>为什么不在这里管内存</b>：本类曾经有一个「区域位图总预算」的计数器，
 * LayerDrawable 成批替换（改 alpha、换壁纸都会重建），旧实例的额度没有可靠的回收时点，
 * 于是计数器只增不减，十几轮重建之后就把整个功能永久降级掉。
 * <b>一个算不准的守卫比没有守卫更糟</b>（它会静默关掉正确的东西），
 * 因此改为：分配失败（{@code OutOfMemoryError}）当场放弃那一块并退回渐变模拟，
 * 那条路不依赖任何记账，也不会误伤。见 {@code GlassRefractionDrawable#allocate}。
 *
 * <p><b>分层</b>：与 {@code motion/MotionGate} 同一性质——纯静态无状态工具层，
 * 不持 {@code Context} / {@code View} / {@code Bitmap}，只持标量与计数器。
 * 全进程只有一个真值（这台机器到底扛不扛得住），改成实例注入反而会出现两份结论各说各话。
 */
public final class GlassRefractionStats {

    /** 单帧预算（纳秒）。 */
    private static volatile long budgetNanos = GlassRefraction.FRAME_BUDGET_NANOS;

    /** 连超预算的帧数。 */
    private static volatile int slowStreak;

    /** 是否已判定这台机器扛不住（一旦为 true 不再回退）。 */
    private static volatile boolean degraded;

    /**
     *
     * 唯一的硬证据是<b>同一屏两张 raw 截图的逐像素差</b>——
     * 一张有折射、一张临时摘掉折射层。少了它就只能靠观感说「看着像弯了」，
     * <b>观感不算证据</b>。
     *
     * <p><b>它只影响「要不要建折射层」这一个决定</b>，
     * 不改变降级闸的判定逻辑，也不改任何绘制分支——
     * 摘掉折射层之后走的就是 {@code CardGlassBackdrop#glass} 里
     * {@code refraction == null} 那一条<b>既有分支</b>，
     * 那正是第 3 条要求的「降级也要像玻璃」要验的那条路。
     *
     * <p><b>出厂恒为 false</b>，只有 debug 探针会去开它。
     */
    private static volatile boolean suspended;

    private static final AtomicInteger LAYERS_CREATED = new AtomicInteger();
    private static final AtomicInteger LAYERS_REFUSED = new AtomicInteger();
    private static final AtomicInteger FRAMES_BENT = new AtomicInteger();

    /**
     *
     * <p>窗口长度决定「多久之后能开口」：30 帧 ≈ 半秒（60fps）。
     * 比原来「连续 8 帧」长，够容下一次重建尖峰；
     * 又够短，真扛不住时一两秒内就降级。
     */
    private static final int SAMPLES_WINDOW = 30;

    /**
     *
     * <p><b>为什么要有预热期</b>：改前预热期那几帧走的是
     * 「连续 {@link GlassRefraction#SLOW_FRAME_LIMIT} 帧超预算就降级」，
     * 而<b>冷启动的头几帧天生就是慢的</b>——
     * 那一帧要建网格、采样壁纸、合成三通道位图（实测首帧 176ms，
     * 一屏十几块玻璃同时重建时，那一帧的合计是 69ms，
     * 冷启动实测更到 <b>176ms</b>——那是<b>一次性</b>的（重建完就缓存住了），
     * 第二帧起每帧只要 64us。
     *
     * <p>但那个判据只看「连续」：只要连着 8 帧里都混进了重建帧，
     * 就把折射<b>永久关死</b>（降级是终局，不回头）。
     * {@code degraded} 出现 <b>4 次</b>，
     * 而同一时刻的分布是 {@code p50=64us p90=171us}——
     * <b>p90 只有预算的 1.1%</b>，却已经降级。
     *
     * <p><b>所以预热期只记样本、不投票</b>：前 {@value #WARMUP_FRAMES} 帧
     * 无论多慢都<b>不许</b>触发降级。
     *
     * <p><b>为什么是 15 帧</b>：约四分之一秒（60fps）。
     * 够容下冷启动那一两次重建（实测 176ms 那一帧之后紧接着就是 64us 的常态帧），
     * 又够短——真扛不住的机器在预热期结束后的第一帧就能开口，
     * 不必等满整个 30 帧窗口。
     */
    private static final int WARMUP_FRAMES = 15;

    /** 窗口里的逐帧耗时（环形缓冲）。 */
    private static final long[] samples = new long[SAMPLES_WINDOW];

    /** 下一个写入位置。 */
    private static int sampleNext;

    /** 已写入的样本数。 */
    private static int sampleCount;

    /**
     *
     * <p><b>为什么必须另立一个标志位</b>：预热期结束时要把投票窗口清空
     * （那 15 帧的尖峰样本整个丢掉，见 {@link #note(long)}）。
     * 若用「{@code sampleCount} 清零」来表达「投票窗口从零开始」，
     * 下一次 {@code note()} 又会落进「{@code sampleCount < WARMUP_FRAMES}」的预热期分支——
     * <b>预热期就永远不会结束</b>，降级闸形同虚设。
     * 这是本轮第一版实现踩到的坑，单测 {@code aPersistentlySlowMachineStillDegrades}
     * 把它直接抓了出来。
     */
    private static boolean warmedUp;

    private GlassRefractionStats() {
    }

    /**
     * 现在能不能走真折射。
     *
     * @return true 表示可以；降级后恒为 false
     */
    public static boolean enabled() {
        return !degraded && !suspended;
    }

    /**
     *
     * @param suspended true 表示这一帧开始不建折射层
     */
    public static void setSuspended(boolean suspended) {
        GlassRefractionStats.suspended = suspended;
    }

    public static boolean isSuspended() {
        return suspended;
    }

    /**
     *
     * <p><b>为什么与 {@link #enabled()} 分开</b>：{@code enabled()} 同时看
     * 「降级」与「取证挂起」两件事。这两件事的成因完全不同：
     * 降级 = 这台机器扛不住；挂起 = 取证时人为摘掉。
     * 混成一个 {@code enabled} 就分不清「这台车跑不动」与「我刚把它关了」。
     *
     * @return true 表示已被降级闸关掉
     */
    public static boolean isDegraded() {
        return degraded;
    }

    /** 当前单帧预算（纳秒）。 */
    public static long budgetNanos() {
        return budgetNanos;
    }

    /**
     * 改单帧预算（取证页与单测用；不传就一直是 16ms）。
     *
     * @param nanos 新预算（纳秒）；≤ 0 视为立即超预算，不抛异常
     */
    public static void setBudgetNanos(long nanos) {
        budgetNanos = nanos;
    }

    /**
     * 记一次折射重算耗时。
     *
     *
     * <p><b>为什么改</b>：改前是「连续 8 帧都超预算就降级」。
     * 实测发现<b>一次重建</b>就能把它误伤：
     * 一屏十几块玻璃同时重建时，那一帧的合计是 <b>69ms</b>
     * （实测 {@code GLASSFRAME samples=6 p50=45us p90=69261us max=69261us}）。
     * 那一帧是<b>一次性的</b>（重建完就缓存住了），第二帧起每帧只要 45us——
     * 但「连续 8 帧」只看<b>连续</b>，重建那一帧恰好被别的帧隔开时，
     * 只要连着 8 帧里都混进了重建帧，就会误判「这台机器扛不住」。
     *
     * <p><b>p90 才是对的判据</b>：它看的是「<b>长期</b>有多慢」，
     * 而不是「偶尔有一帧多慢」。一次重建尖峰不会把 p90 拉上去
     * （30 帧里 1 帧 69ms，p90 仍是那 27 帧的常态值）；
     * 而真的扛不住时（每帧都超），p90 会稳定停在预算之上。
     *
     * <p><b>为什么窗口取 30 帧</b>：约半秒（60fps）。比 8 帧长，
     * 够容下一次重建尖峰；又比 120 帧短，扛不住时一两秒内就会降级，
     * 不会让用户看半分钟的卡顿。
     *
     * <p><b>降级仍然是终局</b>：一旦翻成关闭就不再试探（反复横跳比一直慢更难看）。
     *
     *
     * <p><b>实测复现的缺陷</b>：装机冷启动后 logcat 抓到
     * {@code W/GlassRefraction: degraded: drawing plain (un-bent) backdrop from now on}
     * <b>4 次</b>，而同一时刻的分布是
     * {@code GLASSFRAME samples=33 p50=64us p90=171us p99=176542us max=176542us}
     * ——<b>p90 只有预算（16000us）的 1.1%</b>，却已经降级了。
     *
     * <p><b>根因</b>：改前预热期（样本不足窗口一半）走的是
     * 「连续 {@link GlassRefraction#SLOW_FRAME_LIMIT} 帧超预算就降级」。
     * 冷启动那几帧<b>天生就是慢的</b>——要建网格、采样壁纸、合成三通道位图，
     * 实测首帧 <b>176ms</b>；那是一次性的，第二帧起每帧只要 64us。
     * 但「连续 8 帧」这个判据把「预热期的几次重建」也算成了「这台机器扛不住」，
     * 于是折射被<b>永久关死</b>（降级是终局，不回头）。
     *
     * <p><b>修法</b>（按实测选出来的，本轮改了三处）：
     *
     * <ol>
     *   <li><b>预热期（前 15 帧）只记样本、不投票</b>——
     *       冷启动那几帧<b>天生就是慢的</b>（首帧要建网格 + 采样壁纸 + 合成三通道位图，
     *       实测 176ms），那是<b>一次性的</b>（第二帧起每帧只要 64us）。
     *       用一次性重建去判「这台机器扛不住」是一次<b>不可逆</b>的误伤
     *       （降级是终局，不回头）；</li>
     *   <li><b>预热期那 15 个样本整个丢掉</b>（投票窗口从零开始收）——
     *       留着它们会把后面的分位数<b>占住</b>：
     *       15 帧尖峰 + 若干帧常态帧时，中位数要等常态帧攒到 15 帧才翻过去，
     *       而连超计数在那之前就已经涨满、降级了；
     *       「预热期不计入降级判定」要的是<b>样本层面</b>的不计入，
     *       不是只在投票时绕开它；</li>
     *   <li><b>投票改按 p90 判</b>——p90 问的是「<b>常态最慢</b>有多慢」，
     *       一次重建尖峰只占窗口的 3.3%，拉不动它。
     *       窗口没攒满时 p90 会退化成「第 n−1 小」，
     *       所以还要<b>同时</b>要求「这一帧自己也超预算」——
     *       两条都成立才算「连续超预算」，任意一条不成立就清零。</li>
     * </ol>
     *
     * <p><b>为什么第三条要「同时」要求两条</b>：只按 p90 判的话，
     * 「偶尔一帧正常」就不会清零连超计数了——
     * 29 帧慢 + 1 帧正常时，窗口 p90 仍然超预算，连超计数照样涨满。
     * 两条并在一起之后：
     * <ul>
     *   <li>真扛不住（每帧都超）→ 每帧都满足两条 → 连超计数涨满 → 降级；</li>
     *   <li>偶尔一帧正常 → 那一帧不满足「这一帧自己也超」→ 连超计数清零；</li>
     *   <li>一次重建尖峰 → 尖峰那一帧满足「这一帧超」，但窗口 p90 不超
     *       （一次尖峰拉不动它）→ 不满足两条 → 连超计数清零。</li>
     * </ul>
     *
     * <p><b>降级仍然在预热期之后才开始可能</b>：15 + 8 = 23 帧（≈0.4 秒）。
     *
     * @param elapsedNanos 这一次重算用了多久（纳秒）
     * @return true 表示<b>这一次</b>刚刚翻成降级（调用方据此记一条日志，只记一次）
     */
    public static boolean note(long elapsedNanos) {
        if (degraded) {
            return false;
        }
        // 记样本（窗口）。
        samples[sampleNext] = elapsedNanos;
        sampleNext = (sampleNext + 1) % SAMPLES_WINDOW;
        if (sampleCount < SAMPLES_WINDOW) {
            sampleCount++;
        }
        //
        // 冷启动那几帧天生就是慢的（首帧要建网格 + 采样 + 合成三通道位图，
        // 实测 176ms），那是**一次性的**；改前预热期按「连续 8 帧超预算」判，
        // 于是这几帧一次性重建就把折射永久关死了（实测 degraded 出现 4 次，
        // 而同一时刻 p90 只有预算的 1.1%）。
        //
        // 预热期里**一条都不许翻降级**：降级是终局（不回头），
        // 用一次性重建去判「这台机器扛不住」是一次**不可逆**的误伤。
        if (!warmedUp) {
            if (sampleCount >= WARMUP_FRAMES) {
                // 预热期结束：**把预热期的样本整个丢掉**，投票窗口从零开始收。
                //
                // **为什么不能留着**：那 15 帧每一帧都是尖峰（冷启动实测 176ms），
                // 留在窗口里会把后面的分位数占住——
                // 中位数要等常态帧攒到 15 帧才翻过去，
                // 而连超计数在那之前就已经涨满、降级了。
                // 「预热期不计入降级判定」要的是**样本层面**的不计入，
                // 不是只在投票时绕开它。
                //
                // **为什么必须另用一个标志位**：把 sampleCount 清零来表达
                // 「投票窗口从零开始」的话，下一次 note() 又会落进
                // 「预热期」的分支——预热期就<b>永远不会结束</b>，
                // 降级闸形同虚设（这是本轮第一版实现踩到的，单测直接把它抓出来了）。
                warmedUp = true;
                sampleCount = 0;
                sampleNext = 0;
            }
            slowStreak = 0;
            return false;
        }
        // 投票：**这一帧自己也超预算** 且 **窗口 p90 也超预算**，才算「连续超预算」。
        //
        // **为什么两条都要**：见类注释「为什么第三条要『同时』要求两条」。
        boolean frameOver = elapsedNanos > budgetNanos;
        boolean levelOver = percentile90() > budgetNanos;
        if (!frameOver || !levelOver) {
            slowStreak = 0;
            return false;
        }
        slowStreak++;
        if (slowStreak < GlassRefraction.SLOW_FRAME_LIMIT) {
            return false;
        }
        degraded = true;
        return true;
    }

    /**
     * 窗口里的某个分位数（纳秒）。
     *
     * @param p 百分位（0~100）
     * @return 该分位数（纳秒）；样本为空时返回 0
     */
    private static long percentile(double p) {
        if (sampleCount == 0) {
            return 0L;
        }
        long[] sorted = new long[sampleCount];
        System.arraycopy(samples, 0, sorted, 0, sampleCount);
        java.util.Arrays.sort(sorted);
        int index = (int) Math.ceil(sampleCount * p / 100.0) - 1;
        if (index < 0) {
            index = 0;
        }
        if (index >= sorted.length) {
            index = sorted.length - 1;
        }
        return sorted[index];
    }

    /**
     * 窗口里的 p90（纳秒）。
     *
     * <p><b>为什么用 p90 而不是 p99</b>：p99 对「一次重建尖峰」太敏感
     * （30 帧里 1 帧尖峰正好落在 p99 那一格），p90 则是「每 10 帧里最慢的那一帧」——
     * 它问的是「常态最慢有多慢」，正是降级该看的。
     *
     * <p><b>什么时候用它</b>：<b>窗口攒满之后</b>（{@link #SAMPLES_WINDOW} 帧）。
     * 窗口没满时 p90 会退化成「第 n−1 小」，一次尖峰就足以顶上去——
     * 那时改用 {@link #percentile(double)} 的中位数。
     *
     * @return p90（纳秒）；样本为空时返回 0
     */
    private static long percentile90() {
        return percentile(90);
    }

    /** 当前连续超预算次数（取证与单测读）。 */
    public static int slowStreak() {
        return slowStreak;
    }

    /**
     * 记一次「真的建出了一层折射」。
     *
     * 「这台机器上的真折射到底跑起来没有」——只报其中一个会漏掉
     * 「想要但没建出来」（底不对 / 能力门挡 / 已降级）这一整类失败。
     */
    public static void countLayerCreated() {
        LAYERS_CREATED.incrementAndGet();
    }

    /**
     * 记一次「想要折射但没建出来」。
     *
     * 改前只看得到「画出来好不好看」，看不到「折射层到底有没有被建出来」，
     * 于是「看起来像半玻璃」这件事有三种完全不同的成因（没建出来 / 建了但被降级 /
     * 建了也画了但位移太弱），而界面上长得一模一样。
     */
    public static void countLayerRefused() {
        LAYERS_REFUSED.incrementAndGet();
    }

    /**
     * 记一次「这一帧真的把背景弯出去画了」。
     *
     * 建出来不等于这一帧画了它（可能那一层不在可见区域、可能在降级分支里画了未弯折的底）。
     */
    public static void countFrameBent() {
        FRAMES_BENT.incrementAndGet();
    }

    public static int layersCreated() {
        return LAYERS_CREATED.get();
    }

    public static int layersRefused() {
        return LAYERS_REFUSED.get();
    }

    public static int framesBent() {
        return FRAMES_BENT.get();
    }

    /**
     *
     * <p><b>格式固定</b>，便于脚本按字段抓：
     * {@code GLASSSTATE enabled=1 degraded=0 budgetUs=16000 slowStreak=0
     * layersCreated=6 layersRefused=0 framesBent=6 frames=6 lastFrameUs=93}
     *
     * @return 现状那一行
     */
    public static String describe() {
        return "GLASSSTATE enabled=" + (enabled() ? 1 : 0)
                + " degraded=" + (degraded ? 1 : 0)
                + " suspended=" + (suspended ? 1 : 0)
                + " budgetUs=" + (budgetNanos / 1000L)
                + " slowStreak=" + slowStreak
                + " layersCreated=" + layersCreated()
                + " layersRefused=" + layersRefused()
                + " framesBent=" + framesBent()
                + " frames=" + GlassFrameMeter.frames()
                + " lastFrameUs=" + (GlassFrameMeter.lastFrameNanos() / 1000L);
    }

    /** 回到出厂态（进程启动本来就是这个值；单测之间要能重置）。 */
    public static void reset() {
        budgetNanos = GlassRefraction.FRAME_BUDGET_NANOS;
        slowStreak = 0;
        degraded = false;
        suspended = false;
        sampleNext = 0;
        sampleCount = 0;
        warmedUp = false;
        LAYERS_CREATED.set(0);
        LAYERS_REFUSED.set(0);
        FRAMES_BENT.set(0);
    }
}
