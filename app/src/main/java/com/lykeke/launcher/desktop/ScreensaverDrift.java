package com.lykeke.launcher.desktop;

/**
 * 防烧屏屏保的时钟漂移算式（纯 Java，零 android import，可 JVM 单测直验）。
 *
 * <p><b>它解决什么问题</b>：屏保是「一块静态画面长时间不动」——OLED / 长时间背光的车机屏
 * 在固定位置显示同一行白字，几十个小时后那里会留下残影。防烧屏的标准做法是让画面
 * <b>缓慢游走</b>：位置随时间变化，单个像素不会被长期点亮。
 *
 * <p><b>为什么按「分钟」离散跳，而不是每帧平滑移动</b>：
 * <ol>
 *   <li>平滑移动等于常驻动画：本工程动效红线不许常驻循环，且老车机（IMX6 / API 19）
 *       为屏保常开一个每帧重绘的回路，等于让一台本该休息的机器持续画图；</li>
 *   <li>跳变一分钟后才发生一次，肉眼几乎察觉不到闪烁，防烧屏效果与平滑移动等价
 *       （关键是在动，不是怎么动）。</li>
 * </ol>
 *
 * <p><b>为什么不越界</b>：偏移量按屏幕尺寸与文字的实测宽高钳制，
 * 文字整块永远落在「安全区」内（{@link #SAFE_INSET_RATIO}）。越界会让时钟跑出屏幕——
 * 那就不只是烧屏问题，是屏保上什么都没有。
 *
 * <p>不持有状态、不碰 View：调用方给什么算什么是纯函数。
 */
final class ScreensaverDrift {

    /**
     * 安全区内缩比例：文字块的四边离屏幕边缘至少留这么多。
     *
     * <p>取 8%：三档车机屏（1280×720 / 1080×600 / 1024×600）上分别留出约 102 / 86 / 82 像素，
     * 足够让文字整块看得见，又不会把游走范围压得太小（那样就退化成「几乎不动」）。
     */
    static final float SAFE_INSET_RATIO = 0.08f;

    /**
     * 游走周期（分钟）：位置每过这么多分钟走完一轮。
     *
     * <p>取 60 分钟：一轮里每个位置只停留一分钟，同一像素一天最多被点亮
     * {@code 24/60 × 停留比例} 的时间。周期太短（如 5 分钟）会让人看出画面在「规律地抖」，
     * 太长（如 4 小时）则单点累计点亮时间偏长。
     */
    static final int PERIOD_MINUTES = 60;

    /**
     * 游走粒度：把一分钟换算成的步数（每步一次位置变化）。
     *
     * <p>等于周期长度——一轮 60 步，每步一分钟。这个常量只是把「分钟」翻成「步」，
     * 不引入第二套时间单位。
     */
    static final int STEPS = PERIOD_MINUTES;

    private ScreensaverDrift() {
    }

    /**
     * 当前该走第几步。
     *
     * @param minuteOfDay 一天里的第几分钟（0 ~ 1439）
     * @return 步号，恒在 {@code [0, STEPS)}
     */
    static int stepOf(long minuteOfDay) {
        long minute = minuteOfDay % PERIOD_MINUTES;
        if (minute < 0) {
            minute += PERIOD_MINUTES;
        }
        return (int) minute;
    }

    /**
     * 一步对应的横向偏移（px）。
     *
     * <p><b>为什么 x / y 用不同的周期倍数</b>：两者若同周期同步走，轨迹是一条斜线，
     * 屏幕中间那条斜线上的像素反而一直被点亮。横向一个周期、纵向三分之一个周期错开，
     * 轨迹铺成一片稀疏的网，不形成固定的亮线。
     *
     * @param step        步号（见 {@link #stepOf}）
     * @param travelX     横向可游走范围（px），非正数返回 0
     * @return 横向偏移，恒在 {@code [0, travelX]}
     */
    static int offsetX(int step, int travelX) {
        if (travelX <= 0) {
            return 0;
        }
        int safe = normalizeStep(step);
        // 四分之一的相位偏移让起点不在最左端：屏保刚出现时就落在偏中间的位置
        int slot = (safe + STEPS / 4) % STEPS;
        return (int) ((long) travelX * slot / (STEPS - 1));
    }

    /**
     * 一步对应的纵向偏移（px）。
     *
     * @param step    步号
     * @param travelY 纵向可游走范围（px），非正数返回 0
     * @return 纵向偏移，恒在 {@code [0, travelY]}
     */
    static int offsetY(int step, int travelY) {
        if (travelY <= 0) {
            return 0;
        }
        int safe = normalizeStep(step);
        // 纵向走三步一换位：与横向的 60 步周期错开，轨迹不塌成一条斜线
        int slot = (safe * 7 + 11) % STEPS;
        return (int) ((long) travelY * slot / (STEPS - 1));
    }

    /**
     * 横向可游走范围：屏幕宽减掉文字宽与两侧安全边。
     *
     * @param screenWidthPx 屏幕宽
     * @param textWidthPx   文字块宽
     * @return 可游走范围（px）；放不下时返回 0（文字居中，不再游走）
     */
    static int travelX(int screenWidthPx, int textWidthPx) {
        return travel(screenWidthPx, textWidthPx);
    }

    /**
     * 纵向可游走范围：屏幕高减掉文字高与上下安全边。
     *
     * @param screenHeightPx 屏幕高
     * @param textHeightPx   文字块高
     * @return 可游走范围（px）；放不下时返回 0
     */
    static int travelY(int screenHeightPx, int textHeightPx) {
        return travel(screenHeightPx, textHeightPx);
    }

    /**
     * 一维可游走范围。
     *
     * @param extentPx 容器该维长度
     * @param blockPx  文字块该维长度
     * @return 剩余可走距离；连安全边都放不下时返回 0
     */
    private static int travel(int extentPx, int blockPx) {
        if (extentPx <= 0 || blockPx < 0) {
            return 0;
        }
        int inset = (int) (extentPx * SAFE_INSET_RATIO);
        int spare = extentPx - blockPx - inset * 2;
        return Math.max(0, spare);
    }

    /**
     * 一步对应的文字块左上角坐标。
     *
     * @param step          步号
     * @param screenWidthPx 屏幕宽
     * @param screenHeightPx 屏幕高
     * @param textWidthPx   文字块宽
     * @param textHeightPx  文字块高
     * @return 长度 2 的数组：{@code [left, top]}，恒落在屏幕内
     */
    static int[] positionOf(int step, int screenWidthPx, int screenHeightPx,
                            int textWidthPx, int textHeightPx) {
        int insetX = (int) (Math.max(0, screenWidthPx) * SAFE_INSET_RATIO);
        int insetY = (int) (Math.max(0, screenHeightPx) * SAFE_INSET_RATIO);
        int left = insetX + offsetX(step, travelX(screenWidthPx, textWidthPx));
        int top = insetY + offsetY(step, travelY(screenHeightPx, textHeightPx));
        return new int[]{clampInScreen(left, textWidthPx, screenWidthPx),
                clampInScreen(top, textHeightPx, screenHeightPx)};
    }

    /**
     * 把坐标钳回屏幕内（文字整块必须可见）。
     *
     * @param start   期望起点
     * @param blockPx 文字块该维长度
     * @param extentPx 屏幕该维长度
     * @return 钳制后的起点，恒在 {@code [0, max(0, extent-block)]}
     */
    private static int clampInScreen(int start, int blockPx, int extentPx) {
        int max = Math.max(0, extentPx - Math.max(0, blockPx));
        if (start < 0) {
            return 0;
        }
        return Math.min(start, max);
    }

    /** 步号收敛到 {@code [0, STEPS)}：负数与大数都不该算出越界偏移。 */
    private static int normalizeStep(int step) {
        int safe = step % STEPS;
        return safe < 0 ? safe + STEPS : safe;
    }
}
