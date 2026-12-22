package com.lykeke.launcher.domain;

/**
 *
 * <p><b>边界</b>：只做「执行一次开关并判定结果」这一件事——不认识 View、不弹提示、
 * 不落盘；Toast 怎么弹、手势认不认领，归调用它的 UI 接线层。放在 domain 是因为判定
 * 依据是 {@link INaviCastSwitch} 的前后状态，纯 JVM 可测，不引任何 Android 类。
 *
 * <p><b>为什么不看 {@code toggle()} 的返回值</b>：契约只承诺「执行后的开态」，
 * 没有承诺「失败固定返回 false」——有的实现失败时恰好返回与开态相同的值，有的干脆
 * 固定返回 false。拿返回值判成败会把「实际拨过去了」报成失败，也会把「关失败」漏报。
 * 唯一可信的判据是<b>执行前后 {@link INaviCastSwitch#isCasting()} 有没有翻转</b>：
 * 翻了就是成功（开成功或关成功），没翻就是失败。
 */
public final class NaviCastGesture {

    /** 执行结果：调用方据此决定提示与认领。 */
    public enum Outcome {

        /** 没有可用通道：一次都没拨，如实交回调用方提示。 */
        UNAVAILABLE,

        /** 开成功：从关翻到开。 */
        OPENED,

        /** 关成功：从开翻到关。 */
        CLOSED,

        /** 执行失败：拨了但前后状态没翻转（开失败与关失败都算这里）。 */
        FAILED
    }

    private NaviCastGesture() {
    }

    /**
     * 执行一次投屏开关并判定结果。
     *
     * <p>无通道时不调 {@code toggle()} 直接判 {@link Outcome#UNAVAILABLE}；
     * 有通道时先记执行前的 {@code isCasting()}，拨一次，再读执行后的值，
     * 前后翻转即成功，没翻转即失败。
     *
     * @param castSwitch 投屏开关出口；null 视同无通道
     * @return 本次执行结果，永不为 null
     */
    public static Outcome attempt(INaviCastSwitch castSwitch) {
        if (castSwitch == null || !castSwitch.isAvailable()) {
            return Outcome.UNAVAILABLE;
        }
        boolean before = castSwitch.isCasting();
        castSwitch.toggle();
        boolean after = castSwitch.isCasting();
        if (before == after) {
            return Outcome.FAILED;
        }
        return after ? Outcome.OPENED : Outcome.CLOSED;
    }
}
