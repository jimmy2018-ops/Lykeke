package com.lykeke.launcher.designer;

/**
 * 落进一块实际屏幕时，四件事一次算清——缩放比、画布宽高、上下留边的偏移。
 *
 * <p><b>为什么单独一个类</b>：覆盖层画框、触摸换算、状态条读数三处都要这份几何。
 * 各算一遍就会出现「框按缩放比画、手指按原比例换算」的错位，
 * 表现为「拖到某个位置卡片却落到旁边一格」。收敛成一个不可变值对象，三处传同一个实例。
 *
 * <p><b>取整口径见 {@link DesignScale}</b>：所有 px 都是四舍五入。
 *
 * <p><b>屏比不一致的策略：按宽等比 + 高度上下留边</b>（本轮选定，理由写在
 * {@link #offsetY()}）。
 *
 * <p>不碰 {@code android.*}，JVM 单测可直验三档屏。
 */
public final class DesignerViewport {

    /** 屏幕太窄 / 还没布局时的占位视口：宽高与偏移全是 0，画任何东西都不会崩。 */
    public static final DesignerViewport EMPTY = new DesignerViewport(0, 0);

    private final int screenWidth;
    private final int screenHeight;

    private DesignerViewport(int screenWidth, int screenHeight) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
    }

    /**
     * 按实际屏幕尺寸建视口。
     *
     * @param screenWidth  实际屏宽（px）
     * @param screenHeight 实际屏高（px）
     * @return 视口；宽高任一非法时返回 {@link #EMPTY}
     */
    public static DesignerViewport of(int screenWidth, int screenHeight) {
        if (!DesignScale.isValidWidth(screenWidth) || screenHeight < DesignScale.MIN_SCREEN_WIDTH) {
            return EMPTY;
        }
        return new DesignerViewport(screenWidth, screenHeight);
    }

    /** 实际屏宽（px）；空视口为 0。 */
    public int screenWidth() {
        return screenWidth;
    }

    /** 实际屏高（px）；空视口为 0。 */
    public int screenHeight() {
        return screenHeight;
    }

    /** 视口是否可用；false 时调用方不该画任何东西。 */
    public boolean isUsable() {
        return screenWidth >= DesignScale.MIN_SCREEN_WIDTH;
    }

    /**
     * 画布宽（px）：恒等于实际屏宽。
     *
     * <p>按宽等比意味着横向永远铺满——车机上左右贴边的卡片带、Dock、
     * 顶部的提示条都靠这条对齐，任何一档屏都不会出现左右黑边。
     */
    public int canvasWidth() {
        return screenWidth;
    }

    /**
     * 画布高（px）：按宽等比换算出来的基准高，超过屏高时钳到屏高。
     *
     * <p>三档实测：1280×720 → 720（正好等于屏高）；1080×600 → 608，钳到 600；
     * 1024×600 → 576，上下各留 12px。
     *
     * <p><b>为什么钳到屏高而不是缩窄宽度去凑高</b>：一旦改按高等比，1024 宽屏上画布只有
     * 1066px 宽，左右各留 7px，卡片带与 Dock 就不再真正贴边——而「横向铺满」是
     * 本工程版式的地基。1080×600 那种「按宽等比后略高于屏」的情况只溢出 8px，
     * 画布从顶边起算、底部裁掉 8px 遮罩，肉眼不可辨；反过来缩窄宽度则是每张卡都变小。
     */
    public int canvasHeight() {
        int scaledHeight = DesignScale.scaled(DesignScale.BASE_HEIGHT, screenWidth);
        return screenHeight > 0 ? Math.min(scaledHeight, screenHeight) : scaledHeight;
    }

    /**
     * 画布顶边相对屏幕上边缘的偏移（px）。
     *
     * <p><b>为什么留边而不是拉伸</b>：屏比与基准比不一致时只有两条路——
     * ①纵向拉伸填满；②按宽等比、高度居中留边。选后者，三条理由：
     * <ol>
     *   <li><b>拉伸必然变形</b>：圆角会变成椭圆、字号会被压扁。车机上每一张卡都是圆角卡，
     *       这类变形在一屏里出现十几处，一眼就能看出来是「没适配」；</li>
     *   <li><b>留边的代价最小</b>：设计器的画布是半透明遮罩 + 描边框，
     *       上下各留一条几十像素的暗边与「压暗桌面」的语义完全一致，用户不会觉得少了东西；</li>
     *   <li><b>横向必须铺满</b>：卡片带、Dock、提示条都以屏宽为基准对齐，
     *       按宽等比之后这三样的横向位置在任何一档屏上都不需要再算第二次。</li>
     * </ol>
     * 偏移取「剩余高度的一半」，上下均分，视觉重心不偏。
     */
    public int offsetY() {
        int spare = screenHeight - canvasHeight();
        return spare > 0 ? spare / 2 : 0;
    }

    /**
     * 缩放比千分数（状态条显示用）。
     *
     * @return 1280 屏为 1000；空视口为 0
     */
    public int scalePermille() {
        return DesignScale.scalePermille(screenWidth);
    }

    /**
     * 屏幕横坐标 → 基准横坐标（{@link #scaled(int, int)} 的逆运算）。
     *
     * <p><b>为什么触摸要先进基准坐标</b>：手指落在屏幕的哪个比例位置上，与屏幕多宽无关；
     * 先换算到基准坐标再算「第几格」，三档屏上同一个物理比例就会落到同一格。
     * 直接拿屏幕像素除以屏宽也能得到比例，但那样每一处调用都要重写一遍除法，
     * 迟早有一处忘了乘回基准宽而算出另一个格号。
     *
     * @param screenX 屏幕横坐标（px），可为负（钳到 0）或超出屏宽（钳到基准右边界）
     * @return 基准横坐标，恒在 0 ~ {@link DesignScale#BASE_WIDTH}
     */
    public int baseX(int screenX) {
        if (!isUsable()) {
            return 0;
        }
        if (screenX <= 0) {
            return 0;
        }
        long base = (long) screenX * DesignScale.BASE_WIDTH / screenWidth;
        return base > DesignScale.BASE_WIDTH ? DesignScale.BASE_WIDTH : (int) base;
    }

    /**
     * 手指横坐标落在第几格。
     *
     * <p><b>换算走基准宽，但中间不做取整</b>：先把屏幕 x 乘上基准宽 1280，
     * 再除以屏宽得到「基准坐标 × 1280」这个未取整的中间量，最后分格时一次除到底。
     * 若中间先 {@link #baseX} 取整再分格，格边界上会丢半像素——实测 1080 屏上
     * 手指落在 {@code 1080/6 = 180} 处本该是第 1 格，中间取整后会算成第 0 格。
     * 数学上与「先换算到基准坐标再分 6 格」完全等价，只是把两次截断合并成一次。
     *
     * <p>三档实测（6 格网格）：屏宽正中（第 4 格中心 3.5 格处）与 1/4 处（第 1.5 格）
     * 在 1280 / 1080 / 1024 上得到同一格号，见 {@code DesignerViewportTest}。
     *
     * @param screenX 屏幕横坐标（px）
     * @param cells   网格格数；非正数返回 0
     * @return 0 ~ {@code cells-1}；空视口返回 0
     */
    public int cellAt(int screenX, int cells) {
        if (!isUsable() || cells <= 0) {
            return 0;
        }
        if (screenX <= 0) {
            return 0;
        }
        long numerator = (long) screenX * DesignScale.BASE_WIDTH * cells;
        long denominator = (long) screenWidth * DesignScale.BASE_WIDTH;
        int cell = (int) (numerator / denominator);
        return cell >= cells ? cells - 1 : cell;
    }

    /**
     * 基准坐标下的竖直偏移 → 屏幕像素（从画布顶边起算）。
     *
     * <p>覆盖层画在整屏上，而设计基准的画布可能因留边而不贴上下边缘，
     * 因此「基准 y」要加上 {@link #offsetY()} 才是屏幕 y。
     *
     * @param baseY 基准纵坐标；非正数返回 {@link #offsetY()}
     * @return 屏幕纵坐标（px）
     */
    public int screenY(int baseY) {
        int scaledY = DesignScale.scaled(baseY, screenWidth);
        return offsetY() + scaledY;
    }

    /**
     * 基准坐标下的横向偏移 → 屏幕像素。
     *
     * @param baseX 基准横坐标；非正数返回 0
     * @return 屏幕横坐标（px）
     */
    public int screenX(int baseX) {
        return DesignScale.scaled(baseX, screenWidth);
    }

    /**
     * 状态条读数：如 {@code 1280×720 · 100%}。
     *
     * <p>用百分比而不是「缩放比 0.84」：车主看的是「现在按几成画」，
     * 百分比不需要解释小数。
     */
    public String label() {
        if (!isUsable()) {
            return "画布未就绪";
        }
        return screenWidth + "×" + screenHeight + " · " + scalePermille() / 10 + "%";
    }
}
