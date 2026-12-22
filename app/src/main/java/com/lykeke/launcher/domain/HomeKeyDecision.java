package com.lykeke.launcher.domain;

/**
 * HOME 键目标的落盘与「该不该跳」的唯一判定处（业务领域层，纯 Java，零 android import）。
 *
 * <hr>
 * <p><b>能力边界（照实写，不打折扣）</b>
 *
 * <p>API 19 上普通应用<b>拿不到</b> {@code SET_PREFERRED_APPLICATIONS}，也<b>没有</b>
 * {@code RoleManager}。所以「代设系统默认桌面」这件事本工程做不到。
 * 本类能保证的只有两条：
 * <ol>
 *   <li><b>能拦到 HOME 键</b>——但仅在<b>本桌面前台</b>时：{@code LauncherActivity.onKeyDown}
 *       会先拿到 {@code KEYCODE_HOME}。别的应用在前台时拦不到，这一点在
 *       {@link #interceptionAvailable(boolean)} 里如实返回 false，界面据此走引导分支。</li>
 *   <li><b>拦到时按用户选的目标跳</b>——目标只是本桌面三个模式页之一，
 *       不是「换成别的桌面应用」（那件事本工程没有权限做，也不该假装能做）。</li>
 * </ol>
 *
 * <p><b>与既有按键路由的关系：不抢映射</b>。既有 {@code keys/GlobalKeyPolicy} 把 HOME
 * 列为受保护键、全局通道一律放行；本类<b>只在桌面自己前台那条既有分支上生效</b>
 * （{@code LauncherActivity.onKeyDown} 里那条 {@code KEYCODE_HOME → 壁纸模式}），
 * 也就是说它替换的是「跳到哪一页」，不是「要不要消费这次按键」。
 * 消费与否仍由既有那条 {@code return true} 决定，一个字节没动。
 */
public final class HomeKeyDecision {

    /** 落盘键：按 HOME 去哪个界面。 */
    public static final String KEY_HOME_TARGET = "home_key_target";

    /** 判定结果：保持当前界面不动（已经在目标页）。 */
    public static final int RESULT_STAY = 0;

    /** 判定结果：跳到目标页。 */
    public static final int RESULT_SWITCH = 1;

    /** 判定结果：本档是「交给系统」，本应用不干预。 */
    public static final int RESULT_HAND_OVER = 2;

    /** 判定结果：拦不到 HOME（不在本桌面），只能引导用户去系统设置。 */
    public static final int RESULT_GUIDE_ONLY = 3;

    private final ISettingsStore storage;

    /** 无存储源时的内存副本。 */
    private Integer memory;

    /**
     * @param storage 存储口；为 null 时退化为纯内存
     */
    public HomeKeyDecision(ISettingsStore storage) {
        this.storage = storage;
    }

    // ---------------- 读写 ----------------

    /**
     * 当前档位。
     *
     * @return 已落盘档位；没存过或值认不出来时返回 {@link HomeKeyTarget#DEFAULT_TARGET}
     */
    public int target() {
        int raw = storage == null
                ? (memory != null ? memory.intValue() : HomeKeyTarget.DEFAULT_TARGET)
                : storage.getInt(KEY_HOME_TARGET, HomeKeyTarget.DEFAULT_TARGET);
        return HomeKeyTarget.normalize(raw);
    }

    /**
     * 写入档位并立刻落盘，回读校验。
     *
     * <p>与 {@code StartupAutostartSwitch#setEnabled} 同一口径：先写、再回读，
     * 只信回读的值。写失败不改内存态。
     *
     * @param target 目标档位；非法值收敛到出厂档
     * @return true 表示已落盘且回读一致
     */
    public boolean setTarget(int target) {
        int safe = HomeKeyTarget.normalize(target);
        if (storage == null) {
            memory = Integer.valueOf(safe);
            return true;
        }
        if (!storage.putInt(KEY_HOME_TARGET, safe)) {
            return false;
        }
        return target() == safe;
    }

    /**
     * 切到下一档并落盘（方向键 / 旋钮入口）。
     *
     * @return 切换后的档位；写失败时返回切换前的档位
     */
    public int cycleTarget() {
        int before = target();
        int next = HomeKeyTarget.next(before);
        return setTarget(next) ? next : before;
    }

    // ---------------- 判定 ----------------

    /**
     * 这次按 HOME 该干什么。
     *
     * <p><b>四种结果的顺序</b>：
     * <ol>
     *   <li>拦不到（不在本桌面）→ {@link #RESULT_GUIDE_ONLY}。这一档最先判：
     *       拦不到的时候后面所有判断都没有意义，界面上也只能给引导；</li>
     *   <li>档位是「交给系统」→ {@link #RESULT_HAND_OVER}，本应用不干预，交回既有分支；</li>
     *   <li>已经在目标模式 → {@link #RESULT_STAY}，不重复切（重复切会让页面重置状态）；</li>
     *   <li>否则 → {@link #RESULT_SWITCH}。</li>
     * </ol>
     *
     * @param canIntercept 本应用此刻在不在前台（能不能拦到 HOME）
     * @param currentMode  当前桌面模式号，取值见 {@code desktop/LauncherMode}
     * @return 取值见本类 {@code RESULT_*} 常量
     */
    public int decide(boolean canIntercept, int currentMode) {
        if (!canIntercept) {
            return RESULT_GUIDE_ONLY;
        }
        int target = target();
        if (target == HomeKeyTarget.TARGET_SYSTEM_HOME) {
            return RESULT_HAND_OVER;
        }
        return HomeKeyTarget.modeOf(target) == currentMode ? RESULT_STAY : RESULT_SWITCH;
    }

    /**
     * 本机这条「拦 HOME」的能力此刻到底有没有。
     *
     * <p><b>只有一种情况返回 true</b>：本应用在前台。这不是保守，是事实——
     * 后台应用拿不到 HOME 键事件，无障碍过滤对 HOME 也不可靠，
     * 而本工程既有的全局通道明确放行 HOME（受保护键）。把它写成 true 就是撒谎。
     *
     * @param appForeground 本应用是否在前台
     * @return true 表示这一次能拦到
     */
    public static boolean interceptionAvailable(boolean appForeground) {
        return appForeground;
    }

    /**
     * 结果码 → 一句人话（状态行直接显示）。
     *
     * @param result 取值见本类 {@code RESULT_*} 常量
     * @return 永不为 null
     */
    public static String describe(int result) {
        switch (result) {
            case RESULT_SWITCH:
                return "按 HOME 会切到所选界面";
            case RESULT_STAY:
                return "按 HOME 会停在当前界面";
            case RESULT_HAND_OVER:
                return "按 HOME 交给系统处理，本应用不干预";
            default:
                return "本应用不在前台时拦不到 HOME 键，要去系统设置把它设成默认桌面";
        }
    }
}
