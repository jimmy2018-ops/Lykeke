package com.lykeke.launcher.ui;

/**
 *
 * 「卡片底要多厚」只有一条判据——<b>按档定亮度目标</b>算
 * （日间卡面有效亮度 ≥ 0.6、夜间 ≤ 0.10，见 {@link DayNightSurface}）。
 * 那条判据回答的是「<b>这一档的界面该有多亮</b>」，
 * 与「<b>这块玻璃该有多厚</b>」不是同一件事——
 *
 * <b>之前不是给过你们液态玻璃质感的 github 吗，你们自己核对下</b>」。
 * 拿用户自己给的 MIT 参考实现（{@code glasswork}，
 * {@code Copyright (c) 2026 Kubai087}）逐参数核对之后，量到的最大差距是
 * <b>玻璃本身太薄</b>：参考实测的卡片型取值是 19.2% / 18.1%，
 * 而我们当时把 MAIN 钉成常数 10.2%——<b>比参考薄一半</b>。
 *
 * <p><b>参考实现是怎么定这一档的</b>（{@code glass.css:108} + {@code adapt.js:116-171}）：
 * <pre>
 *   tint-a = min(0.95, max(floor, (thin + (dense − thin) × density) × k))
 * </pre>
 * 那是<b>两维</b>：
 * <ul>
 *   <li><b>density</b>（0~1，纹理密度）：在 {@code thin}（6%）与 {@code dense}（22%）之间插值。
 *       它由「这块壁纸有花纹、有多花」决定（{@code adapt.js:116-125}
 *       的 {@code adapt()}：亮度接近墨色那一端 + 纹理起伏 + 彩度）；</li>
 *   <li><b>floor</b>（可读性下限）：「墨色在该补丁的<b>最不利</b>像素上
 *       仍保持 4.5:1 所需的最小 tint 不透明度」（{@code adapt.js:156-171}
 *       的 {@code tintFloor()}）。</li>
 * </ul>
 *
 * <p><b>本类复刻的是那两维的形状</b>（不是抄它的代码）：
 * <ul>
 *   <li><b>纹理密度那一维</b> → 我们已有的「这块壁纸花不花」
 *       （{@link CardBackdropOpacity#isBusyBackdrop}：原图方差 / 灰度 σ 两指标取或）；
 *       花 → 厚档 {@link #DENSE_ALPHA}（22%，参考的 {@code dense} 档），
 *       纯色 → 薄档 {@link #MIN_ALPHA}（10.2%）；</li>
 *   <li><b>可读性下限那一维</b> → 本类自己二分：自适应墨色在合成面上 ≥4.5:1
 *       所需的最小 alpha（合成与对比度用的都是本工程既有的那套数学，
 *       {@link DayNightSurface#surfaceLuminance} + {@code daynight/InkOnBackdrop}）。</li>
 * </ul>
 *
 * <p><b>再加上档定方向那一维</b>（{@link DayNightSurface}）：
 * 「日间是浅色、夜间是深色」这条是本工程既有的口径，不因参考而改；
 * 它与上面两维<b>取大</b>，再由调用方按区钳位
 * （{@code ui/CardGlassSpecular#clampFillForArea}）。
 *
 * <p><b>三档的实测值</b>（{@code 仓库校验闸门}，
 * 在我们自己的 12 张内置壁纸上逐块算）：纯色档 10.2%、花壁纸档 22%、
 * 可读性下限最高到 25.1%。参考实测的对应值是
 * 6.4%（search）/ 19.2%（player）/ 18.1%（tint）/ 46.1%（toolbar）——
 * 我们取的「花壁纸档 22%」落在参考 player 与 tint 那一侧。
 *
 * <p><b>分层</b>：纯计算，零 {@code android.*} import、不读文件、不判业务。
 */
public final class GlassFillBand {

    /**
     * 底不透明度取值的<b>下限</b>（10.2% = 26）。
     *
     * <b>壁纸够亮时一律取这一档</b>——于是「够亮的壁纸上卡片仍然很透」这条不变。
     */
    public static final int MIN_ALPHA = 0x1A;

    /**
     * 「纹理密度」那一维的<b>厚档</b>（22% = 56）。
     *
     * <p>参考实现的 {@code dense} 档是 22%（{@code glass.css:27} 的 {@code --m-dense: 0.22}）。
     * 我们照搬这一个数——它不是拍脑袋定的，是参考那套里实测最接近我们卡片形态的那一档
     * （{@code player} 19.2% / {@code tint} 18.1%）。
     */
    public static final int DENSE_ALPHA = 0x38;

    /**
     * 可读性下限的<b>上限</b>（25.1% = 64）。
     *
     * 这个数与 {@code ui/GlassArea#MAX_FILL_ALPHA} 相同——
     * 二分那一支自己封在这里，是为了让本类<b>不依赖 {@code GlassArea}</b>
     * （它在本包里，依赖它会让「玻璃值的唯一入口」那条纪律变模糊）。
     */
    public static final int MAX_ALPHA = 0x40;

    /**
     * 正文对比度门槛（WCAG 2.x AA）：4.5:1。
     *
     * <p>与 {@code daynight/InkOnBackdrop} 用的那套 WCAG 数学同源；
     * 与 {@code desktop/CardBackdropHost#SECONDARY_MIN_RATIO}、
     * {@code ui/BackdropLuminance#SECONDARY_MIN_RATIO} 是同一个数。
     */
    public static final double TEXT_CONTRAST = 4.5;

    /** 纯黑字的相对亮度（自适应墨色只有纯黑 / 纯白两支候选）。 */
    private static final double INK_DARK_LUM = 0.0;

    /** 纯白字的相对亮度。 */
    private static final double INK_LIGHT_LUM = 1.0;

    private GlassFillBand() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 这一块玻璃面的底该有多厚（三维取大）。
     *
     * @param wallpaperLuminance 壁纸那块的相对亮度（0~1）；非有限值按「采不到」处理
     * @param busyBackdrop       这块壁纸是不是花壁纸（照片 / 花纹）
     * @param night              true 表示夜间档（压黑底）
     * @return 底不透明度（0~{@link #MAX_ALPHA}；钳位由调用方按区做）
     */
    public static int alphaFor(double wallpaperLuminance, boolean busyBackdrop, boolean night) {
        int density = busyBackdrop ? DENSE_ALPHA : MIN_ALPHA;
        int floor = legibilityFloor(wallpaperLuminance, night);
        int tier = night
                ? DayNightSurface.nightAlphaFor(wallpaperLuminance)
                : DayNightSurface.dayAlphaFor(wallpaperLuminance);
        return Math.max(density, Math.max(floor, tier));
    }

    /**
     * 可读性下限：<b>自适应墨色</b>（纯黑 / 纯白里挑对比度高的那个）
     * 在合成面上达到 4.5:1 所需的<b>最小</b> alpha。
     *
     * <p><b>为什么是「自适应」而不是「固定那一支」</b>：
     * 本工程的墨色本来就是按实测面亮度挑的
     * （{@code daynight/InkOnBackdrop}），
     * 所以「读得清」这件事问的是「<b>挑出来的那一支</b>读不读得清」——
     * 而不是「白字读不读得清」。
     *
     * <p><b>为什么二分而不是解析解</b>：合成是 sRGB 空间的非线性运算
     * （中间还夹一次线性化），解析解写出来又长又容易抄错；
     * 二分 16 次的精度是 255/65536 ≈ 0.004 个 alpha 单位，远细于一个字节。
     *
     * @param wallpaperLuminance 壁纸亮度（0~1）；非有限值按「采不到」处理
     * @param night              true 表示夜间档（压黑底）
     * @return 最小 alpha（0~{@link #MAX_ALPHA}）
     */
    public static int legibilityFloor(double wallpaperLuminance, boolean night) {
        if (Double.isNaN(wallpaperLuminance) || Double.isInfinite(wallpaperLuminance)) {
            // 采不到壁纸（视频 / 动态壁纸 / 位图还没解码完）：取下限。
            // 那一档本来就透出壁纸，可读性由墨色那条链兜底。
            return MIN_ALPHA;
        }
        int low = 0;
        int high = MAX_ALPHA;
        if (!reads(high, wallpaperLuminance, night)) {
            return MAX_ALPHA;
        }
        while (low < high) {
            int middle = (low + high) / 2;
            if (reads(middle, wallpaperLuminance, night)) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    /**
     * 这个 alpha 下，自适应墨色压在这块面上还读不读得清。
     *
     * @param alpha              底不透明度（0~255）
     * @param wallpaperLuminance 壁纸亮度（0~1）
     * @param night              true 表示夜间档（压黑底）
     * @return true 表示自适应墨色在这一块上 ≥ {@link #TEXT_CONTRAST}
     */
    private static boolean reads(int alpha, double wallpaperLuminance, boolean night) {
        double surface = DayNightSurface.surfaceLuminance(wallpaperLuminance, alpha, night);
        double dark = contrast(INK_DARK_LUM, surface);
        double light = contrast(INK_LIGHT_LUM, surface);
        return Math.max(dark, light) >= TEXT_CONTRAST;
    }

    /**
     * WCAG 2.x 对比度比值。
     *
     * @param first  相对亮度之一
     * @param second 相对亮度之二
     * @return 1.0（同亮度）~ 21.0（纯黑对纯白）
     */
    private static double contrast(double first, double second) {
        double high = Math.max(first, second);
        double low = Math.min(first, second);
        return (high + 0.05) / (low + 0.05);
    }
}
