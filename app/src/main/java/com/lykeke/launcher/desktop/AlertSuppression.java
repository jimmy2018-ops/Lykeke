package com.lykeke.launcher.desktop;

/**
 * 告警浮层带的<b>抑制判定</b>（纯逻辑，零 android import，可 JVM 单测）。
 *
 * <p><b>规格来源</b>：{@code docs/HMI-SmartBar与小窗-两个方向.md} §4A.6 六行表 +
 * 565~569 行那五条「补出」判据。本类只回答前半句（此刻该不该出带）；
 * 后半句（抑制结束怎么补出）由 {@link #shouldResample(int, int)} 与
 * {@link AlertBandSchedule} 一起兑现。
 *
 * <p><b>六个场景与它们的判据来源</b>（判据一律读既有状态，不新建第二份真相）：
 * <table border="1">
 *   <caption>场景 → 判据</caption>
 *   <tr><th>#</th><th>场景</th><th>判据来源</th><th>本轮结论</th></tr>
 *   <tr><td>{@link #SCENE_EDITING}</td><td>桌面编辑态</td>
 *       <td>{@code DesignerHost#isEditing}（磁贴编辑 / Dock 槽位编辑两档的并集）</td>
 *       <td>已实现</td></tr>
 *   <tr><td>{@link #SCENE_FULL_PAGE}</td><td>全屏页</td>
 *       <td>{@code LauncherPages#isPageOpen} 与 {@code LyricStageHost#isShowing}</td>
 *       <td>已实现</td></tr>
 *   <tr><td>{@link #SCENE_SMALL_WINDOW}</td><td>小窗展开态 320×208</td>
 *       <td><b>该形态在工程里不存在</b>（§5 是设计稿）</td><td>无法判定</td></tr>
 *   <tr><td>{@link #SCENE_DRAWER_MENU}</td><td>应用抽屉 / 快捷菜单打开</td>
 *       <td>{@code fl_drawer_overlay} 可见性、{@code QuickMenuView#isShowing}，
 *       以及同族的应用选择弹层 / 长按菜单 / 音量弹窗</td><td>已实现</td></tr>
 *   <tr><td>{@link #SCENE_HOST_EMBED}</td><td>主机内嵌整屏壳</td>
 *       <td>{@code pip/EmbedCardHost#isEmbedded}</td><td>已实现</td></tr>
 *   <tr><td>{@link #SCENE_MINI_WINDOW}</td><td>导航小窗 / 音乐小窗展开</td>
 *       <td>导航小窗的显隐<b>没有静态读数</b>（{@code pip/FloatWindowService} 持实例字段、
 *       不对外暴露）；音乐小窗<b>不存在</b></td><td>无法判定</td></tr>
 * </table>
 *
 * <p><b>「无法判定」的行为是「不抑制」，理由是两条事实而不是偏好</b>：
 * <ol>
 *   <li><b>那两样东西都比桌面高一层。</b>导航小窗走 {@code WindowManager}
 *       （{@code pip/FloatWindowService} → {@code AndroidWindowHost}，2002 / 2038 型），
 *       设计里的小窗贴边同样由 {@code FloatBallAnchor} 定位——它们都是<b>桌面窗口之上</b>的
 *       独立窗口。带画在桌面里，本来就被它们盖住，收起带并不能让出任何可见空间，
 *       §4A.6「第三次抢位」这个理由在那两层上不成立。</li>
 *   <li><b>少一条安全告警的代价更大。</b>§4A.1 把 warn / danger 车况列为「不看会出事」的
 *       第一优先级；为了一次可能重叠就压掉这条带，是把排序反过来。</li>
 * </ol>
 * 所以本类把「无法判定」如实<b>报</b>出来（{@link Result#isUnknown()} + 场景名），
 * 但<b>不据此抑制</b>。缺什么写在这里，等那个状态源真的存在时把读数填进
 * {@link Inputs#at(int)} 对应的位置，{@link #evaluate(Inputs)} 一行都不用改。
 *
 * <p><b>为什么是三态而不是布尔</b>：六场景里有两处判据拿不到。把它们写成 {@code false}
 * 等于拿「不知道」冒充「不是」——§4A.9「无数据不许看起来像坏了」是同一条纪律。
 * 三态让「判过且不抑制」与「没判」在返回值和验证记录里都分得开。
 */
public final class AlertSuppression {

    /** 该场景不抑制。 */
    public static final int NOT_SUPPRESSED = 0;

    /** 该场景抑制：带不出。 */
    public static final int SUPPRESSED = 1;

    /** 该场景判不出来（缺状态源）：如实上报，但不据此抑制（理由见类注释）。 */
    public static final int UNKNOWN = 2;

    /** 场景：桌面编辑态（磁贴编辑 / 快捷方式编辑 / Dock 槽位编辑）。 */
    public static final int SCENE_EDITING = 0;

    /** 场景：全屏页（音乐页 / 曲库页 / 天气详情 / 最近任务 / 全屏歌词舞台）。 */
    public static final int SCENE_FULL_PAGE = 1;

    /** 场景：小窗展开态（320×208）。 */
    public static final int SCENE_SMALL_WINDOW = 2;

    /** 场景：应用抽屉 / 快捷菜单打开。 */
    public static final int SCENE_DRAWER_MENU = 3;

    /** 场景：主机内嵌整屏壳。 */
    public static final int SCENE_HOST_EMBED = 4;

    /** 场景：导航小窗 / 音乐小窗展开。 */
    public static final int SCENE_MINI_WINDOW = 5;

    /** 场景总数（六行表，一个不少、一个不多）。 */
    public static final int SCENE_COUNT = 6;

    private static final String[] SCENE_NAMES = {
            "桌面编辑态", "全屏页", "小窗展开态320x208", "应用抽屉/快捷菜单", "主机内嵌整屏壳",
            "导航小窗/音乐小窗",
    };

    /** 判定结果（不可变）。 */
    public static final class Result {

        /** 六场景合成后的结论：三档之一。 */
        public final int verdict;

        /** 起决定作用的场景；{@link #SCENE_COUNT} 表示六场景都没说话。 */
        public final int scene;

        Result(int verdict, int scene) {
            this.verdict = verdict;
            this.scene = scene;
        }

        /** 带此刻能不能出：只有明确抑制才不出。 */
        public boolean allowsBand() {
            return verdict != SUPPRESSED;
        }

        /** 结论是不是「判不出来」。 */
        public boolean isUnknown() {
            return verdict == UNKNOWN;
        }

        /** 起决定作用的场景名；六场景都没说话时是空串。 */
        public String sceneName() {
            return scene >= 0 && scene < SCENE_NAMES.length ? SCENE_NAMES[scene] : "";
        }
    }

    /**
     * 六场景各自的读数（不可变）。
     *
     * <p>为什么用值对象而不是六个布尔参数：六个布尔排成一行，调用点写反顺序编译器
     * 一句话都不会说；值对象把「哪一场是哪一场」钉在字段名上。
     */
    public static final class Inputs {

        /** 六场景读数，下标即 {@link AlertSuppression#SCENE_EDITING} 等常量。 */
        private final int[] scenes = new int[SCENE_COUNT];

        /**
         * @param editing     桌面编辑态
         * @param fullPage    全屏页
         * @param smallWindow 小窗展开态
         * @param drawerMenu  应用抽屉 / 快捷菜单
         * @param hostEmbed   主机内嵌整屏壳
         * @param miniWindow  导航 / 音乐小窗
         */
        public Inputs(int editing, int fullPage, int smallWindow, int drawerMenu,
                      int hostEmbed, int miniWindow) {
            scenes[SCENE_EDITING] = normalize(editing);
            scenes[SCENE_FULL_PAGE] = normalize(fullPage);
            scenes[SCENE_SMALL_WINDOW] = normalize(smallWindow);
            scenes[SCENE_DRAWER_MENU] = normalize(drawerMenu);
            scenes[SCENE_HOST_EMBED] = normalize(hostEmbed);
            scenes[SCENE_MINI_WINDOW] = normalize(miniWindow);
        }

        /**
         * 某一场景的读数。
         *
         * @param scene 场景常量；越界返回 {@link AlertSuppression#NOT_SUPPRESSED}
         * @return 三档之一
         */
        public int at(int scene) {
            return scene >= 0 && scene < SCENE_COUNT ? scenes[scene] : NOT_SUPPRESSED;
        }

        /** 越界、负数与未知取值一律按「不抑制」归一（宁可多一条带，也不留一个无来源的抑制）。 */
        private static int normalize(int value) {
            if (value == SUPPRESSED || value == UNKNOWN) {
                return value;
            }
            return NOT_SUPPRESSED;
        }
    }

    private AlertSuppression() {
    }

    /**
     * 合成六场景。
     *
     * <p>优先级：<b>任一场景明确抑制 → 抑制</b>；没有抑制但有一场判不出来 → 无法判定；
     * 六场都不抑制 → 不抑制。抑制优先于不知道：已经确定有东西盖着，比「还有一层不确定」
     * 更是事实。
     *
     * @param inputs 六场景读数；null 视为六场都不抑制
     * @return 判定结果；永不为 null
     */
    public static Result evaluate(Inputs inputs) {
        if (inputs == null) {
            return new Result(NOT_SUPPRESSED, SCENE_COUNT);
        }
        int unknown = -1;
        for (int scene = 0; scene < SCENE_COUNT; scene++) {
            int value = inputs.at(scene);
            if (value == SUPPRESSED) {
                return new Result(SUPPRESSED, scene);
            }
            if (value == UNKNOWN && unknown < 0) {
                unknown = scene;
            }
        }
        if (unknown >= 0) {
            return new Result(UNKNOWN, unknown);
        }
        return new Result(NOT_SUPPRESSED, SCENE_COUNT);
    }

    /**
     * 抑制结束的这一拍，<b>要不要重新读一次告警源</b>（§4A.6 补出判据 1）。
     *
     * <p>判据 1 原话：「抑制结束的瞬间<b>重新读一次告警源</b>——不是把抑制前那条告警
     * 直接放出来」。所以只要「上一拍在抑制、这一拍不再抑制」，就必须回读一次。
     * 回读的结果若已是 {@code none}（判据 2）→ 带不补出；若升级成 danger（判据 3）
     * 或换成新的最高那条（判据 4）→ 补出来的自然是新那条。
     * 三条判据都靠「只认回读结果」这一句兑现，不必各写一段比较逻辑
     * （否则仲裁就有了第二个所有者，与 {@code AlertAggregator} 的定位冲突）。
     *
     * @param previousVerdict 上一拍的结论
     * @param currentVerdict  这一拍的结论
     * @return true 表示这一拍必须先回读一次源，再交给界面
     */
    public static boolean shouldResample(int previousVerdict, int currentVerdict) {
        return previousVerdict == SUPPRESSED && currentVerdict != SUPPRESSED;
    }

    /**
     * 场景名（验证记录与日志用）。
     *
     * @param scene 场景常量
     * @return 中文名；越界返回 {@code "?"}
     */
    public static String sceneName(int scene) {
        return scene >= 0 && scene < SCENE_NAMES.length ? SCENE_NAMES[scene] : "?";
    }

    /**
     * 由一个「开着吗」的布尔得出读数。
     *
     * <p>判据拿得到时用它；拿不到时直接传 {@link #UNKNOWN}，别用 {@code false} 顶替。
     *
     * @param open true 表示该场景此刻占着屏
     * @return {@link #SUPPRESSED} 或 {@link #NOT_SUPPRESSED}
     */
    public static int of(boolean open) {
        return open ? SUPPRESSED : NOT_SUPPRESSED;
    }
}
