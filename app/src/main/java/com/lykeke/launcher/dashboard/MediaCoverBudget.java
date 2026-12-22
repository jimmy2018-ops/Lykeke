package com.lykeke.launcher.dashboard;

/**
 * 封面跨进程传输的字节预算（domain 层，<b>零 android import</b>）。
 *
 * <p><b>它存在的原因</b>：仪表在另一个进程里，推封面走的是 Binder 事务。
 * {@code Binder} 的事务缓冲区约 1 MB（{@code TransactionTooLargeException} 的门槛），
 * 而一张 1080×1080 的位图在 Parcel 里是 <b>1080×1080×4 ≈ 4.37 MB</b>——
 * 直接塞进去必然炸，而且 {@code TransactionTooLargeException} 抛出时往往已经来不及收拾。
 * 所以封面<b>必须在送进跨进程调用之前</b>就被压到预算内，压不住就<b>跳过</b>（宁可不显示封面）。
 *
 * <p><b>为什么单独一个纯 Java 类</b>：这段是「算多大」的纯算术 + 纯判定，与
 * {@code Bitmap} 无关。放进 data 层跟 {@code Bitmap} 混在一起，就没法在没有设备、
 * 没有 {@code Bitmap} 的 JVM 上把边界跑一遍——而这里算错一次，就是线上崩溃。
 *
 * <p><b>两种预算口径</b>，因为厂商接口的参数类型只有这两种可能：
 * <ul>
 *   <li><b>像素口径</b>（{@code Bitmap} 参数）：实际传输量 ≈ 边长²×4，
 *       用 {@link #fitEdge(int, int)} 算出能装下的最长边；</li>
 *   <li><b>字节口径</b>（{@code byte[]} 参数）：实际传输量就是数组长度，
 *       用 {@link #clip(byte[])} 判一次，超了就返回 null（跳过）。</li>
 * </ul>
 *
 * <p><b>上限的选取</b>：默认 {@link #DEFAULT_LIMIT_BYTES}（256 KB），不是 1 MB。
 * Binder 的 1 MB 是<b>整个事务</b>的，同一次里还有字符串、整型、以及厂商实现自己的东西。
 * 拿满 1 MB 去顶，等于赌「别人一分钱不花」。{@link #BINDER_LIMIT_BYTES} 只作为
 * 构造时的硬天花板，任何人都不能把预算配到它以上。
 *
 * <p><b>不做 IO、不动线程</b>：纯函数与一个不可变字段。
 */
public final class MediaCoverBudget {

    /** Binder 事务缓冲区的量级（1 MiB）；构造时的硬上限，超过它一律按它算。 */
    public static final int BINDER_LIMIT_BYTES = 1 << 20;

    /**
     * 默认预算 256 KB。
     *
     * <p>为什么不是 1 MB：见类注释。为什么不是更小：256 KB 足够放一张
     * 384×384 的 JPEG（像素口径约 576 KB 时会被 {@link #fitEdge} 再压一档），
     * 而车机仪表上的卡片本来就只有巴掌大，再大的图肉眼看不出差别。
     */
    public static final int DEFAULT_LIMIT_BYTES = 256 * 1024;

    /** {@code Bitmap} 每像素字节数（ARGB_8888）。 */
    public static final int PIXEL_BYTES = 4;

    /** 像素口径下允许的最长边上限：超过它先按它截，别拿原图尺寸去算。 */
    public static final int MAX_EDGE_PX = 512;

    /** 像素口径下的下限：比它再小就没有可读性，不如不推封面。 */
    public static final int MIN_EDGE_PX = 32;

    /** 每次缩边的比例（3/4），缩得动又不会缩成几十次循环。 */
    private static final int SHRINK_NUMERATOR = 3;
    private static final int SHRINK_DENOMINATOR = 4;

    private final int limitBytes;

    /**
     * @param limitBytes 预算字节数；小于 1 按 1，大于 {@link #BINDER_LIMIT_BYTES} 按它
     */
    public MediaCoverBudget(int limitBytes) {
        this.limitBytes = Math.max(1, Math.min(limitBytes, BINDER_LIMIT_BYTES));
    }

    /** 生产默认预算（{@link #DEFAULT_LIMIT_BYTES}）。 */
    public static MediaCoverBudget standard() {
        return new MediaCoverBudget(DEFAULT_LIMIT_BYTES);
    }

    /** 当前预算字节数。 */
    public int limitBytes() {
        return limitBytes;
    }

    /** 这份字节装不装得下。0 字节不算「有封面」，按不装处理。 */
    public boolean allowsBytes(int bytes) {
        return bytes > 0 && bytes <= limitBytes;
    }

    /** 指定边长按像素口径占多少字节。 */
    public static int pixelBytes(int edgePx) {
        return edgePx <= 0 ? 0 : edgePx * edgePx * PIXEL_BYTES;
    }

    /**
     * 算出源图在预算内能用的最长边（像素口径）。
     *
     * <p>从 {@code min(源图最长边, MAX_EDGE_PX)} 起每轮缩到 3/4，第一次装得下就返回。
     * 缩到 {@link #MIN_EDGE_PX} 仍装不下就返回 <b>0</b>——<b>0 的含义是「跳过封面」</b>，
     * 不是「用 0 像素」。
     *
     * @param srcWidth  源图宽（像素）；≤0 视为没有源图
     * @param srcHeight 源图高（像素）；≤0 视为没有源图
     * @return 目标最长边；0 表示该跳过封面
     */
    public int fitEdge(int srcWidth, int srcHeight) {
        if (srcWidth <= 0 || srcHeight <= 0) {
            return 0;
        }
        int edge = Math.min(Math.max(srcWidth, srcHeight), MAX_EDGE_PX);
        while (edge >= MIN_EDGE_PX) {
            if (pixelBytes(edge) <= limitBytes) {
                return edge;
            }
            edge = edge * SHRINK_NUMERATOR / SHRINK_DENOMINATOR;
        }
        return 0;
    }

    /**
     * 字节口径的准入：装得下就原样返回，装不下返回 <b>null</b>（调用方据此跳过封面）。
     *
     * <p>不截断、不重压——重压需要 {@code Bitmap}，那是 data 层的事；
     * 本方法只回答「这份现成的字节能不能过线」。
     *
     * @param cover 已压好的封面字节；null 或空返回 null
     * @return 可送入跨进程调用的字节；不该传时 null
     */
    public byte[] clip(byte[] cover) {
        if (cover == null || !allowsBytes(cover.length)) {
            return null;
        }
        return cover;
    }
}
