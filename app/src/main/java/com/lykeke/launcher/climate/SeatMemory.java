package com.lykeke.launcher.climate;

/**
 *
 * <p><b>它记的不是座椅位置</b>：本工程的车辆信号里没有座椅前后 / 靠背 / 坐垫位置通道，
 * 只有四路加热 / 通风档位（主驾加热、副驾加热、主驾通风、副驾通风，各 0 ~ 3）。
 * 所以这一档能力是「把上次的加热通风档位一键调回来」，
 * <b>不是</b>原厂那种「座椅位置记忆」——后者要先接进位置通道，本机做不到。
 *
 * <p>四路在构造期统一钳制到 {@link ClimateState#SEAT_LEVEL_MIN} ~
 * {@link ClimateState#SEAT_LEVEL_MAX}。
 */
public final class SeatMemory {

    private final int heatDriver;
    private final int heatPassenger;
    private final int ventDriver;
    private final int ventPassenger;

    public SeatMemory(int heatDriver, int heatPassenger, int ventDriver, int ventPassenger) {
        this.heatDriver = ClimateState.clampSeatLevel(heatDriver);
        this.heatPassenger = ClimateState.clampSeatLevel(heatPassenger);
        this.ventDriver = ClimateState.clampSeatLevel(ventDriver);
        this.ventPassenger = ClimateState.clampSeatLevel(ventPassenger);
    }

    public int heatDriver() {
        return heatDriver;
    }

    public int heatPassenger() {
        return heatPassenger;
    }

    public int ventDriver() {
        return ventDriver;
    }

    public int ventPassenger() {
        return ventPassenger;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SeatMemory)) {
            return false;
        }
        SeatMemory m = (SeatMemory) o;
        return heatDriver == m.heatDriver
                && heatPassenger == m.heatPassenger
                && ventDriver == m.ventDriver
                && ventPassenger == m.ventPassenger;
    }

    @Override
    public int hashCode() {
        int h = heatDriver;
        h = h * 31 + heatPassenger;
        h = h * 31 + ventDriver;
        h = h * 31 + ventPassenger;
        return h;
    }

    @Override
    public String toString() {
        return "SeatMemory{heatDriver=" + heatDriver
                + ", heatPassenger=" + heatPassenger
                + ", ventDriver=" + ventDriver
                + ", ventPassenger=" + ventPassenger
                + '}';
    }
}
