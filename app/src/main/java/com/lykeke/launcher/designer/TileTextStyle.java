package com.lykeke.launcher.designer;

/**
 *
 * <p><b>三个维度、全部离散</b>：字号三档、垂直偏移三档、内边距两档。为什么不是无级滑块——
 * 目标车机靠旋钮 / 方向键操作，无级调要按住不放去「猜」落在哪个值上，
 * 而档位是「按一下走一格、看得见停在哪一档」，这才是没有触摸屏时能用的交互。
 *
 * <p><b>为什么放在 domain 而不是 UI</b>：这三项要落盘、要参与老存档兼容判断，
 * 与「格数 / 起始格号 / 行号」是同一类数据。值本身是整数档位，不含任何
 * {@code android.view} 类型，因此可以在 JVM 单测里把编解码往返、越界兜底全钉死。
 *
 * <p><b>默认档 = 中 / 中 / 标准</b>，正好等于这三项功能引入之前的表现。老存档里没有
 * 这三项时读回默认档，用户看到的版式与升级前<b>逐像素相同</b>——这是本轮兼容性的底线。
 *
 * <p><b>比例为什么写在代码里而不是 {@code dimens.xml}</b>：它们是「相对原字号 / 原内边距」的
 * 倍率，不是版面尺寸。写进 dimens 会被 {@code getDimension()} 乘上 density，
 * 同一个 1.18 在高密度屏上会变成 2.36 倍的像素——与 {@code dock_overlay_media_touch}
 * 那段注释记录的是同一个坑。
 */
public final class TileTextStyle {

    /** 字号：小。 */
    public static final int TEXT_SMALL = 0;

    /** 字号：中（默认档，等于引入本功能之前的字号）。 */
    public static final int TEXT_MEDIUM = 1;

    /** 字号：大。 */
    public static final int TEXT_LARGE = 2;

    /** 垂直偏移：上。 */
    public static final int ALIGN_TOP = 0;

    /** 垂直偏移：居中（默认档，与各磁贴原本的 {@code gravity=center} 一致）。 */
    public static final int ALIGN_CENTER = 1;

    /** 垂直偏移：下。 */
    public static final int ALIGN_BOTTOM = 2;

    /** 内边距：标准（默认档，等于引入本功能之前的内边距）。 */
    public static final int PADDING_STANDARD = 0;

    /** 内边距：紧凑。 */
    public static final int PADDING_COMPACT = 1;

    /**
     * 三档字号相对原字号的倍率。
     *
     * <p>取 0.85 / 1.00 / 1.18：中间的 1.00 是「什么都不改」，因此默认档必然与升级前一致；
     * 上下两档各跨约 15%~18%，肉眼一眼能分出档，又不会让「大」那一档变成漫画字。
     * 为什么不取 0.7 / 1.4：磁贴高 128dp 那一档装不下 1.4 倍的三行文字，
     * 会直接顶到截断，用户看到的是「选了大反而只剩半行」。
     */
    private static final float[] TEXT_FACTOR = {0.85f, 1.00f, 1.18f};

    /** 紧凑档的内边距相对原内边距的倍率。 */
    private static final float PADDING_COMPACT_FACTOR = 0.5f;

    /** 各档的文案检索 key，供 ui 层映射到 {@code R.string}（domain 层不内联中文）。 */
    private static final String[] TEXT_LABELS = {
            "designer_text_small", "designer_text_medium", "designer_text_large"};

    private static final String[] ALIGN_LABELS = {
            "designer_align_top", "designer_align_center", "designer_align_bottom"};

    private static final String[] PADDING_LABELS = {
            "designer_padding_standard", "designer_padding_compact"};

    private TileTextStyle() {
    }

    // ---------------- 合法性 ----------------

    /** 字号档是否合法。 */
    public static boolean isValidText(int textSize) {
        return textSize >= TEXT_SMALL && textSize <= TEXT_LARGE;
    }

    /** 垂直偏移档是否合法。 */
    public static boolean isValidAlign(int align) {
        return align >= ALIGN_TOP && align <= ALIGN_BOTTOM;
    }

    /** 内边距档是否合法。 */
    public static boolean isValidPadding(int padding) {
        return padding == PADDING_STANDARD || padding == PADDING_COMPACT;
    }

    /** 非法字号回落默认档（中）。 */
    public static int normalizeText(int textSize) {
        return isValidText(textSize) ? textSize : TEXT_MEDIUM;
    }

    /** 非法偏移回落默认档（中）。 */
    public static int normalizeAlign(int align) {
        return isValidAlign(align) ? align : ALIGN_CENTER;
    }

    /** 非法内边距回落默认档（标准）。 */
    public static int normalizePadding(int padding) {
        return isValidPadding(padding) ? padding : PADDING_STANDARD;
    }

    // ---------------- 取值 ----------------

    /** 字号倍率。 */
    public static float textFactor(int textSize) {
        return TEXT_FACTOR[normalizeText(textSize)];
    }

    /**
     * 内边距倍率：标准档 1.0（原样），紧凑档 0.5。
     *
     * <p>0.5 而不是「减 4dp」：减固定值在 1×1 小卡（内边距 10dp）上会剩下 6dp，
     * 在 2×2 大卡（14dp）上剩下 10dp——两档卡看起来差得不够，用户分不出选没选。
     * 按比例缩才让「紧凑」在每种尺寸上都是同一个观感差。
     */
    public static float paddingFactor(int padding) {
        return normalizePadding(padding) == PADDING_COMPACT ? PADDING_COMPACT_FACTOR : 1f;
    }

    /** 字号档的文案 key。 */
    public static String textLabel(int textSize) {
        return TEXT_LABELS[normalizeText(textSize)];
    }

    /** 垂直偏移档的文案 key。 */
    public static String alignLabel(int align) {
        return ALIGN_LABELS[normalizeAlign(align)];
    }

    /** 内边距档的文案 key。 */
    public static String paddingLabel(int padding) {
        return PADDING_LABELS[normalizePadding(padding)];
    }

    // ---------------- 循环 ----------------

    /** 字号下一档：小 → 中 → 大 → 小。非法值从默认档起步。 */
    public static int nextText(int textSize) {
        int current = normalizeText(textSize);
        return current >= TEXT_LARGE ? TEXT_SMALL : current + 1;
    }

    /**
     * 字号上一档：小 → 大 → 中 → 小（与 {@link #nextText(int)} 反向）。
     *
     * <p>左右键一个加一个减，同一个键连按能回到原档——这比「只有加没有减」好，
     * 用户调过头不必绕两圈。
     */
    public static int prevText(int textSize) {
        int current = normalizeText(textSize);
        return current <= TEXT_SMALL ? TEXT_LARGE : current - 1;
    }

    /** 垂直偏移下一档：上 → 中 → 下 → 上。 */
    public static int nextAlign(int align) {
        int current = normalizeAlign(align);
        return current >= ALIGN_BOTTOM ? ALIGN_TOP : current + 1;
    }

    /** 垂直偏移上一档。 */
    public static int prevAlign(int align) {
        int current = normalizeAlign(align);
        return current <= ALIGN_TOP ? ALIGN_BOTTOM : current - 1;
    }

    /** 内边距下一档：标准 ⇄ 紧凑。 */
    public static int nextPadding(int padding) {
        return normalizePadding(padding) == PADDING_STANDARD ? PADDING_COMPACT : PADDING_STANDARD;
    }

    /** 内边距上一档（两档互切，与 {@link #nextPadding(int)} 等价）。 */
    public static int prevPadding(int padding) {
        return nextPadding(padding);
    }

    // ---------------- 编解码 ----------------

    /**
     * 编成落盘用的一个字符：字号 + 偏移 + 内边距各占一位（如 {@code "112"}）。
     *
     * <p><b>为什么压成一位三字符</b>：这三项总是同时落盘到同一个键
     * （{@code designer_style_N}），一个磁贴一行 {@code token:112}。
     * 分三个键会让「改一个字号」变成三次闪存写；压成一个字段则一次事务写完，
     * 也不会出现「字号写进去了、偏移没写」的半更新。
     *
     * @return 三字符编码，永不返回 null
     */
    public static String encode(int textSize, int align, int padding) {
        return String.valueOf(normalizeText(textSize))
                + normalizeAlign(align) + normalizePadding(padding);
    }

    /**
     * 解码 {@link #encode(int, int, int)} 的产物；任何异常都回落默认档（中 / 中 / 标准）。
     *
     * <p>宽容到底：段数不对、含非数字、某一位越界——只把那一位回落成默认档，
     * 不把整条磁贴配置判坏（与行号 / 格号 / 格数的处理同一取向）。
     *
     * @param raw 落盘串，可为 null / 空
     * @return 长度恒为 3 的数组 {@code [字号, 偏移, 内边距]}；坏值降到默认档
     */
    public static int[] decode(String raw) {
        int[] out = {TEXT_MEDIUM, ALIGN_CENTER, PADDING_STANDARD};
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            return out;
        }
        out[0] = normalizeText(digitAt(value, 0));
        out[1] = normalizeAlign(digitAt(value, 1));
        out[2] = normalizePadding(digitAt(value, 2));
        return out;
    }

    /** 取第 {@code index} 位数字；越界或不是数字返回 -1（由 normalize* 降级）。 */
    private static int digitAt(String value, int index) {
        if (index >= value.length()) {
            return -1;
        }
        char c = value.charAt(index);
        return c >= '0' && c <= '9' ? c - '0' : -1;
    }
}
