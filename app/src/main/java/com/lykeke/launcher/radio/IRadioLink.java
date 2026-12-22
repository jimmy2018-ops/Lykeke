package com.lykeke.launcher.radio;

/**
 * 一条到车机收音机服务的连线（业务领域层契约，零 {@code android.*}）。
 *
 * {@code bindService} 返回 true 只代表「请求已发出」，真正能不能调要等
 * {@code onServiceConnected} 之后才知道。既然结果异步到达，判定这件事就必须能被
 * 单测整段跑通，而 {@code data/RadioServiceClient} 里全是 {@code Context} /
 * {@code ServiceConnection} / {@code IBinder}，在 JVM 上跑不起来。
 *
 * <p>把「连 / 断 / 问等级 / 取会话」收成七个方法之后：
 * <ul>
 *   <li>生产实现仍只有一处（{@code data/RadioServiceClient}），系统调用不外溢；</li>
 *   <li>{@link com.lykeke.launcher.music.RadioSourceSwitch} 的「先连接、成功后再切」这条
 *       时序可以用假连线逐条钉死——包括「第一次点就成功」与「绑定失败不许停播放器」。</li>
 * </ul>
 *
 * <p><b>线程</b>：{@link #setListener} 的回调由系统在主线程投递；本接口不加线程语义。
 */
public interface IRadioLink {

    /** 连接状态变化回调（主线程）。 */
    interface LevelListener {
        /**
         * 可用性等级变了。
         *
         * @param level {@link RadioAvailability} 的四档之一
         */
        void onLevelChanged(int level);
    }

    /** 这个包在不在本车机上（构造时问一次，之后只读缓存）。 */
    boolean installed();

    /** 当前可用性等级（{@link RadioAvailability} 四档）。 */
    int level();

    /** 当前能不能调（等级为 READY）。 */
    boolean canControl();

    /**
     * 发起绑定（幂等）。
     *
     * @return true 表示绑定请求已发出；false 表示发不出去（本机没有这个服务 / 系统拒绝）
     */
    boolean connect();

    /** 断开绑定；可重复调用。 */
    void disconnect();

    /**
     * 取一条会话。
     *
     * @return 会话；没绑上时返回一个 {@code connected()==false} 的会话（不返回 null）
     */
    RadioSession session();

    /** 读一次快照（同步）；未连接时返回不可用快照。 */
    RadioSnapshot readSnapshot();

    /** 挂连接状态回调；传 null 表示不关心。 */
    void setListener(LevelListener listener);

    /** 释放：断开绑定并摘掉回调。 */
    void release();
}
