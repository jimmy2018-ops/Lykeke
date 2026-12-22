package com.lykeke.launcher.pet;

import android.content.Context;

import com.lykeke.launcher.R;

import androidx.core.content.ContextCompat;

/**
 * 桌宠的配色来源（一处收口，**不新增任何颜色**）。
 *
 * <p><b>只用既有令牌</b>：核心渐变的两端就是 {@code colors.xml} 里的
 * {@code accent_cyan}(#06B6D4) 与 {@code accent_blue}(#3B82F6)——它们本来就是工程强调色，
 * 也是 logo 上那层青蓝光晕的同族色；眼睛用 {@code fg}（近白）。
 * <b>本工程 `colors.xml` 零 diff</b>，桌宠带来的唯一「新色」是既有色加上不同的 alpha，
 * 而 alpha 不算新颜色（同一个令牌的透明度变体）。
 *
 * <p><b>为什么单开一个小类而不是直接在皮肤里 {@code getColor}</b>：
 * {@link SelfDrawnPetSkin} 是纯绘制类，拿到的是已解好的 int；
 * 取色这一步需要 {@code Context}，把它挡在外面，皮肤才能在 JVM 单测里只喂整数。
 *
 * <p><b>为什么 {@code fallback} 用常量而不是资源</b>：兜底只在没有 {@code Context} 时用
 * （理论上不会发生）。这两个常量与 {@code colors.xml} 的两个令牌<b>逐字节相同</b>，
 * 由 {@code PetPaletteTest} 从 XML 里读回来比对，改了一个另一个不改就会红。
 */
public final class PetPalette {

    /**
     * 兜底青。与 {@code colors.xml} 的 {@code accent_cyan} 逐字节相同，由单测钉住。
     */
    static final int FALLBACK_CYAN = 0xFF06B6D4;

    /**
     * 兜底蓝。与 {@code colors.xml} 的 {@code accent_blue} 逐字节相同，由单测钉住。
     */
    static final int FALLBACK_BLUE = 0xFF3B82F6;

    /**
     * 兜底眼白。与 {@code colors.xml} 的 {@code fg} 逐字节相同，由单测钉住。
     */
    static final int FALLBACK_EYE = 0xFFF8FAFC;

    private final int cyan;
    private final int blue;
    private final int eye;

    private PetPalette(int cyan, int blue, int eye) {
        this.cyan = cyan;
        this.blue = blue;
        this.eye = eye;
    }

    /**
     * 从资源里读三个既有令牌。
     *
     * @param context 任意 Context；为 null 时返回 {@link #fallback()}
     * @return 配色，永不为 null
     */
    public static PetPalette of(Context context) {
        if (context == null) {
            return fallback();
        }
        return new PetPalette(
                ContextCompat.getColor(context, R.color.accent_cyan),
                ContextCompat.getColor(context, R.color.accent_blue),
                ContextCompat.getColor(context, R.color.fg));
    }

    /** 无 Context 时的兜底配色（与令牌同值，见类注释）。 */
    static PetPalette fallback() {
        return new PetPalette(FALLBACK_CYAN, FALLBACK_BLUE, FALLBACK_EYE);
    }

    /** 核心渐变起点（既有令牌 {@code accent_cyan}）。 */
    int cyan() {
        return cyan;
    }

    /** 核心渐变终点（既有令牌 {@code accent_blue}）。 */
    int blue() {
        return blue;
    }

    /** 眼睛颜色（既有令牌 {@code fg}）。 */
    int eye() {
        return eye;
    }
}
