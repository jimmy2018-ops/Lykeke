package com.lykeke.launcher.ui;

/**
 * 背景模糊「拿哪张图去糊」的来源判定（纯逻辑，零 Android import，差距表 #27 / #28）。
 *
 * <hr>
 * 它能看到卡片背后的<b>真实内容</b>（播放中的封面、进度、卡片本身），而壁纸路线只看得到底。
 * 两者的观感差在「玻璃后面是活的画面」还是「玻璃后面是一张静态壁纸」。
 *
 * <p><b>本轮的口径</b>：优先走桌面快照（{@link #SOURCE_SNAPSHOT}），拿不到快照再退到壁纸
 * （{@link #SOURCE_WALLPAPER}），两条都拿不到就退成半透遮罩
 * （{@link #SOURCE_SCRIM}）并<b>如实说清原因</b>——不假装糊了。
 *
 * <p><b>为什么快照会拿不到</b>（三条都是真实存在的）：
 * <ol>
 *   <li>视图还没量出尺寸（宽高为 0）：{@code draw} 出来是一张 0×0 的图；</li>
 *   <li>{@code OOM}：老车机堆小，整屏快照约 2.6MB（1080×600×4），捕前要判可用堆；</li>
 *   <li>本机没有模糊路径（{@code RenderScript} 被固件裁掉）：糊不出来，快照也白截。</li>
 * </ol>
 *
 * <p><b>本类只答一个问题</b>：这种情况下该用哪条来源、为什么。真正的截屏 / 高斯模糊在
 * {@link BlurSnapshot} 与 {@link PanelBlurPainter}，本类不碰 Canvas、不碰 Bitmap，
 * 因此四条降级路径全部可在 JVM 单测里逐条断言。
 */
public final class BlurSource {

    /** 来源：桌面像素快照（能看到卡片背后的真实内容）。 */
    public static final int SOURCE_SNAPSHOT = 0;

    public static final int SOURCE_WALLPAPER = 1;

    /** 来源：都没有，退成半透遮罩（不做模糊）。 */
    public static final int SOURCE_SCRIM = 2;

    /** 降级原因：没有降级。 */
    public static final int REASON_NONE = 0;

    /** 降级原因：开关关着。 */
    public static final int REASON_DISABLED = 1;

    /** 降级原因：本机没有模糊路径。 */
    public static final int REASON_NO_BLUR = 2;

    /** 降级原因：视图还没量出尺寸。 */
    public static final int REASON_NOT_MEASURED = 3;

    /** 降级原因：可用堆不够截一张屏。 */
    public static final int REASON_LOW_MEMORY = 4;

    /** 降级原因：既没快照也没壁纸。 */
    public static final int REASON_NO_BACKDROP = 5;

    /**
     * 整屏快照的每个像素占几字节（ARGB_8888）。
     *
     * <p>放大倍数按 {@link #SNAPSHOT_SCALE} 缩过之后仍要占这么多，用来算「能不能截」。
     */
    public static final int BYTES_PER_PIXEL = 4;

    /**
     * 快照的降采样倍数。
     *
     * <p><b>为什么先缩再糊</b>：{@link PanelBlurPainter} 自己也会缩到
     * {@code MAX_EDGE_PX}（512），但它是「拿到位图之后」才缩——那时整屏位图已经分配过了，
     * 老车机上 2.6MB 的峰值就在这一瞬间。先按 2 倍缩再交给它，峰值降到 1/4。
     *
     * <p>2 倍而不是 4 倍：再缩下去细节全丢，糊出来是一团纯色，与「背景模糊」不是一回事。
     */
    public static final int SNAPSHOT_SCALE = 2;

    private BlurSource() {
    }

    /**
     * 选来源。
     *
     * <p>判定顺序是<b>由便宜到贵</b>：开关 → 能力 → 尺寸 → 内存 → 有没有底图。
     * 先问贵的（比如先试着截图）会在明显要降级的情况下白花一次分配。
     *
     * @param enabled       背景模糊开关
     * @param blurAvailable 本机有没有模糊路径
     * @param width         目标视图宽（像素）
     * @param height        目标视图高（像素）
     * @param freeHeapBytes 当前可用堆（字节）
     * @param hasWallpaper  有没有可用的壁纸位图
     * @return 取值见 {@link #SOURCE_SNAPSHOT} 等
     */
    public static int choose(boolean enabled, boolean blurAvailable, int width, int height,
                             long freeHeapBytes, boolean hasWallpaper) {
        if (!enabled) {
            return SOURCE_SCRIM;
        }
        if (!blurAvailable) {
            return SOURCE_SCRIM;
        }
        if (width <= 0 || height <= 0) {
            return SOURCE_SCRIM;
        }
        if (!hasSnapshotBudget(width, height, freeHeapBytes)) {
            // 内存不够：别硬截，退到壁纸（壁纸那张已经在内存里，不额外分配整屏）
            return hasWallpaper ? SOURCE_WALLPAPER : SOURCE_SCRIM;
        }
        return SOURCE_SNAPSHOT;
    }

    /**
     * 对应 {@link #choose} 的降级原因（四条 SOURCE_SCRIM 各有各的说法，界面要分开写）。
     *
     * @param enabled       背景模糊开关
     * @param blurAvailable 本机有没有模糊路径
     * @param width         目标视图宽
     * @param height        目标视图高
     * @param freeHeapBytes 当前可用堆
     * @param hasWallpaper  有没有壁纸
     * @return 取值见 {@link #REASON_NONE} 等
     */
    public static int reasonOf(boolean enabled, boolean blurAvailable, int width, int height,
                               long freeHeapBytes, boolean hasWallpaper) {
        if (!enabled) {
            return REASON_DISABLED;
        }
        if (!blurAvailable) {
            return REASON_NO_BLUR;
        }
        if (width <= 0 || height <= 0) {
            return REASON_NOT_MEASURED;
        }
        if (!hasSnapshotBudget(width, height, freeHeapBytes)) {
            return hasWallpaper ? REASON_LOW_MEMORY : REASON_NO_BACKDROP;
        }
        return REASON_NONE;
    }

    /**
     * 这次截屏的内存放得下吗。
     *
     * <p>判据：降采样之后的像素数 × 4 字节 × {@link #HEADROOM}，小于可用堆才算放得下。
     * 留 {@code HEADROOM} 倍余量是因为截完还要糊、还要合成，同一时刻至少有两张图在内存里。
     *
     * @param width         视图宽
     * @param height        视图高
     * @param freeHeapBytes 可用堆（字节）；负数按 0 处理
     * @return true 表示放得下
     */
    public static boolean hasSnapshotBudget(int width, int height, long freeHeapBytes) {
        return freeHeapBytes >= requiredBytes(width, height);
    }

    /**
     * 截一张快照至少需要多少字节（已含 {@link #HEADROOM} 倍余量）。
     *
     * @param width  视图宽
     * @param height 视图高
     * @return 字节数；尺寸非正时返回 0
     */
    public static long requiredBytes(int width, int height) {
        if (width <= 0 || height <= 0) {
            return 0L;
        }
        long scaledW = Math.max(1, width / SNAPSHOT_SCALE);
        long scaledH = Math.max(1, height / SNAPSHOT_SCALE);
        return scaledW * scaledH * BYTES_PER_PIXEL * HEADROOM;
    }

    /**
     * 快照与合成同时在场时，比单张多留几倍。
     *
     * <p>3 = 原始快照 + 模糊结果 + 合成目标；这是本工程三条路径里最紧的一条，
     * 取它作为准入线。宁可少糊一层，也不要在一台 1GB 的车机上被 OOM 杀掉桌面。
     */
    static final int HEADROOM = 3;

    /**
     * 来源的界面说法（诊断与设置页用；不写技术术语）。
     *
     * @param source 来源号
     * @return 一句人话
     */
    public static String describeSource(int source) {
        switch (source) {
            case SOURCE_SNAPSHOT:
                return "已按当前画面模糊";
            case SOURCE_WALLPAPER:
                return "已按壁纸模糊";
            default:
                return "本机这次只能半透明，没做模糊";
        }
    }

    /**
     * 降级原因的界面说法。
     *
     * @param reason 原因号
     * @return 一句人话；{@link #REASON_NONE} 时返回空串
     */
    public static String describeReason(int reason) {
        switch (reason) {
            case REASON_DISABLED:
                return "背景模糊开关关着";
            case REASON_NO_BLUR:
                return "本机没有可用的模糊路径";
            case REASON_NOT_MEASURED:
                return "这块还没排版，量不到尺寸";
            case REASON_LOW_MEMORY:
                return "可用内存不够截一张屏";
            case REASON_NO_BACKDROP:
                return "既取不到当前画面，也没有可用壁纸";
            default:
                return "";
        }
    }
}
