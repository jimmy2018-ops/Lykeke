package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudPlaySource;

/**
 * 播放来源的切换契约（业务领域层）：桌面卡片与全屏页共用同一份实现。
 *
 * <p><b>为什么要有这道缝</b>：本轮要求「卡片上切源，播放真的跟着变」。切源在实现里
 * 不是改一个字段——要释放旧播放器、作废在途歌词请求、按目标来源重新起播，这些都在
 * {@link MusicPageController} 里。卡片若自己再写一套，立刻出现两份「谁该停、谁该起」
 * 的判断，两处一不一致就是两路音频同时在响。
 *
 * <p>把「切到哪一态」抽成接口，卡片只认识这三句话，具体怎么做仍只有控制器一处；
 * 同时卡片侧的循环逻辑可以在 JVM 单测里用一个记录调用的假件钉死
 * 「点一下之后播放器收到的确实是下一个来源」。
 *
 * <p><b>三个方法的语义与 {@link MusicPageController} 完全一致</b>，不是新的约定。
 *
 * 不是一种音乐来源，已整体移除。
 *
 * 车机预装的收音机服务——一条本工程能控的音源（切波段 / 调频 / 播放 / 暂停全部由我们发指令）。
 * 它和「拉起别人」的区别是：那条通道的控制权在本工程手里，而不是把播放交出去。
 */
public interface MusicSourceHost {

    /** 切换到收音机的结果码：已切过去 / 本机没有该服务 / 服务在但没绑上或接口不符。 */
    int RADIO_OK = 200;
    int RADIO_UNSUPPORTED = 201;
    int RADIO_UNAVAILABLE = 202;

    /**
     *
     * <p>它与 {@link #RADIO_OK} 必须分开：{@code bindService} 是异步的，发出请求那一刻
     * 反过来把「已发出」当成「失败」也不行——那会把每台车第一次切收音机都判死。
     * 界面拿到本码就显示「正在连接…」，结论等
     * {@code MusicPageController.Listener#onRadioConnecting} 的后续回调。
     */
    int RADIO_CONNECTING = 203;

    /**
     *
     * <p>不返回 {@link #RADIO_UNAVAILABLE}：那会让界面播一句「没连上」，
     * 而事实是「正在连」。用户需要的反馈是「等一等」，不是「失败了」。
     */
    int RADIO_BUSY = 204;

    /** 当前来源态。 */
    CloudPlaySource source();

    /** 切回本机文件：会先释放旧播放器，避免两路音频打架。 */
    void useLocalSource();

    /**
     * 切到云盘。
     *
     * @return {@link MusicPageController#CLOUD_OK} / {@code CLOUD_NOT_CONFIGURED}
     *         / {@code CLOUD_UNAVAILABLE}；后两者时来源<b>保持原样</b>
     */
    int useCloudSource();

    /**
     *
     * <p><b>切过去之后</b>本工程的播放内核处于停止态（声音在车机侧），
     * 播放/暂停键转成「发码 17 / 码 18 给车机」。
     *
     * <p><b>切不过去时来源保持原样、歌接着播</b>，与 {@link #useCloudSource()} 同一口径：
     * 绝不做「界面已换、声音没换」的假成功，也绝不做「歌被杀、来源没换」——
     *
     * @return {@link #RADIO_OK}（本来就连着，已切好）/ {@link #RADIO_CONNECTING}
     *         （请求已发出，界面显示「正在连接…」）/ {@link #RADIO_UNSUPPORTED}
     *         （本机没这服务）/ {@link #RADIO_UNAVAILABLE}（发不出绑定）/
     *         {@link #RADIO_BUSY}（上一次还没收口）
     */
    int useRadioSource();
}
