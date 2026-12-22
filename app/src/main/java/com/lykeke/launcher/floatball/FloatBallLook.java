package com.lykeke.launcher.floatball;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>这一轮在做什么</b>：派单要求「出两个视觉方向给用户选」——
 * 方向一保持圆点、只调尺寸 / 不透明度 / 描边；方向二换一种形状语言。
 * 用户还没选，所以两个方向<b>都留着</b>，谁也不替用户定。</p>
 *
 * <p><b>为什么是构建期开关</b>：做成运行期开关就要在菜单或设置页加一个入口，
 * 那等于替用户先把「造型要能被切换」这件事也定了，还多出一处用户此刻不想要的操作。
 * 做成构建期开关后：默认档 {@link #LOOK_CLASSIC} 与今天逐像素相同（老用户观感零变化），
 * 两个候选方向各出一份独立产物与实拍，选完之后把胜出的那一支换成默认值即可。</p>
 *
 * <p><b>为什么三档的气泡外框尺寸都一样</b>：外框尺寸决定球在屏幕上的落点
 * （球贴窗口右上角，外框一大，落点就跟着挪）。三个方向若外框不同，实拍图里的球
 * 就不在同一个位置，「哪一方向更好看」就掺进了位置差异。
 * 现在三档共用 {@code @dimen/float_ball_size}，只有<b>球体本身</b>的画法不同，
 * 于是三张实拍图可以逐像素对同一块壁纸比较。</p>
 *
 * <p><b>分层</b>：纯资源 id 映射，不 import 任何 Android 类型（{@code R} 是编译期常量），
 * 可 JVM 直测（{@code FloatBallLookTest}）。不读存储、不落盘、不判系统版本。</p>
 */
public final class FloatBallLook {

    public static final int LOOK_CLASSIC = 0;

    /** 方向一：保持圆点，只调尺寸 / 不透明度 / 描边，让它更有体积感。 */
    public static final int LOOK_VOLUME = 1;

    /** 方向二：换一种形状语言（内核圆点 + 柔边光晕 + 外环）。 */
    public static final int LOOK_GLOW = 2;

    /** 常态态背景 selector（含按下 / 聚焦支）。 */
    private static final int CLASSIC_SELECTOR = R.drawable.bg_float_ball_selector;
    private static final int VOLUME_SELECTOR = R.drawable.bg_float_ball_volume_selector;

    private FloatBallLook() {
    }

    /**
     * 当前构建的造型档。
     *
     * <p>读 {@code BuildConfig.FLOAT_BALL_LOOK}；读不到（单测 classpath 上没有
     * {@code BuildConfig}）或值不认识时一律回落 {@link #LOOK_CLASSIC}——
     * 回落方向永远是「老观感」。</p>
     *
     * @return 造型档
     */
    public static int current() {
        return fromName(readBuildConstant());
    }

    /**
     * 读构建期常量（反射，见 {@code update/UpdateChecker#buildConfigString} 同一手法：
     * JVM 单测的 classpath 上未必有 {@code BuildConfig}，直接引用会让单测编译不过）。
     *
     * @return 常量字符串；读不到时返回空串
     */
    private static String readBuildConstant() {
        try {
            String pkg = FloatBallLook.class.getPackage().getName();
            int lastDot = pkg.lastIndexOf('.');
            String root = lastDot > 0 ? pkg.substring(0, lastDot) : pkg;
            Class<?> buildConfig = Class.forName(root + ".BuildConfig");
            Object value = buildConfig.getField("FLOAT_BALL_LOOK").get(null);
            return value == null ? "" : value.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 档位归一：只认 {@link #LOOK_VOLUME} 与 {@link #LOOK_GLOW}，其余一律 classic。
     *
     * @param raw 原始档位
     * @return 归一后的档位
     */
    public static int normalize(int raw) {
        if (raw == LOOK_VOLUME || raw == LOOK_GLOW) {
            return raw;
        }
        return LOOK_CLASSIC;
    }

    /**
     * 由构建期常量字符串取档位。
     *
     * @param raw 常量字符串；null / 空 / 不认识都落 classic
     * @return 归一后的档位
     */
    public static int fromName(String raw) {
        if (raw == null) {
            return LOOK_CLASSIC;
        }
        String name = raw.trim().toLowerCase();
        if ("volume".equals(name)) {
            return LOOK_VOLUME;
        }
        if ("glow".equals(name)) {
            return LOOK_GLOW;
        }
        return LOOK_CLASSIC;
    }

    /**
     * 这一档的背景 selector（含按下 / 聚焦支）。
     *
     * <p><b>方向二不在这一支里</b>：那一档要画径向渐变的光晕，
     * {@code <shape>} 做不出来，背景是自绘的 {@link FloatBallGlowDrawable}
     * （见 {@code pet/PetBubble#applyLookBackground}）。
     * 方向二传进来会<b>直接抛异常</b>，而不是悄悄回落到 classic——
     * 悄悄回落的后果是「方向二画出来跟现状那颗一模一样」，
     * 要判断方向二请先问 {@link #isGlow(int)}。</p>
     *
     * @param look 造型档
     * @return drawable 资源 id
     * @throws IllegalArgumentException 方向二没有 selector drawable
     */
    public static int selectorRes(int look) {
        switch (normalize(look)) {
            case LOOK_VOLUME:
                return VOLUME_SELECTOR;
            case LOOK_GLOW:
                throw new IllegalArgumentException(
                        "方向二没有 selector drawable：背景是自绘的 FloatBallGlowDrawable，"
                                + "先判 isGlow(look) 再取背景");
            default:
                return CLASSIC_SELECTOR;
        }
    }

    /**
     * 这一档是不是「方向一（保持圆点）」。
     *
     * @param look 造型档
     * @return true 表示体积感方向
     */
    public static boolean isVolume(int look) {
        return normalize(look) == LOOK_VOLUME;
    }

    /**
     * 这一档是不是「方向二（换形状语言）」。
     *
     * @param look 造型档
     * @return true 表示光晕方向
     */
    public static boolean isGlow(int look) {
        return normalize(look) == LOOK_GLOW;
    }
}
