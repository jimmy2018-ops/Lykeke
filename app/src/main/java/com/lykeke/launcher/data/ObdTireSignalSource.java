package com.lykeke.launcher.data;

import com.lykeke.launcher.tire.TireModel;
import com.lykeke.launcher.tire.TirePressureReader;
import com.lykeke.launcher.tire.TireSignalSource;

/**
 * OBD 蓝牙胎压信号源（data 层）。
 *
 * <p><b>委托</b>现有 {@link TirePressureReader}（持有它、转调 start/stop/state/reason），
 * 不复制 OBD 逻辑。TirePressureReader 已有完整生命周期，正好对应
 * {@link TireSignalSource} 契约，本类只做组合转发。
 *
 * <p>不接触 ecarx SDK，复用现有 ObdConnection/ObdLink/ObdCommand。
 * 委托后原有 OBD 行为完全不变（TirePressureReaderTest 仍直接测 reader）。
 */
public final class ObdTireSignalSource implements TireSignalSource {

    /** 委托目标，组合而非复制。 */
    private final TirePressureReader reader;

    public ObdTireSignalSource(TireModel model, String address) {
        this.reader = TirePressureReader.create(model, address);
    }

    @Override
    public void start() {
        reader.start();
    }

    @Override
    public void stop() {
        reader.stop();
    }

    /**
     * 精确映射：只有 {@link TirePressureReader#STATE_READING} 才算「正在读」，
     * CONNECTING / DEMO 不算。
     */
    @Override
    public boolean isReading() {
        return reader.state() == TirePressureReader.STATE_READING;
    }

    /**
     * 信号源是否存活：直接委托 {@link TirePressureReader#isRunning()}，含 CONNECTING
     * 连接中；只有 READY/DEMO/FINISHED 才算信号源已失效，需要重建。
     */
    @Override
    public boolean isActive() {
        return reader.isRunning();
    }

    /** 现有 {@link TirePressureReader#reason()} 可能返回 null，契约要求正常时返回空串。 */
    @Override
    public String reason() {
        String r = reader.reason();
        return r == null ? "" : r;
    }
}