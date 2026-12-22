package com.lykeke.launcher.domain;

/**
 * 「此刻前台是哪个应用」的探测契约（业务领域层）。
 *
 * <p><b>为什么抽成接口</b>：真正去问系统的代码必须 import {@code android.app.usage.UsageStatsManager}
 * 与 {@code android.app.ActivityManager}，那是平台适配层（{@code data/}）的事；
 * 而「拿到结果之后该不该隐藏 Dock / 该不该显示球」是业务判断，必须能在 JVM 单测里跑。
 * 本接口就是这条缝：实现只有一个（{@code data/AndroidForegroundProbe}），
 * 消费方三条功能（#39 / #30 / 授权引导）全部只认它。
 *
 * <p><b>全工程只允许一个实现</b>——派单要求「三功能共用同一个探测器，不许另写一套」。
 * 这条由 {@code ForegroundProbeGuardTest} 静态扫源码树钉死：
 * 允许出现 {@code getRunningTasks} / {@code UsageStatsManager} 两个词的<b>只有实现文件一个</b>，
 * 别的文件出现即判失败。
 *
 * <p><b>实现必须自己节流</b>：{@link #current()} 会被「节拍」反复调用（见各消费方的接入点），
 * 而 {@code UsageStatsManager.queryEvents} 要跨进程查一次系统数据库，
 * API 19 的 {@code getRunningTasks} 也要过一次 ActivityManager。
 * 老车机上这两件事都不便宜，所以实现内部必须按
 * {@link #MIN_QUERY_INTERVAL_MS} 做最小间隔限制：间隔内的重复调用直接返回上一次的结果。
 * 这条约束写在实现类上，调用方不必也不该各自再包一层缓存——那就变成两处节流各说各话。
 */
public interface IForegroundProbe {

    /**
     * 两次真实查询之间的最小间隔（毫秒）。
     *
     * <p><b>为什么是 1000ms 而不是跟 {@code TICK_INTERVAL_MS}（500ms）一样</b>：
     * 消费方的节拍确实有 500ms 的（{@code MusicPageController.TICK_INTERVAL_MS}），
     * 但那是音乐进度用的，拿它当查询节拍等于每秒查两次系统数据库。
     * 「前台是哪个应用」这件事一秒变一次已经足够——用户从桌面点进导航，
     * 一秒内 Dock 让位完全来得及，而两倍查询换来的只是一秒内的手感差异。
     * 所以节流取 1 秒：节拍可以更快，查询不会跟着翻倍。
     */
    long MIN_QUERY_INTERVAL_MS = 1000L;

    /**
     * 查一次前台应用。
     *
     * <p><b>不抛异常</b>：任何失败都要落成 {@link ForegroundApp#unknown()} 返回，
     * 而不是让一条「谁在前台」的查询把桌面进程带崩。
     *
     * <p><b>可以照着节拍高频调用</b>：实现内部按 {@link #MIN_QUERY_INTERVAL_MS} 节流，
     * 节流窗口内直接返回上一次的结果。
     *
     * @return 四态之一，永不为 null
     */
    ForegroundApp current();

    /**
     * 本机这一档有没有<b>任何</b>可用手段（不区分要不要授权）。
     *
     * <p>设置页拿它决定「隐藏名单」那一段是写着「功能可用」还是「本机不支持此功能」。
     * 与 {@link #current()} 的区别：本方法答「这条路存不存在」，那个答「这次拿到了没有」。
     *
     * @return true 表示至少有一种手段
     */
    boolean isSupported();

    /**
     * 本机这一档的手段需不需要用户额外授权。
     *
     * <p>API 19~20 走 {@code GET_TASKS}，装上即在，返回 false；
     * API 22+ 走使用统计，必须用户点一次，返回 true。API 21 两者皆无。
     *
     * @return true 表示需要用户去系统设置里授予
     */
    boolean needsAuthorization();
}
