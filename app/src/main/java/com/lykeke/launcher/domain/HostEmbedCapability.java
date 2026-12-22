package com.lykeke.launcher.domain;

/**
 * 「本机能不能把别的应用嵌进桌面」的纯逻辑判定（domain 层，零 Android import，可 JVM 单测）。
 *
 * <hr>
 * <p><b>它回答的是三态，不是一个是非题</b>。三种「不能嵌」在用户那里是三句不同的话：
 * <table>
 *   <tr><th>状态</th><th>含义</th><th>用户能做什么</th></tr>
 *   <tr><td>{@link State#AVAILABLE}</td><td>版本够、特权也拿到了</td><td>直接把应用嵌进来</td></tr>
 *   <tr><td>{@link State#NO_PRIVILEGE}</td><td>系统做得到，但本应用没有平台签名授权</td>
 *       <td>换平台签名重打包；否则只能整屏打开</td></tr>
 *   <tr><td>{@link State#UNSUPPORTED}</td><td>这台车的系统根本建不出承载别人的显示</td>
 *       <td>什么都做不了，整屏打开是唯一的路</td></tr>
 * </table>
 * 把后两者合成一句「不支持」，用户就会对着一个自己签个名就能开的开关干瞪眼。
 *
 * <hr>
 * <p><b>为什么门槛常量是 17，而实现细节在后面几档</b>（证据均取自
 * {@code $ANDROID_HOME/platforms/android-34/data/api-versions.xml}）：
 * <ul>
 *   <li>{@code android.hardware.display.DisplayManager} 类 <b>since 17</b>；</li>
 *   <li>{@code android.hardware.display.VirtualDisplay} 类 <b>since 19</b>，
 *       六参 {@code DisplayManager.createVirtualDisplay(String,int,int,int,Surface,int)}
 *       同样 <b>since 19</b>；{@code resize(III)} 与 {@code setSurface(Surface)} 是 20 / 21；</li>
 *   <li>把<b>别的应用</b>起在指定显示上的 {@code ActivityOptions.setLaunchDisplayId(int)}
 *       是 <b>26</b>（同一份文件：{@code since="26"}）。</li>
 * </ul>
 * 所以 17 只是「显示服务这门类存在」的下界，17~18 上虚拟屏这门类压根不在。
 * 这一档差别<b>不靠版本号硬猜</b>：第三个入参 {@code systemAvailable} 是运行期实测的
 * 「显示栈这会真能用吗」（见 {@code data/PrivilegedEmbedder#displayStackReady()}），
 * 17~18 上它必然为 false，于是结论诚实地落到 {@link State#UNSUPPORTED} 而不是
 * 「权限不足」。一个号只回答一个问题：本类回答「能不能嵌」，能嵌到多深由
 * {@code pip/VirtualDisplayTier} 另说。
 *
 * <p><b>与能力门 107 的分工</b>：能力门 {@link ICapabilityGate#FEATURE_HOST_EMBED}
 * 回答「这台车有没有那把钥匙」（只看注入的探针布尔）；本类把钥匙、版本、
 * 系统实况三者合起来翻成人话。界面只需要问本类，不必自己拼条件。
 */
public final class HostEmbedCapability {

    /** 三态。名字即结论，括号里那句是它对人意味着什么。 */
    public enum State {

        /** 能嵌：版本够 + 系统可用 + 特权在。 */
        AVAILABLE,

        /** 系统做得到，但本应用拿不到平台签名的特权，只能整屏打开。 */
        NO_PRIVILEGE,

        /** 这台车做不到：系统版本太低，或显示栈在这台车上不可用。 */
        UNSUPPORTED
    }

    /**
     * 显示服务这门类存在的下界（{@code DisplayManager} 的 {@code since}）。
     *
     * <p>低于它连门都没有，无需再问系统实况。
     */
    public static final int MIN_SDK = 17;

    /** 版本不够时那一句：说清是「建不出显示」，不是「没授权」。 */
    static final String REASON_VERSION =
            "本车机系统版本较低，建不出能承载别的应用的显示";

    /** 版本够但显示栈不成时那一句：两种成因（服务拿不到 / 接口被裁）合成一句，界面不必分辨。 */
    static final String REASON_NO_DISPLAY =
            "本车机没有可承载别的应用的显示服务";

    /** 有显示栈、只差特权时那一句：这是用户唯一能自己解决的一档。 */
    static final String REASON_NO_PRIVILEGE =
            "本应用没有平台签名授权，不能把别的应用嵌进桌面，点开会整屏打开";

    /** 「差授权」那一句（{@link State#NO_PRIVILEGE}）；平台层启动失败时直接引这里，不另抄一份。 */
    public static String reasonNoPrivilege() {
        return REASON_NO_PRIVILEGE;
    }

    private final State state;
    private final String reason;

    private HostEmbedCapability(State state, String reason) {
        this.state = state;
        this.reason = reason;
    }

    /**
     * 判定一次。
     *
     * <p>顺序即优先级：先排除「这台车做不到」，再说「差授权」。反过来说成
     * 「没授权」会让用户在低版本车机上白找一遍签名。
     *
     * @param sdkInt             系统版本号
     * @param holdsManageStacks  本应用是否真拿到了 {@code MANAGE_ACTIVITY_STACKS}（探针结果）
     * @param systemAvailable    运行期实测：显示栈这会能用吗（见类注释）
     * @return 判定结果，永不为 null
     */
    public static HostEmbedCapability of(int sdkInt, boolean holdsManageStacks,
                                         boolean systemAvailable) {
        if (sdkInt < MIN_SDK) {
            return new HostEmbedCapability(State.UNSUPPORTED, REASON_VERSION);
        }
        if (!systemAvailable) {
            return new HostEmbedCapability(State.UNSUPPORTED, REASON_NO_DISPLAY);
        }
        if (!holdsManageStacks) {
            return new HostEmbedCapability(State.NO_PRIVILEGE, REASON_NO_PRIVILEGE);
        }
        return new HostEmbedCapability(State.AVAILABLE, "");
    }

    /** 三态。 */
    public State state() {
        return state;
    }

    /** 能不能真内嵌（＝{@link State#AVAILABLE}）。 */
    public boolean isAvailable() {
        return state == State.AVAILABLE;
    }

    /**
     * 给用户看的那一句话。
     *
     * @return 可用时为空串；不可用时一定非空，且点明了是版本 / 显示 / 授权中的哪一档
     */
    public String reason() {
        return reason;
    }

    /** 状态的稳定标识（日志与单测用，不含用户数据）。 */
    public String stateName() {
        switch (state) {
            case AVAILABLE:
                return "available";
            case NO_PRIVILEGE:
                return "no_privilege";
            default:
                return "unsupported";
        }
    }

    @Override
    public String toString() {
        return "HostEmbedCapability{" + stateName() + ", " + reason + "}";
    }
}
