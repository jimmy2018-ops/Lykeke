package com.lykeke.launcher.domain;

/**
 * 「此刻前台是哪个应用」的探测结果（业务领域层，纯 Java，零 android import）。
 *
 * <hr>
 * <p><b>为什么结果不是一个 {@code String}</b>
 *
 * <p>派单硬要求「探测结果要能表达不可知，不要用 null 或空串糊弄」。这不是洁癖：
 * 下游三条功能对「不知道」的处理各不相同，而它们都必须能和「知道但不是我关心的那个」区分开。
 * <ul>
 *   <li>#39 Dock 按包名隐藏：<b>不可知时 Dock 保持显示</b>（宁可多显示，不可误隐藏），
 *       并要在设置页说一句「本机不支持此功能」；</li>
 *   <li>#30 返回球：不可知时退回老口径（离开桌面就显示球），不能因为判不出就永远不显示；</li>
 *   <li>授权引导：只有 {@link #NOT_AUTHORIZED} 才该出「去开启使用情况访问」那一行，
 *       {@link #UNKNOWN} 出了就是骗用户去点一个点了也没用的开关。</li>
 * </ul>
 * 把四种情况塞进一个可空的字符串，「没授权」与「本机这档根本没手段」就再也分不开了。
 *
 * <p><b>四个状态，互斥且穷尽</b>：
 * <table border="1">
 *   <caption>状态语义</caption>
 *   <tr><th>状态</th><th>{@link #packageName()}</th><th>什么时候出现</th><th>调用方该做什么</th></tr>
 *   <tr><td>{@link #KNOWN}</td><td>非空</td>
 *       <td>API 19~20 走通了任务栈，或 API 22+ 走通了使用统计</td>
 *       <td>按包名正常判定是否命中隐藏名单</td></tr>
 *   <tr><td>{@link #NOT_AUTHORIZED}</td><td>null</td>
 *       <td>API 22+ 且本机支持使用统计，但用户还没在系统设置里授予「使用情况访问」</td>
 *       <td>保持显示并给出可点的授权引导</td></tr>
 *   <tr><td>{@link #UNSUPPORTED}</td><td>null</td>
 *       <td>API 21（两种手段之间的空档），或本机系统把使用统计裁掉了</td>
 *       <td>保持显示并在设置页如实写「本机不支持此功能」</td></tr>
 *   <tr><td>{@link #UNKNOWN}</td><td>null</td>
 *       <td>手段存在、权限也有，但这次查询失败 / 返回空 / 抛异常</td>
 *       <td>保持显示，下一拍重试；<b>不弹任何提示</b></td></tr>
 * </table>
 *
 * <p><b>{@link #UNSUPPORTED} 与 {@link #UNKNOWN} 为什么必须分开</b>：前者是「这台车永远不行」，
 * 后者是「这一拍没拿到」。把它俩合成一个，设置页会在一次偶发查询失败之后永久写上
 * 「本机不支持」——那是骗人，而且再也不会自己好。
 */
public final class ForegroundApp {

    /** 判出来了：{@link #packageName()} 是此刻前台那个应用的包名。 */
    public static final int KNOWN = 0;

    /** 有手段但没授权：用户去系统设置里点一次「使用情况访问」就能好。 */
    public static final int NOT_AUTHORIZED = 1;

    /** 本机这一档没有任何可用手段：再点多少次授权也变不出来。 */
    public static final int UNSUPPORTED = 2;

    /** 手段与授权都在，但这次没查到：下一拍重试，不是错误也不是终态。 */
    public static final int UNKNOWN = 3;

    private static final ForegroundApp UNSUPPORTED_INSTANCE =
            new ForegroundApp(UNSUPPORTED, null);

    private static final ForegroundApp UNKNOWN_INSTANCE = new ForegroundApp(UNKNOWN, null);

    private static final ForegroundApp NOT_AUTHORIZED_INSTANCE =
            new ForegroundApp(NOT_AUTHORIZED, null);

    private final int state;

    private final String packageName;

    private ForegroundApp(int state, String packageName) {
        this.state = state;
        this.packageName = packageName;
    }

    /**
     * 判出来了。
     *
     * <p>包名空 / 全空白时<b>不返回 {@link #KNOWN}</b>，而是退化成 {@link #UNKNOWN}：
     * 「知道前台是空字符串」在 Android 上不存在，那只可能是上游解析出错。
     *
     * @param packageName 前台应用包名；null 或空白时返回 {@link #unknown()}
     * @return 永不为 null
     */
    public static ForegroundApp known(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return UNKNOWN_INSTANCE;
        }
        return new ForegroundApp(KNOWN, packageName.trim());
    }

    /** 有手段但没授权。 */
    public static ForegroundApp notAuthorized() {
        return NOT_AUTHORIZED_INSTANCE;
    }

    /** 本机这一档没有可用手段。 */
    public static ForegroundApp unsupported() {
        return UNSUPPORTED_INSTANCE;
    }

    /** 这次没查到，下一拍重试。 */
    public static ForegroundApp unknown() {
        return UNKNOWN_INSTANCE;
    }

    /** 状态码，取值见本类四个状态常量。 */
    public int state() {
        return state;
    }

    /** 前台应用包名；只有 {@link #KNOWN} 时非 null，其余三态一律 null。 */
    public String packageName() {
        return packageName;
    }

    /** 是否判出来了。 */
    public boolean isKnown() {
        return state == KNOWN;
    }

    /**
     * 是否「现在不能判」（三种非 KNOWN 态的统称）。
     *
     * <p>下游写成 {@code if (fg.cannotTell()) { 保持显示 } } 比三个 {@code ||} 更难写漏。
     */
    public boolean cannotTell() {
        return state != KNOWN;
    }

    /** 状态的中文说法（写日志与设置页提示用；不含任何技术术语）。 */
    public String describe() {
        switch (state) {
            case KNOWN:
                return "已识别前台应用";
            case NOT_AUTHORIZED:
                return "还没授权读取使用情况";
            case UNSUPPORTED:
                return "本机不支持识别前台应用";
            default:
                return "这次没识别出来";
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ForegroundApp)) {
            return false;
        }
        ForegroundApp that = (ForegroundApp) other;
        if (state != that.state) {
            return false;
        }
        return packageName == null ? that.packageName == null
                : packageName.equals(that.packageName);
    }

    @Override
    public int hashCode() {
        int result = state;
        result = 31 * result + (packageName == null ? 0 : packageName.hashCode());
        return result;
    }

    @Override
    public String toString() {
        return packageName == null ? describe() : describe() + "：" + packageName;
    }
}
