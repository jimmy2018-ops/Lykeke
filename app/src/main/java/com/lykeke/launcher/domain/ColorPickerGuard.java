package com.lykeke.launcher.domain;

import com.lykeke.launcher.theme.ColorContrast;

/**
 *
 * <hr>
 * <p><b>为什么这个类必须存在</b>：{@code #118 HSV 取色器} / {@code #119 取色弹层}
 * 本轮把它们从「不做」改成「接口先做」的同时，把当时那条顾虑做成了代码：
 * <b>取完色立刻按 WCAG 公式算一次对比度，低于门槛当场警告并给「改回去」</b>。
 *
 * <p><b>阈值口径与既有闸门完全一致</b>：
 * <ul>
 *   <li>正文 / 标题压底 ≥ {@link #TEXT_MIN}（4.5）——与
 *       {@code 仓库校验闸门} 里 {@code text_primary_light} 那一档同一个数；</li>
 *   <li>状态 / 强调色压底 ≥ {@link #STATE_MIN}（3.0）——与「状态可见性 ≥3:1」同一条；</li>
 *   <li>公式不重写，直接调 {@link ColorContrast#ratio(int, int)}（它已与脚本逐行对齐）。</li>
 * </ul>
 *
 * <p><b>「低于 3:1 当场警告」落在哪一档</b>：派单原话是「低于 3:1 当场警告」，
 * 所以硬拦的门槛是 {@link #STATE_MIN}（3.0）。但同时给出 {@link #TEXT_MIN}（4.5）
 * 这一档更严的提示——3.0 到 4.5 之间的颜色<b>能看但读字费劲</b>，
 * 只报「不过」与「过」两态会把这段灰色地带藏起来。三态
 * （{@link #LEVEL_PASS} / {@link #LEVEL_WARN} / {@link #LEVEL_BLOCK}）因此是必要的。
 *
 * <p>零 Android import（{@link ColorContrast} 也是纯 Java），可在 JVM 单测里穷举。
 */
public final class ColorPickerGuard {

    /** 正文阈值（与 {@code check_contrast.py} 的正文档同值）。 */
    public static final double TEXT_MIN = 4.5;

    /** 状态 / 强调阈值——派单要求「低于 3:1 当场警告」的那条线。 */
    public static final double STATE_MIN = 3.0;

    /** 达标：≥ 4.5，正文档都能读。 */
    public static final int LEVEL_PASS = 0;

    /** 能用但不适合压正文：3.0 ~ 4.5。 */
    public static final int LEVEL_WARN = 1;

    /** 不能选：< 3.0。 */
    public static final int LEVEL_BLOCK = 2;

    /** 每一档给用户的一句话（界面直接显示，不再自己拼）。 */
    private static final String[] MESSAGES = {
            "对比度达标，可以保存",
            "对比度偏低：当强调色够用，压正文可能读不清，建议换一支",
            "对比度不足 3:1，看不清：换一支颜色，或点「改回去」恢复原来的",
    };

    private ColorPickerGuard() {
    }

    /**
     * 校验一个候选前景色压在指定底上是什么档。
     *
     * @param candidate  用户刚取到的颜色（ARGB，可带 alpha）
     * @param background 它将要压的那个底（ARGB，视为不透明）
     * @return {@link #LEVEL_PASS} / {@link #LEVEL_WARN} / {@link #LEVEL_BLOCK}
     */
    public static int levelOf(int candidate, int background) {
        double ratio = ratio(candidate, background);
        if (ratio >= TEXT_MIN) {
            return LEVEL_PASS;
        }
        return ratio >= STATE_MIN ? LEVEL_WARN : LEVEL_BLOCK;
    }

    /**
     * 这次取色能不能保存。
     *
     * <p><b>只有 {@link #LEVEL_BLOCK} 拦</b>：3.0 到 4.5 之间给警告但仍然允许保存——
     * 派单要的是「低于 3:1 当场警告并提供改回去」，不是「低于 4.5 一律不给选」。
     * 强行拦到 4.5 会让「我想要一支柔和的强调色」变成不可能，那与「给自由」相反。
     *
     * @param candidate  候选色
     * @param background 底
     * @return true 表示可以保存
     */
    public static boolean canSave(int candidate, int background) {
        return levelOf(candidate, background) != LEVEL_BLOCK;
    }

    /**
     * 该档的对比度数值。
     *
     * @param candidate  候选色
     * @param background 底
     * @return WCAG 对比度，恒 ≥ 1
     */
    public static double ratio(int candidate, int background) {
        return ColorContrast.ratio(candidate, background);
    }

    /**
     * 该档要显示的那句话。
     *
     * @param level {@link #levelOf} 的返回值；越界按 {@link #LEVEL_BLOCK} 处理
     * @return 非空人话
     */
    public static String messageOf(int level) {
        if (level == LEVEL_PASS || level == LEVEL_WARN || level == LEVEL_BLOCK) {
            return MESSAGES[level];
        }
        return MESSAGES[LEVEL_BLOCK];       // 算不出来时按最严的报，不让一句「可以保存」蒙混过去
    }

    /**
     * 把对比度格式化成界面上的读数（{@code 4.62:1}）。
     *
     * @param ratio 对比度
     * @return 形如 {@code 4.62:1}；{@code NaN} 时返回 {@code --:1}
     */
    public static String format(double ratio) {
        if (Double.isNaN(ratio) || Double.isInfinite(ratio)) {
            return "--:1";
        }
        return String.format(java.util.Locale.US, "%.2f:1", ratio);
    }

    /**
     * 「改回去」要还给用户的那个色。
     *
     * <p>取色器<b>必须记住打开弹层之前的那一支色</b>，否则「改回去」这个按钮没有落点。
     * 本方法只做一件事：原色为 0（没记过）时给出可读兜底，而不是返回一个黑色——
     * 返回 0 会让界面拿 {@code 0x00000000} 去上色，那是全透明的坑。
     *
     * @param original   打开弹层前记下的颜色；0 表示没记过
     * @param fallbackRes 兜底色（调用方传当前主题的强调色）
     * @return 原色；没记过时给兜底色
     */
    public static int restoreOf(int original, int fallbackRes) {
        return original != 0 ? original : fallbackRes;
    }
}
