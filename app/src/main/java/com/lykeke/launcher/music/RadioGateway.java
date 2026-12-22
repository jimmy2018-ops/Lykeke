package com.lykeke.launcher.music;

import com.lykeke.launcher.radio.RadioSession;
import com.lykeke.launcher.radio.RadioSnapshot;

/**
 * 收音机界面对控制层的三个问题（UI 表现层与业务层之间的窄接口）。
 *
 * <p><b>为什么需要它</b>：收音机那一块（{@link RadioSection} 及其三块子视图）要知道
 * 「连上没 / 现在读数是多少 / 用哪条会话发指令」，但它<b>不该知道</b>控制器里
 * 那些云盘、歌词、曲库的事。把这三句抽成接口，界面这一侧就只依赖三条签名，
 * 控制器换实现（或者换成假的用于预览）时一行都不用改。
 *
 * <p><b>为什么由音乐页实现</b>：会话的持有者是 {@code MusicPageController}，
 * 而页面已经握着它。让页面显式地当这个转接口，比让每个小块各自去 {@code new} 一个
 * 客户端要安全——全工程只允许一条到收音机服务的绑线（见 {@code data/RadioServiceClient}）。
 */
interface RadioGateway {

    /** 当前可用性等级（{@link com.lykeke.launcher.radio.RadioAvailability} 的四档）。 */
    int level();

    /** 读一次快照；没绑上时返回不可用快照。 */
    RadioSnapshot snapshot();

    /**
     * 取一条可用会话。
     *
     * <p>返回 null 表示此刻没有（不是收音机来源 / 服务没绑上）。每次操作都重新取，
     * 不缓存：服务断开重连后旧线缆已经作废，握着它只会得到一串「没有响应」。
     *
     * @return 会话；不可用时 null
     */
    RadioSession session();
}
