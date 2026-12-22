package com.lykeke.launcher.climate;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p><b>补的是什么</b>：用户在「把车停下走人」之后，空调该不该自己动——按用户配置给出
 * 一组空调副作用。<b>本机拿不到那一路信号</b>
 * （见 {@link ParkExitSignalSource} 的类注释），所以本轮把「下车之后按用户配置做什么」
 * 这一段<b>完整做出来并能单测</b>，信号源一侧留成可插拔接口。
 *
 * <p><b>三档策略，默认「什么都不做」</b>：
 * <ul>
 *   <li>{@link #KEEP}：保持下车前的空调状态（默认档）。安全优先——用户没表过态时，
 *       车不该自己动手；</li>
 *   <li>{@link #TURN_OFF}：关空调（AC 与总开关都关；风量归零）；</li>
 *   <li>{@link #REMIND_ONLY}：什么都不改，只在界面上给一句提醒。</li>
 * </ul>
 * 默认档之所以是 {@link #KEEP} 而不是「关空调」：老车机上空调是舒适性设备，
 * 熄火后自己关掉不会伤人；但「自己动手」这件事一旦出错（比如误判下车），
 * 代价是用户第二天上车发现空调被关了。默认不动手，把选择权留给用户。
 *
 * <p><b>只描述「该做什么」，不亲自执行</b>：本类产出 {@link Action}，
 * 真正调空调的下发在 {@link ParkExitCoordinator}，那里才认识 {@code IHvacController}。
 * 这样策略本身零 Android、零 IO，可以在 JVM 单测里把每一档钉死。
 *
 * <p>落盘键名固定，改名等于把用户已存的选择丢掉。
 */
public final class ParkExitPolicy {

    /** 保持下车前的空调状态（默认，安全档）。 */
    public static final int KEEP = 0;
    /** 关空调。 */
    public static final int TURN_OFF = 1;
    /** 只提醒，不改任何东西。 */
    public static final int REMIND_ONLY = 2;

    /** 策略取值下限。 */
    public static final int MIN = KEEP;
    /** 策略取值上限。 */
    public static final int MAX = REMIND_ONLY;

    /** 落盘键：下车策略。 */
    public static final String KEY_POLICY = "hvac_park_exit_policy";

    /** 出厂默认：什么都不做。 */
    public static final int DEFAULT_POLICY = KEEP;

    private ParkExitPolicy() {
    }

    /** 取值是否合法。 */
    public static boolean isValid(int policy) {
        return policy >= MIN && policy <= MAX;
    }

    /**
     * 钳制到合法取值。
     *
     * <p>越界一律回落到 {@link #DEFAULT_POLICY}（而不是钳到最近的端点）：
     * 存坏了的配置说明这份数据不可信，此时最该做的是「什么都不做」，
     * 而不是把它当成「用户想要关空调」。
     *
     * @param policy 任意整数
     * @return 合法策略值
     */
    public static int clamp(int policy) {
        return isValid(policy) ? policy : DEFAULT_POLICY;
    }

    /**
     * 该策略在下车时要做什么。纯函数，可单测。
     *
     * @param policy 策略值，越界按 {@link #clamp} 处理
     * @param hvacOn 下车前空调是不是开着
     * @return 要执行的动作，永不为 null
     */
    public static Action actionFor(int policy, boolean hvacOn) {
        int safe = clamp(policy);
        if (safe == TURN_OFF) {
            // 空调本来就是关的 → 没有可做的动作。不产生一次无谓的下发，
            // 也就不会在「本来就是关」的情况下白白让车上记一笔操作。
            return hvacOn ? Action.TURN_OFF : Action.NONE;
        }
        if (safe == REMIND_ONLY) {
            return Action.REMIND;
        }
        return Action.NONE;
    }

    /**
     * 读落盘策略；没存过或存坏了都回落默认档。
     *
     * @param storage 配置存取口，可为 null（此时返回默认档）
     * @return 合法策略值
     */
    public static int load(ISettingsStore storage) {
        if (storage == null) {
            return DEFAULT_POLICY;
        }
        return clamp(storage.getInt(KEY_POLICY, DEFAULT_POLICY));
    }

    /**
     * 写落盘策略（同步 commit，车机熄火即断电）。
     *
     * @param storage 配置存取口，可为 null
     * @param policy  策略值；越界不写（返回 false），免得把非法值留在盘上
     * @return 真的写成功返回 true
     */
    public static boolean save(ISettingsStore storage, int policy) {
        if (storage == null || !isValid(policy)) {
            return false;
        }
        return storage.putInt(KEY_POLICY, policy);
    }

    /** 下车时要执行的动作（值对象，纯逻辑）。 */
    public enum Action {
        /** 什么都不做（默认档 / 空调本来就关）。 */
        NONE,
        /** 关空调。 */
        TURN_OFF,
        /** 只给提醒，不改状态。 */
        REMIND
    }
}
