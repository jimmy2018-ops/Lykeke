package com.lykeke.launcher.pip;

/**
 *
 * <p><b>要修的缺陷</b>：{@code SurfaceView} 的 surface 会因为窗口事务被系统短暂销毁再重建
 * {@code VirtualDisplayView#surfaceDestroyed} 一律回调 {@code onSurfaceGone}，
 * 宿主于是 {@code release()} 掉虚拟屏——屏建好约 0.6 秒就被自家回调拆掉，
 * 自愈一次都来不及跑。这在真车与模拟器上同样发生，不是环境特性。
 *
 * <p><b>判据只有一件事：视图还在不在窗口上</b>。还在窗口上，说明窗口没消失，
 * surface 只是被系统换了一张——此时该做的是把死 surface 从虚拟屏上摘掉、屏留着；
 * 视图已经不在窗口上（{@code onDetachedFromWindow}），那才是「用户真的走了」。
 *
 * <p><b>纯 JVM、零 Android import</b>：判据是一个 boolean 的映射，抽出来才能在开发机上
 * 把两条分支钉死，不必起模拟器。平台侧的 {@code isAttachedToWindow()} 由
 * {@code VirtualDisplayView} 读一次传进来。
 */
public final class PipSurfacePolicy {

    private PipSurfacePolicy() {
    }

    /**
     * surface 没了但视图还挂在窗口上：只是重建，屏要留着，先摘 surface。
     *
     * @param attachedToWindow {@code View#isAttachedToWindow()} 的读数
     * @return true 表示瞬时重建（摘 surface、保住承载面）；false 表示视图真被摘掉（放屏）
     */
    public static boolean surfaceLostIsTransient(boolean attachedToWindow) {
        return attachedToWindow;
    }
}
