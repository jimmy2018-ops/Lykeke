package com.lykeke.launcher.domain;

/**
 * 屏幕亮度折算（domain 层，纯函数，零 android import）。
 *
 * <p><b>为什么只做窗口级亮度</b>：改系统背光要 {@code WRITE_SETTINGS}
 * （{@code ACTION_MANAGE_WRITE_SETTINGS} 是特殊授权，车机上未必给，且属于
 * {@code AndroidManifest.xml} 红线）。窗口级亮度走
 * {@code WindowManager.LayoutParams.screenBrightness}，<b>不需要任何权限</b>，
 * 效果是「本应用在前台时屏幕亮度按我们给的档走，退出即还原」——这正是桌面该有的行为。
 *
 * <p><b>为什么单独一个类</b>：亮度取值是纯算术（日用多少、夜用多少、手动覆盖怎么排序、
 * 越界怎么钳），与 View、窗口、存储都无关。抽成纯函数后 JVM 单测能直接压边界，
 * 不必为了算一个百分比去起一个 Activity。
 *
 * <p><b>取值口径</b>：一律用 0~100 的整数百分比表达，落盘也只存这个整数；
 * 只有真正写窗口时才折成 {@code 0.0~1.0} 的浮点（{@link #fraction(int)}）。
 * 浮点只在最后一刻出现，中间任何一层都不做浮点比较，避免来回开关之后出现 0.8199999
 * 这种漂移值。
 */
public final class BrightnessPolicy {

    /** 允许的最低亮度百分比：再暗夜间看不清路口，也容易让用户以为屏幕坏了。 */
    public static final int MIN_PERCENT = 12;

    /** 允许的最高亮度百分比。 */
    public static final int MAX_PERCENT = 100;

    /** 自动档的日间亮度。取 82 而不是 100：白天不需要满背光，留一档余量给手动调亮。 */
    public static final int DAY_PERCENT = 82;

    /** 自动档的夜间亮度。取 46：高速上仍能看清界面，又不会晃眼。 */
    public static final int NIGHT_PERCENT = 46;

    /** 手动调整时的单步步长。 */
    public static final int STEP_PERCENT = 6;

    /**
     * 「跟着日夜档自动切换」的落盘值。
     *
     * <p>用一个负数当哨兵而不是「多存一个开关键」：这样亮度配置只有<b>一个键</b>，
     * 一次 {@code commit()} 就能写完，熄火断电不会出现「开关写进去了、数值没写进去」
     * 的半更新状态。
     */
    public static final int AUTO = -1;

    private BrightnessPolicy() {
    }

    /**
     * 自动档亮度：白天一档、夜间一档。
     *
     * @param night true 表示夜间档
     * @return 百分比，恒在 {@link #MIN_PERCENT} ~ {@link #MAX_PERCENT} 之间
     */
    public static int autoPercent(boolean night) {
        return night ? NIGHT_PERCENT : DAY_PERCENT;
    }

    /**
     * 把任意整数钳进合法区间。
     *
     * <p>{@link #AUTO} 不参与钳制：它由 {@link #isAuto(int)} 单独判定，调用方不要
     * 把哨兵丢进来再指望它变成某个百分比——那会让「自动」和「手动 12%」混成一个值。
     *
     * @param percent 原始百分比
     * @return 钳制后的百分比
     */
    public static int clamp(int percent) {
        if (percent < MIN_PERCENT) {
            return MIN_PERCENT;
        }
        return percent > MAX_PERCENT ? MAX_PERCENT : percent;
    }

    /**
     * 是不是「跟着日夜档自动切换」。
     *
     * @param percent 落盘值
     * @return true 表示自动档
     */
    public static boolean isAuto(int percent) {
        return percent == AUTO;
    }

    /**
     * 当前该用哪个亮度：手动值优先，自动档才看日夜。
     *
     * <p><b>优先级只有这一条</b>：落盘值不是 {@link #AUTO} 就直接用它（越界先钳）。
     * 用户手动拧过一次，就一直是他的选择，直到他主动切回自动档——不会因为跨过 18:00
     * 被静默改回去。这条规则写在这里一次，界面与窗口应用端都只调这个函数。
     *
     * @param night        当前是否夜间档（自动档才会用到）
     * @param savedPercent 落盘值：{@link #AUTO} 或百分比
     * @return 最终生效的百分比
     */
    public static int resolve(boolean night, int savedPercent) {
        return isAuto(savedPercent) ? autoPercent(night) : clamp(savedPercent);
    }

    /**
     * 单步调整。
     *
     * @param percent 起点百分比（调用方负责先把自动档换成当时生效的那个值）
     * @param delta   增量，负数调暗
     * @return 钳制后的新百分比
     */
    public static int step(int percent, int delta) {
        return clamp(clamp(percent) + delta);
    }

    /**
     * 折成窗口用的 {@code 0.0~1.0} 浮点。
     *
     * <p>{@code LayoutParams.screenBrightness} 的契约就是 0~1，且负值表示「不覆盖」。
     * 这里永远返回正数：本功能的语义是「本应用前台时按我们的档走」，
     * 不存在「交给系统」的第三态（不想被调就直接切回自动档，自动档也有自己的档位）。
     *
     * @param percent 百分比，越界先钳
     * @return 0.12 ~ 1.0
     */
    public static float fraction(int percent) {
        return clamp(percent) / 100f;
    }
}
