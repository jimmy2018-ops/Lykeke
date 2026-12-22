package com.lykeke.launcher.domain;

/**
 * 「读媒体会话该用哪一条授权」的纯逻辑（domain 层，零 Android import，可 JVM 单测）。
 *
 * <p><b>为什么要有这一格</b>：{@code MediaSessionManager#getActiveSessions(ComponentName)}
 * 的 {@code notificationListener} 参数有两种合法取值，代表两条完全不同的授权方式：
 * <ol>
 *   <li><b>通知监听器那一条</b>：传本应用 {@code PlayingListener} 的 {@code ComponentName}，
 *       要求用户已经在系统设置里打开「通知使用权」。这是本工程一直以来的路，
 *       也是没有平台签名时的<b>唯一出路</b>——一行都不许退化。</li>
 *   <li><b>平台签名那一条</b>：传 {@code null}。{@code MEDIA_CONTENT_CONTROL}
 *       （{@code signature|privileged} 级）持有者走这条，<b>不需要</b>通知使用权。
 *       老车机上「通知使用权」那个入口常常整个被固件裁掉，有这条路才不至于卡死。</li>
 * </ol>
 *
 * <p><b>顺序是有讲究的：先用特权，失败再退回通知监听器</b>。持有特权时如果先试通知监听器，
 * 用户没开过那个开关的话第一次尝试必然抛 {@code SecurityException}——多一次失败、
 * 多一行日志，而在最坏的情况下（ROM 把异常换了类型）还会让人误判成「读不到会话」。
 *
 * <p><b>没有特权时只有一次尝试</b>：{@link #attemptOrder(boolean)} 返回的数组长度为 1，
 * 内容就是通知监听器那一条。调用方拿它循环即可，两条分支的代码路径因此不是「if 特权 else 普通」，
 * 而是同一段循环跑不同长度的序列——不会出现某条边忘了写。
 */
public final class MediaSessionAccess {

    /** 授权方式：平台签名（{@code MEDIA_CONTENT_CONTROL}），{@code ComponentName} 传 null。 */
    public static final int AUTH_PRIVILEGED = 1;

    /** 授权方式：已启用的通知监听器（本工程 {@code PlayingListener}）。 */
    public static final int AUTH_NOTIFICATION_LISTENER = 2;

    private static final int[] PRIVILEGED_FIRST = {AUTH_PRIVILEGED, AUTH_NOTIFICATION_LISTENER};
    private static final int[] LISTENER_ONLY = {AUTH_NOTIFICATION_LISTENER};

    private MediaSessionAccess() {
    }

    /**
     * 这次读会话按什么顺序尝试授权。
     *
     * @param hasMediaControlPrivilege 能力门 {@code FEATURE_MEDIA_CONTROL} 的结论
     * @return 尝试序列；<b>永不为空</b>（没有特权时也至少有通知监听器那一条，与现状一致）
     */
    public static int[] attemptOrder(boolean hasMediaControlPrivilege) {
        // 返回共享数组而不是新建：调用方只读，而这两个常量序列在进程内不会变
        return hasMediaControlPrivilege ? PRIVILEGED_FIRST : LISTENER_ONLY;
    }

    /**
     * 这条授权方式要不要传通知监听器的 {@code ComponentName}。
     *
     * <p>{@link #AUTH_PRIVILEGED} 传 {@code null}——这是 {@code getActiveSessions} 的文档
     * 明确允许的用法（「调用方持有 {@code MEDIA_CONTENT_CONTROL} 时可为 null」）。
     * 传一个**没被启用**的组件名反而会被系统当成「假装自己是监听器」，在部分 ROM 上直接抛。
     *
     * @param auth {@link #AUTH_PRIVILEGED} / {@link #AUTH_NOTIFICATION_LISTENER}
     * @return true 表示需要组件名
     */
    public static boolean needsListenerComponent(int auth) {
        return auth != AUTH_PRIVILEGED;
    }

    /**
     * 一条授权方式在界面上值不值得提示「请去打开通知使用权」。
     *
     * <p>特权那一条<b>不需要</b>通知使用权，界面若仍写「未开启通知使用权」就是在说假话；
     * 这也是本轮唯一一处会改变现有提示文案的地方。
     *
     * @param auth 授权方式
     * @return true 表示这一档确实要求通知使用权
     */
    public static boolean requiresNotificationListener(int auth) {
        return auth != AUTH_PRIVILEGED;
    }
}
