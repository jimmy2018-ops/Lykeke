package com.lykeke.launcher.data;

/**
 *
 * <p><b>它解决的问题</b>：安全红线要求「行驶状态未知时默认禁止真写，宁可测不出」。
 * 而全工程原本没有一份可信的行驶状态：{@code camera360/Camera360Controller} 的
 * {@code currentGear} 出厂值就是 {@code "P"}——那是「没收到过档位广播」时的兜底值，
 * 拿它当「在驻车」正好把红线判反了。
 *
 * <p><b>本类的口径</b>：只有<b>本进程真的收到过一条写着 P 档的广播</b>才算驻车；
 * 没收到过、收到过别的档位、解析不出档位，一律 {@code false}（＝禁止）。
 * 换句话说，<b>「不知道」与「在开」在后果上等价</b>，这正是红线要的方向。
 *
 * <p><b>为什么是静态桥</b>：档位来自 {@code camera360/CarSignalReceiver}——
 * 它由 Android Framework 按 Manifest 实例化，不归本应用构造，拿不到构造注入的机会
 * （与 {@code data/KeyCaptureAccessibilitySource} 同一性质，项目约定 §4 已就此类情形
 * 立过豁免）。桥只收一个<b>字符串常量</b>，不持有 Context、不持有 View、不持有 Receiver。
 *
 * <p><b>为什么不清零</b>：收到 P 之后又收到 D，会被下一条覆盖成 D——不需要过期时间。
 * 熄火断电即进程结束，状态随之归零，回到「未知＝禁止」。
 *
 * <p><b>零外联零落盘</b>：一个静态字段，不写盘、不联网、不打日志（档位属车况，
 * 与「日志不写定位/车架号」同一条口径，没必要落盘）。
 */
public final class ParkingState {

    /** 档位未知：没收到过任何档位广播。 */
    public static final String GEAR_UNKNOWN = null;

    /** 驻车档。只有这个值才让 {@link #isParkedConfirmed()} 返回 true。 */
    private static final String GEAR_PARK = "P";

    /** 最近一条档位广播的值；{@code null} 表示进程启动以来没收到过。 */
    private static volatile String lastGear = GEAR_UNKNOWN;

    private ParkingState() {
    }

    /**
     * 记一条档位广播。
     *
     * <p>由 {@code camera360/CarSignalReceiver} 在解析出档位后调用。
     * 传 null / 空串视为<b>无效观测</b>，不覆盖已有值（宁可保留上一次的真值，
     * 也不要被一条空广播打回「未知」）。
     *
     * @param gear 归一化后的档位字符串（P / R / N / D）；null 或空串时忽略
     */
    public static void observe(String gear) {
        if (gear == null || gear.trim().isEmpty()) {
            return;
        }
        lastGear = gear.trim().toUpperCase(java.util.Locale.US);
    }

    /**
     * 是否<b>确证</b>在驻车。
     *
     * <p>只有「本进程收到过一条 P 档广播」才为 true。未知一律 false——
     * 调用方据此禁止真写，不允许「大概是在停着」这种推断。
     *
     * @return true 表示可以真写一次车控
     */
    public static boolean isParkedConfirmed() {
        return GEAR_PARK.equals(lastGear);
    }

    /**
     * 最近一次观测到的档位，仅供诊断页显示；没收到过返回 {@code "未知"}。
     *
     * @return 档位字符串或「未知」，永不为 null
     */
    public static String lastGear() {
        String local = lastGear;
        return local == null ? "未知" : local;
    }

    /**
     * 最近一次观测到的档位，<b>未经文案化</b>：没收到过返回 {@link #GEAR_UNKNOWN}（null）。
     *
     * <p><b>与 {@link #lastGear()} 的区别</b>：那个是诊断页的展示串（"未知"），
     * 拿来当判断依据会得到「未知是个档位」这种错。需要真值（例如仪表皮肤顶部开口
     * 要决定「显挡位还是留空」）时用本方法。
     *
     * @return 归一化大写档位（P / R / N / D…）；没收到过任何广播时为 null
     */
    public static String peekGear() {
        return lastGear;
    }

    /** 单测入口：把状态清回「未知」，避免用例之间互相污染。 */
    static void resetForTest() {
        lastGear = GEAR_UNKNOWN;
    }
}
