package com.lykeke.launcher.hud;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HUD 屏分辨率（不可变值对象，纯 Java，可在 JVM 上直接单测）。
 *
 * <p><b>为什么需要探测</b>：路况色带原来按写死的 480×24 画（{@link Tmc#BAR_WIDTH}）。
 * 定值在任何一块 HUD 上都不会崩，但换了屏型就会出现「色带只占屏幕一截」或「比屏幕还宽被裁」。
 * 尺寸该跟着 HUD 的实际分辨率走，而不是跟着上一次调试那台设备走。
 *
 * <p><b>探测不到就不画</b>：本类只有 {@link #of(int, int)} 与 {@link #parse(String)} 两个入口，
 * 两处都不猜值 —— 参数不成立就返回 {@code null}。调用方拿到 {@code null} 时不生成位图，
 * 宁可不发这一帧，也不用一个假尺寸把 HUD 上那条带子画歪。
 *
 * <p><b>探测来源</b>：{@link HudProtocol#TYPE_HELLO} 的载荷是 HUD 上线时自报的设备信息文本
 * （{@code protocol} 里本来就写成「设备名等文本」）。该文本里若带 {@code 宽x高}，
 * 就用它；不带就当作未知。这是本工程自己的协议，不是任何厂商私有格式。
 *
 * <p><b>色带几何</b>：宽度取屏宽，夹在 {@link #BAR_MIN_W}~{@link #BAR_MAX_W} 之间
 * （上限是为了 JPEG 体积与蓝牙带宽，不是审美）；高度取屏高的十分之一，
 * 夹在 {@link #BAR_MIN_H}~{@link #BAR_MAX_H} 之间。两个值都取偶数，
 * 避免 {@link Tmc#segmentWidths} 分段时出现 1px 的锯齿缝。
 */
public final class HudResolution {

    /** 屏宽下限（像素）：比这更小的不是车载 HUD 屏。 */
    public static final int MIN_W = 64;
    /** 屏宽上限（像素）：再宽就不是 HUD，而是误传了车机屏幕。 */
    public static final int MAX_W = 4096;
    /** 屏高下限（像素）。 */
    public static final int MIN_H = 32;
    /** 屏高上限（像素）。 */
    public static final int MAX_H = 4096;

    /** 色带宽度下限（像素）：再窄就分不出三个等级。 */
    public static final int BAR_MIN_W = 160;
    /** 色带宽度上限（像素）：受 JPEG 体积与蓝牙带宽约束。 */
    public static final int BAR_MAX_W = 1280;
    /** 色带高度下限（像素）。 */
    public static final int BAR_MIN_H = 8;
    /** 色带高度上限（像素）：HUD 上只是提示条，不该抢导航主体。 */
    public static final int BAR_MAX_H = 48;

    /** 色带高占屏高的分母：十分之一。 */
    private static final int BAR_H_DIVISOR = 10;

    /** {@code 1920x720} / {@code 480*240} / {@code 480×240}，取文本里最后一处。 */
    private static final Pattern SIZE = Pattern.compile("(\\d{2,5})\\s*[xX*×]\\s*(\\d{2,5})");

    private final int width;
    private final int height;

    private HudResolution(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /**
     * 按像素尺寸造一个分辨率。
     *
     * @param width  屏宽，必须落在 {@link #MIN_W}~{@link #MAX_W}
     * @param height 屏高，必须落在 {@link #MIN_H}~{@link #MAX_H}
     * @return 分辨率；任一维不成立时返回 {@code null}（调用方据此不下发，不猜）
     */
    public static HudResolution of(int width, int height) {
        if (width < MIN_W || width > MAX_W || height < MIN_H || height > MAX_H) {
            return null;
        }
        return new HudResolution(width, height);
    }

    /**
     * 从 HUD 上线文本里解分辨率。
     *
     * <p>认三种分隔符（{@code x} / {@code *} / {@code ×}），大小写都认，
     * 取文本里<b>最后一处</b>匹配 —— 设备名前缀里偶尔也会带数字，末尾那处才是尺寸。
     *
     * @param helloText HUD 回传的 HELLO 文本，可为 null
     * @return 分辨率；文本为空、无可解析尺寸、或尺寸不成立时返回 {@code null}
     */
    public static HudResolution parse(String helloText) {
        if (helloText == null || helloText.trim().isEmpty()) {
            return null;
        }
        Matcher m = SIZE.matcher(helloText);
        HudResolution last = null;
        while (m.find()) {
            last = of(parseInt(m.group(1)), parseInt(m.group(2)));
        }
        return last;
    }

    /** 屏宽（像素）。 */
    public int width() {
        return width;
    }

    /** 屏高（像素）。 */
    public int height() {
        return height;
    }

    /** 路况色带宽度：等于屏宽，夹在 {@link #BAR_MIN_W}~{@link #BAR_MAX_W}，取偶数。 */
    public int barWidth() {
        return even(clamp(width, BAR_MIN_W, BAR_MAX_W));
    }

    /** 路况色带高度：屏高的十分之一，夹在 {@link #BAR_MIN_H}~{@link #BAR_MAX_H}，取偶数。 */
    public int barHeight() {
        return even(clamp(height / BAR_H_DIVISOR, BAR_MIN_H, BAR_MAX_H));
    }

    @Override
    public String toString() {
        return width + "x" + height;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof HudResolution)) {
            return false;
        }
        HudResolution other = (HudResolution) o;
        return width == other.width && height == other.height;
    }

    @Override
    public int hashCode() {
        return width * 31 + height;
    }

    /** 解析失败一律当 0，交给 {@link #of} 判不成立，免得在正则层写第二套范围判定。 */
    private static int parseInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 取不大于自身的偶数；结果至少为 2。 */
    private static int even(int value) {
        return Math.max(2, value - (value & 1));
    }
}
