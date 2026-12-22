package com.lykeke.launcher.ui;

/**
 *
 * 整块去掉之后，壁纸原样透出——用户要的正是这个。但卡片底
 * （{@code sg_main_glass_*}，白 10% / 黑 10%）压不住<b>照片 / 花壁纸</b>：
 * 实拍量到卡片内亮度 67、卡片外 75，几乎没差，文字直接压在花壁纸上读不清。
 *
 * <p><b>正确做法</b>：<b>谁需要可读性，谁自己带底</b>——
 * 卡片带卡片的底，文字带文字自己的底，壁纸原样透出。
 * 本类回答的就是前半句：「这张卡的底该多不透明」。
 *
 * <p><b>判定口径</b>：靠壁纸那块区域的两个「平直度」指标，<b>不靠平均亮度</b>。
 * <ul>
 *   <li><b>纯色 / 极简壁纸</b>：区域亮度分布集中 → 底保持 <b>10%</b>
 *   <li><b>照片 / 花壁纸</b>：区域亮度分布散 → 底提到 <b>51%</b>
 *       （{@link #ALPHA_PHOTO}，落在派单要求的 45%~55% 区间内）。</li>
 * </ul>
 *
 * <p><b>为什么用两个指标</b>（实测见 {@code .gbtmp/measure_cards2.py}）：
 * <ul>
 *   <li><b>相对亮度方差</b>（{@link #VARIANCE_THRESHOLD} = 0.0100）：
 *       线性亮度空间里的离散度。它认得出「大片死黑 + 一点车灯」这种极端分布
 *       （内置 wallpaper_preset_1 = 0.0166、preset_8 = 0.0563 都超门槛）。</li>
 *   <li><b>sRGB 灰度标准差</b>（{@link #GRAY_SIGMA_THRESHOLD} = 18.0，0~255 口径）：
 *       眼睛看到的「平不平」。相对亮度是强非线性的，
 *       一张「深色夜空 + 橙色车」的壁纸大半像素都在 0 附近，
 *       相对亮度方差被压到 <b>0.003</b>——比门槛低一个数量级，
 *       单看它会把最花的那张壁纸判成「纯色」。灰度标准差认得出它
 *       （实测 29.4，与纯色壁纸的 0~8 差着一个数量级）。</li>
 * </ul>
 * 两个指标取<b>或</b>：任一超门槛就算花壁纸。少一个都会判错：
 * 只看方差 → 当前那张照片壁纸被当成纯色；只看灰度 → 极端线性分布被漏掉。
 *
 * {@link DayNightSurface} 按档算亮度目标），<b>丢掉了「这块是不是花壁纸」这一条</b>。
 * 于是<b>亮</b>的照片壁纸（卡片区本来就够亮）落回 10%，花纹从卡片里透出来
 * <b>照片压纹下限</b>（{@link #photoFloor}）<b>取大</b>，两条判据各管一件事，
 * 谁也不能单独把另一条短路掉。原来的 {@link #alphaFor}（纯「花壁纸」判定）保留，
 * 作为照片下限的判定基础，也继续给单测直接验。
 *
 * <p><b>分层</b>：本类不 import 任何 {@code android.*}，不持有色值，不读文件，
 * 输入（平均亮度、方差、灰度标准差、日夜档）由调用方从采样结果灌进来——
 * 因此判定与取值能在 JVM 单测里直接跑，且只有一份实现。
 *
 * <p><b>极暗 / 极亮壁纸怎么办</b>：本类只管「底厚不厚」，
 * 底厚到极限仍读不清的那一小部分（纯黑 / 纯白壁纸）交给
 * {@code daynight/InkOnBackdrop} 兜底——它按底亮度在黑字 / 白字里挑更清楚的那个。
 * 那正是派单 §3.2「第二层保险」的分工。
 */
public final class CardBackdropOpacity {

    /**
     *
     * <p>{@code sg_main_glass_day} = {@code #1AFFFFFF}（白 10%），
     * {@code sg_main_glass_night} = {@code #1A000000}（黑 10%），
     * 两支的 alpha 都是 {@code 0x1A} = 26 = 10.2%。本类只管<b>alpha</b>，
     * 颜色那一半仍由 {@code sg_main_glass_*} 自己带——<b>不新增色值</b>。
     */
    public static final int ALPHA_PLAIN = 0x1A;

    /**
     * 照片 / 花壁纸下的卡片底不透明度（30.2%）。
     *
     * （{@link WallpaperBlur}），卡片背后那块壁纸的花纹已经被模糊压住了，
     * 不再需要靠把底加厚到 51% 去压花纹——「压花纹」这一件事由模糊承担，
     * 卡片自己那层着色因此可以降回 25%~35%（派单 §2.2 判据 2）。
     *
     * <p><b>30% 这个数怎么定的</b>：再低（25%）时，深色照片壁纸（卡片区相对亮度 0.043）
     * 上 25% 白底的卡面只有 3.97:1，主文字够不着 4.5:1 的正文门槛；
     * 30% 时是 4.62:1，刚好过线且留了余量。再高就与「降回」的口径不符。
     * 参考实现（MIT {@code glasswork}）把「花纹多 → 底厚」这件事
     * 算作 {@code density} 那一维，参考的 {@code dense} 档是 <b>22%</b>；
     * 我们照搬那个数（{@link GlassFillBand#DENSE_ALPHA} = {@code 0x38}），
     * 于是「花壁纸 → 22%」取代了「花壁纸 → 51%」。
     * 这一支常量**保留**（{@link #photoFloor} 与既有单测仍按它走），
     * 但 {@link #adaptiveAlphaFor} 已经不再用它。
     */
    public static final int ALPHA_PHOTO = 0x82;

    /**
     * 判定「这块壁纸是花壁纸」的<b>相对亮度方差门槛</b>。
     *
     * <p><b>这个数怎么来的</b>：按<b>实拍里真实的卡片矩形</b>（天气卡 + 胎压卡，
     * 1280×768 / 160dpi）逐张实测 12 张内置壁纸，方���落在
     * <b>0.00093 ~ 0.05625</b>：
     * <ul>
     *   <li>10 张普通壁纸：0.00093 ~ 0.00526，全部低于门槛；</li>
     *   <li>2 张极端的：preset_1（银车强反射）0.01656、preset_8（白车压湿路面）0.05625。</li>
     * </ul>
     * 门槛取 <b>0.0100</b>：落在两组中间，两边都留了余量。
     */
    public static final double VARIANCE_THRESHOLD = 0.0100;

    /**
     * 判定「这块壁纸是花壁纸」的<b>sRGB 灰度标准差门槛</b>（0~255 口径）。
     *
     * <p><b>为什么必须有这一条</b>：当前那张「夜景城市 + 橙色车」的壁纸
     * （{@code wallpaper_preset_0}）是本轮最极端的花壁纸样本，
     * 可它的<b>相对亮度方差只有 0.00302</b>——比相对亮度门槛低一个数量级，
     * 单看方差会被判成「纯色壁纸」，卡片于是仍是 10% 的底，
     * 实拍里胎压卡的字就压在橙色车身上读不出来。
     * <p>原因很直白：相对亮度是强非线性的，那张图大半像素都在 0 附近，
     * 方差被压平了。<b>眼睛看到的「平不平」是灰度标准差</b>：
     * 实测 12 张内置壁纸的灰度标准差落在 <b>21.0 ~ 73.4</b>，
     * 而纯色 / 极简壁纸在 0~8。门槛取 <b>18.0</b>：两边都留了余量。
     */
    public static final double GRAY_SIGMA_THRESHOLD = 18.0;

    private CardBackdropOpacity() {
    }

    /**
     *
     * 原来的判据（{@link DayNightSurface#dayAlphaFor} / {@link #nightAlphaFor}）
     * 回答的是「<b>这一档的界面该有多亮</b>」，
     * 而本方法要回答的是「<b>这块玻璃该有多厚</b>」——
     * 两者不是同一件事，混在一起的结果是：
     * 暗壁纸上日间档要算到 70% 才够亮，被 {@link GlassArea#MAX_FILL_ALPHA}
     * 钳到 20%，然后<b>什么也没解决</b>（卡面亮度仍只有 0.084）。
     *
     * <p><b>新判据</b>（{@link GlassFillBand#alphaFor}）：参考实现那条两维规则——
     * <ul>
     *   <li><b>纹理密度那一维</b>：这块壁纸花不花（{@link #isBusyBackdrop}）。
     *       花 → 参考的 {@code dense} 档 22%，纯色 → 下限档 10.2%；</li>
     *   <li><b>可读性下限那一维</b>：墨色在合成面上 ≥4.5:1 所需的最小 alpha
     *       （{@link GlassFillBand#legibilityFloor}）。</li>
     * </ul>
     * 两维取大，钳进 {@link GlassFillBand#MIN_ALPHA}~{@link GlassFillBand#MAX_ALPHA}。
     * 与 MIT 参考实现（{@code glasswork}）的 {@code tint-a} 公式同形，
     * 依据见 {@code 界面规范.md} §7.1.1。
     *
     * <p><b>为什么与照片压纹下限合并成一条</b>：参考实现里
     * 「纹理密度」那一维与「照片压纹」是<b>同一件事</b>（花纹多 → 底厚），
     * 我们本来就有 {@link #photoFloor} 这条判据，
     * 本轮把它并进 {@link GlassFillBand} 的密度那一维，
     * 于是「照片档 51%」那条老规矩由「花壁纸 → 22%」取代
     *
     * @param meanLuminance     模糊位图上卡片区的平均相对亮度（0~1）；非有限值按「采不到」处理
     * @param graySigma          模糊位图上卡片区的 sRGB 灰度标准差（0~255）
     * @param sourceVariance     原壁纸上卡片区的相对亮度方差；非有限值按「采不到」处理
     * @param sourceGraySigma    原壁纸上卡片区的 sRGB 灰度标准差（0~255）
     * @param night              true 表示夜间档（黑底），false 表示日间档（白底）
     * @param userPhoto          true 表示当前是<b>用户自选</b>的图（{@code WallpaperKind.CUSTOM}）
     * @return alpha 的 0~255 整数
     */
    public static int adaptiveAlphaFor(double meanLuminance, double graySigma,
                                       double sourceVariance, double sourceGraySigma,
                                       boolean night, boolean userPhoto) {
        double worst = worstWallpaperLuminance(meanLuminance, graySigma, night);
        boolean busy = isBusyBackdrop(sourceVariance, sourceGraySigma)
                || (userPhoto && !sampled(sourceVariance, sourceGraySigma));
        return GlassFillBand.alphaFor(worst, busy, night);
    }
    /**
     *
     * <p><b>判据用原壁纸的方差与灰度标准差</b>（{@link #isBusyBackdrop}）：
     * 模糊把高频细节抹平了，拿模糊图判会把照片也判成纯色，下限就永远不触发。
     *
     * <p><b>两条口径</b>：
     * <ol>
     *   <li><b>原图说它是花壁纸</b> → 照片档 {@link #ALPHA_PHOTO}；</li>
     *   <li><b>原图采不到 + 用户自选图</b>→ 也按照片档。用户选的图默认就是照片，
     *       壁纸位图还没解码完时拿不到方差，此时若落回 10%，
     *       等位图到位后虽然会重采样，但<b>中间那几帧</b>花纹已经透出来了；
     *       宁可先按照片档厚一点，也不要让 10% 的透明底在解码期间露馅。</li>
     * </ol>
     * 两者都不成立（纯色 / 极简，或内置纯色壁纸采不到）→ {@link #ALPHA_PLAIN}。
     *
     * @param sourceVariance  原壁纸上卡片区的相对亮度方差；非有限值按「采不到」处理
     * @param sourceGraySigma 原壁纸上卡片区的 sRGB 灰度标准差；非有限值按「采不到」处理
     * @param userPhoto       true 表示当前是用户自选的图
     * @return 照片档 {@link #ALPHA_PHOTO} 或纯色档 {@link #ALPHA_PLAIN}
     */
    public static int photoFloor(double sourceVariance, double sourceGraySigma,
                                 boolean userPhoto) {
        if (isBusyBackdrop(sourceVariance, sourceGraySigma)) {
            return ALPHA_PHOTO;
        }
        if (userPhoto && !sampled(sourceVariance, sourceGraySigma)) {
            return ALPHA_PHOTO;
        }
        return ALPHA_PLAIN;
    }

    /** 原壁纸的两个采样值是否都拿到（非有限值算「采不到」）。 */
    private static boolean sampled(double sourceVariance, double sourceGraySigma) {
        return !Double.isNaN(sourceVariance) && !Double.isNaN(sourceGraySigma)
                && !Double.isInfinite(sourceVariance) && !Double.isInfinite(sourceGraySigma);
    }

    /**
     *
     * {@code graySigma} 的单位是 <b>sRGB 灰度</b>（0~255），
     * 而我们要估的是<b>相对亮度</b>的起伏。
     * 相对亮度对灰度是<b>强非线性</b>的（sRGB 线性化），
     * 在亮壁纸上「灰度差 8」对应的「亮度差」远大于 8/255。
     * 早先那版把灰度 σ 直接当成亮度 σ 用（{@code mean ± 2σ/255}），
     * 于是<b>亮壁纸上的起伏被严重低估</b>：
     * 实拍那张浅色壁纸（灰度 ~236）的夜间档卡面落在 <b>0.1004</b>，
     * 而门槛是 ≤ 0.10——差 0.0004，但那 0.0004 就是「差一点过不了」。
     *
     * <p><b>现在的做法</b>：<b>先转灰度 → 在灰度上加减 2σ → 再转回亮度</b>。
     * 灰度加法是线性的（σ 本来就是灰度尺度的），转换只在两端各做一次，
     * 起伏量因此估得准。
     *
     * @param meanLuminance 该区域的平均相对亮度
     * @param graySigma      该区域的 sRGB 灰度标准差（0~255）
     * @param night          true 表示夜间档（压黑底，不利的是最亮那一端）
     * @return 最不利那一块的壁纸亮度（0~1）
     */
    public static double worstWallpaperLuminance(double meanLuminance, double graySigma,
                                                 boolean night) {
        if (Double.isNaN(meanLuminance) || Double.isNaN(graySigma)
                || Double.isInfinite(meanLuminance) || Double.isInfinite(graySigma)) {
            return meanLuminance;
        }
        // 均值先还原成灰度（灰度加法才是线性的那一步）
        double gray = luminanceToSrgbGray(meanLuminance);
        double edge = gray + (night ? 2.0 : -2.0) * graySigma;
        if (edge < 0) {
            edge = 0;
        }
        if (edge > 255) {
            edge = 255;
        }
        return srgbGrayToLinear(edge);
    }

    /**
     * 按「壁纸那块区域的平均亮度 + 方差 + 灰度标准差」算出卡片底的不透明度。
     *
     * @param meanLuminance 该区域的平均相对亮度（0 全黑 ~ 1 全白）；非有限值按「采不到」处理
     * @param variance       该区域的相对亮度<b>方差</b>；非有限值按「采不到」处理
     * @param graySigma      该区域的 sRGB 灰度<b>标准差</b>（0~255）；非有限值按「采不到」处理
     * @param night          true 表示夜间档（黑底），false 表示日间档（白底）
     * @return alpha 的 0~255 整数（{@code 0x1A} 纯色档 / {@code 0x82} 花壁纸档）
     */
    public static int alphaFor(double meanLuminance, double variance, double graySigma,
                                boolean night) {
        // 采不到壁纸（视频 / 动态壁纸、位图未解码）：保持纯色档（10%）。
        // 这不是「退而求其次」——这些壁纸本身就没有照片那种大面积明暗差，
        // 而且按档兜底比按猜的数值走更稳。
        if (Double.isNaN(meanLuminance) || Double.isNaN(variance) || Double.isNaN(graySigma)
                || Double.isInfinite(meanLuminance) || Double.isInfinite(variance)
                || Double.isInfinite(graySigma)) {
            return ALPHA_PLAIN;
        }
        return isBusyBackdrop(variance, graySigma) ? ALPHA_PHOTO : ALPHA_PLAIN;
    }

    /**
     * 这块区域算不算「花壁纸」（两个指标取或）。
     *
     * <p>与 {@link #alphaFor} 用<b>同一组门槛</b>，不另写一份——
     * 两处各写一个数就会出现「判定说是花壁纸、取值却按纯色算」的分裂。
     *
     * @param variance  相对亮度方差；非有限值按「不是花壁纸」处理
     * @param graySigma sRGB 灰度标准差；非有限值按「不是花壁纸」处理
     * @return true 表示这块壁纸是照片 / 花壁纸
     */
    public static boolean isBusyBackdrop(double variance, double graySigma) {
        if (Double.isNaN(variance) || Double.isNaN(graySigma)
                || Double.isInfinite(variance) || Double.isInfinite(graySigma)) {
            return false;
        }
        return variance > VARIANCE_THRESHOLD || graySigma > GRAY_SIGMA_THRESHOLD;
    }

    /**
     * 卡片底不透明度取完之后，<b>合成后的卡面</b>该有多亮（供文字兜底选色用）。
     *
     * <p><b>为什么要有这一条</b>：{@code daynight/InkOnBackdrop} 按<b>底亮度</b>挑黑字 / 白字，
     * 它需要的是「卡片底叠上壁纸之后」的亮度，不是壁纸本身的亮度——
     * 否则卡片底 51% 白时，它拿壁纸的暗底去判「该用白字」，字压在浅卡上就瞎了。
     *
     * <p><b>合成在 sRGB 空间</b>：Android Canvas 的 alpha 混合就发生在 sRGB（gamma）空间，
     * 即 {@code c' = c*(1-a) + s*a}；混合<b>完</b>再算 WCAG 相对亮度。
     * 在线性亮度空间算会偏乐观。
     *
     * 卡片压在一张花壁纸上，<b>卡面本身逐块不同</b>——左边压着路灯（亮）、
     * 右边压着车身（暗）。按整片区域的平均值算出来是 0.345，
     * 实测那块压着车身的地方却只有 0.259。按平均值挑字色，
     * 就是在<b>最坏的地方</b>挑错了字色（实拍：照片壁纸日间档轮位名只有 2.61:1）。
     * <p>因此这里取<b>区域里最暗的那一块</b>作为底：
     * 日间档（白底）最暗的是被最暗的壁纸像素压住的那块，夜间档（黑底）同理。
     * 挑出来的字色对<b>整张卡</b>都站得住。
     *
     * @param wallpaperLuminance 壁纸那块的相对亮度（0~1）
     * @param alpha               卡片底的不透明度（0~255）
     * @param night               true 表示夜间档（黑底）
     * @return 合成后的卡面相对亮度（0~1）；采不到壁纸时返回 {@link Double#NaN}
     */
    public static double composedCardLuminance(double wallpaperLuminance, int alpha, boolean night) {
        if (Double.isNaN(wallpaperLuminance) || Double.isInfinite(wallpaperLuminance)) {
            return Double.NaN;
        }
        double a = clamp(alpha) / 255.0;
        double baseGray = luminanceToSrgbGray(wallpaperLuminance);
        // 卡片底那一支：日间白 / 夜间黑（同一支色，只改 alpha —— 不新增色值）
        double glassGray = night ? 0.0 : 255.0;
        double mixed = baseGray * (1 - a) + glassGray * a;
        return srgbGrayToLinear(mixed);
    }

    /**
     * 花壁纸时，卡面<b>最坏那一块</b>的相对亮度（供文字兜底选色用）。
     *
     * <p><b>为什么要在「最坏」上挑字色</b>：字色只有黑 / 白两支，
     * 挑错了就是「整张卡有一块看不清」。宁可按最保守的那块挑——
     * 挑出来的字色对整张卡都站得住，代价只是整体对比度略保守一点。
     *
     * <p><b>怎么算最坏</b>：把区域的<b>灰度标准差</b>当成「局部起伏」的尺度，
     * 用 {@code 均值 ± 2σ} 里更暗的那一端当作最暗局部。
     * 2σ 覆盖约 95% 的像素，实测那张夜景壁纸的 σ 是 29.4（0~255 口径），
     * 折到 0~1 是 0.115，2σ 就是 0.23——比实测的「压着车身的卡面比平均值暗 0.086」
     * 还要保守一点（多留了余量）。
     *
     * @param wallpaperLuminance 壁纸那块的平均相对亮度（0~1）
     * @param graySigma           壁纸那块的 sRGB 灰度标准差（0~255）；NaN 时按「无起伏」处理
     * @param alpha               卡片底的不透明度（0~255）
     * @param night               true 表示夜间档（黑底）
     * @return 最坏那一块的卡面相对亮度（0~1）
     */
    public static double worstCaseCardLuminance(double wallpaperLuminance, double graySigma,
                                                int alpha, boolean night) {
        double mean = composedCardLuminance(wallpaperLuminance, alpha, night);
        if (Double.isNaN(mean) || Double.isNaN(graySigma) || Double.isInfinite(graySigma)) {
            return mean;
        }
        // 灰度标准差（0~255）→ 折算成「灰度通道上的起伏」→ 折算成相对亮度的起伏
        double graySpread = graySigma / 255.0;
        double darkEnd = Math.max(0.0, wallpaperLuminance - 2.0 * graySpread);
        double worst = composedCardLuminance(darkEnd, alpha, night);
        // 夜间档（黑底）：白字压黑底永远清楚，最坏的是「最亮那块被黑底压住」——
        // 但黑底压白底不会比黑底压黑底更亮，所以夜间取最亮那一端。
        if (!night) {
            return Math.min(mean, worst);
        }
        double brightEnd = Math.min(1.0, wallpaperLuminance + 2.0 * graySpread);
        double brightest = composedCardLuminance(brightEnd, alpha, night);
        return Math.max(mean, brightest);
    }

    /** WCAG 2.x 的 sRGB 线性化拐点。 */
    private static final double SRGB_KNEE = 0.03928;

    /**
     * 相对亮度 → sRGB 灰度通道值（0~255）。
     *
     * 相对亮度对灰度是强非线性的，直接在亮度上加减 σ 会低估亮壁纸上的起伏
     * （见 {@code desktop/CardBackdropHost#worstWallpaperLuminance}）。
     */
    public static double luminanceToSrgbGray(double linear) {
        if (linear <= 0.0031308) {
            return linear * 12.92 * 255.0;
        }
        return (1.055 * Math.pow(linear, 1.0 / 2.4) - 0.055) * 255.0;
    }

    /**
     * sRGB 灰度通道值（0~255）→ 相对亮度。
     *
     * <p>公开的理由同 {@link #luminanceToSrgbGray(double)}：灰度 ↔ 亮度的往返
     * 要在多个模块里用同一套公式，公式只留这一份。
     */
    public static double srgbGrayToLinear(double gray255) {
        double c = gray255 / 255.0;
        return c <= SRGB_KNEE ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** 钳到 0~255。 */
    private static int clamp(int value) {
        if (value < 0) {
            return 0;
        }
        return value > 255 ? 255 : value;
    }
}
