package com.lykeke.launcher.dashboard;

/**
 * 仪表多媒体卡投递契约（domain 层，纯 Java）。
 *
 * <p><b>为什么单独一个接口、不给 {@link IDashboardCast} 加方法</b>：
 * <ol>
 *   <li>{@link IDashboardCast} 的 8 个方法是被 {@code DashboardContractTest} 钉死的硬约束。
 *       往里加方法等于改既有契约，而派单要求「<b>不许推翻</b> {@code IDashboardCast} 的既有方法，
 *       只加」——这里的「只加」是<b>加一条新的线</b>，不是往旧接口里塞；
 *   <li>导航与多媒体在仪表上是<b>两个插槽</b>，能力也各自独立：完全可能「推得进导航、
 *       探测不到多媒体管道」。合成一个接口就表达不出这种组合；
 *   <li>{@code cluster/} 那 9 个类管的是歌词（副屏层序），<b>与仪表多媒体卡是两条线</b>。
 *       把歌词塞进这里会让「歌词显示」和「卡片投递」互相拖累。
 * </ol>
 *
 * <p><b>降级是契约的一部分</b>：厂商接口不在位时——
 * {@link #isSupported()} 为 false，{@link #push(MediaCastInfo)} 首行返回。
 * 具体要求（可直接验的）：<b>零次厂商调用、零异常、零可见 UI</b>，且不刷日志。
 * 反射细节全在 data 层实现里，本接口不认识任何 {@code com.ecarx.*} 标识。
 *
 * <p><b>不抛异常</b>：实现内部逐方法兜底，任何情况下不向上抛（含 {@code Error}）；
 * 失败只靠 {@link #isSupported()} 与返回值表达。
 *
 * <p><b>不阻塞</b>：只做反射调用即返回，不 sleep、不做 IO、不开线程；只在主线程调用。
 *
 * <p><b>不吸内存</b>：实现不得持有 {@link MediaCastInfo#cover} 的强引用超过一次比较所需
 * （封面只按「内容是否变化」比对，不比字节内容），频繁进度更新不得堆积任何队列。
 */
public interface IDashboardMediaCast {

    /**
     * 本机能不能推多媒体卡：厂商入口类在、`create()` 拿得到实例、且至少探测到一个可用写入方法。
     *
     * <p>与 {@link IDashboardCast#isSupported()}（能不能推导航）是<b>两件不同的事</b>，
     * 两者任一为真都可以各自工作。
     */
    boolean isSupported();

    /**
     * 推一次多媒体卡内容。
     *
     * <p>{@code info == null} 等价于 {@link MediaCastInfo#idle()}（清卡），
     * 不当作「调用方说不上来」——没有内容就该清卡，留着上一首更糟。
     *
     * <p>实现必须保证：
     * <ul>
     *   <li>内容（歌名 / 歌手 / 播放态）未变时<b>不重复推送</b>，只按实现内的节流窗口放行；</li>
     *   <li>封面只在「与上次不同」时推，且<b>送入跨进程调用前</b>已受字节预算约束；</li>
     *   <li>{@link MediaCastInfo#STATE_IDLE} / {@link MediaCastInfo#STATE_STOPPED} 必须
     *       把歌名 / 歌手 / 进度 / 封面一并清空，不留上一首的残留。</li>
     * </ul>
     *
     * @param info 本次要显示的内容；null 按清卡处理
     */
    void push(MediaCastInfo info);

    /**
     * 清空卡片（歌名、歌手、进度、封面全清）。
     *
     * <p>与 {@code push(MediaCastInfo.idle())} 等效，单独留一个入口是因为
     * 「播放停止」在调用方是最常见的显式动作，读起来比构造空值清楚。
     */
    void clear();

    /**
     * 投入跨进程调用的封面字节上限。
     *
     * <p>为什么由实现回答而不是调用方自己拍一个数：这个上限来自<b>传输通道</b>
     * （Binder 事务约 1MB，且同一次事务里还有别的东西），不同实现可能不同。
     * 调用方拿它去决定要不要压、压到多小，就只有一个真相源。
     *
     * @return 上限字节数；恒为正
     */
    int coverByteLimit();
}
