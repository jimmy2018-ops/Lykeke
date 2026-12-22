package com.lykeke.launcher.radio;

/**
 * 收音机来源的可用性判定（业务领域层纯逻辑，零 {@code android.*}）。
 *
 * <p><b>为什么要单独一个判定类</b>：这一档来源能不能用，取决于三件互不相同的事——
 * ①车机上装没装那个服务；②绑定成没成；③绑上之后对方认不认接口描述符。
 * 三者任一不成立，界面都该说清楚是哪一件，而不是笼统来一句「不可用」。
 * 判定做成纯函数（入参三个布尔，出一个等级与一句人话），才能在 JVM 上逐档钉死，
 * 不必为了测「服务不在」去造一台没有收音机的车。
 *
 * <p><b>绝不崩</b>：本类没有一行 {@code throw}。所有失败态都只是返回值不同，
 * 调用方拿到 {@link #LEVEL_UNSUPPORTED} 就把来源片置灰并显示 {@link #hintOf(int)}，
 * 一条路径走完，不用 try/catch 兜。
 *
 * <p><b>为什么描述符要单独判</b>：包装着、服务也绑上了，但对方不是我们观察的那个服务
 * （换了固件 / 同包名被别的应用占用 / 只回了个空 Binder）时，无脑 transact 会拿到
 * 无意义的返回值，界面就会显示「FM 87.50」这种看着正常其实是垃圾的读数。
 * 拿 {@code INTERFACE_TRANSACTION} 问一次描述符，是唯一能识别这种情况的手段。
 */
public final class RadioAvailability {

    /** 车机上没有这个服务：来源整档不可用（置灰）。 */
    public static final int LEVEL_UNSUPPORTED = 0;

    /** 服务在，但还没绑上（初始态 / 绑定中）。 */
    public static final int LEVEL_IDLE = 1;

    /** 绑上了、描述符也对：可以调。 */
    public static final int LEVEL_READY = 2;

    /** 绑上了，但对方不是观察到的那个服务（描述符不符）或 transact 抛异常。 */
    public static final int LEVEL_MISMATCH = 3;

    /**
     * 判定当前处于哪一档。
     *
     * <p>顺序即优先级：包不在就一律 {@link #LEVEL_UNSUPPORTED}，
     * 不再看后面两个入参——没装的东西谈「绑没绑上」没有意义。
     *
     * @param serviceInstalled 车机上有没有这个包（{@code PackageManager} 查得到）
     * @param bound            当前是否持有一个已绑定的 Binder
     * @param descriptorOk     绑上的 Binder 回的接口描述符是否与预期一致
     * @return 四个等级之一
     */
    public static int levelOf(boolean serviceInstalled, boolean bound, boolean descriptorOk) {
        if (!serviceInstalled) {
            return LEVEL_UNSUPPORTED;
        }
        if (!bound) {
            return LEVEL_IDLE;
        }
        return descriptorOk ? LEVEL_READY : LEVEL_MISMATCH;
    }

    /**
     * 该等级能不能调（能不能点、能不能调频）。
     *
     * @param level {@link #levelOf} 的结果
     * @return 只有 {@link #LEVEL_READY} 返回 true
     */
    public static boolean canControl(int level) {
        return level == LEVEL_READY;
    }

    /**
     * 该等级的说明文案（界面直接显示，已本地化，不含技术术语）。
     *
     * @param level {@link #levelOf} 的结果
     * @return 一句人话；未知等级返回通用文案
     */
    public static String hintOf(int level) {
        switch (level) {
            case LEVEL_UNSUPPORTED:
                return "本车机上没有收音机服务，无法作为播放来源";
            case LEVEL_IDLE:
                return "正在连接车机收音机…";
            case LEVEL_READY:
                return "已连接车机收音机";
            case LEVEL_MISMATCH:
                return "车机收音机接口不匹配，已停用该来源";
            default:
                return "收音机来源当前不可用";
        }
    }

    /**
     * 服务在但调不动的场景，给用户的操作建议。
     *
     * <p>{@link #LEVEL_UNSUPPORTED} 时<b>没有建议</b>——车机上没有的东西，
     * 让用户去「重试」只是让他多点几次。这是本方法与 {@link #hintOf} 分开的原因。
     *
     * @param level 等级
     * @return 可操作的建议；没有可做的事时返回空串
     */
    public static String adviceOf(int level) {
        if (level == LEVEL_IDLE) {
            return "若长时间停在连接中，请确认原车收音机应用未被禁用";
        }
        if (level == LEVEL_MISMATCH) {
            return "重启车机后可再试一次";
        }
        return "";
    }

    /** 工具类不实例化。 */
    private RadioAvailability() {
    }
}
