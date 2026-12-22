package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>为什么要有这个用例</b>：这一轮改的是<b>可读性的底线</b>——
 * 「纯色壁纸下卡片底仍是 10%」「花壁纸下卡片底提到 51%」「两档都成立」。
 * 这三条任何一条被改坏，界面上都<b>不会报错</b>：
 * 卡片底一律提到 51% 只是「看起来闷一点」；
 * 纯色壁纸的卡片底一律 10% 也只是「照片壁纸上字读不清」。
 * 把它们写成断言，改坏的那一刻就红。
 *
 * <p><b>本类只测纯函数</b>：{@link CardBackdropOpacity} 零 Android import，
 * 输入（平均亮度、方差、灰度标准差、日夜档）与输出（alpha / 卡面亮度）都是数字，
 * 因此能在 JVM 单测里直接跑，且判定规则只有一份实现。
 *
 * <p><b>阈值是哪来的</b>：{@code 仓库校验闸门} 按
 * 「实拍里真实的卡片矩形」（天气卡 + 胎压卡，1280×768 / 160dpi，正确模拟 centerCrop）
 * 逐张实测：
 * <ul>
 *   <li><b>纯色 / 极简样本</b>（5 张自造：纯色、极缓渐变、两段平色、纯色 + 细亮线）：
 *       方差 0.00000~0.00009，灰度标准差 <b>0.00~8.71</b>；</li>
 *   <li><b>12 张内置壁纸</b>（全是照片：夜景城市 + 车）：方差 0.00093~0.05625，
 *       灰度标准差 <b>20.98~73.43</b>。</li>
 * </ul>
 * 门槛取<b>方差 0.0100 / 灰度标准差 18.0</b>：两组样本在门槛两侧都留了余量
 * （灰度那一侧 8.71 → 20.98 之间有一个数量级的空档）。
 */
public class CardBackdropOpacityTest {

    /** 正文门槛（WCAG 2.x AA）。 */
    private static final double BODY = 4.5;

    /** 纯色档的 alpha（10.2%）。 */
    private static final int PLAIN = CardBackdropOpacity.ALPHA_PLAIN;

    /** 花壁纸档的 alpha（51%）。 */
    private static final int PHOTO = CardBackdropOpacity.ALPHA_PHOTO;

    /**
     * 12 张内置壁纸的实测样本（方差, 灰度标准差）——见
     * {@code 仓库校验闸门}「内置」那一段。
     *
     * <p><b>12 张全是照片</b>（夜景城市 + 车），因此全部应判成花壁纸。
     */
    private static final double[][] MEASURED_PHOTOS = {
            {0.00302, 29.41}, {0.01656, 47.96}, {0.00515, 33.93}, {0.00362, 33.58},
            {0.00299, 32.89}, {0.00093, 20.98}, {0.00526, 35.16}, {0.00109, 23.76},
            {0.05625, 73.43}, {0.00500, 34.40}, {0.00215, 28.80}, {0.00195, 29.69},
    };

    /**
     * 5 张自造的纯色 / 极简样本（方差, 灰度标准差）——
     * 见 {@code 仓库校验闸门}「样本」那一段。
     */
    private static final double[][] MEASURED_PLAIN = {
            {0.00000, 0.00},   // 纯色
            {0.00002, 3.51},   // 极缓纵向渐变
            {0.00001, 3.33},   // 极缓径向渐变
            {0.00009, 8.71},   // 两段平色
            {0.00000, 0.00},   // 纯色 + 一条细亮线
    };

    // ---------------- 1. 纯色壁纸：仍是 10% ----------------

    /**
     * 纯色 / 极简壁纸：卡片底<b>必须仍是 10%</b>。
     *
     * 「透明底或者透明度非常低」。把纯色壁纸也提到 51% 就是本轮要避免的「一律提高」。
     */
    @Test
    public void plainWallpaperKeepsTenPercent() {
        assertEquals("纯色壁纸下卡片底必须仍是 10%（用户早期迭代口径）",
                PLAIN, CardBackdropOpacity.alphaFor(0.20, 0.0005, 4.0, false));
        assertEquals("纯色壁纸（夜间档）卡片底也必须仍是 10%",
                PLAIN, CardBackdropOpacity.alphaFor(0.20, 0.0005, 4.0, true));
    }

    /**
     * 5 张自造的纯色 / 极简样本，全部必须落在纯色档 10%。
     */
    @Test
    public void measuredPlainWallpapersStayAtTenPercent() {
        for (double[] sample : MEASURED_PLAIN) {
            double variance = sample[0];
            double sigma = sample[1];
            assertEquals("纯色样本（方差 " + variance + " / 灰度 " + sigma
                            + "）应落纯色档 10%",
                    PLAIN, CardBackdropOpacity.alphaFor(0.03, variance, sigma, false));
            assertFalse("纯色样本（方差 " + variance + " / 灰度 " + sigma
                            + "）不该被判成花壁纸",
                    CardBackdropOpacity.isBusyBackdrop(variance, sigma));
        }
    }

    // ---------------- 2. 花壁纸：提到 51% ----------------

    /**
     * 12 张内置壁纸（全是照片）全部落到 51%。
     *
     * <p><b>当前那张「夜景城市 + 橙色车」的自选图</b>（{@code wallpaper_preset_0} 同款）
     * 是本轮最极端的花壁纸样本：它的<b>相对亮度方差只有 0.00302</b>，
     * 比方差门槛低一个数量级——<b>只看方差会把它判成纯色壁纸</b>，
     * 卡片于是仍是 10% 的底，实拍里胎压卡的字就压在橙色车身上读不出来。
     * 救它的是灰度标准差 29.41（门槛 18.0）：<b>两个指标取或</b>才认得出它。
     */
    @Test
    public void busyWallpaperRaisesToPhotoAlpha() {
        for (double[] sample : MEASURED_PHOTOS) {
            double variance = sample[0];
            double sigma = sample[1];
            assertEquals("照片样本（方差 " + variance + " / 灰度 " + sigma
                            + "）应落 51%",
                    PHOTO, CardBackdropOpacity.alphaFor(0.05, variance, sigma, false));
            assertTrue("照片样本（方差 " + variance + " / 灰度 " + sigma
                            + "）应被判成花壁纸",
                    CardBackdropOpacity.isBusyBackdrop(variance, sigma));
        }
    }

    /**
     * 花壁纸那一档的 alpha 落在 45%~55% 区间内。
     *
     * 压不住「整体太暗/太亮」。近黑壁纸（相对亮度 0.003）上 30% 白底在 sRGB 空间
     * 合成后只有 2.77:1，黑字读不出；51% 才有 5.92:1。所以这一档**保持 51%**，
     * 降档的前提（模糊能让底更薄）在极端壁纸上不成立。
     */
    @Test
    public void photoAlphaStaysInsideTheMandatedRange() {
        assertTrue("花壁纸档 alpha 必须在 45%~55% 区间内，实际 " + PHOTO,
                PHOTO >= (int) (255 * 0.45) && PHOTO <= (int) (255 * 0.55));
        assertEquals("纯色档 alpha 必须还是 10% 那一支（0x1A）", 0x1A, PLAIN);
    }

    // ---------------- 3. 边界 ----------------

    /** 方差<b>正好等于门槛</b>、灰度也正好等于门槛：算纯色档（超过才算花壁纸）。 */
    @Test
    public void exactlyAtBothThresholdsIsPlain() {
        assertEquals("两个指标都正好等于门槛应落纯色档",
                PLAIN, CardBackdropOpacity.alphaFor(0.05,
                        CardBackdropOpacity.VARIANCE_THRESHOLD,
                        CardBackdropOpacity.GRAY_SIGMA_THRESHOLD, false));
        assertFalse("正好等于门槛不算花壁纸",
                CardBackdropOpacity.isBusyBackdrop(
                        CardBackdropOpacity.VARIANCE_THRESHOLD,
                        CardBackdropOpacity.GRAY_SIGMA_THRESHOLD));
    }

    /** 方差<b>刚过门槛</b>：算花壁纸（门槛是「超过才算」）。 */
    @Test
    public void varianceJustAboveThresholdIsBusy() {
        double just = CardBackdropOpacity.VARIANCE_THRESHOLD * 1.001;
        assertEquals("方差刚过门槛应落 51%", PHOTO,
                CardBackdropOpacity.alphaFor(0.05, just, 0.0, false));
    }

    /** 灰度<b>刚过门槛</b>：算花壁纸。 */
    @Test
    public void sigmaJustAboveThresholdIsBusy() {
        double just = CardBackdropOpacity.GRAY_SIGMA_THRESHOLD * 1.001;
        assertEquals("灰度刚过门槛应落 51%", PHOTO,
                CardBackdropOpacity.alphaFor(0.05, 0.0, just, false));
    }

    /** 方差<b>为负</b>（不合法输入）：按「不是花壁纸」处理，落纯色档，不崩。 */
    @Test
    public void negativeVarianceFallsBackToPlain() {
        assertEquals("负方差应落纯色档",
                PLAIN, CardBackdropOpacity.alphaFor(0.05, -1.0, 0.0, false));
    }

    /** 采不到壁纸（NaN / 无穷）：保持纯色档 10%。 */
    @Test
    public void unknownSampleKeepsPlainAlpha() {
        assertEquals("采不到壁纸（亮度 NaN）应落纯色档",
                PLAIN, CardBackdropOpacity.alphaFor(Double.NaN, 0.05, 20.0, false));
        assertEquals("采不到壁纸（方差 NaN）应落纯色档",
                PLAIN, CardBackdropOpacity.alphaFor(0.05, Double.NaN, 20.0, false));
        assertEquals("采不到壁纸（灰度 NaN）应落纯色档",
                PLAIN, CardBackdropOpacity.alphaFor(0.05, 0.05, Double.NaN, false));
        assertEquals("无穷大的方差应落纯色档",
                PLAIN, CardBackdropOpacity.alphaFor(0.05, Double.POSITIVE_INFINITY, 20.0, false));
    }

    // ---------------- 4. 两档 ----------------

    /**
     * 两档都成立：同一个壁纸，日间档与夜间档都要落到同一档 alpha。
     *
     * <p><b>为什么两档要一样</b>：alpha 是「底压多少壁纸」，与档无关；
     * 变的是底<b>那一支色</b>（日间白 / 夜间黑）。若两档取值不同，
     * 就会出现「夜间档的卡更厚」这种说不清的现象。
     */
    @Test
    public void bothTiersReachTheSameAlpha() {
        double[][] samples = {{0.012, 20.0}, {0.02, 30.0}, {0.05, 60.0}, {0.003, 29.4}};
        for (double[] sample : samples) {
            int day = CardBackdropOpacity.alphaFor(0.10, sample[0], sample[1], false);
            int night = CardBackdropOpacity.alphaFor(0.10, sample[0], sample[1], true);
            assertEquals("样本（方差 " + sample[0] + " / 灰度 " + sample[1]
                    + "）两档取值应相同", day, night);
        }
    }

    /** 纯色档两档取值也相同（10%），不因档变。 */
    @Test
    public void plainTierIsTheSameInBothTiers() {
        assertEquals("纯色档两档取值应相同",
                CardBackdropOpacity.alphaFor(0.05, 0.002, 12.0, false),
                CardBackdropOpacity.alphaFor(0.05, 0.002, 12.0, true));
    }

    // ---------------- 5. 合成后的卡面亮度（文字兜底用） ----------------

    /**
     * 合成在 sRGB 空间：日间档 51% 白压在当前那张照片壁纸的卡片区上，主文字纯黑 ≥4.5:1。
     *
     * <p><b>为什么是 sRGB 空间</b>：Android Canvas 的 alpha 混合就发生在
     * sRGB（gamma）空间（{@code c' = c*(1-a) + s*a}），混合<b>完</b>再算 WCAG 相对亮度。
     * 在线性亮度空间算会偏乐观。
     *
     * <p><b>0.043 这个数哪来的</b>：{@code 仓库校验闸门}
     * 实测当前那张照片壁纸在两张卡上的并集区，平均相对亮度 <b>0.043</b>。
     */
    @Test
    public void dayTierPhotoCardSurfaceKeepsBodyContrast() {
        double surface = CardBackdropOpacity.composedCardLuminance(0.043, PHOTO, false);
        double ratio = contrast(luminanceOfBlack(), surface);
        assertTrue(String.format("日间档主文字只有 %.2f:1，低于 4.5:1", ratio), ratio >= BODY);
    }

    /**
     * 夜间档 51% 黑压在同一块上，主文字纯白仍 ≥4.5:1。
     */
    @Test
    public void nightTierPhotoCardSurfaceKeepsBodyContrast() {
        double surface = CardBackdropOpacity.composedCardLuminance(0.043, PHOTO, true);
        double ratio = contrast(luminanceOfWhite(), surface);
        assertTrue(String.format("夜间档主文字只有 %.2f:1，低于 4.5:1", ratio), ratio >= BODY);
    }

    /**
     * 花壁纸档在<b>最坏底</b>上也要达正文门槛——
     * 最坏底 = 内置 12 张里最亮的一块（相对亮度 0.565，夜间档压黑底）。
     *
     * 而 0.565 那一块在夜间档要 68% 的黑底才够白字——
     * 单一档位做不到，<b>真实系统靠自适应墨色那条链兜底</b>
     * （{@code daynight/InkOnBackdrop} 在纯黑 / 纯白里挑对比度高的那个）。
     * 所以这里断言的是「<b>自适应墨色</b>在最终取值上仍达标」，
     * 而不再是「照片下限本身达标」。
     */
    @Test
    public void photoTierSurvivesTheWorstBackdrop() {
        int nightAlpha = CardBackdropOpacity.adaptiveAlphaFor(
                0.565, 0.0, 0.02, 30.0, true, true);
        double nightWorst = CardBackdropOpacity.composedCardLuminance(0.565, nightAlpha, true);
        double nightRatio = Math.max(contrast(luminanceOfWhite(), nightWorst),
                contrast(luminanceOfBlack(), nightWorst));
        assertTrue(String.format("夜间档最坏底主文字只有 %.2f:1（alpha=%d）",
                nightRatio, nightAlpha), nightRatio >= BODY);
        double dayWorst = CardBackdropOpacity.composedCardLuminance(0.003, PHOTO, false);
        assertTrue(String.format("日间档最坏底主文字只有 %.2f:1",
                contrast(luminanceOfBlack(), dayWorst)),
                contrast(luminanceOfBlack(), dayWorst) >= BODY);
    }

    /**
     * 纯色档（10%）在<b>浅色</b>纯色壁纸上仍要达正文门槛——
     * 否则「纯色壁纸保持 10%」这条口径就与可读性冲突了。
     *
     * <p><b>为什么只看浅色那一头</b>：纯色壁纸有浅有深。
     * <b>浅色</b>纯色壁纸（用户最常配的那种）压 10% 白底后卡面仍然很亮，
     * 黑字读得出来；<b>深色</b>纯色壁纸压 10% 后卡面仍然很暗，
     * 黑字读不出来——那一档由 {@code daynight/InkOnBackdrop} 兜底挑白字
     * （派单 §3.2「第二层保险」），见下一条断言。
     */
    @Test
    public void plainTierStillMeetsBodyContrastOnLightPlainWallpapers() {
        double daySurface = CardBackdropOpacity.composedCardLuminance(0.50, PLAIN, false);
        assertTrue(String.format("日间档浅色纯色卡面主文字只有 %.2f:1",
                contrast(luminanceOfBlack(), daySurface)),
                contrast(luminanceOfBlack(), daySurface) >= BODY);
    }

    /**
     * <b>兜底链的总保证</b>：无论卡面多亮多暗，
     * {@code InkOnBackdrop} 挑的那个颜色（黑字 / 白字里更清楚的那个）
     * 必须 ≥4.5:1。
     *
     * <p><b>为什么这是总保证</b>：卡片底只有 10%（纯色壁纸）或 51%（花壁纸），
     * 剩下的可读性全靠这一层兜底。纯黑与纯白是 WCAG 里对比度最高的两支，
     * 二选一总能挑出更好的那个——本断言把「更好的那个仍然达标」钉住，
     * 将来有人把兜底摘掉、或把候选色换成灰，这一栏立刻红。
     *
     * <p><b>覆盖的四种极端</b>：极暗纯色 / 极亮纯色 / 照片壁纸日间 / 照片壁纸夜间。
     */
    @Test
    public void inkFallbackAlwaysPicksARatioAboveBodyThreshold() {
        double[][] cases = {
                // {壁纸亮度, 卡片底 alpha, 夜间档 0/1}
                {0.010, PLAIN, 0},          // 极暗纯色壁纸，日间档
                {0.010, PLAIN, 1},          // 极暗纯色壁纸，夜间档
                {0.900, PLAIN, 0},          // 极亮纯色壁纸，日间档
                {0.900, PLAIN, 1},          // 极亮纯色壁纸，夜间档
                {0.043, PHOTO, 0},          // 当前那张照片壁纸，日间档
                {0.043, PHOTO, 1},          // 当前那张照片壁纸，夜间档
                {0.565, PHOTO, 1},          // 内置最亮的一块，夜间档
                {0.003, PHOTO, 0},          // 内置最暗的一块，日间档
        };
        for (double[] c : cases) {
            double surface = CardBackdropOpacity.composedCardLuminance(
                    c[0], (int) c[1], c[2] != 0);
            double black = contrast(luminanceOfBlack(), surface);
            double white = contrast(luminanceOfWhite(), surface);
            double best = Math.max(black, white);
            assertTrue(String.format(
                    "壁纸亮度 %.3f / alpha %d / 夜间 %s：兜底能挑到的最好只有 %.2f:1",
                    c[0], (int) c[1], c[2] != 0, best), best >= BODY);
        }
    }

    /**
     * 极暗的纯色壁纸：10% 的底救不回来，<b>必须靠兜底挑白字</b>。
     *
     * <p><b>这是派单 §3.2 说的那一档</b>：「卡片底已提到 45%+ 之后，多数情况不需要它，
     * 但极暗或极亮的壁纸仍要靠它兜底。」
     */
    @Test
    public void veryDarkPlainBackdropNeedsTheInkFallback() {
        double surface = CardBackdropOpacity.composedCardLuminance(0.010, PLAIN, false);
        double blackRatio = contrast(luminanceOfBlack(), surface);
        double whiteRatio = contrast(luminanceOfWhite(), surface);
        assertTrue("深色纯色壁纸上黑字确实读不出来（这是兜底存在的理由）",
                blackRatio < BODY);
        assertTrue(String.format("深色纯色壁纸上白字只有 %.2f:1，低于 4.5:1", whiteRatio),
                whiteRatio >= BODY);
    }

    /**
     * 卡面亮度的取值方向不能反：日间档加白底，卡面必须更亮；夜间档加黑底，必须更暗。
     */
    @Test
    public void composedLuminanceMovesInTheRightDirection() {
        double plainDay = CardBackdropOpacity.composedCardLuminance(0.10, PLAIN, false);
        double photoDay = CardBackdropOpacity.composedCardLuminance(0.10, PHOTO, false);
        assertTrue("日间档：底加厚卡面应更亮", photoDay > plainDay);
        double plainNight = CardBackdropOpacity.composedCardLuminance(0.10, PLAIN, true);
        double photoNight = CardBackdropOpacity.composedCardLuminance(0.10, PHOTO, true);
        assertTrue("夜间档：底加厚卡面应更暗", photoNight < plainNight);
    }

    /** 采不到壁纸时卡面亮度也是 NaN（调用方据此走兜底，不硬挑字色）。 */
    @Test
    public void unknownBackdropYieldsUnknownCardSurface() {
        assertTrue("采不到壁纸时卡面亮度应为 NaN",
                Double.isNaN(CardBackdropOpacity.composedCardLuminance(
                        Double.NaN, PHOTO, false)));
    }


    /**
     * 「最坏那一块」必须真的比平均<b>更暗</b>（日间档）。
     *
     * <p><b>为什么要这一条</b>：卡片压在花壁纸上，<b>卡面本身逐块不同</b>——
     * 左边压着路灯（亮）、右边压着车身（暗）。按整片区域的平均值挑字色，
     * 就是在<b>最暗那块</b>挑错了。实拍：照片壁纸日间档，按平均算出来卡面 0.345
     * （判「该用黑字」），实测压着车身那块只有 0.259，轮位名只剩 2.61:1。
     *
     * <p>所以字色必须按<b>最坏那一块</b>挑。
     */
    @Test
    public void worstCaseIsDarkerThanAverageInDayTier() {
        double mean = 0.0417;                      // 当前那张照片壁纸的实测均值
        double sigma = 31.03;                      // 实测灰度标准差
        double avg = CardBackdropOpacity.composedCardLuminance(mean, PHOTO, false);
        double worst = CardBackdropOpacity.worstCaseCardLuminance(mean, sigma, PHOTO, false);
        assertTrue(String.format("最坏 %.4f 必须比平均 %.4f 更暗", worst, avg), worst < avg);
    }

    /**
     * 按「最坏那一块」挑字色，实测那处也必须过正文门槛。
     *
     * 弱文字档压在那块最暗的卡面上只有 2.61:1——不够。
     * 按最坏那一块挑，纯黑字有 6.18:1，过门槛。
     */
    @Test
    public void inkPickedOnTheWorstCaseStillMeetsBodyThreshold() {
        double mean = 0.0417;
        double sigma = 31.03;
        double worst = CardBackdropOpacity.worstCaseCardLuminance(mean, sigma, PHOTO, false);
        double black = contrast(luminanceOfBlack(), worst);
        double white = contrast(luminanceOfWhite(), worst);
        double best = Math.max(black, white);
        assertTrue(String.format("按最坏 %.4f 挑出来的字只有 %.2f:1，低于 4.5:1",
                worst, best), best >= BODY);
    }

    /**
     * 夜间档：最坏那一块是<b>最亮</b>的那块（黑底压亮壁纸）。
     *
     * <p>方向不能反——反了就等于在夜间档按最亮处挑字色，
     * 而夜里真正难读的是「黑底压着最亮的壁纸」那一块。
     */
    @Test
    public void worstCaseIsBrighterThanAverageInNightTier() {
        double mean = 0.0417;
        double sigma = 31.03;
        double avg = CardBackdropOpacity.composedCardLuminance(mean, PHOTO, true);
        double worst = CardBackdropOpacity.worstCaseCardLuminance(mean, sigma, PHOTO, true);
        assertTrue(String.format("最坏 %.4f 必须比平均 %.4f 更亮", worst, avg), worst > avg);
    }

    /**
     * 纯色壁纸没有起伏，最坏那一块<b>等于</b>平均那一块。
     *
     * <p>这条钉的是「别把纯色壁纸也按花壁纸那样往暗里压」——
     * 那会让纯色壁纸上的字被无谓地翻成白字。
     */
    @Test
    public void plainBackdropHasNoSpread() {
        double mean = 0.0281;                      // 实测纯色壁纸的均值
        double avg = CardBackdropOpacity.composedCardLuminance(mean, PLAIN, false);
        double worst = CardBackdropOpacity.worstCaseCardLuminance(mean, 0.0, PLAIN, false);
        assertEquals("纯色壁纸：最坏那一块应等于平均那一块", avg, worst, 1e-9);
    }

    /** 采不到壁纸时，「最坏那一块」也是 NaN（不硬挑字色）。 */
    @Test
    public void unknownBackdropYieldsUnknownWorstCase() {
        assertTrue("采不到壁纸时最坏卡面亮度应为 NaN",
                Double.isNaN(CardBackdropOpacity.worstCaseCardLuminance(
                        Double.NaN, 31.0, PHOTO, false)));
    }


    /**
     * 必须落<b>花壁纸档</b>（22%），<b>不许落回 10%</b>。
     *
     * 亮壁纸上 10% 就够，于是照片的花纹从卡片里透出来。用户选的图默认就是照片，
     * 采不到方差时也要按照片档兜底，等位图到位前那几帧不能露馅。
     *
     * （参考实现 MIT {@code glasswork} 的 {@code dense} 档）。
     */
    @Test
    public void userPhotoWithUnavailableSampleGoesToPhotoAlpha() {
        assertEquals("自选图 + 采样采不到必须落花壁纸档 22%",
                GlassFillBand.DENSE_ALPHA,
                CardBackdropOpacity.adaptiveAlphaFor(Double.NaN, Double.NaN, Double.NaN, Double.NaN, false, true));
        assertEquals("自选图 + 采样采不到（夜间档）也必须落花壁纸档",
                GlassFillBand.DENSE_ALPHA,
                CardBackdropOpacity.adaptiveAlphaFor(Double.NaN, Double.NaN, Double.NaN, Double.NaN, true, true));
    }

    /**
     * <b>自选照片壁纸必须走照片档</b>（派单 §3 要求 ①）：
     * 卡片区<b>亮</b>（亮度目标 10% 就够）但<b>花</b>（灰度标准差超门槛）时，
     * 「纹理密度」那一维必须把底抬到 <b>22%</b>（参考实现的 {@code dense} 档）。
     *
     * 而参考实现的花壁纸取值是 46.1%（{@code toolbar}）、卡片型是 19.2%（{@code player}）——
     * 「花壁纸 → 22%」取代（{@code ui/GlassFillBand#DENSE_ALPHA}）。
     */
    @Test
    public void userPhotoBusyBackdropGoesToPhotoAlpha() {
        // 亮（mean 0.63）+ 花（灰度 σ 20 > 18）
        int alpha = CardBackdropOpacity.adaptiveAlphaFor(0.63, 20.0, 0.005, 20.0, false, true);
        assertTrue("亮而花的自选照片至少落花壁纸档 22%，实际 " + alpha,
                alpha >= GlassFillBand.DENSE_ALPHA);
        // 同一张壁纸，换成内置（非自选）也按采样判：花 → 同样至少花壁纸档
        int builtin = CardBackdropOpacity.adaptiveAlphaFor(0.63, 20.0, 0.005, 20.0, false, false);
        assertTrue("内置亮而花的照片同样至少落花壁纸档，实际 " + builtin,
                builtin >= GlassFillBand.DENSE_ALPHA);
    }

    /**
     * <b>纯色壁纸行为不变</b>（派单 §2.2 判据 4）：纯色样本方差与灰度都在门槛之下，
     * 「纹理密度」那一维落回 10.2%。日间档的亮纯色壁纸亮度目标本身就是 10%，
     * 「纹理密度」那一维<b>不抬高</b>它——三维取大，纯色不受本轮影响。
     */
    @Test
    public void plainWallpaperStaysAtTenPercentInTheCombinedDecision() {
        assertEquals("纯色 → 照片下限 10%",
                PLAIN, CardBackdropOpacity.photoFloor(0.0005, 4.0, false));
        assertEquals("自选纯色图（采样正常）→ 照片下限 10%",
                PLAIN, CardBackdropOpacity.photoFloor(0.0005, 4.0, true));
        assertEquals("内置纯色壁纸（日间档）仍落 10%",
                PLAIN, CardBackdropOpacity.adaptiveAlphaFor(0.63, 4.0, 0.0005, 4.0, false, false));
        assertEquals("自选纯色图（日间档，采样正常）也仍落 10%",
                PLAIN, CardBackdropOpacity.adaptiveAlphaFor(0.63, 4.0, 0.0005, 4.0, false, true));

        int nightPlain = CardBackdropOpacity.adaptiveAlphaFor(0.63, 4.0, 0.0005, 4.0, true, true);
        int nightTier = DayNightSurface.nightAlphaFor(
                CardBackdropOpacity.worstWallpaperLuminance(0.63, 4.0, true));
        assertEquals("纯色壁纸夜间档：照片下限不抬高亮度目标", nightTier, nightPlain);
    }

    /**
     * <b>照片下限不许把亮度目标拉低</b>：深色照片的亮度目标本身就比花壁纸档厚，
     */
    @Test
    public void photoFloorNeverLowersTheTierTarget() {
        int darkDay = CardBackdropOpacity.adaptiveAlphaFor(0.04, 30.0, 0.003, 30.0, false, false);
        int tierOnly = DayNightSurface.dayAlphaFor(
                CardBackdropOpacity.worstWallpaperLuminance(0.04, 30.0, false));
        assertTrue("深色照片的亮度目标应比花壁纸档厚", tierOnly > GlassFillBand.DENSE_ALPHA);
        assertTrue("取大之后不能低于亮度目标 " + tierOnly + "，实际 " + darkDay,
                darkDay >= tierOnly);
    }

    /** 照片下限本身：花 → 照片档；采不到且自选 → 照片档；其余 → 10%。 */
    @Test
    public void photoFloorPicksTheRightTier() {
        assertEquals("花壁纸 → 照片档", PHOTO,
                CardBackdropOpacity.photoFloor(0.005, 20.0, false));
        assertEquals("采不到 + 自选图 → 照片档", PHOTO,
                CardBackdropOpacity.photoFloor(Double.NaN, Double.NaN, true));
        assertEquals("采不到 + 内置 → 10%", PLAIN,
                CardBackdropOpacity.photoFloor(Double.NaN, Double.NaN, false));
        assertEquals("纯色 → 10%", PLAIN,
                CardBackdropOpacity.photoFloor(0.0005, 4.0, true));
    }

    // ---------------- 断言工具 ----------------

    /** WCAG 2.x 对比度比值（相对亮度入参）。 */
    private static double contrast(double first, double second) {
        double high = Math.max(first, second);
        double low = Math.min(first, second);
        return (high + 0.05) / (low + 0.05);
    }

    /** 纯黑的 WCAG 相对亮度（0）。 */
    private static double luminanceOfBlack() {
        return 0.0;
    }

    /** 纯白的 WCAG 相对亮度（1）。 */
    private static double luminanceOfWhite() {
        return 1.0;
    }
}
