package com.lykeke.launcher.pip;

/**
 *
 * <p><b>它做什么</b>：吃一帧像素，回答「这帧是不是盲帧（全黑 / 全灰）」；
 * 再按<b>连续盲帧数</b>回答「此刻该不该交给自愈编排动手」。
 *
 * <p><b>纯 JVM、零 Android import</b>：判据是纯算术，要在单测里逐条钉死，
 * 不依赖 {@code Bitmap} / {@code Canvas} 这些只能在设备上跑的类型。
 *
 * <p><b>判据三条，缺一不可</b>：
 * <ul>
 *   <li><b>采样</b>：每 {@link #SAMPLE_STEP} 个像素抽一个，不扫全图——
 *       一帧几十万像素全扫，在 IMX6 上比判定本身还贵；</li>
 *   <li><b>亮度均值低于阈值</b>：盲帧是黑的，采样均值必须落在暗区；</li>
 *   <li><b>方差低于阈值</b>：盲帧是均匀的（全黑 / 全灰），采样亮度几乎不散。
 *       只看均值会把「暗场但有内容」的真画面误判成黑，方差这一条把它挡掉。</li>
 * </ul>
 *
 * <p><b>只有一条出手判据：连续盲帧数</b>。连续 {@link #BLIND_FRAME_LIMIT} 帧盲
 * 理由见 {@link #BLIND_FRAME_LIMIT} 的注释。本类不知道自愈有几级出口，
 * 名字里因此不出现「重建」：出手分级是 {@link PipSelfHeal} 的事。
 */
public final class BlackFrameDetector {

    /**
     * 采样步长（像素）：每 16 个像素抽一个。
     *
     * <p>依据：1080×600 一帧按 16px 步长约 2400 个样本，足以代表整帧的明暗分布，
     * 又比全图扫描便宜两个数量级——老车机上这是「判一帧」而不是「抄一帧」。
     */
    public static final int SAMPLE_STEP = 16;

    /**
     * 亮度均值阈值（0~255）。
     *
     * <p>依据：sRGB 亮度 16/255 ≈ 6.3%，采样均值低于它的帧只可能是黑面或极暗的均匀面；
     * 任何有内容的画面（哪怕整体偏暗）都会有亮像素把均值抬过这条线。
     */
    public static final int BRIGHTNESS_THRESHOLD = 16;

    /**
     * 亮度方差阈值（亮度平方单位）。
     *
     * <p>依据：全黑 / 全灰的采样亮度完全相同，方差为 0；有内容的画面采样亮度至少散布十几。
     * 取 16（等价于标准差 ≤ 4）既能抓住「均匀」，又不会把轻微噪点误判成均匀。
     */
    public static final int VARIANCE_THRESHOLD = 16;

    /**
     * 连续盲帧数：达到即判「该交给自愈编排」。
     *
     * <p><b>口径按真实采样节奏算</b>：帧读取器每 500ms 抽一帧
     * （{@code VirtualDisplayView#FRAME_POLL_INTERVAL_MS}），所以 5 帧 ≈ <b>2.5 秒</b>
     * 判黑不是逐帧看，2.5 秒才够排除切场 / 换帧造成的短暂黑。
     *
     * 「1.5 秒窗口内盲帧占比 ≥ 70%」，但 500ms 抽一帧时窗口内最多 4 个样本，
     * 单样本时占比判据恒真（{@code 1*100 >= 1*70}）——冷启动第一帧黑就判该动手，
     * 「大部分时间黑、偶尔闪一帧」这种情形由动作级冷却（跨回合不重置）
     * 与一级重拉兜住，不需要第二条判据。
     */
    public static final int BLIND_FRAME_LIMIT = 5;

    private int blindStreak;

    /**
     * 判定一帧是否盲帧，并把它记进连续计数。
     *
     * @param pixels 像素；{@code int[]} 为 ARGB8888 打包色，按行主序
     * @param width  宽（像素）
     * @param height 高（像素）
     * @param nowMs  这一帧的时刻（毫秒）；这一条判据不看时间，保留参数以统一两个重载的签名
     * @return true 表示盲帧
     */
    public boolean isBlindFrame(int[] pixels, int width, int height, long nowMs) {
        return record(classifyInt(pixels, width, height));
    }

    /**
     * 判定一帧是否盲帧（{@code byte[]} 版本）。
     *
     * <p>字节序为<b>每像素 3 字节、RGB 顺序、行主序</b>（与 {@code Bitmap} 无关的裸缓冲）。
     *
     * @param pixels 像素；每像素 3 字节 RGB
     * @param width  宽（像素）
     * @param height 高（像素）
     * @param nowMs  这一帧的时刻（毫秒）；这一条判据不看时间，保留参数以统一两个重载的签名
     * @return true 表示盲帧
     */
    public boolean isBlindFrame(byte[] pixels, int width, int height, long nowMs) {
        return record(classifyByte(pixels, width, height));
    }

    /**
     * 此刻该不该交给自愈编排动手：连续 {@link #BLIND_FRAME_LIMIT} 帧都没画面。
     *
     * <p>名字不写「重建」：检测器只回答「该不该动手」，动手是重拉还是重建由
     * {@link PipSelfHeal} 按级决定。
     *
     * @return true 表示该交给自愈编排
     */
    public boolean shouldHeal() {
        return blindStreak >= BLIND_FRAME_LIMIT;
    }

    /** 当前连续盲帧数（诊断与单测核对用）。 */
    public int blindStreak() {
        return blindStreak;
    }

    /**
     * 把连续计数清零（动作已出手：重新观察，给重拉 / 重建留起效时间）。
     */
    public void reset() {
        blindStreak = 0;
    }

    /** 记一帧；返回这帧是否盲。盲 → 连续计数 +1，不盲 → 连续计数归零。 */
    private boolean record(boolean blind) {
        if (blind) {
            blindStreak++;
        } else {
            blindStreak = 0;
        }
        return blind;
    }

    /** 采样判定（int[]）：均值低且方差低才算盲。 */
    private static boolean classifyInt(int[] pixels, int width, int height) {
        if (pixels == null || width <= 0 || height <= 0) {
            return false;
        }
        long sum = 0L;
        long sumSq = 0L;
        int count = 0;
        for (int y = 0; y < height; y += SAMPLE_STEP) {
            int row = y * width;
            for (int x = 0; x < width; x += SAMPLE_STEP) {
                int luminance = luminanceOf(pixels[row + x]);
                sum += luminance;
                sumSq += (long) luminance * luminance;
                count++;
            }
        }
        return isUniformlyDark(sum, sumSq, count);
    }

    /** 采样判定（byte[] RGB）：与 {@link #classifyInt} 同判据。 */
    private static boolean classifyByte(byte[] pixels, int width, int height) {
        if (pixels == null || width <= 0 || height <= 0) {
            return false;
        }
        long sum = 0L;
        long sumSq = 0L;
        int count = 0;
        for (int y = 0; y < height; y += SAMPLE_STEP) {
            int row = y * width;
            for (int x = 0; x < width; x += SAMPLE_STEP) {
                int index = (row + x) * 3;
                int luminance = luminanceOf(pixels[index] & 0xFF,
                        pixels[index + 1] & 0xFF, pixels[index + 2] & 0xFF);
                sum += luminance;
                sumSq += (long) luminance * luminance;
                count++;
            }
        }
        return isUniformlyDark(sum, sumSq, count);
    }

    /** 均值低于亮度阈值且方差低于方差阈值 → 盲帧。 */
    private static boolean isUniformlyDark(long sum, long sumSq, int count) {
        if (count == 0) {
            return false;
        }
        double mean = (double) sum / count;
        double variance = (double) sumSq / count - mean * mean;
        if (variance < 0) {
            variance = 0;
        }
        return mean < BRIGHTNESS_THRESHOLD && variance < VARIANCE_THRESHOLD;
    }

    /** ITU-R BT.601 亮度：{@code (R*299 + G*587 + B*114) / 1000}。 */
    private static int luminanceOf(int packed) {
        return luminanceOf((packed >> 16) & 0xFF, (packed >> 8) & 0xFF, packed & 0xFF);
    }

    private static int luminanceOf(int r, int g, int b) {
        return (r * 299 + g * 587 + b * 114) / 1000;
    }
}
