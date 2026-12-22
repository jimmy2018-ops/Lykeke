package com.lykeke.launcher.keepalive;

/**
 * 「本应用现在是默认桌面吗、输入相关的服务还活着吗」的判定（纯逻辑，零 Android import，
 * 差距表 #155）。
 *
 * <p><b>补的是什么</b>：{@link KeepAliveController} 早有一套完整的保活编排
 * （前台服务 / 自检 / 重启 / 落盘在途标记），但它<b>一路都假设自己是默认桌面</b>——
 * {@code isBootAutostartAvailable()} 只是拿来做界面提示，编排里一次都没据此收手。
 * 后果：用户没把本应用设成默认桌面时，保活照样拉起常驻服务、照样占着前台通知位，
 * 而「开机自启」永远不会发生（系统只拉默认桌面）——用户看到的是一颗天天在后台亮着的
 * 通知，却仍然要点图标进来。
 *
 * <p><b>本类的三条判定</b>：
 * <ol>
 *   <li>{@link #shouldKeepAlive}：不是默认桌面时<b>不做「等系统拉我」那一套</b>，
 *       但仍允许用户手动打开常驻（那是他自己的选择）；</li>
 *   <li>{@link #inputServicesHealthy}：输入法 / 无障碍这类「靠系统绑定」的服务，
 *       判断它们此刻在不在；判不出来时如实返回不可知，不假装健康；</li>
 *   <li>{@link #nextCheckDelayMs}：健康时按固定节拍复检，不健康时缩短间隔——坏掉的东西
 *       要尽快被发现，好的东西不该反复问（老车机上每次查询都要跨进程）。</li>
 * </ol>
 *
 * <p><b>为什么单独一个类</b>：三条判定各有边界（判定失败 / 部分可用 / 刚开机还没绑上），
 * 每条都要单测。埋在 {@code KeepAliveController} 里就只能靠真机反复试。
 */
public final class InputServiceHealth {

    /** 服务状态：健康（已授权且已绑定）。 */
    public static final int HEALTHY = 0;

    /** 服务状态：已授权但还没绑上（刚开机 / 系统回收后正在重绑）。 */
    public static final int PENDING = 1;

    /** 服务状态：没授权（用户没在系统设置里打开）。 */
    public static final int NOT_AUTHORIZED = 2;

    /** 服务状态：判不出来（系统不让查 / 查询抛异常）。 */
    public static final int UNKNOWN = 3;

    /** 健康时的复检节拍（毫秒）：5 分钟，够懒、又能在一两次节拍内发现服务掉了。 */
    public static final long HEALTHY_INTERVAL_MS = 5L * 60L * 1000L;

    /** 不健康时的复检节拍（毫秒）：1 分钟，坏掉的东西要尽快被发现。 */
    public static final long UNHEALTHY_INTERVAL_MS = 60L * 1000L;

    private InputServiceHealth() {
    }

    /**
     * 该不该做「等系统开机拉我」那套保活。
     *
     * <p><b>三条输入怎么组合</b>：
     * <ul>
     *   <li>不是默认桌面 → <b>false</b>。系统只拉默认桌面，此时拉起常驻服务只能换来一颗
     *       天天亮着、却什么也没保住的常驻通知；</li>
     *   <li>是默认桌面且用户开着保活 → true，正常编排；</li>
     *   <li>是默认桌面但用户没开 → false（开关的语义优先）。</li>
     * </ul>
     *
     * @param isDefaultHome 本应用是否是默认桌面（{@code DefaultHomeState#isYes()} 的结果）
     * @param userEnabled   用户是否开着保活总开关
     * @return true 表示该按「开机自启」那套编排常驻
     */
    public static boolean shouldKeepAlive(boolean isDefaultHome, boolean userEnabled) {
        return isDefaultHome && userEnabled;
    }

    /**
     * 该不该拉起常驻服务。
     *
     * <p>与 {@link #shouldKeepAlive} 的差别：<b>不是默认桌面时仍允许手动常驻</b>——
     * 用户可能只是想让悬浮球 / Dock 在别的应用上也在，那是明确的选择。
     * 所以这一档只看用户开关，不看默认桌面。
     *
     * @param userEnabled 用户是否开着保活总开关
     * @return true 表示该起常驻服务
     */
    public static boolean shouldStartResident(boolean userEnabled) {
        return userEnabled;
    }

    /**
     * 输入类服务的健康状况（由调用方给出的两个布尔折算，本方法只做归一）。
     *
     * @param authorized 系统设置里是否已授权
     * @param connected  服务此刻是否已连上
     * @return {@link #HEALTHY} / {@link #PENDING} / {@link #NOT_AUTHORIZED}
     */
    public static int stateOf(boolean authorized, boolean connected) {
        if (!authorized) {
            return NOT_AUTHORIZED;
        }
        return connected ? HEALTHY : PENDING;
    }

    /**
     * 一组服务里最差的那一档（用于「至少要有一个能用」之外的多服务汇总）。
     *
     * <p>优先级：{@link #HEALTHY} < {@link #PENDING} < {@link #NOT_AUTHORIZED}
     * < {@link #UNKNOWN}（未知排最后，因为「不知道」不该被当成「坏」，
     * 但它也不该被算成健康）。
     *
     * @param states 各服务状态；null 或空表返回 {@link #UNKNOWN}
     * @return 最差的那一档
     */
    public static int worstOf(int[] states) {
        if (states == null || states.length == 0) {
            return UNKNOWN;
        }
        int worst = HEALTHY;
        for (int state : states) {
            if (rank(state) > rank(worst)) {
                worst = normalize(state);
            }
        }
        return worst;
    }

    /**
     * 这组服务整体健康吗（全部 HEALTHY 才算）。
     *
     * <p><b>为什么要求全部</b>：输入法与本应用的无障碍服务缺一不可——少了输入法，
     * 方控抓码页没法输入文字；少了无障碍，全局动作不可用。只报「部分可用」会让用户
     * 以为都好了。
     *
     * @param states 各服务状态
     * @return true 表示全绿
     */
    public static boolean inputServicesHealthy(int[] states) {
        if (states == null || states.length == 0) {
            return false;                 // 没有任何服务＝没有健康的对象，别报绿
        }
        for (int state : states) {
            if (normalize(state) != HEALTHY) {
                return false;
            }
        }
        return true;
    }

    /**
     * 下次复检的间隔。
     *
     * @param healthy 当前是否健康
     * @return 健康时 {@link #HEALTHY_INTERVAL_MS}，否则 {@link #UNHEALTHY_INTERVAL_MS}
     */
    public static long nextCheckDelayMs(boolean healthy) {
        return healthy ? HEALTHY_INTERVAL_MS : UNHEALTHY_INTERVAL_MS;
    }

    /**
     * 状态的界面说法（设置页 / 诊断页用；不含技术术语，也不写「请重试」这类空话）。
     *
     * @param state 状态码
     * @return 一句人话；未知值按「判不出来」处理
     */
    public static String describe(int state) {
        switch (normalize(state)) {
            case HEALTHY:
                return "服务正常";
            case PENDING:
                return "已授权，正在等系统绑定";
            case NOT_AUTHORIZED:
                return "还没在系统设置里打开";
            default:
                return "这次没判出来";
        }
    }

    /** 未登记的状态码收敛到 {@link #UNKNOWN}。 */
    static int normalize(int state) {
        if (state == HEALTHY || state == PENDING || state == NOT_AUTHORIZED) {
            return state;
        }
        return UNKNOWN;
    }

    /** 排序权重：越大越差。 */
    private static int rank(int state) {
        switch (normalize(state)) {
            case HEALTHY:
                return 0;
            case PENDING:
                return 1;
            case NOT_AUTHORIZED:
                return 2;
            default:
                return 3;
        }
    }
}
