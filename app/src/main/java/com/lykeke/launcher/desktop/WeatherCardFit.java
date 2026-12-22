package com.lykeke.launcher.desktop;

/**
 *
 * <hr>
 * <p><b>要解决什么</b>：用户实报「车载天气文字显示不完整」。真因不是文案太长，是
 * <b>固定 sp 撞上矮卡片</b>：卡片纵向按 {@code 1 : 1.4 : 1} 三段分，字体走
 * {@code @dimen/text_card_body = 14sp}。在 320dpi（1280×768）上三段各分到约 66dp，
 * 14sp 的字放得下；换成 480dpi（同尺寸屏但密度更高）时同样的 sp 换算成 42px，
 * 而卡片被压到约 180px 高，扣掉内边距每段只剩 40px 上下——<b>一个字都放不下</b>，
 * 整张卡的文字被裁成一条缝甚至完全不可见。
 *
 * <p>实测证据（API 19 模拟器，{@code wm density 480}）：天气卡里
 * {@code tv_weather_sky} / {@code tv_temp} / {@code tv_weather_empty} 全部渲染不出来，
 * {@code uiautomator dump} 里「车载天气」的 bounds 高度只有 <b>1 px</b>（{@code [78,307][246,308]}）。
 *
 * <p><b>口径</b>：每段能拿到的字体像素上限 = 该段高度 × {@link #LINE_BUDGET}，
 * 再与「设计基准字号」取小，最后夹在 {@code 10sp}（项目硬下限，行驶中读不清等于没有）之上。
 * 这样低密度屏上结果与改动前逐像素一致（基准字号本来就小于上限），高密度矮卡片上
 * 自动缩到放得下。
 *
 * <p><b>为什么上限取 0.56</b>：一段里要放「图标 + 一行文字」，且中文字形高度约占字号 1.0 倍，
 * 加上 {@code includeFontPadding} 的上下留白，一行文字实际吃掉约 1.3~1.4 倍字号。
 * 0.56 的倒数是 1.79，留够余量同时不至于把字缩得过小。
 *
 * <p>零 Android import，因此这套算术能在 JVM 单测里逐值钉死。
 */
final class WeatherCardFit {

    /**
     * 一行文字最多占该段高度的比例。
     *
     * <p>取 0.56 的依据：{@code TextView} 一行（含 font padding）约 1.3~1.4 倍字号高，
     * 倒数是 0.71~0.77；再留一档给图标与内边距，落到 0.56。
     */
    static final float LINE_BUDGET = 0.56f;

    /**
     * 缩放的下限倍率：再怎么挤也不低于基准字号的 40%。
     *
     * <p>它是「下限」的一半口径——真正兜底的是 {@link #textPx} 里的 10sp 绝对下限，
     * 这一条只防「卡片高度接近 0 时算出负数或离谱的小值」。
     */
    static final float MIN_RATIO = 0.4f;

    private WeatherCardFit() {
    }

    /**
     * 该段能给多大的字。
     *
     * @param sectionHeightPx 这一段的高度（px）；≤0 表示还没量过
     * @param basePx          设计基准字号（px，已由 sp 换算）
     * @param floorPx         绝对下限（px，项目口径是 10sp 换算出来的像素）
     * @return 实际可用的字号像素；基准本来就放得下时原样返回基准
     */
    static float textPx(int sectionHeightPx, float basePx, float floorPx) {
        if (basePx <= 0f || Float.isNaN(basePx)) {
            return floorPx > 0f ? floorPx : 0f;
        }
        if (sectionHeightPx <= 0) {
            return basePx;          // 还没量过：先按基准，别提前缩小
        }
        float cap = sectionHeightPx * LINE_BUDGET;
        float result = Math.min(basePx, cap);
        // 先夹「基准的 40%」再夹绝对下限：两条都保，取更严格的那个
        float lowRatio = Math.max(basePx * MIN_RATIO, floorPx);
        if (result < lowRatio) {
            return lowRatio;
        }
        return result;
    }

    /**
     * 三段（时钟 / 数值 / 徽章）里某一段的高度。
     *
     * <p>权重与 {@code view_weather_card.xml} 完全一致（1 : 1.4 : 1，合计 3.4）。
     * 布局里改权重必须同步改这里——单测 {@code WeatherCardFitTest} 会读 XML 核对这一条，
     * 不靠人记。
     *
     * @param contentHeightPx 卡片内容区高度（已扣内边距）
     * @param weight          该段权重
     * @return 该段高度（px），内容区非正时返回 0
     */
    static int sectionHeight(int contentHeightPx, float weight) {
        if (contentHeightPx <= 0 || weight <= 0f) {
            return 0;
        }
        return Math.round(contentHeightPx * weight / TOTAL_WEIGHT);
    }

    /** 三段权重之和，与布局一致。 */
    static final float TOTAL_WEIGHT = 3.4f;

    /** 时钟段权重（{@code ll_weather_clock_side}）。 */
    static final float WEIGHT_CLOCK = 1f;

    /** 数值段权重（{@code ll_weather_value} / {@code ll_weather_empty}）。 */
    static final float WEIGHT_VALUE = 1.4f;

    /** 徽章段权重（城市 + 天气 + 详情那一行）。 */
    static final float WEIGHT_BADGE = 1f;

    /**
     * 一行文字实际吃掉的高度（像素）：字号 × 这个系数。
     *
     * <p>中文字形高度约等于字号，加上 {@code TextView} 的 {@code includeFontPadding}
     * 上下留白，实测落在 1.25~1.4 倍之间。取 1.35 是「留够、又不浪费」的折中。
     * 图标尺寸与文字尺寸都用它换算「一行要占多少」，保证两者在同一口径下算。
     */
    static final float LINE_HEIGHT_FACTOR = 1.35f;

    /**
     * 一行文字占的高度像素。
     *
     * @param textPx 字号（px）；≤0 时返回 0
     */
    static float lineHeightPx(float textPx) {
        return textPx <= 0f ? 0f : textPx * LINE_HEIGHT_FACTOR;
    }

    /**
     * 徽章行还放得下「详情」按钮吗。
     *
     * <p>徽章行要放下「城市胶囊 + 天气胶囊 + 时长 + 详情」四件。卡片矮的时候这一行本身
     * 已经贴边，再加一个按钮就是两边都被裁。判据是「这一段高度够不够一行文字 + 胶囊的
     * 上下最小内边距」。不够就整段让位——详情页仍能从整卡确认键打开，功能没丢。
     *
     * @param sectionHeightPx 徽章段高度（px）；≤0 表示还没量过（此时按放得下处理）
     * @param linePx          一行文字的高度（px）
     * @return true 表示这一行还装得下按钮
     */
    static boolean badgeRowFits(int sectionHeightPx, float linePx) {
        if (sectionHeightPx <= 0) {
            return true;                    // 还没量过：先按设计版式显示
        }
        return sectionHeightPx >= lineHeightPx(linePx) + MIN_CAPSULE_PADDING_PX * 2f;
    }

    /** 胶囊的最小上下内边距（px）：与设计值无关的绝对下限，低于它胶囊就贴住字了。 */
    static final int MIN_CAPSULE_PADDING_PX = 2;

    /**
     * 胶囊的高度上限（px）：不许超过它所在那一段。
     *
     * <p><b>为什么胶囊也要夹</b>：父容器给徽章行的空间是固定的（{@code weight=1}），
     * 而胶囊是 {@code wrap_content} + 上下内边距 + 一行字。三者加起来超过段高时，
     * 父容器不会替你缩，只会把这一行裁掉——实测 480dpi 上「车载天气」被压成 1px。
     *
     * @param sectionHeightPx 徽章段高度（px）；≤0 表示还没量过
     * @return 允许的最大高度；≤0 表示不夹（调用方应视为「无上限」）
     */
    static int capsuleMaxHeightPx(int sectionHeightPx) {
        return sectionHeightPx <= 0 ? 0 : sectionHeightPx;
    }

    /**
     * 徽章胶囊的上下内边距（px）：设计值放得下就用设计值，放不下就压到剩下的余量。
     *
     * <p><b>为什么内边距也要算</b>：一枚胶囊的固定开销是「一行文字 + 上 4dp + 下 4dp」。
     * 在 480dpi 的 1280×768 上整张天气卡只有 110px 高，徽章段 32px——设计内边距
     * 24px 就吃掉四分之三，文本区只剩 8px，实测被压到 1px（「车载天气」只剩一条线）。
     *
     * @param sectionHeightPx 该段高度（px）；≤0 表示还没量过
     * @param designedPx      设计内边距（px）
     * @param linePx          一行文字的设计高度（px）
     * @return 实际可用的上下内边距；0 表示这一整段已经放不下文字，内边距只能清零
     */
    static int verticalPaddingPx(int sectionHeightPx, float designedPx, float linePx) {
        if (sectionHeightPx <= 0 || designedPx <= 0f) {
            return 0;
        }
        float lineHeight = lineHeightPx(linePx);
        float spare = sectionHeightPx - lineHeight;
        if (spare <= 0f) {
            return 0;                       // 连一行字都放不下：内边距全让给文字
        }
        return Math.round(Math.min(designedPx, spare / 2f));
    }
}
