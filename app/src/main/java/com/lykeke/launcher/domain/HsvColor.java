package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>为什么取色要拆成纯函数</b>：引擎（{@code Color.colorToHSV} /
 * {@code Color.HSVToColor}）跑在 Android 上，JVM 单测里那两个方法是空壳（返回 0）。
 * 把色轮、色相条、SV 面板的<b>坐标换算</b>留在视图里，把「一行像素 ↔ 一个色相」
 * 「一次点击 ↔ 一个 HSV」这类纯算术放在这里，才谈得上穷举验证。
 *
 * <p><b>它与 {@code theme/ColorContrast} 的分工</b>：本类只算颜色，不管读不读得清；
 * 「取完色立刻做对比度校验」由 {@link ColorPickerGuard} 用既有 WCAG 公式（
 * 与 {@code 仓库校验闸门} 口径一致）判。两件事分开，护栏才换得掉。
 *
 * <p><b>本类不落盘、不读配置</b>：它是一组静态纯函数，调用方拿结果去画去判。
 */
public final class HsvColor {

    /** 色相上限（度）。360 与 0 是同一点，取色时一律归一到 [0, 360)。 */
    public static final float HUE_MAX = 360f;

    /** 饱和度上限。 */
    public static final float SATURATION_MAX = 1f;

    /** 明度上限。 */
    public static final float VALUE_MAX = 1f;

    private HsvColor() {
    }

    /**
     * RGB → HSV。
     *
     * <p>与 {@code android.graphics.Color#colorToHSV} 同一套定义：色相 0~360（不含 360）、
     * 饱和度与明度 0~1。三次比较 + 一次除法，没有查表、没有缓存。
     *
     * @param argb ARGB 整数（alpha 忽略）
     * @return {@code [h, s, v]} 三个分量，永不为 null
     */
    public static float[] fromArgb(int argb) {
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;

        float hue;
        if (delta == 0f) {
            hue = 0f;                       // 灰阶：色相无意义，取 0（与平台一致）
        } else if (max == r) {
            hue = 60f * (((g - b) / delta) % 6f);
        } else if (max == g) {
            hue = 60f * (((b - r) / delta) + 2f);
        } else {
            hue = 60f * (((r - g) / delta) + 4f);
        }
        if (hue < 0f) {
            hue += HUE_MAX;
        }
        float saturation = max == 0f ? 0f : delta / max;
        return new float[]{hue, saturation, max};
    }

    /**
     * HSV → ARGB（alpha 填 255）。
     *
     * @param hue        色相（度，任意实数；自动归一到 [0, 360)）
     * @param saturation 饱和度；越界夹到 [0, 1]
     * @param value      明度；越界夹到 [0, 1]
     * @return 不透明 ARGB
     */
    public static int toArgb(float hue, float saturation, float value) {
        return toArgb(hue, saturation, value, 255);
    }

    /**
     * HSV → ARGB，alpha 可指定。
     *
     * @param hue        色相（度）
     * @param saturation 饱和度
     * @param value      明度
     * @param alpha      0~255
     * @return ARGB
     */
    public static int toArgb(float hue, float saturation, float value, int alpha) {
        float h = normalizeHue(hue);
        float s = clamp01(saturation);
        float v = clamp01(value);
        float c = v * s;
        float x = c * (1f - Math.abs(((h / 60f) % 2f) - 1f));
        float m = v - c;
        float r;
        float g;
        float b;
        if (h < 60f) {
            r = c;
            g = x;
            b = 0f;
        } else if (h < 120f) {
            r = x;
            g = c;
            b = 0f;
        } else if (h < 180f) {
            r = 0f;
            g = c;
            b = x;
        } else if (h < 240f) {
            r = 0f;
            g = x;
            b = c;
        } else if (h < 300f) {
            r = x;
            g = 0f;
            b = c;
        } else {
            r = c;
            g = 0f;
            b = x;
        }
        int a = alpha < 0 ? 0 : Math.min(alpha, 255);
        return (a << 24) | (channel(r + m) << 16) | (channel(g + m) << 8) | channel(b + m);
    }

    /**
     * 色相归一到 {@code [0, 360)}：负角与大于一圈的角都绕回来。
     *
     * @param hue 任意色相
     * @return 合法色相；{@code NaN} 返回 0
     */
    public static float normalizeHue(float hue) {
        if (Float.isNaN(hue) || Float.isInfinite(hue)) {
            return 0f;
        }
        float wrapped = hue % HUE_MAX;
        return wrapped < 0f ? wrapped + HUE_MAX : wrapped;
    }

    /**
     * 色相条上的一次点击 x 坐标 → 色相。
     *
     * @param x     触点 x（像素）
     * @param width 色相条宽度（像素）；≤0 时返回 0
     * @return 0 ~ 360（不含 360）
     */
    public static float hueAt(int x, int width) {
        if (width <= 0) {
            return 0f;
        }
        float ratio = (float) x / (float) width;
        return normalizeHue(clamp01(ratio) * HUE_MAX);
    }

    /**
     * SV 面板上的一次点击坐标 → 饱和度与明度。
     *
     * <p>约定（与界面一致）：<b>横向为饱和度</b>（左 0 → 右 1）、<b>纵向为明度</b>
     * （上 1 → 下 0）。
     *
     * @param x      触点 x
     * @param y      触点 y
     * @param width  面板宽；≤0 时饱和度取 0
     * @param height 面板高；≤0 时明度取 0
     * @return {@code [s, v]}
     */
    public static float[] svAt(int x, int y, int width, int height) {
        float s = width <= 0 ? 0f : clamp01((float) x / (float) width);
        float v = height <= 0 ? 0f : clamp01(1f - (float) y / (float) height);
        return new float[]{s, v};
    }

    /**
     * 色相在色相条上的像素位置（{@link #hueAt} 的逆，供画游标用）。
     *
     * @param hue   色相
     * @param width 色相条宽度；≤0 返回 0
     * @return 0 ~ width
     */
    public static int hueX(float hue, int width) {
        if (width <= 0) {
            return 0;
        }
        float ratio = normalizeHue(hue) / HUE_MAX;
        int x = Math.round(ratio * width);
        return Math.min(x, width);          // 极端情况下允许落在最右一像素
    }

    /**
     * 把两个分量夹进 [0, 1]。
     *
     * @param value 原值
     * @return 合法分量；{@code NaN} 返回 0
     */
    public static float clamp01(float value) {
        if (Float.isNaN(value)) {
            return 0f;
        }
        if (value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }

    /** 浮点通道转 0~255（四舍五入后钳制）。 */
    private static int channel(float value) {
        int raw = Math.round(value * 255f);
        if (raw < 0) {
            return 0;
        }
        return raw > 255 ? 255 : raw;
    }
}
