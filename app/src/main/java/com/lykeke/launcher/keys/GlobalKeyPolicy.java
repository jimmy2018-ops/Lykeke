package com.lykeke.launcher.keys;

/**
 * 全局方控的唯一判定处（业务领域层，<b>零 android import</b>）。
 *
 * {@code onKeyDown} 里生效——用户把「下一首」改派成「回桌面」，只有桌面在前台时按才有效，
 * 在导航 / 设置里按一律无效。全局方控要让改派动作在任何界面都生效。
 *
 * <p><b>为什么必须是一个纯函数类</b>：全局接管按键是「会吃掉用户按键」的能力，
 * 判错一次就是车主按了没反应。这类规则不能散在两个 Service 的 if 里，
 * 必须能在一台没有设备的 JVM 上把每条边界跑一遍。所以本类零 Android 依赖：
 * 入参全是整数与布尔，出参只有 {@link Decision}。键码与动作号一律用裸整数常量
 * （与 {@code domain/KeyCodeFormatter} 同一口径），不 import {@code android.view.KeyEvent}。
 *
 * <p><b>规则（安全优先，顺序不可调换）</b>：
 * <ol>
 *   <li><b>开关关</b> → 放行。默认关，用户没打开过就绝不接管；</li>
 *   <li><b>自身广播</b> → 放行。本应用自己发的媒体键（{@code MediaKeys}）绝不能回灌；</li>
 *   <li><b>本应用在前台</b> → 放行。前台由 {@code LauncherActivity} 既有入口处理，
 *       这里再消费一次就是双执行；</li>
 *   <li><b>抬起 / 长按连发</b> → 放行。只认「按下且 repeatCount==0」的那一次；</li>
 *   <li><b>受保护键</b>（BACK / HOME / MENU / DPAD_* / ENTER / CENTER）→ 放行。
 *       这些是系统导航键，吞掉会让用户困在某个界面里出不去；</li>
 *   <li><b>没配动作 / 透传动作</b>（NONE / 上一首 / 下一首）→ 放行。
 *       媒体键继续给播放器，避免抢歌；</li>
 *   <li><b>350ms 内同一个键刚处理过</b> → 放行。媒体键广播与无障碍键过滤可能同时
 *       看到同一个物理按键，同一次按键只能执行一次动作。</li>
 * </ol>
 * 全部没命中才 {@link Decision#CONSUME}。
 *
 * <p><b>不做</b>：长按 / 双击 / 组合键；820A 厂商常驻接管（会抢音乐键且无真机证据，留 v2）。
 */
public final class GlobalKeyPolicy {

    /** 判定结果：只有两种，没有「可能」。 */
    public enum Decision {
        /** 消费这一下按键，并执行映射动作。 */
        CONSUME,
        /** 放行，按键继续流向系统 / 原应用。 */
        PASS
    }

    // ---------------- 键码（与 android.view.KeyEvent 同值，此处不 import） ----------------

    /** {@code KeyEvent.ACTION_DOWN}。 */
    public static final int ACTION_DOWN = 0;
    /** {@code KeyEvent.ACTION_UP}。 */
    public static final int ACTION_UP = 1;

    private static final int KEY_BACK = 4;
    private static final int KEY_HOME = 3;
    private static final int KEY_MENU = 82;
    private static final int KEY_DPAD_UP = 19;
    private static final int KEY_DPAD_DOWN = 20;
    private static final int KEY_DPAD_LEFT = 21;
    private static final int KEY_DPAD_RIGHT = 22;
    private static final int KEY_DPAD_CENTER = 23;
    private static final int KEY_ENTER = 66;

    /**
     * 受保护键：即使用户给它们配了动作，全局通道也只放行。
     *
     * <p>清单只在这里写一次。前台由 Activity 原本逻辑处理，全局路径一律不碰。
     * 为什么是这些：BACK / HOME / MENU 是系统导航，DPAD_* 是焦点导航，
     * ENTER / CENTER 是确认——吞掉任意一个，用户在只能靠方向键的车机上就走不出当前界面。
     */
    private static final int[] PROTECTED_KEYS = {
            KEY_BACK, KEY_HOME, KEY_MENU,
            KEY_DPAD_UP, KEY_DPAD_DOWN, KEY_DPAD_LEFT, KEY_DPAD_RIGHT,
            KEY_DPAD_CENTER, KEY_ENTER,
    };

    /**
     * 透传动作：映射到这些动作的键继续交给播放器 / 原应用，全局通道不消费。
     *
     * <p>上一首 / 下一首为什么必须透传：全局接管之后，用户按「下一首」本该切歌；
     * 若本应用再执行一遍 {@code CustomKeyManager.executeAction(ACTION_NEXT_TRACK)}
     * （它内部又发一次媒体键广播），就是一次按键切两首——车机上表现为「跳歌」。
     */
    private static final int[] PASSTHROUGH_ACTIONS = {
            ICustomKeyManager.ACTION_NONE,
            ICustomKeyManager.ACTION_NEXT_TRACK,
            ICustomKeyManager.ACTION_PREV_TRACK,
    };

    /**
     * 双通道去重窗口（毫秒）。
     *
     * <p>350 是「人手不可能在同一物理键上连按两下」的下限，又大于两条通道之间的
     * 分发延迟（实测同一按键在无障碍过滤器与广播队列里相隔不到 20ms）。
     * 取小了会漏挡双通道，取大了会让用户连按时丢一下。
     */
    public static final long DEDUP_WINDOW_MS = 350L;

    private GlobalKeyPolicy() {
    }

    /**
     * 一次按键的判定入参。
     *
     * <p>字段全是原始值，调用方（两条通道）自己从各自的数据源填：
     * 广播通道填 {@code fromSelf}，无障碍通道恒 false；两边都填同一份开关与前台快照。
     */
    public static final class Input {
        /** 「这个键还没被处理过」的哨兵值。 */
        public static final long NEVER = -1L;

        /** 全局方控开关是否打开。 */
        public final boolean enabled;
        /** 本应用此刻是否在前台（{@code ForegroundTracker.isAppForeground()} 的唯一真值）。 */
        public final boolean appForeground;
        /** 物理键码。 */
        public final int keyCode;
        /** 该键映射到的动作号。 */
        public final int actionId;
        /** {@code KeyEvent.getAction()}。 */
        public final int eventAction;
        /** {@code KeyEvent.getRepeatCount()}。 */
        public final int repeatCount;
        /** 这条广播是不是本应用自己发的；无障碍通道恒 false。 */
        public final boolean fromSelf;
        /** 距上次处理同一个键过去的毫秒数；从没处理过传 {@link #NEVER}。 */
        public final long sinceLastMs;

        /**
         * @param enabled       全局开关
         * @param appForeground 本应用是否前台
         * @param keyCode       键码
         * @param actionId      映射动作号
         * @param eventAction   KeyEvent 动作
         * @param repeatCount   重复次数
         * @param fromSelf      是否自家广播
         * @param sinceLastMs   距上次处理同键毫秒；没处理过传 {@link #NEVER}
         */
        public Input(boolean enabled, boolean appForeground, int keyCode, int actionId,
                     int eventAction, int repeatCount, boolean fromSelf, long sinceLastMs) {
            this.enabled = enabled;
            this.appForeground = appForeground;
            this.keyCode = keyCode;
            this.actionId = actionId;
            this.eventAction = eventAction;
            this.repeatCount = repeatCount;
            this.fromSelf = fromSelf;
            this.sinceLastMs = sinceLastMs;
        }
    }

    /**
     * 判定一次按键该不该被全局通道消费。
     *
     * @param input 入参；null 视为放行（拿不到就按最保守的方向）
     * @return 消费或放行；永不返回 null
     */
    public static Decision decide(Input input) {
        if (input == null) {
            return Decision.PASS;
        }
        if (!input.enabled || input.fromSelf || input.appForeground) {
            return Decision.PASS;
        }
        if (input.eventAction != ACTION_DOWN || input.repeatCount > 0) {
            return Decision.PASS;
        }
        if (isProtectedKey(input.keyCode) || isPassthroughAction(input.actionId)) {
            return Decision.PASS;
        }
        if (withinDedupWindow(input.sinceLastMs)) {
            return Decision.PASS;
        }
        return Decision.CONSUME;
    }

    /** 受保护键（BACK / HOME / MENU / DPAD_* / ENTER / CENTER）永不消费。 */
    public static boolean isProtectedKey(int keyCode) {
        for (int protectedCode : PROTECTED_KEYS) {
            if (keyCode == protectedCode) {
                return true;
            }
        }
        return false;
    }

    /** 透传动作（不动作 / 上一首 / 下一首）不消费。 */
    public static boolean isPassthroughAction(int actionId) {
        for (int passthrough : PASSTHROUGH_ACTIONS) {
            if (actionId == passthrough) {
                return true;
            }
        }
        return false;
    }

    /** 距上次处理同一个键是否仍在去重窗口内。 */
    public static boolean withinDedupWindow(long sinceLastMs) {
        return sinceLastMs != Input.NEVER && sinceLastMs >= 0L && sinceLastMs < DEDUP_WINDOW_MS;
    }
}
