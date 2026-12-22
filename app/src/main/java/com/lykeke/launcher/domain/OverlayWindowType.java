package com.lykeke.launcher.domain;

import android.view.WindowManager;

/**
 * 浮窗窗口类型的唯一出处（domain 层纯函数）。
 *
 * <p><b>为什么要它</b>：{@code TYPE_APPLICATION_OVERLAY}（API 26+）/ {@code TYPE_SYSTEM_ALERT}
 * （更低版本）这对分支此前在工程里被<b>逐字写了好几遍</b>：
 * {@code climate/HvacPanelManager}、{@code cluster/ClusterLyricOverlay}、
 * {@code dockoverlay/DockOverlayWindow}、{@code floatball/FloatBallService}、
 * {@code pip/AndroidWindowHost}，外加 {@code pip/FloatWindowController} 里
 * 「要不要应用覆盖层」那句判断。加第九个浮窗就会顺手抄第九遍。
 * 现在只剩这里一处：要加浮窗，调这个函数，别再抄。
 *
 * <p><b>为什么落在 domain 层</b>：窗口类型的取值来自 {@code android.view.WindowManager}
 * 里的平台常量，是<b>平台能力</b>而不是界面外观；而判定输入只有 {@code sdkInt} 一个整数，
 * 所以它天然是可 JVM 单测的纯函数，不必碰真窗口。业务层与平台适配层都从这里取，
 * 不必各自 {@code import android.os.Build}（{@code 项目约定.md} §4 的版本分档口径）。
 *
 * <p><b>为什么要 API 26 分档</b>：{@code TYPE_APPLICATION_OVERLAY} 是 API 26 新增；
 * 26 起继续用 {@code TYPE_SYSTEM_ALERT} 会被系统直接拒绝加窗
 * （{@code Permission denied for window type 2002}），浮层一个都画不出来。
 */
public final class OverlayWindowType {

    /** 最早用应用覆盖层的系统版本（{@code TYPE_APPLICATION_OVERLAY} 的 since）。 */
    public static final int MIN_APPLICATION_OVERLAY = 26;

    private OverlayWindowType() {
    }

    /**
     * 按系统版本给出应该用的窗口类型。
     *
     * @param sdkInt {@code Build.VERSION.SDK_INT}；调用方从能力门或平台层把值传进来
     * @return API 26+ 为 {@code TYPE_APPLICATION_OVERLAY}，更低为 {@code TYPE_SYSTEM_ALERT}
     */
    public static int of(int sdkInt) {
        return ofApplicationOverlay(isApplicationOverlay(sdkInt));
    }

    /**
     * 本版本要不要用「应用覆盖层」那一档。
     *
     * <p>只此一处判 {@link #MIN_APPLICATION_OVERLAY}：先判一次布尔、再由
     * {@link #ofApplicationOverlay(boolean)} 翻成类型，于是「哪个版本用哪档」
     * 在工程里只有一个数字可改。
     *
     * @param sdkInt 系统版本
     * @return true 表示 API 26+
     */
    public static boolean isApplicationOverlay(int sdkInt) {
        return sdkInt >= MIN_APPLICATION_OVERLAY;
    }

    /**
     * 本机此刻该用的窗口类型。
     *
     * <p>{@code Build.VERSION.SDK_INT} 在工程里只读两处：能力门 {@code CapabilityGate}
     * 与这里。这两处的口径都是「读一次、之后只比大小」——浮窗的每个调用点都不再自己
     * 读版本，也就没有第九遍抄写的机会。
     *
     * @return 与 {@link #of(int)} 同一套取值
     */
    public static int ofCurrent() {
        return of(android.os.Build.VERSION.SDK_INT);
    }

    /**
     * 「要不要按应用覆盖层那套走」的布尔形态。
     *
     * <p>给 {@code pip/AndroidWindowHost#addView(view, boolean)} 这类<b>已由能力门
     * 算好布尔</b>的调用点用：它们只需要把布尔翻成类型，不该自己再写一遍 {@code sdkInt >= 26}。
     * 翻法与 {@link #of(int)} 完全等价（{@link #MIN_APPLICATION_OVERLAY} 是两者同一个门槛）。
     *
     * @param applicationOverlay true 表示调用方已判定为 API 26+
     * @return 与 {@link #of(int)} 同一套取值
     */
    public static int ofApplicationOverlay(boolean applicationOverlay) {
        return applicationOverlay
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;
    }
}
