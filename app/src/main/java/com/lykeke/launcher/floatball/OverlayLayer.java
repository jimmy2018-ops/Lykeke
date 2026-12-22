package com.lykeke.launcher.floatball;

import com.lykeke.launcher.domain.OverlayWindowType;

/**
 *
 * <p><b>为什么单独一个类，而不是散在各处</b>：多窗口要回答两个与平台相关的问题：
 * 「每个浮窗该用什么窗口类型」与「哪个窗口算在最前面」。前者若散写，就会变成
 * 后者若散写，就会出现「点了一个窗口它到了前，但菜单里的选中项还停在旧的那个」。
 * 两件事都收在这里，与 {@link OverlayWindowType} 同处 domain 层——
 * 它们是<b>平台能力与顺序</b>，不是界面外观。
 *
 * <p><b>窗口类型不在这里重新判</b>：{@code TYPE_APPLICATION_OVERLAY} /
 * 由 {@code OverlayWindowTypeGuardTest} 钉住「全仓只能有一处」）。
 * 本类只做「按栈位算层级」，一个平台常量都不写。
 */
public final class OverlayLayer {

    /** 层级步长：同一批浮窗之间留出足够间隔，插新窗时不必挪动已有窗口。 */
    public static final int LAYER_STEP = 10;

    /** 第一个窗口的层级基数（从 1 起，避免与系统层级的 0 撞在一起）。 */
    public static final int BASE_LAYER = 1;

    private OverlayLayer() {
    }

    /**
     * 第 {@code index} 个窗口（从 0 起，0 是最底下那个）应处的层级。
     *
     * <p><b>为什么浮窗的层级不能靠 {@code type} 表达</b>：同一窗口类型下的多个窗口
     * 靠<b>加窗顺序</b>决定谁在上面，{@code updateViewLayout} 只改位置尺寸、
     * 不会把它提到最前。要让「点哪个哪个到前」真的生效，只能先
     * {@code removeView} 再 {@code addView}，由加窗顺序决定。
     * 本方法给出的是<b>加窗顺序的序号</b>，真正执行重挂的是
     * {@code floatball/OverlayWindowHost}；窗口类型则一律问 {@link #windowType(int)}。
     *
     * @param index 窗口在栈里的位置（0 起，0 为最底）；负数按 0 处理
     * @return 该窗口的层级序号
     */
    public static int layerFor(int index) {
        return BASE_LAYER + Math.max(0, index) * LAYER_STEP;
    }

    /**
     *
     * @param sdkInt 系统版本；调用方从能力门或平台层传进来
     * @return {@code TYPE_APPLICATION_OVERLAY} 或 {@code TYPE_SYSTEM_ALERT}
     */
    public static int windowType(int sdkInt) {
        return OverlayWindowType.of(sdkInt);
    }
}
