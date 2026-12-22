package com.lykeke.launcher.designer;

/**
 *
 * <p><b>为什么要有基准宽</b>：设计器原来按当前屏像素摆位，同一份版式在 1280×720 上调好，
 * 换到 1080×600 的车机上位置与间距就全变了。定一个<b>宽 1280</b> 的设计基准之后，
 * 摆位、尺寸、间距都按基准坐标表达，渲染时统一乘一个缩放比——
 * 车机上「看起来的比例」因此与调版时一致。
 *
 * <p><b>取整规则写死在这里</b>：{@link #scaled(int, int)} 一律<b>四舍五入</b>
 * （.5 向上），实现是先乘后加半再整除，整数运算不带浮点漂移：
 * <pre>
 * px = (base × screenWidth + 1280 / 2) / 1280
 * </pre>
 * 例：基准 100 → 1280 屏 100、1080 屏 84、1024 屏 80。
 * 不用 {@code (int)(base × ratio)} 的截断：那会让每一段都少半像素，横向累加之后
 * 一条贴边的提示条会整体左移，越靠右偏得越多。
 *
 * <p><b>屏比与基准比不一致时按宽等比、高度留边</b>：见
 * {@link DesignerViewport#offsetY()}。理由是车机屏宽必须用满（左右贴边、卡片带靠边对齐），
 * 而高度方向多出来的部分留白比拉伸更不能看出破绽——一旦纵向拉伸，圆角会变成椭圆、
 * 16sp 的字会变扁，这类变形在任何一档屏上都很显眼。
 *
 * <p><b>极端输入不崩</b>：屏宽 ≤ 0 时全部返回 0（不除零、不抛异常），
 * 换算函数宁可返回一个能画的 0，也不许让界面路径抛。
 *
 * <p>不碰任何 {@code android.*} 类型，JVM 单测可直验三档屏尺寸。
 */
public final class DesignScale {

    /** 设计基准宽（px）。三档车机屏 1280 / 1080 / 1024 都以它为参照。 */
    public static final int BASE_WIDTH = 1280;

    /**
     * 设计基准高（px）。
     *
     * <p>选 720 而不是 600：1280×720 是基准档本身，其余两档的屏比（1080×600 = 1.8、
     * 1024×600 ≈ 1.71）都比它更扁，因此留边只会出现在上下两侧，
     * 横向一定铺满——不会出现「左右留黑边」那种更难接受的结果。
     */
    public static final int BASE_HEIGHT = 720;

    /** 屏宽下限：小于它的输入按「还没布局」处理，换算结果全部为 0。 */
    public static final int MIN_SCREEN_WIDTH = 1;

    private DesignScale() {
    }

    /**
     * 换算一个基准坐标值到实际像素。
     *
     * @param baseValue    基准坐标下的值（px，1280 宽基准）；负数与 0 返回 0
     * @param screenWidth  实际屏宽（px）；小于 {@value #MIN_SCREEN_WIDTH} 时返回 0
     * @return 四舍五入后的实际像素
     */
    public static int scaled(int baseValue, int screenWidth) {
        if (baseValue <= 0 || screenWidth < MIN_SCREEN_WIDTH) {
            return 0;
        }
        long numerator = (long) baseValue * screenWidth + BASE_WIDTH / 2L;
        return (int) (numerator / BASE_WIDTH);
    }

    /**
     * 缩放比（千分数）。
     *
     * <p>用千分数而不是 float：状态条要把这个数显示给用户看，整数既能直接印出来，
     * 也能在单测里逐档精确断言（1080 / 1280 = 843.75‰ → 844‰），
     * 不会因为浮点表示差异在边界上抖一个千分之一。
     *
     * @param screenWidth 实际屏宽；非法输入返回 0
     * @return 缩放比千分数，1280 屏为 1000
     */
    public static int scalePermille(int screenWidth) {
        if (screenWidth < MIN_SCREEN_WIDTH) {
            return 0;
        }
        long numerator = (long) screenWidth * 1000L + BASE_WIDTH / 2L;
        return (int) (numerator / BASE_WIDTH);
    }

    /**
     * 屏宽是否可用（布局完成且为正）。
     *
     * @param screenWidth 实际屏宽
     * @return true 表示可以拿来做换算
     */
    public static boolean isValidWidth(int screenWidth) {
        return screenWidth >= MIN_SCREEN_WIDTH;
    }
}
