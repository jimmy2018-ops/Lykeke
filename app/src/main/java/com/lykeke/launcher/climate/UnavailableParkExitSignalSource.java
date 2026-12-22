package com.lykeke.launcher.climate;

/**
 *
 * <p>与 {@code camera360/UnavailableTurnSignalSource} 同一个做法：不是空壳占位，
 * 而是当前唯一诚实的答案。{@link #isAvailable()} 恒 false 之后，
 * {@link ParkExitCoordinator} 一行副作用都不会执行——绝不会出现「用户没配、
 * 车却自己关了空调」这类后果。
 *
 * <p>线程安全：无状态，可被任意线程共享。
 */
public final class UnavailableParkExitSignalSource implements ParkExitSignalSource {

    /** 界面上那一句原因：说清楚「不是没做，是本机读不到」。 */
    public static final String REASON = "本机没有下车/锁车信号源（广播族无此 action、车控 SDK 无对应回调）";

    private static final UnavailableParkExitSignalSource INSTANCE =
            new UnavailableParkExitSignalSource();

    private UnavailableParkExitSignalSource() {
    }

    /** 取共享实例。 */
    public static ParkExitSignalSource get() {
        return INSTANCE;
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public boolean isParkExited() {
        return false;
    }

    @Override
    public String reason() {
        return REASON;
    }
}
