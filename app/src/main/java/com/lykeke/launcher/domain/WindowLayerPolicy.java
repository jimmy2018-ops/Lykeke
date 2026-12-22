package com.lykeke.launcher.domain;

/**
 *
 * <p><b>它只回答三件可以被穷举的事</b>：
 * <ol>
 *   <li>透明度取值夹在哪一段（{@link #clampAlpha(float)}）——低于下限的窗口
 *       在车机上等于「看不见但还在吃触摸」，那不是透明度，那是一个坑；</li>
 *   <li>透明度按档增减（{@link #stepAlpha(float, boolean)}）——方向键只有左右两档，</li>
 *   <li>某个透明度下这个窗口算不算「可交互」（{@link #isVisibleEnoughToTouch(float)}）——
 *       界面据此把「透明到几乎看不见的窗口」标出来。</li>
 * </ol>
 *
 * <p><b>为什么夹下限而不是允许 0</b>：{@code 0f} 在 {@code WindowManager} 里是
 * 「完全透明但仍在窗口树里」——它照样截获触摸，用户点屏幕像点在一块看不见的玻璃上，
 * 却不知道是谁在吃事件。要「关掉」就该走 {@link IWindowController#setOwnWindowHidden}，
 * 那是两件不同的事，代码里不许混。
 *
 * <p>所有函数都不抛异常：{@code NaN} / 无穷 / 越界一律找到最近的合法值。
 */
public final class WindowLayerPolicy {

    /** 最淡的一档：再淡下去就与「隐藏」在感受上分不开了。 */
    public static final float MIN_ALPHA = 0.2f;

    /** 最浓的一档（完全显示）。 */
    public static final float MAX_ALPHA = 1.0f;

    /** 方向键一次调多少。0.2 × 4 步正好从最淡走到最浓，不多不少四档。 */
    public static final float STEP = 0.2f;

    /**
     * 低于这个透明度就算「几乎看不见」。
     *
     * <p>取 {@link #MIN_ALPHA} 本身（不是它的一半）：夹取之后最低就是 0.2，
     * 而 0.2 在车机屏上已经淡到需要凑近看，界面该提示一句「这个窗口几乎是透明的」。
     */
    public static final float TOO_FAINT = MIN_ALPHA;

    private WindowLayerPolicy() {
    }

    /**
     * 把透明度夹进 {@code [MIN_ALPHA, MAX_ALPHA]}。
     *
     * @param alpha 目标透明度；{@code NaN} 与越界值都取最近的合法值
     * @return 合法透明度，恒在区间内
     */
    public static float clampAlpha(float alpha) {
        if (Float.isNaN(alpha)) {
            return MAX_ALPHA;           // 算不出来时按「全显示」——比按「几乎看不见」安全
        }
        if (alpha < MIN_ALPHA) {
            return MIN_ALPHA;
        }
        return alpha > MAX_ALPHA ? MAX_ALPHA : alpha;
    }

    /**
     * 按一步增减透明度。
     *
     * <p>结果<b>先加再夹</b>：0.9 + 0.2 = 1.1 会被夹回 1.0，不会变成 0.1 那种反向跳变。
     *
     * @param current 当前透明度（脏值也被夹一次）
     * @param up      true 表示调浓，false 表示调淡
     * @return 新透明度，恒在区间内
     */
    public static float stepAlpha(float current, boolean up) {
        float base = clampAlpha(current);
        return clampAlpha(up ? base + STEP : base - STEP);
    }

    /**
     * 这个透明度下窗口还能不能被看见并点到。
     *
     * @param alpha 透明度（脏值先夹）
     * @return true 表示 0.2 及以上的正常档
     */
    public static boolean isVisibleEnoughToTouch(float alpha) {
        return clampAlpha(alpha) > TOO_FAINT;
    }

    /**
     * 透明度档位化后的整数档（0 = 最淡，4 = 最浓），供界面显示「4 档里的第几档」。
     *
     * @param alpha 透明度
     * @return 0 ~ 4
     */
    public static int tierOf(float alpha) {
        int steps = Math.round((clampAlpha(alpha) - MIN_ALPHA) / STEP);
        if (steps < 0) {
            return 0;
        }
        return Math.min(steps, Math.round((MAX_ALPHA - MIN_ALPHA) / STEP));
    }

    /**
     * 档位 → 透明度（{@link #tierOf(float)} 的逆）。
     *
     * @param tier 档位；越界夹到 0 ~ 总档数
     * @return 该档的透明度
     */
    public static float alphaOfTier(int tier) {
        int max = Math.round((MAX_ALPHA - MIN_ALPHA) / STEP);
        int clamped = tier < 0 ? 0 : Math.min(tier, max);
        return clampAlpha(MIN_ALPHA + clamped * STEP);
    }
}
