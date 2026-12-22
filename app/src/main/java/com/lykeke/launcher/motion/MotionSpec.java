package com.lykeke.launcher.motion;

/**
 * 动效参数的唯一来源（motion 层）。
 *
 * <p><b>改效果只改这里</b>：各 View 不许再写自己的时长 / 位移 / 缩放常量，
 * 否则同一档强度会在几处代码里慢慢漂移。</p>
 *
 * <p>强度档位：<b>克制</b>（用户 2026-10-24 拍定，本工程唯一档位）——
 * 100~200ms、无回弹、无 Overshoot、不放大、位移 6dp。</p>
 */
public final class MotionSpec {

    /** 按压反馈时长：按下与抬起共用。 */
    public static final int DURATION_FAST_MS = 100;

    /** 卡片入场时长：淡入 + 上浮。 */
    public static final int DURATION_BASE_MS = 160;

    /** 模式切换时长：横向位移 + 淡入。 */
    public static final int DURATION_SLOW_MS = 200;

    /** 错峰间隔：同一屏卡片依次入场的延迟差。 */
    public static final int STAGGER_MS = 40;

    /** 按下时的缩放值。 */
    public static final float PRESS_SCALE = 0.97f;

    /** 焦点态缩放：克制档不放大，保持 1.0 只做描边呼吸。 */
    public static final float FOCUS_SCALE = 1.0f;

    /** 入场位移：向上浮起的 dp 数。 */
    public static final int LIFT_DP = 6;

    /** 焦点呼吸一个完整周期的时长。 */
    public static final int BREATH_PERIOD_MS = 2000;

    /**
     * 焦点描边呼吸的最淡处透明度；低于 0.55 在强日光下描边会看不见。
     *
     * 根因<b>不是</b>这一档，而是 {@code FocusBreathMotion} 把墨色<b>提亮 55%</b>
     * （提亮后的黑墨色是 {@code #8C8C8C}，实测焦点线像素正是 (143,143,143)）。
     * 提亮那一层已删（呼吸改成只靠 alpha），焦点框因此回到纯墨色：
     * 即便呼吸到最淡的一帧（alpha 0.55），环对日间卡面仍有 <b>5.7:1</b>，
     * 远高于 §6 的 3:1 门槛。呼吸幅度保持 0.55~1.0 不变。
     */
    public static final float BREATH_MIN_ALPHA = 0.55f;

    private MotionSpec() {
    }
}
