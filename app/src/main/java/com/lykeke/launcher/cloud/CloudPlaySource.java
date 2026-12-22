package com.lykeke.launcher.cloud;

/**
 * 音乐页两个播放源的定义与切换规则（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * 是 {@code boolean}（true=本机文件 / false=外部音乐）。云盘一进来，"false"就同时指
 * 「拉起别人的 App」和「自己播远端文件」两种完全不同的行为——语义撞车。
 * 扩成枚举值是唯一不产生歧义的写法（`docs/云盘音乐接入方案.md` §4.4 末的建议）。
 *
 * 全工程再也造不出这个值。留一枚谁都造不出来的枚举值只会误导：读代码的人会以为蓝牙来源
 * 还在，{@code fromToken("bluetooth")} 还会把老配置静默还原成一个行为等同本地态的状态。
 * 真要恢复蓝牙来源，把枚举值加回来会让所有「按来源分支」的代码在编译期被逐处复核，
 * 这比留一枚空值安全得多。
 *
 * <p><b>顺序即界面顺序</b>：{@link #values()} 的声明顺序就是音乐页来源片的排列顺序
 * （本地 → 云盘 → 收音机），改顺序会直接改变界面，因此不提供自定义顺序的入口。
 */
public enum CloudPlaySource {

    /** 本机文件（{@code MediaStore} 扫出来的）。 */
    LOCAL("local"),

    /** 云盘（WebDAV）。 */
    CLOUD("cloud"),

    /**
     *
     * <p><b>它和前两档有一处本质区别</b>：声音不是本工程放出来的，而是车机自己的
     * 收音机模块。因此切换进入这一档时必须<b>把本工程的播放器停掉</b>（否则两路音频
     * 同时在响），并且不能给一个假的进度条（收音机没有「播放位置」这个概念）。
     * 这两条都由 {@link #playsInternally()} 区分，界面据此收版式。
     *
     * <p>加在<b>末尾</b>：枚举声明顺序即来源片顺序（本地 → 云盘 → 收音机），
     * 前两档的顺序一个字没动，老配置的解读不受影响。
     */
    RADIO("radio");

    /** 落盘用的稳定 token（不随枚举改名而变，报告与日志里用它）。 */
    public final String token;

    CloudPlaySource(String token) {
        this.token = token;
    }

    /** 是否需要网络（只有云盘需要）。 */
    public boolean needsNetwork() {
        return this == CLOUD;
    }

    /**
     * 声音是不是本工程自己放出来的。
     *
     * <p>{@link #RADIO} 返回 false——收音机是车机自己的模块在出声，
     * 本工程只发控制指令。界面据此决定「要不要显示进度条 / 波形 / 歌词」：
     * 那些都依赖我们自己的播放内核有进度与解码结果，收音机一样都没有。
     *
     * @return 本地与云盘返回 true，收音机返回 false
     */
    public boolean playsInternally() {
        return this != RADIO;
    }

    /**
     * 从落盘 token 还原。
     *
     * @param token 存过的值
     * @return 对应枚举；未知 / 空一律回落 {@link #LOCAL}（老配置零迁移成本）
     */
    public static CloudPlaySource fromToken(String token) {
        if (token != null) {
            for (CloudPlaySource value : values()) {
                if (value.token.equals(token)) {
                    return value;
                }
            }
        }
        return LOCAL;
    }

    /**
     * 用户点了一片来源之后，实际该切到哪一态。
     *
     * <p><b>这里只回答"能不能切"，不执行切换</b>：切源要释放播放器、作废在途请求、
     * 重铺界面，那些是控制器的活。把这个判定做成纯函数是为了让"云盘没配就别切过去"
     * 这类规则能在 JVM 上钉死。
     *
     * @param requested    用户点的目标
     * @param cloudUsable  云盘此刻是否可用（已配地址 + 密码能解开 / 匿名）
     * @return 实际要切到的态：请求云盘但不可用时**保持**在当前态（返回 current）
     */
    public static CloudPlaySource resolve(CloudPlaySource requested, CloudPlaySource current,
                                          boolean cloudUsable) {
        return resolve(requested, current, cloudUsable, false);
    }

    /**
     *
     * <p><b>为什么另开一个重载而不是改三参的签名</b>：三参版在单测与既有调用点里有 8 处，
     * 改签名会让这 8 处被迫传一个它们不关心的参数。三参版现在<b>按「收音机不可用」</b>
     * 转调本方法——「没探测到收音机就不许切过去」是安全侧的默认值，与能力门
     * 「宁可置灰也不误放行」同一口径。
     *
     * @param requested    用户点的目标
     * @param current      当前态
     * @param cloudUsable  云盘此刻是否可用
     * @param radioUsable  收音机此刻是否可切（能力门放行 ＋ 绑上了 ＋ 描述符对得上）
     * @return 实际要切到的态；请求的那一档不可用时**保持**在当前态
     */
    public static CloudPlaySource resolve(CloudPlaySource requested, CloudPlaySource current,
                                          boolean cloudUsable, boolean radioUsable) {
        if (requested == null) {
            return current == null ? LOCAL : current;
        }
        if (requested == CLOUD && !cloudUsable) {
            return current == null ? LOCAL : current;
        }
        if (requested == RADIO && !radioUsable) {
            return current == null ? LOCAL : current;
        }
        return requested;
    }

    /**
     * 收音机不可用时，用户点了收音机片该看到哪句提示。
     *
     * <p>与 {@link #unavailableHint(boolean)} 分开：收音机没有「配置地址」这一说，
     * 它的失败原因只有「本车机没有这个服务 / 正在连接 / 接口不匹配」三种，
     * 具体是哪一种由 {@code radio/RadioAvailability#hintOf(int)} 给。
     *
     * 「已留在当前来源」当时是<b>假话</b>——那版实现先停歌再判定，失败路径不回滚，
     * 用户看到的来源确实没换，但在播的那首歌已经被停掉了。现在两件事都修了：
     * 行为上失败只暂停不释放并当场续播（{@code music/RadioSourceSwitch}），
     * 文案上把「播放状态也没变」明说出来——用户能验证的那件事必须写在提示里。
     *
     * @return 固定的一句兜底提示（更具体的那句由 RadioAvailability 提供）
     */
    public static String radioUnavailableHint() {
        return "收音机来源当前不可用，原来的来源和播放状态都没变";
    }

    /**
     * 云盘不可用时，用户点了云盘片该看到哪句提示。
     *
     * @param configured 地址是否填过
     * @return 中文提示；可用时返回空串
     */
    public static String unavailableHint(boolean configured) {
        return configured ? "云盘连不上，已留在当前来源" : "还没配置云盘地址，请先到设置里填写";
    }
}
