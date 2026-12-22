package com.lykeke.launcher.ui;

/**
 *
 * 纯色壁纸 10%、照片壁纸 51%。可那张 51% 是在<b>夜间观感</b>上调出来的：
 * 照片壁纸（夜景城市 + 橙色车）的卡片区实测相对亮度只有 <b>0.28</b>，
 * 整屏读作「深灰底白字」，与用户口径「白天模式就是白、黑夜模式就是黑」直接冲突
 * （派单 §1 P0-1）。根因是<b>界面跟着壁纸亮度走</b>，而不是<b>跟着档走</b>。
 *
 * <p><b>本类的口径</b>：<b>档决定界面有多亮，壁纸只决定它透出多少</b>。
 * 日间档的卡片区域<b>有效亮度必须 ≥ 0.6</b>（相对亮度）——
 * 那正是「白底」的量级（纯白 = 1.0，纯黑 = 0.0）。
 * 达不到时<b>加厚日间档的白底</b>，直到合成后的卡面够亮为止。
 * 夜间档反着走：目标有效亮度 ≤ 0.10（「黑底」的量级），不够就加厚黑底。
 *
 * （用户原话：「为什么组件跟壁纸之间还要加一层蒙版？导致了壁纸看不清。」）。
 * 整屏蒙版会把壁纸压掉三成，用户的壁纸就白换了；而「卡片自己带一块够亮的底」
 * 只影响卡片覆盖的那一块，<b>壁纸其余部分原样透出</b>。
 *
 * <p><b>公式</b>（sRGB 空间合成，与 Android Canvas 的 alpha 混合一致）：
 * <pre>
 *   卡面灰度 = 壁纸灰度 × (1 − a) + 底色灰度 × a
 *   卡面相对亮度 = sRGB 线性化(卡面灰度)
 * </pre>
 * 求解「卡面相对亮度 ≥ 目标」所需的最小 alpha，二分即可（纯函数、无 Android 依赖，
 * JVM 单测能直接跑）。
 *
 * <p><b>为什么要有下限与上限</b>：
 * <ul>
 *       那条口径管的是<b>纯色壁纸</b>（一张纯色壁纸不需要任何底）。
 *       深色照片壁纸是另一回事：不加厚它就是夜间观感。
 *       因此纯色壁纸仍走 {@link CardBackdropOpacity#ALPHA_PLAIN}（10%），
 *       深色照片壁纸走本类算出来的那一档。</li>
 *   <li><b>上限</b>：卡片底再厚也不能变成实心色块（界面规范.md §7「近透明表面」），
 *       否则「卡片」与「壁纸」的层次就没了，而且用户在 1024×600 上会看到一大块白板。</li>
 * </ul>
 *
 * <p><b>分层</b>：零 Android import、零色值持有、不读文件。色板由调用方
 * （{@code desktop/CardBackdropHost}）从 {@code colors.xml} 令牌取好后递进来。
 */
public final class DayNightSurface {

    /**
     * 日间档卡面有效亮度的<b>硬门槛</b>（派单 §1 P0-1）。
     *
     * <p><b>为什么是 0.6</b>：相对亮度 0.6 对应 sRGB 灰度约 <b>204</b>，
     * 也就是「很浅的灰」——再往上就接近纯白，界面上会读成一张白板；
     * 0.5（灰度 188）是「中灰」，那正是本轮要修掉的「深灰底」量级。
     * 0.6 是「一眼读作浅色」与「还看得出是玻璃面」之间的那条线。
     */
    public static final double DAY_MIN_SURFACE_LUMINANCE = 0.6;

    /**
     * 夜间档卡面有效亮度的<b>上限</b>（用户口径「黑夜模式就是黑」）。
     *
     * <p>0.10 对应 sRGB 灰度约 <b>89**——那是「很深的灰」，
     * 再往上就压不住「这张卡是夜间档」的观感。
     */
    public static final double NIGHT_MAX_SURFACE_LUMINANCE = 0.10;

    /**
     * 夜间档**实际执行**的目标：比 {@link #NIGHT_MAX_SURFACE_LUMINANCE} 留一档余量。
     *
     * <p><b>为什么要有余量</b>：门槛是「验收线」，实现值必须**在线内**。
     * 实拍那张浅色壁纸（灰度 ~236）按 0.10 算出来的 alpha 落点正好压在线上，
     * 实测卡面是 <b>0.1004</b>——量出来比线高一点点，看着是「差一点过不了」。
     * 合成还有 8bit 量化与抗锯齿的零头，因此目标压到 <b>0.095</b>：
     * 余量只有 5%，界面观感上完全看不出来（0.095 对应的灰度是 87，0.10 是 89），
     * 但足以让实测稳稳落在门槛之内。
     */
    public static final double NIGHT_TARGET_SURFACE_LUMINANCE = 0.095;

    /** 卡片底不透明度的上限（界面规范.md §7：近透明表面，不许变成实心色块）。 */
    public static final int ALPHA_MAX = 0xD0;

    /**
     * 日间档：算「卡面有效亮度 ≥ 0.6」所需的<b>最小</b>底不透明度。
     *
     * <p>返回的是「在给定壁纸亮度下，够亮要压多少白」。
     * 结果<b>永远不小于</b> {@link CardBackdropOpacity#ALPHA_PLAIN}（10%）——
     * 纯色壁纸不需要更厚的底。
     *
     * <p><b>为什么是「取两者的最大值」而不是「先判够不够、再决定」</b>：
     * 早先那版是「10% 已经够亮就返回 10%，否则算需要的厚度」——
     * 那个写法会<b>不单调</b>：壁纸亮度 0.55 时 10% 不够（要算出一档更厚的），
     * 亮度 0.60 时 10% 又够了（回到 10%），
     * 于是「更亮的壁纸反而比稍暗的壁纸底更薄」——换壁纸时界面上会看到厚度跳一下。
     * 取最大值之后，两条规则合成一条<b>单调不增</b>的曲线：
     * 壁纸越暗，底越厚；壁纸够亮时恒为 10%。
     *
     * @param wallpaperLuminance 壁纸那块区域的相对亮度（0~1）；非有限值按「采不到」处理
     * @return 建议的卡片底 alpha（0~{@link #ALPHA_MAX}）
     */
    public static int dayAlphaFor(double wallpaperLuminance) {
        if (Double.isNaN(wallpaperLuminance) || Double.isInfinite(wallpaperLuminance)) {
            // 采不到壁纸（视频 / 动态壁纸）：按纯色档走，
            // 那时界面上压根没有照片压暗，「日间是白」由页根本身保证。
            return CardBackdropOpacity.ALPHA_PLAIN;
        }
        double lum = clamp(wallpaperLuminance);
        int needed = minimumAlpha(lum, false, DAY_MIN_SURFACE_LUMINANCE, true);
        return Math.max(CardBackdropOpacity.ALPHA_PLAIN, needed);
    }

    /**
     * 夜间档：算「卡面有效亮度 ≤ 0.10」所需的<b>最小</b>底不透明度。
     *
     * <p>同样<b>永远不小于</b> {@link CardBackdropOpacity#ALPHA_PLAIN}（10%），
     * 理由与 {@link #dayAlphaFor(double)} 相同（取最大值而不是分段判断，
     * 才保证「壁纸越亮、底越厚」这条单调性成立）。
     *
     * @param wallpaperLuminance 壁纸那块区域的相对亮度（0~1）；非有限值按「采不到」处理
     * @return 建议的卡片底 alpha（0~{@link #ALPHA_MAX}）
     */
    public static int nightAlphaFor(double wallpaperLuminance) {
        if (Double.isNaN(wallpaperLuminance) || Double.isInfinite(wallpaperLuminance)) {
            return CardBackdropOpacity.ALPHA_PLAIN;
        }
        double lum = clamp(wallpaperLuminance);
        int needed = minimumAlpha(lum, true, NIGHT_TARGET_SURFACE_LUMINANCE, false);
        return Math.max(CardBackdropOpacity.ALPHA_PLAIN, needed);
    }

    /**
     * 二分出「满足目标亮度所需的最小 alpha」。
     *
     * <p><b>为什么二分而不是解析解</b>：合成是 sRGB 空间的非线性运算
     * （中间还夹一次线性化），解析解写出来又长又容易抄错；
     * 二分 16 次的精度是 255/65536 ≈ 0.004 个 alpha 单位，远细于一个字节。
     *
     * @param wallpaperLuminance 壁纸亮度（0~1）
     * @param night               true 表示夜间档（压黑底）
     * @param target              目标有效亮度
     * @param brighter            true 表示「要更亮」（日间），false 表示「要更暗」（夜间）
     * @return 最小 alpha（0~{@link #ALPHA_MAX}）；达不到上限时返回上限
     */
    private static int minimumAlpha(double wallpaperLuminance, boolean night,
                                    double target, boolean brighter) {
        int low = 0;
        int high = ALPHA_MAX;
        // 先确认上限真的能达标；达不到就返回上限（那已经是这块底能给的最厚）。
        if (!meets(wallpaperLuminance, high, night, target, brighter)) {
            return ALPHA_MAX;
        }
        while (low < high) {
            int mid = (low + high) / 2;
            if (meets(wallpaperLuminance, mid, night, target, brighter)) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        return low;
    }

    /** 这个 alpha 下卡面是否达到了目标亮度。 */
    private static boolean meets(double wallpaperLuminance, int alpha, boolean night,
                                 double target, boolean brighter) {
        double surface = surfaceLuminance(wallpaperLuminance, alpha, night);
        return brighter ? surface >= target : surface <= target;
    }

    /**
     * 合成后的卡面相对亮度（sRGB 空间合成，与 Android Canvas 一致）。
     *
     * @param wallpaperLuminance 壁纸亮度（0~1）
     * @param alpha               卡片底不透明度（0~255）
     * @param night               true 表示夜间档（压黑底），false 表示日间档（压白底）
     * @return 卡面相对亮度（0~1）
     */
    public static double surfaceLuminance(double wallpaperLuminance, int alpha, boolean night) {
        // 底那一支：日间白 / 夜间黑（同一支色，只改 alpha —— 不新增色值）
        int glass = night ? 0xFF000000 : 0xFFFFFFFF;
        return surfaceLuminanceOver(wallpaperLuminance, glass, alpha);
    }

    /**
     * 在已有面上再叠<b>一层</b>之后的面相对亮度（sRGB 空间合成，与 Android Canvas 一致）。
     *
     * 分类片<b>选中</b>时那一层是强调墨色（{@code sg_accent_soft_*}：
     * 日间黑 12% / 夜间白 12%）——<b>极性与玻璃相反</b>，不是「白 / 黑按档定极性」。
     * 于是「合成一层」必须能吃一个<b>具体的 ARGB</b>，
     * 而不是「一个 alpha + 一个档位」。
     *
     * <p><b>合成公式与 {@link #surfaceLuminance} 是同一份</b>：
     * {@code 混合 = 底 × (1 − a) + 盖色 × a}，在 sRGB 灰度空间做，
     * 再线性化成相对亮度（与 Android Canvas 的 alpha 混合一致）。
     *
     * @param surfaceLuminance 已有面的相对亮度（0~1）
     * @param layerArgb        要叠上去那一层的 ARGB（<b>alpha 由入参给</b>，
     *                         RGB 取其本色）
     * @param alpha            这一层的不透明度（0~255）
     * @return 合成后的面相对亮度（0~1）
     */
    public static double surfaceLuminanceOver(double surfaceLuminance, int layerArgb, int alpha) {
        double a = clampAlpha(alpha) / 255.0;
        double baseGray = CardBackdropOpacity.luminanceToSrgbGray(clamp(surfaceLuminance));
        // 盖色的灰度在 **sRGB 空间**取（与 Android Canvas 的 alpha 混合同一空间）：
        // 三个通道按 WCAG 的权重做算术平均。纯白 → 255、纯黑 → 0，
        // 与 {@link #surfaceLuminance} 那一支的玻璃底逐位等价。
        double layerGray = ((layerArgb >> 16) & 0xFF) * 0.2126
                + ((layerArgb >> 8) & 0xFF) * 0.7152
                + (layerArgb & 0xFF) * 0.0722;
        double mixed = baseGray * (1 - a) + layerGray * a;
        return CardBackdropOpacity.srgbGrayToLinear(mixed);
    }

    /** alpha 钳进 0~255。 */
    private static double clampAlpha(int alpha) {
        if (alpha < 0) {
            return 0;
        }
        return alpha > 255 ? 255 : alpha;
    }

    /** 亮度钳进 0~1。 */
    private static double clamp(double value) {
        if (value < 0) {
            return 0;
        }
        return value > 1 ? 1 : value;
    }
}
